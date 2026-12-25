package com.pvpcore.model;

import java.util.Map;

public enum Tier {
    BRONZE, SILVER, GOLD, PLATINUM, DIAMOND, MASTER;

    public static Tier fromRating(int rating, Map<String, Integer> thresholds) {
        Tier current = BRONZE;
        for (Tier tier : values()) {
            Integer min = thresholds.get(tier.name());
            if (min != null && rating >= min) {
                current = tier;
            }
        }
        return current;
    }
}
