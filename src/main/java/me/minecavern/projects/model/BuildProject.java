package me.minecavern.projects.model;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.*;

public class BuildProject {
    private final String id;
    private String displayName;
    private String description;
    private String purpose;
    private ProjectState state;
    private UUID ownerUuid;
    private String ownerName;
    private String linkedSettlement; // Город или гильдия (Towny / Lands / justTeams)
    private BoundingBox3D buildRegion;
    private BoundingBox3D storageRegion;
    private LitematicPlacementInfo litematic;
    private final Map<String, Integer> requiredItems = new LinkedHashMap<>();
    private final Map<Material, String> placeholderMappings = new LinkedHashMap<>();
    private final Map<String, ItemStack> customIcons = new HashMap<>();
    private final Map<String, MaterialProgress> progressCache = new LinkedHashMap<>();
    private final Map<String, BuilderStat> builderStats = new java.util.concurrent.ConcurrentHashMap<>();
    private final Set<Integer> announcedMilestones = new HashSet<>();
    private final List<String> completionCommands = new ArrayList<>();
    private boolean countPlacedBlocks = true;
    private int containerCount = 0;
    private int customBlocksPlaced = 0;
    private double customBlockValue = 0.0;
    private final Map<String, CustomBlockPlacement> customBlockLedger = new LinkedHashMap<>();
    private double rewardPool = 0.0;
    private int constructorNpcId = -1;
    private String constructorSchematic;
    private final List<String> foremanNotes = new ArrayList<>();
    private final Set<String> coBuilders = new LinkedHashSet<>(); // lowercase nicks
    private final Map<String, Set<String>> materialClaimers = new LinkedHashMap<>(); // itemKey -> set of playerNames
    private final Set<UUID> subscribers = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final Map<String, MaterialPriority> materialPriorities = new HashMap<>();
    private final Map<UUID, Double> escrowContributors = new LinkedHashMap<>();
    private final Map<String, ProjectRole> teamRoles = new java.util.concurrent.ConcurrentHashMap<>(); // lowercase nick -> role
    private final Map<String, SupplyOrder> supplyOrders = new LinkedHashMap<>();
    private final List<SchematicVersion> schematicHistory = new ArrayList<>();
    private String completedAt;
    private String hologramLocation; // world,x,y,z
    private String boardLocation; // world,x,y,z,yaw
    private final StorageRegistry storageRegistry = new StorageRegistry();
    private final Map<String, TrustLevel> trustLevels = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<String, BarterContract> barterContracts = new java.util.concurrent.ConcurrentHashMap<>();
    private final List<ProjectJournalEntry> journal = new java.util.concurrent.CopyOnWriteArrayList<>();
    private String escrowSafeCoordKey;
    private final Map<UUID, Map<Material, Integer>> physicalEscrowDeposits = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<UUID, String> physicalEscrowNames = new java.util.concurrent.ConcurrentHashMap<>();
    private double physicalEscrowDiamonds = 0.0;
    private int minSupplierLevel = 0;
    private int minMasonLevel = 0;
    private int minDecoratorLevel = 0;
    private AntiMisplaceMode antiMisplaceMode = AntiMisplaceMode.HIGHLIGHT;
    private boolean layerQueueEnabled = false;
    private double layerQueueThreshold = 98.0;
    private boolean goldenBlockEnabled = true;
    private int activeLayerY = Integer.MIN_VALUE;
    private String blueprintTableCoordKey;
    private String firstBlockPlacer;
    private String firstBlockAt;
    private String lastBlockPlacer;
    private String lastBlockAt;
    private final List<String> timelapseSnapshots = new java.util.concurrent.CopyOnWriteArrayList<>();
    private boolean closed = false; // false = открытый (вход в 1 клик), true = закрытый (по заявке)
    private boolean guildOnly = false; // true = вступать могут только участники привязанной гильдии
    private final Set<String> pendingJoinRequests = java.util.concurrent.ConcurrentHashMap.newKeySet(); // ники, подавшие заявку
    // Category -> (Place 1..3 -> List<ItemStack> up to 7 items each)
    private final Map<PrizePoolCategory, Map<Integer, List<ItemStack>>> prizePools = new EnumMap<>(PrizePoolCategory.class);

