package com.pvpcore.match;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Mocked player-state snapshot tests — no live Paper server required. */
@Tag("mock")
class PlayerStateSnapshotTest {
    @Test
    void capturesAndRestoresFullStateExactlyOnce() {
        Player player = mock(Player.class);
        PlayerInventory inventory = mock(PlayerInventory.class);
        AttributeInstance maxHealth = mock(AttributeInstance.class);
        Location originalLocation = mock(Location.class);
        when(originalLocation.clone()).thenReturn(originalLocation);
        ItemStack offhand = mock(ItemStack.class);
        when(offhand.clone()).thenReturn(offhand);
        PotionEffect effect = mock(PotionEffect.class);

        when(player.getInventory()).thenReturn(inventory);
        when(inventory.getContents()).thenReturn(new ItemStack[41]);
        when(inventory.getArmorContents()).thenReturn(new ItemStack[4]);
        when(inventory.getItemInOffHand()).thenReturn(offhand);
        when(inventory.getHeldItemSlot()).thenReturn(3);
        when(player.getLocation()).thenReturn(originalLocation);
        when(player.getGameMode()).thenReturn(org.bukkit.GameMode.CREATIVE);

        when(maxHealth.getBaseValue()).thenReturn(20.0);
        when(player.getHealth()).thenReturn(18.5);
        when(player.getFoodLevel()).thenReturn(14);
        when(player.getSaturation()).thenReturn(3.5F);
        when(player.getExhaustion()).thenReturn(1.25F);
        when(player.getLevel()).thenReturn(17);
        when(player.getExp()).thenReturn(0.4F);
        when(player.getTotalExperience()).thenReturn(1234);
        when(player.getAllowFlight()).thenReturn(true);
        when(player.isFlying()).thenReturn(true);
        when(player.getFlySpeed()).thenReturn(0.08F);
        when(player.getWalkSpeed()).thenReturn(0.22F);
        when(player.getActivePotionEffects()).thenReturn(List.of(effect));
        when(player.getFireTicks()).thenReturn(40);
        when(player.getFreezeTicks()).thenReturn(10);

        PlayerStateSnapshot snapshot = new PlayerStateSnapshot(player, maxHealth);

        assertTrue(snapshot.restore(player));
        assertFalse(snapshot.restore(player)); // prevent duplicate restoration

        verify(inventory, times(1)).setContents(any(ItemStack[].class));
        verify(inventory, times(1)).setArmorContents(any(ItemStack[].class));
        verify(inventory, times(1)).setItemInOffHand(offhand);
        verify(inventory, times(1)).setHeldItemSlot(3);
        verify(maxHealth, times(1)).setBaseValue(20.0);
        verify(player, times(1)).setHealth(18.5);
        verify(player, times(1)).setFoodLevel(14);
        verify(player, times(1)).setSaturation(3.5F);
        verify(player, times(1)).setExhaustion(1.25F);
        verify(player, times(1)).setLevel(17);
        verify(player, times(1)).setExp(0.4F);
        verify(player, times(1)).setTotalExperience(1234);
        verify(player, times(1)).setGameMode(org.bukkit.GameMode.CREATIVE);
        verify(player, times(1)).setAllowFlight(true);
        verify(player, times(1)).setFlying(true);
        verify(player, times(1)).setFlySpeed(0.08F);
        verify(player, times(1)).setWalkSpeed(0.22F);
        verify(player, times(1)).setFireTicks(40);
        verify(player, times(1)).setFreezeTicks(10);
        verify(player, times(1)).addPotionEffect(effect);
        verify(player, times(1)).teleport(originalLocation);
    }
}
