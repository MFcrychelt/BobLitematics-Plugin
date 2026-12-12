package me.minecavern.projects;

import me.minecavern.projects.api.MineCavernProjectsAPI;
import me.minecavern.projects.command.ProjectsCommand;
import me.minecavern.projects.gui.ProjectsGuiManager;
import me.minecavern.projects.gui.UiDispatcher;
import me.minecavern.projects.listener.ProjectActivityListener;
import me.minecavern.projects.listener.QuestProgressListener;
import me.minecavern.projects.placeholder.ProjectsPlaceholderExpansion;
import me.minecavern.projects.service.*;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

public class MineCavernProjectsPlugin extends JavaPlugin {
    private FoliaCompatScheduler scheduler;
    private DatabaseStorageService databaseService;
    private WorldEditHook worldEditHook;
    private WorldGuardHook worldGuardHook;
    private CoreProtectHook coreProtectHook;
    private WebMapService webMapService;
    private TownGuildHook townGuildHook;
    private CustomItemService customItemService;
    private BedrockHook bedrockHook;
    private DiscordWebhookService discordWebhookService;
    private ProjectHologramService hologramService;
    private ResourcePackGenerator resourcePackGenerator;
    private ZoneBorderDisplayService borderDisplayService;
    private ZonePresenceHudService zonePresenceHudService;
    private PacketEventsActionBarHook packetEventsActionBarHook;
    private FancyNpcService fancyNpcService;
    private BulletinBoardService bulletinBoardService;
    private SmartStorageService smartStorageService;
    private StorageDebugVisualizer storageDebugVisualizer;
    private ModernDialogService modernDialogService;
    private PlayerProfileService playerProfileService;
    private VanillaEconomyService vanillaEconomyService;
    private LangService langService;
    private SmartBuildService smartBuildService;
    private WebApiService webApiService;
    private LuckPermsHook luckPermsHook;
    private ConstructorHook constructorHook;
    private ParticleCuboidService particleCuboidService;
    private BuilderQuestService builderQuestService;
    private SupplyExchangeService supplyExchangeService;
    private SchematicVersionService schematicVersionService;
    private SeasonLeagueService seasonLeagueService;
    private PrizePoolService prizePoolService;
    private LitematicaSyncService litematicaSyncService;
    private LitematicaUploadReceiver litematicaUploadReceiver;
    private ProjectManager projectManager;
    private QuestManager questManager;
    private ProjectsGuiManager guiManager;
    private UiDispatcher uiDispatcher;
    private Economy economy;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        MineCavernProjectsAPI.init(this);

        this.scheduler = new FoliaCompatScheduler(this);
        setupEconomy();
        this.databaseService = new DatabaseStorageService(this);
        this.worldEditHook = new WorldEditHook();
        this.worldGuardHook = new WorldGuardHook();
        this.coreProtectHook = new CoreProtectHook(this);
        this.townGuildHook = new TownGuildHook(this);
        this.customItemService = new CustomItemService(this);
        this.bedrockHook = new BedrockHook(this);
        this.discordWebhookService = new DiscordWebhookService(this);
        this.hologramService = new ProjectHologramService(this);
        this.resourcePackGenerator = new ResourcePackGenerator(this);
        this.borderDisplayService = new ZoneBorderDisplayService(this);
        this.zonePresenceHudService = new ZonePresenceHudService(this);
        this.packetEventsActionBarHook = new PacketEventsActionBarHook(this);
        this.fancyNpcService = new FancyNpcService(this);
        this.bulletinBoardService = new BulletinBoardService(this);
        this.smartStorageService = new SmartStorageService(this);
        this.storageDebugVisualizer = new StorageDebugVisualizer(this);
        this.modernDialogService = new ModernDialogService(this);
        this.playerProfileService = new PlayerProfileService(this);
        this.playerProfileService.loadAll();
        this.vanillaEconomyService = new VanillaEconomyService(this);
        this.langService = new LangService(this);
        this.smartBuildService = new SmartBuildService(this);
        this.webApiService = new WebApiService(this);
        this.luckPermsHook = new LuckPermsHook(this);
        this.constructorHook = new ConstructorHook(this);
        this.particleCuboidService = new ParticleCuboidService(this);
        this.builderQuestService = new BuilderQuestService(this);
        this.supplyExchangeService = new SupplyExchangeService(this);
        this.litematicaSyncService = new LitematicaSyncService(this);
        this.schematicVersionService = new SchematicVersionService(this);
        this.seasonLeagueService = new SeasonLeagueService(this);
        this.prizePoolService = new PrizePoolService(this);
        this.litematicaUploadReceiver = new LitematicaUploadReceiver(this);
        this.projectManager = new ProjectManager(this);
        this.questManager = new QuestManager(this);
        this.guiManager = new ProjectsGuiManager(this);
        this.uiDispatcher = new UiDispatcher(this, guiManager);
        this.webMapService = new WebMapService(this);

