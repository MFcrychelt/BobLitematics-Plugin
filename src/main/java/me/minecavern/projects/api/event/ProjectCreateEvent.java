package me.minecavern.projects.api.event;

import me.minecavern.projects.model.BuildProject;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

public class ProjectCreateEvent extends Event implements Cancellable {
    private static final HandlerList HANDLERS = new HandlerList();
    private final BuildProject project;
    private final Player creator;
    private boolean cancelled;

    public ProjectCreateEvent(BuildProject project, @Nullable Player creator) {
        this.project = project;
        this.creator = creator;
    }

    public BuildProject getProject() { return project; }
    public @Nullable Player getCreator() { return creator; }
    @Override public boolean isCancelled() { return cancelled; }
    @Override public void setCancelled(boolean cancel) { this.cancelled = cancel; }
    @Override public @NotNull HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
