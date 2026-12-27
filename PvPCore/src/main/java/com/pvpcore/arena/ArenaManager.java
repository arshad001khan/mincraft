package com.pvpcore.arena;

import com.pvpcore.config.ConfigurationManager;
import com.pvpcore.database.DatabaseManager;
import com.pvpcore.model.*;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/** Validated arena registry, occupancy tracking, and bounded per-tick block-diff resets. */
public final class ArenaManager {
    private final JavaPlugin plugin;
    private final DatabaseManager database;
    private final ConfigurationManager.Settings settings;
    private final Map<String, ArenaDefinition> definitions = new LinkedHashMap<>();
    private final Map<String, ArenaInstance> active = new ConcurrentHashMap<>();
    private final List<String> lastValidationErrors = new ArrayList<>();
    private volatile boolean shuttingDown;

    public ArenaManager(JavaPlugin plugin, DatabaseManager database, ConfigurationManager.Settings settings) {
        this.plugin = plugin;
        this.database = database;
        this.settings = settings;
        reload();
    }

    /** Reload arenas.yml with strict validation; invalid arenas are never registered. */
    public synchronized List<String> reload() {
        lastValidationErrors.clear();
        File file = new File(plugin.getDataFolder(), "arenas.yml");
        if (!file.exists()) {
            generateDefaults();
            try {
                plugin.getDataFolder().mkdirs();
                YamlConfiguration defaults = new YamlConfiguration();
                populateDefaults(defaults);
                defaults.save(file);
            } catch (java.io.IOException e) {
                throw new IllegalStateException("Could not write arenas.yml", e);
            }
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection section = yaml.getConfigurationSection("arenas");
        if (section == null) {
            String message = "arenas.yml has no 'arenas' section; no arenas loaded";
            lastValidationErrors.add(message);
            plugin.getLogger().severe(message);
            definitions.clear();
            return List.copyOf(lastValidationErrors);
        }

        Map<String, ArenaDefinition> parsed = new LinkedHashMap<>();
        for (String key : section.getKeys(false)) {
            ConfigurationSection a = section.getConfigurationSection(key);
            if (a == null) continue;
            List<SpawnPoint> spawns = parseSpawns(a.getConfigurationSection("spawns"));
            Set<ArenaFormat> formats = parseFormats(a.getStringList("supported-formats"));
            GameMode mode = parseEnum(GameMode.class, a.getString("mode"));
            CombatProfile profile = parseEnum(CombatProfile.class, a.getString("combat-profile"));
            ArenaDefinition def = new ArenaDefinition(
                    key,
                    a.getString("name", key),
                    mode,
                    profile,
                    a.getString("world-name", "world"),
                    a.getInt("min-x"), a.getInt("min-y"), a.getInt("min-z"),
                    a.getInt("max-x"), a.getInt("max-y"), a.getInt("max-z"),
                    spawns,
                    formats,
                    a.getString("reset-policy", "DIFF_LOG"),
                    a.getBoolean("enabled", true));
            ArenaValidator.ValidationResult result = ArenaValidator.validate(
                    def, settings.legacyCrystalEnabled(), settings.ffaMinimumSpawns());
            if (!result.valid()) {
                lastValidationErrors.addAll(result.errors());
                result.errors().forEach(plugin.getLogger()::severe);
                continue;
            }
            if (parsed.containsKey(key)) {
                String message = "arena '" + key + "': duplicate identifier";
                lastValidationErrors.add(message);
                plugin.getLogger().severe(message);
                continue;
            }
            parsed.put(key, def);
        }
        definitions.clear();
        definitions.putAll(parsed);
        // Release stale active instances for removed/reloaded arenas without triggering resets
        active.keySet().removeIf(id -> !definitions.containsKey(id));
        plugin.getLogger().info("Loaded " + definitions.size() + " valid arenas"
                + (lastValidationErrors.isEmpty() ? ""
                : " (" + lastValidationErrors.size() + " invalid entries rejected)"));
        syncDefinitionsToDatabase();
        return List.copyOf(lastValidationErrors);
    }

    private void generateDefaults() {
        // Default definitions live in populateDefaults(), no file I/O on the main thread besides initial write.
    }

    private static List<SpawnPoint> parseSpawns(ConfigurationSection section) {
        if (section == null) return List.of();
        List<String> keys = new ArrayList<>(section.getKeys(false));
        keys.sort(Comparator
                .comparing((String k) -> k.startsWith("red") ? 0 : 1)
                .thenComparing(Comparator.naturalOrder()));
        List<SpawnPoint> spawns = new ArrayList<>();
        for (String key : keys) {
            ConfigurationSection s = section.getConfigurationSection(key);
            if (s == null) continue;
            spawns.add(new SpawnPoint(
                    s.getString("world", "world"),
                    s.getDouble("x"), s.getDouble("y"), s.getDouble("z"),
                    (float) s.getDouble("yaw"), (float) s.getDouble("pitch")));
        }
        return List.copyOf(spawns);
    }

    private static Set<ArenaFormat> parseFormats(List<String> labels) {
        Set<ArenaFormat> formats = new LinkedHashSet<>();
        for (String label : labels) {
            ArenaFormat format = ArenaFormat.fromLabel(label);
            if (format != null) formats.add(format);
        }
        return Set.copyOf(formats);
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String value) {
        if (value == null) return null;
        try {
            return Enum.valueOf(type, value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private void syncDefinitionsToDatabase() {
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
    }

    private void populateDefaults(YamlConfiguration yaml) {
        yaml.set("arenas", null);
        int index = 0;
        index = addArena(yaml, index, "duel_1v1_18_a", "Duel 1v1 #1 (1.8)",
                GameMode.DUELS, CombatProfile.LEGACY_1_8, Set.of(ArenaFormat.ONE_V_ONE), 2);
        index = addArena(yaml, index, "duel_1v1_18_b", "Duel 1v1 #2 (1.8)",
                GameMode.DUELS, CombatProfile.LEGACY_1_8, Set.of(ArenaFormat.ONE_V_ONE), 2);
        index = addArena(yaml, index, "duel_1v1_19_a", "Duel 1v1 #1 (1.9+)",
                GameMode.DUELS, CombatProfile.MODERN_1_9, Set.of(ArenaFormat.ONE_V_ONE), 2);
        index = addArena(yaml, index, "duel_1v1_19_b", "Duel 1v1 #2 (1.9+)",
                GameMode.DUELS, CombatProfile.MODERN_1_9, Set.of(ArenaFormat.ONE_V_ONE), 2);
        index = addArena(yaml, index, "duel_2v2_18_a", "Duel 2v2 (1.8)",
                GameMode.DUELS, CombatProfile.LEGACY_1_8, Set.of(ArenaFormat.TWO_V_TWO), 4);
        index = addArena(yaml, index, "duel_2v2_19_a", "Duel 2v2 (1.9+)",
                GameMode.DUELS, CombatProfile.MODERN_1_9, Set.of(ArenaFormat.TWO_V_TWO), 4);
        index = addArena(yaml, index, "duel_4v4_18_a", "Duel 4v4 (1.8)",
                GameMode.DUELS, CombatProfile.LEGACY_1_8, Set.of(ArenaFormat.FOUR_V_FOUR), 8);
        index = addArena(yaml, index, "duel_4v4_19_a", "Duel 4v4 (1.9+)",
                GameMode.DUELS, CombatProfile.MODERN_1_9, Set.of(ArenaFormat.FOUR_V_FOUR), 8);
        index = addArena(yaml, index, "kitpvp_18_a", "KitPvP (1.8)",
                GameMode.KITPVP, CombatProfile.LEGACY_1_8, Set.of(ArenaFormat.FFA), 8);
        index = addArena(yaml, index, "kitpvp_19_a", "KitPvP (1.9+)",
                GameMode.KITPVP, CombatProfile.MODERN_1_9, Set.of(ArenaFormat.FFA), 8);
        index = addArena(yaml, index, "crystal_19_a", "Crystal Arena (1.9+)",
                GameMode.CRYSTAL, CombatProfile.MODERN_1_9, Set.of(ArenaFormat.ONE_V_ONE), 2);
        index = addArena(yaml, index, "practice_18_a", "Practice (1.8)",
                GameMode.PRACTICE, CombatProfile.LEGACY_1_8, Set.of(ArenaFormat.ONE_V_ONE), 2);
        index = addArena(yaml, index, "practice_19_a", "Practice (1.9+)",
                GameMode.PRACTICE, CombatProfile.MODERN_1_9, Set.of(ArenaFormat.ONE_V_ONE), 2);
        addArena(yaml, index, "training_combo", "Combo Training",
                GameMode.PRACTICE, CombatProfile.LEGACY_1_8, Set.of(ArenaFormat.TRAINING), 2);
        // No legacy Crystal arena is generated: Legacy Crystal PvP is disabled by default.
    }

    private int addArena(YamlConfiguration yaml, int index, String id, String name,
                         GameMode mode, CombatProfile profile, Set<ArenaFormat> formats,
                         int spawnCount) {
        int baseX = 100 + index * 60;
        String prefix = "arenas." + id + ".";
        yaml.set(prefix + "name", name);
        yaml.set(prefix + "mode", mode.name());
        yaml.set(prefix + "combat-profile", profile.name());
        yaml.set(prefix + "world-name", "world");
        yaml.set(prefix + "supported-formats", formats.stream().map(ArenaFormat::label).toList());
        yaml.set(prefix + "min-x", baseX);
        yaml.set(prefix + "min-y", 60);
        yaml.set(prefix + "min-z", -20);
        yaml.set(prefix + "max-x", baseX + 40);
        yaml.set(prefix + "max-y", 85);
        yaml.set(prefix + "max-z", 20);
        yaml.set(prefix + "reset-policy", "DIFF_LOG");
        yaml.set(prefix + "enabled", true);
        int half = Math.max(1, spawnCount / 2);
        for (int slot = 0; slot < half; slot++) {
            writeSpawn(yaml, prefix + "spawns.red_" + slot, "world",
                    baseX + 5, 64, -10 + slot * (20.0 / half), 90);
            writeSpawn(yaml, prefix + "spawns.blue_" + slot, "world",
                    baseX + 35, 64, -10 + slot * (20.0 / half), -90);
        }
        return index + 1;
    }

    private static void writeSpawn(YamlConfiguration yaml, String prefix, String world,
                                   double x, double y, double z, float yaw) {
        yaml.set(prefix + ".world", world);
        yaml.set(prefix + ".x", x);
        yaml.set(prefix + ".y", y);
        yaml.set(prefix + ".z", z);
        yaml.set(prefix + ".yaw", yaw);
        yaml.set(prefix + ".pitch", 0);
    }

    public Collection<ArenaDefinition> definitions() {
        return definitions.values();
    }

    public Optional<ArenaDefinition> definition(String id) {
        return Optional.ofNullable(definitions.get(id));
    }

    public List<String> lastValidationErrors() {
        return List.copyOf(lastValidationErrors);
    }

    public synchronized Optional<ArenaInstance> allocate(GameMode mode, CombatProfile profile) {
        return allocate(ArenaFormat.ONE_V_ONE, mode, profile, 2);
    }

    /** Allocate a free arena supporting the requested format and spawn capacity. */
    public synchronized Optional<ArenaInstance> allocate(ArenaFormat format, GameMode mode,
                                                          CombatProfile profile, int requiredSpawns) {
        for (ArenaDefinition def : definitions.values()) {
            if (!ArenaValidator.supports(def, format, requiredSpawns, settings.ffaMinimumSpawns())) continue;
            if (def.mode() != mode || def.combatProfile() != profile) continue;
            if (active.containsKey(def.id())) continue;
            if (Bukkit.getWorld(def.worldName()) == null) continue; // World unavailable
            ArenaInstance instance = new ArenaInstance(def, settings.arenaResetBlocksPerTick(),
                    settings.ffaAllowSpawnReuse());
            active.put(def.id(), instance);
            return Optional.of(instance);
        }
        return Optional.empty();
    }

    public synchronized Optional<ArenaInstance> allocate(String arenaId, GameMode mode,
                                                          CombatProfile profile, int requiredSpawns) {
        ArenaDefinition def = definitions.get(arenaId);
        if (def == null || def.mode() != mode || def.combatProfile() != profile
                || !ArenaValidator.supports(def, def.supportedFormats().iterator().next(),
                        requiredSpawns, settings.ffaMinimumSpawns())
                || !def.enabled() || active.containsKey(arenaId)
                || Bukkit.getWorld(def.worldName()) == null) {
            return Optional.empty();
        }
        ArenaInstance instance = new ArenaInstance(def, settings.arenaResetBlocksPerTick(),
                settings.ffaAllowSpawnReuse());
        active.put(arenaId, instance);
        return Optional.of(instance);
    }

    /** Idempotent release: schedules a bounded reset and frees the slot afterwards. */
    public void release(ArenaInstance instance) {
        if (shuttingDown || !instance.markReleased()) return;
        active.remove(instance.definition().id(), instance);
        instance.scheduleReset(plugin);
    }

    /** Release all arenas safely during plugin shutdown (cancels pending resets). */
    public synchronized void releaseAllOnShutdown() {
        shuttingDown = true;
        for (ArenaInstance instance : active.values()) {
            instance.cancelReset();
            instance.markReleased();
        }
        active.clear();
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

    public List<ArenaStatus> status() {
        List<ArenaStatus> statuses = new ArrayList<>();
        for (ArenaDefinition def : definitions.values()) {
            ArenaInstance instance = active.get(def.id());
            statuses.add(new ArenaStatus(def.id(), def.mode(), def.combatProfile(),
                    instance == null ? SlotState.AVAILABLE : SlotState.ALLOCATED,
                    def.supportedFormats(), def.spawns().size(),
                    instance == null ? 0 : instance.occupancy(),
                    instance == null ? null : instance.matchId()));
        }
        return statuses;
    }

    public enum SlotState {
        AVAILABLE, ALLOCATED, RESETTING, INVALID
    }

    public record ArenaStatus(String id, GameMode mode, CombatProfile profile, SlotState state,
                              Set<ArenaFormat> supportedFormats, int validSpawns, int occupancy,
                              UUID matchId) {
    }

    /** Live arena slot with occupancy tracking and diff-log block restoration. */
    public static final class ArenaInstance {
        private final ArenaDefinition definition;
        private final int blocksPerTick;
        private final Map<Long, BlockData> originalBlocks = new HashMap<>();
        private final Set<UUID> participantIds = new HashSet<>();
        private final Map<UUID, Integer> ffaReservations = new LinkedHashMap<>();
        private final Set<Integer> reservedSpawnIndices = new HashSet<>();
        private final AtomicBoolean released = new AtomicBoolean(false);
        private final boolean ffaAllowSpawnReuse;
        private int ffaReuseCursor;
        private volatile UUID matchId;
        private volatile BukkitTask resetTask;

        public ArenaInstance(ArenaDefinition definition, int blocksPerTick) {
            this(definition, blocksPerTick, false);
        }

        public ArenaInstance(ArenaDefinition definition, int blocksPerTick,
                             boolean ffaAllowSpawnReuse) {
            this.definition = definition;
            this.blocksPerTick = blocksPerTick;
            this.ffaAllowSpawnReuse = ffaAllowSpawnReuse;
        }

        public ArenaDefinition definition() { return definition; }
        public Set<UUID> participantIds() { return participantIds; }
        public UUID matchId() { return matchId; }
        public void matchId(UUID value) { this.matchId = value; }
        public int occupancy() { return participantIds.size(); }
        public boolean isReleased() { return released.get(); }

        boolean markReleased() {
            return released.compareAndSet(false, true);
        }

        /** Strict spawn lookup: never clamps or stacks players when spawns are insufficient. */
        public Location spawn(int teamId, int index) {
            if (teamId < 0 || teamId > 1 || index < 0) {
                throw new IllegalArgumentException("Invalid team or spawn index");
            }
            List<SpawnPoint> spawns = definition.spawns();
            int teamBase = teamId == 0 ? 0 : spawns.size() / 2;
            int teamCapacity = teamId == 0 ? spawns.size() / 2 : spawns.size() - spawns.size() / 2;
            if (index >= teamCapacity) {
                throw new IllegalArgumentException("Arena '" + definition.id()
                        + "' has only " + teamCapacity + " spawns for team " + teamId
                        + "; requested index " + index);
            }
            return spawns.get(teamBase + index).toLocation();
        }

        /**
         * Dedicated FFA allocator using ALL configured valid spawn positions without
         * two-team partitioning. Reservations persist through respawns and are freed
         * when the player leaves; reuse of occupied positions requires explicit config.
         */
        public synchronized Optional<Location> reserveFfaSpawn(UUID playerUuid) {
            if (playerUuid == null) return Optional.empty();
            Integer existing = ffaReservations.get(playerUuid);
            if (existing != null) {
                return Optional.of(definition.spawns().get(existing).toLocation());
            }
            List<SpawnPoint> spawns = definition.spawns();
            if (spawns.isEmpty()) return Optional.empty();
            for (int i = 0; i < spawns.size(); i++) {
                if (!reservedSpawnIndices.contains(i)) {
                    ffaReservations.put(playerUuid, i);
                    reservedSpawnIndices.add(i);
                    return Optional.of(spawns.get(i).toLocation());
                }
            }
            if (!ffaAllowSpawnReuse) return Optional.empty();
            int index = ffaReuseCursor++ % spawns.size();
            ffaReservations.put(playerUuid, index);
            return Optional.of(spawns.get(index).toLocation());
        }

        /** Reserved spawn for respawning, never an invalid or clamped index. */
        public synchronized Optional<Location> ffaSpawnFor(UUID playerUuid) {
            Integer index = ffaReservations.get(playerUuid);
            return index == null ? Optional.empty()
                    : Optional.of(definition.spawns().get(index).toLocation());
        }

        public synchronized void releaseFfaSpawn(UUID playerUuid) {
            Integer index = ffaReservations.remove(playerUuid);
            if (index != null && ffaReservations.values().stream().noneMatch(i -> i == index)) {
                reservedSpawnIndices.remove(index);
            }
        }

        public synchronized int ffaSpawnCapacity() {
            return ffaAllowSpawnReuse ? Integer.MAX_VALUE : definition.spawns().size();
        }

        public synchronized int ffaReservationCount() {
            return ffaReservations.size();
        }

        public boolean contains(Location location) {
            return definition.contains(location);
        }

        /** Record the original block state once before a player or explosion mutates it. */
        public synchronized void recordBlockChange(Block block) {
            Location loc = block.getLocation();
            if (!contains(loc)) return;
            long key = pack(loc.getBlockX() - definition.minX(),
                    loc.getBlockY() - definition.minY(),
                    loc.getBlockZ() - definition.minZ());
            originalBlocks.computeIfAbsent(key, ignored -> block.getState().getBlockData().clone());
        }

        /** Record a changed block from explosion events without loading/blocking. */
        public synchronized void recordBlockChange(Location location, BlockData originalData) {
            if (!contains(location) || originalData == null) return;
            long key = pack(location.getBlockX() - definition.minX(),
                    location.getBlockY() - definition.minY(),
                    location.getBlockZ() - definition.minZ());
            originalBlocks.putIfAbsent(key, originalData.clone());
        }

        private static long pack(int x, int y, int z) {
            return (((long) x & 0x3FFL) << 20) | (((long) y & 0xFFL) << 12) | ((long) z & 0x3FFL);
        }

        static int unpackX(long key) { return (int) ((key >> 20) & 0x3FF); }
        static int unpackY(long key) { return (int) ((key >> 12) & 0xFF); }
        static int unpackZ(long key) { return (int) (key & 0x3FF); }

        /** Clear entities and restore changed blocks within a per-tick budget. */
        public void scheduleReset(JavaPlugin plugin) {
            List<Map.Entry<Long, BlockData>> snapshot;
            synchronized (this) {
                snapshot = new ArrayList<>(originalBlocks.entrySet());
                originalBlocks.clear();
                participantIds.clear();
                ffaReservations.clear();
                reservedSpawnIndices.clear();
                ffaReuseCursor = 0;
            }
            if ("NONE".equalsIgnoreCase(definition.resetPolicy())) {
                return;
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
            final int budget = Math.max(10, blocksPerTick);
            resetTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
                int processed = 0;
                while (processed < budget && !snapshot.isEmpty()) {
                    var entry = snapshot.removeLast();
                    World w = Bukkit.getWorld(definition.worldName());
                    if (w != null) {
                        Block block = w.getBlockAt(
                                definition.minX() + unpackX(entry.getKey()),
                                definition.minY() + unpackY(entry.getKey()),
                                definition.minZ() + unpackZ(entry.getKey()));
                        block.setBlockData(entry.getValue(), false);
                    }
                    processed++;
                }
                if (snapshot.isEmpty() && resetTask != null) {
                    resetTask.cancel();
                    resetTask = null;
                }
            }, 1L, 1L);
        }

        public void cancelReset() {
            if (resetTask != null) {
                resetTask.cancel();
                resetTask = null;
            }
        }
    }
}
