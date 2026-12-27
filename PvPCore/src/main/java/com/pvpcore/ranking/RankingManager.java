package com.pvpcore.ranking;

import com.pvpcore.config.ConfigurationManager;
import com.pvpcore.database.Repository;
import com.pvpcore.model.*;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Configurable ELO rating, team rating, tiers, and anti-farming safeguards. */
public final class RankingManager {
    private final Repository repository;
    private final ConfigurationManager.Settings settings;
    private final Map<QueueType, Map<UUID, RatingSnapshot>> cache = new ConcurrentHashMap<>();
    private final Map<UUID, Map<UUID, Long>> recentOpponents = new ConcurrentHashMap<>();

    public RankingManager(Repository repository, ConfigurationManager.Settings settings) {
        this.repository = repository;
        this.settings = settings;
    }

    public static double expectedScore(int ratingA, int ratingB) {
        return 1.0 / (1.0 + Math.pow(10.0, (ratingB - ratingA) / 400.0));
    }

    public int kFactor(int provisionalMatches) {
        return provisionalMatches < settings.provisionalMatches()
                ? settings.provisionalKFactor()
                : settings.kFactor();
    }

    public int computeDelta(int selfRating, int opponentRating, double actualScore,
                            int provisionalMatches) {
        double expected = expectedScore(selfRating, opponentRating);
        return (int) Math.round(kFactor(provisionalMatches) * (actualScore - expected));
    }

    public int teamRating(List<RatingSnapshot> members) {
        if (members.isEmpty()) return settings.startingRating();
        long sum = members.stream().mapToLong(RatingSnapshot::rating).sum();
        return "SUM".equals(settings.teamRatingMode())
                ? (int) Math.min(Integer.MAX_VALUE, sum)
                : (int) Math.round((double) sum / members.size());
    }

    public Tier tierFor(int rating) {
        return Tier.fromRating(rating, settings.tierThresholds());
    }

    /** Cache-only lookup: never performs SQL on the calling (main) thread. */
    public RatingSnapshot snapshot(UUID uuid, QueueType queue) {
        Map<UUID, RatingSnapshot> byQueue = cache.computeIfAbsent(queue, ignored -> new ConcurrentHashMap<>());
        return byQueue.getOrDefault(uuid, new RatingSnapshot(uuid, queue, settings.startingRating(),
                settings.startingRating(), 0,
                tierFor(settings.startingRating()), System.currentTimeMillis()));
    }

    /** Async preload for online players so main-thread match setup hits the cache. */
    public void preload(UUID uuid) {
        repository.db().runAsync(() -> {
            for (QueueType ranked : QueueType.values()) {
                if (!ranked.ranked()) continue;
                RatingSnapshot loaded = repository.loadRating(uuid, ranked)
                        .orElseGet(() -> new RatingSnapshot(uuid, ranked, settings.startingRating(),
                                settings.startingRating(), 0,
                                tierFor(settings.startingRating()), System.currentTimeMillis()));
                cache.computeIfAbsent(ranked, ignored -> new ConcurrentHashMap<>()).put(uuid, loaded);
            }
        }).exceptionally(error -> null);
    }

    /**
     * Validates anti-farming rules and applies ELO deltas to ranked matches.
     * Returns validation flags; empty means the result was rated normally.
     */
    public List<String> applyResult(MatchRecord match) {
        if (!match.ranked() || !match.queueType().ranked()) {
            return List.of();
        }
        List<String> flags = new ArrayList<>();
        int minDurationTicks = settings.minRankedDurationSeconds() * 20;
        if (match.durationTicks() < minDurationTicks) {
            flags.add("MIN_DURATION");
        }
        long now = System.currentTimeMillis();
        long cooldownMillis = settings.rematchCooldownSeconds() * 1000L;
        for (ParticipantStats p : match.participants()) {
            Map<UUID, Long> history = recentOpponents.computeIfAbsent(p.uuid(), ignored -> new ConcurrentHashMap<>());
            for (ParticipantStats other : match.participants()) {
                if (other.uuid().equals(p.uuid())) continue;
                Long last = history.get(other.uuid());
                if (last != null && now - last < cooldownMillis) {
                    if (!flags.contains("RECENT_REMATCH")) {
                        flags.add("RECENT_REMATCH");
                    }
                    break;
                }
            }
        }
        if (!flags.isEmpty()) {
            match.ranked(false);
            match.validationFlags(String.join(",", flags));
            return flags;
        }

        Map<Integer, Integer> teamRatings = new HashMap<>();
        for (int teamId : Set.of(0, 1)) {
            List<RatingSnapshot> members = match.team(teamId).stream()
                    .map(p -> snapshot(p.uuid(), match.queueType()))
                    .toList();
            teamRatings.put(teamId, teamRating(members));
        }
        int winnerSide = match.winnerSide() == null ? -1 : match.winnerSide();

        for (ParticipantStats p : match.participants()) {
            RatingSnapshot before = snapshot(p.uuid(), match.queueType());
            int opponentRating = teamRatings.getOrDefault(1 - p.teamId(), settings.startingRating());
            double actual = (winnerSide == p.teamId()) ? 1.0 : (winnerSide == -1 ? 0.5 : 0.0);
            int delta = computeDelta(before.rating(), opponentRating, actual, before.provisionalMatches());
            RatingSnapshot after = new RatingSnapshot(
                    p.uuid(), match.queueType(),
                    Math.max(0, before.rating() + delta),
                    Math.max(before.peakRating(), Math.max(0, before.rating() + delta)),
                    before.provisionalMatches() + 1,
                    tierFor(Math.max(0, before.rating() + delta)),
                    now);
            p.ratingBefore(before.rating());
            p.ratingDelta(after.rating() - before.rating());
            p.ratingAfter(after.rating());
            cache.computeIfAbsent(match.queueType(), ignored -> new ConcurrentHashMap<>())
                    .put(p.uuid(), after);
            repository.db().runAsync(() -> repository.saveRating(after))
                    .exceptionally(error -> {
                        throw new IllegalStateException("Failed to save rating for " + p.uuid(), error);
                    });

            Map<UUID, Long> history = recentOpponents.computeIfAbsent(p.uuid(), ignored -> new ConcurrentHashMap<>());
            for (ParticipantStats other : match.participants()) {
                if (!other.uuid().equals(p.uuid())) {
                    history.put(other.uuid(), now);
                }
            }
        }
        return List.of();
    }
}