        if (getConfig().getBoolean("zone-borders.auto-generate-resourcepack", true)) {
            try {
                resourcePackGenerator.generateAll();
            } catch (Exception e) {
                getLogger().warning("Не удалось сгенерировать ресурспак границ: " + e.getMessage());
            }
        }

        getServer().getMessenger().registerOutgoingPluginChannel(this, LitematicaSyncService.CHANNEL);
        getServer().getMessenger().registerIncomingPluginChannel(this, LitematicaUploadReceiver.UPLOAD_CHANNEL, litematicaUploadReceiver);

        projectManager.loadAll();
        projectManager.startAutoScanner();
        if (!scheduler.isFolia() || !getConfig().getBoolean("folia.disable-unsafe-displays", true)) {
            borderDisplayService.rebuildAllBorders();
        }
        fancyNpcService.syncAllActiveNpcs();
        bulletinBoardService.respawnAllSavedBoards();
        zonePresenceHudService.start();
        particleCuboidService.start();
        builderQuestService.start();
        seasonLeagueService.loadAll();
        prizePoolService.loadClaims();
        questManager.loadTemplates();
        questManager.startSchedulerIfEnabled();

        Bukkit.getPluginManager().registerEvents(new ProjectActivityListener(this), this);
        Bukkit.getPluginManager().registerEvents(new QuestProgressListener(this), this);
        Bukkit.getPluginManager().registerEvents(guiManager, this);
        Bukkit.getPluginManager().registerEvents(bulletinBoardService, this);
        Bukkit.getPluginManager().registerEvents(smartBuildService, this);
        smartBuildService.start();
        webApiService.start();

