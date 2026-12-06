package me.minecavern.projects.api.event;

import me.minecavern.projects.model.BuildProject;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.NotNull;

public class ProjectCompleteEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();
    private final BuildProject project;

    public ProjectCompleteEvent(BuildProject project) {
        this.project = project;
    }

    public BuildProject getProject() { return project; }
    @Override public @NotNull HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
