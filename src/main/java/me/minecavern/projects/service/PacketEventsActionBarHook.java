package me.minecavern.projects.service;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSystemChatMessage;
import me.minecavern.projects.MineCavernProjectsPlugin;
import org.bukkit.Bukkit;

import java.util.UUID;

/**
 * Авто-детектор чужих ActionBar через PacketEvents:
 * перехватывает исходящие ACTION_BAR / SYSTEM_CHAT_MESSAGE (overlay=true) пакеты
 * от любых других плагинов (координаты, стримы, таймеры) и мгновенно помечает слот ActionBar как занятый.
 */
public class PacketEventsActionBarHook {
    private final MineCavernProjectsPlugin plugin;
    private boolean registered = false;

    public PacketEventsActionBarHook(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
        if (!Bukkit.getPluginManager().isPluginEnabled("packetevents")) return;
        try {
            PacketEvents.getAPI().getEventManager().registerListener(new PacketListenerAbstract(PacketListenerPriority.MONITOR) {
                @Override
                public void onPacketSend(PacketSendEvent event) {
                    if (event.getUser() == null || event.getUser().getUUID() == null) return;
                    UUID playerId = event.getUser().getUUID();

                    // Игнорируем наш собственный пакет ActionBar
                    if (plugin.getZonePresenceHudService().isSendingOwnActionBar(playerId)) {
                        return;
                    }

                    if (event.getPacketType() == PacketType.Play.Server.ACTION_BAR) {
                        plugin.getZonePresenceHudService().markExternalActionBarActive(playerId);
                    } else if (event.getPacketType() == PacketType.Play.Server.SYSTEM_CHAT_MESSAGE) {
                        WrapperPlayServerSystemChatMessage wrapper = new WrapperPlayServerSystemChatMessage(event);
                        if (wrapper.isOverlay()) {
                            plugin.getZonePresenceHudService().markExternalActionBarActive(playerId);
                        }
                    }
                }
            });
            this.registered = true;
            plugin.getLogger().info("PacketEvents подключён — авто-детектор чужого ActionBar активен.");
        } catch (NoClassDefFoundError | Exception e) {
            plugin.getLogger().warning("Не удалось подключить PacketEvents ActionBar hook: " + e.getMessage());
        }
    }

    public boolean isRegistered() {
        return registered;
    }
}
