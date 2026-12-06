package me.minecavern.projects.service;

import com.sk89q.worldedit.IncompleteRegionException;
import com.sk89q.worldedit.LocalSession;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.Region;
import me.minecavern.projects.model.BoundingBox3D;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class WorldEditHook {
    private final boolean worldEditPresent;
    private final Map<UUID, Location> fallbackPos1 = new HashMap<>();
    private final Map<UUID, Location> fallbackPos2 = new HashMap<>();

    public WorldEditHook() {
        this.worldEditPresent = Bukkit.getPluginManager().isPluginEnabled("WorldEdit")
                || Bukkit.getPluginManager().isPluginEnabled("FastAsyncWorldEdit");
    }

    public boolean isWorldEditPresent() {
        return worldEditPresent;
    }

    public void setPos1(Player player, Location loc) {
        fallbackPos1.put(player.getUniqueId(), loc.clone());
    }

    public void setPos2(Player player, Location loc) {
        fallbackPos2.put(player.getUniqueId(), loc.clone());
    }

    /**
     * Пытается прочитать выделение WorldEdit/FAWE (деревянный топор).
     * Если выделения WE нет — использует запасные точки /mcp pos1 и /mcp pos2.
     */
    public BoundingBox3D getSelection(Player player) {
        if (worldEditPresent) {
            BoundingBox3D weBox = readWorldEditSelection(player);
            if (weBox != null) return weBox;
        }
        Location p1 = fallbackPos1.get(player.getUniqueId());
        Location p2 = fallbackPos2.get(player.getUniqueId());
        if (p1 != null && p2 != null && p1.getWorld() != null && p1.getWorld().equals(p2.getWorld())) {
            return new BoundingBox3D(
                    p1.getWorld().getName(),
                    p1.getBlockX(), p1.getBlockY(), p1.getBlockZ(),
                    p2.getBlockX(), p2.getBlockY(), p2.getBlockZ()
            );
        }
        return null;
    }

    private BoundingBox3D readWorldEditSelection(Player player) {
        try {
            com.sk89q.worldedit.entity.Player wePlayer = BukkitAdapter.adapt(player);
            LocalSession session = WorldEdit.getInstance().getSessionManager().get(wePlayer);
            if (session == null || session.getSelectionWorld() == null) return null;
            Region region = session.getSelection(session.getSelectionWorld());
            BlockVector3 min = region.getMinimumPoint();
            BlockVector3 max = region.getMaximumPoint();
            return new BoundingBox3D(
                    player.getWorld().getName(),
                    min.x(), min.y(), min.z(),
                    max.x(), max.y(), max.z()
            );
        } catch (Exception | NoClassDefFoundError ignored) {
            return null;
        }
    }
}
