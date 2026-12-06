package me.minecavern.projects.api.event;

import me.minecavern.projects.model.ServerQuest;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.NotNull;

public class ServerQuestCompleteEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();
    private final ServerQuest quest;

    public ServerQuestCompleteEvent(ServerQuest quest) { this.quest = quest; }
    public ServerQuest getQuest() { return quest; }
    @Override public @NotNull HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
