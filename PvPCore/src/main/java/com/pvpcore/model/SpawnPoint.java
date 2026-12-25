package com.pvpcore.model;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;

public record SpawnPoint(String world, double x, double y, double z, float yaw, float pitch) {
    public Location toLocation() {
        World w = Bukkit.getWorld(world);
        if (w == null) {
            throw new IllegalStateException("Arena world not loaded: " + world);
        }
        return new Location(w, x, y, z, yaw, pitch);
    }
}
