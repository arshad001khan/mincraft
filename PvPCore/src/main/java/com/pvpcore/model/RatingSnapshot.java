package com.pvpcore.model;

import java.util.UUID;

public record RatingSnapshot(
        UUID uuid,
        QueueType queueType,
        int rating,
        int peakRating,
        int provisionalMatches,
        Tier tier,
        long lastRatedAt) {
}