    public BuildProject(String id, String displayName, BoundingBox3D buildRegion) {
        this.id = id.toLowerCase(Locale.ROOT);
        this.displayName = displayName;
        this.description = "Общая стройка сервера";
        this.purpose = "Общественный объект";
        this.state = ProjectState.ACTIVE;
        this.ownerName = "Server";
        this.buildRegion = buildRegion;
    }

    public String getId() { return id; }
    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getPurpose() { return purpose != null ? purpose : "Общественный объект"; }
    public void setPurpose(String purpose) { this.purpose = purpose; }
    public ProjectState getState() { return state; }
    public void setState(ProjectState state) { this.state = state; }
    public UUID getOwnerUuid() { return ownerUuid; }
    public void setOwner(UUID uuid, String name) { this.ownerUuid = uuid; this.ownerName = name != null ? name : "Server"; }
    public String getOwnerName() { return ownerName != null ? ownerName : "Server"; }
    public String getLinkedSettlement() { return linkedSettlement; }
    public void setLinkedSettlement(String linkedSettlement) { this.linkedSettlement = linkedSettlement; }
    public BoundingBox3D getBuildRegion() { return buildRegion; }
    public void setBuildRegion(BoundingBox3D buildRegion) { this.buildRegion = buildRegion; }
    public BoundingBox3D getStorageRegion() { return storageRegion != null ? storageRegion : buildRegion; }
    public BoundingBox3D getExplicitStorageRegion() { return storageRegion; }
    public void setStorageRegion(BoundingBox3D storageRegion) { this.storageRegion = storageRegion; }
    public LitematicPlacementInfo getLitematic() { return litematic; }
    public void setLitematic(LitematicPlacementInfo litematic) { this.litematic = litematic; }
    public boolean isCountPlacedBlocks() { return countPlacedBlocks; }
    public void setCountPlacedBlocks(boolean countPlacedBlocks) { this.countPlacedBlocks = countPlacedBlocks; }
    public int getContainerCount() { return containerCount; }
    public void setContainerCount(int containerCount) { this.containerCount = containerCount; }
    public int getCustomBlocksPlaced() { return customBlocksPlaced; }
    public void setCustomBlocksPlaced(int customBlocksPlaced) { this.customBlocksPlaced = Math.max(0, customBlocksPlaced); }
    public void addCustomBlocksPlaced(int delta) { this.customBlocksPlaced = Math.max(0, this.customBlocksPlaced + delta); }
    public double getCustomBlockValue() { return customBlockValue; }
    public void setCustomBlockValue(double customBlockValue) { this.customBlockValue = Math.max(0.0, customBlockValue); }
    public void addCustomBlockValue(double delta) { this.customBlockValue = Math.max(0.0, this.customBlockValue + delta); }
    public Map<String, CustomBlockPlacement> getCustomBlockLedger() { return customBlockLedger; }
    public double getRewardPool() { return rewardPool; }
    public void setRewardPool(double rewardPool) { this.rewardPool = Math.max(0.0, rewardPool); }
    public int getConstructorNpcId() { return constructorNpcId; }
    public void setConstructorNpcId(int id) { this.constructorNpcId = id; }
    public String getConstructorSchematic() { return constructorSchematic; }
    public void setConstructorSchematic(String s) { this.constructorSchematic = s; }

    public boolean canManage(Player player) {
        if (player.hasPermission("boblitematics.admin") || player.hasPermission("minecavern.projects.admin")) return true;
        if (ownerUuid != null && ownerUuid.equals(player.getUniqueId())) return true;
        if (me.minecavern.projects.service.TownGuildHook.isGuildLeaderOf(player, linkedSettlement)) return true;
        String key = player.getName().toLowerCase(Locale.ROOT);
        ProjectRole role = teamRoles.get(key);
        return role == ProjectRole.OWNER || role == ProjectRole.ASSISTANT || role == ProjectRole.FOREMAN || coBuilders.contains(key);
    }

