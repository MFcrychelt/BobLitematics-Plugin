package me.minecavern.projects.service;

import me.minecavern.projects.MineCavernProjectsPlugin;
import org.bukkit.ChatColor;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * Локализация сообщений плагина (lang/ru_RU.yml и lang/en_US.yml).
 */
public class LangService {
    private final MineCavernProjectsPlugin plugin;
    private YamlConfiguration langCfg;

    public LangService(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
        saveDefaultLangFiles();
        reload();
    }

    private void saveDefaultLangFiles() {
        for (String code : new String[]{"ru_RU", "en_US"}) {
            File target = new File(plugin.getDataFolder(), "lang/" + code + ".yml");
            if (!target.exists()) {
                try {
                    plugin.saveResource("lang/" + code + ".yml", false);
                } catch (IllegalArgumentException ignored) {}
            }
        }
    }

    public void reload() {
        String code = plugin.getConfig().getString("settings.language", "ru_RU");
        File f = new File(plugin.getDataFolder(), "lang/" + code + ".yml");
        if (f.exists()) {
            langCfg = YamlConfiguration.loadConfiguration(f);
        } else {
            var stream = plugin.getResource("lang/ru_RU.yml");
            langCfg = stream != null
                    ? YamlConfiguration.loadConfiguration(new InputStreamReader(stream, StandardCharsets.UTF_8))
                    : new YamlConfiguration();
        }
    }

    public String get(String key, String fallback) {
        String raw = langCfg != null ? langCfg.getString(key, fallback) : fallback;
        return me.minecavern.projects.util.BobTheme.colorize( raw != null ? raw : fallback);
    }
}
