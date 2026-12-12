package me.minecavern.projects.service;

import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.model.BuildProject;
import me.minecavern.projects.model.PlayerProfile;
import org.bukkit.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Управление профилями игроков: 3 специализации (Снабженец, Каменщик, Декоратор),
 * оценочный вклад в эквиваленте алмазов и генерация уникальных сезонных Строительных Орденов.
 */
public class PlayerProfileService {
    private final MineCavernProjectsPlugin plugin;
    private final File storageFile;
    private final NamespacedKey orderKey;
    private final Map<UUID, PlayerProfile> profiles = new ConcurrentHashMap<>();

    public PlayerProfileService(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
        this.storageFile = new File(plugin.getDataFolder(), "player_profiles.yml");
        this.orderKey = new NamespacedKey(plugin, "bob_unforgeable_order");
    }

    public PlayerProfile getOrCreate(UUID uuid, String name) {
        PlayerProfile p = profiles.computeIfAbsent(uuid, k -> new PlayerProfile(k, name));
        if (name != null) p.setLastKnownName(name);
        return p;
    }

    public PlayerProfile getByName(String name) {
        if (name == null) return null;
        for (PlayerProfile p : profiles.values()) {
            if (name.equalsIgnoreCase(p.getLastKnownName())) return p;
        }
        return null;
    }

