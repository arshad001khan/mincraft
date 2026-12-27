package com.pvpcore.model;

/** Match capacity format; determines the minimum number of valid spawns an arena needs. */
public enum ArenaFormat {
    ONE_V_ONE("1v1", 2),
    TWO_V_TWO("2v2", 4),
    FOUR_V_FOUR("4v4", 8),
    FFA("ffa", 2),
    TRAINING("training", 1);

    private final String label;
    private final int requiredSpawns;

    ArenaFormat(String label, int requiredSpawns) {
        this.label = label;
        this.requiredSpawns = requiredSpawns;
    }

    public String label() { return label; }
    public int requiredSpawns() { return requiredSpawns; }

    public static ArenaFormat fromLabel(String input) {
        String normalized = input.toLowerCase(java.util.Locale.ROOT).replace("_", "").replace("-", "");
        for (ArenaFormat format : values()) {
            if (format.label.replace("_", "").equals(normalized)) return format;
        }
        if (normalized.equals("1v1") || normalized.equals("duel1v1")) return ONE_V_ONE;
        if (normalized.equals("2v2") || normalized.equals("duel2v2")) return TWO_V_TWO;
        if (normalized.equals("4v4") || normalized.equals("duel4v4")) return FOUR_V_FOUR;
        return null;
    }
}
