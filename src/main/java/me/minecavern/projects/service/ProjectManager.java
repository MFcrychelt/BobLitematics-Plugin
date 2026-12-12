package me.minecavern.projects.service;

import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.model.*;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.DoubleChestInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;

import java.io.File;
import java.io.IOException;
import java.util.*;

public class ProjectManager {
    private final MineCavernProjectsPlugin plugin;
    private final Map<String, BuildProject> projects = new java.util.concurrent.ConcurrentHashMap<>();
    private final File storageFile;
    private final Set<String> pendingContainerScans = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final Map<String, Long> lastFullBlockScan = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<String, Long> lastManualScan = new java.util.concurrent.ConcurrentHashMap<>();
    // O(1) пространственный индекс по чанкам: worldNameLower -> (chunkKey -> List<BuildProject>)
    private volatile Map<String, Map<Long, List<BuildProject>>> spatialChunkIndex = Collections.emptyMap();
    private int roundRobinCursor = 0;

    public ProjectManager(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
        this.storageFile = new File(plugin.getDataFolder(), "projects.yml");
    }

    public Collection<BuildProject> getProjects() { return projects.values(); }
    public BuildProject getProject(String id) { return projects.get(id.toLowerCase(Locale.ROOT)); }

    public long countOwnedBy(UUID ownerUuid) {
        if (ownerUuid == null) return 0;
        return projects.values().stream()
                .filter(p -> p.getState() != ProjectState.COMPLETED && ownerUuid.equals(p.getOwnerUuid()))
                .count();
    }

