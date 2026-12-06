package me.minecavern.projects.service;

import org.bukkit.Material;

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
