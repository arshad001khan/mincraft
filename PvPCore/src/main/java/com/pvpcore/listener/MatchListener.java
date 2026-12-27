package com.pvpcore.listener;

import com.pvpcore.arena.ArenaManager;
import com.pvpcore.config.ConfigurationManager;
import com.pvpcore.match.MatchManager;
import com.pvpcore.matchmaking.MatchmakingManager;
import com.pvpcore.party.PartyManager;
import com.pvpcore.practice.TrainingManager;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.projectiles.ProjectileSource;

import java.util.Optional;
import java.util.UUID;

/** Enforces match isolation, arena diff capture (including explosions), and entity caps. */
public final class MatchListener implements Listener {
    private final NamespacedKey crystalOwnerKey;
    private final ConfigurationManager.Settings settings;
    private final MatchManager matches;
    private final MatchmakingManager matchmaking;
    private final PartyManager parties;
    private final TrainingManager training;

    public MatchListener(org.bukkit.plugin.java.JavaPlugin plugin,
                         ConfigurationManager.Settings settings,
                         MatchManager matches, MatchmakingManager matchmaking,
                         PartyManager parties, TrainingManager training) {
        this.crystalOwnerKey = new NamespacedKey(plugin, "crystal_owner");
        this.settings = settings;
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
            // Unattributed environmental/mob damage is ignored for PvP fairness.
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

    private void handleBlockMutation(Player player, Block block,
                                     org.bukkit.event.Cancellable event) {
        Optional<ArenaManager.ArenaInstance> arena = matches.arenaForPlayer(player.getUniqueId());
        if (arena.isEmpty()) return;
        if (arena.get().contains(block.getLocation())) {
            arena.get().recordBlockChange(block);
        } else {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent event) {
        for (ArenaManager.ArenaInstance arena : matches.activeArenas()) {
            if (arena.contains(event.getLocation())) {
                for (Block block : event.blockList()) {
                    arena.recordBlockChange(block.getLocation(), block.getBlockData());
                }
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityPlace(EntityPlaceEvent event) {
        if (!(event.getEntity() instanceof EnderCrystal)) return;
        Player player = event.getPlayer();
        if (matches.matchOf(player.getUniqueId()).isEmpty()) return;
        event.getEntity().getPersistentDataContainer()
                .set(crystalOwnerKey, PersistentDataType.STRING, player.getUniqueId().toString());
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
        if (count >= settings.maxProjectilesPerArena()) {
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

    private Player resolveAttacker(Entity damager) {
        if (damager instanceof Player player) return player;
        if (damager instanceof EnderCrystal crystal) {
            String owner = crystal.getPersistentDataContainer()
                    .get(crystalOwnerKey, PersistentDataType.STRING);
            if (owner != null) {
                try {
                    return BukkitHolder.player(UUID.fromString(owner));
                } catch (IllegalArgumentException ignored) {
                    return null;
                }
            }
            return null;
        }
        if (damager instanceof Projectile projectile) {
            ProjectileSource source = projectile.getShooter();
            if (source instanceof Player player) return player;
        }
        return null;
    }

    private static final class BukkitHolder {
        static Player player(UUID uuid) {
            return org.bukkit.Bukkit.getPlayer(uuid);
        }
    }
}
