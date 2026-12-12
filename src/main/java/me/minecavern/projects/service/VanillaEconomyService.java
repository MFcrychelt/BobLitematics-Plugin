package me.minecavern.projects.service;

import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.model.BarterContract;
import me.minecavern.projects.model.BuildProject;
import me.minecavern.projects.model.BuilderStat;
import me.minecavern.projects.model.StorageRegistry;
import net.md_5.bungee.api.ChatColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Ванильная физическая экономика (Этап 2 v19.0):
 * 1) Физический Эскроу-сейф (Сундук фонда): игроки кладут алмазы/блоки/руду —
 *    защита от кражи, воронок, взрывов и поршней; выплата Топ-3 при завершении; возврат вкладчикам при удалении.
 * 2) Физическая Биржа Поставок (Бартерные контракты): прораб резервирует реальные алмазы/предметы,
 *    а добытчик автоматически получает их в инвентарь или /bob claim при сдаче ресурсов на склад.
 */
public class VanillaEconomyService implements Listener {
    private final MineCavernProjectsPlugin plugin;
    private final Map<UUID, Map<Material, Integer>> openSafeSnapshots = new ConcurrentHashMap<>();
    private final Map<String, UUID> safeLabels = new ConcurrentHashMap<>();

    public VanillaEconomyService(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
    }

    public double getDiamondValue(Material mat) {
        if (mat == null) return 0.0;
        var sec = plugin.getConfig().getConfigurationSection("economy.vanilla-currency-values");
        if (sec != null && sec.contains(mat.name())) {
            return sec.getDouble(mat.name(), 0.0);
        }
        return switch (mat) {
            case DIAMOND -> 1.0;
            case DIAMOND_BLOCK -> 9.0;
            case DIAMOND_ORE, DEEPSLATE_DIAMOND_ORE -> 2.0;
            case NETHERITE_INGOT -> 16.0;
            case EMERALD_BLOCK -> 3.0;
            default -> 0.0;
        };
    }

    public boolean isValidCurrencyItem(ItemStack item) {
        return item != null && !item.getType().isAir() && getDiamondValue(item.getType()) > 0.0;
    }

    public BuildProject findProjectBySafeLocation(Location loc) {
        if (loc == null || loc.getWorld() == null) return null;
        String ck = StorageRegistry.coordKey(loc);
        for (BuildProject p : plugin.getProjectManager().getProjects()) {
            if (ck.equals(p.getEscrowSafeCoordKey())) return p;
        }
        return null;
    }

