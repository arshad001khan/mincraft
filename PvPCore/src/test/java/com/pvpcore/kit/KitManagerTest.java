package com.pvpcore.kit;

import com.pvpcore.config.ConfigurationManager;
import com.pvpcore.database.DatabaseManager;
import com.pvpcore.model.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Mocked Player/Inventory tests — no live Paper server required. */
@Tag("mock")
class KitManagerTest {
    @TempDir
    Path tempDir;

    private static ConfigurationManager.Settings settings() {
        return new ConfigurationManager.Settings("db", 2, 128, 5, 300, 250, 96, 2, false,
                1000, 32, 10, 64, "MEAN", 15, 120,
                Map.of("BRONZE", 0, "SILVER", 800, "GOLD", 1000,
                        "PLATINUM", 1200, "DIAMOND", 1400, "MASTER", 1600),
                Map.of(), true, false,
                Map.of("MODERN_1_9", "new", "LEGACY_1_8", "old"), "[PvPCore] ");
    }

    private KitManager manager() throws Exception {
        String yaml = """
                kits:
                  classic:
                    name: Classic
                    supported-modes: [DUELS]
                    combat-profile: LEGACY_1_8
                    permission: pvpcore.kit.classic
                    cooldown-seconds: 5
                    enabled: true
                    potion-effects: []
                    items:
                      sword: {material: DIAMOND_SWORD, amount: 1, slot: 0}
                    armor:
                      helmet: {material: DIAMOND_HELMET, amount: 1, slot: 39}
                    offhand: {}
                  broken:
                    name: Broken
                    supported-modes: [DUELS]
                    combat-profile: MODERN_1_9
                    permission: pvpcore.kit.broken
                    cooldown-seconds: 0
                    enabled: true
                    potion-effects: []
                    items:
                      invalid: {material: NOT_A_REAL_MATERIAL, amount: 1, slot: 0}
                    armor: {}
                    offhand: {}
                """;
        Files.writeString(tempDir.resolve("kits.yml"), yaml);
        JavaPlugin plugin = mock(JavaPlugin.class);
        when(plugin.getDataFolder()).thenReturn(tempDir.toFile());
        when(plugin.getLogger()).thenReturn(Logger.getLogger("PvPCoreTest"));
        DatabaseManager db = mock(DatabaseManager.class);
        doAnswer(inv -> {
            ((Runnable) inv.getArgument(0)).run();
            return CompletableFuture.completedFuture(null);
        }).when(db).runAsync(any(Runnable.class));
        return new KitManager(plugin, db, settings(), (material, amount) -> mock(ItemStack.class));
    }

    @Test
    void loadsValidKitsAndRejectsInvalidDefinitions() throws Exception {
        KitManager manager = manager();
        assertEquals(1, manager.kits().size());
        assertTrue(manager.kit("classic").isPresent());
        assertTrue(manager.kit("broken").isEmpty());
        assertTrue(manager.lastValidationErrors().stream()
                .anyMatch(e -> e.contains("unknown material")));
    }

    @Test
    void permissionAndCooldownAreEnforced() throws Exception {
        KitManager manager = manager();
        KitDefinition kit = manager.kit("classic").orElseThrow();
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.hasPermission("pvpcore.kit.classic")).thenReturn(false);
        assertFalse(manager.canUse(player, kit));
        when(player.hasPermission("pvpcore.kit.classic")).thenReturn(true);
        assertTrue(manager.canUse(player, kit));
        when(player.hasPermission("pvpcore.admin")).thenReturn(true);
    }

    @Test
    void applyAndRemoveRestorePreviousLoadout() throws Exception {
        KitManager manager = manager();
        KitDefinition kit = manager.kit("classic").orElseThrow();
        Player player = mock(Player.class);
        PlayerInventory inventory = mock(PlayerInventory.class);
        UUID uuid = UUID.randomUUID();
        ItemStack[] original = new ItemStack[41];
        ItemStack[] originalArmor = new ItemStack[4];
        when(player.getUniqueId()).thenReturn(uuid);
        when(player.hasPermission("pvpcore.kit.classic")).thenReturn(true);
        when(player.getInventory()).thenReturn(inventory);
        when(inventory.getContents()).thenReturn(original.clone());
        when(inventory.getArmorContents()).thenReturn(originalArmor.clone());
        when(player.getActivePotionEffects()).thenReturn(List.of());

        assertEquals(KitManager.KitApplyResult.ok(), manager.apply(player, kit));
        verify(inventory).clear();
        verify(inventory).setItem(eq(0), any(ItemStack.class));
        verify(inventory).setHelmet(any(ItemStack.class));
        assertEquals("classic", manager.activeKit(uuid).orElseThrow());
        assertFalse(manager.canUse(player, kit)); // cooldown active

        manager.remove(player);
        verify(inventory).setContents(original);
        verify(inventory).setArmorContents(originalArmor);
        assertTrue(manager.activeKit(uuid).isEmpty());
    }
}