    public void recordBlockPlaced(Player player, Material mat) {
        if (player == null || mat == null) return;
        PlayerProfile prof = getOrCreate(player.getUniqueId(), player.getName());
        boolean isDecor = isDecorativeMaterial(mat);
        int prevLvl = isDecor ? prof.getDecoratorLevel() : prof.getMasonLevel();
        if (isDecor) prof.addDecoratorXp(3);
        else prof.addMasonXp(1);

        double bpd = Math.max(1.0, plugin.getConfig().getDouble("impact-diamonds.blocks-per-diamond", 256.0));
        prof.addDiamondImpact((isDecor ? 1.5 : 1.0) / bpd);

        int newLvl = isDecor ? prof.getDecoratorLevel() : prof.getMasonLevel();
        if (newLvl > prevLvl) {
            player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.3f);
            player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.COPPER + "★ Повышение специализации «"
                    + (isDecor ? "Декоратор" : "Каменщик") + "» до Ур. " + newLvl + "!");
        }
    }

    public void addMasonXp(Player player, long delta) {
        if (player == null || delta <= 0) return;
        getOrCreate(player.getUniqueId(), player.getName()).addMasonXp(delta);
    }

    public void addDecoratorXp(Player player, long delta) {
        if (player == null || delta <= 0) return;
        getOrCreate(player.getUniqueId(), player.getName()).addDecoratorXp(delta);
    }

    public void recordMaterialSupplied(Player player, int itemsCount, double directDiamondValue) {
        if (player == null) return;
        PlayerProfile prof = getOrCreate(player.getUniqueId(), player.getName());
        int prevLvl = prof.getSupplierLevel();
        long xp = Math.max(1L, itemsCount / 16L) + Math.round(directDiamondValue * 5.0);
        prof.addSupplierXp(xp);

        double mpd = Math.max(1.0, plugin.getConfig().getDouble("impact-diamonds.materials-per-diamond", 256.0));
        prof.addDiamondImpact((itemsCount / mpd) + directDiamondValue);

        int newLvl = prof.getSupplierLevel();
        if (newLvl > prevLvl) {
            player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.3f);
            player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.COPPER + "★ Повышение специализации «Снабженец» до Ур. " + newLvl + "!");
        }
    }

    public boolean meetsProjectRequirements(Player player, BuildProject project) {
        if (player == null || project == null || project.isAdmin(player)) return true;
        PlayerProfile prof = getOrCreate(player.getUniqueId(), player.getName());
        return prof.getSupplierLevel() >= project.getMinSupplierLevel()
                && prof.getMasonLevel() >= project.getMinMasonLevel()
                && prof.getDecoratorLevel() >= project.getMinDecoratorLevel();
    }

    /**
     * Создаёт уникальный некрафтовый Строительный Орден за призовое место в Сезонной лиге.
     */
    public ItemStack createSeasonOrderItem(String playerName, int rank, String seasonName) {
        String customKey = plugin.getConfig().getString("season-orders.rank-" + rank + "-custom-item", "");
        ItemStack stack = null;
        if (customKey != null && !customKey.isBlank()) {
            stack = plugin.getCustomItemService().buildDisplayIcon(customKey, null);
        }
        if (stack == null || stack.getType().isAir()) {
            Material mat = rank == 1 ? Material.NETHER_STAR : (rank == 2 ? Material.AMETHYST_SHARD : Material.GOLD_INGOT);
            stack = new ItemStack(mat);
        }
        String roman = rank == 1 ? "I" : (rank == 2 ? "II" : "III");
        String date = new SimpleDateFormat("dd.MM.yyyy").format(new Date());
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(me.minecavern.projects.util.BobTheme.COPPER + "" + ChatColor.BOLD + "◈ Орден Великого Архитектора " + roman + " степени");
            meta.setLore(List.of(
                    me.minecavern.projects.util.BobTheme.SLATE + "Сезонный знак отличия " + plugin.getServerBrand(),
                    "",
                    me.minecavern.projects.util.BobTheme.SLATE + "▪ Владелец: " + me.minecavern.projects.util.BobTheme.IVORY + playerName,
                    me.minecavern.projects.util.BobTheme.SLATE + "▪ Сезон: " + me.minecavern.projects.util.BobTheme.SAGE + seasonName,
                    me.minecavern.projects.util.BobTheme.SLATE + "▪ Место: " + me.minecavern.projects.util.BobTheme.COPPER + "#" + rank,
                    me.minecavern.projects.util.BobTheme.SLATE + "▪ Выдан: " + me.minecavern.projects.util.BobTheme.IVORY + date,
                    "",
                    ChatColor.DARK_PURPLE + "Уникальная реликвия — невозможно скрафтить"
            ));
            int cmd = plugin.getConfig().getInt("season-orders.rank-" + rank + "-custom-model-data", 0);
            if (cmd > 0) meta.setCustomModelData(cmd);
            meta.addItemFlags(ItemFlag.values());
            meta.getPersistentDataContainer().set(orderKey, PersistentDataType.STRING, seasonName + "|" + rank + "|" + playerName);
            stack.setItemMeta(meta);
        }
        PlayerProfile prof = getByName(playerName);
        if (prof != null) prof.incrementEarnedOrders();
        return stack;
    }

    public static boolean isDecorativeMaterial(Material m) {
        String n = m.name();
        return n.endsWith("_STAIRS") || n.endsWith("_SLAB") || n.endsWith("_TRAPDOOR") || n.endsWith("_DOOR")
                || n.endsWith("_FENCE") || n.endsWith("_WALL") || n.endsWith("_GLAZED_TERRACOTTA")
                || n.contains("LANTERN") || n.contains("CHAIN") || n.contains("REDSTONE") || n.contains("PISTON")
                || n.contains("OBSERVER") || n.contains("REPEATER") || n.contains("COMPARATOR") || n.contains("FLOWER_POT");
    }

    public void loadAll() {
        profiles.clear();
        if (!storageFile.exists()) return;
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(storageFile);
        ConfigurationSection root = cfg.getConfigurationSection("profiles");
        if (root == null) return;
        for (String key : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(key);
            if (s == null) continue;
            try {
                UUID u = UUID.fromString(key);
                PlayerProfile p = new PlayerProfile(u, s.getString("name", "Player"));
                p.setSupplierXp(s.getLong("supplier-xp", 0));
                p.setMasonXp(s.getLong("mason-xp", 0));
                p.setDecoratorXp(s.getLong("decorator-xp", 0));
                p.setTotalDiamondImpact(s.getDouble("diamond-impact", 0.0));
                p.setEarnedOrdersCount(s.getInt("orders", 0));
                profiles.put(u, p);
            } catch (Exception ignored) {}
        }
    }

    public void saveAll() {
        YamlConfiguration cfg = new YamlConfiguration();
        for (PlayerProfile p : profiles.values()) {
            ConfigurationSection s = cfg.createSection("profiles." + p.getUuid());
            s.set("name", p.getLastKnownName());
            s.set("supplier-xp", p.getSupplierXp());
            s.set("mason-xp", p.getMasonXp());
            s.set("decorator-xp", p.getDecoratorXp());
            s.set("diamond-impact", p.getTotalDiamondImpact());
            s.set("orders", p.getEarnedOrdersCount());
        }
        String out = cfg.saveToString();
        plugin.getScheduler().runAsync(() -> {
            try {
                Files.writeString(storageFile.toPath(), out, StandardCharsets.UTF_8);
            } catch (IOException e) {
                plugin.getLogger().warning("Не удалось сохранить player_profiles.yml: " + e.getMessage());
            }
        });
    }
}
