package me.minecavern.projects.service;

import me.minecavern.projects.MineCavernProjectsPlugin;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.util.UUID;

/**
 * Определяет Bedrock-игроков (Floodgate / Geyser), чтобы не слать им лишние Fabric-пакеты Litematica.
 */
public class BedrockHook {
    private final MineCavernProjectsPlugin plugin;
    private Object floodgateApi;
    private Method isFloodgatePlayerMethod;

    public BedrockHook(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
        if (Bukkit.getPluginManager().isPluginEnabled("floodgate")
                || Bukkit.getPluginManager().isPluginEnabled("Floodgate")) {
            try {
                Class<?> apiClass = Class.forName("org.geysermc.floodgate.api.FloodgateApi");
                this.floodgateApi = apiClass.getMethod("getInstance").invoke(null);
                this.isFloodgatePlayerMethod = apiClass.getMethod("isFloodgatePlayer", UUID.class);
            } catch (Exception ignored) {
            }
        }
    }

    public boolean isBedrockPlayer(Player player) {
        if (floodgateApi != null && isFloodgatePlayerMethod != null) {
            try {
                Object res = isFloodgatePlayerMethod.invoke(floodgateApi, player.getUniqueId());
                if (res instanceof Boolean b && b) return true;
            } catch (Exception ignored) {
            }
        }
        String prefix = plugin.getConfig().getString("settings.bedrock-prefix", ".");
        return !prefix.isEmpty() && player.getName().startsWith(prefix);
    }
}
