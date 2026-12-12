package me.minecavern.projects.service;

import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.model.BoundingBox3D;
import me.minecavern.projects.model.BuildProject;
import me.minecavern.projects.model.ProjectState;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.*;

/**
 * Отображает градиентный контур строительной зоны у земли (4 ItemDisplay-стены) по умолчанию для всех,
 * с возможностью каждому игроку скрыть/показать контуры только у себя (/mcp borders).
 */
public class ZoneBorderDisplayService {
    private final MineCavernProjectsPlugin plugin;
    private final Map<String, List<UUID>> projectBorderEntities = new HashMap<>();
    private final Set<UUID> playersHidingBorders = new HashSet<>();

    public ZoneBorderDisplayService(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
    }

    public void rebuildAllBorders() {
        clearAllBorders();
        if (!plugin.getConfig().getBoolean("zone-borders.enabled", true)) return;
        if (plugin.getScheduler().isFolia() && plugin.getConfig().getBoolean("folia.disable-unsafe-displays", true)) return;
        for (BuildProject p : plugin.getProjectManager().getProjects()) {
            if (p.getState() == ProjectState.ACTIVE) {
                spawnBordersForProject(p);
            }
        }
    }

    public void spawnBordersForProject(BuildProject project) {
        removeBordersForProject(project.getId());
        if (!plugin.getConfig().getBoolean("zone-borders.enabled", true)) return;
        if (plugin.getScheduler().isFolia() && plugin.getConfig().getBoolean("folia.disable-unsafe-displays", true)) return;
        if (project.getState() != ProjectState.ACTIVE) return;

        float height = (float) plugin.getConfig().getDouble("zone-borders.wall-height", 1.75);
        List<UUID> spawned = new ArrayList<>();

        boolean vanillaGlassGrid = plugin.getConfig().getBoolean("zone-borders.vanilla-glass-grid", false);
        if (vanillaGlassGrid) {
            spawnVanillaGlassOutline(project.getBuildRegion(), Material.LIGHT_BLUE_STAINED_GLASS, spawned);
            if (project.getExplicitStorageRegion() != null) {
                spawnVanillaGlassOutline(project.getExplicitStorageRegion(), Material.LIME_STAINED_GLASS, spawned);
            }
        } else {
            ItemStack buildWall = createBorderItem(
                    plugin.getConfig().getString("zone-borders.build-item-model", "minecavernprojects:zone_border_build"));
            spawnBoxWalls(project.getBuildRegion(), buildWall, height, spawned);

            if (project.getExplicitStorageRegion() != null) {
                ItemStack storageWall = createBorderItem(
                        plugin.getConfig().getString("zone-borders.storage-item-model", "minecavernprojects:zone_border_storage"));
                spawnBoxWalls(project.getExplicitStorageRegion(), storageWall, Math.max(1.0f, height * 0.75f), spawned);
            }
        }

        projectBorderEntities.put(project.getId(), spawned);
        for (Player p : Bukkit.getOnlinePlayers()) {
            applyVisibilityToPlayer(p);
        }
    }

    public void removeBordersForProject(String projectId) {
        List<UUID> ids = projectBorderEntities.remove(projectId.toLowerCase(Locale.ROOT));
        if (ids == null) return;
        for (UUID id : ids) {
            Entity e = Bukkit.getEntity(id);
            if (e != null && !e.isDead()) e.remove();
        }
    }

    public void clearAllBorders() {
        for (String id : new ArrayList<>(projectBorderEntities.keySet())) {
            removeBordersForProject(id);
        }
    }

    public boolean toggleForPlayer(Player player) {
        UUID uuid = player.getUniqueId();
        boolean nowVisible;
        if (playersHidingBorders.remove(uuid)) {
            nowVisible = true;
        } else {
            playersHidingBorders.add(uuid);
            nowVisible = false;
        }
        applyVisibilityToPlayer(player);
        return nowVisible;
    }

    public void onPlayerJoin(Player player) {
        if (!plugin.getConfig().getBoolean("zone-borders.default-visible", true)) {
            playersHidingBorders.add(player.getUniqueId());
        }
        plugin.getScheduler().runForEntityDelayed(player, () -> {
            if (player.isOnline()) applyVisibilityToPlayer(player);
        }, 20L);
    }

    public void applyVisibilityToPlayer(Player player) {
        boolean hide = playersHidingBorders.contains(player.getUniqueId());
        for (List<UUID> list : projectBorderEntities.values()) {
            for (UUID id : list) {
                Entity ent = Bukkit.getEntity(id);
                if (ent == null || ent.isDead()) continue;
                if (hide) player.hideEntity(plugin, ent);
                else player.showEntity(plugin, ent);
            }
        }
    }

