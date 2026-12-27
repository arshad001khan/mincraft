package com.pvpcore.match;

import com.pvpcore.arena.ArenaManager;
import com.pvpcore.config.ConfigurationManager;
import com.pvpcore.database.Repository;
import com.pvpcore.integration.IntegrationAdapter;
import com.pvpcore.kit.KitManager;
import com.pvpcore.leaderboard.LeaderboardManager;
import com.pvpcore.model.*;
import com.pvpcore.ranking.RankingManager;
import com.pvpcore.stats.StatisticsManager;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.Server;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/** Mocked player/match tests for explicit damage verdicts — no live Paper server. */
@Tag("mock")
class MatchDamageDecisionTest {
    private static ConfigurationManager.Settings settings() {
        return new ConfigurationManager.Settings("db", 2, 128, 5, 300, 250, 96, 2, false,
                1000, 32, 10, 64, "MEAN", 15, 120,
                Map.of(), Map.of(), true, false,
                Map.of("MODERN_1_9", "new", "LEGACY_1_8", "old"), "[PvPCore] ");
    }

    private static MatchManager manager() {
        JavaPlugin plugin = mock(JavaPlugin.class);
        Server server = mock(Server.class);
        BukkitScheduler scheduler = mock(BukkitScheduler.class);
        when(plugin.getServer()).thenReturn(server);
        when(plugin.getLogger()).thenReturn(Logger.getLogger("PvPCoreTest"));
        when(server.getScheduler()).thenReturn(scheduler);
        when(scheduler.runTaskTimer(any(), any(Runnable.class), anyLong(), anyLong()))
                .thenReturn(mock(BukkitTask.class));
        return new MatchManager(plugin, settings(), mock(ArenaManager.class),
                mock(KitManager.class), mock(IntegrationAdapter.class),
                mock(RankingManager.class), mock(StatisticsManager.class),
                mock(LeaderboardManager.class), mock(Repository.class));
    }

    @SuppressWarnings("unchecked")
    private static <T> T field(Object target, String name) throws Exception {
        Field f = MatchManager.class.getDeclaredField(name);
        f.setAccessible(true);
        return (T) f.get(target);
    }

    private static Player player(UUID uuid) {
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(uuid);
        return player;
    }

    private static MatchRecord duel(UUID a, UUID b) {
        ArenaDefinition arena = new ArenaDefinition("a", "A", GameMode.DUELS,
                CombatProfile.MODERN_1_9, "world", 0, 0, 0, 10, 10, 10,
                java.util.List.of(), java.util.Set.of(ArenaFormat.ONE_V_ONE), "DIFF_LOG", true);
        MatchRecord match = new MatchRecord(QueueType.DUELS_1V1, CombatProfile.MODERN_1_9, arena, false);
        match.state(MatchState.ACTIVE);
        match.participants().add(new ParticipantStats(a, 0, "classic"));
        match.participants().add(new ParticipantStats(b, 1, "classic"));
        return match;
    }

    private static MatchRecord ffa(UUID a, UUID b) {
        ArenaDefinition arena = new ArenaDefinition("ffa", "FFA", GameMode.KITPVP,
                CombatProfile.MODERN_1_9, "world", 0, 0, 0, 10, 10, 10,
                java.util.List.of(), java.util.Set.of(ArenaFormat.FFA), "DIFF_LOG", true);
        MatchRecord match = new MatchRecord(QueueType.KITPVP_FFA, CombatProfile.MODERN_1_9, arena, false);
        match.state(MatchState.ACTIVE);
        match.participants().add(new ParticipantStats(a, 101, "classic"));
        match.participants().add(new ParticipantStats(b, 102, "classic"));
        return match;
    }

    private static void putMatch(MatchManager manager, MatchRecord match) throws Exception {
        Map<UUID, MatchRecord> byPlayer = field(manager, "matchesByPlayer");
        for (ParticipantStats p : match.participants()) {
            byPlayer.put(p.uuid(), match);
        }
        Map<UUID, MatchRecord> byId = field(manager, "matchesById");
        byId.put(match.id(), match);
    }

