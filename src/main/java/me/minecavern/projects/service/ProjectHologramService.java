package me.minecavern.projects.service;

import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.model.BuildProject;
import me.minecavern.projects.model.BuilderStat;
import net.md_5.bungee.api.ChatColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.TextDisplay;

import java.util.*;

/**
 * Современные 3D-голограммы на базе ванильного TextDisplay:
 * - Полупрозрачная тёмно-графитовая карточка (ARGB), полная яркость днём и ночью,
 *   аккуратная RGB-палитра (бирюза / мята / лаванда / жемчужный) с настройкой в config.yml.
 */
public class ProjectHologramService {
    private final MineCavernProjectsPlugin plugin;
    private final Map<String, UUID> hologramEntities = new java.util.concurrent.ConcurrentHashMap<>();

    public ProjectHologramService(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
    }

    public void spawnOrMoveHologram(BuildProject project, Location location) {
        removeHologram(project.getId());
        if (location == null || location.getWorld() == null) return;

        TextDisplay display = location.getWorld().spawn(location, TextDisplay.class, td -> {
            applyCardStyle(td, resolveBackgroundColor(false));
            td.setText(buildText(project));
        });
        hologramEntities.put(project.getId(), display.getUniqueId());
        project.setHologramLocation(location.getWorld().getName() + ","
                + String.format(Locale.US, "%.2f", location.getX()) + ","
                + String.format(Locale.US, "%.2f", location.getY()) + ","
                + String.format(Locale.US, "%.2f", location.getZ()));
        plugin.getProjectManager().saveAll();
    }

    public void respawnAllSavedHolograms() {
        removeAll();
        for (BuildProject p : plugin.getProjectManager().getProjects()) {
            String raw = p.getHologramLocation();
            if (raw == null || raw.isBlank()) continue;
            String[] parts = raw.split(",");
            if (parts.length != 4) continue;
            org.bukkit.World w = Bukkit.getWorld(parts[0]);
            if (w == null) continue;
            try {
                Location loc = new Location(w, Double.parseDouble(parts[1]), Double.parseDouble(parts[2]), Double.parseDouble(parts[3]));
                TextDisplay display = w.spawn(loc, TextDisplay.class, td -> {
                    applyCardStyle(td, resolveBackgroundColor(false));
                    td.setText(buildText(p));
                });
                hologramEntities.put(p.getId(), display.getUniqueId());
            } catch (Exception ignored) {}
        }
    }

    public void updateHologram(BuildProject project) {
        UUID uuid = hologramEntities.get(project.getId());
        if (uuid == null) return;
        Entity ent = Bukkit.getEntity(uuid);
        if (ent instanceof TextDisplay td && !td.isDead()) {
            applyCardStyle(td, resolveBackgroundColor(false));
            td.setText(buildText(project));
        }
    }

    public void spawnCompletedPlaque(BuildProject project) {
        var b = project.getBuildRegion();
        if (b.getWorld() == null) return;
        Location loc = new Location(b.getWorld(), b.getCenterX() + 0.5, b.getMinY() + 2.5, b.getCenterZ() + 0.5);
        List<BuilderStat> top = project.getTopBuilders(1);
        String topStr = top.isEmpty() ? project.getOwnerName() : top.get(0).getPlayerName();

        ChatColor cLavender = hex("#C084FC");
        ChatColor cPearl = hex("#F8FAFC");
        ChatColor cDivider = hex("#64748B");
        ChatColor cSky = hex("#38BDF8");
        ChatColor cMint = hex("#34D399");
        ChatColor cAmber = hex("#FBBF24");
        ChatColor cMuted = hex("#94A3B8");

        String cleanName = org.bukkit.ChatColor.stripColor(project.getDisplayName());
        String plaque = cLavender + "✦ " + ChatColor.BOLD + "ОБЪЕКТ ПОСТРОЕН" + ChatColor.RESET + cLavender + " ✦\n"
                + cPearl + "" + ChatColor.BOLD + cleanName + "\n"
                + cDivider + "─────────────────\n"
                + cSky + "Главный строитель: " + cPearl + project.getOwnerName() + "\n"
                + cMint + "Топ-строитель: " + cPearl + topStr + "\n"
                + cMuted + "Блоков: " + cAmber + project.getTotalRequiredBlocksCount()
                + (project.getCompletedAt() != null ? cDivider + " • " + cMuted + project.getCompletedAt() : "");

        b.getWorld().spawn(loc, TextDisplay.class, td -> {
            applyCardStyle(td, resolveBackgroundColor(true));
            td.setText(plaque);
        });
    }

