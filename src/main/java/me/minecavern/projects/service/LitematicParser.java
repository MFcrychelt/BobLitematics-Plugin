package me.minecavern.projects.service;

import me.minecavern.projects.model.BlueprintGrid;
import me.minecavern.projects.model.LitematicPlacementInfo;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Structure;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.structure.Mirror;
import org.bukkit.block.structure.StructureRotation;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.GZIPInputStream;

/**
 * Автономный безопасный парсер .litematic (GZIP NBT) с защитой от GZIP-бомб.
 */
public class LitematicParser {

    public static Map<Material, Integer> parseMaterialCounts(Path litematicFile) throws IOException {
        byte[] bytes = Files.readAllBytes(litematicFile);
        return validateAndParse(bytes, 16 * 1024 * 1024);
    }

    /**
     * Проверяет GZIP-сигнатуру, ограничивает максимальный распакованный объём и валидирует структуру .litematic.
     */
    @SuppressWarnings("unchecked")
    public static Map<Material, Integer> validateAndParse(byte[] gzipBytes, int maxDecompressedBytes) throws IOException {
        if (gzipBytes == null || gzipBytes.length < 18) {
            throw new IOException("Файл слишком мал и не является .litematic");
        }
        if ((gzipBytes[0] & 0xFF) != 0x1F || (gzipBytes[1] & 0xFF) != 0x8B) {
            throw new IOException("Неверная GZIP-сигнатура файла (ожидается .litematic)");
        }

        Map<String, Object> root = readGzipNbtBounded(gzipBytes, maxDecompressedBytes);
        Object regionsObj = root.get("Regions");
        if (!(regionsObj instanceof Map<?, ?> regions) || regions.isEmpty()) {
            throw new IOException("Файл не содержит секции Regions (невалидный .litematic)");
        }

        Map<Material, Integer> counts = new LinkedHashMap<>();
        for (Object regVal : regions.values()) {
            if (!(regVal instanceof Map<?, ?> region)) continue;
            Map<String, Object> size = (Map<String, Object>) region.get("Size");
            List<Map<String, Object>> palette = (List<Map<String, Object>>) region.get("BlockStatePalette");
            long[] blockStates = (long[]) region.get("BlockStates");
            if (size == null || palette == null || blockStates == null || palette.isEmpty()) continue;

            if (!(size.get("x") instanceof Number nx) || !(size.get("y") instanceof Number ny) || !(size.get("z") instanceof Number nz)) continue;
            long sx = Math.abs(nx.longValue());
            long sy = Math.abs(ny.longValue());
            long sz = Math.abs(nz.longValue());
            if (sx > 4096 || sy > 4096 || sz > 4096) throw new IOException("Слишком большие габариты региона в .litematic");
            long totalBlocks = sx * sy * sz;
            if (totalBlocks > 5_000_000L) {
                throw new IOException("Слишком большая схема (> 5 млн блоков)");
            }

            int bitsPerEntry = Math.max(2, 32 - Integer.numberOfLeadingZeros(palette.size() - 1));
            long mask = (1L << bitsPerEntry) - 1L;

            for (long i = 0; i < totalBlocks; i++) {
                long startBit = i * bitsPerEntry;
                int startLong = (int) (startBit >> 6);
                int bitOffset = (int) (startBit & 63);
                if (startLong >= blockStates.length) break;

                long value;
                if (bitOffset + bitsPerEntry <= 64) {
                    value = (blockStates[startLong] >>> bitOffset) & mask;
                } else {
                    int endLong = startLong + 1;
                    int bitsInFirst = 64 - bitOffset;
                    long low = blockStates[startLong] >>> bitOffset;
                    long high = endLong < blockStates.length ? (blockStates[endLong] << bitsInFirst) : 0L;
                    value = (low | high) & mask;
                }

                int paletteIndex = (int) value;
                if (paletteIndex < 0 || paletteIndex >= palette.size()) continue;
                Object nameObj = palette.get(paletteIndex).get("Name");
                if (!(nameObj instanceof String blockId)) continue;

                Material mat = resolveMaterial(blockId);
                if (mat != null && !mat.isAir() && mat.isItem()) {
                    counts.merge(mat, 1, Integer::sum);
                }
            }
        }

        List<Map.Entry<Material, Integer>> sorted = new ArrayList<>(counts.entrySet());
        sorted.sort(Map.Entry.<Material, Integer>comparingByValue().reversed());
        Map<Material, Integer> result = new LinkedHashMap<>();
        for (Map.Entry<Material, Integer> e : sorted) {
            result.put(e.getKey(), e.getValue());
        }
        return result;
    }

