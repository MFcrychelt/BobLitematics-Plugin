package me.minecavern.projects.service;

import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.model.*;
import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.persistence.PersistentDataType;

import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Этап 3 (v19.0): Умная стройка по BlueprintGrid, Anti-Misplace, Очередь слоёв, /bob missing,
 * Радар Hot/Cold (выкл по умолч.), Чертёжный стол, Build Streak, Золотой блок (O(1) под Folia),
 * Синергия «Плечом к плечу», Контроль качества, Летопись стройки (книга) и Респект.
 */
public class SmartBuildService implements Listener {
    private static final String PDC_COSMETIC_FW = "bob_cosmetic_fw";

    private record StreakState(int streak, long lastPlaceMs) {}
    private record WrongPlaceRecord(UUID placerUuid, long placedAtMs) {}
    private record GoldenTarget(String projectId, String worldName, int x, int y, int z, long expiresAtMs) {}
    private record CachedPos(String worldName, double x, double y, double z, long updatedAtMs) {}

    private final MineCavernProjectsPlugin plugin;
    private final NamespacedKey cosmeticFwKey;

    private final Map<String, BlueprintGrid> grids = new ConcurrentHashMap<>();
    private final Map<String, Set<Long>> rewardedPositions = new ConcurrentHashMap<>();
    private final Map<String, Map<Integer, Set<Long>>> remainingByLayer = new ConcurrentHashMap<>();
    private final Map<String, Long> lastProjectActivityMs = new ConcurrentHashMap<>();
    private final Map<String, GoldenTarget> activeGoldenBlocks = new ConcurrentHashMap<>();

    private final Map<UUID, StreakState> playerStreaks = new ConcurrentHashMap<>();
    private final Map<String, WrongPlaceRecord> lastWrongPlacers = new ConcurrentHashMap<>();
    private final Map<String, Deque<Long>> qualityPairTimestamps = new ConcurrentHashMap<>();
    private final Map<UUID, Long> missingCooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, Long> respectCooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> respectReceivedCount = new ConcurrentHashMap<>();
    private final Map<UUID, CachedPos> playerPosCache = new ConcurrentHashMap<>();

    // Личные настройки игроков
    private final Set<UUID> radarEnabledPlayers = ConcurrentHashMap.newKeySet();
    private final Set<UUID> mutedSoundPlayers = ConcurrentHashMap.newKeySet();
    private final Set<UUID> radarLoopActive = ConcurrentHashMap.newKeySet();

    public SmartBuildService(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
        this.cosmeticFwKey = new NamespacedKey(plugin, PDC_COSMETIC_FW);
    }

    public void start() {
        reloadAllGridsAsync();
        long intervalTicks = Math.max(600L, plugin.getConfig().getLong("smart-build.golden-block.interval-seconds", 360L) * 20L);
        plugin.getScheduler().runGlobalTimer(this::tickGoldenBlocks, 400L, intervalTicks);
        plugin.getScheduler().runGlobalTimer(this::tickGoldenBlockParticles, 20L, 15L);
    }

    public void reloadAllGridsAsync() {
        for (BuildProject p : plugin.getProjectManager().getProjects()) {
            if (p.getState() == ProjectState.ACTIVE && p.getLitematic() != null) {
                loadGridAsync(p);
            }
        }
    }

    public void loadGridAsync(BuildProject project) {
        if (project == null || project.getLitematic() == null) return;
        String id = project.getId();
        LitematicPlacementInfo info = project.getLitematic();
        Path file = plugin.getLitematicaSyncService().resolveSchematic(info.getFileName());
        plugin.getScheduler().runAsync(() -> {
            try {
                BlueprintGrid grid = LitematicParser.parseBlueprintGrid(file, info);
                if (grid != null) {
                    grids.put(id, grid);
                    initLayerTracking(project, grid);
                }
            } catch (Exception e) {
                plugin.getLogger().warning("[SmartBuild] Не удалось построить BlueprintGrid для " + id + ": " + e.getMessage());
            }
        });
    }

    public void cleanupProject(String projectId) {
        if (projectId == null) return;
        String key = projectId.toLowerCase(Locale.ROOT);
        grids.remove(key);
        remainingByLayer.remove(key);
        rewardedPositions.remove(key);
        activeGoldenBlocks.remove(key);
        lastProjectActivityMs.remove(key);
    }

    public void invalidateGrid(String projectId) {
        if (projectId == null) return;
        String key = projectId.toLowerCase(Locale.ROOT);
        grids.remove(key);
        remainingByLayer.remove(key);
        activeGoldenBlocks.remove(key);
    }

    public BlueprintGrid getGrid(String projectId) {
        return projectId == null ? null : grids.get(projectId.toLowerCase(Locale.ROOT));
    }

