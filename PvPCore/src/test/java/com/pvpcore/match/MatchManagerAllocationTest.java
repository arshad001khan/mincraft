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
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.util.*;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Mocked MatchManager start/rollback tests — no live Paper server required. */
@Tag("mock")
class MatchManagerAllocationTest {
    private static ConfigurationManager.Settings settings() {
        return new ConfigurationManager.Settings("db", 2, 128, 5, 300, 250, 96, 2, false,
                1000, 32, 10, 64, "MEAN", 15, 120,
                Map.of(), Map.of(), true, false,
                Map.of("MODERN_1_9", "new", "LEGACY_1_8", "old"), "[PvPCore] ");
    }

    private record Deps(MatchManager manager, ArenaManager arenas, KitManager kits,
                        IntegrationAdapter integration, BukkitScheduler scheduler) {
    }

    private static ArenaDefinition definition() {
        List<SpawnPoint> spawns = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            spawns.add(new SpawnPoint("world", 105 + i, 64, -10, 90, 0));
            spawns.add(new SpawnPoint("world", 135 - i, 64, -10, -90, 0));
        }
        return new ArenaDefinition("arena_8", "Arena 8", GameMode.DUELS,
                CombatProfile.MODERN_1_9, "world", 100, 60, -20, 140, 85, 20,
                spawns, Set.of(ArenaFormat.ONE_V_ONE, ArenaFormat.TWO_V_TWO,
                        ArenaFormat.FOUR_V_FOUR), "DIFF_LOG", true);
    }

    private static Player player(UUID uuid, World world, String name) {
        Player player = mock(Player.class);
        PlayerInventory inventory = mock(PlayerInventory.class);
        when(player.getUniqueId()).thenReturn(uuid);
        when(player.getName()).thenReturn(name);
        when(player.isOnline()).thenReturn(true);
        when(player.getInventory()).thenReturn(inventory);
        when(inventory.getContents()).thenReturn(new ItemStack[41]);
        when(inventory.getArmorContents()).thenReturn(new ItemStack[4]);
        when(inventory.getItemInOffHand()).thenReturn(null);
        when(inventory.getHeldItemSlot()).thenReturn(0);
        when(player.getLocation()).thenReturn(new Location(world, 0, 64, 0));
        when(player.getActivePotionEffects()).thenReturn(List.of());
        return player;
    }

    private Deps deps(ArenaManager.ArenaInstance arena) {
        JavaPlugin plugin = mock(JavaPlugin.class);
        Server server = mock(Server.class);
        BukkitScheduler scheduler = mock(BukkitScheduler.class);
        when(plugin.getServer()).thenReturn(server);
        when(plugin.getLogger()).thenReturn(Logger.getLogger("PvPCoreTest"));
        when(server.getScheduler()).thenReturn(scheduler);
        when(scheduler.runTaskTimer(any(), any(Runnable.class), anyLong(), anyLong()))
                .thenReturn(mock(BukkitTask.class));
        when(scheduler.runTaskLater(any(), any(Runnable.class), anyLong()))
                .thenReturn(mock(BukkitTask.class));

        ArenaManager arenas = mock(ArenaManager.class);
        when(arenas.allocate(any(ArenaFormat.class), any(GameMode.class),
                any(CombatProfile.class), anyInt())).thenReturn(Optional.of(arena));
        KitManager kits = mock(KitManager.class);
        KitDefinition kit = new KitDefinition("classic", "Classic",
                Set.of(GameMode.DUELS), CombatProfile.MODERN_1_9,
                "pvpcore.kit.classic", 0, true, List.of(), List.of(),
                List.of(), List.of());
        when(kits.defaultKit(any(), any())).thenReturn(Optional.of(kit));
        when(kits.kit(anyString())).thenReturn(Optional.of(kit));
        IntegrationAdapter integration = mock(IntegrationAdapter.class);
        when(integration.isCombatProfileRequired()).thenReturn(true);
        when(integration.supportsProfile(any(CombatProfile.class))).thenReturn(true);
        when(integration.applyCombatProfile(any(Player.class), any(CombatProfile.class)))
                .thenReturn(true);

        MatchManager manager = new MatchManager(plugin, settings(), arenas, kits, integration,
                mock(RankingManager.class), mock(StatisticsManager.class),
                mock(LeaderboardManager.class), mock(Repository.class));
        return new Deps(manager, arenas, kits, integration, scheduler);
    }

    private static List<MatchManager.ParticipantRequest> requests(long msb, int count, int playersPerTeam) {
        List<MatchManager.ParticipantRequest> list = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            list.add(new MatchManager.ParticipantRequest(new UUID(msb, i + 1),
                    playersPerTeam <= 1 ? i % 2 : i / playersPerTeam, "classic"));
        }
        return list;
    }

    @Test
    void oneVoneAllocatesFormatAwareArenaAndUniqueSpawns() {
        World world = mock(World.class);
        ArenaManager.ArenaInstance arena = new ArenaManager.ArenaInstance(definition(), 250);
        Deps deps = deps(arena);
        Map<UUID, Player> online = new HashMap<>();
        for (int i = 1; i <= 2; i++) {
            UUID uuid = new UUID(0, i);
            online.put(uuid, player(uuid, world, "P" + i));
        }
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(Bukkit::isPrimaryThread).thenReturn(true);
            bukkit.when(Bukkit::getScheduler).thenReturn(deps.scheduler());
            bukkit.when(() -> Bukkit.getWorld("world")).thenReturn(world);
            bukkit.when(() -> Bukkit.getPlayer(any(UUID.class)))
                    .thenAnswer(inv -> online.get(inv.getArgument(0)));

            var result = deps.manager().startMatch(requests(0, 2, 1), QueueType.DUELS_1V1,
                    CombatProfile.MODERN_1_9, true);

            assertTrue(result.isPresent());
            assertEquals(2, result.get().participants().size());
            verify(deps.arenas()).allocate(ArenaFormat.ONE_V_ONE, GameMode.DUELS,
                    CombatProfile.MODERN_1_9, 2);
            ArgumentCaptor<Location> locations = ArgumentCaptor.forClass(Location.class);
            verify(online.get(new UUID(0, 1)), times(1)).teleport(locations.capture());
            verify(online.get(new UUID(0, 2)), times(1)).teleport(locations.capture());
            assertNotEquals(locations.getAllValues().get(0), locations.getAllValues().get(1));
        }
    }

    @Test
    void twoVtwoAndFourVfourUseCorrectFormatAndRejectIncompleteMatches() {
        World world = mock(World.class);
        for (var scenario : List.of(
                new Scenario(QueueType.DUELS_2V2, 4, ArenaFormat.TWO_V_TWO),
                new Scenario(QueueType.DUELS_4V4, 8, ArenaFormat.FOUR_V_FOUR))) {
            ArenaManager.ArenaInstance arena = new ArenaManager.ArenaInstance(definition(), 250);
            Deps deps = deps(arena);
            Map<UUID, Player> online = new HashMap<>();
            for (int i = 1; i <= scenario.count; i++) {
                UUID uuid = new UUID(scenario.format.hashCode(), i);
                online.put(uuid, player(uuid, world, "P" + i));
            }
            try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
                bukkit.when(Bukkit::isPrimaryThread).thenReturn(true);
                bukkit.when(Bukkit::getScheduler).thenReturn(deps.scheduler());
                bukkit.when(() -> Bukkit.getWorld("world")).thenReturn(world);
                bukkit.when(() -> Bukkit.getPlayer(any(UUID.class)))
                        .thenAnswer(inv -> online.get(inv.getArgument(0)));

                // Incomplete team match must be rejected BEFORE arena allocation
                assertTrue(deps.manager().startMatch(
                        requests(scenario.format.hashCode(), scenario.count - 1,
                                scenario.queueType.teamSize() / 2),
                        scenario.queueType, CombatProfile.MODERN_1_9, true).isEmpty());
                verify(deps.arenas(), never()).allocate(any(ArenaFormat.class),
                        eq(GameMode.DUELS), eq(CombatProfile.MODERN_1_9), anyInt());

                var complete = deps.manager().startMatch(
                        requests(scenario.format.hashCode(), scenario.count,
                                scenario.queueType.teamSize() / 2),
                        scenario.queueType, CombatProfile.MODERN_1_9, true);
                assertTrue(complete.isPresent());
                assertEquals(scenario.count, complete.get().participants().size());
                verify(deps.arenas()).allocate(scenario.format, GameMode.DUELS,
                        CombatProfile.MODERN_1_9, scenario.count);
                Set<Location> unique = new HashSet<>();
                for (Player p : online.values()) {
                    ArgumentCaptor<Location> loc = ArgumentCaptor.forClass(Location.class);
                    verify(p, atLeastOnce()).teleport(loc.capture());
                    unique.add(loc.getValue());
                }
                assertEquals(scenario.count, unique.size(), "every participant needs a unique spawn");
            }
        }
    }

    private record Scenario(QueueType queueType, int count, ArenaFormat format) {
    }

    @Test
    void secondParticipantCombatProfileFailureRollsBackEverything() throws Exception {
        World world = mock(World.class);
        ArenaManager.ArenaInstance arena = new ArenaManager.ArenaInstance(definition(), 250);
        Deps deps = deps(arena);
        UUID first = new UUID(0, 1);
        UUID second = new UUID(0, 2);
        Player p1 = player(first, world, "P1");
        Player p2 = player(second, world, "P2");
        when(deps.integration().applyCombatProfile(p1, CombatProfile.MODERN_1_9)).thenReturn(true);
        when(deps.integration().applyCombatProfile(p2, CombatProfile.MODERN_1_9)).thenReturn(false);

        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(Bukkit::isPrimaryThread).thenReturn(true);
            bukkit.when(() -> Bukkit.getWorld("world")).thenReturn(world);
            bukkit.when(() -> Bukkit.getPlayer(first)).thenReturn(p1);
            bukkit.when(() -> Bukkit.getPlayer(second)).thenReturn(p2);

            var result = deps.manager().startMatch(List.of(
                    new MatchManager.ParticipantRequest(first, 0, "classic"),
                    new MatchManager.ParticipantRequest(second, 1, "classic")),
                    QueueType.DUELS_1V1, CombatProfile.MODERN_1_9, true);

            assertTrue(result.isEmpty());
            verify(deps.integration(), times(1)).restoreCombatProfile(p1);
            verify(deps.kits(), atLeastOnce()).clearSnapshot(first);
            verify(deps.arenas(), times(1)).release(arena);
            assertTrue(deps.manager().matchOf(first).isEmpty());
            assertTrue(deps.manager().matchOf(second).isEmpty());
            for (String mapName : List.of("stateSnapshots", "matchesById", "arenaByMatch", "arenaByPlayer")) {
                Field field = MatchManager.class.getDeclaredField(mapName);
                field.setAccessible(true);
                assertTrue(((Map<?, ?>) field.get(deps.manager())).isEmpty(), mapName + " must be empty");
            }
        }
    }
}
