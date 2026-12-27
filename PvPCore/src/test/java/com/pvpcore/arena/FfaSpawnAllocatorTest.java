package com.pvpcore.arena;

import com.pvpcore.model.*;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

/** Mocked FFA allocator tests — no live Paper server required. */
@Tag("mock")
class FfaSpawnAllocatorTest {
    private static ArenaDefinition arena(int spawnCount) {
        List<SpawnPoint> spawns = new ArrayList<>();
        for (int i = 0; i < spawnCount; i++) {
            spawns.add(new SpawnPoint("world", 105 + i, 64, -10, 0, 0));
        }
        return new ArenaDefinition("ffa_a", "FFA A", GameMode.KITPVP,
                CombatProfile.MODERN_1_9, "world", 100, 60, -20, 140, 85, 20,
                spawns, Set.of(ArenaFormat.FFA), "DIFF_LOG", true);
    }

    private static ArenaManager.ArenaInstance instance(int spawnCount, boolean allowReuse) {
        return new ArenaManager.ArenaInstance(arena(spawnCount), 250, allowReuse);
    }

    @Test
    void twoPlayerFfaUsesDistinctSpawns() {
        World world = mock(World.class);
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getWorld("world")).thenReturn(world);
            var arena = instance(2, false);
            var a = arena.reserveFfaSpawn(UUID.randomUUID());
            var b = arena.reserveFfaSpawn(UUID.randomUUID());
            assertTrue(a.isPresent());
            assertTrue(b.isPresent());
            assertNotEquals(a.get(), b.get());
        }
    }

    @Test
    void fourPlayerFfaUsesDistinctSpawns() {
        World world = mock(World.class);
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getWorld("world")).thenReturn(world);
            var arena = instance(4, false);
            Set<Location> assigned = new HashSet<>();
            for (int i = 0; i < 4; i++) {
                assertTrue(arena.reserveFfaSpawn(new UUID(0, i + 1)).isPresent());
            }
            for (int i = 0; i < 4; i++) {
                assertEquals(4, arena.ffaReservationCount());
                assigned.add(arena.ffaSpawnFor(new UUID(0, i + 1)).orElseThrow());
            }
            assertEquals(4, assigned.size());
        }
    }

    @Test
    void eightConfiguredSpawnsAreAllUsableWithoutTeamPartitioning() {
        World world = mock(World.class);
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getWorld("world")).thenReturn(world);
            var arena = instance(8, false);
            Set<Location> assigned = new HashSet<>();
            for (int i = 1; i <= 8; i++) {
                var spawn = arena.reserveFfaSpawn(new UUID(0, i));
                assertTrue(spawn.isPresent(), "spawn #" + i + " must be available");
                assertTrue(assigned.add(spawn.get()), "spawn #" + i + " must be unique");
            }
            assertEquals(8, assigned.size());
        }
    }

    @Test
    void joiningUntilCapacityReachedThenFullArenaRejected() {
        World world = mock(World.class);
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getWorld("world")).thenReturn(world);
            var arena = instance(8, false);
            for (int i = 1; i <= 8; i++) {
                assertTrue(arena.reserveFfaSpawn(new UUID(0, i)).isPresent());
            }
            assertTrue(arena.reserveFfaSpawn(new UUID(0, 99)).isEmpty());
            assertEquals(8, arena.ffaReservationCount());
            assertEquals(8, arena.ffaSpawnCapacity());
        }
    }

    @Test
    void releaseFreesReservationAndAllowsReuseOfReleasedPosition() {
        World world = mock(World.class);
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getWorld("world")).thenReturn(world);
            var arena = instance(2, false);
            UUID first = new UUID(0, 1);
            UUID second = new UUID(0, 2);
            Location firstSpawn = arena.reserveFfaSpawn(first).orElseThrow();
            assertTrue(arena.reserveFfaSpawn(second).isPresent());

            arena.releaseFfaSpawn(first);
            assertEquals(1, arena.ffaReservationCount());
            UUID replacement = new UUID(0, 3);
            assertEquals(firstSpawn, arena.reserveFfaSpawn(replacement).orElseThrow());
            assertEquals(2, arena.ffaReservationCount());
        }
    }

    @Test
    void explicitSpawnReusePolicyAllowsSharingWhenFull() {
        World world = mock(World.class);
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getWorld("world")).thenReturn(world);
            var arena = instance(2, true);
            for (int i = 1; i <= 3; i++) {
                assertTrue(arena.reserveFfaSpawn(new UUID(0, i)).isPresent());
            }
            assertEquals(3, arena.ffaReservationCount());
            assertEquals(Integer.MAX_VALUE, arena.ffaSpawnCapacity());
        }
    }

    @Test
    void ffaRespawnUsesExistingValidReservation() {
        World world = mock(World.class);
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getWorld("world")).thenReturn(world);
            var arena = instance(8, false);
            UUID uuid = new UUID(0, 7);
            Location initial = arena.reserveFfaSpawn(uuid).orElseThrow();
            assertEquals(initial, arena.ffaSpawnFor(uuid).orElseThrow());
            assertEquals(initial, arena.reserveFfaSpawn(uuid).orElseThrow()); // no duplicate reservation
            assertEquals(1, arena.ffaReservationCount());
        }
    }

    @Test
    void configuredMinimumFfaSpawnCapacityIsValidated() {
        var small = arena(2);
        var result = ArenaValidator.validate(small, false, 4);
        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("FFA arena requires at least 4")));
        assertTrue(ArenaValidator.validate(arena(4), false, 4).valid());
        assertTrue(ArenaValidator.supports(arena(8), ArenaFormat.FFA, 2, 4));
        assertFalse(ArenaValidator.supports(arena(2), ArenaFormat.FFA, 2, 4));
    }
}