    private void initLayerTracking(BuildProject project, BlueprintGrid grid) {
        String id = project.getId();
        if (project.getActiveLayerY() < grid.getMinY() || project.getActiveLayerY() > grid.getMaxY()) {
            project.setActiveLayerY(grid.findFirstNonEmptyLayerY());
        }
        Map<Integer, Set<Long>> layerMap = new ConcurrentHashMap<>();
        for (int y = grid.getMinY(); y <= grid.getMaxY(); y++) {
            if (grid.getRequiredForLayerY(y) > 0) {
                Set<Long> coords = ConcurrentHashMap.newKeySet();
                coords.addAll(grid.getCoordsForLayerY(y));
                layerMap.put(y, coords);
            }
        }
        remainingByLayer.put(id, layerMap);
    }

    // ==================== 1. Валидация Anti-Misplace (HIGH priority) ====================
    public boolean handleBlockPlaceValidation(BuildProject project, Player player, Block placed) {
        BlueprintGrid grid = getGrid(project.getId());
        if (grid == null) return true;
        if (!placed.getWorld().getName().equalsIgnoreCase(grid.getWorldName())) return true;

        BlockData expected = grid.getExpected(placed.getX(), placed.getY(), placed.getZ());
        if (expected == null) return true;

        AntiMisplaceMode mode = project.getAntiMisplaceMode();
        if (mode == AntiMisplaceMode.OFF) return true;

        if (!BlueprintGrid.matchesBlock(expected, placed.getBlockData())) {
            String ck = StorageRegistry.coordKey(placed);
            if (lastWrongPlacers.size() > 10_000) {
                long cutoff = System.currentTimeMillis() - 120_000L;
                lastWrongPlacers.values().removeIf(r -> r.placedAtMs() < cutoff);
                if (lastWrongPlacers.size() > 10_000) lastWrongPlacers.clear();
            }
            lastWrongPlacers.put(ck, new WrongPlaceRecord(player.getUniqueId(), System.currentTimeMillis()));
            resetStreak(player.getUniqueId());

            Location center = placed.getLocation().add(0.5, 0.5, 0.5);
            player.spawnParticle(Particle.DUST, center, 10, 0.3, 0.3, 0.3,
                    new Particle.DustOptions(Color.fromRGB(235, 64, 52), 1.2f));
            if (!isSoundMuted(player.getUniqueId())) {
                player.playSound(center, Sound.BLOCK_NOTE_BLOCK_BASS, 0.55f, 0.7f);
            }
            player.sendActionBar(Component.text("§cОшибка: здесь нужен §f" + BlueprintGrid.describeExpected(expected)));
            return mode != AntiMisplaceMode.STRICT_CANCEL;
        }
        return true;
    }

    // ==================== 2. Умная обработка успешной установки блока (MONITOR) ====================
    public void onVerifiedBlockPlace(BuildProject project, Player player, Block placed) {
        UUID uuid = player.getUniqueId();
        updatePosCache(player);
        lastProjectActivityMs.put(project.getId(), System.currentTimeMillis());
        project.recordStonePlacement(player.getName());

        BlueprintGrid grid = getGrid(project.getId());
        if (grid == null || !placed.getWorld().getName().equalsIgnoreCase(grid.getWorldName())) {
            return;
        }

        BlockData expected = grid.getExpected(placed.getX(), placed.getY(), placed.getZ());
        if (expected == null) return;
        if (!BlueprintGrid.matchesBlock(expected, placed.getBlockData())) return;

        long packed = BlueprintGrid.packCoord(placed.getX(), placed.getY(), placed.getZ());
        String ck = StorageRegistry.coordKey(placed);

        // Удаляем из непоставленных координат слоя (O(1))
        Map<Integer, Set<Long>> layerMap = remainingByLayer.get(project.getId());
        if (layerMap != null) {
            Set<Long> rem = layerMap.get(placed.getY());
            if (rem != null) rem.remove(packed);
        }

        // Контроль качества (исправление чужой ошибки за 15 сек, <=10/ч на пару)
        WrongPlaceRecord wrong = lastWrongPlacers.remove(ck);
        if (wrong != null && !wrong.placerUuid().equals(uuid)
                && System.currentTimeMillis() - wrong.placedAtMs() <= 15_000L) {
            if (allowQualityReward(uuid, wrong.placerUuid())) {
                int qcBonus = plugin.getConfig().getInt("smart-build.quality-control.bonus-points", 3);
                plugin.getSeasonLeagueService().recordBlockDelta(player.getName(), qcBonus);
                plugin.getPlayerProfileService().addDecoratorXp(player, qcBonus * 2);
                player.sendActionBar(Component.text("§a» Контроль качества! §a+" + qcBonus + " очков репутации"));
            }
        }

        // Проверка Золотого блока (O(1))
        GoldenTarget gt = activeGoldenBlocks.get(project.getId());
        if (gt != null && gt.x() == placed.getX() && gt.y() == placed.getY() && gt.z() == placed.getZ()
                && gt.worldName().equalsIgnoreCase(placed.getWorld().getName())) {
            if (activeGoldenBlocks.remove(project.getId(), gt)) {
                int gBonus = plugin.getConfig().getInt("smart-build.golden-block.bonus-points", 40);
                plugin.getSeasonLeagueService().recordBlockDelta(player.getName(), gBonus);
                plugin.getPlayerProfileService().addMasonXp(player, gBonus);
                if (!isSoundMuted(uuid)) {
                    player.playSound(placed.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.9f, 1.35f);
                }
                broadcastNearby(placed.getLocation(), 64.0, plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.COPPER
                        + "★ " + player.getName() + " первым закрыл Золотой блок! (+" + gBonus + " очков)");
            }
        }

        // Анти-накрутка: очки за координату начисляются ровно 1 раз!
        Set<Long> rewarded = rewardedPositions.computeIfAbsent(project.getId(), k -> ConcurrentHashMap.newKeySet());
        if (rewarded.add(packed)) {
            int streak = incrementStreak(uuid);
            double combo = BlueprintGrid.calculateComboMultiplier(streak);
            double complexity = BlueprintGrid.calculateComplexity(placed.getType());
            double height = BlueprintGrid.calculateHeightBonus(placed.getY(), project.getBuildRegion().getMinY());
            double synergy = hasTeammateNearby(project, player, 20.0) ? 1.15 : 1.0;

            int pts = BlueprintGrid.calculateBlockPoints(complexity, height, combo, synergy);
            if (pts > 1) {
                plugin.getSeasonLeagueService().recordBlockDelta(player.getName(), pts - 1);
            }
            if (complexity >= 1.5) {
                plugin.getPlayerProfileService().addDecoratorXp(player, pts);
            }

            if (!isSoundMuted(uuid) && streak >= 3) {
                float pitch = 0.8f + Math.min(0.8f, streak * 0.01f);
                player.playSound(placed.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.35f, pitch);
            }
            if (streak > 0 && streak % 10 == 0) {
                String synTag = synergy > 1.0 ? " §d[Плечом к плечу ×1.15]" : "";
                player.sendActionBar(Component.text("§6Комбо ×" + String.format(Locale.US, "%.2f", combo)
                        + " §7(" + streak + " подряд)" + synTag));
            }
        }

        // Проверка Очереди слоёв и Финишёра слоя
        checkLayerCompletion(project, grid, player, placed.getY());
    }

