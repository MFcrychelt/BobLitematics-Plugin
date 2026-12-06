package me.minecavern.projects.service;

import com.flowpowered.math.vector.Vector2d;
import de.bluecolored.bluemap.api.BlueMapAPI;
import de.bluecolored.bluemap.api.BlueMapMap;
import de.bluecolored.bluemap.api.markers.ExtrudeMarker;
import de.bluecolored.bluemap.api.markers.MarkerSet;
import de.bluecolored.bluemap.api.math.Color;
import de.bluecolored.bluemap.api.math.Shape;
import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.model.BoundingBox3D;
import me.minecavern.projects.model.BuildProject;
import me.minecavern.projects.model.BuilderStat;
import me.minecavern.projects.model.ProjectState;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;

import java.util.List;
import java.util.Locale;

/**
 * Опциональная интеграция с 3D-веб-картой BlueMap:
 * отображает все активные зоны построек с живым прогрессом и Топ-3 строителей.
 */
public class BlueMapHook {
    private final MineCavernProjectsPlugin plugin;
    private boolean available = false;

    public BlueMapHook(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
        if (!plugin.getConfig().getBoolean("bluemap.enabled", true)) return;
        if (!Bukkit.getPluginManager().isPluginEnabled("BlueMap")) return;
        try {
            BlueMapAPI.onEnable(api -> {
                this.available = true;
                plugin.getLogger().info("BlueMap API подключён — маркеры строек активны.");
                refreshMarkers();
            });
            BlueMapAPI.onDisable(api -> this.available = false);
        } catch (NoClassDefFoundError | Exception ignored) {
            this.available = false;
        }
    }

    public boolean isAvailable() {
        return available;
    }

    public void refreshMarkers() {
        if (!available) return;
        try {
            BlueMapAPI.getInstance().ifPresent(api -> {
                String setId = plugin.getConfig().getString("bluemap.marker-set-id", "minecavern_projects");
                String setLabel = plugin.getConfig().getString("bluemap.marker-set-label", "Строительные проекты");

                for (BlueMapMap map : api.getMaps()) {
                    MarkerSet markerSet = MarkerSet.builder()
                            .label(setLabel)
                            .toggleable(true)
                            .defaultHidden(false)
                            .build();

                    for (BuildProject project : plugin.getProjectManager().getProjects()) {
                        if (project.getState() == ProjectState.PAUSED) continue;
                        boolean isDone = project.getState() == ProjectState.COMPLETED;
                        BoundingBox3D b = project.getBuildRegion();
                        if (!map.getWorld().getId().contains(b.getWorldName())) continue;

                        Shape rect = Shape.createRect(
                                new Vector2d(b.getMinX(), b.getMinZ()),
                                new Vector2d(b.getMaxX() + 1, b.getMaxZ() + 1)
                        );

                        StringBuilder detail = new StringBuilder();
                        detail.append("<b>").append(ChatColor.stripColor(project.getDisplayName())).append("</b><br>");
                        detail.append("Общий прогресс: <b>").append(String.format(Locale.US, "%.1f%%", project.getOverallPercent())).append("</b><br>");
                        detail.append("Построено в зоне: ").append(String.format(Locale.US, "%.1f%%", project.getBuiltPercent())).append("<br>");
                        detail.append("Сундуков на складе: ").append(project.getContainerCount()).append("<br>");
                        List<BuilderStat> top = project.getTopBuilders(3);
                        if (!top.isEmpty()) {
                            detail.append("<br><b>Топ строителей:</b><br>");
                            int i = 1;
                            for (BuilderStat bs : top) {
                                detail.append(i++).append(". ").append(bs.getPlayerName()).append(" (").append(bs.getNetPlaced()).append(")<br>");
                            }
                        }

                        ExtrudeMarker marker = ExtrudeMarker.builder()
                                .label(ChatColor.stripColor(project.getDisplayName()) + " (" + String.format(Locale.US, "%.0f%%", project.getOverallPercent()) + ")")
                                .detail(detail.toString())
                                .shape(rect, (float) b.getMinY(), (float) (b.getMaxY() + 1))
                                .fillColor(isDone ? new Color(241, 196, 15, 0.22f) : new Color(46, 204, 113, 0.20f))
                                .lineColor(isDone ? new Color(241, 196, 15, 0.95f) : new Color(46, 204, 113, 0.90f))
                                .lineWidth(2)
                                .build();

                        markerSet.getMarkers().put(project.getId(), marker);
                    }
                    map.getMarkerSets().put(setId, markerSet);
                }
            });
        } catch (NoClassDefFoundError | Exception ignored) {
        }
    }
}
