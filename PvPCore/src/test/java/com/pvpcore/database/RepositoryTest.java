package com.pvpcore.database;

import com.pvpcore.model.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class RepositoryTest {
    @TempDir
    Path tempDir;

    private DatabaseManager newDb() {
        DatabaseManager db = new DatabaseManager(Logger.getLogger("PvPCoreTest"),
                tempDir, "repo.db", 2, 128);
        db.start();
        return db;
    }

    @Test
    void savesMatchStatsAndRatingsAtomically() {
        DatabaseManager db = newDb();
        try {
            Repository repo = new Repository(db);
            UUID a = UUID.randomUUID();
            UUID b = UUID.randomUUID();
            db.upsertPlayer(a, "Alpha", 1000L);
            db.upsertPlayer(b, "Beta", 1000L);

            ArenaDefinition arena = new ArenaDefinition("a1", "Arena 1", GameMode.DUELS,
                    CombatProfile.LEGACY_1_8, "world", 0, 0, 0, 10, 10, 10,
                    List.of(new SpawnPoint("world", 1, 2, 3, 0, 0),
                            new SpawnPoint("world", 9, 2, 3, 0, 0)),
                    Set.of(ArenaFormat.ONE_V_ONE), "DIFF_LOG", true);
            MatchRecord match = new MatchRecord(QueueType.DUELS_1V1, CombatProfile.LEGACY_1_8, arena, true);
            match.state(MatchState.ENDED);
            match.startedAt(1000L);
            match.endedAt(2000L);
            match.durationTicks(20);
            match.winnerSide(0);
            match.resultReason("ELIMINATION");
            ParticipantStats pa = new ParticipantStats(a, 0, "legacy_duel");
            pa.kills(1);
            pa.ratingBefore(1000);
            pa.ratingDelta(32);
            pa.ratingAfter(1032);
            ParticipantStats pb = new ParticipantStats(b, 1, "legacy_duel");
            pb.deaths(1);
            pb.ratingBefore(1000);
            pb.ratingDelta(-32);
            pb.ratingAfter(968);
            match.participants().add(pa);
            match.participants().add(pb);
            repo.saveMatch(match);

            // Async write queue must be flushed before asserting
            assertTrue(db.runAsync(() -> { }).thenRun(() -> { }).isDone()
                    || waitForQueue(db));

            PlayerStatRecord stats = PlayerStatRecord.empty(GameMode.DUELS);
            stats.recordWin();
            stats.recordKill();
            repo.saveStats(a, stats, 2000L);
            assertEquals(1, repo.loadStats(a, GameMode.DUELS).orElseThrow().wins());
            assertEquals(1, repo.loadStats(a, GameMode.DUELS).orElseThrow().kills());

            repo.saveRating(new RatingSnapshot(a, QueueType.DUELS_1V1, 1032, 1032, 1, Tier.GOLD, 2000L));
            List<LeaderboardEntry> board = repo.topRatings(QueueType.DUELS_1V1, 10);
            assertEquals(1, board.size());
            assertEquals("Alpha", board.getFirst().username());
            assertEquals(1032, board.getFirst().rating());
            assertEquals(1, board.getFirst().rank());
        } finally {
            db.shutdown();
        }
    }

    private static boolean waitForQueue(DatabaseManager db) {
        long deadline = System.currentTimeMillis() + 5000;
        while (db.pendingTasks() > 0 && System.currentTimeMillis() < deadline) {
            Thread.onSpinWait();
        }
        return db.pendingTasks() == 0;
    }
}
