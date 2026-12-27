package com.pvpcore.leaderboard;

import com.pvpcore.database.Repository;
import com.pvpcore.model.LeaderboardEntry;
import com.pvpcore.model.QueueType;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Periodically refreshes in-memory top-N leaderboards off the main thread. */
public final class LeaderboardManager {
    private static final int TOP_N = 10;
    private static final long REFRESH_TICKS = 600L; // 30 seconds

    private final JavaPlugin plugin;
    private final Repository repository;
    private final Map<QueueType, List<LeaderboardEntry>> cache = new ConcurrentHashMap<>();

    public LeaderboardManager(JavaPlugin plugin, Repository repository) {
        this.plugin = plugin;
        this.repository = repository;
        // Initial refresh is asynchronous so startup never performs main-thread SQL.
        Bukkit.getScheduler().runTaskLaterAsynchronously(plugin, this::refreshNow, 20L);
        Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, this::refreshNow,
                REFRESH_TICKS, REFRESH_TICKS);
    }

    /** Must be called from an async thread. */
    public void refreshNow() {
        for (QueueType queue : QueueType.values()) {
            if (!queue.ranked()) continue;
            cache.put(queue, repository.topRatings(queue, TOP_N));
        }
    }

    public void refreshAsync() {
        if (Bukkit.isPrimaryThread()) {
            Bukkit.getScheduler().runTaskAsynchronously(plugin, this::refreshNow);
        } else {
            refreshNow();
        }
    }

    public List<LeaderboardEntry> top(QueueType queue) {
        return cache.getOrDefault(queue, List.of());
    }
}
