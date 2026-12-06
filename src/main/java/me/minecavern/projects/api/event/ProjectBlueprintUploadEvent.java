package me.minecavern.projects.api.event;

import me.minecavern.projects.model.BuildProject;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.NotNull;

public class ProjectBlueprintUploadEvent extends Event implements Cancellable {
    private static final HandlerList HANDLERS = new HandlerList();
    private final BuildProject project;
    private final Player uploader;
    private final int blockTypeCount;
    private boolean cancelled;

    public ProjectBlueprintUploadEvent(BuildProject project, Player uploader, int blockTypeCount) {
        this.project = project;
        this.uploader = uploader;
        this.blockTypeCount = blockTypeCount;
    }

    public BuildProject getProject() { return project; }
    public Player getUploader() { return uploader; }
    public int getBlockTypeCount() { return blockTypeCount; }
    @Override public boolean isCancelled() { return cancelled; }
    @Override public void setCancelled(boolean cancel) { this.cancelled = cancel; }
    @Override public @NotNull HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