    public void onBlockBrokenInZone(BuildProject project, Player player, Block broken) {
        resetStreak(player.getUniqueId());
        BlueprintGrid grid = getGrid(project.getId());
        if (grid == null || !broken.getWorld().getName().equalsIgnoreCase(grid.getWorldName())) return;
        BlockData expected = grid.getExpected(broken.getX(), broken.getY(), broken.getZ());
        if (expected != null) {
            long packed = BlueprintGrid.packCoord(broken.getX(), broken.getY(), broken.getZ());
            Map<Integer, Set<Long>> layerMap = remainingByLayer.get(project.getId());
            if (layerMap != null) {
                Set<Long> rem = layerMap.get(broken.getY());
                if (rem != null) rem.add(packed);
            }
        }
    }

    // ==================== 3. Очередь слоёв и Финишёр слоя ====================
    private void checkLayerCompletion(BuildProject project, BlueprintGrid grid, Player finisher, int placedY) {
        if (!project.isLayerQueueEnabled()) return;
        int curY = project.getActiveLayerY();
        if (curY < grid.getMinY() || curY > grid.getMaxY()) {
            curY = grid.findFirstNonEmptyLayerY();
            project.setActiveLayerY(curY);
        }
        if (placedY != curY) return;

        int required = grid.getRequiredForLayerY(curY);
        if (required <= 0) return;
        Map<Integer, Set<Long>> layerMap = remainingByLayer.get(project.getId());
        int remaining = (layerMap != null && layerMap.containsKey(curY)) ? layerMap.get(curY).size() : 0;
        double pct = ((double) (required - remaining) / required) * 100.0;

        if (pct >= project.getLayerQueueThreshold()) {
            int minBlocks = plugin.getConfig().getInt("smart-build.layer-finisher.min-layer-blocks", 20);
            int bonus = plugin.getConfig().getInt("smart-build.layer-finisher.bonus-points", 25);
            if (required >= minBlocks) {
                plugin.getSeasonLeagueService().recordBlockDelta(finisher.getName(), bonus);
                plugin.getPlayerProfileService().addMasonXp(finisher, bonus);
                spawnCosmeticFirework(finisher.getLocation().add(0, 1.2, 0));
            }
            project.addJournalEntry("MILESTONE", "Слой Y=" + curY + " завершён (" + String.format(Locale.US, "%.0f", pct)
                    + "%) — финишёр: " + finisher.getName());
            broadcastNearby(finisher.getLocation(), 64.0, plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD
                    + "» " + finisher.getName() + " завершил слой Y=" + curY + " проекта «" + project.getDisplayName() + "»!");

            int nextY = grid.findNextNonEmptyLayerY(curY);
            if (nextY != -1) {
                project.setActiveLayerY(nextY);
                if (project.getLitematic() != null) {
                    project.getLitematic().setLayerState("SINGLE_LAYER", "Y", nextY, nextY, nextY, grid.getMinY(), nextY);
                    plugin.getLitematicaSyncService().broadcastLayerState(project);
                }
                broadcastNearby(finisher.getLocation(), 64.0, plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAGE
                        + "▲ Открыт следующий слой: Y=" + nextY + " (" + grid.getRequiredForLayerY(nextY) + " блоков).");
            }
            plugin.getProjectManager().saveAll();
        }
    }

