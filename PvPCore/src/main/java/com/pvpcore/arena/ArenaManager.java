package com.pvpcore.arena;

import com.pvpcore.database.DatabaseManager;
import com.pvpcore.model.*;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Arena registry, slot allocation, and bounded per-tick block-diff arena resets. */
public final class ArenaManager {
    private static final int RESET_BLOCKS_PER_TICK = 250;

    private final JavaPlugin plugin;
    private final DatabaseManager database;
    private final Map<String, ArenaDefinition> definitions = new LinkedHashMap<>();
    private final Map<String, ArenaInstance> active = new ConcurrentHashMap<>();

    public ArenaManager(JavaPlugin plugin, DatabaseManager database) {
        this.plugin = plugin;
        this.database = database;
        loadDefinitions();
    }

    private void loadDefinitions() {
        File file = new File(plugin.getDataFolder(), "arenas.yml");
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        if (yaml.getConfigurationSection("arenas") == null) {
            generateDefaults(yaml);
            try {
                yaml.save(file);
            } catch (java.io.IOException e) {
                throw new IllegalStateException("Could not write arenas.yml", e);
            }
        }
        ConfigurationSection section = yaml.getConfigurationSection("arenas");
        if (section == null) {
            throw new IllegalStateException("arenas.yml has no arenas section");
        }
        for (String key : section.getKeys(false)) {
            ConfigurationSection a = section.getConfigurationSection(key);
            if (a == null) continue;
            List<SpawnPoint> spawns = new ArrayList<>();
            ConfigurationSection spawnSection = a.getConfigurationSection("spawns");
            if (spawnSection != null) {
                List<String> spawnKeys = new ArrayList<>(spawnSection.getKeys(false));
                spawnKeys.sort(Comparator
                        .comparing((String k) -> k.startsWith("red") ? 0 : 1)
                        .thenComparing(Comparator.naturalOrder()));
                for (String spawnKey : spawnKeys) {
                    ConfigurationSection s = spawnSection.getConfigurationSection(spawnKey);
                    if (s == null) continue;
                    spawns.add(new SpawnPoint(
                            s.getString("world", "world"),
                            s.getDouble("x"), s.getDouble("y"), s.getDouble("z"),
                            (float) s.getDouble("yaw"), (float) s.getDouble("pitch")));
                }
            }
            if (spawns.isEmpty()) continue;
            definitions.put(key, new ArenaDefinition(
                    key,
                    a.getString("name", key),
                    GameMode.valueOf(a.getString("mode", "DUELS")),
                    CombatProfile.valueOf(a.getString("combat-profile", "MODERN_1_9")),
                    a.getString("world-name", "world"),
                    a.getInt("min-x"), a.getInt("min-y"), a.getInt("min-z"),
                    a.getInt("max-x"), a.getInt("max-y"), a.getInt("max-z"),
                    List.copyOf(spawns),
                    a.getString("reset-policy", "DIFF_LOG"),
                    a.getBoolean("enabled", true)));
        }
        if (definitions.isEmpty()) {
            throw new IllegalStateException("No valid arenas configured in arenas.yml");
        }
        database.runAsync(() -> {
            for (ArenaDefinition def : definitions.values()) {
                database.execute("""
                        INSERT INTO arenas (id, name, mode, combat_style, world_name,
                            bounds_json, spawns_json, enabled, reset_policy)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                        ON CONFLICT(id) DO UPDATE SET
                            name = excluded.name, mode = excluded.mode,
                            combat_style = excluded.combat_style,
                            world_name = excluded.world_name,
                            bounds_json = excluded.bounds_json,
                            spawns_json = excluded.spawns_json,
                            enabled = excluded.enabled,
                            reset_policy = excluded.reset_policy
                        """,
                        def.id(), def.name(), def.mode().name(), def.combatProfile().name(),
                        def.worldName(),
                        "[" + def.minX() + "," + def.minY() + "," + def.minZ() + ","
                                + def.maxX() + "," + def.maxY() + "," + def.maxZ() + "]",
                        "[" + def.spawns().size() + "]",
                        def.enabled(), def.resetPolicy());
            }
        }).exceptionally(error -> {
            plugin.getLogger().warning("Could not sync arenas to DB: " + error.getMessage());
            return null;
        });
        plugin.getLogger().info("Loaded " + definitions.size() + " arena definitions");
    }

