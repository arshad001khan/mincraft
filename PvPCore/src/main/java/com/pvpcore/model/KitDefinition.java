package com.pvpcore.model;

import java.util.List;
import java.util.Set;

/** Validated, configurable kit definition. */
public record KitDefinition(
        String id,
        String name,
        Set<GameMode> modes,
        CombatProfile combatProfile,
        String permission,
        int cooldownSeconds,
        boolean enabled,
        List<KitItem> items,
        List<KitItem> armor,
        List<KitItem> offhand,
        List<String> potionEffects) {
}