    public void shiftZone(int dx, int dy, int dz) {
        this.buildRegion = this.buildRegion.shifted(dx, dy, dz);
        if (this.storageRegion != null) {
            this.storageRegion = this.storageRegion.shifted(dx, dy, dz);
        }
        if (this.litematic != null) {
            this.litematic = this.litematic.shifted(dx, dy, dz);
        }
        if (this.boardLocation != null && !this.boardLocation.isBlank()) {
            String[] bp = this.boardLocation.split(",");
            if (bp.length >= 4) {
                try {
                    double bx = Double.parseDouble(bp[1]) + dx;
                    double by = Double.parseDouble(bp[2]) + dy;
                    double bz = Double.parseDouble(bp[3]) + dz;
                    String yaw = bp.length >= 5 ? bp[4] : "0.0";
                    this.boardLocation = bp[0] + "," + bx + "," + by + "," + bz + "," + yaw;
                } catch (NumberFormatException ignored) {}
            }
        }
        if (this.hologramLocation != null && !this.hologramLocation.isBlank()) {
            String[] hp = this.hologramLocation.split(",");
            if (hp.length == 4) {
                try {
                    double hx = Double.parseDouble(hp[1]) + dx;
                    double hy = Double.parseDouble(hp[2]) + dy;
                    double hz = Double.parseDouble(hp[3]) + dz;
                    this.hologramLocation = hp[0] + "," + hx + "," + hy + "," + hz;
                } catch (NumberFormatException ignored) {}
            }
        }
    }

    public Map<String, Integer> getRequiredItems() { return requiredItems; }
    public Map<String, ItemStack> getCustomIcons() { return customIcons; }
    public Map<String, MaterialProgress> getProgressCache() { return progressCache; }
    public Map<String, BuilderStat> getBuilderStats() { return builderStats; }
    public Set<Integer> getAnnouncedMilestones() { return announcedMilestones; }
    public List<String> getCompletionCommands() { return completionCommands; }
    public List<String> getForemanNotes() { return foremanNotes; }
    public Set<String> getCoBuilders() { return coBuilders; }
    public Map<String, Set<String>> getMaterialClaimers() { return materialClaimers; }

    public boolean isClaimedBy(String itemKey, String playerName) {
        Set<String> set = materialClaimers.get(itemKey);
        if (set == null) return false;
        for (String s : set) if (s.equalsIgnoreCase(playerName)) return true;
        return false;
    }

    public boolean toggleMaterialClaim(String itemKey, String playerName) {
        Set<String> set = materialClaimers.computeIfAbsent(itemKey, k -> new LinkedHashSet<>());
        String existing = null;
        for (String s : set) {
            if (s.equalsIgnoreCase(playerName)) { existing = s; break; }
        }
        if (existing != null) {
            set.remove(existing);
            if (set.isEmpty()) materialClaimers.remove(itemKey);
            return false;
        }
        set.add(playerName);
        return true;
    }
    public Set<UUID> getSubscribers() { return subscribers; }

    public void addForemanNote(String note) {
        if (note != null && !note.isBlank()) {
            if (foremanNotes.size() >= 6) foremanNotes.remove(0);
            foremanNotes.add(note.trim());
        }
    }

    public boolean toggleSubscriber(UUID uuid) {
        if (subscribers.remove(uuid)) return false;
        subscribers.add(uuid);
        return true;
    }

    public Map<String, MaterialPriority> getMaterialPriorities() { return materialPriorities; }

    public MaterialPriority getMaterialPriority(String itemKey) {
        return materialPriorities.getOrDefault(itemKey, MaterialPriority.NORMAL);
    }

    public void setMaterialPriority(String itemKey, MaterialPriority prio) {
        if (prio == null || prio == MaterialPriority.NORMAL) materialPriorities.remove(itemKey);
        else materialPriorities.put(itemKey, prio);
    }

