package me.minecavern.projects.service;

import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.model.BoundingBox3D;
import me.minecavern.projects.model.BuildProject;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Постоянное (вкл/выкл на каждого игрока) 3D-выделение строительной зоны частицами
 * в виде полного параллелепипеда (12 рёбер: 4 нижних, 4 верхних и 4 вертикальных по углам).
 */
public class ParticleCuboidService {
    private final MineCavernProjectsPlugin plugin;
    private final Map<UUID, Set<String>> activeOutlines = new ConcurrentHashMap<>();

    public ParticleCuboidService(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        plugin.getScheduler().runGlobalTimer(this::tick, 12L, 12L);
    }

    public boolean toggle(Player player, String projectId) {
        String key = projectId.toLowerCase(Locale.ROOT);
        Set<String> set = activeOutlines.computeIfAbsent(player.getUniqueId(), k -> ConcurrentHashMap.newKeySet());
        if (set.remove(key)) {
            if (set.isEmpty()) activeOutlines.remove(player.getUniqueId());
            return false;
        } else {
            set.add(key);
            return true;
        }
    }

    public boolean isEnabledFor(Player player, String projectId) {
        Set<String> set = activeOutlines.get(player.getUniqueId());
        return set != null && set.contains(projectId.toLowerCase(Locale.ROOT));
    }

    public void onPlayerQuit(UUID uuid) {
        activeOutlines.remove(uuid);
    }

    private void tick() {
        if (activeOutlines.isEmpty()) return;
        for (Map.Entry<UUID, Set<String>> entry : activeOutlines.entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player == null || !player.isOnline()) {
                activeOutlines.remove(entry.getKey());
                continue;
            }
            for (String pid : entry.getValue()) {
                BuildProject proj = plugin.getProjectManager().getProject(pid);
                if (proj == null) continue;
                renderCuboid(player, proj.getBuildRegion(), Particle.END_ROD);
                if (proj.getExplicitStorageRegion() != null) {
                    renderCuboid(player, proj.getExplicitStorageRegion(), Particle.HAPPY_VILLAGER);
                }
            }
        }
    }

    /**
     * Рисует полный 3D-параллелепипед (все 12 рёбер: низ, верх и 4 вертикальных угла).
     */
    private void renderCuboid(Player player, BoundingBox3D b, Particle particle) {
        World w = b.getWorld();
        if (w == null || !w.equals(player.getWorld())) return;

        // Не рендерим, если игрок дальше 128 блоков от центра зоны
        double dx = player.getLocation().getX() - b.getCenterX();
        double dz = player.getLocation().getZ() - b.getCenterZ();
        if (dx * dx + dz * dz > 128 * 128) return;

        double minX = b.getMinX(), maxX = b.getMaxX() + 1.0;
        double minY = b.getMinY(), maxY = b.getMaxY() + 1.0;
        double minZ = b.getMinZ(), maxZ = b.getMaxZ() + 1.0;

        double stepX = Math.max(0.75, (maxX - minX) / 28.0);
        double stepY = Math.max(0.75, (maxY - minY) / 24.0);
        double stepZ = Math.max(0.75, (maxZ - minZ) / 28.0);

        // 4 горизонтальных ребра вдоль X (низ + верх)
        for (double x = minX; x <= maxX; x += stepX) {
            spawn(player, w, x, minY, minZ, particle);
            spawn(player, w, x, minY, maxZ, particle);
            spawn(player, w, x, maxY, minZ, particle);
            spawn(player, w, x, maxY, maxZ, particle);
        }
        // 4 горизонтальных ребра вдоль Z (низ + верх)
        for (double z = minZ; z <= maxZ; z += stepZ) {
            spawn(player, w, minX, minY, z, particle);
            spawn(player, w, maxX, minY, z, particle);
            spawn(player, w, minX, maxY, z, particle);
            spawn(player, w, maxX, maxY, z, particle);
        }
        // 4 вертикальных ребра по углам (чтобы чётко видеть высоту параллелепипеда!)
        for (double y = minY; y <= maxY; y += stepY) {
            spawn(player, w, minX, y, minZ, particle);
            spawn(player, w, maxX, y, minZ, particle);
            spawn(player, w, minX, y, maxZ, particle);
            spawn(player, w, maxX, y, maxZ, particle);
        }
    }

    private void spawn(Player p, World w, double x, double y, double z, Particle particle) {
        p.spawnParticle(particle, new Location(w, x, y, z), 1, 0, 0, 0, 0);
    }
}