    public void removeHologram(String projectId) {
        UUID uuid = hologramEntities.remove(projectId.toLowerCase(Locale.ROOT));
        if (uuid != null) {
            Entity ent = Bukkit.getEntity(uuid);
            if (ent != null && !ent.isDead()) ent.remove();
        }
    }

    public void removeAll() {
        for (String id : new ArrayList<>(hologramEntities.keySet())) {
            removeHologram(id);
        }
    }

    private void applyCardStyle(TextDisplay td, Color bg) {
        td.setBillboard(Display.Billboard.CENTER);
        td.setAlignment(TextDisplay.TextAlignment.CENTER);
        td.setLineWidth(240);
        td.setShadowed(true);
        td.setSeeThrough(false);
        td.setPersistent(true);
        td.setBackgroundColor(bg);
        td.setBrightness(new Display.Brightness(15, 15));
    }

    private String buildText(BuildProject p) {
        ChatColor cTitle = cfgHex("holograms.title-color", "#5CE1E6");
        ChatColor cAccent = cfgHex("holograms.accent-color", "#38BDF8");
        ChatColor cBarFill = cfgHex("holograms.bar-filled-color", "#34D399");
        ChatColor cBarEmpty = cfgHex("holograms.bar-empty-color", "#334155");
        ChatColor cText = cfgHex("holograms.text-color", "#F1F5F9");
        ChatColor cMuted = cfgHex("holograms.muted-color", "#94A3B8");
        ChatColor cLeader = cfgHex("holograms.leader-color", "#FBBF24");
        ChatColor cTop = cfgHex("holograms.top-color", "#FB7185");
        ChatColor cGuild = hex("#A78BFA");
        ChatColor cDiv = hex("#475569");

        String cleanName = org.bukkit.ChatColor.stripColor(p.getDisplayName());
        String owner = (p.getOwnerName() != null && !p.getOwnerName().isBlank()) ? p.getOwnerName() : "Server";
        String guildPart = (p.getLinkedSettlement() != null && !p.getLinkedSettlement().isBlank())
                ? (cDiv + " • " + cGuild + "[" + TownGuildHook.stripProviderPrefix(p.getLinkedSettlement()) + "]")
                : "";

        double overall = p.getOverallPercent();
        int filled = (int) Math.round(Math.max(0.0, Math.min(100.0, overall)) / (100.0 / 12.0));
        String bar = cBarFill + "▰".repeat(filled) + cBarEmpty + "▱".repeat(12 - filled)
                + " " + cText + ChatColor.BOLD + String.format(Locale.US, "%.1f%%", overall);

        List<BuilderStat> top = p.getTopBuilders(1);
        String leaderLine = top.isEmpty()
                ? (cMuted + "Гл. строитель: " + cLeader + owner)
                : (cMuted + "Гл. строитель: " + cLeader + owner
                   + cDiv + " • " + cMuted + "Топ-1: " + cTop + top.get(0).getPlayerName()
                   + cMuted + " (" + cText + top.get(0).getNetPlaced() + cMuted + ")");

        return cAccent + "❖ " + cTitle + ChatColor.BOLD + cleanName + ChatColor.RESET + cAccent + " ❖\n"
                + cMuted + p.getPurpose() + guildPart + "\n"
                + cDiv + "─────────────────\n"
                + bar + "\n"
                + cMuted + "Построено: " + cBarFill + String.format(Locale.US, "%.1f%%", p.getBuiltPercent())
                + cDiv + " • " + cMuted + "Участников: " + cAccent + p.getAcceptedMemberCount()
                + cDiv + " • " + cMuted + "Сундуков: " + cText + p.getContainerCount() + "\n"
                + leaderLine + "\n"
                + cMuted + "Меню стройки: " + cAccent + "/bob";
    }

    private Color resolveBackgroundColor(boolean plaque) {
        int alpha = Math.max(0, Math.min(255, plugin.getConfig().getInt("holograms.background-alpha", plaque ? 185 : 170)));
        String hexStr = plugin.getConfig().getString("holograms.background-hex", plaque ? "#161024" : "#0F141E");
        try {
            String clean = hexStr.startsWith("#") ? hexStr.substring(1) : hexStr;
            int rgb = Integer.parseInt(clean, 16);
            return Color.fromARGB(alpha, (rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF);
        } catch (Exception e) {
            return Color.fromARGB(alpha, 15, 20, 30);
        }
    }

    private ChatColor cfgHex(String path, String fallback) {
        return hex(plugin.getConfig().getString(path, fallback));
    }

    private ChatColor hex(String code) {
        try {
            return ChatColor.of(code);
        } catch (Exception e) {
            return ChatColor.WHITE;
        }
    }
}
