package me.minecavern.projects.model;

import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.Orientable;
import org.bukkit.block.data.type.Slab;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Компактная 3D-матрица эталонной схемы .litematic (O(1) доступ по координатам мира).
 * Использует short[] (2 байта на блок), что позволяет хранить 600 000 блоков в ~1.2 МБ ОЗУ.
 */
public class BlueprintGrid {
    private final String worldName;
    private final int minX, minY, minZ;
    private final int sizeX, sizeY, sizeZ;
    private final BlockData[] palette; // 1-based: index 0 в blockIndices означает воздух
    private final short[] blockIndices;
    private final int[] requiredPerLayerY;
    private final int totalNonAirBlocks;

    public BlueprintGrid(String worldName, int minX, int minY, int minZ,
                         int sizeX, int sizeY, int sizeZ,
                         BlockData[] palette, short[] blockIndices,
                         int[] requiredPerLayerY, int totalNonAirBlocks) {
        this.worldName = worldName;
        this.minX = minX;
        this.minY = minY;
        this.minZ = minZ;
        this.sizeX = sizeX;
        this.sizeY = sizeY;
        this.sizeZ = sizeZ;
        this.palette = palette;
        this.blockIndices = blockIndices;
        this.requiredPerLayerY = requiredPerLayerY;
        this.totalNonAirBlocks = totalNonAirBlocks;
    }

    public String getWorldName() { return worldName; }
    public int getMinX() { return minX; }
    public int getMinY() { return minY; }
    public int getMinZ() { return minZ; }
    public int getMaxX() { return minX + sizeX - 1; }
    public int getMaxY() { return minY + sizeY - 1; }
    public int getMaxZ() { return minZ + sizeZ - 1; }
    public int getSizeX() { return sizeX; }
    public int getSizeY() { return sizeY; }
    public int getSizeZ() { return sizeZ; }
    public int getTotalNonAirBlocks() { return totalNonAirBlocks; }

    public boolean contains(int worldX, int worldY, int worldZ) {
        return worldX >= minX && worldX < minX + sizeX
                && worldY >= minY && worldY < minY + sizeY
                && worldZ >= minZ && worldZ < minZ + sizeZ;
    }

    public BlockData getExpected(int worldX, int worldY, int worldZ) {
        if (!contains(worldX, worldY, worldZ)) return null;
        int lx = worldX - minX;
        int ly = worldY - minY;
        int lz = worldZ - minZ;
        int idx = (ly * sizeZ + lz) * sizeX + lx;
        if (idx < 0 || idx >= blockIndices.length) return null;
        int palIdx = blockIndices[idx] & 0xFFFF;
        if (palIdx == 0 || palIdx > palette.length) return null;
        return palette[palIdx - 1];
    }

    public int getRequiredForLayerY(int worldY) {
        int ly = worldY - minY;
        if (ly < 0 || ly >= requiredPerLayerY.length) return 0;
        return requiredPerLayerY[ly];
    }

    public int findFirstNonEmptyLayerY() {
        for (int ly = 0; ly < sizeY; ly++) {
            if (requiredPerLayerY[ly] > 0) return minY + ly;
        }
        return minY;
    }

    public int findNextNonEmptyLayerY(int afterWorldY) {
        for (int ly = Math.max(0, afterWorldY - minY + 1); ly < sizeY; ly++) {
            if (requiredPerLayerY[ly] > 0) return minY + ly;
        }
        return -1;
    }

    public List<Long> getCoordsForLayerY(int worldY) {
        int ly = worldY - minY;
        if (ly < 0 || ly >= sizeY) return List.of();
        int cap = Math.max(16, requiredPerLayerY[ly]);
        List<Long> out = new ArrayList<>(cap);
        int base = ly * sizeZ * sizeX;
        for (int lz = 0; lz < sizeZ; lz++) {
            int rowBase = base + lz * sizeX;
            for (int lx = 0; lx < sizeX; lx++) {
                if ((blockIndices[rowBase + lx] & 0xFFFF) != 0) {
                    out.add(packCoord(minX + lx, worldY, minZ + lz));
                }
            }
        }
        return out;
    }

    /**
     * Сравнивает ожидаемый и поставленный BlockData с учётом значимой ориентации.
     */
    public static boolean matchesBlock(BlockData expected, BlockData actual) {
        if (expected == null || actual == null) return false;
        if (expected.getMaterial() != actual.getMaterial()) return false;
        if (expected instanceof Directional ed && actual instanceof Directional ad) {
            if (ed.getFacing() != ad.getFacing()) return false;
        }
        if (expected instanceof Bisected eb && actual instanceof Bisected ab) {
            if (eb.getHalf() != ab.getHalf()) return false;
        }
        if (expected instanceof Orientable eo && actual instanceof Orientable ao) {
            if (eo.getAxis() != ao.getAxis()) return false;
        }
        if (expected instanceof Slab es && actual instanceof Slab as) {
            if (es.getType() != as.getType()) return false;
        }
        return true;
    }

