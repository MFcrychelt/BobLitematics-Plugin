package me.minecavern.projects.service;

import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.model.*;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.type.WallSign;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.DoubleChestInventory;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Ядро Умного склада (Этап 1 v19.0):
 * - Якорные таблички [bob] (оба синтаксиса) + режимы SINGLE / ROW / -> / <- / WALL
 * - Алгоритм BFS с лимитом, DoubleChest приоритетом и правилом «Нейтрального блока» на стыках
 * - Жезл склада (2 клика отрезком, Shift+ПКМ BFS авто-захват ряда, ЛКМ отладка)
 * - Фильтр мусора (REJECT_DROP / IGNORE_LOG / OFF) + аудит контейнера через CoreProtect
 */
public class SmartStorageService implements Listener {
    private static final BlockFace[] CARDINALS = {BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST};
    private static final BlockFace[] ALL_6 = {BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST, BlockFace.UP, BlockFace.DOWN};

    private final MineCavernProjectsPlugin plugin;
    private final NamespacedKey wandProjectKey;
    private final NamespacedKey wandCategoryKey;
    private final Map<UUID, Location> wandFirstPoint = new ConcurrentHashMap<>();

    public SmartStorageService(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
        this.wandProjectKey = new NamespacedKey(plugin, "bob_storage_wand_proj");
        this.wandCategoryKey = new NamespacedKey(plugin, "bob_storage_wand_cat");
    }

    public boolean isValidStorageContainer(Block b) {
        if (b == null) return false;
        Material m = b.getType();
        // Исключаем шалкеры согласно ТЗ!
        return m == Material.CHEST || m == Material.TRAPPED_CHEST || m == Material.BARREL;
    }

    public boolean canConfigureStorage(BuildProject p, Player player) {
        if (p == null || player == null) return false;
        if (p.canManage(player)) return true;
        ProjectRole role = p.getRole(player);
        return role == ProjectRole.SUPPLIER;
    }

    // =========================================================================
    // 1. ПРЕСЕТЫ И КАТЕГОРИИ РЕСУРСОВ
    // =========================================================================
    public StorageCategory createCategoryWithPreset(BuildProject project, String displayName, String preset) {
        String id = displayName.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-zа-яё0-9_-]", "_");
        if (id.isBlank()) id = "cat_" + (project.getStorageRegistry().getCategories().size() + 1);

        boolean allProj = "ALL_PROJECT".equalsIgnoreCase(preset);
        Material icon = switch (preset != null ? preset.toUpperCase(Locale.ROOT) : "EMPTY") {
            case "WOOD" -> Material.OAK_LOG;
            case "STONE" -> Material.DEEPSLATE_BRICKS;
            case "DYES" -> Material.RED_DYE;
            case "ALL_PROJECT" -> Material.SCAFFOLDING;
            default -> Material.CHEST;
        };

        StorageCategory cat = new StorageCategory(id, displayName.trim(), icon, allProj);
        if ("WOOD".equalsIgnoreCase(preset)) {
            for (Material m : Material.values()) {
                if (!m.isItem()) continue;
                String n = m.name();
                if (n.endsWith("_LOG") || n.endsWith("_WOOD") || n.endsWith("_PLANKS") || n.endsWith("_STEM")
                        || n.endsWith("_HYPHAE") || n.endsWith("_FENCE") || n.endsWith("_DOOR") || n.endsWith("_TRAPDOOR")
                        || (n.contains("OAK") || n.contains("SPRUCE") || n.contains("BIRCH") || n.contains("JUNGLE")
                        || n.contains("ACACIA") || n.contains("MANGROVE") || n.contains("CHERRY") || n.contains("BAMBOO"))) {
                    if (m.isBlock()) cat.getAllowedItemKeys().add("vanilla:" + m.name());
                }
            }
        } else if ("STONE".equalsIgnoreCase(preset)) {
            for (Material m : Material.values()) {
                if (!m.isItem() || !m.isBlock()) continue;
                String n = m.name();
                if (n.contains("STONE") || n.contains("DEEPSLATE") || n.contains("TUFF") || n.contains("ANDESITE")
                        || n.contains("GRANITE") || n.contains("DIORITE") || n.contains("BRICK") || n.contains("BASALT")) {
                    cat.getAllowedItemKeys().add("vanilla:" + m.name());
                }
            }
        } else if ("DYES".equalsIgnoreCase(preset)) {
            for (Material m : Material.values()) {
                if (!m.isItem()) continue;
                String n = m.name();
                if (n.endsWith("_DYE") || n.endsWith("_WOOL") || n.endsWith("_CONCRETE")
                        || n.endsWith("_TERRACOTTA") || n.endsWith("_STAINED_GLASS")) {
                    cat.getAllowedItemKeys().add("vanilla:" + m.name());
                }
            }
        }

