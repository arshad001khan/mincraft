package com.pvpcore.model;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Authoritative server-side match state and persisted result. */
public final class MatchRecord {
    private final UUID id = UUID.randomUUID();
    private final QueueType queueType;
    private final CombatProfile combatProfile;
    private final ArenaDefinition arena;
    private final List<ParticipantStats> participants = new ArrayList<>();
    private MatchState state = MatchState.QUEUED;
    private long startedAt;
    private long endedAt;
    private int durationTicks;
    private Integer winnerSide;
    private String resultReason;
    private String validationFlags = "";
    private boolean ranked;

    public MatchRecord(QueueType queueType, CombatProfile combatProfile, ArenaDefinition arena, boolean ranked) {
        this.queueType = queueType;
        this.combatProfile = combatProfile;
        this.arena = arena;
        this.ranked = ranked;
    }

    public UUID id() { return id; }
    public QueueType queueType() { return queueType; }
    public CombatProfile combatProfile() { return combatProfile; }
    public ArenaDefinition arena() { return arena; }
    public List<ParticipantStats> participants() { return participants; }
    public MatchState state() { return state; }
    public void state(MatchState value) { this.state = value; }
    public long startedAt() { return startedAt; }
    public void startedAt(long value) { this.startedAt = value; }
    public long endedAt() { return endedAt; }
    public void endedAt(long value) { this.endedAt = value; }
    public int durationTicks() { return durationTicks; }
    public void durationTicks(int value) { this.durationTicks = value; }
    public Integer winnerSide() { return winnerSide; }
    public void winnerSide(Integer value) { this.winnerSide = value; }
    public String resultReason() { return resultReason; }
    public void resultReason(String value) { this.resultReason = value; }
    public String validationFlags() { return validationFlags; }
    public void validationFlags(String value) { this.validationFlags = value; }
    public boolean ranked() { return ranked; }
    public void ranked(boolean value) { this.ranked = value; }

    public ParticipantStats participant(UUID uuid) {
        return participants.stream()
                .filter(p -> p.uuid().equals(uuid))
                .findFirst()
                .orElse(null);
    }

    public List<ParticipantStats> team(int teamId) {
        return participants.stream().filter(p -> p.teamId() == teamId).toList();
    }

    public boolean hasAliveTeam(int teamId) {
        return team(teamId).stream().anyMatch(p -> p.deaths() == 0 && !p.disconnected());
    }
}
