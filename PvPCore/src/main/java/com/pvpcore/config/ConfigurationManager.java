package com.pvpcore.config;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Loads, validates, and exposes an immutable snapshot of config.yml. */
public final class ConfigurationManager {
    private static final List<String> TIER_ORDER = List.of(
            "BRONZE", "SILVER", "GOLD", "PLATINUM", "DIAMOND", "MASTER");

    private final JavaPlugin plugin;
    private Settings settings;

    public ConfigurationManager(JavaPlugin plugin) {
        this.plugin = plugin;
        plugin.saveDefaultConfig();
        ReloadResult result = reload();
        if (!result.success()) {
            throw new IllegalStateException("Invalid PvPCore config: " + String.join("; ", result.errors()));
        }
    }

    public ReloadResult reload() {
        plugin.reloadConfig();
        var cfg = plugin.getConfig();
        List<String> errors = new ArrayList<>();

        String dbFile = cfg.getString("database.file", "pvpcore.db");
        int poolSize = cfg.getInt("database.pool-size", 3);
        int queueSize = cfg.getInt("database.async-queue-size", 4096);
        int countdown = cfg.getInt("match.countdown-seconds", 5);
        int timeLimit = cfg.getInt("match.default-time-limit-seconds", 300);
        int resetBlocksPerTick = cfg.getInt("match.arena-reset-blocks-per-tick", 250);
        int maxProjectiles = cfg.getInt("match.max-projectiles-per-arena", 96);
        int ffaMinimumSpawns = cfg.getInt("match.ffa.minimum-spawns", 2);
        boolean ffaAllowSpawnReuse = cfg.getBoolean("match.ffa.allow-spawn-reuse", false);

        int startingRating = cfg.getInt("rating.starting-rating", 1000);
        int kFactor = cfg.getInt("rating.k-factor", 32);
        int provisionalMatches = cfg.getInt("rating.provisional-matches", 10);
        int provisionalK = cfg.getInt("rating.provisional-k-factor", 64);
        String teamMode = cfg.getString("rating.team-rating-mode", "MEAN");
        int minRankedDuration = cfg.getInt("rating.min-ranked-duration-seconds", 15);
        int rematchCooldown = cfg.getInt("rating.rematch-cooldown-seconds", 120);
        String prefix = cfg.getString("messages.prefix", "<gold>[PvPCore]</gold> ");

        if (dbFile == null || dbFile.isBlank()) errors.add("database.file must not be empty");
        if (poolSize < 1 || poolSize > 10) errors.add("database.pool-size must be between 1 and 10");
        if (queueSize < 64 || queueSize > 100_000) errors.add("database.async-queue-size must be between 64 and 100000");
        if (countdown < 1 || countdown > 60) errors.add("match.countdown-seconds must be between 1 and 60");
        if (timeLimit < 30 || timeLimit > 3600) errors.add("match.default-time-limit-seconds must be between 30 and 3600");
        if (resetBlocksPerTick < 10 || resetBlocksPerTick > 5000) {
            errors.add("match.arena-reset-blocks-per-tick must be between 10 and 5000");
        }
        if (maxProjectiles < 8 || maxProjectiles > 1000) {
            errors.add("match.max-projectiles-per-arena must be between 8 and 1000");
        }
        if (ffaMinimumSpawns < 2 || ffaMinimumSpawns > 16) {
            errors.add("match.ffa.minimum-spawns must be between 2 and 16");
        }
        if (startingRating < 0 || kFactor < 1 || kFactor > 128
                || provisionalMatches < 0 || provisionalK < 1 || provisionalK > 128
                || minRankedDuration < 0 || rematchCooldown < 0) {
            errors.add("rating values are out of allowed bounds");
        }
        if (!"MEAN".equalsIgnoreCase(teamMode) && !"SUM".equalsIgnoreCase(teamMode)) {
            errors.add("rating.team-rating-mode must be MEAN or SUM");
        }

        Map<String, Integer> thresholds = new LinkedHashMap<>();
        ConfigurationSection tierSection = cfg.getConfigurationSection("rating.tier-thresholds");
        if (tierSection == null) {
            errors.add("rating.tier-thresholds section is missing");
        } else {
            int previous = -1;
            for (String tier : TIER_ORDER) {
                int value = tierSection.getInt(tier, Integer.MIN_VALUE);
                if (value == Integer.MIN_VALUE) {
                    errors.add("rating.tier-thresholds." + tier + " is missing");
                } else {
                    if (value <= previous) {
                        errors.add("rating.tier-thresholds must be strictly ascending in order "
                                + String.join(",", TIER_ORDER));
                    }
                    previous = value;
                    thresholds.put(tier.toUpperCase(Locale.ROOT), value);
                }
            }
        }

        Map<String, Boolean> integrations = new LinkedHashMap<>();
        for (String key : List.of("old-combat-mechanics", "grim-ac", "luck-perms", "placeholder-api")) {
            integrations.put(key, cfg.getBoolean("integration." + key + ".enabled", false));
        }
        boolean combatProfileRequired = cfg.getBoolean("integration.old-combat-mechanics.required", true);
        boolean legacyCrystalEnabled = cfg.getBoolean("integration.legacy-crystal-enabled", false);
        if (legacyCrystalEnabled) {
            errors.add("integration.legacy-crystal-enabled must remain false until Legacy Crystal PvP "
                    + "is independently verified");
        }

        Map<String, String> ocmModesets = new LinkedHashMap<>();
        ConfigurationSection modesetSection = cfg.getConfigurationSection("integration.old-combat-mechanics.modesets");
        if (modesetSection == null) {
            errors.add("integration.old-combat-mechanics.modesets section is missing");
        } else {
            for (String key : List.of("MODERN_1_9", "LEGACY_1_8")) {
                String value = modesetSection.getString(key);
                if (value == null || value.isBlank()) {
                    errors.add("integration.old-combat-mechanics.modesets." + key + " is missing");
                } else {
                    ocmModesets.put(key, value);
                }
            }
        }

        if (!errors.isEmpty()) {
            return new ReloadResult(false, errors);
        }

        this.settings = new Settings(
                dbFile, poolSize, queueSize, countdown, timeLimit,
                resetBlocksPerTick, maxProjectiles, ffaMinimumSpawns, ffaAllowSpawnReuse,
                startingRating, kFactor, provisionalMatches, provisionalK,
                teamMode.toUpperCase(Locale.ROOT), minRankedDuration, rematchCooldown,
                Map.copyOf(thresholds), Map.copyOf(integrations),
                combatProfileRequired, legacyCrystalEnabled, Map.copyOf(ocmModesets),
                prefix == null ? "" : prefix);
        return new ReloadResult(true, List.of());
    }

    public Settings settings() {
        return settings;
    }

    public record ReloadResult(boolean success, List<String> errors) {
    }

    public record Settings(
            String databaseFile,
            int databasePoolSize,
            int databaseQueueSize,
            int countdownSeconds,
            int defaultTimeLimitSeconds,
            int arenaResetBlocksPerTick,
            int maxProjectilesPerArena,
            int ffaMinimumSpawns,
            boolean ffaAllowSpawnReuse,
            int startingRating,
            int kFactor,
            int provisionalMatches,
            int provisionalKFactor,
            String teamRatingMode,
            int minRankedDurationSeconds,
            int rematchCooldownSeconds,
            Map<String, Integer> tierThresholds,
            Map<String, Boolean> integrations,
            boolean combatProfileRequired,
            boolean legacyCrystalEnabled,
            Map<String, String> ocmModesets,
            String prefix) {
    }
}
