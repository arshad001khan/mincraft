package com.pvpcore.listener;

import com.pvpcore.integration.IntegrationAdapter;
import com.pvpcore.kit.KitManager;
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
    private final IntegrationAdapter integration;
    private final KitManager kits;

    public PlayerLifecycleListener(PlayerManager players, RankingManager ranking,
                                   StatisticsManager statistics, IntegrationAdapter integration,
                                   KitManager kits) {
        this.players = players;
        this.ranking = ranking;
        this.statistics = statistics;
        this.integration = integration;
        this.kits = kits;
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
        var uuid = event.getPlayer().getUniqueId();
        integration.forgetPlayer(uuid);
        kits.remove(event.getPlayer());
        kits.forgetPlayer(uuid);
        players.handleQuit(event.getPlayer());
    }
}
