package me.minecavern.projects.service;

import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.model.BuildProject;
import me.minecavern.projects.model.BuilderStat;
import org.bukkit.Bukkit;

import java.util.List;

/**
 * Опциональная интеграция с LuckPerms: выдача титула/права топ-1 строителю при завершении проекта.
 */
public class LuckPermsHook {
    private final MineCavernProjectsPlugin plugin;
    private final boolean available;

    public LuckPermsHook(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
        this.available = plugin.getConfig().getBoolean("luckperms-rewards.enabled", false)
                && Bukkit.getPluginManager().isPluginEnabled("LuckPerms");
    }

    public boolean isAvailable() { return available; }

    public void rewardTopBuilder(BuildProject project) {
        if (!available) return;
        String perm = plugin.getConfig().getString("luckperms-rewards.top1-permission", "").trim();
        if (perm.isEmpty()) return;
        List<BuilderStat> top = project.getTopBuilders(1);
        if (top.isEmpty()) return;

        String winner = top.get(0).getPlayerName();
        int days = plugin.getConfig().getInt("luckperms-rewards.duration-days", 14);
        String cmd = days > 0
                ? "lp user " + winner + " permission settemp " + perm + " true " + days + "d"
                : "lp user " + winner + " permission set " + perm + " true";
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd);
    }
}