    private void generateDefaults(YamlConfiguration yaml) {
        yaml.set("arenas", null);
        int index = 0;
        index = addArena(yaml, index, "duel_1v1_18_a", "Duel 1v1 #1 (1.8)", GameMode.DUELS, CombatProfile.LEGACY_1_8, 2);
        index = addArena(yaml, index, "duel_1v1_18_b", "Duel 1v1 #2 (1.8)", GameMode.DUELS, CombatProfile.LEGACY_1_8, 2);
        index = addArena(yaml, index, "duel_1v1_19_a", "Duel 1v1 #1 (1.9+)", GameMode.DUELS, CombatProfile.MODERN_1_9, 2);
        index = addArena(yaml, index, "duel_1v1_19_b", "Duel 1v1 #2 (1.9+)", GameMode.DUELS, CombatProfile.MODERN_1_9, 2);
        index = addArena(yaml, index, "duel_2v2_18_a", "Duel 2v2 (1.8)", GameMode.DUELS, CombatProfile.LEGACY_1_8, 4);
        index = addArena(yaml, index, "duel_2v2_19_a", "Duel 2v2 (1.9+)", GameMode.DUELS, CombatProfile.MODERN_1_9, 4);
        index = addArena(yaml, index, "duel_4v4_18_a", "Duel 4v4 (1.8)", GameMode.DUELS, CombatProfile.LEGACY_1_8, 8);
        index = addArena(yaml, index, "duel_4v4_19_a", "Duel 4v4 (1.9+)", GameMode.DUELS, CombatProfile.MODERN_1_9, 8);
        index = addArena(yaml, index, "kitpvp_18_a", "KitPvP (1.8)", GameMode.KITPVP, CombatProfile.LEGACY_1_8, 8);
        index = addArena(yaml, index, "kitpvp_19_a", "KitPvP (1.9+)", GameMode.KITPVP, CombatProfile.MODERN_1_9, 8);
        index = addArena(yaml, index, "crystal_19_a", "Crystal Arena (1.9+)", GameMode.CRYSTAL, CombatProfile.MODERN_1_9, 2);
        index = addArena(yaml, index, "crystal_18_a", "Crystal Arena (1.8 rules)", GameMode.CRYSTAL, CombatProfile.LEGACY_1_8, 2);
        index = addArena(yaml, index, "practice_18_a", "Practice (1.8)", GameMode.PRACTICE, CombatProfile.LEGACY_1_8, 2);
        index = addArena(yaml, index, "practice_19_a", "Practice (1.9+)", GameMode.PRACTICE, CombatProfile.MODERN_1_9, 2);
        addArena(yaml, index, "training_combo", "Combo Training", GameMode.PRACTICE, CombatProfile.LEGACY_1_8, 2);
    }

    private int addArena(YamlConfiguration yaml, int index, String id, String name,
                         GameMode mode, CombatProfile profile, int capacity) {
        int baseX = 100 + index * 60;
        String prefix = "arenas." + id + ".";
        yaml.set(prefix + "name", name);
        yaml.set(prefix + "mode", mode.name());
        yaml.set(prefix + "combat-profile", profile.name());
        yaml.set(prefix + "world-name", "world");
        yaml.set(prefix + "min-x", baseX);
        yaml.set(prefix + "min-y", 60);
        yaml.set(prefix + "min-z", -20);
        yaml.set(prefix + "max-x", baseX + 40);
        yaml.set(prefix + "max-y", 85);
        yaml.set(prefix + "max-z", 20);
        yaml.set(prefix + "reset-policy", "DIFF_LOG");
        yaml.set(prefix + "enabled", true);
        int half = capacity / 2;
        for (int slot = 0; slot < half; slot++) {
            yaml.set(prefix + "spawns.red_" + slot + ".world", "world");
            yaml.set(prefix + "spawns.red_" + slot + ".x", baseX + 5);
            yaml.set(prefix + "spawns.red_" + slot + ".y", 64);
            yaml.set(prefix + "spawns.red_" + slot + ".z", -10 + slot * (20.0 / Math.max(1, half)));
            yaml.set(prefix + "spawns.red_" + slot + ".yaw", 90);
            yaml.set(prefix + "spawns.red_" + slot + ".pitch", 0);
            yaml.set(prefix + "spawns.blue_" + slot + ".world", "world");
            yaml.set(prefix + "spawns.blue_" + slot + ".x", baseX + 35);
            yaml.set(prefix + "spawns.blue_" + slot + ".y", 64);
            yaml.set(prefix + "spawns.blue_" + slot + ".z", -10 + slot * (20.0 / Math.max(1, half)));
            yaml.set(prefix + "spawns.blue_" + slot + ".yaw", -90);
            yaml.set(prefix + "spawns.blue_" + slot + ".pitch", 0);
        }
        return index + 1;
    }

