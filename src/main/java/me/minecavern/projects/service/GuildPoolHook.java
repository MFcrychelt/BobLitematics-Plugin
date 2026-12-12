package me.minecavern.projects.service;

import me.minecavern.projects.model.BuildProject;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;

/**
 * Optional zero-hard-dependency integration hook for MineCavernGuildPool.
 * Writes the awarded guild activity summary straight into the completed project's journal.
 */
public final class GuildPoolHook {

    private GuildPoolHook() {}

    public static void recordCompletionToJournal(BuildProject project) {
        if (project == null) return;
        Plugin guildPool = Bukkit.getPluginManager().getPlugin("MineCavernGuildPool");
        if (guildPool == null || !guildPool.isEnabled()) return;

        try {
            Method getPoolManager = guildPool.getClass().getMethod("getPoolManager");
            Object poolManager = getPoolManager.invoke(guildPool);
            if (poolManager == null) return;

            Method getSummary = poolManager.getClass().getMethod("getLastProjectAwardSummary", String.class);
            Object summary = getSummary.invoke(poolManager, project.getId());
            if (summary instanceof String text && !text.isBlank()) {
                project.addJournalEntry("GUILD_POOL", text);
            }
        } catch (Throwable ignored) {
            // Safe fallback when an older/different GuildPool version is installed
        }
    }
}
