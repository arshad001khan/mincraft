package com.pvpcore.model;

import java.util.List;

public record KitDefinition(
        String id,
        String name,
        GameMode mode,
        CombatProfile combatProfile,
        List<KitItem> items,
        List<KitItem> armor,
        List<String> potionEffects,
        int cooldownSeconds,
        boolean enabled) {
}