    public Collection<ArenaDefinition> definitions() {
        return definitions.values();
    }

    public Optional<ArenaDefinition> definition(String id) {
        return Optional.ofNullable(definitions.get(id));
    }

    /** Allocate a free arena matching mode and combat profile so styles never mix. */
    public synchronized Optional<ArenaInstance> allocate(GameMode mode, CombatProfile profile) {
        for (ArenaDefinition def : definitions.values()) {
            if (def.enabled() && def.mode() == mode && def.combatProfile() == profile
                    && !active.containsKey(def.id())) {
                ArenaInstance instance = new ArenaInstance(def);
                active.put(def.id(), instance);
                return Optional.of(instance);
            }
        }
        return Optional.empty();
    }

    public void release(ArenaInstance instance) {
        active.remove(instance.definition().id());
        instance.scheduleReset(plugin);
    }

    public Optional<ArenaInstance> instanceFor(Location location) {
        for (ArenaInstance instance : active.values()) {
            if (instance.definition().contains(location)) {
                return Optional.of(instance);
            }
        }
        return Optional.empty();
    }

    public int activeCount() {
        return active.size();
    }

    /** Live arena slot with diff-log block capture and chunked restoration. */
    public static final class ArenaInstance {
        private final ArenaDefinition definition;
        private final Map<Long, BlockState> originalBlocks = new HashMap<>();
        private final Set<UUID> participantIds = new HashSet<>();
        private UUID matchId;

        public ArenaInstance(ArenaDefinition definition) {
            this.definition = definition;
        }

        public ArenaDefinition definition() { return definition; }
        public Set<UUID> participantIds() { return participantIds; }
        public UUID matchId() { return matchId; }
        public void matchId(UUID value) { this.matchId = value; }

        public Location spawn(int teamId, int index) {
            List<SpawnPoint> spawns = definition.spawns();
            int target = Math.min(spawns.size() - 1, Math.max(0, (teamId == 0 ? 0 : (spawns.size() / 2)) + index));
            return spawns.get(target).toLocation();
        }

        public boolean contains(Location location) {
            return definition.contains(location);
        }

        /** Record the original block state once before a player mutates it. */
        public synchronized void recordBlockChange(Block block) {
            Location loc = block.getLocation();
            if (!contains(loc)) return;
            long key = pack(loc.getBlockX() - definition.minX(),
                    loc.getBlockY() - definition.minY(),
                    loc.getBlockZ() - definition.minZ());
            originalBlocks.computeIfAbsent(key, ignored -> block.getState());
        }

        private static long pack(int x, int y, int z) {
            return (((long) x & 0x3FFL) << 20) | (((long) y & 0xFFL) << 12) | ((long) z & 0x3FFL);
        }

        private static int unpackX(long key) { return (int) ((key >> 20) & 0x3FF); }
        private static int unpackY(long key) { return (int) ((key >> 12) & 0xFF); }
        private static int unpackZ(long key) { return (int) (key & 0x3FF); }

        /** Restore changed blocks and clear arena entities within a per-tick budget. */
        public void scheduleReset(JavaPlugin plugin) {
            List<Map.Entry<Long, BlockState>> snapshot;
            synchronized (this) {
                snapshot = new ArrayList<>(originalBlocks.entrySet());
                originalBlocks.clear();
                participantIds.clear();
            }
            World world = Bukkit.getWorld(definition.worldName());
            if (world != null) {
                for (Entity entity : world.getEntities()) {
                    if (entity instanceof Player) continue;
                    if (definition.contains(entity.getLocation())) {
                        entity.remove();
                    }
                }
            }
            if (snapshot.isEmpty()) return;

            BukkitTask[] task = new BukkitTask[1];
            task[0] = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
                int processed = 0;
                while (processed < RESET_BLOCKS_PER_TICK && !snapshot.isEmpty()) {
                    var entry = snapshot.removeLast();
                    World w = Bukkit.getWorld(definition.worldName());
                    if (w != null) {
                        Block block = w.getBlockAt(
                                definition.minX() + unpackX(entry.getKey()),
                                definition.minY() + unpackY(entry.getKey()),
                                definition.minZ() + unpackZ(entry.getKey()));
                        block.setBlockData(entry.getValue().getBlockData(), false);
                    }
                    processed++;
                }
                if (snapshot.isEmpty() && task[0] != null) {
                    task[0].cancel();
                }
            }, 1L, 1L);
        }
    }
}