    private void spawnCosmeticFirework(Location loc) {
        if (loc.getWorld() == null) return;
        plugin.getScheduler().runAtLocation(loc, () -> {
            Firework fw = loc.getWorld().spawn(loc, Firework.class, f -> {
                FireworkMeta meta = f.getFireworkMeta();
                meta.addEffect(FireworkEffect.builder()
                        .withColor(Color.LIME, Color.AQUA)
                        .withFade(Color.YELLOW)
                        .with(FireworkEffect.Type.STAR)
                        .trail(true)
                        .build());
                meta.setPower(0);
                f.setFireworkMeta(meta);
                f.getPersistentDataContainer().set(cosmeticFwKey, PersistentDataType.BYTE, (byte) 1);
            });
            plugin.getScheduler().runForEntityDelayed(fw, fw::detonate, 2L);
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCosmeticFireworkDamage(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Firework fw
                && fw.getPersistentDataContainer().has(cosmeticFwKey, PersistentDataType.BYTE)) {
            event.setCancelled(true);
        }
    }

    // ==================== 4. Подсветка пропущенных блоков (/bob missing) ====================
    public void triggerMissingHighlight(Player player, BuildProject project) {
        if (player == null || project == null) return;
        BlueprintGrid grid = getGrid(project.getId());
        if (grid == null) {
            player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAND + "У проекта нет загруженной схемы .litematic для поиска пропусков.");
            return;
        }
        long now = System.currentTimeMillis();
        long cdMs = plugin.getConfig().getLong("smart-build.missing-highlight.cooldown-seconds", 10L) * 1000L;
        long last = missingCooldowns.getOrDefault(player.getUniqueId(), 0L);
        if (now - last < cdMs) {
            long wait = Math.max(1, (cdMs - (now - last)) / 1000L);
            player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "Подождите " + wait + " сек. перед повторным поиском пропусков.");
            return;
        }

        double unlockPct = plugin.getConfig().getDouble("smart-build.missing-highlight.unlock-percent", 98.0);
        int targetY = project.isLayerQueueEnabled()
                ? (project.getActiveLayerY() >= grid.getMinY() ? project.getActiveLayerY() : grid.findFirstNonEmptyLayerY())
                : player.getLocation().getBlockY();

        int reqOnLayer = grid.getRequiredForLayerY(targetY);
        Map<Integer, Set<Long>> layerMap = remainingByLayer.get(project.getId());
        Set<Long> rem = layerMap != null ? layerMap.get(targetY) : null;

        if (reqOnLayer > 0 && rem != null) {
            double pct = ((double) (reqOnLayer - rem.size()) / reqOnLayer) * 100.0;
            if (pct < unlockPct && !project.canManage(player)) {
                player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAND + "Подсветка пропусков открывается при "
                        + String.format(Locale.US, "%.0f%%", unlockPct) + " готовности слоя (сейчас "
                        + String.format(Locale.US, "%.1f%%", pct) + ").");
                return;
            }
        }

