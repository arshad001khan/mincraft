package kernitus.plugin.OldCombatMechanics.api;

import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.Set;

/** Test-only mirror of the verified OCM 2.9.0 API signatures (javap of released jar). */
public interface OldCombatMechanicsAPI {
    Set<String> getModesetNames();
    Set<String> getAllowedModesets(World world);
    String getModesetForPlayer(Player player);
    void setModesetForPlayer(Player player, String modeset);
    void forceEnableModuleForPlayer(Player player, String module);
    void forceDisableModuleForPlayer(Player player, String module);
    void clearModuleOverrideForPlayer(Player player, String module);
    void clearAllModuleOverridesForPlayer(Player player);
    PlayerModuleOverride getModuleOverrideForPlayer(Player player, String module);
    Map<String, PlayerModuleOverride> getModuleOverridesForPlayer(Player player);
    void setModuleOverridesForPlayer(Player player, Map<String, ? extends PlayerModuleOverride> overrides);
    boolean isModuleEnabledForPlayer(Player player, String module);
    boolean hasAnyOverrideForPlayer(Player player);
    Set<String> getModuleNames();
}
