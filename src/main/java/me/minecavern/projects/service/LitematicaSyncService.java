package me.minecavern.projects.service;

import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.model.BuildProject;
import me.minecavern.projects.model.LitematicPlacementInfo;
import me.minecavern.projects.model.ProjectState;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Высокопроизводительная S2C-синхронизация схем Litematica по каналу minecavern:litematica_sync:
 * - Кэш готовых чанков в памяти (файл читается с диска и кодируется ОДИН раз для всех 100+ игроков!).
 * - Потоковая очередь отправки с ограничением пакетов/тик на игрока (никаких киков и просадок Netty при входе).
 * - Умная фильтрация по миру/лимиту при авто-синхронизации на входе.
 */
public class LitematicaSyncService {
    public static final String CHANNEL = "minecavern:litematica_sync";
    private static final byte PACKET_UPSERT_CHUNK = 1;
    private static final byte PACKET_REMOVE = 2;
    private static final byte PACKET_LAYER_STATE = 3;
    private static final byte PACKET_PREVIEW_CHUNK = 4;

    private record CachedPackets(String signature, List<byte[]> packets, int totalBytes, long cachedAt) {}

    private final MineCavernProjectsPlugin plugin;
    private final Path schematicsDir;
    private final Map<String, CachedPackets> chunkCache = new ConcurrentHashMap<>();
    private final Map<UUID, Queue<byte[]>> outboundQueues = new ConcurrentHashMap<>();
    private volatile boolean pumpStarted = false;

    public LitematicaSyncService(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
        this.schematicsDir = plugin.getDataFolder().toPath().resolve("schematics");
        try {
            Files.createDirectories(schematicsDir);
        } catch (IOException e) {
            plugin.getLogger().warning("Не удалось создать папку schematics: " + e.getMessage());
        }
        startOutboundPump();
    }

