package com.pvpcore.listener;

import com.pvpcore.model.GameMode;
import com.pvpcore.player.PlayerManager;
import com.pvpcore.ranking.RankingManager;
import com.pvpcore.stats.StatisticsManager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/** Bridges Bukkit lifecycle events to PlayerManager and async profile preloading. */
public final class PlayerLifecycleListener implements Listener {
    private final PlayerManager players;
    private final RankingManager ranking;
    private final StatisticsManager statistics;

    public PlayerLifecycleListener(PlayerManager players, RankingManager ranking,
                                   StatisticsManager statistics) {
        this.players = players;
        this.ranking = ranking;
        this.statistics = statistics;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        var uuid = event.getPlayer().getUniqueId();
        players.handleJoin(event.getPlayer());
        ranking.preload(uuid);
        statistics.loadAsync(uuid, GameMode.values());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        // Full match/kit/OCM cleanup is performed by MatchManager.handleQuit() via MatchListener;
        // clearing OCM profiles here first would discard the previous modeset needed for restoration.
        players.handleQuit(event.getPlayer());
    }
}
