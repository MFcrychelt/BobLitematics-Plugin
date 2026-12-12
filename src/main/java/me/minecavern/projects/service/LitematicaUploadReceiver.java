package me.minecavern.projects.service;

import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.api.event.ProjectBlueprintUploadEvent;
import me.minecavern.projects.model.BuildProject;
import me.minecavern.projects.model.LitematicPlacementInfo;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.plugin.messaging.PluginMessageListener;
import org.jetbrains.annotations.NotNull;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;

/**
 * Безопасный C2S-приёмник канала minecavern:litematica_upload:
 *  actionType = 1 (UPLOAD_CHUNK)     — загрузка .litematic + координат + текущего режима слоёв
 *  actionType = 2 (SYNC_LAYER_STATE) — мгновенная синхронизация слоёв на весь сервер без пересылки файла!
 */
public class LitematicaUploadReceiver implements PluginMessageListener {
    public static final String UPLOAD_CHANNEL = "minecavern:litematica_upload";
    private static final byte ACTION_UPLOAD_CHUNK = 1;
    private static final byte ACTION_SYNC_LAYER_STATE = 2;

    private final MineCavernProjectsPlugin plugin;
    private final Map<UUID, UploadSession> sessions = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastUploadTime = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastLayerSyncTime = new ConcurrentHashMap<>();
    private static final int MAX_ACTIVE_UPLOAD_SESSIONS = 32;
    private static final int MAX_PENDING_PROPOSALS_PER_PROJECT = 10;
    private final Semaphore parseSemaphore;

    public LitematicaUploadReceiver(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
        int maxConcurrent = Math.max(1, plugin.getConfig().getInt("performance.max-concurrent-schematic-parses", 2));
        this.parseSemaphore = new Semaphore(maxConcurrent);
        // Очистка зависших/оборванных сессий загрузки каждые 60 сек (защита от утечки памяти)
        plugin.getScheduler().runGlobalTimer(() -> {
            long cutoff = System.currentTimeMillis() - 60_000L;
            sessions.entrySet().removeIf(e -> e.getValue().lastActivityAt < cutoff);
        }, 1200L, 1200L);
    }

    public void onPlayerQuit(UUID playerId) {
        sessions.remove(playerId);
    }

