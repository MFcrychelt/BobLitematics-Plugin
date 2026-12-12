package me.minecavern.projects.service;

import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.model.BoundingBox3D;
import me.minecavern.projects.model.BuildProject;
import me.minecavern.projects.model.StorageAnchor;
import me.minecavern.projects.model.StorageCategory;
import me.minecavern.projects.model.StorageRegistry;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Barrel;
import org.bukkit.block.Chest;
import org.bukkit.entity.Player;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Персональный режим отладки склада под Paper / Folia:
 * - 16-цветная детерминированная палитра по названию категории
 * - END_ROD на якорных контейнерах, красная DUST + SMOKE на конфликтных блоках, серая DUST на непривязанных
 * - Отсечение по радиусу (настраивается ползунком 8..48) и лимит 250 точек/проход
 * - Инспектор взгляда в ActionBar с приоритетом выше обычного Zone HUD
 * - Автовыключение через 5 минут, при удалении >64 блоков, смене мира или выходе
 */
public class StorageDebugVisualizer {
    private static final Color[] PALETTE = {
            Color.fromRGB(0x2ECC71), Color.fromRGB(0x3498DB), Color.fromRGB(0xF1C40F), Color.fromRGB(0xE67E22),
            Color.fromRGB(0x9B59B6), Color.fromRGB(0x1ABC9C), Color.fromRGB(0xFF6B81), Color.fromRGB(0x00D2D3),
            Color.fromRGB(0xA3CB38), Color.fromRGB(0x1289A7), Color.fromRGB(0xFDA7DF), Color.fromRGB(0xFFC312),
            Color.fromRGB(0x5758BB), Color.fromRGB(0x7BED9F), Color.fromRGB(0x70A1FF), Color.fromRGB(0xECCC68)
    };

    private record DebugSession(String projectId, long expiresAt) {}

    private final MineCavernProjectsPlugin plugin;
    private final Map<UUID, DebugSession> activeSessions = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> playerRadius = new ConcurrentHashMap<>();

    public StorageDebugVisualizer(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        plugin.getScheduler().runGlobalTimer(this::tickAll, 10L, 10L);
    }

    public boolean isDebugging(UUID playerId) {
        DebugSession s = activeSessions.get(playerId);
        return s != null && System.currentTimeMillis() < s.expiresAt();
    }

    public int getPlayerRadius(UUID playerId) {
        return playerRadius.getOrDefault(playerId, plugin.getConfig().getInt("smart-storage.debug-default-radius", 28));
    }

    public void setPlayerRadius(UUID playerId, int radius) {
        playerRadius.put(playerId, Math.max(8, Math.min(48, radius)));
    }

