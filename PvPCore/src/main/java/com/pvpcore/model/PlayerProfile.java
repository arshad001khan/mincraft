package com.pvpcore.model;

import java.util.UUID;

/** Persisted identity record for a player, keyed by Mojang UUID. */
public record PlayerProfile(UUID uuid, String username, long firstSeen, long lastSeen) {
}
