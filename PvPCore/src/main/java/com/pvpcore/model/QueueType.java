package com.pvpcore.model;

/** Distinct matchmaking and rating pools, with their arena capacity requirements. */
public enum QueueType {
    DUELS_1V1(GameMode.DUELS, 2, true, ArenaFormat.ONE_V_ONE),
    DUELS_2V2(GameMode.DUELS, 4, true, ArenaFormat.TWO_V_TWO),
    DUELS_4V4(GameMode.DUELS, 8, true, ArenaFormat.FOUR_V_FOUR),
    DUELS_PRIVATE(GameMode.DUELS, 2, false, ArenaFormat.ONE_V_ONE),
    KITPVP_FFA(GameMode.KITPVP, 0, false, ArenaFormat.FFA),
    KITPVP_TEAM(GameMode.KITPVP, 4, false, ArenaFormat.TWO_V_TWO),
    CRYSTAL_RANKED(GameMode.CRYSTAL, 2, true, ArenaFormat.ONE_V_ONE),
    CRYSTAL_UNRANKED(GameMode.CRYSTAL, 2, false, ArenaFormat.ONE_V_ONE),
    PRACTICE_RANKED(GameMode.PRACTICE, 2, true, ArenaFormat.ONE_V_ONE),
    PRACTICE_UNRANKED(GameMode.PRACTICE, 2, false, ArenaFormat.ONE_V_ONE),
    TRAINING_COMBO(GameMode.PRACTICE, 1, false, ArenaFormat.TRAINING),
    TRAINING_AIM(GameMode.PRACTICE, 1, false, ArenaFormat.TRAINING);

    private final GameMode mode;
    private final int teamSize; // players per team; 0 = FFA / dynamic
    private final boolean ranked;
    private final ArenaFormat format;

    QueueType(GameMode mode, int teamSize, boolean ranked, ArenaFormat format) {
        this.mode = mode;
        this.teamSize = teamSize;
        this.ranked = ranked;
        this.format = format;
    }

    public GameMode mode() { return mode; }
    public int teamSize() { return teamSize; }
    public boolean ranked() { return ranked; }
    public ArenaFormat format() { return format; }

    public boolean isTeamMode() {
        return teamSize > 1;
    }

    /** Exact total number of participants required to start; 0 means dynamic (FFA). */
    public int expectedParticipants() {
        return teamSize;
    }
}
