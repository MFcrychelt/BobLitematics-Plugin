package me.minecavern.projects.listener;

import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.model.BuildProject;
import me.minecavern.projects.model.CustomBlockPlacement;
import me.minecavern.projects.service.CustomItemService;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class ProjectActivityListener implements Listener {
    private final MineCavernProjectsPlugin plugin;
    private final Map<UUID, Map<String, Integer>> openContainerSnapshots = new ConcurrentHashMap<>();
    private final Map<Location, UUID> activeStorageViewers = new ConcurrentHashMap<>();
    private final Map<String, UUID> recentBlockPlacers = new ConcurrentHashMap<>();
    private final Map<String, String> customBlockKeys = new ConcurrentHashMap<>();

    public ProjectActivityListener(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        openContainerSnapshots.remove(id);
        activeStorageViewers.values().removeIf(v -> v.equals(id));
        plugin.getZonePresenceHudService().onPlayerQuit(id);
        plugin.getParticleCuboidService().onPlayerQuit(id);
        plugin.getLitematicaSyncService().onPlayerQuit(id);
        plugin.getLitematicaUploadReceiver().onPlayerQuit(id);
        plugin.getTownGuildHook().onPlayerQuit(id);
        plugin.getGuiManager().onPlayerQuit(id);
        if (plugin.getStorageDebugVisualizer() != null) plugin.getStorageDebugVisualizer().onPlayerQuit(id);
        if (plugin.getSmartBuildService() != null) plugin.getSmartBuildService().onPlayerQuit(id);
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        plugin.getQuestManager().onPlayerJoin(player);
        plugin.getBorderDisplayService().onPlayerJoin(player);
        if (plugin.getSmartBuildService() != null) plugin.getSmartBuildService().onPlayerJoin(player);

        if (plugin.getConfig().getBoolean("settings.auto-sync-litematica-on-join", true)) {
            long delay = Math.max(20L, plugin.getConfig().getLong("settings.litematica-sync-delay-ticks", 60L));
            long effectiveDelay = plugin.getDatabaseService().isHuskSyncPresent() ? Math.max(delay, 100L) : delay;
            plugin.getScheduler().runForEntityDelayed(player, () -> {
                if (player.isOnline()) {
                    plugin.getLitematicaSyncService().syncAllActiveToPlayer(player);
                }
            }, effectiveDelay);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInventoryOpen(InventoryOpenEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        Location loc = event.getInventory().getLocation();
        if (loc == null) return;
        List<BuildProject> affected = plugin.getProjectManager().findProjectsContaining(loc);
        if (affected.isEmpty()) return;
        UUID existing = activeStorageViewers.putIfAbsent(loc, player.getUniqueId());
        if (existing == null || existing.equals(player.getUniqueId())) {
            openContainerSnapshots.put(player.getUniqueId(), snapshotInventory(event.getInventory()));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInventoryClose(InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        Map<String, Integer> before = openContainerSnapshots.remove(player.getUniqueId());
        Location closeLoc = event.getInventory().getLocation();
        if (closeLoc != null) activeStorageViewers.remove(closeLoc, player.getUniqueId());
        Location loc = event.getInventory().getLocation();
        if (loc == null) return;
        List<BuildProject> affected = plugin.getProjectManager().findProjectsContaining(loc);
        if (affected.isEmpty()) return;

        if (before != null) {
            Map<String, Integer> after = snapshotInventory(event.getInventory());
            BuildProject primary = affected.get(0);
            if (primary.getStorageRegion().contains(loc)) {
                Set<String> keys = new HashSet<>(before.keySet());
                keys.addAll(after.keySet());
                for (String key : keys) {
                    if (!primary.getRequiredItems().containsKey(key)) continue;
                    int delta = after.getOrDefault(key, 0) - before.getOrDefault(key, 0);
                    if (delta != 0) {
                        if (!plugin.getSmartStorageService().checkDepositAllowedForPoints(primary, player, loc, key, delta)) continue;
                        plugin.getBuilderQuestService().awardMaterialContribution(primary, player, key, delta);
                        if (delta > 0) {
                            plugin.getSupplyExchangeService().onMaterialDeposited(primary, player, key, delta);
                            plugin.getVanillaEconomyService().onMaterialDepositedForBarter(primary, player, key, delta);
                            plugin.getPlayerProfileService().recordMaterialSupplied(player, delta, 0.0);
                        }
                    }
                }
            }
        }

        for (BuildProject p : affected) plugin.getProjectManager().scheduleDebouncedContainerScan(p);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockPlaceSmartValidation(BlockPlaceEvent event) {
        if (plugin.getSmartBuildService() == null) return;
        Location loc = event.getBlockPlaced().getLocation();
        List<BuildProject> affected = plugin.getProjectManager().findProjectsContaining(loc);
        for (BuildProject p : affected) {
            if (p.getBuildRegion().contains(loc)) {
                if (!plugin.getSmartBuildService().handleBlockPlaceValidation(p, event.getPlayer(), event.getBlockPlaced())) {
                    event.setCancelled(true);
                    return;
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        Location loc = event.getBlockPlaced().getLocation();
        List<BuildProject> affected = plugin.getProjectManager().findProjectsContaining(loc);
        if (affected.isEmpty()) return;

        boolean onlyRequired = plugin.getConfig().getBoolean("coreprotect.only-required-materials", false);
        String customKey = customBlockKey(event.getItemInHand());
        String placedCustomKey = plugin.getCustomItemService().identifyBlock(event.getBlockPlaced());
        if (placedCustomKey != null) customKey = placedCustomKey;
        boolean customAssigned = false;
        for (BuildProject p : affected) {
            if (p.getBuildRegion().contains(loc)) {
                String coord = me.minecavern.projects.model.StorageRegistry.coordKey(event.getBlockPlaced());
                if (customKey != null && p.isCountPlacedBlocks() && !customAssigned) {
                    customAssigned = true;
                    CustomBlockPlacement previous = p.getCustomBlockLedger().put(coord,
                            new CustomBlockPlacement(customKey, event.getPlayer().getUniqueId(),
                                    event.getPlayer().getName(), System.currentTimeMillis()));
                    if (previous == null) {
                        plugin.getBuilderQuestService().awardCustomBlockBonus(p, event.getPlayer(), customKey, 1);
                        p.addCustomBlocksPlaced(1);
                        p.addCustomBlockValue(customBlockGuildValue(customKey));
                        plugin.getProjectManager().adjustPlacedBlock(p, customKey, 1);
                    } else if (!previous.itemKey().equals(customKey)) {
                        p.addCustomBlockValue(customBlockGuildValue(customKey) - customBlockGuildValue(previous.itemKey()));
                        plugin.getProjectManager().adjustPlacedBlock(p, previous.itemKey(), -1);
                        plugin.getProjectManager().adjustPlacedBlock(p, customKey, 1);
                    }
                    customBlockKeys.put(coord, customKey);
                }
                if (!onlyRequired || p.getTrackedVanillaMaterials().contains(event.getBlockPlaced().getType())) {
                    p.recordBuilderPlace(event.getPlayer().getName());
                    plugin.getProjectManager().adjustPlacedBlock(p, event.getBlockPlaced().getType(), 1);
                    plugin.getDatabaseService().incrementBuilderBlockAsync(p.getId(), event.getPlayer().getName(), true);
                    plugin.getBuilderQuestService().recordSprintBlock(p.getId(), event.getPlayer().getName(), 1);
                    plugin.getSeasonLeagueService().recordBlockDelta(event.getPlayer().getName(), 1);
                    plugin.getPlayerProfileService().recordBlockPlaced(event.getPlayer(), event.getBlockPlaced().getType());
                    if (plugin.getSmartBuildService() != null) {
                        plugin.getSmartBuildService().onVerifiedBlockPlace(p, event.getPlayer(), event.getBlockPlaced());
                    }
                    if (recentBlockPlacers.size() > 25_000) recentBlockPlacers.clear();
                    recentBlockPlacers.put(coord, event.getPlayer().getUniqueId());
                    // Авто-повышение доверия Подмастерье -> Проверенный после N блоков
                    int autoTrust = plugin.getConfig().getInt("trust.auto-promote-blocks", 100);
                    if (autoTrust > 0 && p.getTrustLevel(event.getPlayer().getName()) == me.minecavern.projects.model.TrustLevel.APPRENTICE) {
                        var bs = p.getBuilderStats().get(event.getPlayer().getName().toLowerCase(Locale.ROOT));
                        if (bs != null && bs.getNetPlaced() >= autoTrust) {
                            p.setTrustLevel(event.getPlayer().getName(), me.minecavern.projects.model.TrustLevel.TRUSTED);
                            p.addJournalEntry("MILESTONE", event.getPlayer().getName() + " получил доверие «Проверенный»!");
                            event.getPlayer().sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "★ Вы получили уровень доверия «Проверенный» в проекте «" + p.getDisplayName() + "»!");
                        }
                    }
                }
            }
        }
        // Блоки уже учтены инкрементально за O(1) — полный перескан зоны не нужен!
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockBreakTrustGuard(BlockBreakEvent event) {
        if (!plugin.getConfig().getBoolean("trust.protect-zone-from-apprentices", true)) return;
        Location loc = event.getBlock().getLocation();
        List<BuildProject> affected = plugin.getProjectManager().findProjectsContaining(loc);
        if (affected.isEmpty()) return;
        Player player = event.getPlayer();
        String ck = me.minecavern.projects.model.StorageRegistry.coordKey(event.getBlock());
        UUID placer = recentBlockPlacers.get(ck);
        for (BuildProject p : affected) {
            if (!p.getBuildRegion().contains(loc)) continue;
            if (p.canManage(player)) continue;
            if (p.getTrustLevel(player.getName()) == me.minecavern.projects.model.TrustLevel.APPRENTICE) {
                if (placer == null || !placer.equals(player.getUniqueId())) {
                    event.setCancelled(true);
                    player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL
                            + "Со статусом «Подмастерье» нельзя ломать чужие блоки в зоне стройки (поставьте 100 блоков или попросите Прораба повысить доверие).");
                    return;
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        Location loc = event.getBlock().getLocation();
        List<BuildProject> affected = plugin.getProjectManager().findProjectsContaining(loc);
        if (affected.isEmpty()) return;

        boolean onlyRequired = plugin.getConfig().getBoolean("coreprotect.only-required-materials", false);
        String coord = me.minecavern.projects.model.StorageRegistry.coordKey(event.getBlock());
        String customKey = customBlockKeys.remove(coord);
        for (BuildProject p : affected) {
            if (p.getBuildRegion().contains(loc)) {
                CustomBlockPlacement ledgerEntry = p.getCustomBlockLedger().remove(coord);
                if (ledgerEntry != null) {
                    String trackedCustomKey = ledgerEntry.itemKey();
                    plugin.getBuilderQuestService().awardCustomBlockBonus(p, event.getPlayer(), trackedCustomKey, -1);
                    p.addCustomBlocksPlaced(-1);
                    p.addCustomBlockValue(-customBlockGuildValue(trackedCustomKey));
                    plugin.getProjectManager().adjustPlacedBlock(p, trackedCustomKey, -1);
                }
                if (!onlyRequired || p.getTrackedVanillaMaterials().contains(event.getBlock().getType())) {
                    p.recordBuilderBreak(event.getPlayer().getName());
                    plugin.getProjectManager().adjustPlacedBlock(p, event.getBlock().getType(), -1);
                    plugin.getDatabaseService().incrementBuilderBlockAsync(p.getId(), event.getPlayer().getName(), false);
                    plugin.getBuilderQuestService().recordSprintBlock(p.getId(), event.getPlayer().getName(), -1);
                    plugin.getSeasonLeagueService().recordBlockDelta(event.getPlayer().getName(), -1);
                    if (plugin.getSmartBuildService() != null) {
                        plugin.getSmartBuildService().onBlockBrokenInZone(p, event.getPlayer(), event.getBlock());
                    }
                }
            }
        }
        // Блоки уже учтены инкрементально за O(1) — полный перескан зоны не нужен!
    }

    private String customBlockKey(ItemStack item) {
        String key = plugin.getCustomItemService().identify(item);
        return key != null && !plugin.getCustomItemService().isVanilla(key) ? key : null;
    }

    private double customBlockGuildValue(String itemKey) {
        if (itemKey == null || !plugin.getConfig().getBoolean("custom-block-bonuses.guild-value.enabled", true)) return 0.0;
        double fallback = plugin.getConfig().getDouble("custom-block-bonuses.guild-value.default", 1.0);
        var values = plugin.getConfig().getConfigurationSection("custom-block-bonuses.guild-value.blocks");
        return values != null ? values.getDouble(itemKey, fallback) : fallback;
    }

    private Map<String, Integer> snapshotInventory(Inventory inv) {
        Map<String, Integer> map = new HashMap<>();
        CustomItemService cis = plugin.getCustomItemService();
        for (ItemStack item : inv.getContents()) {
            if (item == null || item.getType().isAir()) continue;
            String key = cis.identify(item);
            if (key != null) map.merge(key, item.getAmount(), Integer::sum);
        }
        return map;
    }
}