    public boolean toggle(Player player, BuildProject project) {
        UUID id = player.getUniqueId();
        DebugSession cur = activeSessions.get(id);
        if (cur != null && cur.projectId().equalsIgnoreCase(project.getId()) && System.currentTimeMillis() < cur.expiresAt()) {
            activeSessions.remove(id);
            player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SLATE + "Режим отладки склада выключен.");
            return false;
        }
        activeSessions.put(id, new DebugSession(project.getId(), System.currentTimeMillis() + 300_000L));
        player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAGE + "Режим отладки склада «" + project.getDisplayName()
                + "» включён (5 мин, радиус " + getPlayerRadius(id) + " бл.). Смотрите на сундуки для инспектора.");
        return true;
    }

    public void onPlayerQuit(UUID id) {
        activeSessions.remove(id);
    }

    private void tickAll() {
        if (activeSessions.isEmpty()) return;
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<UUID, DebugSession>> it = activeSessions.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            UUID uuid = entry.getKey();
            DebugSession sess = entry.getValue();
            Player player = Bukkit.getPlayer(uuid);
            if (player == null || !player.isOnline() || now >= sess.expiresAt()) {
                it.remove();
                continue;
            }
            BuildProject project = plugin.getProjectManager().getProject(sess.projectId());
            if (project == null) {
                it.remove();
                continue;
            }
            BoundingBox3D sr = project.getStorageRegion();
            if (sr == null || !player.getWorld().getName().equalsIgnoreCase(sr.getWorldName())) {
                it.remove();
                player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SLATE + "Отладка склада отключена (смена мира).");
                continue;
            }
            Location pLoc = player.getLocation();
            double dx = pLoc.getX() - sr.getCenterX();
            double dz = pLoc.getZ() - sr.getCenterZ();
            double maxDist = Math.max(64.0, Math.hypot(sr.getMaxX() - sr.getMinX(), sr.getMaxZ() - sr.getMinZ()) + 64.0);
            if (dx * dx + dz * dz > maxDist * maxDist) {
                it.remove();
                player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SLATE + "Отладка склада отключена (вы отошли далеко от склада).");
                continue;
            }
            plugin.getScheduler().runForEntityDelayed(player, () -> {
                if (player.isOnline()) renderForPlayer(player, project);
            }, 1L);
        }
    }

    private void renderForPlayer(Player player, BuildProject project) {
        StorageRegistry reg = project.getStorageRegistry();
        Location pLoc = player.getLocation();
        int rad = getPlayerRadius(player.getUniqueId());
        double radSq = (double) rad * rad;
        String wName = player.getWorld().getName();

        record Point(double distSq, double x, double y, double z, int type, Color color) {}
        List<Point> points = new ArrayList<>();

        // 1. Привязанные контейнеры и якоря
        for (StorageAnchor anchor : reg.getAnchors().values()) {
            if (!anchor.getWorldName().equalsIgnoreCase(wName)) continue;
            StorageCategory cat = reg.getCategories().get(anchor.getCategoryId());
            Color c = colorForGroup(cat != null ? cat.getDisplayName() : anchor.getCategoryId());

            for (String ck : anchor.getBoundCoords()) {
                int[] xyz = parseCoords(ck);
                if (xyz == null) continue;
                double px = xyz[0] + 0.5, py = xyz[1] + 1.15, pz = xyz[2] + 0.5;
                double dSq = pLoc.distanceSquared(new Location(player.getWorld(), px, py, pz));
                if (dSq > radSq) continue;
                boolean isAnchor = (xyz[0] == anchor.getAnchorX() && xyz[1] == anchor.getAnchorY() && xyz[2] == anchor.getAnchorZ());
                points.add(new Point(dSq, px, py, pz, isAnchor ? 1 : 0, c));
            }
        }

        // 2. Конфликтные блоки
        for (String ck : reg.getConflictBlocks()) {
            if (!ck.startsWith(wName.toLowerCase(Locale.ROOT) + ":")) continue;
            int[] xyz = parseCoords(ck);
            if (xyz == null) continue;
            double px = xyz[0] + 0.5, py = xyz[1] + 1.2, pz = xyz[2] + 0.5;
            double dSq = pLoc.distanceSquared(new Location(player.getWorld(), px, py, pz));
            if (dSq <= radSq) {
                points.add(new Point(dSq, px, py, pz, 2, Color.RED));
            }
        }

        // Сортируем по близости и ограничиваем 250 точками (защита FPS)
        points.sort(Comparator.comparingDouble(Point::distSq));
        int limit = Math.min(points.size(), 250);
        for (int i = 0; i < limit; i++) {
            Point pt = points.get(i);
            if (pt.type == 1) {
                player.spawnParticle(Particle.END_ROD, pt.x, pt.y + 0.1, pt.z, 1, 0, 0, 0, 0);
                player.spawnParticle(Particle.DUST, pt.x, pt.y, pt.z, 2, 0.08, 0.05, 0.08, 0, new Particle.DustOptions(pt.color, 1.3f));
            } else if (pt.type == 2) {
                player.spawnParticle(Particle.DUST, pt.x, pt.y, pt.z, 3, 0.12, 0.1, 0.12, 0, new Particle.DustOptions(Color.RED, 1.7f));
                player.spawnParticle(Particle.SMOKE, pt.x, pt.y + 0.1, pt.z, 1, 0.05, 0.05, 0.05, 0.01);
            } else {
                player.spawnParticle(Particle.DUST, pt.x, pt.y, pt.z, 1, 0.05, 0.03, 0.05, 0, new Particle.DustOptions(pt.color, 1.1f));
            }
        }

        // 3. Инспектор взгляда в ActionBar (приоритет выше Zone HUD)
        Block target = player.getTargetBlockExact(6);
        if (target != null) {
            BlockState st = target.getState();
            if (st instanceof Chest || st instanceof Barrel) {
                String ck = StorageRegistry.coordKey(target);
                String msg;
                if (reg.getConflictBlocks().contains(ck)) {
                    msg = "§cКОНФЛИКТ: §7стык разных рядов §8(не сканируется — оставьте зазор или повесьте [bob])";
                } else {
                    StorageAnchor a = reg.getAnchorAt(target);
                    if (a != null) {
                        StorageCategory cat = reg.getCategories().get(a.getCategoryId());
                        String gName = cat != null ? cat.getDisplayName() : a.getCategoryId();
                        msg = "§aГруппа: §f" + gName + " §8| §7Ряд: §f" + a.getBoundCoords().size() + " шт. §8| §7Якорь: §f"
                                + a.getAnchorX() + ", " + a.getAnchorY() + ", " + a.getAnchorZ();
                    } else {
                        msg = "§7Свободный контейнер §8(не привязан к складу — ПКМ жезлом или табличка [bob])";
                    }
                }
                player.spigot().sendMessage(ChatMessageType.ACTION_BAR, TextComponent.fromLegacyText(msg));
            }
        }
    }

    public static Color colorForGroup(String groupName) {
        if (groupName == null) return PALETTE[0];
        return PALETTE[Math.floorMod(groupName.toLowerCase(Locale.ROOT).hashCode(), PALETTE.length)];
    }

    public static int[] parseCoords(String coordKey) {
        if (coordKey == null) return null;
        String[] parts = coordKey.split(":");
        if (parts.length != 4) return null;
        try {
            return new int[]{Integer.parseInt(parts[1]), Integer.parseInt(parts[2]), Integer.parseInt(parts[3])};
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