    public Map<UUID, Double> getEscrowContributors() { return escrowContributors; }
    public Map<String, ProjectRole> getTeamRoles() { return teamRoles; }
    public Map<String, SupplyOrder> getSupplyOrders() { return supplyOrders; }
    public List<SchematicVersion> getSchematicHistory() { return schematicHistory; }
    public String getCompletedAt() { return completedAt; }
    public void setCompletedAt(String completedAt) { this.completedAt = completedAt; }
    public String getHologramLocation() { return hologramLocation; }
    public void setHologramLocation(String hologramLocation) { this.hologramLocation = hologramLocation; }
    public StorageRegistry getStorageRegistry() { return storageRegistry; }
    public Map<String, TrustLevel> getTrustLevels() { return trustLevels; }
    public TrustLevel getTrustLevel(String playerName) {
        if (playerName == null) return TrustLevel.APPRENTICE;
        if (ownerName != null && ownerName.equalsIgnoreCase(playerName)) return TrustLevel.MASTER;
        ProjectRole r = teamRoles.get(playerName.toLowerCase(Locale.ROOT));
        if (r == ProjectRole.OWNER || r == ProjectRole.ASSISTANT || r == ProjectRole.FOREMAN) return TrustLevel.MASTER;
        return trustLevels.getOrDefault(playerName.toLowerCase(Locale.ROOT), TrustLevel.APPRENTICE);
    }
    public void setTrustLevel(String playerName, TrustLevel lvl) {
        if (playerName != null && lvl != null) trustLevels.put(playerName.toLowerCase(Locale.ROOT), lvl);
    }
    public Map<String, BarterContract> getBarterContracts() { return barterContracts; }
    public List<ProjectJournalEntry> getJournal() { return journal; }
    public void addJournalEntry(String category, String msg) {
        if (msg == null || msg.isBlank()) return;
        String time = new java.text.SimpleDateFormat("dd.MM HH:mm").format(new Date());
        journal.add(0, new ProjectJournalEntry(time, category, msg));
        while (journal.size() > 50) journal.remove(journal.size() - 1);
    }
    public String getEscrowSafeCoordKey() { return escrowSafeCoordKey; }
    public void setEscrowSafeCoordKey(String k) { this.escrowSafeCoordKey = k; }
    public Map<UUID, Map<Material, Integer>> getPhysicalEscrowDeposits() { return physicalEscrowDeposits; }
    public Map<UUID, String> getPhysicalEscrowNames() { return physicalEscrowNames; }
    public double getPhysicalEscrowDiamonds() { return physicalEscrowDiamonds; }
    public void setPhysicalEscrowDiamonds(double v) { this.physicalEscrowDiamonds = Math.max(0.0, v); }
    public void recordPhysicalEscrowDeposit(UUID uuid, String name, Material mat, int delta) {
        if (uuid == null || mat == null || delta <= 0) return;
        if (name != null) physicalEscrowNames.put(uuid, name);
        physicalEscrowDeposits.computeIfAbsent(uuid, k -> new java.util.concurrent.ConcurrentHashMap<>())
                .merge(mat, delta, Integer::sum);
    }
    public void recalculatePhysicalEscrowDiamonds(me.minecavern.projects.service.VanillaEconomyService svc) {
        double sum = 0.0;
        for (Map<Material, Integer> m : physicalEscrowDeposits.values()) {
            for (var e : m.entrySet()) sum += e.getValue() * svc.getDiamondValue(e.getKey());
        }
        this.physicalEscrowDiamonds = sum;
    }
    public int getMinSupplierLevel() { return minSupplierLevel; }
    public void setMinSupplierLevel(int v) { this.minSupplierLevel = Math.max(0, Math.min(10, v)); }
    public int getMinMasonLevel() { return minMasonLevel; }
    public void setMinMasonLevel(int v) { this.minMasonLevel = Math.max(0, Math.min(10, v)); }
    public int getMinDecoratorLevel() { return minDecoratorLevel; }
    public void setMinDecoratorLevel(int v) { this.minDecoratorLevel = Math.max(0, Math.min(10, v)); }
    public AntiMisplaceMode getAntiMisplaceMode() { return antiMisplaceMode != null ? antiMisplaceMode : AntiMisplaceMode.HIGHLIGHT; }
    public void setAntiMisplaceMode(AntiMisplaceMode mode) { this.antiMisplaceMode = mode != null ? mode : AntiMisplaceMode.HIGHLIGHT; }
    public boolean isLayerQueueEnabled() { return layerQueueEnabled; }
    public void setLayerQueueEnabled(boolean v) { this.layerQueueEnabled = v; }
    public double getLayerQueueThreshold() { return layerQueueThreshold; }
    public void setLayerQueueThreshold(double v) { this.layerQueueThreshold = Math.max(90.0, Math.min(100.0, v)); }
    public boolean isGoldenBlockEnabled() { return goldenBlockEnabled; }
    public void setGoldenBlockEnabled(boolean v) { this.goldenBlockEnabled = v; }
    public int getActiveLayerY() { return activeLayerY; }
    public void setActiveLayerY(int y) { this.activeLayerY = y; }
    public String getBlueprintTableCoordKey() { return blueprintTableCoordKey; }
    public void setBlueprintTableCoordKey(String coordKey) { this.blueprintTableCoordKey = coordKey; }
    public String getFirstBlockPlacer() { return firstBlockPlacer; }
    public void setFirstBlockPlacer(String name) { this.firstBlockPlacer = name; }
    public String getFirstBlockAt() { return firstBlockAt; }
    public void setFirstBlockAt(String date) { this.firstBlockAt = date; }
    public String getLastBlockPlacer() { return lastBlockPlacer; }
    public void setLastBlockPlacer(String name) { this.lastBlockPlacer = name; }
    public String getLastBlockAt() { return lastBlockAt; }
    public void setLastBlockAt(String date) { this.lastBlockAt = date; }
    public List<String> getTimelapseSnapshots() { return timelapseSnapshots; }

