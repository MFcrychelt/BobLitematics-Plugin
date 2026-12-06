package me.minecavern.projects.service;

import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.model.BoundingBox3D;
import me.minecavern.projects.model.BuildProject;
import me.minecavern.projects.model.ProjectState;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;

import java.awt.Color;
import java.lang.reflect.Method;
import java.util.Locale;

/**
 * Единый фасад веб-карт: обновляет маркеры зон сразу в BlueMap, Squaremap и Dynmap.
 */
public class WebMapService {
    private final MineCavernProjectsPlugin plugin;
    private final BlueMapHook blueMapHook;
    private final boolean hasSquaremap;
    private final boolean hasDynmap;

    public WebMapService(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
        this.blueMapHook = new BlueMapHook(plugin);
        this.hasSquaremap = plugin.getConfig().getBoolean("webmaps.squaremap-enabled", true)
                && Bukkit.getPluginManager().isPluginEnabled("squaremap");
        this.hasDynmap = plugin.getConfig().getBoolean("webmaps.dynmap-enabled", true)
                && Bukkit.getPluginManager().isPluginEnabled("dynmap");
    }

    public String getActiveMapsSummary() {
        StringBuilder sb = new StringBuilder();
        if (blueMapHook.isAvailable()) sb.append("BlueMap ");
        if (hasSquaremap) sb.append("Squaremap ");
        if (hasDynmap) sb.append("Dynmap ");
        return sb.isEmpty() ? "None" : sb.toString().trim();
    }

    public void refreshAllMaps() {
        blueMapHook.refreshMarkers();
        if (hasSquaremap) refreshSquaremap();
        if (hasDynmap) refreshDynmap();
    }

    private void refreshSquaremap() {
        try {
            Class<?> providerCls = Class.forName("xyz.jpenilla.squaremap.api.SquaremapProvider");
            Object api = providerCls.getMethod("get").invoke(null);
            Class<?> keyCls = Class.forName("xyz.jpenilla.squaremap.api.Key");
            Class<?> pointCls = Class.forName("xyz.jpenilla.squaremap.api.Point");
            Class<?> markerCls = Class.forName("xyz.jpenilla.squaremap.api.marker.Marker");
            Class<?> optionsCls = Class.forName("xyz.jpenilla.squaremap.api.marker.MarkerOptions");
            Class<?> layerCls = Class.forName("xyz.jpenilla.squaremap.api.SimpleLayerProvider");

            String setId = plugin.getConfig().getString("webmaps.marker-set-id", "minecavern_projects");
            String setLabel = plugin.getConfig().getString("webmaps.marker-set-label", "Строительные проекты");
            Object layerKey = keyCls.getMethod("of", String.class).invoke(null, setId);

            Iterable<?> worlds = (Iterable<?>) api.getClass().getMethod("mapWorlds").invoke(api);
            for (Object mapWorld : worlds) {
                Object worldId = mapWorld.getClass().getMethod("identifier").invoke(mapWorld);
                String wName = worldId.toString();
                Object registry = mapWorld.getClass().getMethod("layerRegistry").invoke(mapWorld);

                Object builder = layerCls.getMethod("builder", String.class).invoke(null, setLabel);
                Object provider = builder.getClass().getMethod("build").invoke(builder);

                for (BuildProject p : plugin.getProjectManager().getProjects()) {
                    if (p.getState() == ProjectState.PAUSED) continue;
                    BoundingBox3D b = p.getBuildRegion();
                    if (!wName.contains(b.getWorldName())) continue;

                    Object p1 = pointCls.getMethod("of", double.class, double.class).invoke(null, (double) b.getMinX(), (double) b.getMinZ());
                    Object p2 = pointCls.getMethod("of", double.class, double.class).invoke(null, (double) (b.getMaxX() + 1), (double) (b.getMaxZ() + 1));
                    Object rect = markerCls.getMethod("rectangle", pointCls, pointCls).invoke(null, p1, p2);

                    String tooltip = ChatColor.stripColor(p.getDisplayName()) + " ("
                            + String.format(Locale.US, "%.1f%%", p.getOverallPercent()) + ")";
                    Object optBuilder = optionsCls.getMethod("builder").invoke(null);
                    optBuilder.getClass().getMethod("strokeColor", Color.class).invoke(optBuilder, new Color(46, 204, 113));
                    optBuilder.getClass().getMethod("fillColor", Color.class).invoke(optBuilder, new Color(46, 204, 113));
                    optBuilder.getClass().getMethod("hoverTooltip", String.class).invoke(optBuilder, tooltip);
                    Object opts = optBuilder.getClass().getMethod("build").invoke(optBuilder);
                    rect.getClass().getMethod("markerOptions", optionsCls).invoke(rect, opts);

                    Object mk = keyCls.getMethod("of", String.class).invoke(null, "proj_" + p.getId());
                    provider.getClass().getMethod("addMarker", keyCls, markerCls).invoke(provider, mk, rect);
                }

                Method hasEntry = registry.getClass().getMethod("hasEntry", keyCls);
                if ((Boolean) hasEntry.invoke(registry, layerKey)) {
                    registry.getClass().getMethod("unregister", keyCls).invoke(registry, layerKey);
                }
                Class<?> lpInterface = Class.forName("xyz.jpenilla.squaremap.api.LayerProvider");
                registry.getClass().getMethod("register", keyCls, lpInterface).invoke(registry, layerKey, provider);
            }
        } catch (Exception ignored) {
        }
    }

    private void refreshDynmap() {
        try {
            Object dynmap = Bukkit.getPluginManager().getPlugin("dynmap");
            if (dynmap == null) return;
            Object markerApi = dynmap.getClass().getMethod("getMarkerAPI").invoke(dynmap);
            if (markerApi == null) return;

            String setId = plugin.getConfig().getString("webmaps.marker-set-id", "minecavern_projects");
            String setLabel = plugin.getConfig().getString("webmaps.marker-set-label", "Строительные проекты");
            Object set = markerApi.getClass().getMethod("getMarkerSet", String.class).invoke(markerApi, setId);
            if (set != null) {
                set.getClass().getMethod("deleteMarkerSet").invoke(set);
            }
            set = markerApi.getClass().getMethod("createMarkerSet", String.class, String.class, java.util.Set.class, boolean.class)
                    .invoke(markerApi, setId, setLabel, null, false);

            for (BuildProject p : plugin.getProjectManager().getProjects()) {
                if (p.getState() == ProjectState.PAUSED) continue;
                BoundingBox3D b = p.getBuildRegion();
                double[] xs = {b.getMinX(), b.getMaxX() + 1};
                double[] zs = {b.getMinZ(), b.getMaxZ() + 1};
                String label = ChatColor.stripColor(p.getDisplayName()) + " ("
                        + String.format(Locale.US, "%.1f%%", p.getOverallPercent()) + ")";
                Object area = set.getClass().getMethod("createAreaMarker",
                                String.class, String.class, boolean.class, String.class, double[].class, double[].class, boolean.class)
                        .invoke(set, "proj_" + p.getId(), label, false, b.getWorldName(), xs, zs, false);
                if (area != null) {
                    area.getClass().getMethod("setFillStyle", double.class, int.class).invoke(area, 0.25, 0x2ECC71);
                    area.getClass().getMethod("setLineStyle", int.class, double.class, int.class).invoke(area, 2, 0.9, 0x2ECC71);
                }
            }
        } catch (Exception ignored) {
        }
    }
}
