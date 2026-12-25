package com.pvpcore.database;

import com.pvpcore.model.PlayerProfile;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.flywaydb.core.Flyway;
import org.sqlite.JDBC;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

/**
 * Owns the SQLite/HikariCP connection pool, Flyway migrations, and a bounded
 * single-threaded async write queue. No SQL is ever executed on the main thread.
 */
public final class DatabaseManager {
    private final Logger logger;
    private final Path databasePath;
    private final int poolSize;
    private final int queueSize;

    private HikariDataSource dataSource;
    private ThreadPoolExecutor asyncExecutor;
    private volatile boolean running;

    public DatabaseManager(Logger logger, Path dataFolder, String fileName, int poolSize, int queueSize) {
        this.logger = logger;
        this.databasePath = dataFolder.resolve(fileName).toAbsolutePath().normalize();
        this.poolSize = Math.max(1, Math.min(10, poolSize));
        this.queueSize = Math.max(64, queueSize);
    }

    public synchronized void start() {
        if (running) {
            return;
        }
        try {
            Files.createDirectories(databasePath.getParent());
            if (!Files.exists(databasePath)) {
                Files.createFile(databasePath);
            }
            restrictPermissions();
            configureSqlitePragmas();

            HikariConfig config = new HikariConfig();
            config.setPoolName("PvPCore-SQLite");
            config.setDriverClassName(JDBC.class.getName());
            config.setJdbcUrl("jdbc:sqlite:" + databasePath);
            config.setMaximumPoolSize(poolSize);
            config.setMinimumIdle(1);
            config.setConnectionInitSql("PRAGMA foreign_keys = ON");
            config.setConnectionTimeout(10_000);
            config.setValidationTimeout(5_000);
            this.dataSource = new HikariDataSource(config);

            Flyway.configure()
                    .dataSource(dataSource)
                    .locations("classpath:db/migration")
                    .load()
                    .migrate();

            ThreadFactory factory = runnable -> {
                Thread thread = new Thread(runnable, "PvPCore-DB-Worker");
                thread.setDaemon(true);
                return thread;
            };
            this.asyncExecutor = new ThreadPoolExecutor(
                    1, 1, 0L, TimeUnit.MILLISECONDS,
                    new ArrayBlockingQueue<>(queueSize),
                    factory,
                    new ThreadPoolExecutor.AbortPolicy());
            this.running = true;
            logger.info("Database ready at " + databasePath + " (SQLite WAL, Flyway migrated)");
        } catch (Exception e) {
            closeQuietly();
            throw new IllegalStateException("Failed to initialize database", e);
        }
    }

    public synchronized void shutdown() {
        if (!running) {
            return;
        }
        running = false;
        asyncExecutor.shutdown();
        try {
            if (!asyncExecutor.awaitTermination(10, TimeUnit.SECONDS)) {
                logger.warning("Database async queue did not drain within 10s; forcing shutdown");
                asyncExecutor.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            asyncExecutor.shutdownNow();
        }
        closeQuietly();
        logger.info("Database closed");
    }

    public boolean isRunning() {
        return running;
    }

    HikariDataSource dataSource() {
        return dataSource;
    }

    public int pendingTasks() {
        return asyncExecutor == null ? 0 : asyncExecutor.getQueue().size();
    }

    public Path databasePath() {
        return databasePath;
    }

    /** Schedule work on the single-threaded DB worker; never blocks the caller. */
    public CompletableFuture<Void> runAsync(Runnable task) {
        CompletableFuture<Void> future = new CompletableFuture<>();
        if (!running) {
            future.completeExceptionally(new IllegalStateException("DatabaseManager is not running"));
            return future;
        }
        try {
            asyncExecutor.execute(() -> {
                try {
                    task.run();
                    future.complete(null);
                } catch (Exception e) {
                    logger.severe("Async database task failed: " + e.getMessage());
                    future.completeExceptionally(e);
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException e) {
            logger.warning("Database async queue saturated (" + queueSize + "); rejecting task");
            future.completeExceptionally(e);
        }
        return future;
    }

    public int execute(String sql, Object... params) {
        try (Connection connection = connection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, params);
            return statement.executeUpdate();
        } catch (SQLException e) {
            throw new DatabaseException("Failed to execute statement", e);
        }
    }

    public <T> List<T> query(String sql, RowMapper<T> mapper, Object... params) {
        List<T> results = new ArrayList<>();
        try (Connection connection = connection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, params);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    results.add(mapper.map(rs));
                }
            }
            return results;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to execute query", e);
        }
    }

    public <T> Optional<T> queryOne(String sql, RowMapper<T> mapper, Object... params) {
        List<T> results = query(sql, mapper, params);
        return results.isEmpty() ? Optional.empty() : Optional.of(results.getFirst());
    }

    public void upsertPlayer(UUID uuid, String username, long timestampMillis) {
        execute("""
                INSERT INTO players (uuid, username, first_seen, last_seen)
                VALUES (?, ?, ?, ?)
                ON CONFLICT(uuid) DO UPDATE SET
                    username = excluded.username,
                    last_seen = excluded.last_seen
                """, uuid.toString(), username, timestampMillis, timestampMillis);
    }

    public void updatePlayerLastSeen(UUID uuid, String username, long timestampMillis) {
        execute("""
                INSERT INTO players (uuid, username, first_seen, last_seen)
                VALUES (?, ?, ?, ?)
                ON CONFLICT(uuid) DO UPDATE SET
                    username = excluded.username,
                    last_seen = excluded.last_seen
                """, uuid.toString(), username, timestampMillis, timestampMillis);
    }

    public Optional<PlayerProfile> loadPlayer(UUID uuid) {
        return queryOne("SELECT uuid, username, first_seen, last_seen FROM players WHERE uuid = ?",
                rs -> new PlayerProfile(
                        UUID.fromString(rs.getString("uuid")),
                        rs.getString("username"),
                        rs.getLong("first_seen"),
                        rs.getLong("last_seen")),
                uuid.toString());
    }

    public long countPlayers() {
        return queryOne("SELECT COUNT(*) AS total FROM players", rs -> rs.getLong("total"))
                .orElse(0L);
    }

    private Connection connection() throws SQLException {
        if (dataSource == null) {
            throw new SQLException("DataSource is not initialized");
        }
        return dataSource.getConnection();
    }

    private static void bind(PreparedStatement statement, Object... params) throws SQLException {
        for (int i = 0; i < params.length; i++) {
            Object value = params[i];
            if (value instanceof UUID uuid) {
                statement.setString(i + 1, uuid.toString());
            } else if (value instanceof Boolean bool) {
                statement.setInt(i + 1, bool ? 1 : 0);
            } else {
                statement.setObject(i + 1, value);
            }
        }
    }

    private void configureSqlitePragmas() throws SQLException {
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + databasePath);
             Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA journal_mode = WAL");
            statement.execute("PRAGMA busy_timeout = 5000");
            statement.execute("PRAGMA synchronous = NORMAL");
            statement.execute("PRAGMA foreign_keys = ON");
        }
    }

    private void restrictPermissions() {
        try {
            Files.setPosixFilePermissions(databasePath, Set.of(
                    PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE));
        } catch (UnsupportedOperationException | java.io.IOException ignored) {
            // Windows / filesystems without POSIX permissions
        }
    }

    private void closeQuietly() {
        if (dataSource != null) {
            dataSource.close();
            dataSource = null;
        }
    }

    @FunctionalInterface
    public interface RowMapper<T> {
        T map(ResultSet rs) throws SQLException;
    }

    public static final class DatabaseException extends RuntimeException {
        public DatabaseException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
