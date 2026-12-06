package me.minecavern.projects.api.event;

import me.minecavern.projects.model.BuildProject;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.NotNull;

public class ProjectMoveEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();
    private final BuildProject project;
    private final int dx, dy, dz;

    public ProjectMoveEvent(BuildProject project, int dx, int dy, int dz) {
        this.project = project; this.dx = dx; this.dy = dy; this.dz = dz;
    }

    public BuildProject getProject() { return project; }
    public int getDx() { return dx; }
    public int getDy() { return dy; }
    public int getDz() { return dz; }
    @Override public @NotNull HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
