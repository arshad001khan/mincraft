package com.pvpcore.kit;

import com.pvpcore.config.ConfigurationManager;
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

/** Validated modular kit registry with safe replacement, permissions, and cooldowns. */
public final class KitManager {
    private final JavaPlugin plugin;
    private final DatabaseManager database;
    private final ConfigurationManager.Settings settings;
    private final Map<String, KitDefinition> kits = new LinkedHashMap<>();
    private final List<String> lastValidationErrors = new ArrayList<>();
    private final Map<UUID, Map<String, Long>> cooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, InventorySnapshot> snapshots = new ConcurrentHashMap<>();
    private final Map<UUID, String> activeKitByPlayer = new ConcurrentHashMap<>();
    private final java.util.function.BiFunction<Material, Integer, ItemStack> itemFactory;

    public KitManager(JavaPlugin plugin, DatabaseManager database, ConfigurationManager.Settings settings) {
        this(plugin, database, settings, ItemStack::new);
    }

    /** Overload for mocked unit tests; production always uses ItemStack::new. */
    KitManager(JavaPlugin plugin, DatabaseManager database, ConfigurationManager.Settings settings,
               java.util.function.BiFunction<Material, Integer, ItemStack> itemFactory) {
        this.plugin = plugin;
        this.database = database;
        this.settings = settings;
        this.itemFactory = itemFactory;
        reload();
    }

