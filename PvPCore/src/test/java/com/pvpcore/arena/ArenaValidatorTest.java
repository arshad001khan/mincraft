package com.pvpcore.arena;

import com.pvpcore.model.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Pure unit tests — no Bukkit server or mocks required. */
@Tag("unit")
class ArenaValidatorTest {
    private static ArenaDefinition arena(Set<ArenaFormat> formats, int spawnCount) {
        List<SpawnPoint> spawns = new java.util.ArrayList<>();
        for (int i = 0; i < spawnCount; i++) {
            spawns.add(new SpawnPoint("world", 102 + i, 64, -10, 90, 0));
        }
        return new ArenaDefinition("duel_a", "Duel A", GameMode.DUELS,
                CombatProfile.MODERN_1_9, "world", 100, 60, -20, 140, 85, 20,
                spawns, formats, "DIFF_LOG", true);
    }

    @Test
    void validCapacitiesPassFor1v1_2v2_4v4() {
        assertTrue(ArenaValidator.validate(arena(Set.of(ArenaFormat.ONE_V_ONE), 2), false).valid());
        assertTrue(ArenaValidator.validate(arena(Set.of(ArenaFormat.TWO_V_TWO), 4), false).valid());
        assertTrue(ArenaValidator.validate(arena(Set.of(ArenaFormat.FOUR_V_FOUR), 8), false).valid());
    }

    @Test
    void insufficientSpawnsAreRejected() {
        assertFalse(ArenaValidator.validate(arena(Set.of(ArenaFormat.ONE_V_ONE), 1), false).valid());
        assertFalse(ArenaValidator.validate(arena(Set.of(ArenaFormat.TWO_V_TWO), 3), false).valid());
        assertFalse(ArenaValidator.validate(arena(Set.of(ArenaFormat.FOUR_V_FOUR), 6), false).valid());
        assertTrue(ArenaValidator.validate(arena(Set.of(ArenaFormat.FOUR_V_FOUR), 6), false)
                .errors().getFirst().contains("at least 8 valid spawn positions"));
    }

    @Test
    void invalidBoundsAndSpawnCoordinatesAreRejected() {
        ArenaDefinition reversed = new ArenaDefinition("bad", "Bad", GameMode.DUELS,
                CombatProfile.MODERN_1_9, "world", 140, 60, -20, 100, 85, 20,
                List.of(new SpawnPoint("world", 110, 64, 0, 0, 0)),
                Set.of(ArenaFormat.ONE_V_ONE), "DIFF_LOG", true);
        var result = ArenaValidator.validate(reversed, false);
        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("bounds")));

        ArenaDefinition outside = new ArenaDefinition("bad2", "Bad2", GameMode.DUELS,
                CombatProfile.MODERN_1_9, "world", 100, 60, -20, 140, 85, 20,
                List.of(new SpawnPoint("world", 200, 64, 0, 0, 0),
                        new SpawnPoint("other", 110, 64, 0, 0, 0)),
                Set.of(ArenaFormat.ONE_V_ONE), "DIFF_LOG", true);
        var outsideResult = ArenaValidator.validate(outside, false);
        assertFalse(outsideResult.valid());
        assertTrue(outsideResult.errors().stream().anyMatch(e -> e.contains("outside arena bounds")));
        assertTrue(outsideResult.errors().stream().anyMatch(e -> e.contains("does not match arena world")));
    }

    @Test
    void invalidIdAndResetPolicyAreRejected() {
        ArenaDefinition bad = new ArenaDefinition("BAD ID!", "Bad", GameMode.DUELS,
                CombatProfile.MODERN_1_9, "world", 100, 60, -20, 140, 85, 20,
                List.of(new SpawnPoint("world", 110, 64, 0, 0, 0),
                        new SpawnPoint("world", 120, 64, 0, 0, 0)),
                Set.of(ArenaFormat.ONE_V_ONE), "DELETE_ALL", true);
        var result = ArenaValidator.validate(bad, false);
        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("id must")));
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("reset-policy")));
    }

    @Test
    void legacyCrystalDisabledByDefault() {
        ArenaDefinition legacyCrystal = new ArenaDefinition("crystal_18", "Legacy Crystal",
                GameMode.CRYSTAL, CombatProfile.LEGACY_1_8, "world", 100, 60, -20, 140, 85, 20,
                List.of(new SpawnPoint("world", 110, 64, 0, 0, 0),
                        new SpawnPoint("world", 120, 64, 0, 0, 0)),
                Set.of(ArenaFormat.ONE_V_ONE), "DIFF_LOG", true);
        assertFalse(ArenaValidator.validate(legacyCrystal, false).valid());
        assertTrue(ArenaValidator.validate(legacyCrystal, false).errors().stream()
                .anyMatch(e -> e.contains("Legacy Crystal PvP is disabled")));
    }

    @Test
    void supportsRequiresEnoughSpawnsAndMatchingFormat() {
        ArenaDefinition twoVtwo = arena(Set.of(ArenaFormat.TWO_V_TWO), 4);
        assertTrue(ArenaValidator.supports(twoVtwo, ArenaFormat.TWO_V_TWO, 4));
        assertFalse(ArenaValidator.supports(twoVtwo, ArenaFormat.FOUR_V_FOUR, 8));
        assertFalse(ArenaValidator.supports(twoVtwo, ArenaFormat.ONE_V_ONE, 2));
    }
}
