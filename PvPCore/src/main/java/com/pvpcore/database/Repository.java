package com.pvpcore.database;

import com.pvpcore.model.*;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Prepared-statement repositories for all gameplay tables. Called off the main thread. */
public final class Repository {
    private final DatabaseManager db;

    public Repository(DatabaseManager db) {
        this.db = db;
    }

    public DatabaseManager db() {
        return db;
    }

    public void saveMatch(MatchRecord match) {
        db.runAsync(() -> {
            try {
                saveMatchInTransaction(match);
            } catch (SQLException e) {
                throw new DatabaseManager.DatabaseException("Failed to persist match " + match.id(), e);
            }
        }).exceptionally(error -> {
            throw new IllegalStateException("Failed to persist match " + match.id(), error);
        });
    }

    private void saveMatchInTransaction(MatchRecord match) throws SQLException {
        try (Connection connection = db.dataSource().getConnection()) {
                connection.setAutoCommit(false);
                try (PreparedStatement matchStmt = connection.prepareStatement("""
                        INSERT INTO matches (id, mode, queue_type, combat_style, arena_id,
                            started_at, ended_at, duration_ticks, status, winner_side,
                            result_reason, validation_flags)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """);
                     PreparedStatement playerStmt = connection.prepareStatement("""
                        INSERT INTO players (uuid, username, first_seen, last_seen)
                        VALUES (?, ?, ?, ?)
                        ON CONFLICT(uuid) DO NOTHING
                        """);
                     PreparedStatement partStmt = connection.prepareStatement("""
                        INSERT INTO match_participants (id, match_id, uuid, team_id, kit_id,
                            kills, deaths, damage_dealt, damage_taken,
                            rating_before, rating_delta, rating_after, disconnected)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """)) {
                    matchStmt.setString(1, match.id().toString());
                    matchStmt.setString(2, match.queueType().mode().name());
                    matchStmt.setString(3, match.queueType().name());
                    matchStmt.setString(4, match.combatProfile().name());
                    matchStmt.setString(5, match.arena().id());
                    matchStmt.setLong(6, match.startedAt());
                    matchStmt.setLong(7, match.endedAt());
                    matchStmt.setInt(8, match.durationTicks());
                    matchStmt.setString(9, match.state().name());
                    if (match.winnerSide() == null) {
                        matchStmt.setNull(10, java.sql.Types.INTEGER);
                    } else {
                        matchStmt.setInt(10, match.winnerSide());
                    }
                    matchStmt.setString(11, match.resultReason());
                    matchStmt.setString(12, match.validationFlags());
                    matchStmt.executeUpdate();

                    long now = System.currentTimeMillis();
                    for (ParticipantStats p : match.participants()) {
                        playerStmt.setString(1, p.uuid().toString());
                        playerStmt.setString(2, p.uuid().toString().substring(0, 16));
                        playerStmt.setLong(3, now);
                        playerStmt.setLong(4, now);
                        playerStmt.executeUpdate();

                        partStmt.setString(1, UUID.randomUUID().toString());
                        partStmt.setString(2, match.id().toString());
                        partStmt.setString(3, p.uuid().toString());
                        partStmt.setInt(4, p.teamId());
                        partStmt.setString(5, p.kitId());
                        partStmt.setInt(6, p.kills());
                        partStmt.setInt(7, p.deaths());
                        partStmt.setInt(8, p.damageDealt());
                        partStmt.setInt(9, p.damageTaken());
                        setNullableInt(partStmt, 10, p.ratingBefore() == 0 ? null : p.ratingBefore());
                        setNullableInt(partStmt, 11, p.ratingDelta());
                        setNullableInt(partStmt, 12, p.ratingAfter() == 0 ? null : p.ratingAfter());
                        partStmt.setBoolean(13, p.disconnected());
                        partStmt.executeUpdate();
                    }
                    connection.commit();
                } catch (SQLException e) {
                    connection.rollback();
                    throw e;
                } finally {
                    connection.setAutoCommit(true);
                }
        }
    }

    public Optional<PlayerStatRecord> loadStats(UUID uuid, GameMode mode) {
        return db.queryOne("""
                SELECT kills, deaths, wins, losses, kill_streak, best_kill_streak,
                       win_streak, best_win_streak, total_matches
                FROM player_statistics WHERE uuid = ? AND mode = ?
                """, rs -> new PlayerStatRecord(mode,
                        rs.getInt("kills"), rs.getInt("deaths"),
                        rs.getInt("wins"), rs.getInt("losses"),
                        rs.getInt("kill_streak"), rs.getInt("best_kill_streak"),
                        rs.getInt("win_streak"), rs.getInt("best_win_streak"),
                        rs.getInt("total_matches")),
                uuid.toString(), mode.name());
    }

