package com.pvpcore.database;

import com.pvpcore.model.PlayerProfile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class DatabaseManagerTest {
    @TempDir
    Path tempDir;

    private DatabaseManager newManager() {
        DatabaseManager manager = new DatabaseManager(
                Logger.getLogger("PvPCoreTest"), tempDir, "test.db", 2, 128);
        manager.start();
        return manager;
    }

    @Test
    void migrationsCreateAllBaselineTables() {
        DatabaseManager db = newManager();
        try {
            List<String> tables = db.query(
                    "SELECT name FROM sqlite_master WHERE type = 'table' ORDER BY name",
                    rs -> rs.getString("name"));
            assertTrue(tables.containsAll(List.of(
                    "players", "player_statistics", "rankings", "matches",
                    "match_participants", "kits", "arenas", "punishments")));
            assertTrue(tables.contains("flyway_schema_history"));
        } finally {
            db.shutdown();
        }
    }

    @Test
    void upsertAndLoadPlayerPersistsUuid() {
        DatabaseManager db = newManager();
        try {
            UUID uuid = UUID.randomUUID();
            db.upsertPlayer(uuid, "Example", 1000L);
            PlayerProfile first = db.loadPlayer(uuid).orElseThrow();
            assertEquals(uuid, first.uuid());
            assertEquals("Example", first.username());
            assertEquals(1000L, first.firstSeen());

            db.updatePlayerLastSeen(uuid, "Renamed", 2000L);
            PlayerProfile second = db.loadPlayer(uuid).orElseThrow();
            assertEquals("Renamed", second.username());
            assertEquals(1000L, second.firstSeen());
            assertEquals(2000L, second.lastSeen());
            assertEquals(1L, db.countPlayers());
        } finally {
            db.shutdown();
        }
    }

    @Test
    void asyncQueueExecutesWithoutMainThreadBlocking() throws InterruptedException {
        DatabaseManager db = newManager();
        try {
            UUID uuid = UUID.randomUUID();
            CountDownLatch latch = new CountDownLatch(1);
            db.runAsync(() -> db.upsertPlayer(uuid, "AsyncPlayer", 3000L))
                    .thenRun(latch::countDown);
            assertTrue(latch.await(5, TimeUnit.SECONDS));
            assertEquals("AsyncPlayer", db.loadPlayer(uuid).orElseThrow().username());
        } finally {
            db.shutdown();
        }
    }

    @Test
    void shutdownRejectsFurtherAsyncWork() {
        DatabaseManager db = newManager();
        db.shutdown();
        assertThrows(java.util.concurrent.CompletionException.class,
                () -> db.runAsync(() -> { }).join());
    }
}
