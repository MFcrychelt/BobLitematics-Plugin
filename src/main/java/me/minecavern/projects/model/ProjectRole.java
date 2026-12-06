package me.minecavern.projects.model;

import org.bukkit.ChatColor;

public enum ProjectRole {
    OWNER(ChatColor.GOLD + "Главный строитель"),
    ASSISTANT(ChatColor.LIGHT_PURPLE + "Помощник Гл. строителя"),
    FOREMAN(ChatColor.AQUA + "Прораб"),
    SUPPLIER(ChatColor.YELLOW + "Снабженец"),
    BUILDER(ChatColor.GREEN + "Строитель");

    private final String display;

    ProjectRole(String display) {
        this.display = display;
    }

    public String getDisplay() { return display; }
}
