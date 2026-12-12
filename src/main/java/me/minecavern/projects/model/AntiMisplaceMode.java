package me.minecavern.projects.model;

import java.util.Locale;

public enum AntiMisplaceMode {
    OFF("Выключен"),
    HIGHLIGHT("Подсветка ошибки"),
    STRICT_CANCEL("Строгий (отмена)");

    private final String displayName;

    AntiMisplaceMode(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }

    public static AntiMisplaceMode fromString(String raw) {
        if (raw == null || raw.isBlank()) return HIGHLIGHT;
        try {
            return valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return HIGHLIGHT;
        }
    }
}
