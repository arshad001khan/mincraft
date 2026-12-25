package com.pvpcore.kit;

import com.pvpcore.database.DatabaseManager;
import com.pvpcore.model.*;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.io.File;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Loads configurable kits, validates loadouts, and applies them to players. */
public final class KitManager {
    private final JavaPlugin plugin;
    private final DatabaseManager database;
    private final Map<String, KitDefinition> kits = new LinkedHashMap<>();
    private final Map<UUID, Map<String, Long>> cooldowns = new ConcurrentHashMap<>();

    public KitManager(JavaPlugin plugin, DatabaseManager database) {
        this.plugin = plugin;
        this.database = database;
        loadDefinitions();
    }

    private void loadDefinitions() {
        File file = new File(plugin.getDataFolder(), "kits.yml");
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        if (yaml.getConfigurationSection("kits") == null) {
            generateDefaults(yaml);
            try {
                yaml.save(file);
            } catch (java.io.IOException e) {
                throw new IllegalStateException("Could not write kits.yml", e);
            }
        }
        ConfigurationSection section = yaml.getConfigurationSection("kits");
        if (section == null) return;
        for (String key : section.getKeys(false)) {
            ConfigurationSection k = section.getConfigurationSection(key);
            if (k == null) continue;
            kits.put(key, new KitDefinition(
                    key,
                    k.getString("name", key),
                    GameMode.valueOf(k.getString("mode", "DUELS")),
                    CombatProfile.valueOf(k.getString("combat-profile", "MODERN_1_9")),
                    parseItems(k.getConfigurationSection("items")),
                    parseItems(k.getConfigurationSection("armor")),
                    k.getStringList("potion-effects"),
                    k.getInt("cooldown-seconds", 0),
                    k.getBoolean("enabled", true)));
        }
        database.runAsync(() -> {
            for (KitDefinition kit : kits.values()) {
                database.execute("""
                        INSERT INTO kits (id, name, mode, combat_style, enabled, items_json, armor_json)
                        VALUES (?, ?, ?, ?, ?, ?, ?)
                        ON CONFLICT(id) DO UPDATE SET
                            name = excluded.name, mode = excluded.mode,
                            combat_style = excluded.combat_style,
                            enabled = excluded.enabled,
                            items_json = excluded.items_json,
                            armor_json = excluded.armor_json
                        """,
                        kit.id(), kit.name(), kit.mode().name(), kit.combatProfile().name(),
                        kit.enabled(), String.valueOf(kit.items().size()),
                        String.valueOf(kit.armor().size()));
            }
        }).exceptionally(error -> {
            plugin.getLogger().warning("Could not sync kits to DB: " + error.getMessage());
            return null;
        });
        plugin.getLogger().info("Loaded " + kits.size() + " kit definitions");
    }

    private static List<KitItem> parseItems(ConfigurationSection section) {
        if (section == null) return List.of();
        List<KitItem> result = new ArrayList<>();
        for (String key : section.getKeys(false)) {
            ConfigurationSection item = section.getConfigurationSection(key);
            if (item == null) continue;
            Map<String, Integer> enchants = new LinkedHashMap<>();
            ConfigurationSection enchantSection = item.getConfigurationSection("enchantments");
            if (enchantSection != null) {
                for (String enchantKey : enchantSection.getKeys(false)) {
                    enchants.put(enchantKey, enchantSection.getInt(enchantKey));
                }
            }
            result.add(new KitItem(
                    item.getString("material", "STONE"),
                    Math.max(1, Math.min(64, item.getInt("amount", 1))),
                    Math.max(0, Math.min(40, item.getInt("slot", 0))),
                    Map.copyOf(enchants)));
        }
        return List.copyOf(result);
    }

    private void generateDefaults(YamlConfiguration yaml) {
        yaml.set("kits", null);
        addKit(yaml, "legacy_duel", "Legacy Duel", GameMode.DUELS, CombatProfile.LEGACY_1_8,
                List.of("SPEED:1:180"), "legacy-items");
        addKit(yaml, "modern_duel", "Modern Duel", GameMode.DUELS, CombatProfile.MODERN_1_9,
                List.of(), "modern-items");
        addKit(yaml, "kitpvp_legacy", "KitPvP 1.8", GameMode.KITPVP, CombatProfile.LEGACY_1_8,
                List.of("SPEED:1:180"), "legacy-items");
        addKit(yaml, "kitpvp_modern", "KitPvP 1.9+", GameMode.KITPVP, CombatProfile.MODERN_1_9,
                List.of(), "modern-items");
        addKit(yaml, "crystal", "Crystal", GameMode.CRYSTAL, CombatProfile.MODERN_1_9,
                List.of(), "crystal-items");
        addKit(yaml, "practice_legacy", "Practice 1.8", GameMode.PRACTICE, CombatProfile.LEGACY_1_8,
                List.of(), "legacy-items");
        addKit(yaml, "practice_modern", "Practice 1.9+", GameMode.PRACTICE, CombatProfile.MODERN_1_9,
                List.of(), "modern-items");
    }

