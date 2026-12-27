package com.pvpcore.model;

import org.bukkit.Location;

import java.util.List;
import java.util.Set;

/** Spatial arena zone within a world, with dedicated combat profile and spawn list. */
public record ArenaDefinition(
        String id,
        String name,
        GameMode mode,
        CombatProfile combatProfile,
        String worldName,
        int minX, int minY, int minZ,
        int maxX, int maxY, int maxZ,
        List<SpawnPoint> spawns,
        Set<ArenaFormat> supportedFormats,
        String resetPolicy,
        boolean enabled) {

    public boolean contains(Location location) {
        if (location.getWorld() == null || !worldName.equals(location.getWorld().getName())) {
            return false;
        }
        int x = location.getBlockX();
        int y = location.getBlockY();
        int z = location.getBlockZ();
        return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
    }

    public boolean supports(ArenaFormat format) {
        return supportedFormats.contains(format);
    }

    public int requiredSpawns() {
        return supportedFormats.stream()
                .mapToInt(ArenaFormat::requiredSpawns)
                .max()
                .orElse(0);
    }
}
