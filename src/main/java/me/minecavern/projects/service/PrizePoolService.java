package me.minecavern.projects.service;

import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.model.*;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Управление предметными призовыми пулами (OVERALL, QUESTS, IMPACT) по 3 призовых места (по 7 слотов каждое)
 * и безопасное хранилище невостребованных наград (/bob claim) для оффлайн-победителей и возвратов эскроу.
 */
public class PrizePoolService {
    private final MineCavernProjectsPlugin plugin;
    private final File claimsFile;
    // lowercase playerName -> list of ItemStacks waiting to be claimed via /bob claim
    private final Map<String, List<ItemStack>> pendingClaims = new ConcurrentHashMap<>();

    public PrizePoolService(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
        this.claimsFile = new File(plugin.getDataFolder(), "prize_claims.yml");
    }

    public void distributeAllPools(BuildProject project) {
        // 1. IMPACT Top-3 (чистые блоки в зоне)
        List<String> impactTop = project.getTopBuilders(3).stream().map(BuilderStat::getPlayerName).toList();
        payoutCategory(project, PrizePoolCategory.IMPACT, impactTop);

        // 2. QUESTS Top-3 (очки квестов главного строителя)
        List<String> questTop = plugin.getBuilderQuestService().getOwnerLeaderboard(project.getOwnerName(), 3)
                .stream().map(QuestPointsEntry::getPlayerName).toList();
        payoutCategory(project, PrizePoolCategory.QUESTS, questTop);

        // 3. OVERALL Top-3 (комбинированный балл: netBlocks + questPoints)
        Map<String, Integer> combined = new HashMap<>();
        Map<String, String> proper = new HashMap<>();
        for (BuilderStat bs : project.getTopBuilders(50)) {
            String k = bs.getPlayerName().toLowerCase(Locale.ROOT);
            proper.put(k, bs.getPlayerName());
            combined.merge(k, bs.getNetPlaced(), Integer::sum);
        }
        for (QuestPointsEntry qe : plugin.getBuilderQuestService().getOwnerLeaderboard(project.getOwnerName(), 50)) {
            String k = qe.getPlayerName().toLowerCase(Locale.ROOT);
            proper.put(k, qe.getPlayerName());
            combined.merge(k, qe.getTotalPoints(), Integer::sum);
        }
        List<String> overallTop = combined.entrySet().stream()
                .filter(e -> e.getValue() > 0)
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(3)
                .map(e -> proper.getOrDefault(e.getKey(), e.getKey()))
                .toList();
        payoutCategory(project, PrizePoolCategory.OVERALL, overallTop);

        // Очищаем выданные пулы и сохраняем невостребованные награды
        project.getPrizePools().clear();
        saveClaims();
    }

    private void payoutCategory(BuildProject project, PrizePoolCategory category, List<String> winners) {
        Map<Integer, List<ItemStack>> catMap = project.getPrizePools().get(category);
        if (catMap == null || catMap.isEmpty()) return;

        for (int place = 1; place <= 3; place++) {
            List<ItemStack> items = catMap.get(place);
            if (items == null || items.isEmpty()) continue;
            if (place - 1 >= winners.size()) {
                // Если место пустое — возвращаем предметы Главному строителю
                queueItemsForPlayer(project.getOwnerName(), items);
                continue;
            }
            String winner = winners.get(place - 1);
            queueItemsForPlayer(winner, items);
            Player online = Bukkit.getPlayerExact(winner);
            if (online != null && online.isOnline()) {
                online.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.COPPER + "Вы заняли #" + place
                        + " в категории " + category.getTitle() + me.minecavern.projects.util.BobTheme.COPPER + " проекта «"
                        + project.getDisplayName() + "»! Заберите призы: " + me.minecavern.projects.util.BobTheme.IVORY + "/bob claim");
            }
        }
    }

    public void refundAllPoolsToOwner(BuildProject project) {
        if (project.getPrizePools().isEmpty()) return;
        for (Map<Integer, List<ItemStack>> catMap : project.getPrizePools().values()) {
            for (List<ItemStack> items : catMap.values()) {
                if (items != null && !items.isEmpty()) {
                    queueItemsForPlayer(project.getOwnerName(), items);
                }
            }
        }
        project.getPrizePools().clear();
        saveClaims();
    }

    public void queueItemsForPlayer(String playerName, List<ItemStack> items) {
        if (playerName == null || items == null || items.isEmpty()) return;
        List<ItemStack> list = pendingClaims.computeIfAbsent(playerName.toLowerCase(Locale.ROOT),
                k -> Collections.synchronizedList(new ArrayList<>()));
        for (ItemStack it : items) {
            if (it != null && !it.getType().isAir()) list.add(it.clone());
        }
    }

    public int claimAllFor(Player player) {
        String key = player.getName().toLowerCase(Locale.ROOT);
        List<ItemStack> list = pendingClaims.get(key);
        if (list == null || list.isEmpty()) return 0;

        int given = 0;
        List<ItemStack> leftover = new ArrayList<>();
        for (ItemStack item : new ArrayList<>(list)) {
            Map<Integer, ItemStack> rem = player.getInventory().addItem(item);
            if (rem.isEmpty()) {
                given++;
            } else {
                leftover.addAll(rem.values());
            }
        }
        if (leftover.isEmpty()) {
            pendingClaims.remove(key);
        } else {
            pendingClaims.put(key, Collections.synchronizedList(leftover));
        }
        saveClaims();
        return given;
    }

    public int countPendingFor(String playerName) {
        List<ItemStack> list = pendingClaims.get(playerName.toLowerCase(Locale.ROOT));
        return list != null ? list.size() : 0;
    }

    public void loadClaims() {
        pendingClaims.clear();
        if (!claimsFile.exists()) return;
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(claimsFile);
        ConfigurationSection root = cfg.getConfigurationSection("claims");
        if (root == null) return;
        for (String key : root.getKeys(false)) {
            List<?> raw = root.getList(key);
            if (raw == null) continue;
            List<ItemStack> items = Collections.synchronizedList(new ArrayList<>());
            for (Object o : raw) {
                if (o instanceof ItemStack is && !is.getType().isAir()) items.add(is);
            }
            if (!items.isEmpty()) pendingClaims.put(key.toLowerCase(Locale.ROOT), items);
        }
    }

    public void saveClaims() {
        YamlConfiguration cfg = new YamlConfiguration();
        for (Map.Entry<String, List<ItemStack>> e : pendingClaims.entrySet()) {
            if (!e.getValue().isEmpty()) {
                cfg.set("claims." + e.getKey(), new ArrayList<>(e.getValue()));
            }
        }
        String serialized = cfg.saveToString();
        plugin.getScheduler().runAsync(() -> {
            try {
                java.nio.file.Files.writeString(claimsFile.toPath(), serialized, java.nio.charset.StandardCharsets.UTF_8);
            } catch (IOException ignored) {}
        });
    }
}
