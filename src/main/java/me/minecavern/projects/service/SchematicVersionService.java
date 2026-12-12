package me.minecavern.projects.service;

import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.model.BuildProject;
import me.minecavern.projects.model.LitematicPlacementInfo;
import me.minecavern.projects.model.SchematicVersion;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Версионирование и утверждение .litematic схем:
 * - Сохраняет копию каждой загруженной версии с SHA-256 хешем, автором и датой.
 * - Поддерживает утверждение (/mcp schematic approve) и откат (/mcp schematic rollback <v>).
 */
public class SchematicVersionService {
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private final MineCavernProjectsPlugin plugin;
    private final Path historyRoot;

    public SchematicVersionService(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
        this.historyRoot = plugin.getLitematicaSyncService().getSchematicsDir().resolve("history");
        try { Files.createDirectories(historyRoot); } catch (IOException ignored) {}
    }

    public SchematicVersion recordNewVersion(BuildProject project, byte[] litematicBytes, String uploaderName,
                                             Map<Material, Integer> parsedMaterials, boolean autoApprove) throws IOException {
        int nextVer = project.getSchematicHistory().stream().mapToInt(SchematicVersion::getVersion).max().orElse(0) + 1;
        Path projDir = historyRoot.resolve(project.getId());
        Files.createDirectories(projDir);
        String histFile = "v" + nextVer + ".litematic";
        Files.write(projDir.resolve(histFile), litematicBytes);

        int totalBlocks = parsedMaterials.values().stream().mapToInt(Integer::intValue).sum();
        SchematicVersion ver = new SchematicVersion(
                nextVer, histFile, sha256Hex(litematicBytes), uploaderName,
                LocalDateTime.now().format(FMT), parsedMaterials.size(), totalBlocks, autoApprove
        );
        project.getSchematicHistory().add(ver);
        return ver;
    }

    public boolean approveLatestPending(BuildProject project, Player approver) {
        SchematicVersion pending = project.getSchematicHistory().stream()
                .filter(v -> !v.isApproved())
                .max(Comparator.comparingInt(SchematicVersion::getVersion))
                .orElse(null);
        if (pending == null) return false;

        Path histFile = historyRoot.resolve(project.getId()).resolve(pending.getHistoryFileName());
        if (!Files.isRegularFile(histFile)) return false;

        try {
            byte[] bytes = Files.readAllBytes(histFile);
            String activeFile = project.getId().replaceAll("[^a-zA-Z0-9_-]", "") + ".litematic";
            Files.write(plugin.getLitematicaSyncService().resolveSchematic(activeFile), bytes);
            Map<Material, Integer> mats = LitematicParser.parseMaterialCounts(histFile);

            pending.setApproved(true);
            project.replaceVanillaRequirements(mats);
            plugin.getProjectManager().saveAll();
            plugin.getProjectManager().scanProject(project);
            plugin.getLitematicaSyncService().broadcastProject(project);
            if (plugin.getSmartBuildService() != null) plugin.getSmartBuildService().loadGridAsync(project);
            approver.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Версия v" + pending.getVersion() + " (SHA: " + pending.getShortHash()
                    + ") утверждена и разослана игрокам!");
            return true;
        } catch (Exception e) {
            approver.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Ошибка утверждения версии: " + e.getMessage());
            return false;
        }
    }

    public boolean sendPreviewToReviewer(BuildProject project, int version, Player reviewer) {
        SchematicVersion target = project.getSchematicHistory().stream()
                .filter(v -> v.getVersion() == version).findFirst().orElse(null);
        if (target == null) return false;
        Path histFile = historyRoot.resolve(project.getId()).resolve(target.getHistoryFileName());
        if (!Files.isRegularFile(histFile)) return false;
        plugin.getLitematicaSyncService().sendPreviewVersionToPlayer(reviewer, project, histFile, version);
        reviewer.sendMessage(me.minecavern.projects.util.BobTheme.ROSE + "[Предпросмотр] Версия v" + version + " от " + target.getUploadedBy()
                + " отправлена вам в Litematica (РАЗБЛОКИРОВАНА — можно двигать и крутить для оценки!).");
        return true;
    }

    public boolean rollbackToVersion(BuildProject project, int version, Player actor) {
        SchematicVersion target = project.getSchematicHistory().stream()
                .filter(v -> v.getVersion() == version)
                .findFirst().orElse(null);
        if (target == null) return false;

        Path histFile = historyRoot.resolve(project.getId()).resolve(target.getHistoryFileName());
        if (!Files.isRegularFile(histFile)) return false;

        try {
            byte[] bytes = Files.readAllBytes(histFile);
            String activeFile = project.getId().replaceAll("[^a-zA-Z0-9_-]", "") + ".litematic";
            Files.write(plugin.getLitematicaSyncService().resolveSchematic(activeFile), bytes);
            Map<Material, Integer> mats = LitematicParser.parseMaterialCounts(histFile);

            target.setApproved(true);
            project.replaceVanillaRequirements(mats);
            if (project.getLitematic() == null) {
                var b = project.getBuildRegion();
                project.setLitematic(new LitematicPlacementInfo(activeFile, b.getWorldName(), b.getMinX(), b.getMinY(), b.getMinZ(), "NONE", "NONE"));
            }
            plugin.getProjectManager().saveAll();
            plugin.getProjectManager().scanProject(project);
            plugin.getLitematicaSyncService().broadcastProject(project);
            if (plugin.getSmartBuildService() != null) plugin.getSmartBuildService().loadGridAsync(project);
            actor.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Проект '" + project.getId() + "' откачен на версию схемы v" + version
                    + " (SHA: " + target.getShortHash() + ")!");
            return true;
        } catch (Exception e) {
            actor.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Ошибка отката схемы: " + e.getMessage());
            return false;
        }
    }

    private String sha256Hex(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(data);
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return "unknown";
        }
    }
}
