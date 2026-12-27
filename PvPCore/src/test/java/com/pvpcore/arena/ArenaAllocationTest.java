package com.pvpcore.arena;

import com.pvpcore.config.ConfigurationManager;
import com.pvpcore.database.DatabaseManager;
import com.pvpcore.model.*;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Mocked Paper API tests — no live Paper server required. */
@Tag("mock")
class ArenaAllocationTest {
    @TempDir
    Path tempDir;

    private static ConfigurationManager.Settings settings() {
        return new ConfigurationManager.Settings("db", 2, 128, 5, 300, 250, 96, 2, false,
                1000, 32, 10, 64, "MEAN", 15, 120,
                Map.of("BRONZE", 0, "SILVER", 800, "GOLD", 1000,
                        "PLATINUM", 1200, "DIAMOND", 1400, "MASTER", 1600),
                Map.of(), true, false,
                Map.of("MODERN_1_9", "new", "LEGACY_1_8", "old"), "[PvPCore] ");
    }

    private ArenaManager manager(World world, BukkitScheduler scheduler) throws Exception {
        String yaml = """
                arenas:
                  duel_a:
                    name: Duel A
                    mode: DUELS
                    combat-profile: MODERN_1_9
                    world-name: world
                    supported-formats: [1v1]
                    min-x: 100
                    min-y: 60
                    min-z: -20
                    max-x: 140
                    max-y: 85
                    max-z: 20
                    reset-policy: DIFF_LOG
                    enabled: true
                    spawns:
                      red_0: {world: world, x: 105, y: 64, z: 0, yaw: 90, pitch: 0}
                      blue_0: {world: world, x: 135, y: 64, z: 0, yaw: -90, pitch: 0}
                  duel_b:
                    name: Duel B
                    mode: DUELS
                    combat-profile: MODERN_1_9
                    world-name: world
                    supported-formats: [1v1]
                    min-x: 200
                    min-y: 60
                    min-z: -20
                    max-x: 240
                    max-y: 85
                    max-z: 20
                    reset-policy: DIFF_LOG
                    enabled: true
                    spawns:
                      red_0: {world: world, x: 205, y: 64, z: 0, yaw: 90, pitch: 0}
                      blue_0: {world: world, x: 235, y: 64, z: 0, yaw: -90, pitch: 0}
                  invalid_4v4:
                    name: Broken 4v4
                    mode: DUELS
                    combat-profile: MODERN_1_9
                    world-name: world
                    supported-formats: [4v4]
                    min-x: 300
                    min-y: 60
                    min-z: -20
                    max-x: 340
                    max-y: 85
                    max-z: 20
                    reset-policy: DIFF_LOG
                    enabled: true
                    spawns:
                      red_0: {world: world, x: 305, y: 64, z: 0, yaw: 90, pitch: 0}
                      blue_0: {world: world, x: 335, y: 64, z: 0, yaw: -90, pitch: 0}
                """;
        Files.writeString(tempDir.resolve("arenas.yml"), yaml);

        JavaPlugin plugin = mock(JavaPlugin.class);
        when(plugin.getDataFolder()).thenReturn(tempDir.toFile());
        when(plugin.getLogger()).thenReturn(Logger.getLogger("PvPCoreTest"));
        DatabaseManager db = mock(DatabaseManager.class);
        doAnswer(inv -> {
            ((Runnable) inv.getArgument(0)).run();
            return CompletableFuture.completedFuture(null);
        }).when(db).runAsync(any(Runnable.class));

        return new ArenaManager(plugin, db, settings());
    }

    @Test
    void invalidArenaIsRejectedOnRegistration() throws Exception {
        World world = mock(World.class);
        BukkitScheduler scheduler = mock(BukkitScheduler.class);
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getWorld("world")).thenReturn(world);
            bukkit.when(Bukkit::getScheduler).thenReturn(scheduler);
            ArenaManager manager = manager(world, scheduler);
            assertEquals(2, manager.definitions().size());
            assertFalse(manager.definition("invalid_4v4").isPresent());
            assertTrue(manager.lastValidationErrors().stream()
                    .anyMatch(e -> e.contains("at least 8 valid spawn positions")));
        }
    }

    @Test
    void simultaneousAllocationNeverSharesOccupiedArena() throws Exception {
        World world = mock(World.class);
        BukkitScheduler scheduler = mock(BukkitScheduler.class);
        when(scheduler.runTaskTimer(any(), any(Runnable.class), anyLong(), anyLong()))
                .thenReturn(mock(BukkitTask.class));
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getWorld("world")).thenReturn(world);
            bukkit.when(Bukkit::getScheduler).thenReturn(scheduler);
            ArenaManager manager = manager(world, scheduler);

            var first = manager.allocate(GameMode.DUELS, CombatProfile.MODERN_1_9);
            var second = manager.allocate(GameMode.DUELS, CombatProfile.MODERN_1_9);
            assertTrue(first.isPresent());
            assertTrue(second.isPresent());
            assertNotEquals(first.get().definition().id(), second.get().definition().id());
            assertTrue(manager.allocate(GameMode.DUELS, CombatProfile.MODERN_1_9).isEmpty());
            assertEquals(2, manager.activeCount());

            manager.release(first.get());
            manager.release(first.get()); // idempotent
            assertEquals(1, manager.activeCount());
            assertTrue(manager.allocate(GameMode.DUELS, CombatProfile.MODERN_1_9).isPresent());
        }
    }

    @Test
    void capacityAndCombatProfileAreEnforced() throws Exception {
        World world = mock(World.class);
        BukkitScheduler scheduler = mock(BukkitScheduler.class);
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getWorld("world")).thenReturn(world);
            bukkit.when(Bukkit::getScheduler).thenReturn(scheduler);
            ArenaManager manager = manager(world, scheduler);
            assertTrue(manager.allocate(ArenaFormat.FOUR_V_FOUR, GameMode.DUELS,
                    CombatProfile.MODERN_1_9, 8).isEmpty());
            assertTrue(manager.allocate(ArenaFormat.ONE_V_ONE, GameMode.DUELS,
                    CombatProfile.LEGACY_1_8, 2).isEmpty());
            var duel = manager.allocate(ArenaFormat.ONE_V_ONE, GameMode.DUELS,
                    CombatProfile.MODERN_1_9, 2);
            assertTrue(duel.isPresent());
            assertNotNull(duel.get().spawn(0, 0));
            assertNotNull(duel.get().spawn(1, 0));
            assertThrows(IllegalArgumentException.class, () -> duel.get().spawn(0, 1));
        }
    }
}
