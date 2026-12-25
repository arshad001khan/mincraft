package com.pvpcore.leaderboard;

import com.pvpcore.database.Repository;
import com.pvpcore.model.LeaderboardEntry;
import com.pvpcore.model.QueueType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Periodically refreshes in-memory top-N leaderboards off the main thread. */
public final class LeaderboardManager {
    private static final int TOP_N = 10;
    private static final long REFRESH_TICKS = 600L; // 30 seconds

    private final Repository repository;
    private final Map<QueueType, List<LeaderboardEntry>> cache = new ConcurrentHashMap<>();

    public LeaderboardManager(JavaPlugin plugin, Repository repository) {
        this.repository = repository;
        refreshNow();
        plugin.getServer().getScheduler().runTaskTimerAsynchronously(plugin, this::refreshNow,
                REFRESH_TICKS, REFRESH_TICKS);
    }

    public void refreshNow() {
        for (QueueType queue : QueueType.values()) {
            if (!queue.ranked()) continue;
            cache.put(queue, repository.topRatings(queue, TOP_N));
        }
    }

    public List<LeaderboardEntry> top(QueueType queue) {
        return cache.getOrDefault(queue, List.of());
    }
}
