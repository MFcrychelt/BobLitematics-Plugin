package me.minecavern.projects.service;

import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.model.BoundingBox3D;
import me.minecavern.projects.model.BuildProject;
import me.minecavern.projects.model.BuilderStat;
import net.coreprotect.CoreProtect;
import net.coreprotect.CoreProtectAPI;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;

import java.util.*;
import java.util.function.Consumer;

public class CoreProtectHook {
    private final MineCavernProjectsPlugin plugin;
    private CoreProtectAPI api;

    public CoreProtectHook(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
        setup();
    }

    private void setup() {
        if (!plugin.getConfig().getBoolean("coreprotect.enabled", true)) return;
        Plugin cp = Bukkit.getPluginManager().getPlugin("CoreProtect");
        if (!(cp instanceof CoreProtect coreProtect)) return;
        CoreProtectAPI candidate = coreProtect.getAPI();
        if (candidate != null && candidate.isEnabled() && candidate.APIVersion() >= 9) {
            this.api = candidate;
            plugin.getLogger().info("CoreProtect API v" + candidate.APIVersion() + " подключён для статистики строителей.");
        }
    }

    public boolean isAvailable() {
        return api != null && api.isEnabled();
    }

    /**
     * Асинхронно выгружает из БД CoreProtect историю поставленных/сломанных блоков в зоне проекта
     * и обновляет таблицу лидеров строителей.
     */
    public void syncProjectStatsAsync(BuildProject project, Consumer<Integer> onCompleteSync) {
        if (!isAvailable()) {
            if (onCompleteSync != null) onCompleteSync.accept(-1);
            return;
        }
        BoundingBox3D box = project.getBuildRegion();
        World world = box.getWorld();
        if (world == null) {
            if (onCompleteSync != null) onCompleteSync.accept(0);
            return;
        }

        int days = Math.max(1, plugin.getConfig().getInt("coreprotect.lookup-days", 90));
        int lookbackSeconds = days * 86400;
        boolean onlyRequired = plugin.getConfig().getBoolean("coreprotect.only-required-materials", false);
        Set<Material> requiredSnapshot = new HashSet<>(project.getTrackedVanillaMaterials());

        int dx = (box.getMaxX() - box.getMinX()) / 2 + 2;
        int dy = (box.getMaxY() - box.getMinY()) / 2 + 2;
        int dz = (box.getMaxZ() - box.getMinZ()) / 2 + 2;
        int radius = (int) Math.ceil(Math.sqrt((double) dx * dx + dy * dy + dz * dz));
        Location center = new Location(world, box.getCenterX(), box.getCenterY(), box.getCenterZ());

        plugin.getScheduler().runAsync(() -> {
            try {
            List<String[]> rows = api.performLookup(
                    lookbackSeconds,
                    null,
                    null,
                    null,
                    null,
                    List.of(0, 1), // 0 = break, 1 = place
                    radius,
                    center
            );

            Map<String, BuilderStat> aggregated = new LinkedHashMap<>();
            if (rows != null) {
                for (String[] row : rows) {
                    CoreProtectAPI.ParseResult res = api.parseResult(row);
                    if (res.isRolledBack()) continue;
                    String player = res.getPlayer();
                    if (player == null || player.isEmpty() || player.startsWith("#")) continue;

                    int x = res.getX(), y = res.getY(), z = res.getZ();
                    if (x < box.getMinX() || x > box.getMaxX()
                            || y < box.getMinY() || y > box.getMaxY()
                            || z < box.getMinZ() || z > box.getMaxZ()) {
                        continue;
                    }
                    if (onlyRequired && !requiredSnapshot.isEmpty() && !requiredSnapshot.contains(res.getType())) {
                        continue;
                    }

                    String key = player.toLowerCase(Locale.ROOT);
                    BuilderStat stat = aggregated.computeIfAbsent(key, k -> new BuilderStat(player, 0, 0));
                    if (res.getActionId() == 1) {
                        stat.addPlaced(1);
                    } else if (res.getActionId() == 0) {
                        stat.addBroken(1);
                    }
                }
            }

            plugin.getScheduler().runGlobal(() -> {
                project.replaceBuilderStats(aggregated);
                plugin.getProjectManager().saveAll();
                if (onCompleteSync != null) {
                    onCompleteSync.accept(aggregated.size());
                }
            });
            } catch (Exception ex) {
                plugin.getLogger().warning("[CoreProtect] Ошибка подсчёта статистики: " + ex.getMessage());
            }
        });
    }
}
