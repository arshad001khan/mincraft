package com.pvpcore.kit;

import com.pvpcore.model.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;

/** Pure kit validator; material lookup injected so unit tests need no Bukkit runtime. */
public final class KitValidator {
    private KitValidator() {
    }

    public record ValidationResult(boolean valid, List<String> errors) {
        public static ValidationResult ok() {
            return new ValidationResult(true, List.of());
        }

        public static ValidationResult fail(List<String> errors) {
            return new ValidationResult(false, List.copyOf(errors));
        }
    }

    public static ValidationResult validate(KitDefinition kit, Predicate<String> materialExists) {
        List<String> errors = new ArrayList<>();
        String prefix = "kit '" + kit.id() + "': ";

        if (kit.id() == null || !kit.id().matches("[a-z0-9_-]+")) {
            errors.add(prefix + "id must contain only lowercase letters, digits, '_' or '-'");
        }
        if (kit.name() == null || kit.name().isBlank()) {
            errors.add(prefix + "name must not be empty");
        }
        if (kit.modes() == null || kit.modes().isEmpty()
                || kit.modes().stream().anyMatch(java.util.Objects::isNull)) {
            errors.add(prefix + "supported-modes must contain at least one valid mode");
        }
        if (kit.permission() == null || !kit.permission().matches("[a-zA-Z0-9._-]+")) {
            errors.add(prefix + "permission must be a valid permission node");
        }
        if (kit.cooldownSeconds() < 0 || kit.cooldownSeconds() > 86_400) {
            errors.add(prefix + "cooldown-seconds must be between 0 and 86400");
        }
        if (kit.items() == null || kit.armor() == null || kit.offhand() == null
                || kit.potionEffects() == null) {
            errors.add(prefix + "items, armor, offhand, and potion-effects lists must be present");
            return ValidationResult.fail(errors);
        }
        if (kit.items().isEmpty() && kit.armor().isEmpty() && kit.offhand().isEmpty()) {
            errors.add(prefix + "at least one item, armor piece, or offhand item is required");
        }
        if ((kit.combatProfile() == CombatProfile.LEGACY_1_8)
                && kit.modes() != null && kit.modes().contains(GameMode.CRYSTAL)) {
            errors.add(prefix + "Legacy Crystal PvP kits are disabled until independently verified");
        }

        validateItems(prefix + "items", kit.items(), materialExists, errors);
        validateItems(prefix + "armor", kit.armor(), materialExists, errors);
        validateItems(prefix + "offhand", kit.offhand(), materialExists, errors);

        for (String effect : kit.potionEffects()) {
            String[] parts = effect.split(":");
            if (parts.length != 3) {
                errors.add(prefix + "potion-effects entry '" + effect
                        + "' must be EFFECT:amplifier:durationSeconds");
                continue;
            }
            try {
                int amplifier = Integer.parseInt(parts[1]);
                int duration = Integer.parseInt(parts[2]);
                if (amplifier < 0 || amplifier > 10 || duration < 1 || duration > 3600) {
                    errors.add(prefix + "potion-effects '" + effect
                            + "' amplifier must be 0..10 and duration 1..3600 seconds");
                }
            } catch (NumberFormatException e) {
                errors.add(prefix + "potion-effects '" + effect + "' has non-numeric values");
            }
        }
        return errors.isEmpty() ? ValidationResult.ok() : ValidationResult.fail(errors);
    }

    private static void validateItems(String prefix, List<KitItem> items,
                                      Predicate<String> materialExists, List<String> errors) {
        for (KitItem item : items) {
            if (item == null) {
                errors.add(prefix + ": null entry");
                continue;
            }
            if (item.material() == null || !materialExists.test(item.material().toUpperCase(Locale.ROOT))) {
                errors.add(prefix + ": unknown material '" + item.material() + "'");
            }
            if (item.amount() < 1 || item.amount() > 64) {
                errors.add(prefix + ": amount for " + item.material() + " must be 1..64");
            }
            if (item.slot() < 0 || item.slot() > 40) {
                errors.add(prefix + ": slot for " + item.material() + " must be 0..40");
            }
            if (item.enchantments() != null) {
                item.enchantments().forEach((name, level) -> {
                    if (level < 1 || level > 255) {
                        errors.add(prefix + ": enchantment '" + name + "' level must be 1..255");
                    }
                });
            }
        }
    }

    public static boolean appliesTo(KitDefinition kit, GameMode mode) {
        return kit.enabled() && kit.modes() != null && kit.modes().contains(mode);
    }

    public static boolean matches(KitDefinition kit, GameMode mode, CombatProfile profile) {
        return appliesTo(kit, mode)
                && (kit.combatProfile() == null || kit.combatProfile() == profile);
    }
}
