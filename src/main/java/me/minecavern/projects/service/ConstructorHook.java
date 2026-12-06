package me.minecavern.projects.service;

import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.model.BuildProject;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Необязательная интеграция с плагином Constructor 4.1 (Citizens NPC-строители).
 * Работает через безопасную рефлексию (без жёсткой зависимости в build.gradle):
 * - Импорт списка материалов из схемы Constructor в проект MineCavernProjects.
 * - Запуск постройки схемы через привязанного Citizens NPC (ConstructorAPI.npcBuild / BuilderTrait).
 */
public class ConstructorHook {
    private final MineCavernProjectsPlugin plugin;
    private final boolean available;

    public ConstructorHook(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
        this.available = plugin.getConfig().getBoolean("constructor.enabled", true)
                && Bukkit.getPluginManager().isPluginEnabled("Constructor");
        if (available) {
            plugin.getLogger().info("Constructor обнаружен — интеграция NPC-строителей активна.");
        }
    }

    public boolean isAvailable() {
        return available;
    }

    /**
     * Загружает требуемые материалы из схемы Constructor в проект MineCavernProjects.
     */
    @SuppressWarnings("unchecked")
    public Map<Material, Integer> importMaterialsFromSchematic(String schematicName) {
        Map<Material, Integer> result = new LinkedHashMap<>();
        if (!available) return result;
        try {
            Class<?> ctorCls = Class.forName("fr.weefle.constructor.Constructor");
            Object instance = ctorCls.getMethod("getInstance").invoke(null);
            Object schematic = ctorCls.getMethod("getSchematic", String.class).invoke(instance, schematicName);
            if (schematic == null) return result;

            Object matsObj = schematic.getClass().getMethod("getMaterials").invoke(schematic);
            if (matsObj instanceof Map<?, ?> map) {
                for (Map.Entry<?, ?> e : map.entrySet()) {
                    Material mat = null;
                    if (e.getKey() instanceof Material m) mat = m;
                    else if (e.getKey() != null) mat = Material.matchMaterial(e.getKey().toString());
                    if (mat != null && !mat.isAir() && e.getValue() instanceof Number num && num.intValue() > 0) {
                        result.put(mat, num.intValue());
                    }
                }
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Ошибка импорта материалов из Constructor (" + schematicName + "): " + e.getMessage());
        }
        return result;
    }

    /**
     * Запускает постройку схемы Constructor указанным Citizens NPC (npcId).
     */
    public boolean startNpcBuild(int npcId, String schematicName, Player initiator) {
        if (!available) return false;
        try {
            Class<?> apiCls = Class.forName("fr.weefle.constructor.API.ConstructorAPI");
            Class<?> patternCls = Class.forName("fr.weefle.constructor.hooks.citizens.BuilderTrait$BuildPatternXZ");
            Object[] patterns = patternCls.getEnumConstants();
            Object defaultPattern = (patterns != null && patterns.length > 0) ? patterns[0] : null;

            for (Method m : apiCls.getMethods()) {
                if (m.getName().equals("npcBuild") && m.getParameterCount() == 4) {
                    Object res = m.invoke(null, npcId, defaultPattern, schematicName, initiator);
                    return res instanceof Boolean b && b;
                }
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Не удалось вызвать ConstructorAPI.npcBuild напрямую, пробуем команду: " + e.getMessage());
        }
        // Безопасный fallback через команды Citizens + Constructor
        if (initiator != null) {
            Bukkit.dispatchCommand(initiator, "npc select " + npcId);
            Bukkit.dispatchCommand(initiator, "constructor load " + schematicName);
            Bukkit.dispatchCommand(initiator, "constructor build");
            return true;
        }
        return false;
    }

    public void tryAutoBuildOnFullCollect(BuildProject project) {
        if (!available || !plugin.getConfig().getBoolean("constructor.auto-build-on-100-percent", false)) return;
        if (project.getConstructorNpcId() < 0 || project.getConstructorSchematic() == null) return;
        startNpcBuild(project.getConstructorNpcId(), project.getConstructorSchematic(), null);
    }
}
