package com.pvpcore.integration;

import com.pvpcore.config.ConfigurationManager;
import com.pvpcore.model.CombatProfile;
import kernitus.plugin.OldCombatMechanics.api.OldCombatMechanicsAPI;
import kernitus.plugin.OldCombatMechanics.api.PlayerModuleOverride;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.ServicesManager;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Mocked OCM API tests — no real OldCombatMechanics or Paper server required. */
@Tag("mock")
class IntegrationAdapterTest {
    private static ConfigurationManager.Settings settings() {
        return new ConfigurationManager.Settings("db", 2, 128, 5, 300, 250, 96, 2, false,
                1000, 32, 10, 64, "MEAN", 15, 120,
                Map.of("BRONZE", 0, "SILVER", 800, "GOLD", 1000,
                        "PLATINUM", 1200, "DIAMOND", 1400, "MASTER", 1600),
                Map.of("old-combat-mechanics", true, "grim-ac", true,
                        "luck-perms", true, "placeholder-api", false),
                true, false,
                Map.of("MODERN_1_9", "new", "LEGACY_1_8", "old"), "[PvPCore] ");
    }

    private static final class FakeOcmApi implements OldCombatMechanicsAPI {
        private final Set<String> modesets;
        private final Map<UUID, String> playerModesets = new HashMap<>();
        private boolean silentFailure;
        private boolean throwingFailure;

        FakeOcmApi(Set<String> modesets) {
            this.modesets = modesets;
        }

        @Override public Set<String> getModesetNames() { return modesets; }
        @Override public Set<String> getAllowedModesets(World world) { return modesets; }
        @Override public String getModesetForPlayer(Player player) {
            return playerModesets.getOrDefault(player.getUniqueId(), "new");
        }
        @Override public void setModesetForPlayer(Player player, String modeset) {
            if (throwingFailure) throw new IllegalStateException("simulated OCM failure");
            if (!silentFailure) playerModesets.put(player.getUniqueId(), modeset);
        }
        @Override public void forceEnableModuleForPlayer(Player player, String module) { }
        @Override public void forceDisableModuleForPlayer(Player player, String module) { }
        @Override public void clearModuleOverrideForPlayer(Player player, String module) { }
        @Override public void clearAllModuleOverridesForPlayer(Player player) { }
        @Override public PlayerModuleOverride getModuleOverrideForPlayer(Player player, String module) {
            return PlayerModuleOverride.DEFAULT;
        }
        @Override public Map<String, PlayerModuleOverride> getModuleOverridesForPlayer(Player player) {
            return Map.of();
        }
        @Override public void setModuleOverridesForPlayer(Player player,
                                                         Map<String, ? extends PlayerModuleOverride> overrides) { }
        @Override public boolean isModuleEnabledForPlayer(Player player, String module) { return true; }
        @Override public boolean hasAnyOverrideForPlayer(Player player) { return false; }
        @Override public Set<String> getModuleNames() { return Set.of(); }
    }

    private static Player player(UUID uuid) {
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(uuid);
        when(player.getName()).thenReturn("Tester");
        return player;
    }

    private static ServicesManager servicesWith(OldCombatMechanicsAPI api) {
        ServicesManager services = mock(ServicesManager.class);
        if (api != null) {
            @SuppressWarnings("unchecked")
            RegisteredServiceProvider<OldCombatMechanicsAPI> provider = mock(RegisteredServiceProvider.class);
            when(provider.getProvider()).thenReturn(api);
            when(services.getRegistration(eq(OldCombatMechanicsAPI.class))).thenReturn(provider);
        }
        return services;
    }

    private static PluginManager pluginManagerWithOcm(boolean installed) {
        PluginManager manager = mock(PluginManager.class);
        if (installed) {
            Plugin ocm = mock(Plugin.class);
            when(ocm.isEnabled()).thenReturn(true);
            when(manager.getPlugin("OldCombatMechanics")).thenReturn(ocm);
        }
        return manager;
    }

    private static JavaPlugin owner() {
        JavaPlugin plugin = mock(JavaPlugin.class);
        when(plugin.getLogger()).thenReturn(Logger.getLogger("PvPCoreTest"));
        return plugin;
    }

    private static void setUpBukkit(MockedStatic<Bukkit> bukkit, boolean ocmInstalled,
                                    OldCombatMechanicsAPI api) {
        PluginManager pluginManager = pluginManagerWithOcm(ocmInstalled);
        ServicesManager servicesManager = servicesWith(api);
        bukkit.when(Bukkit::getPluginManager).thenReturn(pluginManager);
        bukkit.when(Bukkit::getServicesManager).thenReturn(servicesManager);
    }

    @Test
    void ocmMissingIsReportedAndProfileNotSupported() {
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            setUpBukkit(bukkit, false, null);
            IntegrationAdapter adapter = new IntegrationAdapter(owner(), settings());
            assertFalse(adapter.isOcmEnabled());
            assertFalse(adapter.isOcmAvailable());
            assertTrue(adapter.isCombatProfileRequired());
            assertFalse(adapter.supportsProfile(CombatProfile.LEGACY_1_8));
            assertFalse(adapter.supportsProfile(CombatProfile.MODERN_1_9));
        }
    }

    @Test
    void ocmApiServiceUnavailableIsHandled() {
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            setUpBukkit(bukkit, true, null);
            IntegrationAdapter adapter = new IntegrationAdapter(owner(), settings());
            assertTrue(adapter.isOcmEnabled());
            assertFalse(adapter.isOcmAvailable());
            assertFalse(adapter.supportsProfile(CombatProfile.MODERN_1_9));
        }
    }

    @Test
    void appliesProfileAndRestoresPreviousProfile() {
        FakeOcmApi api = new FakeOcmApi(Set.of("new", "old"));
        UUID uuid = UUID.randomUUID();
        Player p = player(uuid);
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            setUpBukkit(bukkit, true, api);
            IntegrationAdapter adapter = new IntegrationAdapter(owner(), settings());
            assertTrue(adapter.supportsProfile(CombatProfile.LEGACY_1_8));
            assertTrue(adapter.applyCombatProfile(p, CombatProfile.LEGACY_1_8));
            assertEquals("old", api.getModesetForPlayer(p));
            assertTrue(adapter.restoreCombatProfile(p));
            assertEquals("new", api.getModesetForPlayer(p));
            adapter.forgetPlayer(uuid);
        }
    }

    @Test
    void applicationFailureRestoresStateAndReturnsFalse() {
        FakeOcmApi api = new FakeOcmApi(Set.of("new", "old"));
        api.throwingFailure = true;
        Player p = player(UUID.randomUUID());
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            setUpBukkit(bukkit, true, api);
            IntegrationAdapter adapter = new IntegrationAdapter(owner(), settings());
            assertFalse(adapter.applyCombatProfile(p, CombatProfile.LEGACY_1_8));
            assertEquals("new", api.getModesetForPlayer(p));
        }
    }

    @Test
    void verificationFailureReturnsFalse() {
        FakeOcmApi api = new FakeOcmApi(Set.of("new", "old"));
        api.silentFailure = true;
        Player p = player(UUID.randomUUID());
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            setUpBukkit(bukkit, true, api);
            IntegrationAdapter adapter = new IntegrationAdapter(owner(), settings());
            assertFalse(adapter.applyCombatProfile(p, CombatProfile.LEGACY_1_8));
            assertEquals("new", api.getModesetForPlayer(p));
        }
    }
}
