package me.minecavern.projects.model;

import org.bukkit.ChatColor;

public enum TrustLevel {
    APPRENTICE(me.minecavern.projects.util.BobTheme.SLATE + "Подмастерье"),
    TRUSTED(me.minecavern.projects.util.BobTheme.EMERALD + "Проверенный"),
    MASTER(me.minecavern.projects.util.BobTheme.SAGE + "Мастер");

    private final String display;

    TrustLevel(String display) {
        this.display = display;
    }

    public String getDisplay() { return display; }

    public TrustLevel next() {
        return switch (this) {
            case APPRENTICE -> TRUSTED;
            case TRUSTED -> MASTER;
            case MASTER -> APPRENTICE;
        };
    }
}
