package com.pvpcore.practice;

import com.pvpcore.arena.ArenaManager;
import com.pvpcore.config.ConfigurationManager;
import com.pvpcore.integration.IntegrationAdapter;
import com.pvpcore.kit.KitManager;
import com.pvpcore.model.*;
import com.pvpcore.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Isolated combo/aim training arenas with respawning targets and no ELO impact. */
public final class TrainingManager {
    private final JavaPlugin plugin;
    private final ConfigurationManager.Settings settings;
    private final ArenaManager arenas;
    private final KitManager kits;
    private final IntegrationAdapter integration;
    private final NamespacedKey dummyKey;

    private final Map<UUID, ArenaManager.ArenaInstance> arenasByPlayer = new ConcurrentHashMap<>();
    private final Map<UUID, Entity> targetsByPlayer = new ConcurrentHashMap<>();
    private final Map<UUID, ItemStack[]> inventories = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> hits = new ConcurrentHashMap<>();

    public TrainingManager(JavaPlugin plugin, ConfigurationManager.Settings settings,
                           ArenaManager arenas, KitManager kits, IntegrationAdapter integration) {
        this.plugin = plugin;
        this.settings = settings;
        this.arenas = arenas;
        this.kits = kits;
        this.integration = integration;
        this.dummyKey = new NamespacedKey(plugin, "training_dummy");
    }

    public boolean isTrainingTarget(Entity entity) {
        return entity.getPersistentDataContainer().has(dummyKey, PersistentDataType.BYTE);
    }

    public boolean start(Player player, QueueType type, CombatProfile profile) {
        if (type != QueueType.TRAINING_COMBO && type != QueueType.TRAINING_AIM) return false;
        if (arenasByPlayer.containsKey(player.getUniqueId())) {
            Messages.send(player, settings.prefix(), "<red>Leave training first.</red>");
            return false;
        }
        var arenaOpt = arenas.allocate(ArenaFormat.TRAINING, GameMode.PRACTICE, profile, 1);
        if (arenaOpt.isEmpty()) {
            Messages.send(player, settings.prefix(), "<red>No free training arena for this combat style.</red>");
            return false;
        }
        ArenaManager.ArenaInstance arena = arenaOpt.get();
        if (integration.isCombatProfileRequired() && !integration.supportsProfile(profile)) {
            Messages.send(player, settings.prefix(), "<red>Required combat profile unavailable.</red>");
            arenas.release(arena);
            return false;
        }
        arenasByPlayer.put(player.getUniqueId(), arena);
        inventories.put(player.getUniqueId(), player.getInventory().getContents().clone());
        if (!integration.applyCombatProfile(player, profile)
                && integration.isCombatProfileRequired()) {
            Messages.send(player, settings.prefix(), "<red>Required combat profile unavailable.</red>");
            stop(player);
            return false;
        }
        kits.defaultKit(GameMode.PRACTICE, profile).ifPresent(kit -> kits.apply(player, kit));
        player.teleport(arena.definition().spawns().getFirst().toLocation());
        hits.put(player.getUniqueId(), 0);
        spawnTarget(player, arena, type);
        Messages.send(player, settings.prefix(),
                "<green>" + (type == QueueType.TRAINING_COMBO ? "Combo" : "Aim")
                        + " training started (" + profile + "). Use /pvpcore leave to exit.</green>");
        return true;
    }

    private void spawnTarget(Player player, ArenaManager.ArenaInstance arena, QueueType type) {
        ArenaDefinition def = arena.definition();
        Location loc = new Location(player.getWorld(),
                def.minX() + 20, def.minY() + 4, def.minZ() + 10);
        Entity target;
        if (type == QueueType.TRAINING_COMBO) {
            Zombie zombie = player.getWorld().spawn(loc, Zombie.class);
            zombie.setAI(false);
            zombie.setCustomName("Training Dummy");
            zombie.setCustomNameVisible(true);
            zombie.setMaxHealth(200.0);
            zombie.setHealth(200.0);
            target = zombie;
        } else {
            ArmorStand stand = player.getWorld().spawn(loc, ArmorStand.class);
            stand.setSmall(true);
            stand.setMarker(true);
            stand.setCustomName("Aim Target");
            stand.setCustomNameVisible(true);
            target = stand;
        }
        target.getPersistentDataContainer().set(dummyKey, PersistentDataType.BYTE, (byte) 1);
        targetsByPlayer.put(player.getUniqueId(), target);
    }

    public void handleTargetHit(Entity target, Player attacker) {
        UUID uuid = attacker.getUniqueId();
        if (!isTrainingTarget(target) || !targetsByPlayer.getOrDefault(uuid, target).equals(target)) return;
        int count = hits.merge(uuid, 1, Integer::sum);
        Messages.send(attacker, settings.prefix(), "<yellow>Hit " + count + "</yellow> <gray>(no ELO affected)</gray>");
        ArenaManager.ArenaInstance arena = arenasByPlayer.get(uuid);
        if (arena == null) return;
        ArenaDefinition def = arena.definition();
        Location current = target.getLocation();
        int newZ = def.minZ() + 5 + (count * 7) % Math.max(1, (def.maxZ() - def.minZ() - 10));
        int newX = def.minX() + 10 + (count * 11) % Math.max(1, (def.maxX() - def.minX() - 20));
        current.setX(newX);
        current.setZ(newZ);
        target.teleport(current);
        if (target instanceof LivingEntity living) {
            living.setHealth(living.getMaxHealth());
        }
    }

    public void stop(Player player) {
        UUID uuid = player.getUniqueId();
        ArenaManager.ArenaInstance arena = arenasByPlayer.remove(uuid);
        Entity target = targetsByPlayer.remove(uuid);
        if (target != null && !target.isDead()) target.remove();
        hits.remove(uuid);
        ItemStack[] contents = inventories.remove(uuid);
        if (contents != null) player.getInventory().setContents(contents);
        integration.restoreCombatProfile(player);
        player.teleport(Bukkit.getWorlds().getFirst().getSpawnLocation());
        if (arena != null) {
            plugin.getServer().getScheduler().runTask(plugin, () -> arenas.release(arena));
        }
    }

    public boolean isTraining(UUID uuid) {
        return arenasByPlayer.containsKey(uuid);
    }
}
