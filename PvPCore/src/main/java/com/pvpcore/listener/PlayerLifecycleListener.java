package com.pvpcore.listener;

import com.pvpcore.player.PlayerManager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/** Bridges Bukkit lifecycle events to PlayerManager. */
public final class PlayerLifecycleListener implements Listener {
    private final PlayerManager players;

    public PlayerLifecycleListener(PlayerManager players) {
        this.players = players;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        players.handleJoin(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        players.handleQuit(event.getPlayer());
    }
}
