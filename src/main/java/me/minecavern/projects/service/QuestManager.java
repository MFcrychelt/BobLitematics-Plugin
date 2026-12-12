package me.minecavern.projects.service;

import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.model.QuestMode;
import me.minecavern.projects.model.QuestObjectiveType;
import me.minecavern.projects.model.ServerQuest;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;

import java.io.File;
import java.util.*;

public class QuestManager {
    private final MineCavernProjectsPlugin plugin;
    private final Map<String, ServerQuest> templates = new LinkedHashMap<>();
    private final Set<UUID> hiddenBossBar = new HashSet<>();
    private ServerQuest activeQuest;
    private BossBar bossBar;

    public QuestManager(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
    }

    public void loadTemplates() {
        templates.clear();
        File file = new File(plugin.getDataFolder(), "quests.yml");
        if (!file.exists()) {
            plugin.saveResource("quests.yml", false);
        }
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection root = cfg.getConfigurationSection("quests");
        if (root == null) return;

        for (String id : root.getKeys(false)) {
            ConfigurationSection sec = root.getConfigurationSection(id);
            if (sec == null) continue;
            try {
                QuestObjectiveType type = QuestObjectiveType.valueOf(sec.getString("type", "BLOCK_BREAK").toUpperCase(Locale.ROOT));
                QuestMode mode = QuestMode.valueOf(sec.getString("mode", "COOP").toUpperCase(Locale.ROOT));
                Material mat = sec.contains("target-material") ? Material.matchMaterial(sec.getString("target-material", "")) : null;
                EntityType ent = sec.contains("target-entity") ? EntityType.valueOf(sec.getString("target-entity", "ZOMBIE").toUpperCase(Locale.ROOT)) : null;
                BarColor color = BarColor.valueOf(sec.getString("bossbar-color", "YELLOW").toUpperCase(Locale.ROOT));

                ServerQuest q = new ServerQuest(
                        id,
                        sec.getString("name", id),
                        sec.getString("description", ""),
                        type, mode, mat, ent,
                        sec.getInt("goal", 100),
                        color,
                        sec.getDouble("reward-money", 0.0),
                        sec.getStringList("reward-commands")
                );
                templates.put(id.toLowerCase(Locale.ROOT), q);
            } catch (Exception e) {
                plugin.getLogger().warning("Ошибка загрузки квеста " + id + ": " + e.getMessage());
            }
        }
    }

    public void startSchedulerIfEnabled() {
        if (!plugin.getConfig().getBoolean("quests.auto-scheduler-enabled", false)) return;
        long periodTicks = Math.max(5L, plugin.getConfig().getLong("quests.auto-scheduler-interval-minutes", 180L)) * 60L * 20L;
        plugin.getScheduler().runGlobalTimer(() -> {
            if (activeQuest == null && !templates.isEmpty()) {
                List<String> keys = new ArrayList<>(templates.keySet());
                startQuest(keys.get(new Random().nextInt(keys.size())));
            }
        }, 20L * 30L, periodTicks);
    }

    public Collection<ServerQuest> getTemplates() { return templates.values(); }
    public ServerQuest getActiveQuest() { return activeQuest; }