        PluginCommand cmd = getCommand("bob");
        if (cmd != null) {
            ProjectsCommand handler = new ProjectsCommand(this);
            cmd.setExecutor(handler);
            cmd.setTabCompleter(handler);
        }

        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            new ProjectsPlaceholderExpansion(this, "bob").register();
            new ProjectsPlaceholderExpansion(this, "mcprojects").register();
        }

        getLogger().info("Bob Litematics v" + getDescription().getVersion() + " запущен | Folia=" + scheduler.isFolia()
                + " | DB=" + (databaseService.isEnabled() ? "MySQL/MariaDB" : "YAML")
                + " | PacketEventsGuard=" + packetEventsActionBarHook.isRegistered()
                + " | Claims=" + townGuildHook.getActiveProvidersSummary());
    }

    @Override
    public void onDisable() {
        if (projectManager != null) projectManager.saveAll();
        if (builderQuestService != null) builderQuestService.saveAll();
        if (seasonLeagueService != null) seasonLeagueService.saveAll();
        if (prizePoolService != null) prizePoolService.saveClaims();
        if (questManager != null) questManager.stopQuest(false);
        if (hologramService != null) hologramService.removeAll();
        if (borderDisplayService != null) borderDisplayService.clearAllBorders();
        if (fancyNpcService != null) fancyNpcService.removeAll();
        if (bulletinBoardService != null) bulletinBoardService.removeAll();
        if (vanillaEconomyService != null) vanillaEconomyService.removeAllLabels();
        if (webApiService != null) webApiService.shutdown();
        if (playerProfileService != null) playerProfileService.saveAll();
        if (zonePresenceHudService != null) zonePresenceHudService.shutdown();
        if (databaseService != null) databaseService.shutdown();
        if (litematicaSyncService != null) {
            getServer().getMessenger().unregisterOutgoingPluginChannel(this, LitematicaSyncService.CHANNEL);
        }
        if (litematicaUploadReceiver != null) {
            getServer().getMessenger().unregisterIncomingPluginChannel(this, LitematicaUploadReceiver.UPLOAD_CHANNEL, litematicaUploadReceiver);
        }
    }

    private void setupEconomy() {
        if (!Bukkit.getPluginManager().isPluginEnabled("Vault")) return;
        RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
        if (rsp != null) this.economy = rsp.getProvider();
    }

    public FoliaCompatScheduler getScheduler() { return scheduler; }
    public DatabaseStorageService getDatabaseService() { return databaseService; }
    public WorldEditHook getWorldEditHook() { return worldEditHook; }
    public WorldGuardHook getWorldGuardHook() { return worldGuardHook; }
    public CoreProtectHook getCoreProtectHook() { return coreProtectHook; }
    public WebMapService getWebMapService() { return webMapService; }
    public TownGuildHook getTownGuildHook() { return townGuildHook; }
    public CustomItemService getCustomItemService() { return customItemService; }
    public BedrockHook getBedrockHook() { return bedrockHook; }
    public DiscordWebhookService getDiscordWebhookService() { return discordWebhookService; }
    public ProjectHologramService getHologramService() { return hologramService; }
    public ResourcePackGenerator getResourcePackGenerator() { return resourcePackGenerator; }
    public ZoneBorderDisplayService getBorderDisplayService() { return borderDisplayService; }
    public ZonePresenceHudService getZonePresenceHudService() { return zonePresenceHudService; }
    public FancyNpcService getFancyNpcService() { return fancyNpcService; }
    public BulletinBoardService getBulletinBoardService() { return bulletinBoardService; }
    public SmartStorageService getSmartStorageService() { return smartStorageService; }
    public StorageDebugVisualizer getStorageDebugVisualizer() { return storageDebugVisualizer; }
    public ModernDialogService getModernDialogService() { return modernDialogService; }
    public PlayerProfileService getPlayerProfileService() { return playerProfileService; }
    public VanillaEconomyService getVanillaEconomyService() { return vanillaEconomyService; }
    public LangService getLangService() { return langService; }
    public SmartBuildService getSmartBuildService() { return smartBuildService; }
    public WebApiService getWebApiService() { return webApiService; }
    public LuckPermsHook getLuckPermsHook() { return luckPermsHook; }
    public ConstructorHook getConstructorHook() { return constructorHook; }
    public ParticleCuboidService getParticleCuboidService() { return particleCuboidService; }
    public BuilderQuestService getBuilderQuestService() { return builderQuestService; }
    public SupplyExchangeService getSupplyExchangeService() { return supplyExchangeService; }
    public SchematicVersionService getSchematicVersionService() { return schematicVersionService; }
    public SeasonLeagueService getSeasonLeagueService() { return seasonLeagueService; }
    public PrizePoolService getPrizePoolService() { return prizePoolService; }
    public LitematicaUploadReceiver getLitematicaUploadReceiver() { return litematicaUploadReceiver; }
    public LitematicaSyncService getLitematicaSyncService() { return litematicaSyncService; }
    public ProjectManager getProjectManager() { return projectManager; }
    public QuestManager getQuestManager() { return questManager; }
    public ProjectsGuiManager getGuiManager() { return guiManager; }
    public UiDispatcher getUiDispatcher() { return uiDispatcher; }
    public Economy getEconomy() { return economy; }

    public String getServerBrand() {
        return getConfig().getString("branding.server-name", "Bob Litematics");
    }

    public String getChatPrefix() {
        return me.minecavern.projects.util.BobTheme.colorize(
                getConfig().getString("branding.chat-prefix", "&#E09145▎ &#E8C496Bob&#6FD6A5Litematics &#6E6A66» &r"));
    }

    public String getCurrencyName() {
        return getConfig().getString("branding.currency-name", "опалов");
    }

    public String fmtGuiText(String key, String fallback, String projectName) {
        String raw = getConfig().getString("gui-texts." + key, fallback);
        String translated = me.minecavern.projects.util.BobTheme.colorize(raw
                .replace("{server}", getServerBrand())
                .replace("{project}", projectName != null ? org.bukkit.ChatColor.stripColor(projectName) : "")
                .replace("{currency}", getCurrencyName()));
        if (key != null && key.endsWith("-title")) {
            return trimGuiTitle(translated, 28);
        }
        return translated;
    }

    public static String trimGuiTitle(String title, int maxVisibleChars) {
        if (title == null) return "";
        String plain = org.bukkit.ChatColor.stripColor(title);
        if (plain == null || plain.length() <= maxVisibleChars) return title;
        StringBuilder out = new StringBuilder();
        int visible = 0;
        for (int i = 0; i < title.length(); i++) {
            char c = title.charAt(i);
            if (c == '§' && i + 1 < title.length()) {
                out.append(c).append(title.charAt(++i));
            } else {
                if (visible >= maxVisibleChars - 1) {
                    out.append('…');
                    break;
                }
                out.append(c);
                visible++;
            }
        }
        return out.toString();
    }
}
