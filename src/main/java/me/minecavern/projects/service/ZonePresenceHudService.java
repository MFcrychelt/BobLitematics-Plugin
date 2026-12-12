package me.minecavern.projects.service;

import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.model.BuildProject;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Неконфликтный атмосферный HUD строительных зон:
 * - ON_ENTER_ONLY (по умолчанию): показывает мягкий ActionBar 1 раз при входе в зону с кулдауном,
 *   никогда не спамит и не затирает чужие постоянные ActionBar (координаты, стримы, таймеры).
 * - BOSSBAR: использует личный BossBar вместо ActionBar (0% конфликтов с ActionBar).
 * - PACKET_SAFE_ACTIONBAR: через сторонний хук/метку пропускает отправку, если другой плагин
 *   прислал игроку ActionBar за последние respect-other-actionbars-ms миллисекунд.
 */
public class ZonePresenceHudService {
    private final MineCavernProjectsPlugin plugin;
    private final Set<UUID> disabledHud = ConcurrentHashMap.newKeySet();
    private final Map<UUID, String> lastZoneByPlayer = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastActionBarSentByUs = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastExternalActionBar = new ConcurrentHashMap<>();
    private final Map<UUID, BossBar> playerZoneBars = new ConcurrentHashMap<>();
    private final Map<UUID, String> lastBossBarTitle = new ConcurrentHashMap<>();
    private final Set<UUID> sendingOwnActionBar = ConcurrentHashMap.newKeySet();

    public ZonePresenceHudService(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        if (!plugin.getConfig().getBoolean("zone-hud.enabled", true)) return;
        plugin.getScheduler().runGlobalTimer(this::tick, 20L, 20L);
    }

    public boolean isSendingOwnActionBar(UUID playerId) {
        return sendingOwnActionBar.contains(playerId);
    }

    public void shutdown() {
        for (BossBar bar : playerZoneBars.values()) bar.removeAll();
        playerZoneBars.clear();
    }

    public void onPlayerQuit(UUID uuid) {
        lastZoneByPlayer.remove(uuid);
        lastActionBarSentByUs.remove(uuid);
        lastExternalActionBar.remove(uuid);
        lastBossBarTitle.remove(uuid);
        BossBar bar = playerZoneBars.remove(uuid);
        if (bar != null) bar.removeAll();
    }

    /**
     * Может вызываться внешними плагинами или пакетным слушателем, чтобы пометить слот ActionBar как занятый.
     */
    public void markExternalActionBarActive(UUID playerId) {
        lastExternalActionBar.put(playerId, System.currentTimeMillis());
    }

    public boolean toggle(Player player) {
        UUID id = player.getUniqueId();
        if (disabledHud.remove(id)) return true;
        disabledHud.add(id);
        BossBar bar = playerZoneBars.remove(id);
        if (bar != null) bar.removeAll();
        return false;
    }

    private void tick() {
        String mode = plugin.getConfig().getString("zone-hud.mode", "ON_ENTER_ONLY").toUpperCase(Locale.ROOT);
        long reEnterCdMs = plugin.getConfig().getLong("zone-hud.re-enter-cooldown-seconds", 45L) * 1000L;
        long respectMs = plugin.getConfig().getLong("zone-hud.respect-other-actionbars-ms", 4000L);
        long now = System.currentTimeMillis();

        for (Player player : Bukkit.getOnlinePlayers()) {
            UUID id = player.getUniqueId();
            if (disabledHud.contains(id)) continue;
            if (plugin.getStorageDebugVisualizer() != null && plugin.getStorageDebugVisualizer().isDebugging(id)) continue;

            List<BuildProject> zones = plugin.getProjectManager().findProjectsContaining(player.getLocation());
            if (zones.isEmpty()) {
                lastZoneByPlayer.remove(id);
                BossBar bar = playerZoneBars.remove(id);
                if (bar != null) bar.removeAll();
                continue;
            }

            BuildProject p = zones.get(0);
            String prevZone = lastZoneByPlayer.put(id, p.getId());
            boolean justEntered = !p.getId().equals(prevZone);

            if (mode.equals("BOSSBAR")) {
                updateBossBar(player, p);
                continue;
            }

            // Защита от перезаписи чужого ActionBar
            long lastExt = lastExternalActionBar.getOrDefault(id, 0L);
            if (now - lastExt < respectMs) {
                continue;
            }

            if (mode.equals("ON_ENTER_ONLY")) {
                if (!justEntered) continue;
                long lastUs = lastActionBarSentByUs.getOrDefault(id, 0L);
                if (now - lastUs < reEnterCdMs) continue;
                sendSafeActionBar(player, p);
                lastActionBarSentByUs.put(id, now);
            } else if (mode.equals("PACKET_SAFE_ACTIONBAR")) {
                long lastUs = lastActionBarSentByUs.getOrDefault(id, 0L);
                if (now - lastUs >= 3000L) {
                    sendSafeActionBar(player, p);
                    lastActionBarSentByUs.put(id, now);
                }
            }
        }
    }

    private void sendSafeActionBar(Player player, BuildProject p) {
        String msg = me.minecavern.projects.util.BobTheme.COPPER + "◈ " + p.getDisplayName()
                + me.minecavern.projects.util.BobTheme.SLATE + " • " + me.minecavern.projects.util.BobTheme.SAND + String.format(Locale.US, "%.1f%%", p.getOverallPercent())
                + me.minecavern.projects.util.BobTheme.SLATE + " (" + me.minecavern.projects.util.BobTheme.SAGE + p.getOwnerName() + me.minecavern.projects.util.BobTheme.SLATE + ")";
        sendingOwnActionBar.add(player.getUniqueId());
        try {
            player.spigot().sendMessage(ChatMessageType.ACTION_BAR, TextComponent.fromLegacyText(msg));
        } finally {
            sendingOwnActionBar.remove(player.getUniqueId());
        }
    }

    private void updateBossBar(Player player, BuildProject p) {
        BarColor resolved;
        try {
            resolved = BarColor.valueOf(plugin.getConfig().getString("zone-hud.bossbar-color", "GREEN").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            resolved = BarColor.GREEN;
        }
        final BarColor color = resolved;
        String title = me.minecavern.projects.util.BobTheme.COPPER + "" + p.getDisplayName()
                + me.minecavern.projects.util.BobTheme.SLATE + " | " + me.minecavern.projects.util.BobTheme.SAND + String.format(Locale.US, "%.1f%%", p.getOverallPercent())
                + me.minecavern.projects.util.BobTheme.SLATE + " | " + me.minecavern.projects.util.BobTheme.SAGE + "Участников: " + me.minecavern.projects.util.BobTheme.IVORY + p.getAcceptedMemberCount()
                + me.minecavern.projects.util.BobTheme.SLATE + " (Построено: " + me.minecavern.projects.util.BobTheme.EMERALD + String.format(Locale.US, "%.1f%%", p.getBuiltPercent()) + me.minecavern.projects.util.BobTheme.SLATE + ")";

        BossBar bar = playerZoneBars.computeIfAbsent(player.getUniqueId(), k -> {
            BossBar b = Bukkit.createBossBar(title, color, BarStyle.SOLID);
            b.addPlayer(player);
            return b;
        });
        String prev = lastBossBarTitle.get(player.getUniqueId());
        if (!title.equals(prev)) {
            lastBossBarTitle.put(player.getUniqueId(), title);
            bar.setTitle(title);
            bar.setProgress(Math.max(0.0, Math.min(1.0, p.getOverallPercent() / 100.0)));
        }
    }
}