    private void spawnBoxWalls(BoundingBox3D b, ItemStack wallItem, float height, List<UUID> out) {
        World w = b.getWorld();
        if (w == null) return;
        float lenX = (b.getMaxX() - b.getMinX() + 1);
        float lenZ = (b.getMaxZ() - b.getMinZ() + 1);
        double midX = b.getMinX() + lenX / 2.0;
        double midZ = b.getMinZ() + lenZ / 2.0;
        double baseY = b.getMinY() + height / 2.0;

        // Северная и южная стены (вдоль X)
        out.add(spawnWall(new Location(w, midX, baseY, b.getMinZ() + 0.02), wallItem, lenX, height, 0f));
        out.add(spawnWall(new Location(w, midX, baseY, b.getMaxZ() + 0.98), wallItem, lenX, height, 0f));
        // Западная и восточная стены (вдоль Z, поворот 90°)
        float halfPi = (float) (Math.PI / 2.0);
        out.add(spawnWall(new Location(w, b.getMinX() + 0.02, baseY, midZ), wallItem, lenZ, height, halfPi));
        out.add(spawnWall(new Location(w, b.getMaxX() + 0.98, baseY, midZ), wallItem, lenZ, height, halfPi));
    }

    private UUID spawnWall(Location loc, ItemStack item, float length, float height, float yawRadians) {
        ItemDisplay display = loc.getWorld().spawn(loc, ItemDisplay.class, d -> {
            d.setItemStack(item);
            d.setBillboard(Display.Billboard.FIXED);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setViewRange(1.5f);
            d.setPersistent(false);
            d.setTransformation(new Transformation(
                    new Vector3f(0f, 0f, 0f),
                    new AxisAngle4f(yawRadians, 0f, 1f, 0f),
                    new Vector3f(length, height, 1f),
                    new AxisAngle4f(0f, 0f, 1f, 0f)
            ));
        });
        return display.getUniqueId();
    }

    private void spawnVanillaGlassOutline(BoundingBox3D b, Material glassMat, List<UUID> out) {
        World w = b.getWorld();
        if (w == null) return;
        float t = 0.06f;
        float lenX = (b.getMaxX() - b.getMinX() + 1);
        float lenY = Math.min(64f, (b.getMaxY() - b.getMinY() + 1));
        float lenZ = (b.getMaxZ() - b.getMinZ() + 1);
        // 4 нижних ребра + 4 вертикальных столба (чистая ваниль без ресурспака!)
        out.add(spawnGlassBeam(new Location(w, b.getMinX(), b.getMinY(), b.getMinZ()), glassMat, lenX, t, t));
        out.add(spawnGlassBeam(new Location(w, b.getMinX(), b.getMinY(), b.getMaxZ() + 1.0 - t), glassMat, lenX, t, t));
        out.add(spawnGlassBeam(new Location(w, b.getMinX(), b.getMinY(), b.getMinZ()), glassMat, t, t, lenZ));
        out.add(spawnGlassBeam(new Location(w, b.getMaxX() + 1.0 - t, b.getMinY(), b.getMinZ()), glassMat, t, t, lenZ));

        out.add(spawnGlassBeam(new Location(w, b.getMinX(), b.getMinY(), b.getMinZ()), glassMat, t, lenY, t));
        out.add(spawnGlassBeam(new Location(w, b.getMaxX() + 1.0 - t, b.getMinY(), b.getMinZ()), glassMat, t, lenY, t));
        out.add(spawnGlassBeam(new Location(w, b.getMinX(), b.getMinY(), b.getMaxZ() + 1.0 - t), glassMat, t, lenY, t));
        out.add(spawnGlassBeam(new Location(w, b.getMaxX() + 1.0 - t, b.getMinY(), b.getMaxZ() + 1.0 - t), glassMat, t, lenY, t));
    }

    private UUID spawnGlassBeam(Location loc, Material mat, float sx, float sy, float sz) {
        BlockDisplay display = loc.getWorld().spawn(loc, BlockDisplay.class, d -> {
            d.setBlock(mat.createBlockData());
            d.setBillboard(Display.Billboard.FIXED);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setViewRange(1.5f);
            d.setPersistent(false);
            d.setTransformation(new Transformation(
                    new Vector3f(0f, 0f, 0f),
                    new AxisAngle4f(0f, 0f, 1f, 0f),
                    new Vector3f(sx, sy, sz),
                    new AxisAngle4f(0f, 0f, 1f, 0f)
            ));
        });
        return display.getUniqueId();
    }

    private ItemStack createBorderItem(String itemModelStr) {
        ItemStack stack = new ItemStack(Material.PAPER);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null && itemModelStr != null && itemModelStr.contains(":")) {
            NamespacedKey key = NamespacedKey.fromString(itemModelStr);
            if (key != null) {
                try {
                    meta.setItemModel(key);
                } catch (NoSuchMethodError ignored) {
                }
            }
            stack.setItemMeta(meta);
        }
        return stack;
    }
}
