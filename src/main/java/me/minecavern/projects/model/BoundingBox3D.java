package me.minecavern.projects.model;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;

public class BoundingBox3D {
    private final String worldName;
    private final int minX, minY, minZ;
    private final int maxX, maxY, maxZ;

    public BoundingBox3D(String worldName, int x1, int y1, int z1, int x2, int y2, int z2) {
        this.worldName = worldName;
        this.minX = Math.min(x1, x2);
        this.minY = Math.min(y1, y2);
        this.minZ = Math.min(z1, z2);
        this.maxX = Math.max(x1, x2);
        this.maxY = Math.max(y1, y2);
        this.maxZ = Math.max(z1, z2);
    }

    public BoundingBox3D shifted(int dx, int dy, int dz) {
        return new BoundingBox3D(worldName, minX + dx, minY + dy, minZ + dz, maxX + dx, maxY + dy, maxZ + dz);
    }

    public String getWorldName() { return worldName; }
    public int getMinX() { return minX; }
    public int getMinY() { return minY; }
    public int getMinZ() { return minZ; }
    public int getMaxX() { return maxX; }
    public int getMaxY() { return maxY; }
    public int getMaxZ() { return maxZ; }

    public World getWorld() { return Bukkit.getWorld(worldName); }

    public boolean contains(Location loc) {
        if (loc == null || loc.getWorld() == null) return false;
        if (!loc.getWorld().getName().equals(worldName)) return false;
        int x = loc.getBlockX(), y = loc.getBlockY(), z = loc.getBlockZ();
        return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
    }

    public int getCenterX() { return (minX + maxX) / 2; }
    public int getCenterY() { return (minY + maxY) / 2; }
    public int getCenterZ() { return (minZ + maxZ) / 2; }

    public long getVolume() {
        return (long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
    }

    public void saveTo(ConfigurationSection sec) {
        sec.set("world", worldName);
        sec.set("minX", minX); sec.set("minY", minY); sec.set("minZ", minZ);
        sec.set("maxX", maxX); sec.set("maxY", maxY); sec.set("maxZ", maxZ);
    }

    public static BoundingBox3D loadFrom(ConfigurationSection sec) {
        if (sec == null || !sec.contains("world")) return null;
        return new BoundingBox3D(
                sec.getString("world"),
                sec.getInt("minX"), sec.getInt("minY"), sec.getInt("minZ"),
                sec.getInt("maxX"), sec.getInt("maxY"), sec.getInt("maxZ")
        );
    }
}
