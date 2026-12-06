package me.minecavern.projects.gui;

import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.api.ProjectsUiProvider;
import me.minecavern.projects.model.BuildProject;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/**
 * Маршрутизатор UI:
 * 1) Если сторонний плагин зарегистрировал ProjectsUiProvider через API — вызывает его.
 * 2) Если в config.yml выбрано ui.mode: CUSTOM — запускает настроенную команду (GameUI, Dialogs, zMenu и т.п.).
 * 3) Иначе открывает встроенный сундучный GUI.
 */
public class UiDispatcher implements ProjectsUiProvider {
    private final MineCavernProjectsPlugin plugin;
    private final ProjectsGuiManager chestGui;
    private ProjectsUiProvider externalProvider;

    public UiDispatcher(MineCavernProjectsPlugin plugin, ProjectsGuiManager chestGui) {
        this.plugin = plugin;
        this.chestGui = chestGui;
    }

    public void setExternalProvider(ProjectsUiProvider externalProvider) {
        this.externalProvider = externalProvider;
    }

    private boolean isCustomCommandMode() {
        return "CUSTOM".equalsIgnoreCase(plugin.getConfig().getString("ui.mode", "CHEST"));
    }

    @Override
    public void openMainMenu(Player player) {
        if (externalProvider != null) { externalProvider.openMainMenu(player); return; }
        if (isCustomCommandMode() && dispatch("ui.custom-commands.main-menu", player, "")) return;
        chestGui.openMainMenu(player);
    }

    @Override
    public void openProjectDetails(Player player, BuildProject project) {
        if (externalProvider != null) { externalProvider.openProjectDetails(player, project); return; }
        if (isCustomCommandMode() && dispatch("ui.custom-commands.project-detail", player, project.getId())) return;
        chestGui.openProjectDetails(player, project);
    }

    @Override
    public void openTop30Builders(Player player, BuildProject project) {
        if (externalProvider != null) { externalProvider.openTop30Builders(player, project); return; }
        if (isCustomCommandMode() && dispatch("ui.custom-commands.top30", player, project.getId())) return;
        chestGui.openTop30Builders(player, project);
    }

    @Override
    public void openZoneManager(Player player, BuildProject project) {
        if (externalProvider != null) { externalProvider.openZoneManager(player, project); return; }
        if (isCustomCommandMode() && dispatch("ui.custom-commands.manage", player, project.getId())) return;
        chestGui.openZoneManager(player, project);
    }

    private boolean dispatch(String configPath, Player player, String projectId) {
        String cmd = plugin.getConfig().getString(configPath, "").trim();
        if (cmd.isEmpty()) return false;
        String parsed = cmd.replace("%player%", player.getName()).replace("%project_id%", projectId);
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), parsed);
        return true;
    }
}
