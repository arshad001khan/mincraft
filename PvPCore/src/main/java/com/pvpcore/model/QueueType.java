package com.pvpcore.model;

/** Distinct matchmaking and rating pools. */
public enum QueueType {
    DUELS_1V1(GameMode.DUELS, 2, true),
    DUELS_2V2(GameMode.DUELS, 4, true),
    DUELS_4V4(GameMode.DUELS, 8, true),
    DUELS_PRIVATE(GameMode.DUELS, 0, false),
    KITPVP_FFA(GameMode.KITPVP, 0, false),
    KITPVP_TEAM(GameMode.KITPVP, 4, false),
    CRYSTAL_RANKED(GameMode.CRYSTAL, 2, true),
    CRYSTAL_UNRANKED(GameMode.CRYSTAL, 2, false),
    PRACTICE_RANKED(GameMode.PRACTICE, 2, true),
    PRACTICE_UNRANKED(GameMode.PRACTICE, 2, false),
    TRAINING_COMBO(GameMode.PRACTICE, 1, false),
    TRAINING_AIM(GameMode.PRACTICE, 1, false);

    private final GameMode mode;
    private final int teamSize; // players per team; 0 = FFA / dynamic
    private final boolean ranked;

    QueueType(GameMode mode, int teamSize, boolean ranked) {
        this.mode = mode;
        this.teamSize = teamSize;
        this.ranked = ranked;
    }

    public GameMode mode() {
        return mode;
    }

    public int teamSize() {
        return teamSize;
    }

    public boolean ranked() {
        return ranked;
    }

    public boolean isTeamMode() {
        return teamSize > 1;
    }
}
