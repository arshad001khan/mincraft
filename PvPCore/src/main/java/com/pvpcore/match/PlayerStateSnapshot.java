package com.pvpcore.match;

import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Complete original player state captured on the main thread before a PvPCore
 * activity modifies the player, and restored exactly once afterwards.
 */
public final class PlayerStateSnapshot {
    private final ItemStack[] inventory;
    private final ItemStack[] armor;
    private final ItemStack offhand;
    private final int heldItemSlot;
    private final Location location;
    private final org.bukkit.GameMode gameMode;
    private final double health;
    private final Double maxHealthBase;
    private final int foodLevel;
    private final float saturation;
    private final float exhaustion;
    private final int level;
    private final float exp;
    private final int totalExperience;
    private final boolean allowFlight;
    private final boolean flying;
    private final float flySpeed;
    private final float walkSpeed;
    private final List<PotionEffect> potionEffects;
    private final int fireTicks;
    private final int freezeTicks;
    private final AtomicBoolean restored = new AtomicBoolean(false);
    private final AttributeInstance maxHealthInstance;

    public PlayerStateSnapshot(Player player) {
        this(player, resolveMaxHealth(player));
    }

    /** Overload for mocked tests where Paper's registry-backed Attribute enum is unavailable. */
    PlayerStateSnapshot(Player player, AttributeInstance maxHealthInstance) {
        this.maxHealthInstance = maxHealthInstance;
        this.inventory = player.getInventory().getContents().clone();
        this.armor = player.getInventory().getArmorContents().clone();
        this.offhand = player.getInventory().getItemInOffHand() == null
                ? null : player.getInventory().getItemInOffHand().clone();
        this.heldItemSlot = player.getInventory().getHeldItemSlot();
        this.location = player.getLocation().clone();
        this.gameMode = player.getGameMode();
        this.health = player.getHealth();
        this.maxHealthBase = maxHealthInstance == null ? null : maxHealthInstance.getBaseValue();
        this.foodLevel = player.getFoodLevel();
        this.saturation = player.getSaturation();
        this.exhaustion = player.getExhaustion();
        this.level = player.getLevel();
        this.exp = player.getExp();
        this.totalExperience = player.getTotalExperience();
        this.allowFlight = player.getAllowFlight();
        this.flying = player.isFlying();
        this.flySpeed = player.getFlySpeed();
        this.walkSpeed = player.getWalkSpeed();
        this.potionEffects = new ArrayList<>(player.getActivePotionEffects());
        this.fireTicks = player.getFireTicks();
        this.freezeTicks = player.getFreezeTicks();
    }

    /** Restore all captured state on the main thread; no-op after first call. */
    public boolean restore(Player player) {
        if (!restored.compareAndSet(false, true)) return false;
        player.getInventory().setContents(inventory);
        player.getInventory().setArmorContents(armor);
        player.getInventory().setItemInOffHand(offhand);
        player.getInventory().setHeldItemSlot(heldItemSlot);
        for (PotionEffect effect : new ArrayList<>(player.getActivePotionEffects())) {
            player.removePotionEffect(effect.getType());
        }
        for (PotionEffect effect : potionEffects) {
            player.addPotionEffect(effect);
        }
        if (maxHealthBase != null && maxHealthInstance != null) {
            maxHealthInstance.setBaseValue(maxHealthBase);
            if (player.getHealth() > maxHealthBase) {
                player.setHealth(maxHealthBase);
            }
        }
        player.setHealth(Math.min(health, maxHealthBase == null ? health : maxHealthBase));
        player.setFoodLevel(foodLevel);
        player.setSaturation(saturation);
        player.setExhaustion(exhaustion);
        player.setLevel(level);
        player.setExp(exp);
        player.setTotalExperience(totalExperience);
        player.setGameMode(gameMode);
        player.setAllowFlight(allowFlight);
        player.setFlying(flying);
        player.setFlySpeed(flySpeed);
        player.setWalkSpeed(walkSpeed);
        player.setFireTicks(fireTicks);
        player.setFreezeTicks(freezeTicks);
        player.teleport(location);
        player.updateInventory();
        return true;
    }

    public boolean isRestored() {
        return restored.get();
    }

    private static AttributeInstance resolveMaxHealth(Player player) {
        try {
            return player.getAttribute(Attribute.MAX_HEALTH);
        } catch (LinkageError | RuntimeException ignored) {
            // Paper registries are unavailable in mocked unit tests.
            return null;
        }
    }
}