    public void recordStonePlacement(String playerName) {
        if (playerName == null || playerName.isBlank()) return;
        String now = new java.text.SimpleDateFormat("dd.MM.yyyy HH:mm").format(new Date());
        if (firstBlockPlacer == null || firstBlockPlacer.isBlank()) {
            firstBlockPlacer = playerName;
            firstBlockAt = now;
            addJournalEntry("MILESTONE", "Первый камень заложил " + playerName + "!");
        }
        lastBlockPlacer = playerName;
        lastBlockAt = now;
    }

    public String getBoardLocation() { return boardLocation; }
    public void setBoardLocation(String boardLocation) { this.boardLocation = boardLocation; }

    public void addEscrowDeposit(UUID uuid, double amount) {
        if (amount <= 0) return;
        escrowContributors.merge(uuid, amount, Double::sum);
        this.rewardPool += amount;
    }

    public double getReservedSupplyRewards() {
        double sum = 0.0;
        for (SupplyOrder o : supplyOrders.values()) {
            if (!o.isCompleted()) sum += o.getRewardAmount();
        }
        return sum;
    }

    public double getAvailableEscrowForSupply() {
        return Math.max(0.0, rewardPool - getReservedSupplyRewards());
    }

    public ProjectRole getRole(Player player) {
        if (player == null) return null;
        return getRole(player.getUniqueId(), player.getName());
    }

    public ProjectRole getRole(UUID uuid, String playerName) {
        if (uuid != null && ownerUuid != null && ownerUuid.equals(uuid)) return ProjectRole.OWNER;
        if (playerName != null && ownerName != null && ownerName.equalsIgnoreCase(playerName)) return ProjectRole.OWNER;
        if (playerName != null) {
            String key = playerName.toLowerCase(Locale.ROOT);
            ProjectRole role = teamRoles.get(key);
            if (role != null) return role;
            if (coBuilders.contains(key)) return ProjectRole.FOREMAN;
        }
        return null;
    }

    public boolean isMember(UUID uuid, String playerName) {
        return getRole(uuid, playerName) != null;
    }

    /**
     * Помощник Главного строителя (ASSISTANT) имеет полный функционал включая смену/утверждение Litematica,
     * но НЕ может удалять, ставить на паузу, завершать или передавать проект.
     */
    public boolean canApproveSchematic(Player player) {
        if (isAdmin(player)) return true;
        if (me.minecavern.projects.service.TownGuildHook.isGuildLeaderOf(player, linkedSettlement)) return true;
        ProjectRole role = getRole(player);
        return role == ProjectRole.OWNER || role == ProjectRole.ASSISTANT;
    }

    public boolean canRadicalManage(Player player) {
        if (isAdmin(player)) return true;
        return ownerUuid != null && ownerUuid.equals(player.getUniqueId());
    }

    public boolean isAdmin(Player player) {
        return player.hasPermission("boblitematics.admin") || player.hasPermission("minecavern.projects.admin");
    }

    public boolean isClosed() { return closed; }
    public void setClosed(boolean closed) { this.closed = closed; }
    public boolean isGuildOnly() { return guildOnly; }
    public void setGuildOnly(boolean guildOnly) { this.guildOnly = guildOnly; }
    public Set<String> getPendingJoinRequests() { return pendingJoinRequests; }
    public Map<PrizePoolCategory, Map<Integer, List<ItemStack>>> getPrizePools() { return prizePools; }

