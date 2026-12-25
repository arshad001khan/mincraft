package com.pvpcore.model;

import java.util.UUID;

/** Mutable per-participant counters for one match. */
public final class ParticipantStats {
    private final UUID uuid;
    private final int teamId;
    private final String kitId;
    private int kills;
    private int deaths;
    private int damageDealt;
    private int damageTaken;
    private boolean disconnected;
    private int ratingBefore;
    private int ratingDelta;
    private int ratingAfter;

    public ParticipantStats(UUID uuid, int teamId, String kitId) {
        this.uuid = uuid;
        this.teamId = teamId;
        this.kitId = kitId;
    }

    public UUID uuid() { return uuid; }
    public int teamId() { return teamId; }
    public String kitId() { return kitId; }
    public int kills() { return kills; }
    public void kills(int value) { this.kills = value; }
    public int deaths() { return deaths; }
    public void deaths(int value) { this.deaths = value; }
    public int damageDealt() { return damageDealt; }
    public void damageDealt(int value) { this.damageDealt = value; }
    public int damageTaken() { return damageTaken; }
    public void damageTaken(int value) { this.damageTaken = value; }
    public boolean disconnected() { return disconnected; }
    public void disconnected(boolean value) { this.disconnected = value; }
    public int ratingBefore() { return ratingBefore; }
    public void ratingBefore(int value) { this.ratingBefore = value; }
    public int ratingDelta() { return ratingDelta; }
    public void ratingDelta(int value) { this.ratingDelta = value; }
    public int ratingAfter() { return ratingAfter; }
    public void ratingAfter(int value) { this.ratingAfter = value; }

    public void addDamageDealt(double amount) {
        this.damageDealt += Math.max(0, (int) Math.round(amount));
    }

    public void addDamageTaken(double amount) {
        this.damageTaken += Math.max(0, (int) Math.round(amount));
    }
}