    public boolean startQuest(String templateId) {
        ServerQuest tpl = templates.get(templateId.toLowerCase(Locale.ROOT));
        if (tpl == null) return false;
        stopQuest(false);

        this.activeQuest = new ServerQuest(
                tpl.getId(), tpl.getName(), tpl.getDescription(),
                tpl.getType(), tpl.getMode(), tpl.getTargetMaterial(), tpl.getTargetEntity(),
                tpl.getGoal(), tpl.getBarColor(), tpl.getRewardMoney(), tpl.getRewardCommands()
        );

        if (plugin.getConfig().getBoolean("quests.bossbar-enabled", true)) {
            bossBar = Bukkit.createBossBar(formatBossBarTitle(), activeQuest.getBarColor(), BarStyle.SEGMENTED_10);
            bossBar.setProgress(0.0);
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (!hiddenBossBar.contains(p.getUniqueId())) {
                    bossBar.addPlayer(p);
                }
            }
        }
        Bukkit.broadcastMessage(me.minecavern.projects.util.BobTheme.COPPER + "[Квест] " + me.minecavern.projects.util.BobTheme.SAND + "Начался общий квест: "
                + me.minecavern.projects.util.BobTheme.IVORY + activeQuest.getName() + me.minecavern.projects.util.BobTheme.SLATE + " — " + activeQuest.getDescription());
        Bukkit.getPluginManager().callEvent(new me.minecavern.projects.api.event.ServerQuestStartEvent(activeQuest));
        return true;
    }

    public void stopQuest(boolean announce) {
        if (bossBar != null) {
            bossBar.removeAll();
            bossBar = null;
        }
        if (announce && activeQuest != null) {
            Bukkit.broadcastMessage(me.minecavern.projects.util.BobTheme.COPPER + "[Квест] " + me.minecavern.projects.util.BobTheme.CORAL + "Квест " + activeQuest.getName() + " остановлен.");
        }
        activeQuest = null;
    }

    public void recordProgress(Player player, QuestObjectiveType type, Material material, EntityType entity, int amount) {
        if (activeQuest == null || activeQuest.getType() != type) return;
        if (activeQuest.getTargetMaterial() != null && activeQuest.getTargetMaterial() != material) return;
        if (activeQuest.getTargetEntity() != null && activeQuest.getTargetEntity() != entity) return;

        boolean completed = activeQuest.addProgress(player.getUniqueId(), amount);
        if (bossBar != null) {
            bossBar.setTitle(formatBossBarTitle());
            bossBar.setProgress(activeQuest.getRatio());
        }
        if (completed) {
            finishActiveQuest();
        }
    }

    private void finishActiveQuest() {
        ServerQuest q = activeQuest;
        if (q == null) return;

        Economy eco = plugin.getEconomy();
        if (q.getRewardMoney() > 0 && eco != null) {
            if (q.getMode() == QuestMode.COOP) {
                for (UUID uuid : q.getContributions().keySet()) {
                    OfflinePlayer op = Bukkit.getOfflinePlayer(uuid);
                    eco.depositPlayer(op, q.getRewardMoney());
                }
            } else {
                List<Map.Entry<UUID, Integer>> top = q.getTopContributors(3);
                double[] mult = {1.0, 0.6, 0.35};
                for (int i = 0; i < top.size(); i++) {
                    OfflinePlayer op = Bukkit.getOfflinePlayer(top.get(i).getKey());
                    eco.depositPlayer(op, Math.round(q.getRewardMoney() * mult[i]));
                }
            }
        }

        for (String cmd : q.getRewardCommands()) {
            if (cmd.startsWith("say ")) {
                Bukkit.broadcastMessage(ChatColor.translateAlternateColorCodes('&', cmd.substring(4)));
            } else {
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd);
            }
        }
        Bukkit.getPluginManager().callEvent(new me.minecavern.projects.api.event.ServerQuestCompleteEvent(q));
        stopQuest(false);
    }

    public void onPlayerJoin(Player player) {
        if (bossBar != null && !hiddenBossBar.contains(player.getUniqueId())) {
            bossBar.addPlayer(player);
        }
    }

    public boolean toggleBossBar(Player player) {
        UUID id = player.getUniqueId();
        if (hiddenBossBar.remove(id)) {
            if (bossBar != null) bossBar.addPlayer(player);
            return true;
        } else {
            hiddenBossBar.add(id);
            if (bossBar != null) bossBar.removePlayer(player);
            return false;
        }
    }

    private String formatBossBarTitle() {
        if (activeQuest == null) return "";
        return me.minecavern.projects.util.BobTheme.COPPER + activeQuest.getName() + me.minecavern.projects.util.BobTheme.SLATE + " ["
                + me.minecavern.projects.util.BobTheme.EMERALD + activeQuest.getCurrentProgress() + "/" + activeQuest.getGoal() + me.minecavern.projects.util.BobTheme.SLATE + "]";
    }
}
