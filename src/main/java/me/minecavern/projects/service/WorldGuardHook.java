package me.minecavern.projects.service;

import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import me.minecavern.projects.model.BoundingBox3D;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;

/**
 * Опциональная интеграция с WorldGuard: импорт существующих WG-регионов в строительные проекты.
 */
public class WorldGuardHook {
    private final boolean present;

    public WorldGuardHook() {
        this.present = Bukkit.getPluginManager().isPluginEnabled("WorldGuard");
    }

    public boolean isPresent() {
        return present;
    }

    /**
     * Проверяет пересечение кубоида стройки с чужими регионами WorldGuard (где игрок не владелец и не участник).
     */
    public String findForeignOverlappingRegion(World world, BoundingBox3D box, Player creator) {
        if (!present || world == null || box == null || creator == null) return null;
        if (creator.hasPermission("boblitematics.admin") || creator.hasPermission("minecavern.projects.admin")) return null;
        try {
            RegionManager mgr = WorldGuard.getInstance().getPlatform().getRegionContainer().get(BukkitAdapter.adapt(world));
            if (mgr == null) return null;
            ProtectedCuboidRegion probe = new ProtectedCuboidRegion(
                    "__bob_probe__",
                    BlockVector3.at(box.getMinX(), box.getMinY(), box.getMinZ()),
                    BlockVector3.at(box.getMaxX(), box.getMaxY(), box.getMaxZ())
            );
            for (ProtectedRegion r : mgr.getApplicableRegions(probe)) {
                if (r.getId().equalsIgnoreCase("__global__")) continue;
                boolean allowed = r.getOwners().contains(creator.getUniqueId())
                        || r.getMembers().contains(creator.getUniqueId());
                if (!allowed) return r.getId();
            }
            return null;
        } catch (NoClassDefFoundError | Exception e) {
            return null;
        }
    }

    public BoundingBox3D importRegion(World world, String regionId) {
        if (!present || world == null) return null;
        try {
            RegionManager mgr = WorldGuard.getInstance().getPlatform().getRegionContainer().get(BukkitAdapter.adapt(world));
            if (mgr == null) return null;
            ProtectedRegion region = mgr.getRegion(regionId);
            if (region == null) return null;
            BlockVector3 min = region.getMinimumPoint();
            BlockVector3 max = region.getMaximumPoint();
            return new BoundingBox3D(world.getName(), min.x(), min.y(), min.z(), max.x(), max.y(), max.z());
        } catch (NoClassDefFoundError | Exception e) {
            return null;
        }
    }
}