        List<Location> found = new ArrayList<>();
        World world = Bukkit.getWorld(grid.getWorldName());
        if (world == null || !world.equals(player.getWorld())) {
            player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "Вы находитесь в другом мире.");
            return;
        }

        Location pLoc = player.getLocation();
        List<Long> candidates = new ArrayList<>();
        if (rem != null && !rem.isEmpty()) {
            candidates.addAll(rem);
        } else {
            // Если слой игрока пуст, ищем по всем слоям рядом
            if (layerMap != null) {
                for (Set<Long> s : layerMap.values()) {
                    candidates.addAll(s);
                    if (candidates.size() >= 200) break;
                }
            }
        }

        candidates.sort(Comparator.comparingDouble(packed -> {
            double dx = BlueprintGrid.unpackX(packed) + 0.5 - pLoc.getX();
            double dy = BlueprintGrid.unpackY(packed) + 0.5 - pLoc.getY();
            double dz = BlueprintGrid.unpackZ(packed) + 0.5 - pLoc.getZ();
            return dx * dx + dy * dy + dz * dz;
        }));

        int maxPoints = Math.min(10, plugin.getConfig().getInt("smart-build.missing-highlight.max-points", 10));
        for (long packed : candidates) {
            int bx = BlueprintGrid.unpackX(packed);
            int by = BlueprintGrid.unpackY(packed);
            int bz = BlueprintGrid.unpackZ(packed);
            Location loc = new Location(world, bx + 0.5, by + 0.5, bz + 0.5);
            if (loc.distanceSquared(pLoc) > 48.0 * 48.0) continue;
            found.add(loc);
            if (found.size() >= maxPoints) break;
        }

        if (found.isEmpty()) {
            player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "Пропущенных блоков поблизости не найдено!");
            return;
        }

        missingCooldowns.put(player.getUniqueId(), now);
        player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAGE + "» Подсвечено пропущенных блоков: "
                + me.minecavern.projects.util.BobTheme.IVORY + found.size() + me.minecavern.projects.util.BobTheme.SLATE + " (на 12 сек.)");
        for (int pulse = 0; pulse < 12; pulse++) {
            long delay = pulse * 20L;
            plugin.getScheduler().runForEntityDelayed(player, () -> {
                if (!player.isOnline()) return;
                for (Location l : found) {
                    player.spawnParticle(Particle.END_ROD, l, 3, 0.15, 0.15, 0.15, 0.0);
                    player.spawnParticle(Particle.WAX_ON, l, 2, 0.2, 0.2, 0.2, 0.0);
                }
            }, delay);
        }
    }

    // ==================== 5. Звуковой и визуальный радар Hot/Cold (выкл по умолч.) ====================
    public boolean toggleRadar(Player player) {
        UUID uuid = player.getUniqueId();
        if (radarEnabledPlayers.remove(uuid)) {
            return false;
        }
        radarEnabledPlayers.add(uuid);
        ensureRadarLoop(player);
        return true;
    }

    public boolean isRadarEnabled(UUID uuid) {
        return radarEnabledPlayers.contains(uuid);
    }

    public boolean toggleSounds(Player player) {
        UUID uuid = player.getUniqueId();
        if (mutedSoundPlayers.remove(uuid)) {
            return true; // звуки включены
        }
        mutedSoundPlayers.add(uuid);
        return false; // звуки выключены
    }

    public boolean isSoundMuted(UUID uuid) {
        return mutedSoundPlayers.contains(uuid);
    }

    private void ensureRadarLoop(Player player) {
        UUID uuid = player.getUniqueId();
        if (!radarLoopActive.add(uuid)) return;
        scheduleNextRadarTick(player);
    }

    private void scheduleNextRadarTick(Player player) {
        UUID uuid = player.getUniqueId();
        plugin.getScheduler().runForEntityDelayed(player, () -> {
            if (!player.isOnline() || !radarEnabledPlayers.contains(uuid)) {
                radarLoopActive.remove(uuid);
                return;
            }
            try {
                runRadarPulse(player);
            } catch (Exception ignored) {}
            scheduleNextRadarTick(player);
        }, 6L);
    }

    private void runRadarPulse(Player player) {
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (hand.getType().isAir() || !hand.getType().isBlock()) return;
        Block target = player.getTargetBlockExact(5);
        if (target == null) return;
        BlockFace face = player.getTargetBlockFace(5);
        if (face == null) return;
        Block placeAt = target.getRelative(face);

        List<BuildProject> projects = plugin.getProjectManager().findProjectsContaining(placeAt.getLocation());
        if (projects.isEmpty()) return;

        for (BuildProject p : projects) {
            BlueprintGrid grid = getGrid(p.getId());
            if (grid == null) continue;
            BlockData expected = grid.getExpected(placeAt.getX(), placeAt.getY(), placeAt.getZ());
            if (expected != null && expected.getMaterial() == hand.getType()) {
                Location center = placeAt.getLocation().add(0.5, 0.5, 0.5);
                player.spawnParticle(Particle.WAX_ON, center, 1, 0.1, 0.1, 0.1, 0.0);
                if (!isSoundMuted(player.getUniqueId())) {
                    player.playSound(center, Sound.BLOCK_AMETHYST_CLUSTER_STEP, 0.25f, 1.4f);
                }
                return;
            }
        }
    }

    // ==================== 6. Золотой блок (O(1), Folia-safe) ====================
    private void tickGoldenBlocks() {
        long now = System.currentTimeMillis();
        long durationMs = plugin.getConfig().getLong("smart-build.golden-block.duration-seconds", 180L) * 1000L;
        activeGoldenBlocks.values().removeIf(g -> g.expiresAtMs() < now);

        for (BuildProject p : plugin.getProjectManager().getProjects()) {
            if (p.getState() != ProjectState.ACTIVE || !p.isGoldenBlockEnabled()) continue;
            if (activeGoldenBlocks.containsKey(p.getId())) continue;
            long lastAct = lastProjectActivityMs.getOrDefault(p.getId(), 0L);
            if (now - lastAct > 120_000L) continue; // только для активных за последние 2 минуты

            BlueprintGrid grid = getGrid(p.getId());
            Map<Integer, Set<Long>> layerMap = remainingByLayer.get(p.getId());
            if (grid == null || layerMap == null || layerMap.isEmpty()) continue;

            int y = (p.getActiveLayerY() >= grid.getMinY() && p.getActiveLayerY() <= grid.getMaxY())
                    ? p.getActiveLayerY() : grid.findFirstNonEmptyLayerY();
            Set<Long> rem = layerMap.get(y);
            if (rem == null || rem.isEmpty()) {
                for (Set<Long> s : layerMap.values()) {
                    if (!s.isEmpty()) { rem = s; break; }
                }
            }
            if (rem == null || rem.isEmpty()) continue;

            // O(1) выбор случайной координаты
            Long[] arr = rem.toArray(new Long[0]);
            if (arr.length == 0) continue;
            long picked = arr[ThreadLocalRandom.current().nextInt(arr.length)];
            int gx = BlueprintGrid.unpackX(picked);
            int gy = BlueprintGrid.unpackY(picked);
            int gz = BlueprintGrid.unpackZ(picked);
            activeGoldenBlocks.put(p.getId(), new GoldenTarget(p.getId(), grid.getWorldName(), gx, gy, gz, now + durationMs));
        }
    }

    private void tickGoldenBlockParticles() {
        if (activeGoldenBlocks.isEmpty()) return;
        long now = System.currentTimeMillis();
        for (GoldenTarget gt : activeGoldenBlocks.values()) {
            if (gt.expiresAtMs() < now) continue;
            World w = Bukkit.getWorld(gt.worldName());
            if (w == null) continue;
            Location loc = new Location(w, gt.x() + 0.5, gt.y() + 0.5, gt.z() + 0.5);
            for (Player pl : Bukkit.getOnlinePlayers()) {
                if (!pl.getWorld().equals(w)) continue;
                CachedPos cp = playerPosCache.get(pl.getUniqueId());
                if (cp != null && cp.worldName().equals(w.getName())) {
                    double dx = cp.x() - loc.getX(), dy = cp.y() - loc.getY(), dz = cp.z() - loc.getZ();
                    if (dx * dx + dy * dy + dz * dz > 32.0 * 32.0) continue;
                }
                plugin.getScheduler().runForEntityDelayed(pl, () -> {
                    if (pl.isOnline() && pl.getWorld().equals(w) && pl.getLocation().distanceSquared(loc) <= 1024.0) {
                        pl.spawnParticle(Particle.WAX_ON, loc, 2, 0.25, 0.25, 0.25, 0.0);
                        pl.spawnParticle(Particle.END_ROD, loc, 1, 0.15, 0.15, 0.15, 0.0);
                    }
                }, 1L);
            }
        }
    }

    // ==================== 7. Чертёжный стол (CARTOGRAPHY_TABLE / LOOM) ====================
    public boolean bindBlueprintTable(BuildProject project, Player player, Block target) {
        if (target == null || (target.getType() != Material.CARTOGRAPHY_TABLE && target.getType() != Material.LOOM)) {
            player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "Смотрите на Картографический стол или Ткацкий станок!");
            return false;
        }
        String ck = StorageRegistry.coordKey(target);
        project.setBlueprintTableCoordKey(ck);
        project.addJournalEntry("INFO", player.getName() + " привязал Чертёжный стол проекта.");
        plugin.getProjectManager().saveAll();
        player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "» Чертёжный стол привязан! Обычный ПКМ откроет проект, Shift+ПКМ — ванильный стол.");
        return true;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlueprintTableInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND) return;
        Block b = event.getClickedBlock();
        if (b == null || (b.getType() != Material.CARTOGRAPHY_TABLE && b.getType() != Material.LOOM)) return;
        if (event.getPlayer().isSneaking()) return; // Shift+ПКМ оставляет ванильный интерфейс!

        String ck = StorageRegistry.coordKey(b);
        for (BuildProject p : plugin.getProjectManager().getProjects()) {
            if (ck.equals(p.getBlueprintTableCoordKey())) {
                event.setCancelled(true);
                plugin.getGuiManager().openProjectDetails(event.getPlayer(), p);
                return;
            }
        }
    }

    // ==================== 8. Быстрый «Респект» коллеге (анти-конфликтный) ====================
    public boolean giveRespect(Player from, Player target) {
        if (!plugin.getConfig().getBoolean("social.respect.enabled", true)) {
            from.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "Система благодарностей отключена на сервере.");
            return false;
        }
        if (from.getUniqueId().equals(target.getUniqueId())) {
            from.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "Нельзя выдать респект самому себе!");
            return false;
        }
        long now = System.currentTimeMillis();
        long cdMs = plugin.getConfig().getLong("social.respect.cooldown-minutes", 60L) * 60_000L;
        long last = respectCooldowns.getOrDefault(from.getUniqueId(), 0L);
        if (now - last < cdMs) {
            long mins = Math.max(1, (cdMs - (now - last)) / 60_000L);
            from.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAND + "Следующий респект можно выдать через " + mins + " мин.");
            return false;
        }

        int bonus = plugin.getConfig().getInt("social.respect.bonus-points", 10);
        respectCooldowns.put(from.getUniqueId(), now);
        respectReceivedCount.merge(target.getUniqueId(), 1, Integer::sum);
        plugin.getSeasonLeagueService().recordBlockDelta(target.getName(), bonus);

        plugin.getScheduler().runForEntityDelayed(target, () -> {
            if (!target.isOnline()) return;
            target.getWorld().spawnParticle(Particle.HEART, target.getLocation().add(0, 2.0, 0), 6, 0.4, 0.3, 0.4, 0.0);
            target.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, target.getLocation().add(0, 1.2, 0), 10, 0.5, 0.5, 0.5, 0.0);
        }, 1L);
        from.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "Вы выразили респект строителю " + me.minecavern.projects.util.BobTheme.COPPER + target.getName()
                + me.minecavern.projects.util.BobTheme.EMERALD + " (+" + bonus + " очков репутации)!");
        target.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.COPPER + "" + from.getName()
                + me.minecavern.projects.util.BobTheme.EMERALD + " поблагодарил вас за помощь на стройке! (+" + bonus + " очков)");
        return true;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onShiftRightClickRespect(PlayerInteractEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        if (!(event.getRightClicked() instanceof Player target)) return;
        Player from = event.getPlayer();
        String mode = plugin.getConfig().getString("social.respect.trigger-mode", "COMMAND_ONLY").toUpperCase(Locale.ROOT);
        if (!mode.equals("SHIFT_RIGHT_CLICK") && !mode.equals("BOTH")) return;
        if (!from.isSneaking()) return;
        if (!from.getInventory().getItemInMainHand().getType().isAir()) return; // Строго с пустой рукой!
        if (plugin.getProjectManager().findProjectsContaining(from.getLocation()).isEmpty()) return; // Строго в зоне стройки!
        giveRespect(from, target);
    }

    // ==================== 9. Генератор 5-страничной «Летописи стройки» (Written Book) ====================
    public ItemStack generateChronicleBook(BuildProject project) {
        ItemStack book = new ItemStack(Material.WRITTEN_BOOK);
        BookMeta meta = (BookMeta) book.getItemMeta();
        if (meta == null) return book;

        String cleanName = ChatColor.stripColor(project.getDisplayName());
        meta.setTitle("Летопись: " + (cleanName.length() > 20 ? cleanName.substring(0, 20) : cleanName));
        meta.setAuthor(project.getOwnerName());

        // Страница 1: Титул
        String p1 = "§6§lЛЕТОПИСЬ СТРОЙКИ\n§8══════════════\n\n"
                + "§0Проект:\n§8§l" + cleanName + "\n\n"
                + "§0Сервер: §8" + plugin.getServerBrand() + "\n"
                + (project.getLinkedSettlement() != null ? "§0Гильдия: §5" + project.getLinkedSettlement() + "\n" : "")
                + "§0Гл. строитель:\n§2" + project.getOwnerName() + "\n"
                + "§0Завершено: §8" + (project.getCompletedAt() != null ? project.getCompletedAt() : "—");

        // Страница 2: Вехи (Первый и Последний камень)
        String p2 = "§6§lВЕХИ СТРОЙКИ\n§8══════════════\n\n"
                + "§0Первый камень:\n§2" + (project.getFirstBlockPlacer() != null ? project.getFirstBlockPlacer() : "—")
                + "\n§8" + (project.getFirstBlockAt() != null ? project.getFirstBlockAt() : "") + "\n\n"
                + "§0Последний камень:\n§5" + (project.getLastBlockPlacer() != null ? project.getLastBlockPlacer() : "—")
                + "\n§8" + (project.getLastBlockAt() != null ? project.getLastBlockAt() : "") + "\n\n"
                + "§0Блоков: §8" + project.getTotalRequiredBlocksCount() + "\n"
                + "§0Участников: §8" + project.getAcceptedMemberCount();

        // Страница 3: Зал славы — Топ-5 строителей
        StringBuilder p3 = new StringBuilder("§6§lЗАЛ СЛАВЫ (ТОП-5)\n§8══════════════\n\n");
        List<BuilderStat> top = project.getTopBuilders(5);
        int totalPlaced = Math.max(1, project.getBuilderStats().values().stream().mapToInt(BuilderStat::getNetPlaced).sum());
        if (top.isEmpty()) {
            p3.append("§8Данные отсутствуют.");
        } else {
            for (int i = 0; i < top.size(); i++) {
                BuilderStat bs = top.get(i);
                double share = (bs.getNetPlaced() * 100.0) / totalPlaced;
                p3.append("§6").append(i + 1).append(". §0").append(bs.getPlayerName())
                        .append("\n   §2").append(bs.getNetPlaced()).append(" бл. §8(")
                        .append(String.format(Locale.US, "%.1f%%", share)).append(")\n");
            }
        }

        // Страница 4: Снабжение и экономика
        long closedBarters = project.getBarterContracts().values().stream().filter(BarterContract::isCompleted).count();
        String p4 = "§6§lСНАБЖЕНИЕ\n§8══════════════\n\n"
                + "§0Закрыто контрактов:\n§2" + closedBarters + "\n\n"
                + "§0Фонд сейфа:\n§2" + String.format(Locale.US, "%.1f алм.", project.getPhysicalEscrowDiamonds()) + "\n\n"
                + "§0Снимков таймлапса:\n§8" + project.getTimelapseSnapshots().size();

        // Страница 5: Хроника из Журнала Прораба
        StringBuilder p5 = new StringBuilder("§6§lХРОНИКА СОБЫТИЙ\n§8══════════════\n\n");
        List<ProjectJournalEntry> entries = project.getJournal();
        int shown = 0;
        for (ProjectJournalEntry je : entries) {
            if (shown >= 5) break;
            p5.append("§8[").append(je.time()).append("] §0").append(je.message()).append("\n");
            shown++;
        }
        if (shown == 0) p5.append("§8Записей пока нет.");

        meta.setPages(List.of(p1, p2, p3.toString(), p4, p5.toString()));
        book.setItemMeta(meta);
        return book;
    }

    public void deliverChronicleBookOnComplete(BuildProject project) {
        ItemStack book = generateChronicleBook(project);
        if (project.getOwnerUuid() != null) {
            Player owner = Bukkit.getPlayer(project.getOwnerUuid());
            if (owner != null && owner.isOnline()) {
                var leftover = owner.getInventory().addItem(book);
                if (leftover.isEmpty()) {
                    owner.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.COPPER
                            + "Вам выдана «Летопись стройки» — её можно положить на кафедру у входа!");
                    return;
                }
            }
            plugin.getPrizePoolService().queueItemsForPlayer(project.getOwnerName(), List.of(book));
        }
    }

    // ==================== Вспомогательные методы и кэши ====================
    public int getStreak(UUID uuid) {
        StreakState st = playerStreaks.get(uuid);
        if (st == null || System.currentTimeMillis() - st.lastPlaceMs() > 12_000L) return 0;
        return st.streak();
    }

    private int incrementStreak(UUID uuid) {
        long now = System.currentTimeMillis();
        StreakState next = playerStreaks.compute(uuid, (k, cur) -> {
            if (cur == null || now - cur.lastPlaceMs() > 12_000L) {
                return new StreakState(1, now);
            }
            return new StreakState(cur.streak() + 1, now);
        });
        return next.streak();
    }

    private void resetStreak(UUID uuid) {
        playerStreaks.remove(uuid);
    }

    public int getRespectReceived(UUID uuid) {
        return respectReceivedCount.getOrDefault(uuid, 0);
    }

    private boolean allowQualityReward(UUID fixer, UUID wrongPlacer) {
        String pair = fixer + "->" + wrongPlacer;
        long now = System.currentTimeMillis();
        Deque<Long> q = qualityPairTimestamps.computeIfAbsent(pair, k -> new ArrayDeque<>());
        synchronized (q) {
            while (!q.isEmpty() && now - q.peekFirst() > 3_600_000L) {
                q.pollFirst();
            }
            if (q.size() >= 10) return false;
            q.addLast(now);
            return true;
        }
    }

    public void updatePosCache(Player player) {
        Location l = player.getLocation();
        playerPosCache.put(player.getUniqueId(), new CachedPos(l.getWorld().getName(), l.getX(), l.getY(), l.getZ(), System.currentTimeMillis()));
    }

    private boolean hasTeammateNearby(BuildProject project, Player player, double radius) {
        Location l = player.getLocation();
        String world = l.getWorld().getName();
        double r2 = radius * radius;
        long now = System.currentTimeMillis();
        for (Map.Entry<UUID, CachedPos> e : playerPosCache.entrySet()) {
            if (e.getKey().equals(player.getUniqueId())) continue;
            CachedPos cp = e.getValue();
            if (now - cp.updatedAtMs() > 60_000L) continue;
            if (!cp.worldName().equals(world)) continue;
            double dx = cp.x() - l.getX(), dy = cp.y() - l.getY(), dz = cp.z() - l.getZ();
            if (dx * dx + dy * dy + dz * dz <= r2) {
                Player other = Bukkit.getPlayer(e.getKey());
                if (other != null && other.isOnline() && project.isMember(other)) {
                    return true;
                }
            }
        }
        return false;
    }

    private void broadcastNearby(Location center, double radius, String message) {
        if (center.getWorld() == null) return;
        double r2 = radius * radius;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getWorld().equals(center.getWorld()) && p.getLocation().distanceSquared(center) <= r2) {
                p.sendMessage(message);
            }
        }
    }

    public void onPlayerJoin(Player player) {
        updatePosCache(player);
        if (plugin.getConfig().getBoolean("vanilla-ux.block-radar.enabled", false)) {
            radarEnabledPlayers.add(player.getUniqueId());
            ensureRadarLoop(player);
        }
    }

    public void onPlayerQuit(UUID uuid) {
        playerStreaks.remove(uuid);
        playerPosCache.remove(uuid);
        radarLoopActive.remove(uuid);
    }
}