    public static String describeExpected(BlockData expected) {
        if (expected == null) return "Воздух";
        String base = expected.getMaterial().name().toLowerCase(Locale.ROOT).replace('_', ' ');
        List<String> details = new ArrayList<>();
        if (expected instanceof Bisected b) {
            details.add(b.getHalf() == Bisected.Half.TOP ? "верх" : "низ");
        }
        if (expected instanceof Slab s) {
            details.add(switch (s.getType()) {
                case TOP -> "верхняя плита";
                case BOTTOM -> "нижняя плита";
                case DOUBLE -> "двойная плита";
            });
        }
        if (expected instanceof Directional d) {
            details.add(translateFace(d.getFacing()));
        }
        if (expected instanceof Orientable o) {
            details.add("ось " + o.getAxis().name());
        }
        return details.isEmpty() ? base : base + " (" + String.join(", ", details) + ")";
    }

    private static String translateFace(BlockFace face) {
        return switch (face) {
            case NORTH -> "север";
            case SOUTH -> "юг";
            case EAST -> "восток";
            case WEST -> "запад";
            case UP -> "вверх";
            case DOWN -> "вниз";
            default -> face.name().toLowerCase(Locale.ROOT);
        };
    }

    // ==================== Упаковка координат в 64-bit long (O(1), 0 аллокаций) ====================
    public static long packCoord(int x, int y, int z) {
        return (((long) x & 0x3FFFFFFL) << 38) | (((long) z & 0x3FFFFFFL) << 12) | ((long) y & 0xFFFL);
    }

    public static int unpackX(long packed) {
        return (int) (packed >> 38);
    }

    public static int unpackY(long packed) {
        int y = (int) (packed & 0xFFFL);
        return (y & 0x800) != 0 ? (y | ~0xFFF) : y;
    }

    public static int unpackZ(long packed) {
        return (int) ((packed << 26) >> 38);
    }

    // ==================== Чистые математические формулы геймификации (Этап 3) ====================

    /**
     * Множитель строительного комбо: M_combo(s) = min(1.5, 1.0 + 0.02 * floor(s / 5)).
     * Потолок x1.5 достигается на 125 блоках подряд.
     */
    public static double calculateComboMultiplier(int streak) {
        if (streak <= 0) return 1.0;
        return Math.min(1.5, 1.0 + 0.02 * (streak / 5));
    }

    /**
     * Коэффициент «ювелирной работы» по имени материала (чистый метод для юнит-тестов).
     */
    public static double calculateComplexityByName(String materialName) {
        if (materialName == null || materialName.isBlank()) return 1.0;
        String n = materialName.toUpperCase(Locale.ROOT);
        if (n.contains("REPEATER") || n.contains("COMPARATOR") || n.contains("OBSERVER")
                || n.contains("PISTON") || n.contains("LANTERN") || n.contains("CHAIN")
                || n.contains("FLOWER_POT") || n.contains("REDSTONE") || n.contains("HOPPER")
                || n.contains("DISPENSER") || n.contains("DROPPER") || n.contains("DAYLIGHT")
                || n.contains("CANDLE") || n.contains("BELL") || n.contains("LECTERN")) {
            return 2.5;
        }
        if (n.contains("STAIRS") || n.contains("SLAB") || n.contains("LOG") || n.contains("WOOD")
                || n.contains("TRAPDOOR") || n.contains("DOOR") || n.contains("GLAZED_TERRACOTTA")
                || n.contains("FENCE") || n.contains("WALL") || n.contains("PANE")
                || n.contains("BARS") || n.contains("SIGN") || n.contains("BUTTON") || n.contains("LEVER")) {
            return 1.5;
        }
        return 1.0;
    }

    public static double calculateComplexity(Material material) {
        return material == null ? 1.0 : calculateComplexityByName(material.name());
    }

    /**
     * Коэффициент высотных работ относительно minY проекта.
     */
    public static double calculateHeightBonus(int blockY, int projectMinY) {
        int delta = blockY - projectMinY;
        if (delta >= 40) return 1.4;
        if (delta >= 20) return 1.2;
        return 1.0;
    }

    /**
     * Итоговые очки за 1 правильный блок (жёсткий потолок = 6 очков).
     */
    public static int calculateBlockPoints(double complexity, double height, double combo, double synergy) {
        double raw = 1.0 * Math.max(1.0, complexity) * Math.max(1.0, height)
                * Math.max(1.0, combo) * Math.max(1.0, synergy);
        return Math.max(1, Math.min(6, (int) Math.round(raw)));
    }
}
