package me.minecavern.projects.api.event;

import me.minecavern.projects.model.BuildProject;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.NotNull;

public class ProjectMilestoneEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();
    private final BuildProject project;
    private final int milestonePercent;

    public ProjectMilestoneEvent(BuildProject project, int milestonePercent) {
        this.project = project;
        this.milestonePercent = milestonePercent;
    }

    public BuildProject getProject() { return project; }
    public int getMilestonePercent() { return milestonePercent; }
    @Override public @NotNull HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
