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

import java.util.*;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Mocked MatchManager FFA lifecycle tests — no live Paper server required. */
@Tag("mock")
class MatchManagerFfaTest {
    private static ConfigurationManager.Settings settings(boolean allowReuse) {
        return new ConfigurationManager.Settings("db", 2, 128, 5, 300, 250, 96, 2, allowReuse,
                1000, 32, 10, 64, "MEAN", 15, 120,
                Map.of(), Map.of(), true, false,
                Map.of("MODERN_1_9", "new", "LEGACY_1_8", "old"), "[PvPCore] ");
    }

    private static ArenaDefinition definition() {
        List<SpawnPoint> spawns = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            spawns.add(new SpawnPoint("world", 105 + i, 64, -10, 0, 0));
        }
        return new ArenaDefinition("ffa_a", "FFA", GameMode.KITPVP,
                CombatProfile.MODERN_1_9, "world", 100, 60, -20, 140, 85, 20,
                spawns, Set.of(ArenaFormat.FFA), "DIFF_LOG", true);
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

    private record Fixture(MatchManager manager, ArenaManager.ArenaInstance arena,
                           ArenaManager arenas, BukkitScheduler scheduler) {
    }

    private Fixture fixture(boolean allowReuse) {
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

        ArenaManager.ArenaInstance arena = new ArenaManager.ArenaInstance(definition(), 250, allowReuse);
        ArenaManager arenas = mock(ArenaManager.class);
        when(arenas.allocate(eq(ArenaFormat.FFA), eq(GameMode.KITPVP),
                eq(CombatProfile.MODERN_1_9), anyInt())).thenReturn(Optional.of(arena));

        KitManager kits = mock(KitManager.class);
        KitDefinition kit = new KitDefinition("kitpvp_modern", "KitPvP", Set.of(GameMode.KITPVP),
                CombatProfile.MODERN_1_9, "pvpcore.kit.axe", 0, true,
                List.of(), List.of(), List.of(), List.of());
        when(kits.defaultKit(any(), any())).thenReturn(Optional.of(kit));
        when(kits.kit(anyString())).thenReturn(Optional.of(kit));

        IntegrationAdapter integration = mock(IntegrationAdapter.class);
        when(integration.isCombatProfileRequired()).thenReturn(true);
        when(integration.supportsProfile(any())).thenReturn(true);
        when(integration.applyCombatProfile(any(), any())).thenReturn(true);

        MatchManager manager = new MatchManager(plugin, settings(allowReuse), arenas, kits,
                integration, mock(RankingManager.class), mock(StatisticsManager.class),
                mock(LeaderboardManager.class), mock(Repository.class));
        return new Fixture(manager, arena, arenas, scheduler);
    }

    @Test
    void joinUpToEightDistinctFfaSpawnsThenRejectFullArenaAndReuseReleasedSpawn() {
        World world = mock(World.class);
        Fixture f = fixture(false);
        Map<UUID, Player> online = new HashMap<>();
        for (int i = 1; i <= 9; i++) {
            UUID uuid = new UUID(0, i);
            online.put(uuid, player(uuid, world, "P" + i));
        }
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(Bukkit::isPrimaryThread).thenReturn(true);
            bukkit.when(Bukkit::getScheduler).thenReturn(f.scheduler());
            bukkit.when(() -> Bukkit.getWorld("world")).thenReturn(world);
            bukkit.when(() -> Bukkit.getPlayer(any(UUID.class)))
                    .thenAnswer(inv -> online.get(inv.getArgument(0)));

            Set<Location> used = new HashSet<>();
            for (int i = 1; i <= 8; i++) {
                assertTrue(f.manager().joinFfa(online.get(new UUID(0, i)), CombatProfile.MODERN_1_9));
                ArgumentCaptor<Location> loc = ArgumentCaptor.forClass(Location.class);
                verify(online.get(new UUID(0, i)), times(1)).teleport(loc.capture());
                assertTrue(used.add(loc.getValue()), "each FFA player must receive a unique spawn");
            }
            assertEquals(8, used.size());
            assertFalse(f.manager().joinFfa(online.get(new UUID(0, 9)), CombatProfile.MODERN_1_9));

            UUID leaving = new UUID(0, 1);
            Location releasedSpawn = f.arena().ffaSpawnFor(leaving).orElseThrow();
            f.manager().leaveFfa(online.get(leaving));
            assertEquals(7, f.arena().ffaReservationCount());

            assertTrue(f.manager().joinFfa(online.get(new UUID(0, 9)), CombatProfile.MODERN_1_9));
            assertEquals(releasedSpawn, f.arena().ffaSpawnFor(new UUID(0, 9)).orElseThrow());
        }
    }

    @Test
    void ffaDeathRespawnUsesReservedSpawnAndShutdownClearsReservations() {
        World world = mock(World.class);
        Fixture f = fixture(false);
        UUID uuid = new UUID(0, 5);
        Player victim = player(uuid, world, "P5");
        Player killer = player(new UUID(0, 6), world, "P6");
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(Bukkit::isPrimaryThread).thenReturn(true);
            bukkit.when(Bukkit::getScheduler).thenReturn(f.scheduler());
            bukkit.when(() -> Bukkit.getWorld("world")).thenReturn(world);
            bukkit.when(() -> Bukkit.getPlayer(uuid)).thenReturn(victim);
            bukkit.when(() -> Bukkit.getPlayer(killer.getUniqueId())).thenReturn(killer);

            assertTrue(f.manager().joinFfa(victim, CombatProfile.MODERN_1_9));
            Location reserved = f.arena().ffaSpawnFor(uuid).orElseThrow();
            clearInvocations(victim);

            assertTrue(f.manager().handleDeath(victim, killer));
            ArgumentCaptor<Runnable> respawn = ArgumentCaptor.forClass(Runnable.class);
            verify(f.scheduler()).runTaskLater(any(), respawn.capture(), eq(40L));
            respawn.getValue().run();
            verify(victim, times(1)).teleport(reserved);
            assertEquals(reserved, f.arena().ffaSpawnFor(uuid).orElseThrow());

            f.manager().shutdown();
            assertEquals(0, f.arena().ffaReservationCount());
            assertFalse(f.manager().isInPvPActivity(uuid));
        }
    }
}
