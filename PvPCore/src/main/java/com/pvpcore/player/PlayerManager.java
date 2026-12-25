package com.pvpcore.player;

import com.pvpcore.database.DatabaseManager;
import com.pvpcore.model.PlayerProfile;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Main-thread cache of online player profiles backed by async database I/O. */
public final class PlayerManager {
    private final JavaPlugin plugin;
    private final DatabaseManager database;
    private final Map<UUID, PlayerProfile> onlineProfiles = new ConcurrentHashMap<>();

    public PlayerManager(JavaPlugin plugin, DatabaseManager database) {
        this.plugin = plugin;
        this.database = database;
    }

    public void handleJoin(Player player) {
        UUID uuid = player.getUniqueId();
        String username = player.getName();
        long now = System.currentTimeMillis();
        PlayerProfile provisional = new PlayerProfile(uuid, username, now, now);
        onlineProfiles.put(uuid, provisional);

        database.runAsync(() -> {
            database.upsertPlayer(uuid, username, now);
            PlayerProfile loaded = database.loadPlayer(uuid).orElse(provisional);
            if (Bukkit.getPlayer(uuid) != null) {
                onlineProfiles.put(uuid, loaded);
            }
        }).exceptionally(error -> {
            plugin.getLogger().warning("Could not load profile for " + username + ": " + error.getMessage());
            return null;
        });
    }

    public void handleQuit(Player player) {
        UUID uuid = player.getUniqueId();
        String username = player.getName();
        long now = System.currentTimeMillis();
        onlineProfiles.remove(uuid);

        database.runAsync(() -> database.updatePlayerLastSeen(uuid, username, now))
                .exceptionally(error -> {
                    plugin.getLogger().warning("Could not save profile for " + username + ": " + error.getMessage());
                    return null;
                });
    }

    public Optional<PlayerProfile> getProfile(UUID uuid) {
        return Optional.ofNullable(onlineProfiles.get(uuid));
    }

    public PlayerProfile profileOrCreate(Player player) {
        return onlineProfiles.computeIfAbsent(player.getUniqueId(),
                uuid -> new PlayerProfile(uuid, player.getName(),
                        System.currentTimeMillis(), System.currentTimeMillis()));
    }

    public Collection<PlayerProfile> onlineProfiles() {
        return onlineProfiles.values();
    }

    public int cachedCount() {
        return onlineProfiles.size();
    }
}
