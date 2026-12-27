package com.pvpcore.arena;

import com.pvpcore.model.ArenaDefinition;
import com.pvpcore.model.ArenaFormat;
import com.pvpcore.model.CombatProfile;
import com.pvpcore.model.GameMode;
import com.pvpcore.model.SpawnPoint;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Pure configuration validator — requires no running Bukkit server for unit tests. */
public final class ArenaValidator {
    private static final Set<String> RESET_POLICIES = Set.of("DIFF_LOG", "NONE");
    private static final int MAX_BOUND_VOLUME = 1_000_000;

    private ArenaValidator() {
    }

    public record ValidationResult(boolean valid, List<String> errors) {
        public static ValidationResult ok() {
            return new ValidationResult(true, List.of());
        }

        public static ValidationResult fail(List<String> errors) {
            return new ValidationResult(false, List.copyOf(errors));
        }
    }

    public static ValidationResult validate(ArenaDefinition arena, boolean legacyCrystalEnabled) {
        return validate(arena, legacyCrystalEnabled, 2);
    }

    public static ValidationResult validate(ArenaDefinition arena, boolean legacyCrystalEnabled,
                                            int ffaMinimumSpawns) {
        List<String> errors = new ArrayList<>();
        String prefix = "arena '" + arena.id() + "': ";

        if (arena.id() == null || !arena.id().matches("[a-z0-9_-]+")) {
            errors.add(prefix + "id must contain only lowercase letters, digits, '_' or '-'");
        }
        if (arena.name() == null || arena.name().isBlank()) {
            errors.add(prefix + "name must not be empty");
        }
        if (arena.worldName() == null || arena.worldName().isBlank()) {
            errors.add(prefix + "world-name must not be empty");
        }
        if (arena.mode() == null) {
            errors.add(prefix + "missing or invalid mode");
        }
        if (arena.combatProfile() == null) {
            errors.add(prefix + "missing or invalid combat-profile");
        }
        if (arena.resetPolicy() == null
                || !RESET_POLICIES.contains(arena.resetPolicy().toUpperCase(Locale.ROOT))) {
            errors.add(prefix + "reset-policy must be DIFF_LOG or NONE");
        }
        if (arena.supportedFormats() == null || arena.supportedFormats().isEmpty()) {
            errors.add(prefix + "supported-formats must not be empty");
        }

        if (arena.minX() >= arena.maxX() || arena.minY() >= arena.maxY()
                || arena.minZ() >= arena.maxZ()) {
            errors.add(prefix + "bounds must satisfy min < max on every axis");
        }
        if (arena.minY() < 0 || arena.maxY() > 320) {
            errors.add(prefix + "Y bounds must be within 0..320");
        }
        long volume = (long) (arena.maxX() - arena.minX())
                * (arena.maxY() - arena.minY())
                * (arena.maxZ() - arena.minZ());
        if (volume > MAX_BOUND_VOLUME) {
            errors.add(prefix + "bound volume exceeds " + MAX_BOUND_VOLUME + " blocks");
        }

        if (arena.spawns() == null || arena.spawns().isEmpty()) {
            errors.add(prefix + "at least one spawn is required");
        } else {
            for (int i = 0; i < arena.spawns().size(); i++) {
                SpawnPoint spawn = arena.spawns().get(i);
                errors.addAll(validateSpawn(arena, spawn, i));
            }
        }

        if (arena.supportedFormats() != null) {
            int required = arena.requiredSpawns();
            if (arena.spawns() != null && arena.spawns().size() < required) {
                errors.add(prefix + "requires at least " + required
                        + " valid spawn positions for formats " + arena.supportedFormats()
                        + " but has " + arena.spawns().size());
            }
        }

        if (arena.mode() == GameMode.CRYSTAL && arena.combatProfile() == CombatProfile.LEGACY_1_8
                && !legacyCrystalEnabled) {
            errors.add(prefix + "Legacy Crystal PvP is disabled by default and requires independent verification");
        }
        if (arena.supportedFormats() != null && arena.supportedFormats().contains(ArenaFormat.FFA)
                && arena.spawns() != null && arena.spawns().size() < Math.max(2, ffaMinimumSpawns)) {
            errors.add(prefix + "FFA arena requires at least " + Math.max(2, ffaMinimumSpawns)
                    + " spawn positions but has " + arena.spawns().size());
        }

        return errors.isEmpty() ? ValidationResult.ok() : ValidationResult.fail(errors);
    }

    private static List<String> validateSpawn(ArenaDefinition arena, SpawnPoint spawn, int index) {
        List<String> errors = new ArrayList<>();
        String prefix = "arena '" + arena.id() + "' spawn #" + index + ": ";
        if (spawn == null) {
            errors.add(prefix + "null spawn entry");
            return errors;
        }
        if (!arena.worldName().equals(spawn.world())) {
            errors.add(prefix + "world '" + spawn.world() + "' does not match arena world '"
                    + arena.worldName() + "'");
        }
        int x = (int) Math.floor(spawn.x());
        int y = (int) Math.floor(spawn.y());
        int z = (int) Math.floor(spawn.z());
        if (x < arena.minX() || x > arena.maxX()
                || y < arena.minY() || y > arena.maxY()
                || z < arena.minZ() || z > arena.maxZ()) {
            errors.add(prefix + "coordinates (" + x + "," + y + "," + z + ") are outside arena bounds");
        }
        if (Float.isNaN(spawn.yaw()) || Float.isNaN(spawn.pitch())) {
            errors.add(prefix + "yaw/pitch must be finite numbers");
        }
        return errors;
    }

    public static boolean supports(ArenaDefinition arena, ArenaFormat format, int requiredSpawns) {
        return supports(arena, format, requiredSpawns, 2);
    }

    public static boolean supports(ArenaDefinition arena, ArenaFormat format, int requiredSpawns,
                                   int ffaMinimumSpawns) {
        if (!arena.enabled() || !arena.supports(format)) return false;
        if (arena.spawns() == null) return false;
        int minimum = format == ArenaFormat.FFA
                ? Math.max(format.requiredSpawns(), ffaMinimumSpawns)
                : format.requiredSpawns();
        return arena.spawns().size() >= Math.max(minimum, requiredSpawns);
    }
}