    public boolean bindEscrowSafe(BuildProject project, Player player, Block target) {
        if (project == null || target == null) return false;
        if (!(target.getState() instanceof Container)) {
            player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "Наведите прицел на сундук или бочку, чтобы сделать его Сейфом фонда!");
            return false;
        }
        BuildProject other = findProjectBySafeLocation(target.getLocation());
        if (other != null && !other.getId().equals(project.getId())) {
            player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "Этот сундук уже привязан как Сейф фонда другого проекта!");
            return false;
        }
        project.setEscrowSafeCoordKey(StorageRegistry.coordKey(target));
        spawnOrUpdateSafeLabel(project, target.getLocation());
        plugin.getProjectManager().saveAll();
        project.addJournalEntry("ECONOMY", player.getName() + " установил Физический Сейф фонда (" + target.getX() + ", " + target.getY() + ", " + target.getZ() + ")");
        player.playSound(player.getLocation(), Sound.BLOCK_CHEST_LOCKED, 0.8f, 1.1f);
        player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "Сейф фонда проекта «" + project.getDisplayName()
                + "» привязан! Игроки могут класть туда алмазы — изъятие и снос заблокированы.");
        return true;
    }

    public void spawnOrUpdateSafeLabel(BuildProject project, Location blockLoc) {
        removeSafeLabel(project.getId());
        if (blockLoc == null || blockLoc.getWorld() == null) return;
        Location labelLoc = blockLoc.clone().add(0.5, 1.45, 0.5);
        String cleanName = org.bukkit.ChatColor.stripColor(project.getDisplayName());
        String txt = ChatColor.of("#E09145") + "" + ChatColor.BOLD + "Сейф фонда\n"
                + ChatColor.of("#F4EFEA") + cleanName + "\n"
                + ChatColor.of("#5CCB8F") + String.format(Locale.US, "%.1f алм.", project.getPhysicalEscrowDiamonds())
                + ChatColor.of("#A8A29E") + " (только пополнение)";
        TextDisplay td = blockLoc.getWorld().spawn(labelLoc, TextDisplay.class, d -> {
            d.setBillboard(Display.Billboard.CENTER);
            d.setAlignment(TextDisplay.TextAlignment.CENTER);
            d.setShadowed(true);
            d.setPersistent(true);
            d.setBackgroundColor(Color.fromARGB(170, 15, 20, 30));
            d.setBrightness(new Display.Brightness(15, 15));
            d.setText(txt);
        });
        safeLabels.put(project.getId().toLowerCase(Locale.ROOT), td.getUniqueId());
    }

    public void removeSafeLabel(String projectId) {
        if (projectId == null) return;
        UUID id = safeLabels.remove(projectId.toLowerCase(Locale.ROOT));
        if (id != null) {
            Entity e = Bukkit.getEntity(id);
            if (e != null && !e.isDead()) e.remove();
        }
    }

    public void removeAllLabels() {
        for (String id : new ArrayList<>(safeLabels.keySet())) removeSafeLabel(id);
    }

    public void respawnAllSafeLabels() {
        removeAllLabels();
        for (BuildProject p : plugin.getProjectManager().getProjects()) {
            String ck = p.getEscrowSafeCoordKey();
            if (ck == null || ck.isBlank()) continue;
            String[] parts = ck.split(":");
            if (parts.length != 4) continue;
            World w = Bukkit.getWorld(parts[0]);
            if (w == null) continue;
            try {
                Location l = new Location(w, Integer.parseInt(parts[1]), Integer.parseInt(parts[2]), Integer.parseInt(parts[3]));
                spawnOrUpdateSafeLabel(p, l);
            } catch (Exception ignored) {}
        }
    }

    // === ЗАЩИТА СЕЙФА ОТ КРАЖИ, ВОРОНОК, СЛОМА И ПОРШНЕЙ ===
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSafeOpen(InventoryOpenEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        Location loc = event.getInventory().getLocation();
        if (findProjectBySafeLocation(loc) == null) return;
        openSafeSnapshots.put(player.getUniqueId(), snapshotCurrency(event.getInventory()));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSafeClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        BuildProject proj = findProjectBySafeLocation(top.getLocation());
        if (proj == null) return;

        int raw = event.getRawSlot();
        // Запрещаем ЗАБИРАТЬ предметы из Сейфа фонда!
        if (raw >= 0 && raw < top.getSize()) {
            ItemStack cur = event.getCurrentItem();
            if (cur != null && !cur.getType().isAir()) {
                event.setCancelled(true);
                player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "Из Сейфа фонда нельзя забирать вложения! Средства выдаются только по завершении или удалении проекта.");
                return;
            }
            ItemStack cursor = event.getCursor();
            if (cursor != null && !cursor.getType().isAir() && !isValidCurrencyItem(cursor)) {
                event.setCancelled(true);
                player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAND + "В Сейф фонда можно класть только ценности (алмазы, алм. блоки, руду, незерит).");
                return;
            }
        } else if (event.isShiftClick() && raw >= top.getSize()) {
            ItemStack item = event.getCurrentItem();
            if (item != null && !item.getType().isAir() && !isValidCurrencyItem(item)) {
                event.setCancelled(true);
                player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAND + "Этот предмет не является валютой фонда.");
            }
        }
        if (event.getAction() == org.bukkit.event.inventory.InventoryAction.COLLECT_TO_CURSOR) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSafeDrag(InventoryDragEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (findProjectBySafeLocation(top.getLocation()) == null) return;
        boolean touchesTop = event.getRawSlots().stream().anyMatch(s -> s < top.getSize());
        if (touchesTop && !isValidCurrencyItem(event.getOldCursor())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSafeClose(InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        Map<Material, Integer> before = openSafeSnapshots.remove(player.getUniqueId());
        if (before == null) return;
        Location loc = event.getInventory().getLocation();
        BuildProject proj = findProjectBySafeLocation(loc);
        if (proj == null) return;

        Map<Material, Integer> after = snapshotCurrency(event.getInventory());
        double addedDiamonds = 0.0;
        for (var e : after.entrySet()) {
            int delta = e.getValue() - before.getOrDefault(e.getKey(), 0);
            if (delta > 0) {
                proj.recordPhysicalEscrowDeposit(player.getUniqueId(), player.getName(), e.getKey(), delta);
                addedDiamonds += delta * getDiamondValue(e.getKey());
            }
        }
        if (addedDiamonds > 0.0) {
            proj.recalculatePhysicalEscrowDiamonds(this);
            spawnOrUpdateSafeLabel(proj, loc);
            plugin.getPlayerProfileService().recordMaterialSupplied(player, 0, addedDiamonds);
            proj.addJournalEntry("ECONOMY", player.getName() + " пополнил Сейф фонда на " + String.format(Locale.US, "%.1f алм.", addedDiamonds));
            plugin.getProjectManager().saveAll();
            player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.3f);
            Bukkit.broadcastMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAGE + "" + me.minecavern.projects.util.BobTheme.IVORY + player.getName()
                    + me.minecavern.projects.util.BobTheme.SLATE + " вложил " + me.minecavern.projects.util.BobTheme.EMERALD + String.format(Locale.US, "%.1f алм.", addedDiamonds)
                    + me.minecavern.projects.util.BobTheme.SLATE + " в Сейф фонда «" + proj.getDisplayName() + "» (всего: "
                    + String.format(Locale.US, "%.1f алм.", proj.getPhysicalEscrowDiamonds()) + ")!");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHopperMove(InventoryMoveItemEvent event) {
        if (findProjectBySafeLocation(event.getSource().getLocation()) != null
                || findProjectBySafeLocation(event.getDestination().getLocation()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSafeBreak(BlockBreakEvent event) {
        if (findProjectBySafeLocation(event.getBlock().getLocation()) != null) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "Нельзя сломать Сейф фонда активного проекта!");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSafeExplode(BlockExplodeEvent event) {
        event.blockList().removeIf(b -> findProjectBySafeLocation(b.getLocation()) != null);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        for (Block b : event.getBlocks()) {
            if (findProjectBySafeLocation(b.getLocation()) != null) { event.setCancelled(true); return; }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        for (Block b : event.getBlocks()) {
            if (findProjectBySafeLocation(b.getLocation()) != null) { event.setCancelled(true); return; }
        }
    }

    /**
     * Выплата физических ценностей из Сейфа фонда Топ-3 строителям при завершении проекта (50% / 30% / 20%).
     */
    public void distributePhysicalEscrow(BuildProject project) {
        String ck = project.getEscrowSafeCoordKey();
        if (ck == null || ck.isBlank()) return;
        removeSafeLabel(project.getId());

        List<BuilderStat> top = project.getTopBuilders(3);
        Map<Material, Integer> totals = new EnumMap<>(Material.class);
        for (Map<Material, Integer> m : project.getPhysicalEscrowDeposits().values()) {
            for (var e : m.entrySet()) totals.merge(e.getKey(), e.getValue(), Integer::sum);
        }
        clearSafeChestInventory(ck);
        if (totals.isEmpty()) return;

        if (top.isEmpty()) {
            refundPhysicalEscrow(project);
            return;
        }
        double[] shares = top.size() == 1 ? new double[]{1.0} : (top.size() == 2 ? new double[]{0.65, 0.35} : new double[]{0.50, 0.30, 0.20});
        for (int i = 0; i < top.size(); i++) {
            List<ItemStack> rewardStacks = new ArrayList<>();
            for (var e : totals.entrySet()) {
                int amt = (int) Math.floor(e.getValue() * shares[i]);
                if (amt > 0) rewardStacks.add(new ItemStack(e.getKey(), amt));
            }
            if (!rewardStacks.isEmpty()) {
                plugin.getPrizePoolService().queueItemsForPlayer(top.get(i).getPlayerName(), rewardStacks);
            }
        }
        project.getPhysicalEscrowDeposits().clear();
        project.setEscrowSafeCoordKey(null);
    }

    /**
     * Возврат физических ценностей строго каждому вкладчику при удалении проекта.
     */
    public void refundPhysicalEscrow(BuildProject project) {
        String ck = project.getEscrowSafeCoordKey();
        removeSafeLabel(project.getId());
        if (ck != null && !ck.isBlank()) clearSafeChestInventory(ck);

        for (var entry : project.getPhysicalEscrowDeposits().entrySet()) {
            String playerName = project.getPhysicalEscrowNames().getOrDefault(entry.getKey(), Bukkit.getOfflinePlayer(entry.getKey()).getName());
            if (playerName == null) continue;
            List<ItemStack> back = new ArrayList<>();
            for (var m : entry.getValue().entrySet()) {
                if (m.getValue() > 0) back.add(new ItemStack(m.getKey(), m.getValue()));
            }
            if (!back.isEmpty()) plugin.getPrizePoolService().queueItemsForPlayer(playerName, back);
        }
        project.getPhysicalEscrowDeposits().clear();
        project.setEscrowSafeCoordKey(null);

        // Возвращаем также невыполненные бартерные контракты их создателям!
        for (BarterContract bc : project.getBarterContracts().values()) {
            if (!bc.isCompleted() && bc.getRewardItem() != null) {
                plugin.getPrizePoolService().queueItemsForPlayer(bc.getCreatorName(), List.of(bc.getRewardItem()));
            }
        }
        project.getBarterContracts().clear();
    }

    private void clearSafeChestInventory(String coordKey) {
        int[] xyz = StorageDebugVisualizer.parseCoords(coordKey);
        if (xyz == null) return;
        String wName = coordKey.split(":")[0];
        World w = Bukkit.getWorld(wName);
        if (w == null) return;
        BlockState st = w.getBlockAt(xyz[0], xyz[1], xyz[2]).getState();
        if (st instanceof Container c) c.getInventory().clear();
    }

    private Map<Material, Integer> snapshotCurrency(Inventory inv) {
        Map<Material, Integer> map = new EnumMap<>(Material.class);
        for (ItemStack is : inv.getContents()) {
            if (isValidCurrencyItem(is)) map.merge(is.getType(), is.getAmount(), Integer::sum);
        }
        return map;
    }

    // =========================================================================
    // 2. ФИЗИЧЕСКАЯ БИРЖА ПОСТАВОК (БАРТЕРНЫЕ КОНТРАКТЫ)
    // =========================================================================
    public BarterContract createBarterContract(BuildProject project, Player creator, String reqItemKey, int reqAmount, ItemStack rewardFromHand) {
        if (rewardFromHand == null || rewardFromHand.getType().isAir()) {
            creator.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "Возьмите в основную руку физическую награду (например, 32 Алмаза)!");
            return null;
        }
        ItemStack reserved = rewardFromHand.clone();
        creator.getInventory().setItemInMainHand(new ItemStack(Material.AIR));

        String id = "b" + (project.getBarterContracts().size() + 1) + "_" + (System.currentTimeMillis() % 1000);
        BarterContract bc = new BarterContract(id, creator.getUniqueId(), creator.getName(), reqItemKey, reqAmount, reserved);
        project.getBarterContracts().put(id, bc);
        project.addJournalEntry("ECONOMY", creator.getName() + " создал бартерный контракт: "
                + plugin.getCustomItemService().prettyName(reqItemKey) + " ×" + reqAmount
                + " → " + reserved.getType().name() + " ×" + reserved.getAmount());
        plugin.getProjectManager().saveAll();

        creator.playSound(creator.getLocation(), Sound.ENTITY_VILLAGER_YES, 0.8f, 1.1f);
        creator.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "Бартерный контракт создан! Награда зарезервирована.");
        return bc;
    }

    public void claimBarterContract(BuildProject project, Player player, String contractId) {
        BarterContract bc = project.getBarterContracts().get(contractId);
        if (bc == null || bc.isCompleted()) return;
        if (bc.isClaimed()) {
            player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAND + "Этот контракт уже выполняет " + bc.getClaimerName());
            return;
        }
        bc.setClaimer(player.getUniqueId(), player.getName());
        plugin.getProjectManager().saveAll();
        player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "Вы взяли бартерный контракт! Принесите "
                + plugin.getCustomItemService().prettyName(bc.getRequiredItemKey()) + " ×" + bc.getRemaining()
                + " на склад проекта — награда выдастся автоматически.");
    }

    public void cancelBarterContract(BuildProject project, Player actor, String contractId) {
        BarterContract bc = project.getBarterContracts().get(contractId);
        if (bc == null || bc.isCompleted()) return;
        if (bc.getDeliveredAmount() > 0 && !project.isAdmin(actor)) {
            actor.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "Нельзя отменить контракт, по которому уже сданы ресурсы.");
            return;
        }
        project.getBarterContracts().remove(contractId);
        if (bc.getRewardItem() != null) {
            plugin.getPrizePoolService().queueItemsForPlayer(bc.getCreatorName(), List.of(bc.getRewardItem()));
        }
        plugin.getProjectManager().saveAll();
        actor.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAND + "Бартерный контракт отменён, награда возвращена в /bob claim.");
    }

    public void onMaterialDepositedForBarter(BuildProject project, Player player, String itemKey, int delta) {
        if (delta <= 0) return;
        for (BarterContract bc : project.getBarterContracts().values()) {
            if (bc.isCompleted() || !bc.getRequiredItemKey().equals(itemKey)) continue;
            if (!bc.isClaimed() || !player.getUniqueId().equals(bc.getClaimerUuid())) continue;

            bc.addDelivered(delta);
            if (bc.getDeliveredAmount() >= bc.getRequiredAmount()) {
                bc.setCompleted(true);
                ItemStack rew = bc.getRewardItem();
                if (rew != null) {
                    HashMap<Integer, ItemStack> overflow = player.getInventory().addItem(rew);
                    if (!overflow.isEmpty()) {
                        plugin.getPrizePoolService().queueItemsForPlayer(player.getName(), new ArrayList<>(overflow.values()));
                    }
                    double dVal = rew.getAmount() * getDiamondValue(rew.getType());
                    plugin.getPlayerProfileService().recordMaterialSupplied(player, bc.getRequiredAmount(), dVal);
                }
                project.addJournalEntry("ECONOMY", player.getName() + " выполнил бартерный контракт на "
                        + plugin.getCustomItemService().prettyName(itemKey) + " ×" + bc.getRequiredAmount());
                player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.9f, 1.2f);
                player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "Бартерный контракт выполнен! Физическая награда выдана вам!");
                plugin.getProjectManager().saveAll();
            }
            break;
        }
    }
}
