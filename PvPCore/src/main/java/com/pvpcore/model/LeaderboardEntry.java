package com.pvpcore.model;

import java.util.UUID;

public record LeaderboardEntry(UUID uuid, String username, int rating, Tier tier, int rank) {
}