    private void startOutboundPump() {
        if (pumpStarted) return;
        pumpStarted = true;
        plugin.getScheduler().runGlobalTimer(() -> {
            if (outboundQueues.isEmpty()) return;
            int maxPerTick = Math.max(1, plugin.getConfig().getInt("performance.max-chunks-per-tick-per-player", 2));
            Iterator<Map.Entry<UUID, Queue<byte[]>>> it = outboundQueues.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<UUID, Queue<byte[]>> entry = it.next();
                Player player = Bukkit.getPlayer(entry.getKey());
                if (player == null || !player.isOnline()) {
                    it.remove();
                    continue;
                }
                Queue<byte[]> q = entry.getValue();
                for (int i = 0; i < maxPerTick; i++) {
                    byte[] pkt = q.poll();
                    if (pkt == null) {
                        it.remove();
                        break;
                    }
                    player.sendPluginMessage(plugin, CHANNEL, pkt);
                }
            }
        }, 1L, 1L);
    }

    public void onPlayerQuit(UUID uuid) {
        outboundQueues.remove(uuid);
    }

    public void invalidateCache(String projectId) {
        if (projectId != null) chunkCache.remove(projectId.toLowerCase(Locale.ROOT));
    }

    public void clearCache() {
        chunkCache.clear();
    }

    public Path getSchematicsDir() { return schematicsDir; }

    public Path resolveSchematic(String fileName) {
        String safe = Path.of(fileName).getFileName().toString();
        return schematicsDir.resolve(safe);
    }

    public void syncAllActiveToPlayer(Player player) {
        if (plugin.getBedrockHook().isBedrockPlayer(player)) return;
        if (!player.getListeningPluginChannels().contains(CHANNEL)) return;

        boolean sameWorldOnly = plugin.getConfig().getBoolean("performance.sync-only-same-world", false);
        int maxAutoSync = Math.max(1, plugin.getConfig().getInt("performance.max-auto-sync-projects", 25));
        String playerWorld = player.getWorld().getName();

        List<BuildProject> eligible = new ArrayList<>();
        for (BuildProject project : plugin.getProjectManager().getProjects()) {
            if (project.getState() != ProjectState.ACTIVE || project.getLitematic() == null) continue;
            if (sameWorldOnly && !playerWorld.equalsIgnoreCase(project.getLitematic().getWorldName())) continue;
            eligible.add(project);
        }

        // Приоритет проектам, в которых игрок участвует или на которые подписан
        UUID uuid = player.getUniqueId();
        String name = player.getName();
        eligible.sort((a, b) -> {
            int pa = a.isMember(uuid, name) ? 0 : (a.getSubscribers().contains(uuid) ? 1 : 2);
            int pb = b.isMember(uuid, name) ? 0 : (b.getSubscribers().contains(uuid) ? 1 : 2);
            return Integer.compare(pa, pb);
        });

        int limit = Math.min(eligible.size(), maxAutoSync);
        for (int i = 0; i < limit; i++) {
            syncProjectToPlayer(player, eligible.get(i));
        }
    }

    public void broadcastProject(BuildProject project) {
        LitematicPlacementInfo info = project.getLitematic();
        if (info == null) return;
        invalidateCache(project.getId());

        List<Player> recipients = new ArrayList<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (plugin.getBedrockHook().isBedrockPlayer(player)) continue;
            if (player.getListeningPluginChannels().contains(CHANNEL)) recipients.add(player);
        }
        if (recipients.isEmpty()) return;

        // Читаем и кодируем чанки ОДИН раз асинхронно, затем ставим в очередь всем получателям!
        loadOrBuildCachedPacketsAsync(project, info, packets -> {
            for (Player recipient : recipients) {
                if (recipient.isOnline()) enqueuePackets(recipient.getUniqueId(), packets);
            }
        });
    }

    public void broadcastLayerState(BuildProject project) {
        LitematicPlacementInfo info = project.getLitematic();
        if (info == null) return;
        invalidateCache(project.getId()); // Обновляем кэш, чтобы новые игроки получили актуальный слой
        byte[] payload = encodeLayerState(project, info);
        if (payload == null) return;
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (plugin.getBedrockHook().isBedrockPlayer(player)) continue;
            if (player.getListeningPluginChannels().contains(CHANNEL)) {
                player.sendPluginMessage(plugin, CHANNEL, payload);
            }
        }
    }

    public void broadcastRemoval(String projectId) {
        invalidateCache(projectId);
        byte[] payload = encodeRemove(projectId);
        if (payload == null) return;
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.getListeningPluginChannels().contains(CHANNEL)) {
                player.sendPluginMessage(plugin, CHANNEL, payload);
            }
        }
    }

    /**
     * Отправляет предложенную версию .litematic ТОЛЬКО Главному строителю/помощнику
     * в режиме разблокированного предпросмотра через общую сглаженную очередь.
     */
    public void sendPreviewVersionToPlayer(Player player, BuildProject project, Path historyFile, int versionNum) {
        if (plugin.getBedrockHook().isBedrockPlayer(player)) return;
        if (!player.getListeningPluginChannels().contains(CHANNEL)) return;
        if (!Files.isRegularFile(historyFile)) return;

        var b = project.getBuildRegion();
        LitematicPlacementInfo info = project.getLitematic() != null
                ? project.getLitematic()
                : new LitematicPlacementInfo(historyFile.getFileName().toString(), b.getWorldName(), b.getMinX(), b.getMinY(), b.getMinZ(), "NONE", "NONE");

        int chunkSize = Math.max(4096, Math.min(28000, plugin.getConfig().getInt("settings.litematica-chunk-size", 28000)));
        UUID targetId = player.getUniqueId();
        plugin.getScheduler().runAsync(() -> {
            try {
                byte[] bytes = Files.readAllBytes(historyFile);
                int totalChunks = Math.max(1, (bytes.length + chunkSize - 1) / chunkSize);
                List<byte[]> packets = new ArrayList<>(totalChunks);
                for (int i = 0; i < totalChunks; i++) {
                    int offset = i * chunkSize;
                    int len = Math.min(chunkSize, bytes.length - offset);
                    byte[] packet = encodeChunkWithType(PACKET_PREVIEW_CHUNK, project.getId() + "_preview_v" + versionNum,
                            "ПРЕДПРОСМОТР v" + versionNum + " (" + project.getDisplayName() + ")", info, i, totalChunks, bytes, offset, len);
                    if (packet == null) return;
                    packets.add(packet);
                }
                enqueuePackets(targetId, packets);
            } catch (IOException ignored) {}
        });
    }

    public void syncProjectToPlayer(Player player, BuildProject project) {
        LitematicPlacementInfo info = project.getLitematic();
        if (info == null) return;
        if (plugin.getBedrockHook().isBedrockPlayer(player)) return;
        if (!player.getListeningPluginChannels().contains(CHANNEL)) return;

        UUID targetId = player.getUniqueId();
        loadOrBuildCachedPacketsAsync(project, info, packets -> enqueuePackets(targetId, packets));
    }

    private void enqueuePackets(UUID playerId, List<byte[]> packets) {
        if (packets == null || packets.isEmpty()) return;
        Queue<byte[]> q = outboundQueues.computeIfAbsent(playerId, k -> new ConcurrentLinkedQueue<>());
        q.addAll(packets);
    }

    private void loadOrBuildCachedPacketsAsync(BuildProject project, LitematicPlacementInfo info,
                                               java.util.function.Consumer<List<byte[]>> onReady) {
        String key = project.getId().toLowerCase(Locale.ROOT);
        String sig = buildSignature(project, info);
        CachedPackets cached = chunkCache.get(key);
        if (cached != null && cached.signature().equals(sig)) {
            onReady.accept(cached.packets());
            return;
        }

        Path file = resolveSchematic(info.getFileName());
        if (!Files.isRegularFile(file)) {
            plugin.getLogger().warning("Файл схемы не найден: " + file);
            return;
        }

        int chunkSize = Math.max(4096, Math.min(28000, plugin.getConfig().getInt("settings.litematica-chunk-size", 28000)));
        plugin.getScheduler().runAsync(() -> {
            try {
                byte[] bytes = Files.readAllBytes(file);
                int totalChunks = Math.max(1, (bytes.length + chunkSize - 1) / chunkSize);
                List<byte[]> packets = new ArrayList<>(totalChunks);
                int totalPktBytes = 0;
                for (int i = 0; i < totalChunks; i++) {
                    int offset = i * chunkSize;
                    int len = Math.min(chunkSize, bytes.length - offset);
                    byte[] packet = encodeChunk(project, info, i, totalChunks, bytes, offset, len);
                    if (packet == null) return;
                    packets.add(packet);
                    totalPktBytes += packet.length;
                }
                List<byte[]> immutable = Collections.unmodifiableList(packets);
                evictCacheIfNeeded(totalPktBytes);
                chunkCache.put(key, new CachedPackets(sig, immutable, totalPktBytes, System.currentTimeMillis()));
                onReady.accept(immutable);
            } catch (IOException e) {
                plugin.getLogger().warning("Ошибка чтения схемы " + file.getFileName() + ": " + e.getMessage());
            }
        });
    }

    private void evictCacheIfNeeded(int incomingBytes) {
        long maxBytes = Math.max(8L, plugin.getConfig().getLong("performance.schematic-cache-max-mb", 48L)) * 1024L * 1024L;
        long current = 0;
        for (CachedPackets cp : chunkCache.values()) current += cp.totalBytes();
        if (current + incomingBytes <= maxBytes) return;

        // Удаляем самые старые записи кэша, пока не освободится место
        List<Map.Entry<String, CachedPackets>> entries = new ArrayList<>(chunkCache.entrySet());
        entries.sort(Comparator.comparingLong(e -> e.getValue().cachedAt()));
        for (var e : entries) {
            chunkCache.remove(e.getKey());
            current -= e.getValue().totalBytes();
            if (current + incomingBytes <= maxBytes) break;
        }
    }

    private String buildSignature(BuildProject project, LitematicPlacementInfo info) {
        return project.getDisplayName() + "|" + info.getFileName() + "|" + info.getWorldName()
                + "|" + info.getOriginX() + "," + info.getOriginY() + "," + info.getOriginZ()
                + "|" + info.getRotation() + "|" + info.getMirror()
                + "|" + info.getLayerMode() + "|" + info.getLayerAxis()
                + "|" + info.getLayerSingle() + "|" + info.getLayerBelow() + "|" + info.getLayerAbove()
                + "|" + info.getLayerRangeMin() + "|" + info.getLayerRangeMax();
    }

    private byte[] encodeChunk(BuildProject project, LitematicPlacementInfo info,
                               int chunkIndex, int totalChunks, byte[] source, int offset, int len) {
        return encodeChunkWithType(PACKET_UPSERT_CHUNK, project.getId(), project.getDisplayName(), info, chunkIndex, totalChunks, source, offset, len);
    }

    private byte[] encodeChunkWithType(byte packetType, String pid, String displayName, LitematicPlacementInfo info,
                                       int chunkIndex, int totalChunks, byte[] source, int offset, int len) {
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream(len + 320);
             DataOutputStream out = new DataOutputStream(baos)) {
            out.writeByte(packetType);
            out.writeUTF(pid);
            out.writeUTF(displayName);
            out.writeUTF(info.getFileName());
            out.writeUTF(info.getWorldName());
            out.writeInt(info.getOriginX());
            out.writeInt(info.getOriginY());
            out.writeInt(info.getOriginZ());
            out.writeUTF(info.getRotation());
            out.writeUTF(info.getMirror());
            out.writeUTF(info.getLayerMode());
            out.writeUTF(info.getLayerAxis());
            out.writeInt(info.getLayerSingle());
            out.writeInt(info.getLayerBelow());
            out.writeInt(info.getLayerAbove());
            out.writeInt(info.getLayerRangeMin());
            out.writeInt(info.getLayerRangeMax());
            out.writeInt(chunkIndex);
            out.writeInt(totalChunks);
            out.writeInt(len);
            out.write(source, offset, len);
            return baos.toByteArray();
        } catch (IOException e) {
            return null;
        }
    }

    private byte[] encodeLayerState(BuildProject project, LitematicPlacementInfo info) {
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream(128);
             DataOutputStream out = new DataOutputStream(baos)) {
            out.writeByte(PACKET_LAYER_STATE);
            out.writeUTF(project.getId());
            out.writeUTF(project.getDisplayName());
            out.writeUTF(info.getLayerMode());
            out.writeUTF(info.getLayerAxis());
            out.writeInt(info.getLayerSingle());
            out.writeInt(info.getLayerBelow());
            out.writeInt(info.getLayerAbove());
            out.writeInt(info.getLayerRangeMin());
            out.writeInt(info.getLayerRangeMax());
            return baos.toByteArray();
        } catch (IOException e) {
            return null;
        }
    }

    private byte[] encodeRemove(String projectId) {
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream(64);
             DataOutputStream out = new DataOutputStream(baos)) {
            out.writeByte(PACKET_REMOVE);
            out.writeUTF(projectId);
            return baos.toByteArray();
        } catch (IOException e) {
            return null;
        }
    }
}
