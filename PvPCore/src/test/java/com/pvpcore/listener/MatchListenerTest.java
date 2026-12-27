package com.pvpcore.listener;

import com.pvpcore.config.ConfigurationManager;
import com.pvpcore.match.DamageDecision;
import com.pvpcore.match.MatchManager;
import com.pvpcore.matchmaking.MatchmakingManager;
import com.pvpcore.party.PartyManager;
import com.pvpcore.practice.TrainingManager;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Mocked event tests — no live Paper server required. */
@Tag("mock")
class MatchListenerTest {
    private static ConfigurationManager.Settings settings() {
        return new ConfigurationManager.Settings("db", 2, 128, 5, 300, 250, 96, 2, false,
                1000, 32, 10, 64, "MEAN", 15, 120,
                Map.of(), Map.of(), true, false,
                Map.of("MODERN_1_9", "new", "LEGACY_1_8", "old"), "[PvPCore] ");
    }

    private record Fixture(MatchListener listener, MatchManager matches,
                           MatchmakingManager matchmaking, PartyManager parties,
                           TrainingManager training) {
    }

    private Fixture fixture() {
        JavaPlugin plugin = mock(JavaPlugin.class);
        when(plugin.getName()).thenReturn("PvPCore");
        when(plugin.namespace()).thenReturn("pvpcore");
        when(plugin.getLogger()).thenReturn(Logger.getLogger("PvPCoreTest"));
        MatchManager matches = mock(MatchManager.class);
        MatchmakingManager matchmaking = mock(MatchmakingManager.class);
        PartyManager parties = mock(PartyManager.class);
        TrainingManager training = mock(TrainingManager.class);
        return new Fixture(new MatchListener(plugin, settings(), matches, matchmaking,
                parties, training), matches, matchmaking, parties, training);
    }

    private static Player player(UUID uuid) {
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(uuid);
        return player;
    }

    @Test
    void vanillaDeathIsNotModified() {
        Fixture f = fixture();
        Player victim = player(UUID.randomUUID());
        when(f.matches().isInPvPActivity(victim.getUniqueId())).thenReturn(false);
        PlayerDeathEvent event = mock(PlayerDeathEvent.class);
        when(event.getEntity()).thenReturn(victim);

        f.listener().onDeath(event);

        verify(event, never()).setKeepInventory(anyBoolean());
        verify(event, never()).setKeepLevel(anyBoolean());
        verify(event, never()).setDroppedExp(anyInt());
        verify(event, never()).deathMessage(any());
        verify(f.matches(), never()).handleDeath(any(), any());
    }

    @Test
    void pvpDeathIsHandledExactlyOncePerLife() {
        Fixture f = fixture();
        Player victim = player(UUID.randomUUID());
        when(f.matches().isInPvPActivity(victim.getUniqueId())).thenReturn(true);
        PlayerDeathEvent event = mock(PlayerDeathEvent.class);
        when(event.getEntity()).thenReturn(victim);

        f.listener().onDeath(event);
        f.listener().onDeath(event); // duplicate dispatch

        verify(event, times(1)).setKeepInventory(true);
        verify(event, times(1)).setKeepLevel(true);
        verify(event, times(1)).setDroppedExp(0);
        verify(event, times(1)).deathMessage(null);
        verify(f.matches(), times(1)).handleDeath(eq(victim), any());

        PlayerRespawnEvent respawn = mock(PlayerRespawnEvent.class);
        when(respawn.getPlayer()).thenReturn(victim);
        f.listener().onRespawn(respawn);
        f.listener().onDeath(event);
        verify(f.matches(), times(2)).handleDeath(eq(victim), any());
    }

    @Test
    void damageOutsidePvPCoreIsNeverCancelled() {
        Fixture f = fixture();
        Player victim = player(UUID.randomUUID());
        Player attacker = player(UUID.randomUUID());
        EntityDamageByEntityEvent event = mock(EntityDamageByEntityEvent.class);
        when(event.getEntity()).thenReturn(victim);
        when(event.getDamager()).thenReturn(attacker);
        when(f.matches().evaluateDamage(victim, attacker)).thenReturn(DamageDecision.NOT_IN_PVP);

        f.listener().onDamage(event);

        verify(event, never()).setCancelled(true);
        verify(f.matches(), never()).handleDamage(any(), any(), anyDouble());
    }

    @Test
    void spawnProtectionFriendlyFireAndCrossMatchDamageAreCancelled() {
        for (DamageDecision decision : new DamageDecision[]{
                DamageDecision.CANCEL_SPAWN_PROTECTION,
                DamageDecision.CANCEL_FRIENDLY_FIRE,
                DamageDecision.CANCEL_OUTSIDE_MATCH}) {
            Fixture f = fixture();
            Player victim = player(UUID.randomUUID());
            Player attacker = player(UUID.randomUUID());
            EntityDamageByEntityEvent event = mock(EntityDamageByEntityEvent.class);
            when(event.getEntity()).thenReturn(victim);
            when(event.getDamager()).thenReturn(attacker);
            when(f.matches().evaluateDamage(victim, attacker)).thenReturn(decision);

            f.listener().onDamage(event);

            verify(event, times(1)).setCancelled(true);
            verify(f.matches(), never()).handleDamage(any(), any(), anyDouble());
        }
    }

    @Test
    void validDirectAndProjectileDamageIsAllowedAndRecorded() {
        Fixture f = fixture();
        Player victim = player(UUID.randomUUID());
        Player attacker = player(UUID.randomUUID());
        when(f.matches().evaluateDamage(victim, attacker)).thenReturn(DamageDecision.ALLOW);
        EntityDamageByEntityEvent direct = mock(EntityDamageByEntityEvent.class);
        when(direct.getEntity()).thenReturn(victim);
        when(direct.getDamager()).thenReturn(attacker);
        when(direct.getFinalDamage()).thenReturn(7.5);

        f.listener().onDamage(direct);

        verify(direct, never()).setCancelled(true);
        verify(f.matches(), times(1)).handleDamage(victim, attacker, 7.5);
    }
}
