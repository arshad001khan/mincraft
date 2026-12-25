package com.pvpcore.listener;

import com.pvpcore.arena.ArenaManager;
import com.pvpcore.match.MatchManager;
import com.pvpcore.matchmaking.MatchmakingManager;
import com.pvpcore.party.PartyManager;
import com.pvpcore.practice.TrainingManager;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.projectiles.ProjectileSource;

import java.util.Optional;

/** Enforces match isolation, arena diff capture, and entity caps. */
public final class MatchListener implements Listener {
    private static final int MAX_PROJECTILES_PER_ARENA = 96;

    private final MatchManager matches;
    private final MatchmakingManager matchmaking;
    private final PartyManager parties;
    private final TrainingManager training;

    public MatchListener(MatchManager matches, MatchmakingManager matchmaking,
                         PartyManager parties, TrainingManager training) {
        this.matches = matches;
        this.matchmaking = matchmaking;
        this.parties = parties;
        this.training = training;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (training.isTrainingTarget(event.getEntity())) {
            Player attacker = resolveAttacker(event.getDamager());
            if (attacker != null) {
                training.handleTargetHit(event.getEntity(), attacker);
            }
            event.setCancelled(true);
            return;
        }
        if (!(event.getEntity() instanceof Player victim)) return;
        if (matches.matchOf(victim.getUniqueId()).isEmpty()) return;
        Player attacker = resolveAttacker(event.getDamager());
        if (attacker == null) {
            // Environmental/mob damage inside a match is ignored for PvP fairness
            event.setCancelled(true);
            return;
        }
        if (matches.matchOf(attacker.getUniqueId()).isEmpty()) {
            event.setCancelled(true);
            return;
        }
        matches.handleDamage(victim, attacker, event.getFinalDamage());
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        event.setKeepInventory(true);
        event.setKeepLevel(true);
        event.setDroppedExp(0);
        event.deathMessage(null);
        matches.handleDeath(victim, victim.getKiller());
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        handleBlockMutation(event.getPlayer(), event.getBlock(), event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        handleBlockMutation(event.getPlayer(), event.getBlock(), event);
    }

    private void handleBlockMutation(Player player, org.bukkit.block.Block block,
                                     org.bukkit.event.Cancellable event) {
        Optional<ArenaManager.ArenaInstance> arena = matches.arenaForPlayer(player.getUniqueId());
        if (arena.isEmpty()) {
            return; // Outside matches: normal world rules apply
        }
        if (arena.get().contains(block.getLocation())) {
            arena.get().recordBlockChange(block);
        } else {
            event.setCancelled(true); // Cross-arena block edits are denied
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getClickedBlock() == null) return;
        Optional<ArenaManager.ArenaInstance> arena = matches.arenaForPlayer(event.getPlayer().getUniqueId());
        if (arena.isPresent() && !arena.get().contains(event.getClickedBlock().getLocation())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onProjectileLaunch(ProjectileLaunchEvent event) {
        if (!(event.getEntity().getShooter() instanceof Player player)) return;
        Optional<ArenaManager.ArenaInstance> arena = matches.arenaForPlayer(player.getUniqueId());
        if (arena.isEmpty()) return;
        long count = event.getEntity().getWorld().getEntities().stream()
                .filter(e -> e instanceof Projectile && arena.get().contains(e.getLocation()))
                .count();
        if (count >= MAX_PROJECTILES_PER_ARENA) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        matchmaking.leaveQueue(event.getPlayer().getUniqueId());
        if (training.isTraining(event.getPlayer().getUniqueId())) {
            training.stop(event.getPlayer());
        }
        matches.handleQuit(event.getPlayer());
        parties.leave(event.getPlayer().getUniqueId());
    }

    private static Player resolveAttacker(Entity damager) {
        if (damager instanceof Player player) return player;
        if (damager instanceof Projectile projectile) {
            ProjectileSource source = projectile.getShooter();
            if (source instanceof Player player) return player;
        }
        return null;
    }
}