    public synchronized List<String> reload() {
        lastValidationErrors.clear();
        File file = new File(plugin.getDataFolder(), "kits.yml");
        if (!file.exists()) {
            try {
                plugin.getDataFolder().mkdirs();
                YamlConfiguration defaults = new YamlConfiguration();
                populateDefaults(defaults);
                defaults.save(file);
            } catch (java.io.IOException e) {
                throw new IllegalStateException("Could not write kits.yml", e);
            }
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection section = yaml.getConfigurationSection("kits");
        if (section == null) {
            String message = "kits.yml has no 'kits' section; no kits loaded";
            lastValidationErrors.add(message);
            plugin.getLogger().severe(message);
            kits.clear();
            return List.copyOf(lastValidationErrors);
        }

        Map<String, KitDefinition> parsed = new LinkedHashMap<>();
        for (String key : section.getKeys(false)) {
            ConfigurationSection k = section.getConfigurationSection(key);
            if (k == null) continue;
            Set<GameMode> modes = EnumSet.noneOf(GameMode.class);
            for (String mode : k.getStringList("supported-modes")) {
                try {
                    modes.add(GameMode.valueOf(mode.toUpperCase(Locale.ROOT)));
                } catch (IllegalArgumentException e) {
                    lastValidationErrors.add("kit '" + key + "': invalid mode '" + mode + "'");
                }
            }
            CombatProfile profile = null;
            String profileName = k.getString("combat-profile");
            if (profileName != null && !profileName.isBlank()) {
                try {
                    profile = CombatProfile.valueOf(profileName.toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException e) {
                    lastValidationErrors.add("kit '" + key + "': invalid combat-profile '" + profileName + "'");
                }
            }
            KitDefinition def = new KitDefinition(
                    key,
                    k.getString("name", key),
                    Set.copyOf(modes),
                    profile,
                    k.getString("permission", "pvpcore.kit." + key),
                    k.getInt("cooldown-seconds", 0),
                    k.getBoolean("enabled", true),
                    parseItems(k.getConfigurationSection("items")),
                    parseItems(k.getConfigurationSection("armor")),
                    parseItems(k.getConfigurationSection("offhand")),
                    k.getStringList("potion-effects"));
            KitValidator.ValidationResult result = KitValidator.validate(def,
                    name -> Material.getMaterial(name.toUpperCase(Locale.ROOT)) != null);
            if (!result.valid()) {
                lastValidationErrors.addAll(result.errors());
                result.errors().forEach(plugin.getLogger()::severe);
                continue;
            }
            parsed.put(key, def);
        }
        kits.clear();
        kits.putAll(parsed);
        plugin.getLogger().info("Loaded " + kits.size() + " valid kits"
                + (lastValidationErrors.isEmpty() ? ""
                : " (" + lastValidationErrors.size() + " invalid entries rejected)"));
        syncDefinitionsToDatabase();
        return List.copyOf(lastValidationErrors);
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
                    item.getString("material", ""),
                    item.getInt("amount", 1),
                    item.getInt("slot", 0),
                    Map.copyOf(enchants)));
        }
        return List.copyOf(result);
    }

    private void syncDefinitionsToDatabase() {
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
                        kit.id(), kit.name(),
                        kit.modes().iterator().next().name(),
                        kit.combatProfile() == null ? "ANY" : kit.combatProfile().name(),
                        kit.enabled(),
                        String.valueOf(kit.items().size()),
                        String.valueOf(kit.armor().size()));
            }
        }).exceptionally(error -> {
            plugin.getLogger().warning("Could not sync kits to DB: " + error.getMessage());
            return null;
        });
    }

    /** Conservative documented defaults; all values are editable in kits.yml. */
    private void populateDefaults(YamlConfiguration yaml) {
        yaml.set("kits", null);
        addKit(yaml, "classic", "Classic PvP", Set.of(GameMode.DUELS, GameMode.KITPVP),
                CombatProfile.LEGACY_1_8, "pvpcore.kit.classic", 0,
                equipment("DIAMOND_SWORD", "DIAMOND", 2, 2, 8, 0, 0, 0, "SPEED:1:180"));
        addKit(yaml, "sword", "Sword PvP", Set.of(GameMode.DUELS, GameMode.PRACTICE),
                CombatProfile.LEGACY_1_8, "pvpcore.kit.sword", 0,
                equipment("DIAMOND_SWORD", "DIAMOND", 2, 0, 8, 0, 0, 0, "SPEED:1:180"));
        addKit(yaml, "axe", "Axe PvP", Set.of(GameMode.DUELS, GameMode.KITPVP),
                CombatProfile.MODERN_1_9, "pvpcore.kit.axe", 0,
                equipment("NETHERITE_AXE", "NETHERITE", 2, 0, 8, 0, 1, 0, ""));
        addKit(yaml, "crystal", "Crystal PvP", Set.of(GameMode.CRYSTAL),
                CombatProfile.MODERN_1_9, "pvpcore.kit.crystal", 0,
                equipment("NETHERITE_SWORD", "NETHERITE", 2, 4, 8, 16, 0, 1, ""));
        addKit(yaml, "uhc", "UHC", Set.of(GameMode.DUELS, GameMode.KITPVP),
                CombatProfile.MODERN_1_9, "pvpcore.kit.uhc", 0,
                equipment("DIAMOND_SWORD", "DIAMOND", 1, 0, 8, 0, 0, 0, ""));
        addKit(yaml, "nodebuff", "NoDebuff", Set.of(GameMode.DUELS, GameMode.PRACTICE),
                CombatProfile.LEGACY_1_8, "pvpcore.kit.nodebuff", 0,
                equipment("DIAMOND_SWORD", "DIAMOND", 0, 0, 8, 0, 0, 0, "SPEED:2:180"));
        addKit(yaml, "combo", "Combo", Set.of(GameMode.PRACTICE),
                CombatProfile.LEGACY_1_8, "pvpcore.kit.combo", 0,
                equipment("DIAMOND_SWORD", "DIAMOND", 0, 0, 16, 0, 0, 0, ""));
        addKit(yaml, "boxing", "Boxing", Set.of(GameMode.DUELS, GameMode.PRACTICE),
                CombatProfile.LEGACY_1_8, "pvpcore.kit.boxing", 0,
                equipment("NONE", "DIAMOND", 0, 0, 0, 0, 0, 0, "STRENGTH:0:180"));
        addKit(yaml, "sumo", "Sumo", Set.of(GameMode.DUELS, GameMode.PRACTICE),
                CombatProfile.LEGACY_1_8, "pvpcore.kit.sumo", 0,
                equipment("NONE", "NONE", 0, 4, 4, 0, 0, 0, ""));
    }

    private record DefaultEquipment(String weapon, String armorTier, int goldenApples,
                                    int enderPearls, int food, int endCrystals,
                                    int obsidian, int totems, String effects) {
    }

    private static DefaultEquipment equipment(String weapon, String armorTier, int goldenApples,
                                              int enderPearls, int food, int endCrystals,
                                              int obsidian, int totems, String effects) {
        return new DefaultEquipment(weapon, armorTier, goldenApples, enderPearls, food,
                endCrystals, obsidian, totems, effects);
    }

    private void addKit(YamlConfiguration yaml, String id, String name, Set<GameMode> modes,
                        CombatProfile profile, String permission, int cooldown,
                        DefaultEquipment eq) {
        String prefix = "kits." + id + ".";
        yaml.set(prefix + "name", name);
        yaml.set(prefix + "supported-modes", modes.stream().map(Enum::name).toList());
        yaml.set(prefix + "combat-profile", profile.name());
        yaml.set(prefix + "permission", permission);
        yaml.set(prefix + "cooldown-seconds", cooldown);
        yaml.set(prefix + "enabled", true);
        yaml.set(prefix + "potion-effects", eq.effects().isBlank()
                ? List.of() : List.of(eq.effects().split(",")));
        int slot = 0;
        if (!eq.weapon().equals("NONE")) {
            setItem(yaml, prefix + "items." + slot, eq.weapon(), 1, slot);
            slot++;
        }
        if (eq.goldenApples() > 0) {
            setItem(yaml, prefix + "items." + slot, "GOLDEN_APPLE", eq.goldenApples(), slot);
            slot++;
        }
        if (eq.enderPearls() > 0) {
            setItem(yaml, prefix + "items." + slot, "ENDER_PEARL", eq.enderPearls(), slot);
            slot++;
        }
        if (eq.food() > 0) {
            setItem(yaml, prefix + "items." + slot, "COOKED_BEEF", eq.food(), slot);
            slot++;
        }
        if (eq.endCrystals() > 0) {
            setItem(yaml, prefix + "items." + slot, "END_CRYSTAL", eq.endCrystals(), slot);
            slot++;
        }
        if (eq.obsidian() > 0) {
            setItem(yaml, prefix + "items." + slot, "OBSIDIAN", eq.obsidian(), slot);
            slot++;
        }
        if (profile == CombatProfile.MODERN_1_9 && eq.totems() == 0) {
            setOffhand(yaml, prefix + "offhand.shield", "SHIELD", 1);
        }
        if (eq.totems() > 0) {
            setOffhand(yaml, prefix + "offhand.totem", "TOTEM_OF_UNDYING", eq.totems());
        }
        if (!eq.armorTier().equals("NONE")) {
            setItem(yaml, prefix + "armor.helmet", eq.armorTier() + "_HELMET", 1, 39);
            setItem(yaml, prefix + "armor.chestplate", eq.armorTier() + "_CHESTPLATE", 1, 38);
            setItem(yaml, prefix + "armor.leggings", eq.armorTier() + "_LEGGINGS", 1, 37);
            setItem(yaml, prefix + "armor.boots", eq.armorTier() + "_BOOTS", 1, 36);
        }
    }

    private static void setItem(YamlConfiguration yaml, String prefix, String material,
                                int amount, int slot) {
        yaml.set(prefix + ".material", material);
        yaml.set(prefix + ".amount", amount);
        yaml.set(prefix + ".slot", slot);
    }

    private static void setOffhand(YamlConfiguration yaml, String prefix, String material, int amount) {
        yaml.set(prefix + ".material", material);
        yaml.set(prefix + ".amount", amount);
        yaml.set(prefix + ".slot", 40);
    }

    public Collection<KitDefinition> kits() {
        return kits.values();
    }

    public Optional<KitDefinition> kit(String id) {
        return Optional.ofNullable(kits.get(id));
    }

    public List<String> lastValidationErrors() {
        return List.copyOf(lastValidationErrors);
    }

    public List<KitDefinition> kitsForMode(GameMode mode) {
        return kits.values().stream().filter(kit -> KitValidator.appliesTo(kit, mode)).toList();
    }

    public Optional<KitDefinition> defaultKit(GameMode mode, CombatProfile profile) {
        return kits.values().stream()
                .filter(kit -> KitValidator.matches(kit, mode, profile))
                .findFirst();
    }

    public Optional<String> activeKit(UUID uuid) {
        return Optional.ofNullable(activeKitByPlayer.get(uuid));
    }

    public boolean canUse(Player player, KitDefinition kit) {
        if (!kit.enabled()) return false;
        if (!player.hasPermission(kit.permission()) && !player.hasPermission("pvpcore.admin")) return false;
        if (kit.cooldownSeconds() <= 0) return true;
        Long readyAt = cooldowns.computeIfAbsent(player.getUniqueId(), ignored -> new ConcurrentHashMap<>())
                .get(kit.id());
        return readyAt == null || readyAt <= System.currentTimeMillis();
    }

    public record KitApplyResult(boolean success, String error) {
        public static KitApplyResult ok() { return new KitApplyResult(true, null); }
        public static KitApplyResult fail(String error) { return new KitApplyResult(false, error); }
    }

    /** Snapshot the player's prior loadout before the first kit is applied. */
    public void snapshot(Player player) {
        snapshots.computeIfAbsent(player.getUniqueId(), ignored -> new InventorySnapshot(player));
    }

    /** Apply a kit, replacing any previously applied kit safely. */
    public KitApplyResult apply(Player player, KitDefinition kit) {
        if (!kit.enabled()) return KitApplyResult.fail("Kit is disabled");
        if (!kit.modes().isEmpty() && !player.hasPermission(kit.permission())
                && !player.hasPermission("pvpcore.admin")) {
            return KitApplyResult.fail("Missing permission: " + kit.permission());
        }
        if (!canUse(player, kit)) return KitApplyResult.fail("Kit is on cooldown");

        snapshot(player);
        PlayerInventory inv = player.getInventory();
        inv.clear();
        player.getActivePotionEffects().forEach(effect -> player.removePotionEffect(effect.getType()));
        for (KitItem item : kit.items()) {
            ItemStack stack = build(item);
            if (stack != null) inv.setItem(item.slot(), stack);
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
        for (KitItem item : kit.offhand()) {
            ItemStack stack = build(item);
            if (stack != null) inv.setItem(40, stack);
        }
        for (String spec : kit.potionEffects()) {
            String[] parts = spec.split(":");
            if (parts.length != 3) continue;
            PotionEffectType type = PotionEffectType.getByName(parts[0]);
            if (type == null) continue;
            try {
                player.addPotionEffect(new PotionEffect(type,
                        Integer.parseInt(parts[2]) * 20, Integer.parseInt(parts[1])));
            } catch (NumberFormatException ignored) {
                // Validator rejects malformed specs on load
            }
        }
        if (kit.cooldownSeconds() > 0) {
            cooldowns.computeIfAbsent(player.getUniqueId(), ignored -> new ConcurrentHashMap<>())
                    .put(kit.id(), System.currentTimeMillis() + kit.cooldownSeconds() * 1000L);
        }
        activeKitByPlayer.put(player.getUniqueId(), kit.id());
        player.updateInventory();
        return KitApplyResult.ok();
    }

    /** Remove a previously applied kit and restore the player's original loadout. */
    public void remove(Player player) {
        activeKitByPlayer.remove(player.getUniqueId());
        InventorySnapshot snapshot = snapshots.remove(player.getUniqueId());
        if (snapshot == null) return;
        player.getInventory().setContents(snapshot.contents());
        player.getInventory().setArmorContents(snapshot.armor());
        player.getActivePotionEffects().forEach(effect -> player.removePotionEffect(effect.getType()));
        for (PotionEffect effect : snapshot.effects()) {
            player.addPotionEffect(effect);
        }
        player.updateInventory();
    }

    /** Discard a kit-level snapshot when MatchManager owns full player-state restoration. */
    public void clearSnapshot(UUID uuid) {
        snapshots.remove(uuid);
        activeKitByPlayer.remove(uuid);
    }

    public void forgetPlayer(UUID uuid) {
        clearSnapshot(uuid);
        cooldowns.remove(uuid);
    }

    private ItemStack build(KitItem item) {
        Material material = Material.getMaterial(item.material().toUpperCase(Locale.ROOT));
        if (material == null) {
            Bukkit.getLogger().warning("Unknown kit material: " + item.material());
            return null;
        }
        ItemStack stack = itemFactory.apply(material, item.amount());
        if (item.enchantments() != null) {
            for (var entry : item.enchantments().entrySet()) {
                Enchantment enchantment = Enchantment.getByKey(
                        NamespacedKey.minecraft(entry.getKey().toLowerCase(Locale.ROOT)));
                if (enchantment != null) {
                    stack.addUnsafeEnchantment(enchantment, entry.getValue());
                }
            }
        }
        return stack;
    }

    private record InventorySnapshot(ItemStack[] contents, ItemStack[] armor,
                                     List<PotionEffect> effects) {
        InventorySnapshot(Player player) {
            this(player.getInventory().getContents().clone(),
                    player.getInventory().getArmorContents().clone(),
                    List.copyOf(player.getActivePotionEffects()));
        }
    }
}
