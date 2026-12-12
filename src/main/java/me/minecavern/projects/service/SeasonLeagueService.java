package me.minecavern.projects.service;

import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.model.SeasonLeagueEntry;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Сезонная лига строителей по всем проектам сервера:
 * очки = netBlocks + (fundedAmount * 0.5) + (closedSupplies * 25).
 * Поддерживает выдачу наград Топ-3 через LuckPerms/консольные команды и сброс сезона.
 */
public class SeasonLeagueService {
    private final MineCavernProjectsPlugin plugin;
    private final File storageFile;
    private final Map<String, SeasonLeagueEntry> entries = new ConcurrentHashMap<>();
    private String seasonName = "Сезон 1";

    public SeasonLeagueService(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
        this.storageFile = new File(plugin.getDataFolder(), "season_league.yml");
    }

    public String getSeasonName() { return seasonName; }

    public void recordBlockDelta(String playerName, int delta) {
        entries.computeIfAbsent(playerName.toLowerCase(Locale.ROOT),
                k -> new SeasonLeagueEntry(playerName, 0, 0.0, 0)).addBlocks(delta);
    }

    public void recordFundContribution(String playerName, double amount) {
        entries.computeIfAbsent(playerName.toLowerCase(Locale.ROOT),
                k -> new SeasonLeagueEntry(playerName, 0, 0.0, 0)).addFund(amount);
        saveAll();
    }

    public void recordSupplyClosed(String playerName) {
        entries.computeIfAbsent(playerName.toLowerCase(Locale.ROOT),
                k -> new SeasonLeagueEntry(playerName, 0, 0.0, 0)).addSupply();
        saveAll();
    }

    public List<SeasonLeagueEntry> getTop(int limit) {
        return entries.values().stream()
                .filter(e -> e.getTotalScore() > 0)
                .sorted(Comparator.comparingInt(SeasonLeagueEntry::getTotalScore).reversed())
                .limit(limit)
                .toList();
    }

    public SeasonLeagueEntry getEntry(String playerName) {
        return playerName != null ? entries.get(playerName.toLowerCase(Locale.ROOT)) : null;
    }

    public int getRank(String playerName) {
        List<SeasonLeagueEntry> all = getTop(1000);
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).getPlayerName().equalsIgnoreCase(playerName)) return i + 1;
        }
        return 0;
    }

    public void distributeSeasonRewards() {
        List<SeasonLeagueEntry> top = getTop(3);
        String[] paths = {"season-league.rewards.top1", "season-league.rewards.top2", "season-league.rewards.top3"};
        for (int i = 0; i < top.size(); i++) {
            String winner = top.get(i).getPlayerName();
            for (String raw : plugin.getConfig().getStringList(paths[i])) {
                String cmd = raw.replace("{player}", winner).replace("{rank}", String.valueOf(i + 1));
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd);
            }
        }
        Bukkit.broadcastMessage(me.minecavern.projects.util.BobTheme.COPPER + "[Сезонная лига] Итоги (" + seasonName + ") подведены и награды выданы Топ-3 строителям!");
    }

    public void resetSeason(String newSeasonName) {
        this.seasonName = (newSeasonName != null && !newSeasonName.isBlank()) ? newSeasonName : ("Сезон " + System.currentTimeMillis() / 1000);
        this.entries.clear();
        saveAll();
    }

    public void loadAll() {
        entries.clear();
        if (!storageFile.exists()) return;
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(storageFile);
        this.seasonName = cfg.getString("season-name", "Сезон 1");
        ConfigurationSection root = cfg.getConfigurationSection("players");
        if (root == null) return;
        for (String key : root.getKeys(false)) {
            ConfigurationSection sec = root.getConfigurationSection(key);
            if (sec != null) {
                entries.put(key.toLowerCase(Locale.ROOT), new SeasonLeagueEntry(
                        sec.getString("name", key),
                        sec.getInt("blocks", 0),
                        sec.getDouble("funded", 0.0),
                        sec.getInt("supplies", 0)
                ));
            }
        }
    }

    public void saveAll() {
        YamlConfiguration cfg = new YamlConfiguration();
        cfg.set("season-name", seasonName);
        for (Map.Entry<String, SeasonLeagueEntry> e : entries.entrySet()) {
            ConfigurationSection sec = cfg.createSection("players." + e.getKey());
            sec.set("name", e.getValue().getPlayerName());
            sec.set("blocks", e.getValue().getNetBlocks());
            sec.set("funded", e.getValue().getFundedAmount());
            sec.set("supplies", e.getValue().getClosedSupplies());
        }
        try { cfg.save(storageFile); } catch (IOException ignored) {}
    }
}
