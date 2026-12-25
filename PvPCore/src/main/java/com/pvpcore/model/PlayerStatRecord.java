package com.pvpcore.model;

public final class PlayerStatRecord {
    private final GameMode mode;
    private int kills;
    private int deaths;
    private int wins;
    private int losses;
    private int killStreak;
    private int bestKillStreak;
    private int winStreak;
    private int bestWinStreak;
    private int totalMatches;

    public PlayerStatRecord(GameMode mode, int kills, int deaths, int wins, int losses,
                            int killStreak, int bestKillStreak, int winStreak, int bestWinStreak,
                            int totalMatches) {
        this.mode = mode;
        this.kills = kills;
        this.deaths = deaths;
        this.wins = wins;
        this.losses = losses;
        this.killStreak = killStreak;
        this.bestKillStreak = bestKillStreak;
        this.winStreak = winStreak;
        this.bestWinStreak = bestWinStreak;
        this.totalMatches = totalMatches;
    }

    public static PlayerStatRecord empty(GameMode mode) {
        return new PlayerStatRecord(mode, 0, 0, 0, 0, 0, 0, 0, 0, 0);
    }

    public GameMode mode() { return mode; }
    public int kills() { return kills; }
    public int deaths() { return deaths; }
    public int wins() { return wins; }
    public int losses() { return losses; }
    public int killStreak() { return killStreak; }
    public int bestKillStreak() { return bestKillStreak; }
    public int winStreak() { return winStreak; }
    public int bestWinStreak() { return bestWinStreak; }
    public int totalMatches() { return totalMatches; }

    public void recordKill() {
        kills++;
        killStreak++;
        bestKillStreak = Math.max(bestKillStreak, killStreak);
    }

    public void recordDeath() {
        deaths++;
        killStreak = 0;
    }

    public void recordWin() {
        wins++;
        totalMatches++;
        winStreak++;
        bestWinStreak = Math.max(bestWinStreak, winStreak);
    }

    public void recordLoss() {
        losses++;
        totalMatches++;
        winStreak = 0;
    }
}