    public List<ItemStack> getPrizeItems(PrizePoolCategory category, int place) {
        return prizePools.computeIfAbsent(category, k -> new HashMap<>())
                .computeIfAbsent(place, k -> new ArrayList<>());
    }

    public void setPrizeItems(PrizePoolCategory category, int place, List<ItemStack> items) {
        List<ItemStack> clean = new ArrayList<>();
        for (ItemStack is : items) {
            if (is != null && !is.getType().isAir()) clean.add(is.clone());
        }
        prizePools.computeIfAbsent(category, k -> new HashMap<>()).put(place, clean);
    }

    public int getTotalPrizeItemsCount() {
        int sum = 0;
        for (Map<Integer, List<ItemStack>> m : prizePools.values()) {
            for (List<ItemStack> l : m.values()) sum += l.size();
        }
        return sum;
    }

    public boolean isMember(Player player) {
        if (player == null) return false;
        if (ownerUuid != null && ownerUuid.equals(player.getUniqueId())) return true;
        return teamRoles.containsKey(player.getName().toLowerCase(java.util.Locale.ROOT));
    }

    public int getAcceptedMemberCount() {
        int count = 1; // Главный строитель (OWNER)
        String ownerLow = ownerName != null ? ownerName.toLowerCase(java.util.Locale.ROOT) : "";
        for (String nick : teamRoles.keySet()) {
            if (!nick.equalsIgnoreCase(ownerLow)) count++;
        }
        return count;
    }

    public void acceptMember(String playerName, UUID optionalUuid, ProjectRole role) {
        String key = playerName.toLowerCase(java.util.Locale.ROOT);
        teamRoles.put(key, role != null ? role : ProjectRole.BUILDER);
        pendingJoinRequests.removeIf(s -> s.equalsIgnoreCase(playerName));
        if (optionalUuid != null) {
            subscribers.add(optionalUuid); // По умолчанию принятый участник подписан, но может отписаться
        }
    }

    public boolean canCreateSupplyRequest(Player player) {
        if (canManage(player)) return true;
        return getRole(player) == ProjectRole.SUPPLIER;
    }

    public int getTotalRequiredBlocksCount() {
        int sum = 0;
        for (int v : requiredItems.values()) sum += v;
        return sum;
    }

    public void claimMaterial(String itemKey, String playerName) {
        materialClaimers.computeIfAbsent(itemKey, k -> new LinkedHashSet<>()).add(playerName);
    }

    public void setRequirement(String itemKey, int amount, ItemStack icon) {
        if (amount <= 0) {
            requiredItems.remove(itemKey);
            progressCache.remove(itemKey);
            customIcons.remove(itemKey);
        } else {
            requiredItems.put(itemKey, amount);
            progressCache.put(itemKey, new MaterialProgress(itemKey, amount));
            if (icon != null && !icon.getType().isAir()) {
                ItemStack clone = icon.clone();
                clone.setAmount(1);
                customIcons.put(itemKey, clone);
            }
        }
    }

    public void setVanillaRequirement(Material material, int amount) {
        setRequirement("vanilla:" + material.name(), amount, null);
    }

    public Map<Material, String> getPlaceholderMappings() {
        return placeholderMappings;
    }

    public void setPlaceholderMapping(Material material, String customKey) {
        if (material == null || customKey == null || customKey.isBlank() || customKey.startsWith("vanilla:")) {
            if (material != null) placeholderMappings.remove(material);
        } else {
            placeholderMappings.put(material, customKey);
        }
        applyPlaceholderMappings();
    }

    public void removePlaceholderMapping(Material material) {
        if (material != null) placeholderMappings.remove(material);
    }

