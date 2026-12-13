# Codebase Map — BobLitematics-Plugin

Single Gradle JVM project producing one Bukkit/Paper plugin JAR. Depth-2 overview;
Java root package: `me.minecavern.projects`.

| Path | Kind | Purpose |
|---|---|---|
| `src/main/java/me/minecavern/projects/` | java | Root package — `MineCavernProjectsPlugin` (entrypoint; wires all services in `onEnable`) |
| `src/main/java/.../service/` | java | ~40 classes, core logic: softdepend hooks (WorldEditHook, WorldGuardHook, CoreProtectHook, BlueMapHook, LuckPermsHook, PacketEventsActionBarHook, BedrockHook, FancyNpcService, BulletinBoardService, ConstructorHook, TownGuildHook, GuildPoolHook), persistence (DatabaseStorageService, SmartStorageService, PlayerProfileService, SchematicVersionService), feature domains (ProjectManager, SmartBuildService, BuilderQuestService, QuestManager, SupplyExchangeService, SeasonLeagueService, PrizePoolService, BulletinBoardService, WebApiService, WebMapService, LitematicaSyncService, LitematicaParser, CustomItemService, ResourcePackGenerator, ParticleCuboidService, ZoneBorderDisplayService, ZonePresenceHudService, ProjectHologramService, ModernDialogService, StorageDebugVisualizer, VanillaEconomyService, LangService, FoliaCompatScheduler, DiscordWebhookService) |
| `src/main/java/.../command/` | java | `ProjectsCommand` — `/bob` command tree (help, create, manage, reload, …) |
| `src/main/java/.../gui/` | java | Chest GUI system — `ProjectsGuiManager`, `UiDispatcher` |
| `src/main/java/.../listener/` | java | `ProjectActivityListener`, `QuestProgressListener` |
| `src/main/java/.../api/` | java | Public API events: project milestone, blueprint upload, NPC interact, quest start/complete |
| `src/main/java/.../model/` | java | Data models (incl. `BoundingBox3D`) |
| `src/main/java/.../placeholder/` | java | PlaceholderAPI expansion(s) |
| `src/main/java/.../util/` | java | Helpers (`BobTheme` hex-color theming) |
| `src/main/resources/` | resources | `plugin.yml` (name BobLitematics, api-version 1.21, folia-supported, `libraries:` HikariCP/MariaDB/MySQL, long `softdepend` list), default `config.yml`, `quests.yml`, `lang/en_US.yml`, `lang/ru_RU.yml` |
| `src/test/java/me/minecavern/projects/` | java | JUnit 5 unit tests: `SmartBuildMathTest`, `StorageRegistryTest`, `VanillaEconomyTest` |
| `dist/` | artifact | Committed release jar `BobLitematics-19.0.4.jar` |
| `.obvious/` | docs | Agent contract (this file, obvious.md, config.yml, skills) |

Root-level docs: `README.md` (quick start), `DOCUMENTATION.md` (full product manual),
`PLACEHOLDERS.md` (PlaceholderAPI reference), `LICENSE` (MIT).
