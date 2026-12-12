package me.minecavern.projects.model;

import org.bukkit.ChatColor;

public enum MaterialPriority {
    NORMAL(1, me.minecavern.projects.util.BobTheme.SLATE + "Обычный (×1)"),
    HIGH(2, me.minecavern.projects.util.BobTheme.COPPER + "Высокий (×2)"),
    URGENT(3, me.minecavern.projects.util.BobTheme.CORAL + "СРОЧНЫЙ (×3)");

    private final int multiplier;
    private final String display;

    MaterialPriority(int multiplier, String display) {
        this.multiplier = multiplier;
        this.display = display;
    }

    public int getMultiplier() { return multiplier; }
    public String getDisplay() { return display; }

    public MaterialPriority next() {
        return switch (this) {
            case NORMAL -> HIGH;
            case HIGH -> URGENT;
            case URGENT -> NORMAL;
        };
    }
}
