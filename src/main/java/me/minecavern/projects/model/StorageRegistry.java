package me.minecavern.projects.model;

import org.bukkit.Location;
import org.bukkit.block.Block;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Потокобезопасный белый список контейнеров склада проекта (Paper & Folia safe):
 * - categories: настраиваемые категории ресурсов (Дерево, Красители, Стройка и др.)
 * - anchors: якорные таблички [bob] и ручные выделения жезлом
 * - blockToAnchor: O(1) поиск владельца любого контейнера
 * - conflictBlocks: нейтральные блоки на стыке двух разных рядов (не сканируются)
 */
public class StorageRegistry {
    private final Map<String, StorageCategory> categories = new ConcurrentHashMap<>();
    private final Map<String, StorageAnchor> anchors = new ConcurrentHashMap<>();
    private final Map<String, String> blockToAnchor = new ConcurrentHashMap<>();
    private final Set<String> conflictBlocks = ConcurrentHashMap.newKeySet();

    private String trashFilterMode = "INHERIT"; // INHERIT | REJECT_DROP | IGNORE_LOG | OFF
    private int maxRowLength = 64;
    private boolean onlyRequiredInSchematic = true;
    private boolean protectContainersFromBuilders = true;

    public static String coordKey(String world, int x, int y, int z) {
        return world.toLowerCase(Locale.ROOT) + ":" + x + ":" + y + ":" + z;
    }

    public static String coordKey(Block b) {
        return coordKey(b.getWorld().getName(), b.getX(), b.getY(), b.getZ());
    }

    public static String coordKey(Location l) {
        return coordKey(l.getWorld().getName(), l.getBlockX(), l.getBlockY(), l.getBlockZ());
    }

    public Map<String, StorageCategory> getCategories() { return categories; }
    public Map<String, StorageAnchor> getAnchors() { return anchors; }
    public Map<String, String> getBlockToAnchor() { return blockToAnchor; }
    public Set<String> getConflictBlocks() { return conflictBlocks; }

    public boolean isWhitelistedMode() {
        return !blockToAnchor.isEmpty();
    }

    public StorageCategory getCategory(String idOrName) {
        if (idOrName == null) return null;
        String low = idOrName.trim().toLowerCase(Locale.ROOT);
        StorageCategory direct = categories.get(low);
        if (direct != null) return direct;
        for (StorageCategory c : categories.values()) {
            if (c.getDisplayName().equalsIgnoreCase(idOrName.trim())) return c;
        }
        return null;
    }

    public StorageAnchor getAnchorAt(Block b) {
        if (b == null || b.getWorld() == null) return null;
        String aid = blockToAnchor.get(coordKey(b));
        return aid != null ? anchors.get(aid) : null;
    }

    public StorageAnchor getAnchorAt(Location loc) {
        if (loc == null || loc.getWorld() == null) return null;
        String aid = blockToAnchor.get(coordKey(loc));
        return aid != null ? anchors.get(aid) : null;
    }

    public StorageCategory getCategoryAt(Location loc) {
        StorageAnchor a = getAnchorAt(loc);
        return a != null ? categories.get(a.getCategoryId()) : null;
    }

    public String getTrashFilterMode() { return trashFilterMode; }
    public void setTrashFilterMode(String trashFilterMode) { this.trashFilterMode = trashFilterMode != null ? trashFilterMode : "INHERIT"; }
    public int getMaxRowLength() { return maxRowLength; }
    public void setMaxRowLength(int maxRowLength) { this.maxRowLength = Math.max(4, Math.min(64, maxRowLength)); }
    public boolean isOnlyRequiredInSchematic() { return onlyRequiredInSchematic; }
    public void setOnlyRequiredInSchematic(boolean onlyRequiredInSchematic) { this.onlyRequiredInSchematic = onlyRequiredInSchematic; }
    public boolean isProtectContainersFromBuilders() { return protectContainersFromBuilders; }
    public void setProtectContainersFromBuilders(boolean protectContainersFromBuilders) { this.protectContainersFromBuilders = protectContainersFromBuilders; }

    public void rebuildBlockIndex() {
        blockToAnchor.clear();
        for (StorageAnchor a : anchors.values()) {
            for (String ck : a.getBoundCoords()) {
                blockToAnchor.put(ck, a.getAnchorId());
            }
        }
    }
}
