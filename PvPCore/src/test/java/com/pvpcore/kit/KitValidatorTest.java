package com.pvpcore.kit;

import com.pvpcore.model.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Pure unit tests — material availability is injected so no Bukkit runtime is required. */
@Tag("unit")
class KitValidatorTest {
    private static final java.util.function.Predicate<String> MATERIALS =
            name -> Set.of("DIAMOND_SWORD", "DIAMOND_HELMET", "GOLDEN_APPLE",
                    "NETHERITE_SWORD", "END_CRYSTAL", "SHIELD").contains(name);

    private static KitDefinition kit(String id, List<KitItem> items, String permission,
                                     CombatProfile profile, Set<GameMode> modes) {
        return new KitDefinition(id, id, modes, profile, permission, 30, true,
                items, List.of(), List.of(), List.of("SPEED:1:180"));
    }

    @Test
    void validKitPasses() {
        KitDefinition k = kit("classic",
                List.of(new KitItem("DIAMOND_SWORD", 1, 0, Map.of("sharpness", 5))),
                "pvpcore.kit.classic", CombatProfile.LEGACY_1_8, Set.of(GameMode.DUELS));
        assertTrue(KitValidator.validate(k, MATERIALS).valid());
    }

    @Test
    void invalidMaterialSlotAmountAndEffectAreRejected() {
        KitDefinition k = new KitDefinition("bad", "Bad", Set.of(GameMode.DUELS),
                CombatProfile.MODERN_1_9, "pvpcore.kit.bad", -1, true,
                List.of(new KitItem("UNKNOWN_ITEM", 99, 99, Map.of("sharpness", 999))),
                List.of(), List.of(), List.of("MALFORMED"));
        var result = KitValidator.validate(k, MATERIALS);
        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("unknown material")));
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("amount")));
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("slot")));
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("level")));
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("cooldown-seconds")));
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("potion-effects")));
    }

    @Test
    void legacyCrystalKitIsRejected() {
        KitDefinition k = kit("legacy_crystal",
                List.of(new KitItem("END_CRYSTAL", 16, 0, Map.of())),
                "pvpcore.kit.crystal", CombatProfile.LEGACY_1_8, Set.of(GameMode.CRYSTAL));
        assertFalse(KitValidator.validate(k, MATERIALS).valid());
    }
}
