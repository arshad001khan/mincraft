package com.pvpcore.ranking;

import com.pvpcore.config.ConfigurationManager;
import com.pvpcore.database.DatabaseManager;
import com.pvpcore.database.Repository;
import com.pvpcore.model.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class RankingManagerTest {
    @TempDir
    Path tempDir;

    private ConfigurationManager.Settings settings(int minDurationSeconds) {
        return testSettings(minDurationSeconds, "MEAN");
    }

    static ConfigurationManager.Settings testSettings(int minDurationSeconds, String teamMode) {
        return new ConfigurationManager.Settings(
                "test.db", 2, 128, 5, 300, 250, 96, 2, false,
                1000, 32, 10, 64, teamMode, minDurationSeconds, 120,
                Map.of("BRONZE", 0, "SILVER", 800, "GOLD", 1000,
                        "PLATINUM", 1200, "DIAMOND", 1400, "MASTER", 1600),
                Map.of(), true, false,
                Map.of("MODERN_1_9", "new", "LEGACY_1_8", "old"), "[PvPCore] ");
    }

    private final java.util.List<DatabaseManager> opened = new java.util.ArrayList<>();

    private RankingManager manager(int minDurationSeconds) {
        DatabaseManager db = new DatabaseManager(Logger.getLogger("PvPCoreTest"),
                tempDir, "elo-" + UUID.randomUUID() + ".db", 2, 128);
        db.start();
        opened.add(db);
        return new RankingManager(new Repository(db), settings(minDurationSeconds));
    }

    @org.junit.jupiter.api.AfterEach
    void closeDatabases() {
        opened.forEach(DatabaseManager::shutdown);
        opened.clear();
    }

    private MatchRecord match(QueueType queue, UUID a, UUID b, int durationTicks, int winnerSide) {
        ArenaDefinition arena = new ArenaDefinition("test", "Test", GameMode.DUELS,
                CombatProfile.MODERN_1_9, "world", 0, 0, 0, 10, 10, 10,
                List.of(new SpawnPoint("world", 1, 2, 3, 0, 0),
                        new SpawnPoint("world", 9, 2, 3, 0, 0)),
                Set.of(ArenaFormat.ONE_V_ONE), "DIFF_LOG", true);
        MatchRecord record = new MatchRecord(queue, CombatProfile.MODERN_1_9, arena, true);
        record.state(MatchState.ACTIVE);
        record.startedAt(System.currentTimeMillis() - durationTicks * 50L);
        record.durationTicks(durationTicks);
        record.winnerSide(winnerSide);
        record.participants().add(new ParticipantStats(a, 0, "modern_duel"));
        record.participants().add(new ParticipantStats(b, 1, "modern_duel"));
        return record;
    }

    @Test
    void expectedScoreIsSymmetricAndCalibrated() {
        assertEquals(0.5, RankingManager.expectedScore(1000, 1000), 1e-9);
        assertEquals(1.0, RankingManager.expectedScore(1100, 1000)
                + RankingManager.expectedScore(1000, 1100), 1e-9);
        assertTrue(RankingManager.expectedScore(1200, 1000) > 0.75);
    }

    @Test
    void provisionalKFactorAppliesThenStandardK() {
        RankingManager rm = manager(0);
        assertEquals(64, rm.kFactor(0));
        assertEquals(64, rm.kFactor(9));
        assertEquals(32, rm.kFactor(10));
        int delta = rm.computeDelta(1000, 1000, 1.0, 0);
        assertEquals(32, delta);
        assertEquals(-32, rm.computeDelta(1000, 1000, 0.0, 0));
    }

    @Test
    void teamRatingSupportsMeanAndSum() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        List<RatingSnapshot> members = List.of(
                new RatingSnapshot(a, QueueType.DUELS_2V2, 1200, 1200, 20, Tier.PLATINUM, 0),
                new RatingSnapshot(b, QueueType.DUELS_2V2, 1400, 1400, 20, Tier.DIAMOND, 0));
        assertEquals(1300, manager(0).teamRating(members));
        ConfigurationManager.Settings sumSettings = testSettings(0, "SUM");
        DatabaseManager db = new DatabaseManager(Logger.getLogger("PvPCoreTest"),
                tempDir, "sum-" + UUID.randomUUID() + ".db", 2, 128);
        db.start();
        opened.add(db);
        assertEquals(2600, new RankingManager(new Repository(db), sumSettings).teamRating(members));
    }

    @Test
    void tiersFollowConfiguredThresholds() {
        RankingManager rm = manager(0);
        assertEquals(Tier.BRONZE, rm.tierFor(0));
        assertEquals(Tier.SILVER, rm.tierFor(800));
        assertEquals(Tier.GOLD, rm.tierFor(1000));
        assertEquals(Tier.PLATINUM, rm.tierFor(1200));
        assertEquals(Tier.DIAMOND, rm.tierFor(1400));
        assertEquals(Tier.MASTER, rm.tierFor(1600));
    }

    @Test
    void appliesEloDeltasToRankedMatch() {
        RankingManager rm = manager(0);
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        MatchRecord m = match(QueueType.DUELS_1V1, a, b, 600, 0);
        assertTrue(rm.applyResult(m).isEmpty());
        ParticipantStats pa = m.participant(a);
        ParticipantStats pb = m.participant(b);
        assertNotNull(pa);
        assertNotNull(pb);
        assertEquals(1000, pa.ratingBefore());
        assertEquals(32, pa.ratingDelta());
        assertEquals(1032, pa.ratingAfter());
        assertEquals(-32, pb.ratingDelta());
        assertEquals(968, pb.ratingAfter());
    }

    @Test
    void antiFarmingFlagsShortMatchesAndImmediateRematches() {
        RankingManager rm = manager(15);
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        MatchRecord shortMatch = match(QueueType.DUELS_1V1, a, b, 20, 0);
        assertEquals(List.of("MIN_DURATION"), rm.applyResult(shortMatch));
        assertFalse(shortMatch.ranked());

        MatchRecord valid = match(QueueType.DUELS_1V1, a, b, 600, 0);
        assertTrue(rm.applyResult(valid).isEmpty());
        MatchRecord rematch = match(QueueType.DUELS_1V1, a, b, 600, 1);
        assertEquals(List.of("RECENT_REMATCH"), rm.applyResult(rematch));
    }
}