    @Override
    public void onPluginMessageReceived(@NotNull String channel, @NotNull Player player, byte @NotNull [] message) {
        if (!channel.equals(UPLOAD_CHANNEL) || message.length == 0 || message.length > 40_000) return;
        if (!plugin.getConfig().getBoolean("litematica-upload.enabled", true)) {
            player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "Загрузка схем с клиента отключена на сервере.");
            return;
        }

        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(message))) {
            byte actionType = in.readByte();
            if (actionType == ACTION_SYNC_LAYER_STATE) {
                handleLayerStateSync(player, in);
                return;
            }
            if (actionType == ACTION_UPLOAD_CHUNK) {
                handleUploadChunk(player, in);
            }
        } catch (IOException e) {
            sessions.remove(player.getUniqueId());
            plugin.getLogger().warning("Некорректный пакет minecavern:litematica_upload от " + player.getName() + ": " + e.getMessage());
        }
    }

    private void handleLayerStateSync(Player player, DataInputStream in) throws IOException {
        long now = System.currentTimeMillis();
        if (now - lastLayerSyncTime.getOrDefault(player.getUniqueId(), 0L) < 1500L) {
            return;
        }
        lastLayerSyncTime.put(player.getUniqueId(), now);
        String projectId = in.readUTF().toLowerCase(Locale.ROOT);
        if (!projectId.matches("^[a-z0-9_-]{1,32}$")) return;
        String layerMode = sanitizeEnum(in.readUTF(), Set.of("ALL", "SINGLE_LAYER", "ALL_BELOW", "ALL_ABOVE", "LAYER_RANGE"), "ALL");
        String layerAxis = sanitizeEnum(in.readUTF(), Set.of("X", "Y", "Z"), "Y");
        int single = in.readInt();
        int below = in.readInt();
        int above = in.readInt();
        int rangeMin = in.readInt();
        int rangeMax = in.readInt();

        BuildProject project = plugin.getProjectManager().getProject(projectId);
        if (project == null || project.getLitematic() == null) {
            player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "Проект '" + projectId + "' не найден или к нему ещё не привязана схема.");
            return;
        }
        if (!project.canManage(player) && !player.hasPermission("boblitematics.upload")) {
            player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "У вас нет прав менять слои этого проекта.");
            return;
        }

        project.getLitematic().setLayerState(layerMode, layerAxis, single, below, above, rangeMin, rangeMax);
        plugin.getProjectManager().saveAll();
        plugin.getLitematicaSyncService().broadcastLayerState(project);

        Bukkit.broadcastMessage(me.minecavern.projects.util.BobTheme.ROSE + "[Litematica] " + me.minecavern.projects.util.BobTheme.IVORY + player.getName()
                + me.minecavern.projects.util.BobTheme.SLATE + " синхронизировал слои для «" + project.getDisplayName() + "»: "
                + me.minecavern.projects.util.BobTheme.SAGE + layerMode + me.minecavern.projects.util.BobTheme.SLATE + " (Y/слой=" + single + ", до=" + below + ").");
    }

    private void handleUploadChunk(Player player, DataInputStream in) throws IOException {
        if (!player.hasPermission("boblitematics.propose") && !player.hasPermission("boblitematics.upload") && !player.hasPermission("boblitematics.admin") && !player.hasPermission("boblitematics.upload")) {
            player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "У вас нет права boblitematics.upload для загрузки схем.");
            return;
        }

        int maxBytes = plugin.getConfig().getInt("litematica-upload.max-upload-bytes", 2_097_152);
        int maxDecompressed = plugin.getConfig().getInt("litematica-upload.max-decompressed-bytes", 16_777_216);
        int maxChunks = plugin.getConfig().getInt("litematica-upload.max-chunks", 100);
        long cooldownMs = plugin.getConfig().getLong("litematica-upload.cooldown-seconds", 30L) * 1000L;

        String projectId = in.readUTF().toLowerCase(Locale.ROOT);
        if (!projectId.matches("^[a-z0-9_-]{1,32}$")) {
            sessions.remove(player.getUniqueId());
            return;
        }
        String worldName = in.readUTF();
        if (worldName.length() > 64 || Bukkit.getWorld(worldName) == null) {
            worldName = player.getWorld().getName();
        }
        int ox = Math.max(-30_000_000, Math.min(30_000_000, in.readInt()));
        int oy = Math.max(-2048, Math.min(2048, in.readInt()));
        int oz = Math.max(-30_000_000, Math.min(30_000_000, in.readInt()));
        String rotation = sanitizeEnum(in.readUTF(), Set.of("NONE", "CLOCKWISE_90", "CLOCKWISE_180", "COUNTERCLOCKWISE_90"), "NONE");
        String mirror = sanitizeEnum(in.readUTF(), Set.of("NONE", "LEFT_RIGHT", "FRONT_BACK"), "NONE");
        String layerMode = sanitizeEnum(in.readUTF(), Set.of("ALL", "SINGLE_LAYER", "ALL_BELOW", "ALL_ABOVE", "LAYER_RANGE"), "ALL");
        String layerAxis = sanitizeEnum(in.readUTF(), Set.of("X", "Y", "Z"), "Y");
        int single = in.readInt(), below = in.readInt(), above = in.readInt(), rangeMin = in.readInt(), rangeMax = in.readInt();
        boolean autoScan = in.readBoolean();
        int chunkIndex = in.readInt(), totalChunks = in.readInt(), chunkLen = in.readInt();

        if (totalChunks < 1 || totalChunks > maxChunks || chunkIndex < 0 || chunkIndex >= totalChunks || chunkLen < 0 || chunkLen > 32000) {
            sessions.remove(player.getUniqueId());
            player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "Отклонено: превышен лимит чанков или размера пакета.");
            return;
        }

        if (chunkIndex == 0) {
            long now = System.currentTimeMillis();
            long prev = lastUploadTime.getOrDefault(player.getUniqueId(), 0L);
            if (now - prev < cooldownMs) {
                long left = Math.max(1, (cooldownMs - (now - prev)) / 1000L);
                player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAND + "Подождите " + left + " сек. перед следующей загрузкой.");
                return;
            }
            if (!sessions.containsKey(player.getUniqueId()) && sessions.size() >= MAX_ACTIVE_UPLOAD_SESSIONS) {
                player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAND + "Слишком много одновременных загрузок на сервере. Повторите через пару секунд.");
                return;
            }
            sessions.put(player.getUniqueId(), new UploadSession(
                    projectId, worldName, ox, oy, oz, rotation, mirror,
                    layerMode, layerAxis, single, below, above, rangeMin, rangeMax, autoScan, totalChunks));
        }

        UploadSession session = sessions.get(player.getUniqueId());
        if (session == null || !session.projectId.equals(projectId)) return;

        byte[] data = new byte[chunkLen];
        in.readFully(data);
        session.putChunk(chunkIndex, data);

        if (session.totalBytes > maxBytes) {
            sessions.remove(player.getUniqueId());
            player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "Отклонено: размер схемы превышает лимит (" + (maxBytes / 1024) + " КБ).");
            return;
        }

        if (session.isComplete()) {
            sessions.remove(player.getUniqueId());
            lastUploadTime.put(player.getUniqueId(), System.currentTimeMillis());
            processCompleteUpload(player, session, session.assemble(), maxDecompressed);
        }
    }

    private void processCompleteUpload(Player player, UploadSession s, byte[] fullBytes, int maxDecompressed) {
        BuildProject project = plugin.getProjectManager().getProject(s.projectId);
        if (project == null) {
            player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "Проект '" + s.projectId + "' не найден. Сначала создайте зону через /bob create.");
            return;
        }
        if (!project.canApproveSchematic(player)) {
            if (project.isGuildOnly() && !plugin.getTownGuildHook().isPlayerInLinkedGuild(player, project.getLinkedSettlement())) {
                player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "Предлагать схемы в гильдейский проект могут только участники этой гильдии.");
                return;
            }
            long pendingCount = project.getSchematicHistory().stream().filter(v -> !v.isApproved()).count();
            if (pendingCount >= MAX_PENDING_PROPOSALS_PER_PROJECT) {
                player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAND + "В этом проекте уже слишком много неподтверждённых версий (" + pendingCount + "). Дождитесь проверки Главным строителем.");
                return;
            }
        }

        plugin.getScheduler().runAsync(() -> {
            boolean acquired = false;
            try {
                if (!parseSemaphore.tryAcquire(15, java.util.concurrent.TimeUnit.SECONDS)) {
                    plugin.getScheduler().runGlobal(() ->
                            player.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "[Bob Litematics] Сервер сейчас обрабатывает другие схемы. Повторите загрузку через пару секунд."));
                    return;
                }
                acquired = true;
                Map<Material, Integer> parsedMaterials = LitematicParser.validateAndParse(fullBytes, maxDecompressed);
                boolean autoApprove = project.canApproveSchematic(player);
                me.minecavern.projects.model.SchematicVersion ver = plugin.getSchematicVersionService()
                        .recordNewVersion(project, fullBytes, player.getName(), parsedMaterials, autoApprove);
                String safeName = s.projectId.replaceAll("[^a-zA-Z0-9_-]", "") + ".litematic";
                if (autoApprove) {
                    Files.write(plugin.getLitematicaSyncService().resolveSchematic(safeName), fullBytes);
                }

                plugin.getScheduler().runGlobal(() -> {
                    ProjectBlueprintUploadEvent uploadEv = new ProjectBlueprintUploadEvent(project, player, parsedMaterials.size());
                    Bukkit.getPluginManager().callEvent(uploadEv);
                    if (uploadEv.isCancelled()) return;
                    if (!autoApprove) {
                        plugin.getProjectManager().saveAll();
                        player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAND + "Схема сохранена как v" + ver.getVersion()
                                + " (SHA: " + ver.getShortHash() + ") и ожидает утверждения архитектором: /bob schematic approve " + project.getId());
                        return;
                    }

                    LitematicPlacementInfo info = new LitematicPlacementInfo(
                            safeName, s.worldName, s.ox, s.oy, s.oz, s.rotation, s.mirror);
                    info.setLayerState(s.layerMode, s.layerAxis, s.single, s.below, s.above, s.rangeMin, s.rangeMax);
                    project.setLitematic(info);

                    if (s.autoScan && !parsedMaterials.isEmpty()) {
                        project.replaceVanillaRequirements(parsedMaterials);
                    }
                    plugin.getProjectManager().saveAll();
                    plugin.getProjectManager().scanProject(project);
                    plugin.getLitematicaSyncService().broadcastProject(project);
                    plugin.getDiscordWebhookService().notifyBlueprintUpdated(project, player.getName(), parsedMaterials.size());
                    plugin.getWebMapService().refreshAllMaps();

                    player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "Схема '" + project.getDisplayName()
                            + "' загружена (" + s.ox + ", " + s.oy + ", " + s.oz + ", слои: " + s.layerMode
                            + ") и разослана всем игрокам!");
                });
            } catch (Exception e) {
                plugin.getScheduler().runGlobal(() ->
                        player.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "[Bob Litematics] Файл отклонён проверкой безопасности: " + e.getMessage()));
            } finally {
                if (acquired) parseSemaphore.release();
            }
        });
    }

    private String sanitizeEnum(String val, Set<String> allowed, String fallback) {
        String up = val != null ? val.toUpperCase(Locale.ROOT) : fallback;
        return allowed.contains(up) ? up : fallback;
    }

    private static class UploadSession {
        final String projectId, worldName, rotation, mirror, layerMode, layerAxis;
        final int ox, oy, oz, single, below, above, rangeMin, rangeMax, totalChunks;
        final boolean autoScan;
        final byte[][] chunks;
        int received = 0, totalBytes = 0;
        volatile long lastActivityAt = System.currentTimeMillis();

        UploadSession(String projectId, String worldName, int ox, int oy, int oz,
                      String rotation, String mirror, String layerMode, String layerAxis,
                      int single, int below, int above, int rangeMin, int rangeMax,
                      boolean autoScan, int totalChunks) {
            this.projectId = projectId; this.worldName = worldName;
            this.ox = ox; this.oy = oy; this.oz = oz;
            this.rotation = rotation; this.mirror = mirror;
            this.layerMode = layerMode; this.layerAxis = layerAxis;
            this.single = single; this.below = below; this.above = above;
            this.rangeMin = rangeMin; this.rangeMax = rangeMax;
            this.autoScan = autoScan; this.totalChunks = totalChunks;
            this.chunks = new byte[totalChunks][];
        }

        void putChunk(int idx, byte[] data) {
            this.lastActivityAt = System.currentTimeMillis();
            if (chunks[idx] == null) { received++; totalBytes += data.length; }
            chunks[idx] = data;
        }
        boolean isComplete() { return received >= totalChunks; }
        byte[] assemble() throws IOException {
            ByteArrayOutputStream out = new ByteArrayOutputStream(totalBytes);
            for (byte[] c : chunks) if (c != null) out.write(c);
            return out.toByteArray();
        }
    }
}
