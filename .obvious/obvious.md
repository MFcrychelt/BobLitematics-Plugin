# BobLitematics-Plugin — Agent Guidance

Paper/Folia Minecraft server plugin (Java 25, Gradle 9.x) implementing the server side of
Bob Litematics: collaborative construction projects/zones, `.litematic` schematic and layer
sync, storage and supply orders, crews, escrow funds, quests, prize pools, seasonal league,
guild integrations, CoreProtect, and web maps. Plugin name: `BobLitematics`, main class
`me.minecavern.projects.MineCavernProjectsPlugin`.

## Stack

- **Language/runtime:** Java 25 (toolchain pinned in `build.gradle`; `options.release = 25`)
- **Build tool:** Gradle 9.x (no wrapper committed — use a local Gradle 9.x install)
- **Framework:** Paper API 1.21.11 (`io.papermc.paper:paper-api`), `folia-supported: true`
- **Package manager:** Gradle (Maven Central + EngineHub/PaperMC/extendedclip/playpro/bluecolored/codemc/jitpack repos)
- **Runtime libraries (loaded via `plugin.yml` `libraries:`):** HikariCP 5.1.0, MariaDB driver 3.4.1, MySQL connector 9.0.0

## Commands

```bash
gradle build     # compile + jar + unit tests; output: build/libs/BobLitematics-<version>.jar
gradle test      # JUnit 5 unit tests only
gradle check     # verification lifecycle
```

There is no committed Gradle wrapper (`gradlew`); install Gradle 9.x locally, e.g.
`curl -sL https://services.gradle.org/distributions/gradle-9.2.1-bin.zip | ...` (see skills/local-dev).

## Codebase Map

Single Gradle project, one JAR. Java root: `src/main/java/me/minecavern/projects`.

| Path | Purpose |
|---|---|
| `src/main/java/.../MineCavernProjectsPlugin.java` | Plugin entrypoint; `onEnable` wires all services in order |
| `src/main/java/.../service/` | ~40 service classes — the bulk of the logic: hooks (WorldEditHook, WorldGuardHook, CoreProtectHook, BlueMapHook, LuckPermsHook, PacketEventsActionBarHook, BedrockHook, …), persistence (DatabaseStorageService, SmartStorageService, PlayerProfileService), domains (ProjectManager, SmartBuildService, BuilderQuestService, SupplyExchangeService, SeasonLeagueService, PrizePoolService, LitematicaSyncService, LitematicaParser, WebApiService, WebMapService, …) |
| `src/main/java/.../command/` | `ProjectsCommand` — the `/bob` command tree |
| `src/main/java/.../gui/` | Chest-GUI system (`ProjectsGuiManager`, `UiDispatcher`) |
| `src/main/java/.../listener/` | Bukkit event listeners (project activity, quest progress) |
| `src/main/java/.../api/` | Public API events (ProjectMilestoneEvent, blueprint upload, NPC interact, quest start/complete) |
| `src/main/java/.../model/`, `.../util/`, `.../placeholder/` | Data models, helpers, PlaceholderAPI expansions |
| `src/main/resources/` | `plugin.yml`, default `config.yml`, `quests.yml`, `lang/{en_US,ru_RU}.yml` |
| `src/test/java/...` | JUnit 5 tests (SmartBuildMathTest, StorageRegistryTest, VanillaEconomyTest) |
| `dist/` | Committed release artifact `BobLitematics-19.0.4.jar` |
| `DOCUMENTATION.md`, `PLACEHOLDERS.md` | Full product docs, PlaceholderAPI reference |

## External Services & Integrations

- No hard dependencies; every integration is a `softdepend` loaded when present: WorldEdit /
  FastAsyncWorldEdit, WorldGuard, CoreProtect, BlueMap / squaremap / dynmap, LuckPerms,
  PlaceholderAPI, Vault, packetevents, town/guild plugins, item plugins.
- Storage defaults to `YAML` (no external DB required); MariaDB/MySQL supported via
  `storage.type` in `config.yml` (host 127.0.0.1:3306, db `bob_litematics`).
- Optional BulletinBoard plugin required only for in-world bulletin boards.

## Runtime Verification (smoke test)

A full runtime check needs a Paper 1.21.11 server plus runnable jars of the soft-depend
hooks. Verified working recipe (see skills/local-dev for details):

1. Download Paper 1.21.11 (fill.papermc.io v3 API) into a scratch dir, `eula.txt` = `eula=true`.
2. Install **FastAsyncWorldEdit** (GitHub release jar — NOT the enginehub maven adapter jar),
   **WorldGuard** (Modrinth, 7.0.17 supports 1.21.11), **packetevents-spigot** (Modrinth 2.15.1).
3. Copy `build/libs/BobLitematics-*.jar` into `plugins/`, start with Java 25.
4. Success looks like: `[BobLitematics] Bob Litematics v19.0.4 enabled | Folia=false | DB=YAML | PacketEventsGuard=true | Claims=Manual`.
5. Exercise `/bob` (renders help pages) and `/bob reload` via RCON (`enable-rcon=true` in
   server.properties; console stdin piping does not reach Paper in a sandbox).

## Local Verification Summary

- `gradle build`: BUILD SUCCESSFUL (2026-12-13) — 7 unit tests, 0 failures.
- `gradle check`: BUILD SUCCESSFUL.
- Runtime smoke test on Paper 1.21.11-133: plugin enabled cleanly with FAWE 2.16.3,
  WorldGuard 7.0.17, packetevents 2.15.1 present; `/bob` and `/bob reload` executed via
  RCON and produced expected output. Evidence: sandbox `/home/user/paper-test/`
  (EVIDENCE.md, console9.log, rcon-proof.txt).

## Snapshot

- `snapshotId: bc93szoukzpvwaxdv52j:default`
- Captured: 2026-12-13T16:04:19Z (after LOCAL-DEV completed with `dev_stack_healthy: true`)
- State includes: OpenJDK 25 (`/usr/lib/jvm/java-25-openjdk-amd64`), Gradle 9.2.1 at
  `/opt/gradle-9.2.1/bin/gradle`, Gradle caches warm, Paper test server at
  `/home/user/paper-test` (plugins: FAWE, WorldGuard, packetevents, built BobLitematics jar).

## Notes

- Source comments, config, and lang files are largely Russian; commit messages/docs mixed RU/EN.
- Version bumps touch `gradle.properties`-style fields in `build.gradle` (`version = ...`),
  `plugin.yml`, and `dist/` artifact name.