    /** Replaces vanilla requirement keys with selected custom block IDs. */
    public void applyPlaceholderMappings() {
        if (placeholderMappings.isEmpty()) return;
        Set<Material> mapped = new LinkedHashSet<>(placeholderMappings.keySet());
        for (Material material : mapped) {
            String customKey = placeholderMappings.get(material);
            if (customKey == null) continue;
            String vanillaKey = "vanilla:" + material.name();
            Integer count = requiredItems.get(vanillaKey);
            if (count == null || count <= 0) continue;
            ItemStack icon = customIcons.get(vanillaKey);
            requiredItems.remove(vanillaKey);
            progressCache.remove(vanillaKey);
            customIcons.remove(vanillaKey);
            int existing = requiredItems.getOrDefault(customKey, 0);
            setRequirement(customKey, existing + count, icon);
        }
    }

    public void replaceVanillaRequirements(Map<Material, Integer> map) {
        // Новая схема — старый реестр кастомных блоков больше не относится к проекту.
        customBlockLedger.clear();
        customBlocksPlaced = 0;
        customBlockValue = 0.0;
        // Сохраняем кастомные требования, заменяем только ванильные блоки схемы
        requiredItems.keySet().removeIf(k -> k.startsWith("vanilla:"));
        progressCache.keySet().removeIf(k -> k.startsWith("vanilla:"));
        for (Map.Entry<Material, Integer> e : map.entrySet()) {
            setVanillaRequirement(e.getKey(), e.getValue());
        }
        applyPlaceholderMappings();
    }

    public Set<Material> getTrackedVanillaMaterials() {
        Set<Material> set = EnumSet.noneOf(Material.class);
        for (String key : requiredItems.keySet()) {
            if (key.startsWith("vanilla:")) {
                Material m = Material.matchMaterial(key.substring(8));
                if (m != null) set.add(m);
            }
        }
        return set;
    }

    public Set<String> getTrackedCustomItems() {
        Set<String> set = new LinkedHashSet<>();
        for (String key : requiredItems.keySet()) {
            if (key.startsWith("craftengine:") || key.startsWith("itemsadder:")
                    || key.startsWith("nexo:") || key.startsWith("oraxen:")) {
                set.add(key);
            }
        }
        return set;
    }

    public void recordBuilderPlace(String playerName) {
        String key = playerName.toLowerCase(Locale.ROOT);
        builderStats.computeIfAbsent(key, k -> new BuilderStat(playerName, 0, 0)).addPlaced(1);
    }

    public void recordBuilderBreak(String playerName) {
        String key = playerName.toLowerCase(Locale.ROOT);
        builderStats.computeIfAbsent(key, k -> new BuilderStat(playerName, 0, 0)).addBroken(1);
    }

    public void replaceBuilderStats(Map<String, BuilderStat> stats) {
        builderStats.clear();
        builderStats.putAll(stats);
    }

    public List<BuilderStat> getTopBuilders(int limit) {
        return builderStats.values().stream()
                .filter(s -> s.getPlaced() > 0)
                .sorted(Comparator.comparingInt(BuilderStat::getNetPlaced).reversed()
                        .thenComparing(Comparator.comparingInt(BuilderStat::getPlaced).reversed()))
                .limit(limit)
                .toList();
    }

    public int getBuilderRank(String playerName) {
        List<BuilderStat> sorted = getTopBuilders(1000);
        for (int i = 0; i < sorted.size(); i++) {
            if (sorted.get(i).getPlayerName().equalsIgnoreCase(playerName)) return i + 1;
        }
        return 0;
    }

    public int getTotalNetPlacedByBuilders() {
        int sum = 0;
        for (BuilderStat s : builderStats.values()) sum += s.getNetPlaced();
        return sum;
    }

    public double getOverallPercent() {
        if (requiredItems.isEmpty()) return 0.0;
        long totalReq = 0, totalEff = 0;
        for (MaterialProgress mp : progressCache.values()) {
            totalReq += mp.getRequired();
            totalEff += mp.getEffectiveTotal();
        }
        return totalReq == 0 ? 0.0 : Math.min(100.0, (totalEff * 100.0) / totalReq);
    }

    public double getBuiltPercent() {
        if (requiredItems.isEmpty()) return 0.0;
        long totalReq = 0, totalPlaced = 0;
        for (MaterialProgress mp : progressCache.values()) {
            totalReq += mp.getRequired();
            totalPlaced += Math.min(mp.getRequired(), mp.getPlacedInZone());
        }
        return totalReq == 0 ? 0.0 : Math.min(100.0, (totalPlaced * 100.0) / totalReq);
    }
}