    public void saveStats(UUID uuid, PlayerStatRecord stats, long now) {
        db.execute("""
                INSERT INTO player_statistics (uuid, mode, kills, deaths, wins, losses,
                    kill_streak, best_kill_streak, win_streak, best_win_streak,
                    total_matches, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(uuid, mode) DO UPDATE SET
                    kills = excluded.kills, deaths = excluded.deaths,
                    wins = excluded.wins, losses = excluded.losses,
                    kill_streak = excluded.kill_streak,
                    best_kill_streak = excluded.best_kill_streak,
                    win_streak = excluded.win_streak,
                    best_win_streak = excluded.best_win_streak,
                    total_matches = excluded.total_matches,
                    updated_at = excluded.updated_at
                """,
                uuid.toString(), stats.mode().name(),
                stats.kills(), stats.deaths(), stats.wins(), stats.losses(),
                stats.killStreak(), stats.bestKillStreak(),
                stats.winStreak(), stats.bestWinStreak(),
                stats.totalMatches(), now);
    }

    public Optional<RatingSnapshot> loadRating(UUID uuid, QueueType queue) {
        return db.queryOne("""
                SELECT uuid, queue_type, rating, peak_rating, provisional_matches, tier, last_rated_at
                FROM rankings WHERE uuid = ? AND queue_type = ?
                """, rs -> new RatingSnapshot(
                        UUID.fromString(rs.getString("uuid")),
                        QueueType.valueOf(rs.getString("queue_type")),
                        rs.getInt("rating"),
                        rs.getInt("peak_rating"),
                        rs.getInt("provisional_matches"),
                        Tier.valueOf(rs.getString("tier")),
                        rs.getLong("last_rated_at")),
                uuid.toString(), queue.name());
    }

    public void saveRating(RatingSnapshot snapshot) {
        db.execute("""
                INSERT INTO rankings (uuid, queue_type, rating, peak_rating,
                    provisional_matches, tier, last_rated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(uuid, queue_type) DO UPDATE SET
                    rating = excluded.rating,
                    peak_rating = excluded.peak_rating,
                    provisional_matches = excluded.provisional_matches,
                    tier = excluded.tier,
                    last_rated_at = excluded.last_rated_at
                """,
                snapshot.uuid().toString(), snapshot.queueType().name(),
                snapshot.rating(), snapshot.peakRating(),
                snapshot.provisionalMatches(), snapshot.tier().name(),
                snapshot.lastRatedAt());
    }

    public List<LeaderboardEntry> topRatings(QueueType queue, int limit) {
        List<LeaderboardEntry> entries = new ArrayList<>(db.query("""
                SELECT r.uuid, p.username, r.rating, r.tier
                FROM rankings r JOIN players p ON p.uuid = r.uuid
                WHERE r.queue_type = ?
                ORDER BY r.rating DESC, r.last_rated_at ASC
                LIMIT ?
                """, rs -> new LeaderboardEntry(
                        UUID.fromString(rs.getString("uuid")),
                        rs.getString("username"),
                        rs.getInt("rating"),
                        Tier.valueOf(rs.getString("tier")),
                        0), queue.name(), limit));
        List<LeaderboardEntry> ranked = new ArrayList<>(entries.size());
        for (int i = 0; i < entries.size(); i++) {
            LeaderboardEntry e = entries.get(i);
            ranked.add(new LeaderboardEntry(e.uuid(), e.username(), e.rating(), e.tier(), i + 1));
        }
        return ranked;
    }

    public List<String> activePunishments(UUID uuid, long now) {
        return db.query("""
                SELECT type FROM punishments
                WHERE uuid = ? AND active = 1 AND (expires_at IS NULL OR expires_at > ?)
                """, rs -> rs.getString("type"), uuid.toString(), now);
    }

    private static void setNullableInt(PreparedStatement statement, int index, Integer value)
            throws SQLException {
        if (value == null) {
            statement.setNull(index, java.sql.Types.INTEGER);
        } else {
            statement.setInt(index, value);
        }
    }
}
