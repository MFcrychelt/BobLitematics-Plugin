package me.minecavern.projects.api.event;

import me.minecavern.projects.model.BuildProject;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.NotNull;

public class ProjectProgressUpdateEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();
    private final BuildProject project;
    private final double previousPercent;
    private final double newPercent;

    public ProjectProgressUpdateEvent(BuildProject project, double previousPercent, double newPercent) {
        this.project = project;
        this.previousPercent = previousPercent;
        this.newPercent = newPercent;
    }

    public BuildProject getProject() { return project; }
    public double getPreviousPercent() { return previousPercent; }
    public double getNewPercent() { return newPercent; }
    @Override public @NotNull HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
