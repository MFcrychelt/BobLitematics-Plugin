package me.minecavern.projects.listener;

import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.model.BuildProject;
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
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        plugin.getQuestManager().onPlayerJoin(player);
        plugin.getBorderDisplayService().onPlayerJoin(player);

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
                        plugin.getBuilderQuestService().awardMaterialContribution(primary, player, key, delta);
                        if (delta > 0) plugin.getSupplyExchangeService().onMaterialDeposited(primary, player, key, delta);
                    }
                }
            }
        }

        for (BuildProject p : affected) plugin.getProjectManager().scheduleDebouncedContainerScan(p);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        Location loc = event.getBlockPlaced().getLocation();
        List<BuildProject> affected = plugin.getProjectManager().findProjectsContaining(loc);
        if (affected.isEmpty()) return;

        boolean onlyRequired = plugin.getConfig().getBoolean("coreprotect.only-required-materials", false);
        for (BuildProject p : affected) {
            if (p.getBuildRegion().contains(loc)) {
                if (!onlyRequired || p.getTrackedVanillaMaterials().contains(event.getBlockPlaced().getType())) {
                    p.recordBuilderPlace(event.getPlayer().getName());
                    plugin.getProjectManager().adjustPlacedBlock(p, event.getBlockPlaced().getType(), 1);
                    plugin.getDatabaseService().incrementBuilderBlockAsync(p.getId(), event.getPlayer().getName(), true);
                    plugin.getBuilderQuestService().recordSprintBlock(p.getId(), event.getPlayer().getName(), 1);
                    plugin.getSeasonLeagueService().recordBlockDelta(event.getPlayer().getName(), 1);
                }
            }
        }
        // Блоки уже учтены инкрементально за O(1) — полный перескан зоны не нужен!
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        Location loc = event.getBlock().getLocation();
        List<BuildProject> affected = plugin.getProjectManager().findProjectsContaining(loc);
        if (affected.isEmpty()) return;

        boolean onlyRequired = plugin.getConfig().getBoolean("coreprotect.only-required-materials", false);
        for (BuildProject p : affected) {
            if (p.getBuildRegion().contains(loc)) {
                if (!onlyRequired || p.getTrackedVanillaMaterials().contains(event.getBlock().getType())) {
                    p.recordBuilderBreak(event.getPlayer().getName());
                    plugin.getProjectManager().adjustPlacedBlock(p, event.getBlock().getType(), -1);
                    plugin.getDatabaseService().incrementBuilderBlockAsync(p.getId(), event.getPlayer().getName(), false);
                    plugin.getBuilderQuestService().recordSprintBlock(p.getId(), event.getPlayer().getName(), -1);
                    plugin.getSeasonLeagueService().recordBlockDelta(event.getPlayer().getName(), -1);
                }
            }
        }
        // Блоки уже учтены инкрементально за O(1) — полный перескан зоны не нужен!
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