    private void addKit(YamlConfiguration yaml, String id, String name, GameMode mode,
                        CombatProfile profile, List<String> effects, String equipment) {
        String prefix = "kits." + id + ".";
        yaml.set(prefix + "name", name);
        yaml.set(prefix + "mode", mode.name());
        yaml.set(prefix + "combat-profile", profile.name());
        yaml.set(prefix + "cooldown-seconds", 0);
        yaml.set(prefix + "enabled", true);
        yaml.set(prefix + "potion-effects", effects);

        boolean legacy = equipment.equals("legacy-items");
        String sword = legacy ? "DIAMOND_SWORD" : "NETHERITE_SWORD";
        String armor = legacy ? "DIAMOND" : "NETHERITE";
        yaml.set(prefix + "items.0.material", sword);
        yaml.set(prefix + "items.0.amount", 1);
        yaml.set(prefix + "items.0.slot", 0);
        yaml.set(prefix + "items.1.material", "GOLDEN_APPLE");
        yaml.set(prefix + "items.1.amount", 2);
        yaml.set(prefix + "items.1.slot", 1);
        yaml.set(prefix + "items.2.material", "ENDER_PEARL");
        yaml.set(prefix + "items.2.amount", 2);
        yaml.set(prefix + "items.2.slot", 2);
        yaml.set(prefix + "items.3.material", "COOKED_BEEF");
        yaml.set(prefix + "items.3.amount", 8);
        yaml.set(prefix + "items.3.slot", 3);
        if (!legacy) {
            yaml.set(prefix + "items.4.material", "SHIELD");
            yaml.set(prefix + "items.4.amount", 1);
            yaml.set(prefix + "items.4.slot", 40);
        }
        if (equipment.equals("crystal-items")) {
            yaml.set(prefix + "items.5.material", "END_CRYSTAL");
            yaml.set(prefix + "items.5.amount", 16);
            yaml.set(prefix + "items.5.slot", 4);
            yaml.set(prefix + "items.6.material", "OBSIDIAN");
            yaml.set(prefix + "items.6.amount", 16);
            yaml.set(prefix + "items.6.slot", 5);
            yaml.set(prefix + "items.7.material", "TOTEM_OF_UNDYING");
            yaml.set(prefix + "items.7.amount", 1);
            yaml.set(prefix + "items.7.slot", 40);
        }
        yaml.set(prefix + "armor.helmet.material", armor + "_HELMET");
        yaml.set(prefix + "armor.helmet.amount", 1);
        yaml.set(prefix + "armor.chest.material", armor + "_CHESTPLATE");
        yaml.set(prefix + "armor.chest.amount", 1);
        yaml.set(prefix + "armor.legs.material", armor + "_LEGGINGS");
        yaml.set(prefix + "armor.legs.amount", 1);
        yaml.set(prefix + "armor.boots.material", armor + "_BOOTS");
        yaml.set(prefix + "armor.boots.amount", 1);
    }

    public Collection<KitDefinition> kits() {
        return kits.values();
    }

    public Optional<KitDefinition> kit(String id) {
        return Optional.ofNullable(kits.get(id));
    }

    /** Select an enabled kit matching mode/combat profile. */
    public Optional<KitDefinition> defaultKit(GameMode mode, CombatProfile profile) {
        return kits.values().stream()
                .filter(k -> k.enabled() && k.mode() == mode && k.combatProfile() == profile)
                .findFirst();
    }

    public boolean canUse(Player player, KitDefinition kit) {
        if (!kit.enabled()) return false;
        if (kit.cooldownSeconds() <= 0) return true;
        Long readyAt = cooldowns.computeIfAbsent(player.getUniqueId(), ignored -> new ConcurrentHashMap<>())
                .get(kit.id());
        return readyAt == null || readyAt <= System.currentTimeMillis();
    }

    public void apply(Player player, KitDefinition kit) {
        PlayerInventory inv = player.getInventory();
        inv.clear();
        player.getActivePotionEffects().forEach(effect -> player.removePotionEffect(effect.getType()));
        for (KitItem item : kit.items()) {
            ItemStack stack = build(item);
            if (stack == null) continue;
            if (item.slot() >= 36) {
                inv.setItem(item.slot(), stack);
            } else {
                inv.setItem(item.slot(), stack);
            }
        }
        for (KitItem item : kit.armor()) {
            ItemStack stack = build(item);
            if (stack == null) continue;
            String material = item.material().toUpperCase(Locale.ROOT);
            if (material.endsWith("_HELMET")) inv.setHelmet(stack);
            else if (material.endsWith("_CHESTPLATE")) inv.setChestplate(stack);
            else if (material.endsWith("_LEGGINGS")) inv.setLeggings(stack);
            else if (material.endsWith("_BOOTS")) inv.setBoots(stack);
        }
        for (String effectSpec : kit.potionEffects()) {
            String[] parts = effectSpec.split(":");
            if (parts.length < 3) continue;
            PotionEffectType type = PotionEffectType.getByName(parts[0]);
            if (type == null) continue;
            try {
                player.addPotionEffect(new PotionEffect(type,
                        Integer.parseInt(parts[2]) * 20, Integer.parseInt(parts[1])));
            } catch (NumberFormatException ignored) {
                // Ignore malformed potion-effect entry
            }
        }
        if (kit.cooldownSeconds() > 0) {
            cooldowns.computeIfAbsent(player.getUniqueId(), ignored -> new ConcurrentHashMap<>())
                    .put(kit.id(), System.currentTimeMillis() + kit.cooldownSeconds() * 1000L);
        }
        player.updateInventory();
    }

    private static ItemStack build(KitItem item) {
        Material material;
        try {
            material = Material.valueOf(item.material().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            Bukkit.getLogger().warning("Unknown kit material: " + item.material());
            return null;
        }
        ItemStack stack = new ItemStack(material, item.amount());
        for (var entry : item.enchantments().entrySet()) {
            Enchantment enchantment = Enchantment.getByKey(NamespacedKey.minecraft(
                    entry.getKey().toLowerCase(Locale.ROOT)));
            if (enchantment != null) {
                stack.addUnsafeEnchantment(enchantment, entry.getValue());
            }
        }
        return stack;
    }
}
