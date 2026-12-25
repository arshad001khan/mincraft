package com.pvpcore.stats;

import com.pvpcore.database.Repository;
import com.pvpcore.model.*;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Aggregates per-mode kills/deaths/wins/losses and streaks. */
public final class StatisticsManager {
    private final Repository repository;
    private final Map<UUID, Map<GameMode, PlayerStatRecord>> cache = new ConcurrentHashMap<>();

    public StatisticsManager(Repository repository) {
        this.repository = repository;
    }

    public PlayerStatRecord stats(UUID uuid, GameMode mode) {
        return cache.computeIfAbsent(uuid, ignored -> new ConcurrentHashMap<>())
                .computeIfAbsent(mode, m -> repository.loadStats(uuid, m)
                        .orElseGet(() -> PlayerStatRecord.empty(m)));
    }

    public Optional<PlayerStatRecord> cached(UUID uuid, GameMode mode) {
        Map<GameMode, PlayerStatRecord> byMode = cache.get(uuid);
        return byMode == null ? Optional.empty() : Optional.ofNullable(byMode.get(mode));
    }

    /** Incremental kill/death recording for persistent FFA and training. */
    public void recordKill(UUID uuid, GameMode mode) {
        PlayerStatRecord stats = stats(uuid, mode);
        stats.recordKill();
        repository.db().runAsync(() -> repository.saveStats(uuid, stats, System.currentTimeMillis()))
                .exceptionally(error -> null);
    }

    public void recordDeath(UUID uuid, GameMode mode) {
        PlayerStatRecord stats = stats(uuid, mode);
        stats.recordDeath();
        repository.db().runAsync(() -> repository.saveStats(uuid, stats, System.currentTimeMillis()))
                .exceptionally(error -> null);
    }

    public void applyMatch(MatchRecord match) {
        GameMode mode = match.queueType().mode();
        if (mode == GameMode.PRACTICE
                && (match.queueType() == QueueType.TRAINING_COMBO
                || match.queueType() == QueueType.TRAINING_AIM)) {
            return; // Training has no ranked stats
        }
        int winner = match.winnerSide() == null ? -1 : match.winnerSide();
        long now = System.currentTimeMillis();
        for (ParticipantStats p : match.participants()) {
            PlayerStatRecord stats = stats(p.uuid(), mode);
            for (int i = 0; i < p.kills(); i++) stats.recordKill();
            for (int i = 0; i < p.deaths(); i++) stats.recordDeath();
            if (winner == p.teamId()) {
                stats.recordWin();
            } else if (winner >= 0) {
                stats.recordLoss();
            }
            repository.db().runAsync(() -> repository.saveStats(p.uuid(), stats, now))
                    .exceptionally(error -> {
                        throw new IllegalStateException("Failed to save stats for " + p.uuid(), error);
                    });
        }
    }
}