        project.getStorageRegistry().getCategories().put(cat.getId(), cat);
        return cat;
    }

    // =========================================================================
    // 2. ЖЕЗЛ СКЛАДА (РАЗМЕТЧИК + ОТЛАДЧИК)
    // =========================================================================
    /** CE-предмет «Жезл Строителя»: id и модель из CraftEngine-пака minecavern. */
    private static final String WAND_CE_ID = "minecavern:builders_wand";
    private static final NamespacedKey WAND_ITEM_MODEL = NamespacedKey.fromString(WAND_CE_ID);

    public void giveStorageWand(Player player, BuildProject project, String categoryId) {
        StorageCategory cat = project.getStorageRegistry().getCategory(categoryId);
        if (cat == null) {
            cat = createCategoryWithPreset(project, "Стройка", "ALL_PROJECT");
        }
        ItemStack wand = createCraftEngineWand(player);
        if (wand == null) {
            wand = new ItemStack(Material.BLAZE_ROD);
        }
        applyWandTag(wand, project, cat);
        player.getInventory().addItem(wand);
        player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAGE + "Выдан Жезл склада для категории «" + cat.getDisplayName() + "»!");
    }

    /**
     * Собирает настоящий CE-предмет minecavern:builders_wand (текстура/item_model из CraftEngine),
     * если CraftEngine загружен. Иначе null — вызывающий возьмёт обычный blaze_rod.
     */
    private ItemStack createCraftEngineWand(Player player) {
        try {
            Class<?> api = Class.forName("net.momirealms.craftengine.bukkit.api.CraftEngineItems");
            Object definition = api.getMethod("byId", String.class).invoke(null, WAND_CE_ID);
            if (definition != null) {
                Object built = definition.getClass().getMethod("buildBukkitItem", Player.class).invoke(definition, player);
                if (built instanceof ItemStack stack) return stack.clone();
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** Имя, лор, метки проекта/категории и модель CE-жезла. */
    private void applyWandTag(ItemStack wand, BuildProject project, StorageCategory cat) {
        ItemMeta meta = wand.getItemMeta();
        if (meta == null) return;
        meta.setDisplayName(me.minecavern.projects.util.BobTheme.SAGE + "Жезл склада: " + me.minecavern.projects.util.BobTheme.COPPER + cat.getDisplayName());
        meta.setLore(List.of(
                me.minecavern.projects.util.BobTheme.SLATE + "Проект: " + me.minecavern.projects.util.BobTheme.IVORY + project.getDisplayName(),
                me.minecavern.projects.util.BobTheme.SLATE + "Категория: " + me.minecavern.projects.util.BobTheme.SAGE + cat.getDisplayName(),
                "",
                me.minecavern.projects.util.BobTheme.SAND + "▸ ПКМ (2 клика)" + me.minecavern.projects.util.BobTheme.SLATE + " — разметить отрезок/стену сундуков",
                me.minecavern.projects.util.BobTheme.SAND + "▸ Shift + ПКМ" + me.minecavern.projects.util.BobTheme.SLATE + " — авто-захват всего ряда (BFS)",
                me.minecavern.projects.util.BobTheme.SAND + "▸ ЛКМ по воздуху" + me.minecavern.projects.util.BobTheme.SLATE + " — вкл/выкл отладку (частицы)",
                me.minecavern.projects.util.BobTheme.CHARCOAL + "Выбросьте (Q), чтобы убрать жезл"
        ));
        meta.addItemFlags(ItemFlag.values());
        meta.getPersistentDataContainer().set(wandProjectKey, PersistentDataType.STRING, project.getId());
        meta.getPersistentDataContainer().set(wandCategoryKey, PersistentDataType.STRING, cat.getId());
        if (WAND_ITEM_MODEL != null) meta.setItemModel(WAND_ITEM_MODEL);
        wand.setItemMeta(meta);
    }

    /** Жезл склада: выданный плагином (метка проекта) или скрафченный minecavern:builders_wand из CE. */
    public boolean isStorageWand(ItemStack item) {
        if (item == null || item.getType() != Material.BLAZE_ROD || !item.hasItemMeta()) return false;
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return false;
        if (meta.getPersistentDataContainer().has(wandProjectKey, PersistentDataType.STRING)) return true;
        if (meta.hasItemModel() && meta.getItemModel() != null && WAND_CE_ID.equals(meta.getItemModel().toString())) return true;
        return WAND_CE_ID.equals(craftEngineId(item));
    }

    private String craftEngineId(ItemStack item) {
        try {
            Class<?> api = Class.forName("net.momirealms.craftengine.bukkit.api.CraftEngineItems");
            Object id = api.getMethod("getCustomItemId", ItemStack.class).invoke(null, item);
            return id == null ? null : id.toString();
        } catch (Throwable t) {
            return null;
        }
    }

    /** Проект для ещё не привязанного (скрафченного) жезла. */
    private BuildProject resolveWandProject(Player player) {
        for (BuildProject p : plugin.getProjectManager().findProjectsContaining(player.getLocation())) {
            if (canConfigureStorage(p, player)) return p;
        }
        BuildProject single = null;
        for (BuildProject p : plugin.getProjectManager().getProjects()) {
            if (!canConfigureStorage(p, player)) continue;
            if (single != null) return null;
            single = p;
        }
        return single;
    }

    @EventHandler
    public void onWandDrop(PlayerDropItemEvent event) {
        ItemStack dropped = event.getItemDrop().getItemStack();
        ItemMeta meta = dropped.getItemMeta();
        boolean bound = meta != null && meta.getPersistentDataContainer().has(wandProjectKey, PersistentDataType.STRING);
        if (bound && isStorageWand(dropped)) {
            event.getItemDrop().remove();
            wandFirstPoint.remove(event.getPlayer().getUniqueId());
            event.getPlayer().sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SLATE + "Жезл склада убран.");
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        wandFirstPoint.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onWandUse(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        ItemStack item = event.getItem();
        if (!isStorageWand(item)) return;

        Player player = event.getPlayer();
        var pdc = item.getItemMeta().getPersistentDataContainer();
        String pid = pdc.get(wandProjectKey, PersistentDataType.STRING);
        String cid = pdc.get(wandCategoryKey, PersistentDataType.STRING);
        BuildProject project = pid != null ? plugin.getProjectManager().getProject(pid) : null;
        if (project != null && !canConfigureStorage(project, player)) return;
        if (project == null) {
            // Скрафченный minecavern:builders_wand без меток — привязываем к проекту на месте
            project = resolveWandProject(player);
            if (project == null) {
                player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL
                        + "Жезл не привязан: встаньте в зону стройки или используйте /bob storage mark <id> <категория>.");
                return;
            }
            StorageCategory bound = resolveOrAutoCreateCategory(project, "Стройка");
            applyWandTag(item, project, bound);
            player.getInventory().setItemInMainHand(item);
            cid = bound.getId();
            player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAGE
                    + "Жезл склада привязан: «" + project.getDisplayName() + "» / «" + bound.getDisplayName() + "».");
        }

        event.setCancelled(true);
        Action act = event.getAction();

        if (act == Action.LEFT_CLICK_AIR || act == Action.LEFT_CLICK_BLOCK) {
            plugin.getStorageDebugVisualizer().toggle(player, project);
            return;
        }

        if (act == Action.RIGHT_CLICK_BLOCK && event.getClickedBlock() != null) {
            Block b = event.getClickedBlock();
            if (!isValidStorageContainer(b)) {
                player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAND + "Кликайте по сундукам или бочкам (шалкеры не привязываются).");
                return;
            }
            StorageRegistry reg = project.getStorageRegistry();
            StorageCategory cat = reg.getCategory(cid);
            if (cat == null) {
                player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "Категория '" + cid + "' не найдена.");
                return;
            }

            if (player.isSneaking()) {
                // Shift + ПКМ -> Авто-захват всего примыкающего ряда (BFS)
                String aid = "wand_" + b.getX() + "_" + b.getY() + "_" + b.getZ();
                StorageAnchor anchor = new StorageAnchor(aid, cat.getId(), b.getWorld().getName(),
                        b.getX(), b.getY(), b.getZ(), null, null, null, StorageAnchor.AnchorMode.ROW, BlockFace.NORTH);
                reg.getAnchors().put(aid, anchor);
                int count = recalculateAnchorBFS(project, anchor, true);
                plugin.getProjectManager().saveAll();
                player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.2f);
                player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "Авто-захват ряда: привязано " + count
                        + " конт. к категории «" + cat.getDisplayName() + "»!");
                return;
            }

            // 2 клика отрезком (или снятие метки при повторном клике на тот же контейнер)
            Location first = wandFirstPoint.remove(player.getUniqueId());
            if (first == null || !first.getWorld().equals(b.getWorld()) || first.distanceSquared(b.getLocation()) > 4096) {
                wandFirstPoint.put(player.getUniqueId(), b.getLocation());
                player.spigot().sendMessage(ChatMessageType.ACTION_BAR,
                        TextComponent.fromLegacyText("§aТочка 1 выбрана (" + b.getX() + ", " + b.getY() + ", " + b.getZ() + ") — кликните по конечному сундуку ряда!"));
                return;
            }

            int minX = Math.min(first.getBlockX(), b.getX()), maxX = Math.max(first.getBlockX(), b.getX());
            int minY = Math.min(first.getBlockY(), b.getY()), maxY = Math.max(first.getBlockY(), b.getY());
            int minZ = Math.min(first.getBlockZ(), b.getZ()), maxZ = Math.max(first.getBlockZ(), b.getZ());

            // Если кликнули дважды по одному сундуку — переключаем (привязать / отвязать)
            if (minX == maxX && minY == maxY && minZ == maxZ) {
                String ck = StorageRegistry.coordKey(b);
                String existingAid = reg.getBlockToAnchor().remove(ck);
                if (existingAid != null) {
                    StorageAnchor old = reg.getAnchors().get(existingAid);
                    if (old != null) {
                        old.getBoundCoords().remove(ck);
                        if (old.getBoundCoords().isEmpty()) reg.getAnchors().remove(existingAid);
                    }
                    plugin.getProjectManager().saveAll();
                    player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAND + "Контейнер отвязан от склада.");
                    return;
                }
            }

            String aid = "seg_" + minX + "_" + minY + "_" + minZ;
            StorageAnchor anchor = new StorageAnchor(aid, cat.getId(), b.getWorld().getName(),
                    minX, minY, minZ, null, null, null, StorageAnchor.AnchorMode.MANUAL, BlockFace.NORTH);
            int added = 0;
            for (int x = minX; x <= maxX && added < reg.getMaxRowLength(); x++) {
                for (int y = minY; y <= maxY && added < reg.getMaxRowLength(); y++) {
                    for (int z = minZ; z <= maxZ && added < reg.getMaxRowLength(); z++) {
                        Block cur = b.getWorld().getBlockAt(x, y, z);
                        if (!isValidStorageContainer(cur)) continue;
                        bindBlockWithDoubleChest(cur, anchor, reg);
                        added++;
                    }
                }
            }
            if (added > 0) {
                reg.getAnchors().put(aid, anchor);
                reg.rebuildBlockIndex();
                plugin.getProjectManager().saveAll();
                player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.3f);
                player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "Размечено контейнеров: " + anchor.getBoundCoords().size()
                        + " → категория «" + cat.getDisplayName() + "»!");
            }
        }
    }

    // =========================================================================
    // 3. ЯКОРНЫЕ ТАБЛИЧКИ [bob] (SignChangeEvent)
    // =========================================================================
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSignChange(SignChangeEvent event) {
        Block signBlock = event.getBlock();
        BlockData bd = signBlock.getBlockData();
        if (!(bd instanceof WallSign wallSign)) return;

        String l0 = cleanLine(event.getLine(0));
        String l1 = cleanLine(event.getLine(1));
        String l2 = cleanLine(event.getLine(2));

        boolean format1 = l0.equalsIgnoreCase("[bob]") || l0.equalsIgnoreCase("bob");
        boolean format2 = !format1 && (l1.equalsIgnoreCase("[bob]") || l1.equalsIgnoreCase("bob"));
        if (!format1 && !format2) return;

        String rawGroup = format1 ? l1 : l0;
        if (rawGroup.isBlank()) rawGroup = "Стройка";

        BlockFace facing = wallSign.getFacing();
        Block anchorBlock = signBlock.getRelative(facing.getOppositeFace());
        Player player = event.getPlayer();

        if (!isValidStorageContainer(anchorBlock)) {
            player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "Табличку [bob] нужно вешать на сундук или бочку (шалкеры не поддерживаются).");
            return;
        }

        List<BuildProject> projects = plugin.getProjectManager().findProjectsContaining(anchorBlock.getLocation());
        if (projects.isEmpty()) {
            player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "Контейнер находится вне зоны активного проекта.");
            return;
        }
        BuildProject project = projects.get(0);
        if (!canConfigureStorage(project, player)) {
            player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "Размечать склад могут только Прораб, Снабженец, Помощник или Главный строитель.");
            return;
        }

        StorageRegistry reg = project.getStorageRegistry();
        StorageCategory cat = resolveOrAutoCreateCategory(project, rawGroup);

        StorageAnchor.AnchorMode mode = parseSignMode(l2);
        String anchorCk = StorageRegistry.coordKey(anchorBlock);

        // Если контейнер уже входил в другой ряд A — новая табличка служит жёстким барьером и делит ряд!
        String prevAid = reg.getBlockToAnchor().get(anchorCk);
        StorageAnchor oldAnchor = prevAid != null ? reg.getAnchors().get(prevAid) : null;

        String aid = "sign_" + anchorBlock.getX() + "_" + anchorBlock.getY() + "_" + anchorBlock.getZ();
        StorageAnchor newAnchor = new StorageAnchor(aid, cat.getId(), anchorBlock.getWorld().getName(),
                anchorBlock.getX(), anchorBlock.getY(), anchorBlock.getZ(),
                signBlock.getX(), signBlock.getY(), signBlock.getZ(), mode, facing);

        reg.getConflictBlocks().remove(anchorCk);
        reg.getAnchors().put(aid, newAnchor);
        // Сначала резервируем якорь B в индексе, чтобы пересчёт старого ряда A упёрся в него!
        reg.getBlockToAnchor().put(anchorCk, aid);

        if (oldAnchor != null && !oldAnchor.getAnchorId().equals(aid)) {
            recalculateAnchorBFS(project, oldAnchor, false);
        }
        int count = recalculateAnchorBFS(project, newAnchor, false);
        reg.rebuildBlockIndex();
        plugin.getProjectManager().saveAll();

        // Красим табличку для визуального подтверждения!
        if (format1) {
            event.setLine(0, me.minecavern.projects.util.BobTheme.EMERALD + "[bob]");
            event.setLine(1, me.minecavern.projects.util.BobTheme.IVORY + cat.getDisplayName());
        } else {
            event.setLine(0, me.minecavern.projects.util.BobTheme.IVORY + cat.getDisplayName());
            event.setLine(1, me.minecavern.projects.util.BobTheme.EMERALD + "[bob]");
        }
        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.25f);
        player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "Склад привязан: категория «" + cat.getDisplayName()
                + "» (" + mode.name() + ", контейнеров: " + count + ").");
    }

    private StorageCategory resolveOrAutoCreateCategory(BuildProject project, String rawGroup) {
        StorageCategory existing = project.getStorageRegistry().getCategory(rawGroup);
        if (existing != null) return existing;
        String low = rawGroup.toLowerCase(Locale.ROOT);
        if (low.contains("стройк") || low.equals("all") || low.equals("все")) {
            return createCategoryWithPreset(project, rawGroup, "ALL_PROJECT");
        }
        if (low.contains("дерев") || low.contains("wood")) {
            return createCategoryWithPreset(project, rawGroup, "WOOD");
        }
        if (low.contains("красит") || low.contains("dye")) {
            return createCategoryWithPreset(project, rawGroup, "DYES");
        }
        if (low.contains("камен") || low.contains("stone")) {
            return createCategoryWithPreset(project, rawGroup, "STONE");
        }
        StorageCategory custom = createCategoryWithPreset(project, rawGroup, "EMPTY");
        // Если написали конкретный материал (напр. BIRCH_LOG или берёза), пробуем подобрать ванильные совпадения
        Material direct = Material.matchMaterial(rawGroup.toUpperCase(Locale.ROOT).replace(' ', '_'));
        if (direct != null && direct.isItem()) {
            custom.setIcon(direct);
            custom.getAllowedItemKeys().add("vanilla:" + direct.name());
        } else if (low.contains("берёз") || low.contains("берез")) {
            custom.setIcon(Material.BIRCH_LOG);
            for (Material m : Material.values()) {
                if (m.isItem() && m.name().contains("BIRCH")) custom.getAllowedItemKeys().add("vanilla:" + m.name());
            }
        } else if (low.contains("красн")) {
            custom.setIcon(Material.RED_DYE);
            custom.getAllowedItemKeys().add("vanilla:RED_DYE");
        }
        return custom;
    }

    private StorageAnchor.AnchorMode parseSignMode(String line) {
        String low = line == null ? "" : line.trim().toLowerCase(Locale.ROOT);
        if (low.equals("->") || low.equals("право") || low.equals("right")) return StorageAnchor.AnchorMode.ROW_RIGHT;
        if (low.equals("<-") || low.equals("лево") || low.equals("left")) return StorageAnchor.AnchorMode.ROW_LEFT;
        if (low.equals("ряд") || low.equals("row") || low.equals("<->")) return StorageAnchor.AnchorMode.ROW;
        if (low.equals("стена") || low.equals("wall")) return StorageAnchor.AnchorMode.WALL;
        return StorageAnchor.AnchorMode.SINGLE;
    }

    // =========================================================================
    // 4. АЛГОРИТМ BFS ОБХОДА РЯДА И СТЕНЫ + КОНФЛИКТЫ (Paper & Folia Safe)
    // =========================================================================
    public int recalculateAnchorBFS(BuildProject project, StorageAnchor anchor, boolean wandAllHorizontal) {
        StorageRegistry reg = project.getStorageRegistry();
        World w = Bukkit.getWorld(anchor.getWorldName());
        if (w == null) return 0;

        // Снимаем старые привязки этого якоря
        for (String oldCk : anchor.getBoundCoords()) {
            reg.getBlockToAnchor().remove(oldCk, anchor.getAnchorId());
        }
        anchor.getBoundCoords().clear();

        Block start = w.getBlockAt(anchor.getAnchorX(), anchor.getAnchorY(), anchor.getAnchorZ());
        if (!isValidStorageContainer(start)) return 0;

        int maxCap = reg.getMaxRowLength();
        bindBlockWithDoubleChest(start, anchor, reg);
        if (anchor.getMode() == StorageAnchor.AnchorMode.SINGLE) {
            return anchor.getBoundCoords().size();
        }

        List<BlockFace> allowedDirs = resolveDirections(anchor, start, wandAllHorizontal);
        Queue<Block> queue = new ArrayDeque<>();
        Set<String> visited = new HashSet<>(anchor.getBoundCoords());
        queue.add(start);

        while (!queue.isEmpty() && anchor.getBoundCoords().size() < maxCap) {
            Block cur = queue.poll();
            for (BlockFace dir : allowedDirs) {
                Block next = cur.getRelative(dir);
                String nck = StorageRegistry.coordKey(next);
                if (visited.contains(nck)) continue;
                visited.add(nck);

                if (!isValidStorageContainer(next)) continue;
                if (reg.getConflictBlocks().contains(nck)) continue;
                String ownerAid = reg.getBlockToAnchor().get(nck);
                if (ownerAid != null && !ownerAid.equals(anchor.getAnchorId())) continue;

                bindBlockWithDoubleChest(next, anchor, reg);
                queue.add(next);
                if (anchor.getBoundCoords().size() >= maxCap) break;
            }
        }
        return anchor.getBoundCoords().size();
    }

    private List<BlockFace> resolveDirections(StorageAnchor anchor, Block start, boolean wandAllHorizontal) {
        if (wandAllHorizontal) return List.of(CARDINALS);
        BlockFace f = anchor.getFacing();
        BlockFace back = f.getOppositeFace();
        BlockFace right = rotateRight(f);
        BlockFace left = right.getOppositeFace();

        return switch (anchor.getMode()) {
            case ROW_RIGHT -> List.of(right);
            case ROW_LEFT -> List.of(left);
            case ROW -> {
                if (isValidStorageContainer(start.getRelative(back))) yield List.of(back);
                yield List.of(left, right);
            }
            case WALL -> List.of(left, right, BlockFace.UP, BlockFace.DOWN);
            default -> List.of();
        };
    }

    private void bindBlockWithDoubleChest(Block b, StorageAnchor anchor, StorageRegistry reg) {
        String ck = StorageRegistry.coordKey(b);
        anchor.getBoundCoords().add(ck);
        reg.getBlockToAnchor().put(ck, anchor.getAnchorId());

        if (b.getState() instanceof Chest chest && chest.getInventory() instanceof DoubleChestInventory dci) {
            Location l1 = dci.getLeftSide().getLocation();
            Location l2 = dci.getRightSide().getLocation();
            if (l1 != null) {
                String k1 = StorageRegistry.coordKey(l1);
                anchor.getBoundCoords().add(k1);
                reg.getBlockToAnchor().put(k1, anchor.getAnchorId());
            }
            if (l2 != null) {
                String k2 = StorageRegistry.coordKey(l2);
                anchor.getBoundCoords().add(k2);
                reg.getBlockToAnchor().put(k2, anchor.getAnchorId());
            }
        }
    }

    // =========================================================================
    // 5. СОБЫТИЯ РАСШИРЕНИЯ, СУЖЕНИЯ И КОНФЛИКТОВ (O(1) + Нейтральный блок)
    // =========================================================================
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onContainerPlace(BlockPlaceEvent event) {
        Block placed = event.getBlockPlaced();
        if (!isValidStorageContainer(placed)) return;
        List<BuildProject> projects = plugin.getProjectManager().findProjectsContaining(placed.getLocation());
        if (projects.isEmpty()) return;

        BuildProject project = projects.get(0);
        StorageRegistry reg = project.getStorageRegistry();
        if (reg.getAnchors().isEmpty()) return;

        Player player = event.getPlayer();
        String ck = StorageRegistry.coordKey(placed);
        reg.getConflictBlocks().remove(ck);

        // 1. Приоритет второй половинки DoubleChest (общий физический инвентарь!)
        if (placed.getState() instanceof Chest chest && chest.getInventory() instanceof DoubleChestInventory dci) {
            Location l1 = dci.getLeftSide().getLocation();
            Location l2 = dci.getRightSide().getLocation();
            StorageAnchor partner = null;
            if (l1 != null && !StorageRegistry.coordKey(l1).equals(ck)) partner = reg.getAnchorAt(l1);
            if (partner == null && l2 != null && !StorageRegistry.coordKey(l2).equals(ck)) partner = reg.getAnchorAt(l2);
            if (partner != null) {
                bindBlockWithDoubleChest(placed, partner, reg);
                plugin.getProjectManager().saveAll();
                return;
            }
        }

        // 2. Проверяем соседние ряды/стены
        Set<String> touchedAnchors = new LinkedHashSet<>();
        for (BlockFace dir : ALL_6) {
            Block nb = placed.getRelative(dir);
            StorageAnchor a = reg.getAnchorAt(nb);
            if (a != null && a.getMode() != StorageAnchor.AnchorMode.SINGLE && a.getMode() != StorageAnchor.AnchorMode.MANUAL) {
                touchedAnchors.add(a.getAnchorId());
            }
        }

        if (touchedAnchors.size() == 1) {
            StorageAnchor anchor = reg.getAnchors().get(touchedAnchors.iterator().next());
            if (anchor != null && anchor.getBoundCoords().size() < reg.getMaxRowLength()) {
                bindBlockWithDoubleChest(placed, anchor, reg);
                plugin.getProjectManager().saveAll();
                StorageCategory cat = reg.getCategories().get(anchor.getCategoryId());
                String gName = cat != null ? cat.getDisplayName() : anchor.getCategoryId();
                player.spawnParticle(Particle.HAPPY_VILLAGER, placed.getX() + 0.5, placed.getY() + 1.1, placed.getZ() + 0.5, 5, 0.2, 0.1, 0.2, 0);
                player.spigot().sendMessage(ChatMessageType.ACTION_BAR,
                        TextComponent.fromLegacyText("§aКонтейнер добавлен в ряд «" + gName + "» (всего: " + anchor.getBoundCoords().size() + ")"));
            }
        } else if (touchedAnchors.size() > 1) {
            // Правило «Нейтрального блока»: не отменяем установку, но помечаем как конфликтный разделитель!
            reg.getConflictBlocks().add(ck);
            plugin.getProjectManager().saveAll();
            List<String> names = new ArrayList<>();
            for (String aid : touchedAnchors) {
                StorageAnchor a = reg.getAnchors().get(aid);
                if (a != null) {
                    StorageCategory cat = reg.getCategories().get(a.getCategoryId());
                    names.add("«" + (cat != null ? cat.getDisplayName() : a.getCategoryId()) + "»");
                }
            }
            player.spawnParticle(Particle.SMOKE, placed.getX() + 0.5, placed.getY() + 1.15, placed.getZ() + 0.5, 8, 0.15, 0.1, 0.15, 0.02);
            player.spigot().sendMessage(ChatMessageType.ACTION_BAR,
                    TextComponent.fromLegacyText("§fСтык рядов (" + String.join(" и ", names) + "): контейнер не привязан. Оставьте зазор или повесьте [bob]"));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onContainerOrSignBreak(BlockBreakEvent event) {
        Block broken = event.getBlock();
        List<BuildProject> projects = plugin.getProjectManager().findProjectsContaining(broken.getLocation());
        if (projects.isEmpty()) return;
        BuildProject project = projects.get(0);
        StorageRegistry reg = project.getStorageRegistry();
        String ck = StorageRegistry.coordKey(broken);

        // Защита помеченных контейнеров склада от случайного сноса обычным BUILDER
        if (reg.isProtectContainersFromBuilders() && reg.getBlockToAnchor().containsKey(ck)) {
            Player player = event.getPlayer();
            if (!canConfigureStorage(project, player)) {
                event.setCancelled(true);
                player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "Этот контейнер привязан к складу проекта. Сломать его может только Снабженец/Прораб.");
                return;
            }
        }

        handleBlockRemoved(project, broken);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onExplode(BlockExplodeEvent event) {
        for (Block b : event.blockList()) {
            List<BuildProject> projects = plugin.getProjectManager().findProjectsContaining(b.getLocation());
            if (!projects.isEmpty()) handleBlockRemoved(projects.get(0), b);
        }
    }

    private void handleBlockRemoved(BuildProject project, Block b) {
        StorageRegistry reg = project.getStorageRegistry();
        String ck = StorageRegistry.coordKey(b);
        boolean changed = reg.getConflictBlocks().remove(ck);

        // 1. Если сломали саму табличку [bob] — отвязываем весь её ряд
        for (Iterator<StorageAnchor> it = reg.getAnchors().values().iterator(); it.hasNext(); ) {
            StorageAnchor a = it.next();
            if (a.hasSign() && a.getWorldName().equalsIgnoreCase(b.getWorld().getName())
                    && a.getSignX() == b.getX() && a.getSignY() == b.getY() && a.getSignZ() == b.getZ()) {
                it.remove();
                changed = true;
            }
        }

        // 2. Если сломали контейнер внутри ряда — пересчитываем ряд от якоря (оторванный хвост отвязывается!)
        String aid = reg.getBlockToAnchor().remove(ck);
        if (aid != null) {
            StorageAnchor a = reg.getAnchors().get(aid);
            if (a != null) {
                a.getBoundCoords().remove(ck);
                if (a.getAnchorX() == b.getX() && a.getAnchorY() == b.getY() && a.getAnchorZ() == b.getZ()) {
                    reg.getAnchors().remove(aid);
                } else if (a.getMode() != StorageAnchor.AnchorMode.MANUAL) {
                    recalculateAnchorBFS(project, a, false);
                }
            }
            changed = true;
        }

        if (changed) {
            reg.rebuildBlockIndex();
            plugin.getProjectManager().saveAll();
        }
    }

    // =========================================================================
    // 6. ФИЛЬТР «МУСОРА» НА СКЛАДЕ + COREPROTECT АУДИТ
    // =========================================================================
    public String resolveEffectiveFilterMode(BuildProject project) {
        String local = project.getStorageRegistry().getTrashFilterMode();
        if (local == null || local.equalsIgnoreCase("INHERIT")) {
            return plugin.getConfig().getString("storage-filter.mode", "IGNORE_LOG").toUpperCase(Locale.ROOT);
        }
        return local.toUpperCase(Locale.ROOT);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onStorageContainerClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        Location loc = top.getLocation();
        if (loc == null) return;

        List<BuildProject> projects = plugin.getProjectManager().findProjectsContaining(loc);
        if (projects.isEmpty()) return;
        BuildProject project = projects.get(0);
        StorageRegistry reg = project.getStorageRegistry();
        StorageCategory cat = reg.getCategoryAt(loc);
        if (cat == null) return;

        String mode = resolveEffectiveFilterMode(project);
        if (!mode.equals("REJECT_DROP")) return;

        ItemStack incoming = null;
        if (event.getRawSlot() < top.getSize() && event.getCursor() != null && !event.getCursor().getType().isAir()) {
            incoming = event.getCursor();
        } else if (event.isShiftClick() && event.getRawSlot() >= top.getSize() && event.getCurrentItem() != null) {
            incoming = event.getCurrentItem();
        }
        if (incoming == null || incoming.getType().isAir()) return;

        String itemKey = plugin.getCustomItemService().identify(incoming);
        if (!cat.allows(itemKey, project, reg.isOnlyRequiredInSchematic())) {
            event.setCancelled(true);
            player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.6f, 0.7f);
            player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "В контейнер категории «" + cat.getDisplayName()
                    + "» нельзя класть " + plugin.getCustomItemService().prettyName(itemKey) + "!");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onStorageContainerDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        Location loc = top.getLocation();
        if (loc == null) return;

        List<BuildProject> projects = plugin.getProjectManager().findProjectsContaining(loc);
        if (projects.isEmpty()) return;
        BuildProject project = projects.get(0);
        StorageRegistry reg = project.getStorageRegistry();
        StorageCategory cat = reg.getCategoryAt(loc);
        if (cat == null) return;

        if (!resolveEffectiveFilterMode(project).equals("REJECT_DROP")) return;
        boolean touchesTop = event.getRawSlots().stream().anyMatch(s -> s < top.getSize());
        if (!touchesTop) return;

        String itemKey = plugin.getCustomItemService().identify(event.getOldCursor());
        if (!cat.allows(itemKey, project, reg.isOnlyRequiredInSchematic())) {
            event.setCancelled(true);
            player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "Этот предмет не подходит для категории «" + cat.getDisplayName() + "»!");
        }
    }

    /**
     * Проверяет, допустим ли предмет в контейнере для начисления очков (режим IGNORE_LOG логирует мусор в Журнал).
     */
    public boolean checkDepositAllowedForPoints(BuildProject project, Player player, Location containerLoc, String itemKey, int delta) {
        StorageRegistry reg = project.getStorageRegistry();
        StorageCategory cat = reg.getCategoryAt(containerLoc);
        if (cat == null) return true; // Непривязанный контейнер

        String mode = resolveEffectiveFilterMode(project);
        if (mode.equals("OFF")) return true;

        boolean allowed = cat.allows(itemKey, project, reg.isOnlyRequiredInSchematic());
        if (!allowed && delta > 0) {
            if (mode.equals("IGNORE_LOG")) {
                String pretty = plugin.getCustomItemService().prettyName(itemKey);
                project.addForemanNote("" + player.getName() + " положил мусор (" + pretty + " ×" + delta + ") в «" + cat.getDisplayName() + "»");
                player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAND + "Предмет " + pretty
                        + " не относится к категории «" + cat.getDisplayName() + "» — очки не начислены (записано в журнал).");
            }
            return false;
        }
        return true;
    }

    /**
     * Асинхронный аудит контейнера через CoreProtect: показывает, кто клал предметы в сундук (для поиска мусора).
     */
    public void auditTargetContainerWithCoreProtect(Player player, BuildProject project) {
        Block target = player.getTargetBlockExact(6);
        if (target == null || !isValidStorageContainer(target)) {
            player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAND + "Наведите прицел на сундук или бочку склада (до 6 блоков) и повторите.");
            return;
        }
        if (!plugin.getCoreProtectHook().isAvailable()) {
            player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "CoreProtect не подключён — аудит контейнера недоступен.");
            return;
        }
        StorageCategory cat = project.getStorageRegistry().getCategoryAt(target.getLocation());
        String catName = cat != null ? cat.getDisplayName() : "Не привязан";
        player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAGE + "Проверка истории сундука («" + catName + "») через CoreProtect...");

        final Location loc = target.getLocation();
        plugin.getScheduler().runAsync(() -> {
            try {
                org.bukkit.plugin.Plugin cpPlugin = Bukkit.getPluginManager().getPlugin("CoreProtect");
                if (cpPlugin == null) return;
                Object api = cpPlugin.getClass().getMethod("getAPI").invoke(cpPlugin);
                if (api == null) return;
                @SuppressWarnings("unchecked")
                List<String[]> rows = (List<String[]>) api.getClass()
                        .getMethod("blockLookup", Block.class, int.class)
                        .invoke(api, loc.getBlock(), 86400 * 7);
                List<String> summary = new ArrayList<>();
                if (rows != null) {
                    var parseMethod = api.getClass().getMethod("parseResult", String[].class);
                    for (int i = 0; i < Math.min(rows.size(), 10); i++) {
                        Object pr = parseMethod.invoke(api, (Object) rows.get(i));
                        String who = String.valueOf(pr.getClass().getMethod("getPlayer").invoke(pr));
                        String actionStr = String.valueOf(pr.getClass().getMethod("getActionString").invoke(pr));
                        Object mat = pr.getClass().getMethod("getType").invoke(pr);
                        summary.add(me.minecavern.projects.util.BobTheme.SLATE + "▪ " + me.minecavern.projects.util.BobTheme.IVORY + who + me.minecavern.projects.util.BobTheme.SLATE + " — " + actionStr + " " + me.minecavern.projects.util.BobTheme.SAND + mat);
                    }
                }
                plugin.getScheduler().runGlobal(() -> {
                    if (!player.isOnline()) return;
                    if (summary.isEmpty()) {
                        player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SLATE + "За последние 7 дней записей по этому контейнеру нет.");
                    } else {
                        player.sendMessage(me.minecavern.projects.util.BobTheme.SAGE + "═══ Аудит контейнера («" + catName + "») ═══");
                        for (String line : summary) player.sendMessage(line);
                    }
                });
            } catch (Exception e) {
                plugin.getScheduler().runGlobal(() ->
                        player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "Ошибка запроса CoreProtect: " + e.getMessage()));
            }
        });
    }

    private static BlockFace rotateRight(BlockFace f) {
        return switch (f) {
            case NORTH -> BlockFace.EAST;
            case EAST -> BlockFace.SOUTH;
            case SOUTH -> BlockFace.WEST;
            case WEST -> BlockFace.NORTH;
            default -> BlockFace.EAST;
        };
    }

    private static String cleanLine(String s) {
        return s == null ? "" : ChatColor.stripColor(s).trim();
    }
}
