package me.minecavern.projects.service;

import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.model.*;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Система квестов, привязанная к каждому Главному Строителю (владельцу):
 * 1) Квесты на материалы: главный строитель задаёт приоритеты (NORMAL x1, HIGH x2, URGENT x3),
 *    игроки приносят ресурсы в сундуки склада → получают очки квестов именно этого строителя
 *    (при изъятии обратно очки списываются — защита от абьюза!).
 * 2) Квесты на прогресс по времени (например, 16:00–20:00 построить +25% схемы):
 *    по завершении топ строителей спринта получает пул очков квестов этого главного строителя.
 */
public class BuilderQuestService {
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");
    private final MineCavernProjectsPlugin plugin;
    private final File storageFile;

    // ownerLower -> (playerLower -> QuestPointsEntry)
    private final Map<String, Map<String, QuestPointsEntry>> ownerLeaderboards = new ConcurrentHashMap<>();
    // projectId -> active or scheduled ProgressSprintQuest
    private final Map<String, ProgressSprintQuest> sprintQuests = new ConcurrentHashMap<>();

    public BuilderQuestService(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
        this.storageFile = new File(plugin.getDataFolder(), "builder_quests.yml");
    }

    public void start() {
        loadAll();
        plugin.getScheduler().runGlobalTimer(this::tickSprintQuests, 40L, 40L);
    }

    /**
     * Начисление/списание очков за принос/изъятие материалов в контейнерах склада проекта.
     */
    public void awardMaterialContribution(BuildProject project, Player player, String itemKey, int deltaItems) {
        if (deltaItems == 0) return;
        MaterialPriority prio = project.getMaterialPriority(itemKey);
        // 1 очко за каждые 4 предмета (минимум 1 при сдаче, умножается на приоритет)
        int rawPoints = (int) Math.round((deltaItems / 4.0) * prio.getMultiplier());
        if (rawPoints == 0) rawPoints = deltaItems > 0 ? prio.getMultiplier() : -prio.getMultiplier();

        String ownerKey = project.getOwnerName().toLowerCase(Locale.ROOT);
        Map<String, QuestPointsEntry> board = ownerLeaderboards.computeIfAbsent(ownerKey, k -> new ConcurrentHashMap<>());
        QuestPointsEntry entry = board.computeIfAbsent(player.getName().toLowerCase(Locale.ROOT),
                k -> new QuestPointsEntry(player.getName(), 0, 0));
        entry.addMaterialPoints(rawPoints);

        if (rawPoints > 0) {
            String matName = plugin.getCustomItemService().prettyName(itemKey);
            player.sendMessage(me.minecavern.projects.util.BobTheme.COPPER + "[Квест-очки " + project.getOwnerName() + "] "
                    + me.minecavern.projects.util.BobTheme.EMERALD + "+" + rawPoints + " очков " + me.minecavern.projects.util.BobTheme.SLATE + "за " + matName
                    + " (" + prio.getDisplay() + me.minecavern.projects.util.BobTheme.SLATE + ")");
        }
        saveAll();
    }

    /**
     * Бонусные очки за установку/снятие кастомных блоков из катализаторов.
     * Идут в тот же рейтинг владельца проекта, что и очки за материалы.
     */
    public void awardCustomBlockBonus(BuildProject project, Player player, String itemKey, int deltaBlocks) {
        if (project == null || player == null || itemKey == null || deltaBlocks == 0) return;
        if (!plugin.getConfig().getBoolean("custom-block-bonuses.enabled", true)) return;

        int pointsPerBlock = plugin.getConfig().getInt("custom-block-bonuses.points-per-block", 1);
        var overrides = plugin.getConfig().getConfigurationSection("custom-block-bonuses.blocks");
        if (overrides != null && overrides.isSet(itemKey)) {
            pointsPerBlock = overrides.getInt(itemKey, pointsPerBlock);
        }
        int points = pointsPerBlock * deltaBlocks;
        if (points == 0) return;

        String ownerKey = project.getOwnerName().toLowerCase(Locale.ROOT);
        Map<String, QuestPointsEntry> board = ownerLeaderboards.computeIfAbsent(ownerKey, k -> new ConcurrentHashMap<>());
        QuestPointsEntry entry = board.computeIfAbsent(player.getName().toLowerCase(Locale.ROOT),
                k -> new QuestPointsEntry(player.getName(), 0, 0));
        entry.addMaterialPoints(points);

        if (points > 0 && plugin.getConfig().getBoolean("custom-block-bonuses.notify", false)) {
            player.sendMessage(me.minecavern.projects.util.BobTheme.COPPER + "[Бонус стройки] "
                    + me.minecavern.projects.util.BobTheme.EMERALD + "+" + points + " очков "
                    + me.minecavern.projects.util.BobTheme.SLATE + "за " + plugin.getCustomItemService().prettyName(itemKey));
        }
        saveAll();
    }