    /**
     * Строит компактную 3D-матрицу BlueprintGrid из .litematic с учётом origin, rotation и mirror.
     */
    @SuppressWarnings("unchecked")
    public static BlueprintGrid parseBlueprintGrid(Path litematicFile, LitematicPlacementInfo info) throws IOException {
        if (litematicFile == null || info == null || !Files.isRegularFile(litematicFile)) return null;
        byte[] bytes = Files.readAllBytes(litematicFile);
        if (bytes.length < 18 || (bytes[0] & 0xFF) != 0x1F || (bytes[1] & 0xFF) != 0x8B) {
            return null;
        }

        Map<String, Object> root = readGzipNbtBounded(bytes, 16 * 1024 * 1024);
        Object regionsObj = root.get("Regions");
        if (!(regionsObj instanceof Map<?, ?> regions) || regions.isEmpty()) return null;

        StructureRotation rot = parseRotation(info.getRotation());
        Mirror mir = parseMirror(info.getMirror());

        // Проход 1: вычисляем мировые габариты всех регионов схемы после поворота/отражения
        int minWX = Integer.MAX_VALUE, minWY = Integer.MAX_VALUE, minWZ = Integer.MAX_VALUE;
        int maxWX = Integer.MIN_VALUE, maxWY = Integer.MIN_VALUE, maxWZ = Integer.MIN_VALUE;

        for (Object regVal : regions.values()) {
            if (!(regVal instanceof Map<?, ?> region)) continue;
            Map<String, Object> size = (Map<String, Object>) region.get("Size");
            Map<String, Object> pos = (Map<String, Object>) region.get("Position");
            if (size == null) continue;
            int sx = ((Number) size.getOrDefault("x", 0)).intValue();
            int sy = ((Number) size.getOrDefault("y", 0)).intValue();
            int sz = ((Number) size.getOrDefault("z", 0)).intValue();
            int px = pos != null ? ((Number) pos.getOrDefault("x", 0)).intValue() : 0;
            int py = pos != null ? ((Number) pos.getOrDefault("y", 0)).intValue() : 0;
            int pz = pos != null ? ((Number) pos.getOrDefault("z", 0)).intValue() : 0;

            int x0 = Math.min(px, px + sx + (sx < 0 ? 1 : -1));
            int x1 = Math.max(px, px + sx + (sx < 0 ? 1 : -1));
            int y0 = Math.min(py, py + sy + (sy < 0 ? 1 : -1));
            int y1 = Math.max(py, py + sy + (sy < 0 ? 1 : -1));
            int z0 = Math.min(pz, pz + sz + (sz < 0 ? 1 : -1));
            int z1 = Math.max(pz, pz + sz + (sz < 0 ? 1 : -1));

            int[][] corners = {
                    {x0, y0, z0}, {x1, y0, z0}, {x0, y1, z0}, {x1, y1, z0},
                    {x0, y0, z1}, {x1, y0, z1}, {x0, y1, z1}, {x1, y1, z1}
            };
            for (int[] c : corners) {
                int[] t = transformRel(c[0], c[1], c[2], rot, mir);
                int wx = info.getOriginX() + t[0];
                int wy = info.getOriginY() + t[1];
                int wz = info.getOriginZ() + t[2];
                minWX = Math.min(minWX, wx); maxWX = Math.max(maxWX, wx);
                minWY = Math.min(minWY, wy); maxWY = Math.max(maxWY, wy);
                minWZ = Math.min(minWZ, wz); maxWZ = Math.max(maxWZ, wz);
            }
        }

        if (minWX == Integer.MAX_VALUE) return null;
        int gridX = maxWX - minWX + 1;
        int gridY = maxWY - minWY + 1;
        int gridZ = maxWZ - minWZ + 1;
        long totalCells = (long) gridX * gridY * gridZ;
        if (totalCells <= 0 || totalCells > 4_000_000L) return null;

        short[] blockIndices = new short[(int) totalCells];
        int[] requiredPerLayer = new int[gridY];
        List<BlockData> globalPalette = new ArrayList<>();
        Map<String, Short> paletteIndexMap = new HashMap<>();
        int nonAirCount = 0;

        for (Object regVal : regions.values()) {
            if (!(regVal instanceof Map<?, ?> region)) continue;
            Map<String, Object> size = (Map<String, Object>) region.get("Size");
            Map<String, Object> pos = (Map<String, Object>) region.get("Position");
            List<Map<String, Object>> palette = (List<Map<String, Object>>) region.get("BlockStatePalette");
            long[] blockStates = (long[]) region.get("BlockStates");
            if (size == null || palette == null || blockStates == null || palette.isEmpty()) continue;

            int rawSx = ((Number) size.getOrDefault("x", 0)).intValue();
            int rawSy = ((Number) size.getOrDefault("y", 0)).intValue();
            int rawSz = ((Number) size.getOrDefault("z", 0)).intValue();
            int px = pos != null ? ((Number) pos.getOrDefault("x", 0)).intValue() : 0;
            int py = pos != null ? ((Number) pos.getOrDefault("y", 0)).intValue() : 0;
            int pz = pos != null ? ((Number) pos.getOrDefault("z", 0)).intValue() : 0;

            int sx = Math.abs(rawSx);
            int sy = Math.abs(rawSy);
            int sz = Math.abs(rawSz);
            int baseX = rawSx < 0 ? px + rawSx + 1 : px;
            int baseY = rawSy < 0 ? py + rawSy + 1 : py;
            int baseZ = rawSz < 0 ? pz + rawSz + 1 : pz;

            // Предрассчитываем BlockData для палитры региона (уже с rotation/mirror)
            short[] localToGlobal = new short[palette.size()];
            for (int pIdx = 0; pIdx < palette.size(); pIdx++) {
                BlockData bd = buildBlockData(palette.get(pIdx), rot, mir);
                if (bd == null || bd.getMaterial().isAir()) {
                    localToGlobal[pIdx] = 0;
                    continue;
                }
                String key = bd.getAsString();
                Short existing = paletteIndexMap.get(key);
                if (existing != null) {
                    localToGlobal[pIdx] = existing;
                } else if (globalPalette.size() < 65000) {
                    globalPalette.add(bd);
                    short assigned = (short) globalPalette.size();
                    paletteIndexMap.put(key, assigned);
                    localToGlobal[pIdx] = assigned;
                }
            }

            int bitsPerEntry = Math.max(2, 32 - Integer.numberOfLeadingZeros(palette.size() - 1));
            long mask = (1L << bitsPerEntry) - 1L;
            long regTotal = (long) sx * sy * sz;

            for (long i = 0; i < regTotal; i++) {
                long startBit = i * bitsPerEntry;
                int startLong = (int) (startBit >> 6);
                int bitOffset = (int) (startBit & 63);
                if (startLong >= blockStates.length) break;

                long value;
                if (bitOffset + bitsPerEntry <= 64) {
                    value = (blockStates[startLong] >>> bitOffset) & mask;
                } else {
                    int endLong = startLong + 1;
                    int bitsInFirst = 64 - bitOffset;
                    long low = blockStates[startLong] >>> bitOffset;
                    long high = endLong < blockStates.length ? (blockStates[endLong] << bitsInFirst) : 0L;
                    value = (low | high) & mask;
                }

                int pIdx = (int) value;
                if (pIdx < 0 || pIdx >= localToGlobal.length) continue;
                short globalId = localToGlobal[pIdx];
                if (globalId == 0) continue;

                int lx = (int) (i % sx);
                int lz = (int) ((i / sx) % sz);
                int ly = (int) (i / ((long) sx * sz));

                int[] t = transformRel(baseX + lx, baseY + ly, baseZ + lz, rot, mir);
                int gx = (info.getOriginX() + t[0]) - minWX;
                int gy = (info.getOriginY() + t[1]) - minWY;
                int gz = (info.getOriginZ() + t[2]) - minWZ;
                if (gx < 0 || gx >= gridX || gy < 0 || gy >= gridY || gz < 0 || gz >= gridZ) continue;

                int cellIdx = (gy * gridZ + gz) * gridX + gx;
                if (blockIndices[cellIdx] == 0) {
                    requiredPerLayer[gy]++;
                    nonAirCount++;
                }
                blockIndices[cellIdx] = globalId;
            }
        }

        return new BlueprintGrid(
                info.getWorldName(), minWX, minWY, minWZ,
                gridX, gridY, gridZ,
                globalPalette.toArray(new BlockData[0]),
                blockIndices, requiredPerLayer, nonAirCount
        );
    }