    @Test
    void vanillaDamageOutsidePvPCoreIsNotInPvp() {
        MatchManager manager = manager();
        assertEquals(DamageDecision.NOT_IN_PVP,
                manager.evaluateDamage(player(UUID.randomUUID()), player(UUID.randomUUID())));
        assertEquals(DamageDecision.NOT_IN_PVP, manager.evaluateDamage(player(UUID.randomUUID()), null));
    }

    @Test
    void outsiderAttackingMatchParticipantIsCancelled() throws Exception {
        MatchManager manager = manager();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        putMatch(manager, duel(a, b));
        Player victim = player(a);
        Player outsider = player(UUID.randomUUID());
        assertEquals(DamageDecision.CANCEL_OUTSIDE_MATCH, manager.evaluateDamage(victim, outsider));
        assertEquals(DamageDecision.CANCEL_OUTSIDE_MATCH, manager.evaluateDamage(victim, null));
        assertEquals(DamageDecision.CANCEL_OUTSIDE_MATCH, manager.evaluateDamage(outsider, victim));
    }

    @Test
    void spawnProtectionAndFriendlyFireAreCancelled() throws Exception {
        MatchManager manager = manager();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        MatchRecord match = duel(a, b);
        putMatch(manager, match);
        Player p1 = player(a);
        Player p2 = player(b);

        // Friendly fire: same team (team 0)
        UUID teammate = UUID.randomUUID();
        match.participants().add(new ParticipantStats(teammate, 0, "classic"));
        ((Map<UUID, MatchRecord>) field(manager, "matchesByPlayer")).put(teammate, match);
        assertEquals(DamageDecision.CANCEL_FRIENDLY_FIRE, manager.evaluateDamage(p1, player(teammate)));

        // Spawn protection blocks even valid enemy damage
        mapField(manager, "spawnProtectionUntil").put(a, System.currentTimeMillis() + 5000);
        assertEquals(DamageDecision.CANCEL_SPAWN_PROTECTION, manager.evaluateDamage(p1, p2));
    }

    @SuppressWarnings("unchecked")
    private static Map<UUID, Long> mapField(MatchManager manager, String name) throws Exception {
        return field(manager, name);
    }

    @Test
    void validEnemyDamageIsAllowedAndRecorded() throws Exception {
        MatchManager manager = manager();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        MatchRecord match = duel(a, b);
        putMatch(manager, match);
        Player p1 = player(a);
        Player p2 = player(b);
        assertEquals(DamageDecision.ALLOW, manager.evaluateDamage(p1, p2));
        assertEquals(DamageDecision.ALLOW, manager.handleDamage(p1, p2, 12.4));
        assertEquals(12, match.participant(a).damageTaken());
        assertEquals(12, match.participant(b).damageDealt());
    }

    @Test
    void ffaAllowsDifferentParticipantsOnly() throws Exception {
        MatchManager manager = manager();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        MatchRecord match = ffa(a, b);
        putMatch(manager, match);
        ((Map<UUID, CombatProfile>) field(manager, "ffaByPlayer"))
                .put(a, CombatProfile.MODERN_1_9);
        ((Map<UUID, CombatProfile>) field(manager, "ffaByPlayer"))
                .put(b, CombatProfile.MODERN_1_9);
        Player p1 = player(a);
        Player p2 = player(b);
        assertEquals(DamageDecision.ALLOW, manager.evaluateDamage(p1, p2));
        assertEquals(DamageDecision.CANCEL_FRIENDLY_FIRE, manager.evaluateDamage(p1, p1));
        assertEquals(DamageDecision.CANCEL_OUTSIDE_MATCH,
                manager.evaluateDamage(p1, player(UUID.randomUUID())));
    }
}
