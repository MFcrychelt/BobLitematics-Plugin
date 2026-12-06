package me.minecavern.projects.api;

import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.model.BuildProject;

import java.util.Collection;

/**
 * Публичный Developer API для сторонних плагинов и кастомных UI-генераторов.
 */
public final class MineCavernProjectsAPI {
    private static MineCavernProjectsPlugin instance;

    private MineCavernProjectsAPI() {}

    public static void init(MineCavernProjectsPlugin plugin) {
        instance = plugin;
    }

    public static Collection<BuildProject> getProjects() {
        return instance.getProjectManager().getProjects();
    }

    public static BuildProject getProject(String id) {
        return instance.getProjectManager().getProject(id);
    }

    /**
     * Позволяет стороннему плагину (например, кастомному не-сундучному UI) полностью перехватить отображение меню.
     */
    public static void registerCustomUiProvider(ProjectsUiProvider provider) {
        instance.getUiDispatcher().setExternalProvider(provider);
    }
}