    public void scheduleProgressSprint(BuildProject project, LocalTime start, LocalTime end, double targetDeltaPercent, int pointsPool) {
        ProgressSprintQuest q = new ProgressSprintQuest(
                project.getId(), project.getOwnerName(), start, end, targetDeltaPercent, pointsPool);
        sprintQuests.put(project.getId(), q);
        Bukkit.broadcastMessage(me.minecavern.projects.util.BobTheme.COPPER + "⏱ [Квест на прогресс] " + me.minecavern.projects.util.BobTheme.IVORY + project.getOwnerName()
                + me.minecavern.projects.util.BobTheme.SAND + " объявил спринт на «" + project.getDisplayName() + "»! "
                + me.minecavern.projects.util.BobTheme.SAGE + start.format(TIME_FMT) + "–" + end.format(TIME_FMT)
                + me.minecavern.projects.util.BobTheme.SLATE + " | Цель: " + me.minecavern.projects.util.BobTheme.EMERALD + "+" + String.format(Locale.US, "%.0f%%", targetDeltaPercent)
                + me.minecavern.projects.util.BobTheme.SLATE + " | Фонд: " + me.minecavern.projects.util.BobTheme.COPPER + pointsPool + " очков");
        tickSprintQuests();
    }

    public boolean stopProgressSprint(String projectId) {
        return sprintQuests.remove(projectId.toLowerCase(Locale.ROOT)) != null;
    }

    public ProgressSprintQuest getSprintQuest(String projectId) {
        return sprintQuests.get(projectId.toLowerCase(Locale.ROOT));
    }

    public void recordSprintBlock(String projectId, String playerName, int delta) {
        ProgressSprintQuest q = sprintQuests.get(projectId.toLowerCase(Locale.ROOT));
        if (q != null && q.isStarted() && !q.isFinished()) {
            q.recordBlock(playerName, delta);
        }
    }

