package com.pvpcore.match;

/** Explicit damage verdict returned by MatchManager and enforced by MatchListener. */
public enum DamageDecision {
    /** Valid enemy damage inside a PvPCore activity; stats may be recorded. */
    ALLOW,
    /** Damage blocked because the target has spawn protection. */
    CANCEL_SPAWN_PROTECTION,
    /** Damage blocked because attacker and victim are teammates (or self in FFA). */
    CANCEL_FRIENDLY_FIRE,
    /** Damage involving a player outside the same valid match, or unattributed match damage. */
    CANCEL_OUTSIDE_MATCH,
    /** Neither participant belongs to a PvPCore activity: preserve vanilla behaviour. */
    NOT_IN_PVP
}
