package me.minecavern.projects.api;

import me.minecavern.projects.model.BuildProject;
import org.bukkit.entity.Player;

/**
 * Интерфейс для полной замены встроенного сундучного GUI на кастомный UI
 * (GameUI, Vanilla Dialogs, BetterHud, Nexo/CraftEngine экраны и т.д.).
 */
public interface ProjectsUiProvider {
    void openMainMenu(Player player);
    void openProjectDetails(Player player, BuildProject project);
    void openTop30Builders(Player player, BuildProject project);
    void openZoneManager(Player player, BuildProject project);
}
