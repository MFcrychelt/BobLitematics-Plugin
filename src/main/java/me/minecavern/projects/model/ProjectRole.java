package me.minecavern.projects.model;

import org.bukkit.ChatColor;

public enum ProjectRole {
    OWNER(me.minecavern.projects.util.BobTheme.COPPER + "Главный строитель"),
    ASSISTANT(me.minecavern.projects.util.BobTheme.ROSE + "Помощник Гл. строителя"),
    FOREMAN(me.minecavern.projects.util.BobTheme.SAGE + "Прораб"),
    SUPPLIER(me.minecavern.projects.util.BobTheme.SAND + "Снабженец"),
    BUILDER(me.minecavern.projects.util.BobTheme.EMERALD + "Строитель");

    private final String display;

    ProjectRole(String display) {
        this.display = display;
    }

    public String getDisplay() { return display; }
}
