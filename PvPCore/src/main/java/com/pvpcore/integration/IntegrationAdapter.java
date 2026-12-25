package com.pvpcore.integration;

import com.pvpcore.config.ConfigurationManager;
import com.pvpcore.model.CombatProfile;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.lang.reflect.Method;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Version-guarded soft-depend adapter. OldCombatMechanics 2.9.0 was verified via javap:
 * it registers {@code kernitus.plugin.OldCombatMechanics.api.OldCombatMechanicsAPI} in
 * Bukkit's ServicesManager with getModesetNames(), getModesetForPlayer(Player),
 * setModesetForPlayer(Player, String) and clearAllModuleOverridesForPlayer(Player).
 * Reflection avoids a hard compile dependency and tolerates absent plugins.
 */
public final class IntegrationAdapter {
    private static final String OCM_API_CLASS =
            "kernitus.plugin.OldCombatMechanics.api.OldCombatMechanicsAPI";

    private final JavaPlugin plugin;
    private final Map<CombatProfile, String> modesets = new EnumMap<>(CombatProfile.class);
    private final Map<UUID, String> previousModesets = new HashMap<>();
    private Object ocmApi;
    private Method getModesetNames;
    private Method getModesetForPlayer;
    private Method setModesetForPlayer;
    private Method clearAllOverrides;

    public IntegrationAdapter(JavaPlugin plugin, ConfigurationManager.Settings settings) {
        this.plugin = plugin;
        var cfg = plugin.getConfig();
        modesets.put(CombatProfile.LEGACY_1_8,
                cfg.getString("integration.ocm-modesets.LEGACY_1_8", "old"));
        modesets.put(CombatProfile.MODERN_1_9,
                cfg.getString("integration.ocm-modesets.MODERN_1_9", "new"));

        if (Boolean.TRUE.equals(settings.integrations().get("old-combat-mechanics"))) {
            tryInitOcm();
        }
        if (Boolean.TRUE.equals(settings.integrations().get("grim-ac"))
                && Bukkit.getPluginManager().getPlugin("GrimAC") == null) {
            plugin.getLogger().warning("GrimAC is enabled in config but not installed");
        }
        if (Boolean.TRUE.equals(settings.integrations().get("luck-perms"))
                && Bukkit.getPluginManager().getPlugin("LuckPerms") == null) {
            plugin.getLogger().warning("LuckPerms is enabled in config but not installed");
        }
    }

    private void tryInitOcm() {
        try {
            Class<?> apiClass = Class.forName(OCM_API_CLASS);
            RegisteredServiceProvider<?> provider =
                    Bukkit.getServicesManager().getRegistration(apiClass);
            if (provider == null) {
                plugin.getLogger().warning("OldCombatMechanics API service not registered yet");
                return;
            }
            ocmApi = provider.getProvider();
            getModesetNames = apiClass.getMethod("getModesetNames");
            getModesetForPlayer = apiClass.getMethod("getModesetForPlayer", Player.class);
            setModesetForPlayer = apiClass.getMethod("setModesetForPlayer", Player.class, String.class);
            clearAllOverrides = apiClass.getMethod("clearAllModuleOverridesForPlayer", Player.class);
            plugin.getLogger().info("OldCombatMechanics API attached; modesets=" + getModesetNames.invoke(ocmApi));
        } catch (ReflectiveOperationException e) {
            plugin.getLogger().warning("Could not attach OldCombatMechanics API: " + e.getMessage());
            ocmApi = null;
        }
    }

    public boolean isOcmAvailable() {
        return ocmApi != null;
    }

    public boolean isGrimAcPresent() {
        return Bukkit.getPluginManager().getPlugin("GrimAC") != null;
    }

    public boolean isLuckPermsPresent() {
        return Bukkit.getPluginManager().getPlugin("LuckPerms") != null;
    }

    /** Apply the arena's combat profile to a player, saving their previous modeset. */
    public boolean applyCombatProfile(Player player, CombatProfile profile) {
        if (ocmApi == null) return false;
        String target = modesets.get(profile);
        if (target == null) return false;
        try {
            @SuppressWarnings("unchecked")
            Set<String> available = (Set<String>) getModesetNames.invoke(ocmApi);
            if (!available.contains(target)) {
                plugin.getLogger().warning("OCM modeset '" + target + "' not configured; "
                        + "available=" + available);
                return false;
            }
            previousModesets.putIfAbsent(player.getUniqueId(),
                    (String) getModesetForPlayer.invoke(ocmApi, player));
            clearAllOverrides.invoke(ocmApi, player);
            setModesetForPlayer.invoke(ocmApi, player, target);
            return true;
        } catch (ReflectiveOperationException e) {
            plugin.getLogger().warning("Could not apply OCM modeset: " + e.getMessage());
            return false;
        }
    }

    public void restoreCombatProfile(Player player) {
        if (ocmApi == null) return;
        String previous = previousModesets.remove(player.getUniqueId());
        if (previous == null) return;
        try {
            clearAllOverrides.invoke(ocmApi, player);
            setModesetForPlayer.invoke(ocmApi, player, previous);
        } catch (ReflectiveOperationException e) {
            plugin.getLogger().warning("Could not restore OCM modeset: " + e.getMessage());
        }
    }

    public String modesetFor(CombatProfile profile) {
        return modesets.getOrDefault(profile, "new").toLowerCase(Locale.ROOT);
    }
}