    public boolean createProject(String id, String displayName, BoundingBox3D buildRegion, Player creator) {
        String key = id.toLowerCase(Locale.ROOT);
        if (projects.containsKey(key)) return false;
        if (creator != null && plugin.getWorldGuardHook().isPresent()) {
            String foreignRg = plugin.getWorldGuardHook().findForeignOverlappingRegion(buildRegion.getWorld(), buildRegion, creator);
            if (foreignRg != null) {
                if (plugin.getConfig().getBoolean("worldguard.block-foreign-overlap", false)) {
                    creator.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL
                            + "Нельзя создать зону стройки: пересечение с чужим приватом WorldGuard «" + foreignRg + "»!");
                    return false;
                } else {
                    creator.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAND
                            + "Внимание: зона пересекается с приватом WorldGuard «" + foreignRg + "».");
                }
            }
        }
        BuildProject project = new BuildProject(key, displayName, buildRegion);
        if (creator != null) {
            project.setOwner(creator.getUniqueId(), creator.getName());
            if (plugin.getConfig().getBoolean("guilds.auto-link-on-create", true)) {
                String settlement = plugin.getTownGuildHook().detectSettlementFor(creator, creator.getLocation());
                if (settlement != null) project.setLinkedSettlement(settlement);
            }
        }
        me.minecavern.projects.api.event.ProjectCreateEvent ev = new me.minecavern.projects.api.event.ProjectCreateEvent(project, creator);
        Bukkit.getPluginManager().callEvent(ev);
        if (ev.isCancelled()) return false;
        projects.put(key, project);
        saveAll();
        plugin.getBorderDisplayService().spawnBordersForProject(project);
        if (plugin.getConfig().getBoolean("fancy-npcs.auto-spawn-on-create", true)) {
            plugin.getFancyNpcService().spawnOrUpdateNpc(project);
        }
        if (plugin.getConfig().getBoolean("bulletin-board.auto-spawn-on-create", true) && plugin.getBulletinBoardService() != null) {
            plugin.getBulletinBoardService().spawnDefaultNearNpc(project);
        }
        plugin.getWebMapService().refreshAllMaps();
        if (plugin.getWebApiService() != null) plugin.getWebApiService().refreshNow();
        return true;
    }

    public boolean transferOwnership(BuildProject project, Player actor, Player newOwner) {
        if (project == null || newOwner == null) return false;
        String oldOwnerName = project.getOwnerName();
        UUID oldOwnerUuid = project.getOwnerUuid();

        if (oldOwnerUuid != null && oldOwnerUuid.equals(newOwner.getUniqueId())) {
            return false;
        }

        // Прежний Главный строитель автоматически остаётся в бригаде как Помощник (ASSISTANT)
        if (oldOwnerName != null && !oldOwnerName.isBlank()
                && !oldOwnerName.equalsIgnoreCase("Server")
                && !oldOwnerName.equalsIgnoreCase(newOwner.getName())) {
            project.getTeamRoles().put(oldOwnerName.toLowerCase(Locale.ROOT), ProjectRole.ASSISTANT);
            if (oldOwnerUuid != null) project.getSubscribers().add(oldOwnerUuid);
        }

        project.getTeamRoles().remove(newOwner.getName().toLowerCase(Locale.ROOT));
        project.getPendingJoinRequests().removeIf(s -> s.equalsIgnoreCase(newOwner.getName()));
        project.setOwner(newOwner.getUniqueId(), newOwner.getName());
        project.getSubscribers().add(newOwner.getUniqueId());

        saveAll();
        plugin.getHologramService().updateHologram(project);
        plugin.getFancyNpcService().spawnOrUpdateNpc(project);
        plugin.getWebMapService().refreshAllMaps();

        if (actor != null) {
            boolean isForeignAdmin = project.isAdmin(actor) && (oldOwnerUuid == null || !oldOwnerUuid.equals(actor.getUniqueId()));
            if (isForeignAdmin) {
                plugin.getLogger().info("[AdminAudit] " + actor.getName() + " transferred project '"
                        + project.getId() + "' from " + oldOwnerName + " to " + newOwner.getName());
            }
            actor.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "Проект «" + project.getDisplayName()
                    + "» передан новому Главному строителю: " + me.minecavern.projects.util.BobTheme.COPPER + newOwner.getName()
                    + me.minecavern.projects.util.BobTheme.SLATE + " (вы сохранили роль Помощника Гл. строителя).");
            actor.playSound(actor.getLocation(), org.bukkit.Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.1f);
        }

        newOwner.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.COPPER + "Вы стали Главным строителем проекта «"
                + project.getDisplayName() + "»" + me.minecavern.projects.util.BobTheme.SLATE + " (передал: "
                + (actor != null ? actor.getName() : oldOwnerName) + ").");
        newOwner.sendMessage(me.minecavern.projects.util.BobTheme.SLATE + "Откройте управление проектом: " + me.minecavern.projects.util.BobTheme.SAND + "/bob manage " + project.getId());
        newOwner.playSound(newOwner.getLocation(), org.bukkit.Sound.ENTITY_PLAYER_LEVELUP, 0.9f, 1.2f);
        return true;
    }

    public boolean deleteProject(String id) {
        BuildProject removed = projects.remove(id.toLowerCase(Locale.ROOT));
        if (removed == null) return false;
        refundEscrow(removed);
        if (plugin.getGuiManager() != null) plugin.getGuiManager().closePrizeEditorsForProject(removed.getId());
        plugin.getPrizePoolService().refundAllPoolsToOwner(removed);
        if (plugin.getVanillaEconomyService() != null) plugin.getVanillaEconomyService().refundPhysicalEscrow(removed);
        if (plugin.getSmartBuildService() != null) plugin.getSmartBuildService().cleanupProject(removed.getId());
        plugin.getLitematicaSyncService().broadcastRemoval(removed.getId());
        plugin.getHologramService().removeHologram(removed.getId());
        if (plugin.getBulletinBoardService() != null) plugin.getBulletinBoardService().removeBoard(removed.getId());
        plugin.getBorderDisplayService().removeBordersForProject(removed.getId());
        if (plugin.getConfig().getBoolean("fancy-npcs.remove-on-delete", true)) {
            plugin.getFancyNpcService().removeNpc(removed.getId());
        }
        Bukkit.getPluginManager().callEvent(new me.minecavern.projects.api.event.ProjectDeleteEvent(removed));
        saveAll();
        plugin.getWebMapService().refreshAllMaps();
        return true;
    }

    private static long packChunkKey(int cx, int cz) {
        return (((long) cx) << 32) ^ (cz & 0xffffffffL);
    }

    public void rebuildSpatialIndex() {
        Map<String, Map<Long, List<BuildProject>>> next = new HashMap<>();
        for (BuildProject p : projects.values()) {
            if (p.getState() != ProjectState.ACTIVE) continue;
            indexBox(next, p.getBuildRegion(), p);
            if (p.getExplicitStorageRegion() != null) {
                indexBox(next, p.getExplicitStorageRegion(), p);
            }
        }
        this.spatialChunkIndex = next;
    }

    private void indexBox(Map<String, Map<Long, List<BuildProject>>> map, BoundingBox3D box, BuildProject p) {
        if (box == null || box.getWorldName() == null) return;
        Map<Long, List<BuildProject>> worldMap = map.computeIfAbsent(box.getWorldName().toLowerCase(Locale.ROOT), k -> new HashMap<>());
        int minCX = box.getMinX() >> 4, maxCX = box.getMaxX() >> 4;
        int minCZ = box.getMinZ() >> 4, maxCZ = box.getMaxZ() >> 4;
        // Ограничиваем индексацию экстремально гигантских зон (защита памяти)
        if ((long) (maxCX - minCX + 1) * (maxCZ - minCZ + 1) > 16384L) {
            return;
        }
        for (int cx = minCX; cx <= maxCX; cx++) {
            for (int cz = minCZ; cz <= maxCZ; cz++) {
                List<BuildProject> bucket = worldMap.computeIfAbsent(packChunkKey(cx, cz), k -> new ArrayList<>(2));
                if (!bucket.contains(p)) bucket.add(p);
            }
        }
    }

    public List<BuildProject> findProjectsContaining(Location loc) {
        if (loc == null || loc.getWorld() == null) return Collections.emptyList();
        Map<Long, List<BuildProject>> worldMap = spatialChunkIndex.get(loc.getWorld().getName().toLowerCase(Locale.ROOT));
        if (worldMap == null) return Collections.emptyList();
        List<BuildProject> candidates = worldMap.get(packChunkKey(loc.getBlockX() >> 4, loc.getBlockZ() >> 4));
        if (candidates == null || candidates.isEmpty()) return Collections.emptyList();

        List<BuildProject> list = null;
        for (int i = 0; i < candidates.size(); i++) {
            BuildProject p = candidates.get(i);
            if (p.getState() != ProjectState.ACTIVE) continue;
            if (p.getBuildRegion().contains(loc) || p.getStorageRegion().contains(loc)) {
                if (list == null) list = new ArrayList<>(2);
                list.add(p);
            }
        }
        return list != null ? list : Collections.emptyList();
    }

    public void startAutoScanner() {
        long interval = Math.max(40L, plugin.getConfig().getLong("settings.scan-interval-ticks", 100L));
        plugin.getScheduler().runGlobalTimer(this::scanAllActiveProjects, interval, interval);
    }

    public void scanAllActiveProjects() {
        List<BuildProject> active = new ArrayList<>();
        for (BuildProject p : projects.values()) {
            if (p.getState() == ProjectState.ACTIVE) active.add(p);
        }
        if (active.isEmpty()) return;

        int batchSize = Math.max(1, plugin.getConfig().getInt("performance.max-projects-scanned-per-cycle", 6));
        int toScan = Math.min(active.size(), batchSize);
        if (roundRobinCursor >= active.size()) roundRobinCursor = 0;

        for (int i = 0; i < toScan; i++) {
            BuildProject project = active.get((roundRobinCursor + i) % active.size());
            if (plugin.getScheduler().isFolia() && project.getBuildRegion().getWorld() != null) {
                Location center = new Location(project.getBuildRegion().getWorld(),
                        project.getBuildRegion().getCenterX(), project.getBuildRegion().getCenterY(), project.getBuildRegion().getCenterZ());
                plugin.getScheduler().runAtLocation(center, () -> scanContainersOnly(project));
            } else {
                scanContainersOnly(project);
            }
        }
        roundRobinCursor = (roundRobinCursor + toScan) % active.size();
        if (roundRobinCursor == 0) {
            plugin.getWebMapService().refreshAllMaps();
        }
    }

    /**
     * O(1) инкрементальное обновление счётчика поставленных блоков без тяжёлого обхода всей зоны.
     */
    public void adjustPlacedBlock(BuildProject project, Material material, int delta) {
        if (material == null) return;
        adjustPlacedBlock(project, "vanilla:" + material.name(), delta);
    }

    public void adjustPlacedBlock(BuildProject project, String itemKey, int delta) {
        if (project == null || itemKey == null || delta == 0) return;
        MaterialProgress mp = project.getProgressCache().get(itemKey);
        if (mp != null) {
            mp.setCounts(mp.getInStorage(), Math.max(0, mp.getPlacedInZone() + delta));
            checkMilestones(project);
        }
    }

    /**
     * Дебаунс сканирования контейнеров (не чаще 1 раза в 2 сек на проект, даже при массовой стройке).
     */
    public void scheduleDebouncedContainerScan(BuildProject project) {
        if (project == null || !pendingContainerScans.add(project.getId())) return;
        plugin.getScheduler().runGlobalDelayed(() -> {
            pendingContainerScans.remove(project.getId());
            scanContainersOnly(project);
        }, 40L);
    }

    public boolean canManualRescan(String projectId) {
        long now = System.currentTimeMillis();
        long prev = lastManualScan.getOrDefault(projectId, 0L);
        if (now - prev < 3000L) return false;
        lastManualScan.put(projectId, now);
        return true;
    }

    /**
     * Быстрый скан: обходит только TileEntities (сундуки/бочки/шалкеры), сохраняя инкрементальный счётчик блоков.
     * Полный пересчёт блоков зоны запускается не чаще 1 раза в 5 минут (300 сек) для сверки.
     */
    public void scanContainersOnly(BuildProject project) {
        long now = System.currentTimeMillis();
        long lastFull = lastFullBlockScan.getOrDefault(project.getId(), 0L);
        boolean needFullBlocks = (now - lastFull) >= 300_000L;
        scanProjectInternal(project, needFullBlocks);
    }

    public void scanProject(BuildProject project) {
        scanProjectInternal(project, true);
    }

    private void scanProjectInternal(BuildProject project, boolean scanBlocksInWorld) {
        if (project.getRequiredItems().isEmpty()) return;
        double prevPct = project.getOverallPercent();

        Map<String, Integer> storageCounts = new HashMap<>();
        Map<String, Integer> placedCounts = new HashMap<>();
        boolean scanShulkers = plugin.getConfig().getBoolean("settings.scan-shulkers-inside-containers", true);
        Set<String> trackedKeys = project.getRequiredItems().keySet();

        BoundingBox3D storage = project.getStorageRegion();
        World storageWorld = storage.getWorld();
        int containersFound = 0;

        StorageRegistry reg = project.getStorageRegistry();
        if (storageWorld != null && reg.isWhitelistedMode()) {
            Set<Location> visitedDoubleChestSides = new HashSet<>();
            for (String ck : reg.getBlockToAnchor().keySet()) {
                int[] xyz = StorageDebugVisualizer.parseCoords(ck);
                if (xyz == null) continue;
                if (!storageWorld.isChunkLoaded(xyz[0] >> 4, xyz[2] >> 4)) continue;
                BlockState tile = storageWorld.getBlockAt(xyz[0], xyz[1], xyz[2]).getState();
                if (!(tile instanceof Container container)) continue;
                if (tile instanceof Chest || tile instanceof Barrel) {
                    Inventory inv = container.getInventory();
                    if (inv instanceof DoubleChestInventory dci) {
                        Location left = dci.getLeftSide().getLocation();
                        Location right = dci.getRightSide().getLocation();
                        if (visitedDoubleChestSides.contains(tile.getLocation())) continue;
                        if (left != null) visitedDoubleChestSides.add(left);
                        if (right != null) visitedDoubleChestSides.add(right);
                    }
                    containersFound++;
                    countInventory(inv, trackedKeys, storageCounts, scanShulkers);
                }
            }
        } else if (storageWorld != null) {
            Set<Location> visitedDoubleChestSides = new HashSet<>();
            int minCX = storage.getMinX() >> 4, maxCX = storage.getMaxX() >> 4;
            int minCZ = storage.getMinZ() >> 4, maxCZ = storage.getMaxZ() >> 4;

            for (int cx = minCX; cx <= maxCX; cx++) {
                for (int cz = minCZ; cz <= maxCZ; cz++) {
                    if (!storageWorld.isChunkLoaded(cx, cz)) continue;
                    for (BlockState tile : storageWorld.getChunkAt(cx, cz).getTileEntities()) {
                        if (!storage.contains(tile.getLocation())) continue;
                        if (!(tile instanceof Container container)) continue;

                        if (tile instanceof Chest || tile instanceof Barrel || tile instanceof ShulkerBox) {
                            Inventory inv = container.getInventory();
                            if (inv instanceof DoubleChestInventory dci) {
                                Location left = dci.getLeftSide().getLocation();
                                Location right = dci.getRightSide().getLocation();
                                if (visitedDoubleChestSides.contains(tile.getLocation())) continue;
                                if (left != null) visitedDoubleChestSides.add(left);
                                if (right != null) visitedDoubleChestSides.add(right);
                            }
                            containersFound++;
                            countInventory(inv, trackedKeys, storageCounts, scanShulkers);
                        }
                    }
                }
            }
        }
        project.setContainerCount(containersFound);

        if (scanBlocksInWorld && project.isCountPlacedBlocks()) {
            lastFullBlockScan.put(project.getId(), System.currentTimeMillis());
            BoundingBox3D build = project.getBuildRegion();
            World buildWorld = build.getWorld();
            Set<Material> trackedVanilla = project.getTrackedVanillaMaterials();
            Set<String> trackedCustom = project.getTrackedCustomItems();
            CustomItemService customItems = plugin.getCustomItemService();
            long maxCustomScanVolume = Math.max(1L,
                    plugin.getConfig().getLong("custom-block-bonuses.max-zone-volume", 500_000L));
            if (buildWorld != null && build.getVolume() > maxCustomScanVolume) {
                // Слишком большая зона: не доверяем инкрементальным счётчикам кастомных блоков.
                project.setCustomBlocksPlaced(0);
                project.setCustomBlockValue(0.0);
            } else if (buildWorld != null && (!trackedVanilla.isEmpty() || !trackedCustom.isEmpty())
                    && build.getVolume() <= 500_000L) {
                int scannedCustom = 0;
                double customValue = 0.0;
                Map<String, CustomBlockPlacement> ledger = project.getCustomBlockLedger();
                for (int x = build.getMinX(); x <= build.getMaxX(); x++) {
                    for (int z = build.getMinZ(); z <= build.getMaxZ(); z++) {
                        if (!buildWorld.isChunkLoaded(x >> 4, z >> 4)) continue;
                        for (int y = build.getMinY(); y <= build.getMaxY(); y++) {
                            org.bukkit.block.Block block = buildWorld.getBlockAt(x, y, z);
                            Material type = block.getType();
                            if (trackedVanilla.contains(type)) {
                                placedCounts.merge("vanilla:" + type.name(), 1, Integer::sum);
                            }
                            String customKey = customItems.identifyBlock(block);
                            if (customKey != null) {
                                CustomBlockPlacement placement = ledger.get(StorageRegistry.coordKey(block));
                                if (placement != null && customKey.equals(placement.itemKey())) {
                                    scannedCustom++;
                                    customValue += customItems.guildValue(customKey);
                                    if (trackedCustom.contains(customKey)) {
                                        placedCounts.merge(customKey, 1, Integer::sum);
                                    }
                                }
                            }
                        }
                    }
                }
                project.setCustomBlocksPlaced(scannedCustom);
                project.setCustomBlockValue(customValue);
            }
        }

        for (Map.Entry<String, Integer> req : project.getRequiredItems().entrySet()) {
            String key = req.getKey();
            MaterialProgress mp = project.getProgressCache()
                    .computeIfAbsent(key, k -> new MaterialProgress(k, req.getValue()));
            int placedVal = scanBlocksInWorld ? placedCounts.getOrDefault(key, 0) : mp.getPlacedInZone();
            mp.setCounts(storageCounts.getOrDefault(key, 0), placedVal);
        }

        checkMilestones(project);
        plugin.getHologramService().updateHologram(project);
        plugin.getFancyNpcService().updateNpcDisplayName(project);
        double newPct = project.getOverallPercent();
        if (Math.abs(newPct - prevPct) >= 0.1) {
            Bukkit.getPluginManager().callEvent(new me.minecavern.projects.api.event.ProjectProgressUpdateEvent(project, prevPct, newPct));
        }
    }

    private void countInventory(Inventory inv, Set<String> tracked, Map<String, Integer> out, boolean scanShulkers) {
        CustomItemService cis = plugin.getCustomItemService();
        for (ItemStack item : inv.getContents()) {
            if (item == null || item.getType().isAir()) continue;
            String id = cis.identify(item);
            if (id != null && tracked.contains(id)) {
                out.merge(id, item.getAmount(), Integer::sum);
            }
            if (scanShulkers && item.getItemMeta() instanceof BlockStateMeta bsm
                    && bsm.getBlockState() instanceof ShulkerBox shulker) {
                for (ItemStack inner : shulker.getInventory().getContents()) {
                    if (inner == null || inner.getType().isAir()) continue;
                    String innerId = cis.identify(inner);
                    if (innerId != null && tracked.contains(innerId)) {
                        out.merge(innerId, inner.getAmount(), Integer::sum);
                    }
                }
            }
        }
    }

    private void checkMilestones(BuildProject project) {
        double pct = project.getOverallPercent();
        List<Integer> milestones = plugin.getConfig().getIntegerList("settings.milestones");
        for (int m : milestones) {
            if (pct >= m && !project.getAnnouncedMilestones().contains(m)) {
                project.getAnnouncedMilestones().add(m);
                for (String cmd : plugin.getConfig().getStringList("project-hooks.on-milestone")) {
                    dispatchHookCommand(cmd, project, m);
                }
                String snap = java.time.LocalDateTime.now().withNano(0) + " | " + m + "% | участников=" + project.getAcceptedMemberCount();
                project.getTimelapseSnapshots().add(snap);
                project.addJournalEntry("MILESTONE", "Достигнута веха " + m + "% готовности!");
                plugin.getWebMapService().refreshAllMaps();
                plugin.getDiscordWebhookService().notifyMilestone(project, m);
                Bukkit.getPluginManager().callEvent(new me.minecavern.projects.api.event.ProjectMilestoneEvent(project, m));
                saveAll();
            }
        }
    }

    public void completeProject(BuildProject project) {
        if (project != null) scanProject(project);
        project.setState(ProjectState.COMPLETED);
        project.setCompletedAt(java.time.LocalDate.now().toString());
        plugin.getLitematicaSyncService().broadcastRemoval(project.getId());
        plugin.getHologramService().removeHologram(project.getId());
        plugin.getHologramService().spawnCompletedPlaque(project);
        plugin.getBorderDisplayService().removeBordersForProject(project.getId());
        Bukkit.getPluginManager().callEvent(new me.minecavern.projects.api.event.ProjectCompleteEvent(project));
        GuildPoolHook.recordCompletionToJournal(project);
        plugin.getWebMapService().refreshAllMaps();
        distributeBuilderRewards(project);
        plugin.getPrizePoolService().distributeAllPools(project);
        if (plugin.getVanillaEconomyService() != null) plugin.getVanillaEconomyService().distributePhysicalEscrow(project);
        if (plugin.getSmartBuildService() != null) plugin.getSmartBuildService().deliverChronicleBookOnComplete(project);
        plugin.getLuckPermsHook().rewardTopBuilder(project);
        if (plugin.getConfig().getBoolean("fancy-npcs.remove-on-complete", true)) {
            plugin.getFancyNpcService().removeNpc(project.getId());
        }
        plugin.getDiscordWebhookService().notifyCompleted(project, project.getRewardPool());
        for (String cmd : plugin.getConfig().getStringList("project-hooks.on-complete")) {
            dispatchHookCommand(cmd, project, 100);
        }
        for (String cmd : project.getCompletionCommands()) {
            dispatchHookCommand(cmd, project, 100);
        }
        saveAll();
    }

    private void refundEscrow(BuildProject project) {
        if (plugin.getEconomy() == null || project.getEscrowContributors().isEmpty() || project.getRewardPool() <= 0) return;
        double totalContributed = project.getEscrowContributors().values().stream().mapToDouble(Double::doubleValue).sum();
        if (totalContributed <= 0) return;
        double remainingPool = project.getRewardPool();
        for (Map.Entry<UUID, Double> e : project.getEscrowContributors().entrySet()) {
            double refund = Math.floor(remainingPool * (e.getValue() / totalContributed));
            if (refund >= 1.0) {
                plugin.getEconomy().depositPlayer(Bukkit.getOfflinePlayer(e.getKey()), refund);
            }
        }
        project.getEscrowContributors().clear();
        project.setRewardPool(0.0);
    }

    private void distributeBuilderRewards(BuildProject project) {
        double pool = project.getRewardPool();
        if (pool <= 0 || plugin.getEconomy() == null) return;
        List<BuilderStat> top = project.getTopBuilders(30);
        int totalNet = top.stream().mapToInt(BuilderStat::getNetPlaced).sum();
        if (totalNet <= 0) return;

        for (BuilderStat bs : top) {
            double share = Math.floor((pool * bs.getNetPlaced()) / totalNet);
            if (share >= 1.0) {
                plugin.getEconomy().depositPlayer(Bukkit.getOfflinePlayer(bs.getPlayerName()), share);
            }
        }
    }

    private void dispatchHookCommand(String raw, BuildProject project, int milestone) {
        String parsed = raw
                .replace("{project_id}", project.getId())
                .replace("{project_name}", ChatColor.stripColor(project.getDisplayName()))
                .replace("{milestone}", String.valueOf(milestone));
        if (parsed.startsWith("say ")) {
            Bukkit.broadcastMessage(ChatColor.translateAlternateColorCodes('&', parsed.substring(4)));
        } else {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), parsed);
        }
    }

    public void loadAll() {
        projects.clear();
        if (!storageFile.exists()) return;
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(storageFile);
        ConfigurationSection root = cfg.getConfigurationSection("projects");
        if (root == null) return;

        for (String id : root.getKeys(false)) {
            ConfigurationSection sec = root.getConfigurationSection(id);
            if (sec == null) continue;
            BoundingBox3D buildBox = BoundingBox3D.loadFrom(sec.getConfigurationSection("build-region"));
            if (buildBox == null) continue;

            BuildProject project = new BuildProject(id, sec.getString("name", id), buildBox);
            project.setDescription(sec.getString("description", "Общая стройка сервера"));
            project.setPurpose(sec.getString("purpose", "Общественный объект"));
            String ownerUuidStr = sec.getString("owner-uuid");
            if (ownerUuidStr != null && !ownerUuidStr.isBlank()) {
                try {
                    project.setOwner(UUID.fromString(ownerUuidStr), sec.getString("owner-name", "Server"));
                } catch (IllegalArgumentException ignored) {}
            }
            project.setLinkedSettlement(sec.getString("settlement"));
            try {
                project.setState(ProjectState.valueOf(sec.getString("state", "ACTIVE")));
            } catch (IllegalArgumentException ignored) {
                project.setState(ProjectState.ACTIVE);
            }
            project.setCountPlacedBlocks(sec.getBoolean("count-placed-blocks", true));
            project.setCustomBlocksPlaced(sec.getInt("custom-blocks-placed", 0));
            project.setCustomBlockValue(sec.getDouble("custom-block-value", 0.0));
            project.setRewardPool(sec.getDouble("reward-pool", 0.0));
            project.setConstructorNpcId(sec.getInt("constructor-npc-id", -1));
            project.setConstructorSchematic(sec.getString("constructor-schematic"));
            project.setCompletedAt(sec.getString("completed-at"));
            project.setHologramLocation(sec.getString("hologram-location"));
            project.setBoardLocation(sec.getString("board-location"));
            project.setEscrowSafeCoordKey(sec.getString("escrow-safe"));
            project.setPhysicalEscrowDiamonds(sec.getDouble("escrow-safe-diamonds", 0.0));
            project.setMinSupplierLevel(sec.getInt("min-supplier-lvl", 0));
            project.setMinMasonLevel(sec.getInt("min-mason-lvl", 0));
            project.setMinDecoratorLevel(sec.getInt("min-decorator-lvl", 0));
            project.setAntiMisplaceMode(me.minecavern.projects.model.AntiMisplaceMode.fromString(sec.getString("smart-build.anti-misplace", "HIGHLIGHT")));
            project.setLayerQueueEnabled(sec.getBoolean("smart-build.layer-queue-enabled", false));
            project.setLayerQueueThreshold(sec.getDouble("smart-build.layer-queue-threshold", 98.0));
            project.setGoldenBlockEnabled(sec.getBoolean("smart-build.golden-block-enabled", true));
            project.setActiveLayerY(sec.getInt("smart-build.active-layer-y", Integer.MIN_VALUE));
            project.setBlueprintTableCoordKey(sec.getString("smart-build.blueprint-table", null));
            project.setFirstBlockPlacer(sec.getString("stones.first-placer", null));
            project.setFirstBlockAt(sec.getString("stones.first-at", null));
            project.setLastBlockPlacer(sec.getString("stones.last-placer", null));
            project.setLastBlockAt(sec.getString("stones.last-at", null));
            project.getTimelapseSnapshots().addAll(sec.getStringList("timelapse-snapshots"));
            ConfigurationSection trSec = sec.getConfigurationSection("trust-levels");
            if (trSec != null) {
                for (String tk : trSec.getKeys(false)) {
                    try { project.setTrustLevel(tk, TrustLevel.valueOf(trSec.getString(tk, "APPRENTICE"))); } catch (Exception ignored) {}
                }
            }
            for (String jLine : sec.getStringList("journal")) {
                String[] jp = jLine.split("\\|", 3);
                if (jp.length == 3) project.getJournal().add(new ProjectJournalEntry(jp[0], jp[1], jp[2]));
            }
            ConfigurationSection srSec = sec.getConfigurationSection("storage-registry");
            if (srSec != null) {
                StorageRegistry sr = project.getStorageRegistry();
                sr.setTrashFilterMode(srSec.getString("trash-filter-mode", "INHERIT"));
                sr.setMaxRowLength(srSec.getInt("max-row-length", 64));
                sr.setOnlyRequiredInSchematic(srSec.getBoolean("only-required-in-schematic", true));
                sr.setProtectContainersFromBuilders(srSec.getBoolean("protect-containers", true));
                sr.getConflictBlocks().addAll(srSec.getStringList("conflict-blocks"));
                ConfigurationSection catsSec = srSec.getConfigurationSection("categories");
                if (catsSec != null) {
                    for (String cid : catsSec.getKeys(false)) {
                        ConfigurationSection cs = catsSec.getConfigurationSection(cid);
                        if (cs == null) continue;
                        Material ic = Material.matchMaterial(cs.getString("icon", "CHEST"));
                        StorageCategory cat = new StorageCategory(cid, cs.getString("name", cid), ic, cs.getBoolean("allow-all-project", false));
                        cat.getAllowedItemKeys().addAll(cs.getStringList("items"));
                        sr.getCategories().put(cat.getId(), cat);
                    }
                }
                ConfigurationSection ancSec = srSec.getConfigurationSection("anchors");
                if (ancSec != null) {
                    for (String aid : ancSec.getKeys(false)) {
                        ConfigurationSection as = ancSec.getConfigurationSection(aid);
                        if (as == null) continue;
                        StorageAnchor.AnchorMode mode = StorageAnchor.AnchorMode.SINGLE;
                        try { mode = StorageAnchor.AnchorMode.valueOf(as.getString("mode", "SINGLE")); } catch (Exception ignored) {}
                        org.bukkit.block.BlockFace bf = org.bukkit.block.BlockFace.NORTH;
                        try { bf = org.bukkit.block.BlockFace.valueOf(as.getString("facing", "NORTH")); } catch (Exception ignored) {}
                        Integer sx = as.contains("sign-x") ? as.getInt("sign-x") : null;
                        Integer sy = as.contains("sign-y") ? as.getInt("sign-y") : null;
                        Integer sz = as.contains("sign-z") ? as.getInt("sign-z") : null;
                        StorageAnchor a = new StorageAnchor(aid, as.getString("category", ""), as.getString("world", "world"),
                                as.getInt("ax"), as.getInt("ay"), as.getInt("az"), sx, sy, sz, mode, bf);
                        a.getBoundCoords().addAll(as.getStringList("bound"));
                        sr.getAnchors().put(aid, a);
                    }
                }
                sr.rebuildBlockIndex();
            }
            project.setClosed(sec.getBoolean("closed", false));
            project.setGuildOnly(sec.getBoolean("guild-only", false));
            project.getPendingJoinRequests().addAll(sec.getStringList("join-requests"));
            ConfigurationSection ppSec = sec.getConfigurationSection("prize-pools");
            if (ppSec != null) {
                for (String catKey : ppSec.getKeys(false)) {
                    try {
                        PrizePoolCategory cat = PrizePoolCategory.valueOf(catKey);
                        ConfigurationSection cSec = ppSec.getConfigurationSection(catKey);
                        if (cSec == null) continue;
                        for (int place = 1; place <= 3; place++) {
                            List<?> raw = cSec.getList("place" + place);
                            if (raw != null) {
                                List<ItemStack> items = new ArrayList<>();
                                for (Object o : raw) if (o instanceof ItemStack is) items.add(is);
                                project.setPrizeItems(cat, place, items);
                            }
                        }
                    } catch (IllegalArgumentException ignored) {}
                }
            }
            ConfigurationSection escSec = sec.getConfigurationSection("escrow");
            if (escSec != null) {
                for (String u : escSec.getKeys(false)) {
                    try { project.getEscrowContributors().put(UUID.fromString(u), escSec.getDouble(u)); } catch (Exception ignored) {}
                }
            }
            ConfigurationSection teamSec = sec.getConfigurationSection("team-roles");
            if (teamSec != null) {
                for (String nick : teamSec.getKeys(false)) {
                    try { project.getTeamRoles().put(nick.toLowerCase(Locale.ROOT), ProjectRole.valueOf(teamSec.getString(nick, "BUILDER"))); }
                    catch (Exception ignored) {}
                }
            }
            ConfigurationSection supSec = sec.getConfigurationSection("supply-orders");
            if (supSec != null) {
                for (String oid : supSec.getKeys(false)) {
                    SupplyOrder o = SupplyOrder.loadFrom(oid, supSec.getConfigurationSection(oid));
                    if (o != null) project.getSupplyOrders().put(oid, o);
                }
            }
            ConfigurationSection histSec = sec.getConfigurationSection("schematic-history");
            if (histSec != null) {
                for (String vk : histSec.getKeys(false)) {
                    try {
                        SchematicVersion sv = SchematicVersion.loadFrom(Integer.parseInt(vk), histSec.getConfigurationSection(vk));
                        if (sv != null) project.getSchematicHistory().add(sv);
                    } catch (Exception ignored) {}
                }
            }
            project.setStorageRegion(BoundingBox3D.loadFrom(sec.getConfigurationSection("storage-region")));
            project.setLitematic(LitematicPlacementInfo.loadFrom(sec.getConfigurationSection("litematic")));
            project.getAnnouncedMilestones().addAll(sec.getIntegerList("announced-milestones"));
            project.getCompletionCommands().addAll(sec.getStringList("completion-commands"));
            project.getForemanNotes().addAll(sec.getStringList("foreman-notes"));
            project.getCoBuilders().addAll(sec.getStringList("co-builders"));
            ConfigurationSection prioSec = sec.getConfigurationSection("material-priorities");
            if (prioSec != null) {
                for (String key : prioSec.getKeys(false)) {
                    try { project.setMaterialPriority(key, MaterialPriority.valueOf(prioSec.getString(key, "NORMAL"))); }
                    catch (IllegalArgumentException ignored) {}
                }
            }

            ConfigurationSection reqSec = sec.getConfigurationSection("requirements");
            ConfigurationSection iconSec = sec.getConfigurationSection("custom-icons");
            if (reqSec != null) {
                for (String key : reqSec.getKeys(false)) {
                    String normalized = key.contains(":") ? key : ("vanilla:" + key);
                    ItemStack icon = iconSec != null ? iconSec.getItemStack(key) : null;
                    project.setRequirement(normalized, reqSec.getInt(key), icon);
                }
            }
            ConfigurationSection mapSec = sec.getConfigurationSection("placeholder-mappings");
            if (mapSec != null) {
                for (String materialName : mapSec.getKeys(false)) {
                    Material material = Material.matchMaterial(materialName);
                    if (material != null) project.getPlaceholderMappings().put(material, mapSec.getString(materialName, ""));
                }
                project.applyPlaceholderMappings();
            }

            ConfigurationSection statsSec = sec.getConfigurationSection("builder-stats");
            for (String line : sec.getStringList("custom-block-ledger")) {
                String[] parts = line.split("\t", 5);
                if (parts.length < 3) continue;
                try {
                    UUID uuid = UUID.fromString(parts[2]);
                    long placedAt = parts.length >= 5 ? Long.parseLong(parts[4]) : 0L;
                    String name = parts.length >= 4 ? parts[3] : "";
                    project.getCustomBlockLedger().put(parts[0],
                            new CustomBlockPlacement(parts[1], uuid, name, placedAt));
                } catch (IllegalArgumentException ignored) {
                }
            }
            if (statsSec != null) {
                Map<String, BuilderStat> loadedStats = new LinkedHashMap<>();
                for (String key : statsSec.getKeys(false)) {
                    ConfigurationSection ps = statsSec.getConfigurationSection(key);
                    if (ps != null) {
                        loadedStats.put(key.toLowerCase(Locale.ROOT),
                                new BuilderStat(ps.getString("name", key), ps.getInt("placed", 0), ps.getInt("broken", 0)));
                    }
                }
                project.replaceBuilderStats(loadedStats);
            }
            projects.put(project.getId(), project);
        }
        rebuildSpatialIndex();
        scanAllActiveProjects();
    }

    public void saveAll() {
        rebuildSpatialIndex();
        YamlConfiguration cfg = new YamlConfiguration();
        for (BuildProject p : projects.values()) {
            ConfigurationSection sec = cfg.createSection("projects." + p.getId());
            sec.set("name", p.getDisplayName());
            sec.set("description", p.getDescription());
            sec.set("purpose", p.getPurpose());
            if (p.getOwnerUuid() != null) sec.set("owner-uuid", p.getOwnerUuid().toString());
            sec.set("owner-name", p.getOwnerName());
            if (p.getLinkedSettlement() != null) sec.set("settlement", p.getLinkedSettlement());
            sec.set("state", p.getState().name());
            sec.set("count-placed-blocks", p.isCountPlacedBlocks());
            if (p.getCustomBlocksPlaced() > 0) sec.set("custom-blocks-placed", p.getCustomBlocksPlaced());
            if (p.getCustomBlockValue() > 0.0) sec.set("custom-block-value", p.getCustomBlockValue());
            if (!p.getCustomBlockLedger().isEmpty()) {
                List<String> ledgerLines = new ArrayList<>();
                for (Map.Entry<String, CustomBlockPlacement> e : p.getCustomBlockLedger().entrySet()) {
                    CustomBlockPlacement placement = e.getValue();
                    if (placement == null || placement.playerUuid() == null) continue;
                    ledgerLines.add(e.getKey() + "\t" + placement.itemKey() + "\t"
                            + placement.playerUuid() + "\t"
                            + (placement.playerName() != null ? placement.playerName() : "") + "\t"
                            + placement.placedAt());
                }
                sec.set("custom-block-ledger", ledgerLines);
            }
            sec.set("reward-pool", p.getRewardPool());
            if (p.getConstructorNpcId() >= 0) sec.set("constructor-npc-id", p.getConstructorNpcId());
            if (p.getConstructorSchematic() != null) sec.set("constructor-schematic", p.getConstructorSchematic());
            if (p.getCompletedAt() != null) sec.set("completed-at", p.getCompletedAt());
            if (p.getHologramLocation() != null) sec.set("hologram-location", p.getHologramLocation());
            if (p.getBoardLocation() != null) sec.set("board-location", p.getBoardLocation());
            if (p.getEscrowSafeCoordKey() != null) {
                sec.set("escrow-safe", p.getEscrowSafeCoordKey());
                sec.set("escrow-safe-diamonds", p.getPhysicalEscrowDiamonds());
            }
            if (p.getMinSupplierLevel() > 0) sec.set("min-supplier-lvl", p.getMinSupplierLevel());
            if (p.getMinMasonLevel() > 0) sec.set("min-mason-lvl", p.getMinMasonLevel());
            if (p.getMinDecoratorLevel() > 0) sec.set("min-decorator-lvl", p.getMinDecoratorLevel());
            sec.set("smart-build.anti-misplace", p.getAntiMisplaceMode().name());
            sec.set("smart-build.layer-queue-enabled", p.isLayerQueueEnabled());
            sec.set("smart-build.layer-queue-threshold", p.getLayerQueueThreshold());
            sec.set("smart-build.golden-block-enabled", p.isGoldenBlockEnabled());
            if (p.getActiveLayerY() != Integer.MIN_VALUE) sec.set("smart-build.active-layer-y", p.getActiveLayerY());
            sec.set("smart-build.blueprint-table", p.getBlueprintTableCoordKey());
            sec.set("stones.first-placer", p.getFirstBlockPlacer());
            sec.set("stones.first-at", p.getFirstBlockAt());
            sec.set("stones.last-placer", p.getLastBlockPlacer());
            sec.set("stones.last-at", p.getLastBlockAt());
            sec.set("timelapse-snapshots", new ArrayList<>(p.getTimelapseSnapshots()));
            if (!p.getTrustLevels().isEmpty()) {
                ConfigurationSection trSec = sec.createSection("trust-levels");
                for (var te : p.getTrustLevels().entrySet()) trSec.set(te.getKey(), te.getValue().name());
            }
            if (!p.getJournal().isEmpty()) {
                List<String> jOut = new ArrayList<>();
                for (ProjectJournalEntry je : p.getJournal()) jOut.add(je.time() + "|" + je.category() + "|" + je.message());
                sec.set("journal", jOut);
            }
            StorageRegistry sr = p.getStorageRegistry();
            if (!sr.getCategories().isEmpty() || !sr.getAnchors().isEmpty() || !sr.getConflictBlocks().isEmpty()
                    || !"INHERIT".equals(sr.getTrashFilterMode()) || sr.getMaxRowLength() != 64) {
                ConfigurationSection srSec = sec.createSection("storage-registry");
                srSec.set("trash-filter-mode", sr.getTrashFilterMode());
                srSec.set("max-row-length", sr.getMaxRowLength());
                srSec.set("only-required-in-schematic", sr.isOnlyRequiredInSchematic());
                srSec.set("protect-containers", sr.isProtectContainersFromBuilders());
                if (!sr.getConflictBlocks().isEmpty()) srSec.set("conflict-blocks", new ArrayList<>(sr.getConflictBlocks()));
                if (!sr.getCategories().isEmpty()) {
                    ConfigurationSection catsSec = srSec.createSection("categories");
                    for (StorageCategory cat : sr.getCategories().values()) {
                        ConfigurationSection cs = catsSec.createSection(cat.getId());
                        cs.set("name", cat.getDisplayName());
                        cs.set("icon", cat.getIcon().name());
                        cs.set("allow-all-project", cat.isAllowAllProjectMaterials());
                        cs.set("items", new ArrayList<>(cat.getAllowedItemKeys()));
                    }
                }
                if (!sr.getAnchors().isEmpty()) {
                    ConfigurationSection ancSec = srSec.createSection("anchors");
                    for (StorageAnchor a : sr.getAnchors().values()) {
                        ConfigurationSection as = ancSec.createSection(a.getAnchorId());
                        as.set("category", a.getCategoryId());
                        as.set("world", a.getWorldName());
                        as.set("ax", a.getAnchorX());
                        as.set("ay", a.getAnchorY());
                        as.set("az", a.getAnchorZ());
                        if (a.hasSign()) {
                            as.set("sign-x", a.getSignX());
                            as.set("sign-y", a.getSignY());
                            as.set("sign-z", a.getSignZ());
                        }
                        as.set("mode", a.getMode().name());
                        as.set("facing", a.getFacing().name());
                        as.set("bound", new ArrayList<>(a.getBoundCoords()));
                    }
                }
            }
            sec.set("closed", p.isClosed());
            sec.set("guild-only", p.isGuildOnly());
            if (!p.getPendingJoinRequests().isEmpty()) sec.set("join-requests", new ArrayList<>(p.getPendingJoinRequests()));
            if (!p.getPrizePools().isEmpty()) {
                ConfigurationSection ppSec = sec.createSection("prize-pools");
                for (Map.Entry<PrizePoolCategory, Map<Integer, List<ItemStack>>> ce : p.getPrizePools().entrySet()) {
                    ConfigurationSection cSec = ppSec.createSection(ce.getKey().name());
                    for (Map.Entry<Integer, List<ItemStack>> pe : ce.getValue().entrySet()) {
                        if (!pe.getValue().isEmpty()) cSec.set("place" + pe.getKey(), pe.getValue());
                    }
                }
            }
            if (!p.getEscrowContributors().isEmpty()) {
                ConfigurationSection escSec = sec.createSection("escrow");
                for (Map.Entry<UUID, Double> e : p.getEscrowContributors().entrySet()) escSec.set(e.getKey().toString(), e.getValue());
            }
            if (!p.getTeamRoles().isEmpty()) {
                ConfigurationSection teamSec = sec.createSection("team-roles");
                for (Map.Entry<String, ProjectRole> e : p.getTeamRoles().entrySet()) teamSec.set(e.getKey(), e.getValue().name());
            }
            if (!p.getSupplyOrders().isEmpty()) {
                ConfigurationSection supSec = sec.createSection("supply-orders");
                for (SupplyOrder o : p.getSupplyOrders().values()) o.saveTo(supSec.createSection(o.getOrderId()));
            }
            if (!p.getSchematicHistory().isEmpty()) {
                ConfigurationSection histSec = sec.createSection("schematic-history");
                for (SchematicVersion sv : p.getSchematicHistory()) sv.saveTo(histSec.createSection(String.valueOf(sv.getVersion())));
            }
            p.getBuildRegion().saveTo(sec.createSection("build-region"));
            if (p.getExplicitStorageRegion() != null) p.getExplicitStorageRegion().saveTo(sec.createSection("storage-region"));
            if (p.getLitematic() != null) p.getLitematic().saveTo(sec.createSection("litematic"));
            sec.set("announced-milestones", new ArrayList<>(p.getAnnouncedMilestones()));
            sec.set("completion-commands", p.getCompletionCommands());
            sec.set("foreman-notes", p.getForemanNotes());
            sec.set("co-builders", new ArrayList<>(p.getCoBuilders()));
            if (!p.getMaterialPriorities().isEmpty()) {
                ConfigurationSection prioSec = sec.createSection("material-priorities");
                for (Map.Entry<String, MaterialPriority> e : p.getMaterialPriorities().entrySet()) {
                    prioSec.set(e.getKey(), e.getValue().name());
                }
            }

            ConfigurationSection reqSec = sec.createSection("requirements");
            for (Map.Entry<String, Integer> e : p.getRequiredItems().entrySet()) {
                reqSec.set(e.getKey(), e.getValue());
            }
            if (!p.getPlaceholderMappings().isEmpty()) {
                ConfigurationSection mapSec = sec.createSection("placeholder-mappings");
                for (Map.Entry<Material, String> e : p.getPlaceholderMappings().entrySet()) {
                    if (e.getKey() != null && e.getValue() != null && !e.getValue().isBlank()) {
                        mapSec.set(e.getKey().name(), e.getValue());
                    }
                }
            }
            if (!p.getCustomIcons().isEmpty()) {
                ConfigurationSection iconSec = sec.createSection("custom-icons");
                for (Map.Entry<String, ItemStack> e : p.getCustomIcons().entrySet()) {
                    iconSec.set(e.getKey(), e.getValue());
                }
            }
            if (!p.getBuilderStats().isEmpty()) {
                ConfigurationSection statsSec = sec.createSection("builder-stats");
                for (Map.Entry<String, BuilderStat> e : p.getBuilderStats().entrySet()) {
                    ConfigurationSection ps = statsSec.createSection(e.getKey());
                    ps.set("name", e.getValue().getPlayerName());
                    ps.set("placed", e.getValue().getPlaced());
                    ps.set("broken", e.getValue().getBroken());
                }
            }
        }
        String serialized = cfg.saveToString();
        plugin.getScheduler().runAsync(() -> {
            try {
                java.nio.file.Files.writeString(storageFile.toPath(), serialized, java.nio.charset.StandardCharsets.UTF_8);
            } catch (IOException e) {
                plugin.getLogger().severe("Не удалось сохранить projects.yml: " + e.getMessage());
            }
        });
        for (BuildProject p : projects.values()) plugin.getDatabaseService().saveBuilderStatsAsync(p);
    }
}