    @SuppressWarnings("unchecked")
    private static BlockData buildBlockData(Map<String, Object> entry, StructureRotation rot, Mirror mir) {
        Object nameObj = entry.get("Name");
        if (!(nameObj instanceof String blockId)) return null;
        Material mat = resolveMaterial(blockId);
        if (mat == null || mat.isAir()) return null;

        BlockData bd = null;
        Object propsObj = entry.get("Properties");
        if (propsObj instanceof Map<?, ?> props && !props.isEmpty()) {
            StringBuilder sb = new StringBuilder(blockId).append('[');
            boolean first = true;
            for (Map.Entry<?, ?> e : props.entrySet()) {
                if (!first) sb.append(',');
                sb.append(e.getKey()).append('=').append(e.getValue());
                first = false;
            }
            sb.append(']');
            try {
                bd = Bukkit.createBlockData(sb.toString());
            } catch (IllegalArgumentException ignored) {}
        }
        if (bd == null) {
            try {
                bd = mat.createBlockData();
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
        if (mir != Mirror.NONE) {
            try { bd.mirror(mir); } catch (Exception ignored) {}
        }
        if (rot != StructureRotation.NONE) {
            try { bd.rotate(rot); } catch (Exception ignored) {}
        }
        return bd;
    }

    private static StructureRotation parseRotation(String raw) {
        if (raw == null) return StructureRotation.NONE;
        return switch (raw.toUpperCase(Locale.ROOT)) {
            case "CLOCKWISE_90", "CW_90" -> StructureRotation.CLOCKWISE_90;
            case "CLOCKWISE_180", "CW_180" -> StructureRotation.CLOCKWISE_180;
            case "COUNTERCLOCKWISE_90", "CCW_90" -> StructureRotation.COUNTERCLOCKWISE_90;
            default -> StructureRotation.NONE;
        };
    }

    private static Mirror parseMirror(String raw) {
        if (raw == null) return Mirror.NONE;
        return switch (raw.toUpperCase(Locale.ROOT)) {
            case "LEFT_RIGHT" -> Mirror.LEFT_RIGHT;
            case "FRONT_BACK" -> Mirror.FRONT_BACK;
            default -> Mirror.NONE;
        };
    }

    private static int[] transformRel(int x, int y, int z, StructureRotation rot, Mirror mir) {
        int tx = x, tz = z;
        if (mir == Mirror.LEFT_RIGHT) tz = -tz;
        else if (mir == Mirror.FRONT_BACK) tx = -tx;
        return switch (rot) {
            case CLOCKWISE_90 -> new int[]{-tz, y, tx};
            case CLOCKWISE_180 -> new int[]{-tx, y, -tz};
            case COUNTERCLOCKWISE_90 -> new int[]{tz, y, -tx};
            default -> new int[]{tx, y, tz};
        };
    }

    private static Material resolveMaterial(String namespacedId) {
        String clean = namespacedId.startsWith("minecraft:") ? namespacedId.substring(10) : namespacedId;
        if (clean.equals("air") || clean.equals("cave_air") || clean.equals("void_air")
                || clean.equals("water") || clean.equals("lava")) {
            return null;
        }
        Material mat = Material.matchMaterial(clean);
        if (mat != null) return mat;
        if (clean.contains("wall_")) {
            return Material.matchMaterial(clean.replace("wall_", ""));
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> readGzipNbtBounded(byte[] gzipBytes, int maxDecompressedBytes) throws IOException {
        try (GZIPInputStream gzis = new GZIPInputStream(new ByteArrayInputStream(gzipBytes));
             InputStream bounded = new BoundedInputStream(gzis, maxDecompressedBytes);
             DataInputStream in = new DataInputStream(new BufferedInputStream(bounded))) {
            byte rootType = in.readByte();
            if (rootType != 10) {
                throw new IOException("Expected TAG_Compound root in .litematic");
            }
            in.readUTF();
            return (Map<String, Object>) readPayload(in, (byte) 10, 0);
        }
    }

    private static Object readPayload(DataInputStream in, byte tagType, int depth) throws IOException {
        if (depth > 32) throw new IOException("Превышена глубина вложенности NBT");
        return switch (tagType) {
            case 1 -> in.readByte();
            case 2 -> in.readShort();
            case 3 -> in.readInt();
            case 4 -> in.readLong();
            case 5 -> in.readFloat();
            case 6 -> in.readDouble();
            case 7 -> {
                int len = in.readInt();
                if (len < 0 || len > 8_000_000) throw new IOException("Некорректный размер TAG_Byte_Array");
                byte[] arr = new byte[len];
                in.readFully(arr);
                yield arr;
            }
            case 8 -> in.readUTF();
            case 9 -> {
                byte elemType = in.readByte();
                int len = in.readInt();
                if (len < 0 || len > 1_000_000) throw new IOException("Некорректный размер TAG_List");
                List<Object> list = new ArrayList<>(Math.min(len, 1024));
                for (int i = 0; i < len; i++) {
                    list.add(readPayload(in, elemType, depth + 1));
                }
                yield list;
            }
            case 10 -> {
                Map<String, Object> map = new HashMap<>();
                while (true) {
                    byte type = in.readByte();
                    if (type == 0) break;
                    String name = in.readUTF();
                    map.put(name, readPayload(in, type, depth + 1));
                }
                yield map;
            }
            case 11 -> {
                int len = in.readInt();
                if (len < 0 || len > 2_000_000) throw new IOException("Некорректный размер TAG_Int_Array");
                int[] arr = new int[len];
                for (int i = 0; i < len; i++) arr[i] = in.readInt();
                yield arr;
            }
            case 12 -> {
                int len = in.readInt();
                if (len < 0 || len > 2_000_000) throw new IOException("Некорректный размер TAG_Long_Array");
                long[] arr = new long[len];
                for (int i = 0; i < len; i++) arr[i] = in.readLong();
                yield arr;
            }
            default -> throw new IOException("Unknown NBT tag type: " + tagType);
        };
    }

    private static class BoundedInputStream extends FilterInputStream {
        private final int maxBytes;
        private int readBytes = 0;

        BoundedInputStream(InputStream in, int maxBytes) {
            super(in);
            this.maxBytes = maxBytes;
        }

        @Override
        public int read() throws IOException {
            int b = super.read();
            if (b != -1 && ++readBytes > maxBytes) {
                throw new IOException("Превышен лимит распаковки NBT (защита от GZIP-бомбы)");
            }
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = super.read(b, off, len);
            if (n > 0) {
                readBytes += n;
                if (readBytes > maxBytes) {
                    throw new IOException("Превышен лимит распаковки NBT (защита от GZIP-бомбы)");
                }
            }
            return n;
        }
    }
}
