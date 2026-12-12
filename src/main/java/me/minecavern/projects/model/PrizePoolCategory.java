package me.minecavern.projects.model;

import org.bukkit.ChatColor;
import org.bukkit.Material;

public enum PrizePoolCategory {
    OVERALL(me.minecavern.projects.util.BobTheme.COPPER + "Общий рейтинг (Overall)", Material.NETHER_STAR,
            "Комбинированный вклад: блоки + очки квестов"),
    QUESTS(me.minecavern.projects.util.BobTheme.SAGE + "Лидеры по квестам", Material.EMERALD,
            "Наибольшее число очков квестов (материалы + спринты)"),
    IMPACT(me.minecavern.projects.util.BobTheme.EMERALD + "Наибольший импакт в проект", Material.DIAMOND_PICKAXE,
            "Чистый вклад в постройку (CoreProtect / поставленные блоки)");

    private final String title;
    private final Material icon;
    private final String description;

    PrizePoolCategory(String title, Material icon, String description) {
        this.title = title;
        this.icon = icon;
        this.description = description;
    }

    public String getTitle() { return title; }
    public Material getIcon() { return icon; }
    public String getDescription() { return description; }
}