    private void tickSprintQuests() {
        if (sprintQuests.isEmpty()) return;
        LocalTime now = LocalTime.now();

        for (String pid : new ArrayList<>(sprintQuests.keySet())) {
            ProgressSprintQuest q = sprintQuests.get(pid);
            BuildProject project = plugin.getProjectManager().getProject(pid);
            if (q == null || project == null) {
                sprintQuests.remove(pid);
                continue;
            }

            if (!q.isStarted() && q.isWithinWindow(now)) {
                q.markStarted(project.getBuiltPercent());
                Bukkit.broadcastMessage(me.minecavern.projects.util.BobTheme.EMERALD + "▶ [Квест на прогресс НАЧАЛСЯ] "
                        + me.minecavern.projects.util.BobTheme.COPPER + "«" + project.getDisplayName() + "» "
                        + me.minecavern.projects.util.BobTheme.SLATE + "(до " + q.getEndTime().format(TIME_FMT) + ", нужно +"
                        + String.format(Locale.US, "%.0f%%", q.getTargetDeltaPercent()) + " стройки)!");
                for (Player p : Bukkit.getOnlinePlayers()) {
                    p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.2f);
                }
            }

            if (q.isStarted() && !q.isFinished()) {
                double gained = project.getBuiltPercent() - q.getStartBuiltPercent();
                boolean goalReached = gained >= q.getTargetDeltaPercent() || project.getBuiltPercent() >= 99.9;
                boolean timeUp = q.isPastEnd(now);

                if (goalReached || timeUp) {
                    q.markFinished();
                    sprintQuests.remove(pid);
                    finishSprint(project, q, goalReached, gained);
                }
            }
        }
    }

    private void finishSprint(BuildProject project, ProgressSprintQuest q, boolean success, double gained) {
        if (!success) {
            Bukkit.broadcastMessage(me.minecavern.projects.util.BobTheme.CORAL + "✖ [Квест на прогресс] Время вышло для «"
                    + project.getDisplayName() + "»! Набрано +" + String.format(Locale.US, "%.1f%%", Math.max(0, gained))
                    + " из +" + String.format(Locale.US, "%.0f%%", q.getTargetDeltaPercent()) + ".");
            return;
        }

        List<Map.Entry<String, Integer>> top = q.getTopSprintBuilders(10);
        int totalBlocks = top.stream().mapToInt(Map.Entry::getValue).sum();
        String ownerKey = q.getOwnerName().toLowerCase(Locale.ROOT);
        Map<String, QuestPointsEntry> board = ownerLeaderboards.computeIfAbsent(ownerKey, k -> new ConcurrentHashMap<>());

        StringBuilder summary = new StringBuilder();
        if (totalBlocks > 0) {
            int rank = 1;
            for (Map.Entry<String, Integer> e : top) {
                int pts = Math.max(10, (int) Math.round((q.getRewardPointsPool() * (double) e.getValue()) / totalBlocks));
                QuestPointsEntry entry = board.computeIfAbsent(e.getKey().toLowerCase(Locale.ROOT),
                        k -> new QuestPointsEntry(e.getKey(), 0, 0));
                entry.addProgressPoints(pts);
                if (rank <= 3) {
                    summary.append("#").append(rank).append(" ").append(e.getKey()).append(" (+").append(pts).append(") ");
                }
                rank++;
            }
        }
        saveAll();

        Bukkit.broadcastMessage(me.minecavern.projects.util.BobTheme.EMERALD + "[Квест на прогресс ВЫПОЛНЕН!] «" + project.getDisplayName()
                + "» (строитель: " + q.getOwnerName() + ")! "
                + (summary.isEmpty() ? "" : me.minecavern.projects.util.BobTheme.COPPER + "Лидеры: " + me.minecavern.projects.util.BobTheme.IVORY + summary));
    }

    public List<QuestPointsEntry> getOwnerLeaderboard(String ownerName, int limit) {
        if (ownerName == null) return List.of();
        Map<String, QuestPointsEntry> board = ownerLeaderboards.get(ownerName.toLowerCase(Locale.ROOT));
        if (board == null) return List.of();
        return board.values().stream()
                .filter(e -> e.getTotalPoints() > 0)
                .sorted(Comparator.comparingInt(QuestPointsEntry::getTotalPoints).reversed())
                .limit(limit)
                .toList();
    }

    public int getTotalQuestPointsForPlayer(String playerName) {
        if (playerName == null || playerName.isBlank()) return 0;
        String key = playerName.toLowerCase(Locale.ROOT);
        int sum = 0;
        for (Map<String, QuestPointsEntry> board : ownerLeaderboards.values()) {
            QuestPointsEntry e = board.get(key);
            if (e != null && e.getTotalPoints() > 0) {
                sum += e.getTotalPoints();
            }
        }
        return sum;
    }

    public int getQuestPointsForOwner(String ownerName, String playerName) {
        if (ownerName == null || playerName == null) return 0;
        Map<String, QuestPointsEntry> board = ownerLeaderboards.get(ownerName.toLowerCase(Locale.ROOT));
        if (board == null) return 0;
        QuestPointsEntry e = board.get(playerName.toLowerCase(Locale.ROOT));
        return e != null ? Math.max(0, e.getTotalPoints()) : 0;
    }

    public void loadAll() {
        ownerLeaderboards.clear();
        if (!storageFile.exists()) return;
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(storageFile);
        ConfigurationSection root = cfg.getConfigurationSection("owners");
        if (root == null) return;
        for (String ownerKey : root.getKeys(false)) {
            ConfigurationSection oSec = root.getConfigurationSection(ownerKey);
            if (oSec == null) continue;
            Map<String, QuestPointsEntry> board = new ConcurrentHashMap<>();
            for (String pKey : oSec.getKeys(false)) {
                ConfigurationSection pSec = oSec.getConfigurationSection(pKey);
                if (pSec != null) {
                    board.put(pKey.toLowerCase(Locale.ROOT), new QuestPointsEntry(
                            pSec.getString("name", pKey),
                            pSec.getInt("material-points", 0),
                            pSec.getInt("progress-points", 0)
                    ));
                }
            }
            ownerLeaderboards.put(ownerKey.toLowerCase(Locale.ROOT), board);
        }
    }

    public void saveAll() {
        YamlConfiguration cfg = new YamlConfiguration();
        for (Map.Entry<String, Map<String, QuestPointsEntry>> oe : ownerLeaderboards.entrySet()) {
            for (Map.Entry<String, QuestPointsEntry> pe : oe.getValue().entrySet()) {
                ConfigurationSection ps = cfg.createSection("owners." + oe.getKey() + "." + pe.getKey());
                ps.set("name", pe.getValue().getPlayerName());
                ps.set("material-points", pe.getValue().getMaterialPoints());
                ps.set("progress-points", pe.getValue().getProgressPoints());
            }
        }
        try {
            cfg.save(storageFile);
        } catch (IOException e) {
            plugin.getLogger().warning("Не удалось сохранить builder_quests.yml: " + e.getMessage());
        }
    }
}
