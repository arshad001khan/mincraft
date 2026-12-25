package com.pvpcore.model;

import java.util.Map;

public record KitItem(String material, int amount, int slot, Map<String, Integer> enchantments) {
}
