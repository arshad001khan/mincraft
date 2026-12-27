package com.pvpcore.integration;

import com.pvpcore.config.ConfigurationManager;
import com.pvpcore.model.CombatProfile;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Version-guarded soft-depend adapter for OldCombatMechanics 2.9.0.
 *
 * <p>Verified against the released jar via javap: OCM registers
 * {@code kernitus.plugin.OldCombatMechanics.api.OldCombatMechanicsAPI} in Bukkit's
 * ServicesManager with getModesetNames(), getModesetForPlayer(Player),
 * setModesetForPlayer(Player, String), and clearAllModuleOverridesForPlayer(Player).
 * Reflection avoids a hard compile dependency and tolerates absent plugins.
 * Per-arena/per-player switching on Paper 1.21.11 is NOT claimed as verified on a
 * live server until runtime testing is completed.</p>
 */
public final class IntegrationAdapter {
    private static final String OCM_API_CLASS =
            "kernitus.plugin.OldCombatMechanics.api.OldCombatMechanicsAPI";

    private final JavaPlugin plugin;
    private final ConfigurationManager.Settings settings;
    private final Map<CombatProfile, String> modesets = new java.util.EnumMap<>(CombatProfile.class);
    private final Map<UUID, String> previousModesets = new HashMap<>();
    private Object ocmApi;
    private Method getModesetNames;
    private Method getModesetForPlayer;
    private Method setModesetForPlayer;
    private Method clearAllOverrides;

    public IntegrationAdapter(JavaPlugin plugin, ConfigurationManager.Settings settings) {
        this.plugin = plugin;
        this.settings = settings;
        settings.ocmModesets().forEach((profile, modeset) ->
                modesets.put(CombatProfile.valueOf(profile), modeset));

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
        Plugin ocm = Bukkit.getPluginManager().getPlugin("OldCombatMechanics");
        if (ocm == null || !ocm.isEnabled()) {
            plugin.getLogger().warning("OldCombatMechanics is not installed or not enabled");
            return;
        }
        try {
            Class<?> apiClass = Class.forName(OCM_API_CLASS);
            RegisteredServiceProvider<?> provider =
                    Bukkit.getServicesManager().getRegistration(apiClass);
            if (provider == null) {
                plugin.getLogger().warning("OldCombatMechanics API service is not registered");
                return;
            }
            ocmApi = provider.getProvider();
            getModesetNames = apiClass.getMethod("getModesetNames");
            getModesetForPlayer = apiClass.getMethod("getModesetForPlayer", Player.class);
            setModesetForPlayer = apiClass.getMethod("setModesetForPlayer", Player.class, String.class);
            clearAllOverrides = apiClass.getMethod("clearAllModuleOverridesForPlayer", Player.class);
            plugin.getLogger().info("OldCombatMechanics API attached; modesets="
                    + getModesetNames.invoke(ocmApi));
        } catch (ReflectiveOperationException e) {
            ocmApi = null;
            plugin.getLogger().warning("OldCombatMechanics API unavailable: " + e.getMessage());
        }
    }

    public boolean isOcmEnabled() {
        Plugin ocm = Bukkit.getPluginManager().getPlugin("OldCombatMechanics");
        return Boolean.TRUE.equals(settings.integrations().get("old-combat-mechanics"))
                && ocm != null && ocm.isEnabled();
    }

    public boolean isOcmAvailable() {
        return ocmApi != null && getModesetNames != null && getModesetForPlayer != null
                && setModesetForPlayer != null && clearAllOverrides != null;
    }

    public boolean isCombatProfileRequired() {
        return settings.combatProfileRequired();
    }

    public boolean isLegacyCrystalEnabled() {
        return settings.legacyCrystalEnabled();
    }

    /** True when this profile can be applied right now (plugin, service, modeset all present). */
    public boolean supportsProfile(CombatProfile profile) {
        if (!isOcmAvailable()) return false;
        String target = modesets.get(profile);
        if (target == null) return false;
        try {
            @SuppressWarnings("unchecked")
            Set<String> available = (Set<String>) getModesetNames.invoke(ocmApi);
            return available.contains(target);
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    public String modesetFor(CombatProfile profile) {
        return modesets.getOrDefault(profile, "new");
    }

    /**
     * Apply the arena's combat profile and verify the result via getModesetForPlayer.
     * Returns false on any missing API, exception, or failed verification.
     */
    public boolean applyCombatProfile(Player player, CombatProfile profile) {
        if (!supportsProfile(profile)) {
            plugin.getLogger().warning("Cannot apply combat profile " + profile
                    + ": OCM service or configured modeset unavailable");
            return false;
        }
        String target = modesets.get(profile);
        UUID uuid = player.getUniqueId();
        try {
            String current = (String) getModesetForPlayer.invoke(ocmApi, player);
            previousModesets.putIfAbsent(uuid, current);
            clearAllOverrides.invoke(ocmApi, player);
            setModesetForPlayer.invoke(ocmApi, player, target);
            String verified = (String) getModesetForPlayer.invoke(ocmApi, player);
            if (!target.equals(verified)) {
                plugin.getLogger().severe("OCM profile verification failed for "
                        + player.getName() + ": expected " + target + " but got " + verified);
                restoreCombatProfile(player);
                return false;
            }
            return true;
        } catch (ReflectiveOperationException e) {
            plugin.getLogger().warning("Could not apply OCM modeset for " + player.getName()
                    + ": " + e.getMessage());
            restoreCombatProfile(player);
            return false;
        }
    }

    /** Restore the player's previous modeset and verify. */
    public boolean restoreCombatProfile(Player player) {
        if (!isOcmAvailable()) return false;
        UUID uuid = player.getUniqueId();
        String previous = previousModesets.remove(uuid);
        if (previous == null) return true;
        try {
            clearAllOverrides.invoke(ocmApi, player);
            setModesetForPlayer.invoke(ocmApi, player, previous);
            String verified = (String) getModesetForPlayer.invoke(ocmApi, player);
            if (!previous.equals(verified)) {
                plugin.getLogger().severe("OCM profile restoration failed for "
                        + player.getName() + ": expected " + previous + " but got " + verified);
                previousModesets.put(uuid, previous);
                return false;
            }
            return true;
        } catch (ReflectiveOperationException e) {
            plugin.getLogger().warning("Could not restore OCM modeset for "
                    + player.getName() + ": " + e.getMessage());
            previousModesets.put(uuid, previous);
            return false;
        }
    }

    /** Clean stored profile state when a player disconnects to avoid stale state leaks. */
    public void forgetPlayer(UUID uuid) {
        previousModesets.remove(uuid);
    }

    public boolean isGrimAcPresent() {
        return Bukkit.getPluginManager().getPlugin("GrimAC") != null;
    }

    public boolean isLuckPermsPresent() {
        return Bukkit.getPluginManager().getPlugin("LuckPerms") != null;
    }
}
