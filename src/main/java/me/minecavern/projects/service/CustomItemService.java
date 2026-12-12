package me.minecavern.projects.service;

import me.minecavern.projects.MineCavernProjectsPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.lang.reflect.Method;
import java.util.Locale;

/**
 * Универсальный адаптер кастомных предметов для:
 *  - CraftEngine (craftengine:<id>)
 *  - ItemsAdder  (itemsadder:<namespace:id>)
 *  - Nexo        (nexo:<id>)
 *  - Oraxen      (oraxen:<id>)
 *  - Vanilla     (vanilla:<MATERIAL>)
 * Работает через безопасную рефлексию и PDC — не требует жёстких compileOnly-зависимостей.
 */
public class CustomItemService {
    private final MineCavernProjectsPlugin plugin;
    private final boolean hasCraftEngine;
    private final boolean hasItemsAdder;
    private final boolean hasNexo;
    private final boolean hasOraxen;
    private Method ceIsCustomBlock;
    private Method ceGetCustomBlockState;

    public CustomItemService(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
        this.hasCraftEngine = Bukkit.getPluginManager().isPluginEnabled("CraftEngine");
        this.hasItemsAdder = Bukkit.getPluginManager().isPluginEnabled("ItemsAdder");
        this.hasNexo = Bukkit.getPluginManager().isPluginEnabled("Nexo");
        this.hasOraxen = Bukkit.getPluginManager().isPluginEnabled("Oraxen");
        if (hasCraftEngine) {
            try {
                Class<?> api = Class.forName("net.momirealms.craftengine.bukkit.api.CraftEngineBlocks");
                ceIsCustomBlock = api.getMethod("isCustomBlock", Block.class);
                ceGetCustomBlockState = api.getMethod("getCustomBlockState", Block.class);
            } catch (Exception ignored) {
            }
        }
    }

    /** Detects a CraftEngine custom block in the world (for zone scans). */
    public String identifyBlock(Block block) {
        if (block == null || !hasCraftEngine || ceIsCustomBlock == null || ceGetCustomBlockState == null) return null;
        try {
            Object custom = ceIsCustomBlock.invoke(null, block);
            if (!(custom instanceof Boolean b) || !b) return null;
            Object state = ceGetCustomBlockState.invoke(null, block);
            if (state == null) return null;
            Object holder = state.getClass().getMethod("owner").invoke(state);
            Object definition = holder.getClass().getMethod("value").invoke(holder);
            Object key = definition.getClass().getMethod("id").invoke(definition);
            return key != null ? "craftengine:" + key.toString().toLowerCase(Locale.ROOT) : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    /** Weighted guild value configured in BobLitematics config. */
    public double guildValue(String itemKey) {
        if (itemKey == null || !plugin.getConfig().getBoolean("custom-block-bonuses.guild-value.enabled", true)) return 0.0;
        double fallback = plugin.getConfig().getDouble("custom-block-bonuses.guild-value.default", 1.0);
        var values = plugin.getConfig().getConfigurationSection("custom-block-bonuses.guild-value.blocks");
        return values != null ? values.getDouble(itemKey, fallback) : fallback;
    }

    public String getActiveProvidersSummary() {
        StringBuilder sb = new StringBuilder();
        if (hasCraftEngine) sb.append("CraftEngine ");
        if (hasItemsAdder) sb.append("ItemsAdder ");
        if (hasNexo) sb.append("Nexo ");
        if (hasOraxen) sb.append("Oraxen ");
        return sb.isEmpty() ? "Vanilla-only" : sb.toString().trim();
    }

    /**
     * Возвращает канонический ключ предмета (например, "craftengine:minecavern:opal" или "vanilla:DEEPSLATE").
     */
    public String identify(ItemStack item) {
        if (item == null || item.getType().isAir()) return null;

        if (hasCraftEngine) {
            String ce = tryCraftEngineId(item);
            if (ce != null) return "craftengine:" + ce;
        }
        if (hasItemsAdder) {
            String ia = tryItemsAdderId(item);
            if (ia != null) return "itemsadder:" + ia;
        }
        if (hasNexo) {
            String nx = tryNexoId(item);
            if (nx != null) return "nexo:" + nx;
        }
        if (hasOraxen) {
            String ox = tryOraxenId(item);
            if (ox != null) return "oraxen:" + ox;
        }
        return "vanilla:" + item.getType().name();
    }

    public boolean isVanilla(String key) {
        return key != null && key.startsWith("vanilla:");
    }

    public Material parseVanillaMaterial(String key) {
        if (key == null) return null;
        String raw = key.startsWith("vanilla:") ? key.substring(8) : key;
        return Material.matchMaterial(raw);
    }

    public String prettyName(String key) {
        if (key == null) return "UNKNOWN";
        if (key.startsWith("vanilla:")) return key.substring(8);
        return key;
    }

    public ItemStack buildDisplayIcon(String key, ItemStack cachedCustomIcon) {
        if (cachedCustomIcon != null && !cachedCustomIcon.getType().isAir()) {
            ItemStack clone = cachedCustomIcon.clone();
            clone.setAmount(1);
            return clone;
        }
        Material mat = parseVanillaMaterial(key);
        if (mat != null && mat.isItem()) return new ItemStack(mat);
        return new ItemStack(Material.AMETHYST_SHARD);
    }

    private String tryCraftEngineId(ItemStack item) {
        try {
            Class<?> api = Class.forName("net.momirealms.craftengine.bukkit.api.CraftEngineItems");
            Method m = api.getMethod("getCustomItemId", ItemStack.class);
            Object res = m.invoke(null, item);
            if (res != null) return res.toString().toLowerCase(Locale.ROOT);
        } catch (Exception ignored) {
        }
        // Fallback через PDC-ключ craftengine:id
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            PersistentDataContainer pdc = meta.getPersistentDataContainer();
            for (NamespacedKey k : pdc.getKeys()) {
                if (k.getNamespace().equals("craftengine") && k.getKey().equals("id")) {
                    String val = pdc.get(k, PersistentDataType.STRING);
                    if (val != null) return val.toLowerCase(Locale.ROOT);
                }
            }
        }
        return null;
    }

    private String tryItemsAdderId(ItemStack item) {
        try {
            Class<?> cs = Class.forName("dev.lone.itemsadder.api.CustomStack");
            Method byItem = cs.getMethod("byItemStack", ItemStack.class);
            Object stack = byItem.invoke(null, item);
            if (stack != null) {
                Object id = cs.getMethod("getNamespacedID").invoke(stack);
                if (id != null) return id.toString().toLowerCase(Locale.ROOT);
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private String tryNexoId(ItemStack item) {
        try {
            Class<?> api = Class.forName("com.nexomc.nexo.api.NexoItems");
            Object id = api.getMethod("idFromItem", ItemStack.class).invoke(null, item);
            if (id != null) return id.toString().toLowerCase(Locale.ROOT);
        } catch (Exception ignored) {
        }
        return null;
    }

    private String tryOraxenId(ItemStack item) {
        try {
            Class<?> api = Class.forName("io.th0rgal.oraxen.api.OraxenItems");
            Object id = api.getMethod("getIdByItem", ItemStack.class).invoke(null, item);
            if (id != null) return id.toString().toLowerCase(Locale.ROOT);
        } catch (Exception ignored) {
        }
        return null;
    }
}
