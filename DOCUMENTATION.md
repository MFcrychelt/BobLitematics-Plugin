# Bob Litematics (v19.0.4) — Complete Documentation

**Bob Litematics** is a collaborative construction system for Minecraft servers (Paper / Leaf / Purpur / Folia 1.21–26.3, Java 25) with a companion client mod for **Fabric 26.3 + Litematica 0.29.2**. It combines two-way `.litematic` schematic and layer sync, automatic storage and placed-block tracking, crew roles, escrow funds, a supply exchange, quests, prize pools, a seasonal league, guild integration, 3D holograms, web-map markers, and a protected admin workflow.

## Contents

1. [Requirements and Installation](#1-requirements-and-installation)
2. [Quick Start](#2-quick-start)
3. [Crew Roles and Access](#3-crew-roles-and-access)
4. [Plugin Commands (`/bob`)](#4-plugin-commands-bob)
5. [Permissions (LuckPerms)](#5-permissions-luckperms)
6. [GUI System and Core Mechanics](#6-gui-system-and-core-mechanics)
7. [Client Mod (Fabric + Litematica)](#7-client-mod-fabric--litematica)
8. [PlaceholderAPI Placeholders](#8-placeholderapi-placeholders)
9. [Third-Party Integrations](#9-third-party-integrations)
10. [Configuration and Customization](#10-configuration-and-customization)
11. [Performance and High Player Counts](#11-performance-and-high-player-counts)
12. [Security and Exploit Protection](#12-security-and-exploit-protection)
13. [Building from Source and Developer API](#13-building-from-source-and-developer-api)
14. [Use Cases and Server Pitch](#14-use-cases-and-server-pitch)

## 1. Requirements and Installation

### Server Plugin

- **Platform:** Paper / Leaf / Purpur / Folia `1.21.11+` / `26.3` (`folia-supported: true`)
- **Java:** Java 25
- **Required dependencies:** none; all integrations use `softdepend` and are connected automatically
- **Installation:**
  1. Build or copy `BobLitematics-*.jar` into `plugins/`.
  2. Restart the server. The plugin creates `config.yml`, `quests.yml`, `projects.yml`, and the `schematics/` directory.
  3. Grant LuckPerms permissions: `boblitematics.use`, `boblitematics.propose`, `boblitematics.create`, `boblitematics.upload`, `boblitematics.admin`.
  4. Configure branding, currency, and GUI texts in `config.yml` under `branding:` and run `/bob reload`.

### Client Mod

- **Platform:** Minecraft `26.3`, Fabric Loader `>=0.19.5`, Fabric API, MaLiLib `>=0.30.3`, Litematica `>=0.29.2`
- **Installation:** place the mod JAR in `.minecraft/mods/`.
- The mod is **optional** for gameplay. Players without the mod and Bedrock players through Geyser/Floodgate can use every GUI, storage feature, quest, and reward. The mod adds automatic 3D Litematica schematic and layer synchronization.

## 2. Quick Start

### For Builders

1. Run `/bob` or click the **Projects** button in the mod’s chat overlay to open the server project menu.
2. Select a project and click **Join project**. Open projects admit immediately; closed projects notify the project owner. Members of a linked guild can join without an application.
3. The project screen shows every required material: how much is in storage, how much is already placed in the zone, and how much remains.
4. Left-click a material to claim gathering work. Multiple players can gather the same material. Left-click again to release it.
5. Deposit resources into chests, barrels, or shulker boxes in the storage zone and build according to the Litematica hologram. Progress, quest points, and rankings update automatically.
6. Collect item rewards with `/bob claim`.

### For Project Owners

1. Select the construction area:
   - with a WorldEdit/FAWE wand, **or**
   - with `/bob pos1` and `/bob pos2`, **or**
   - directly by coordinates: `/bob createcoords <id> <x1> <y1> <z1> <x2> <y2> <z2> <Name>`.
2. Create the project: `/bob create <id> <Name>`. IDs use Latin letters, digits, `_`, and `-`, 1–32 characters.
3. Optionally define a separate storage zone: `/bob setstorage <id>`.
4. Upload a `.litematic` from the client mod: **Mod Menu → Project Owner → Upload .litematic**. The plugin recalculates required blocks and distributes the schematic to all players.
5. Manage the project through `/bob manage <id>`: description, open/closed state, guild, crew roles, material priorities, escrow fund, item prize pools, and the 3D hologram.

## 3. Crew Roles and Access

Each project has five roles:

| Role | Display | Capabilities |
| --- | --- | --- |
| `OWNER` | **Project Owner** | Full control: all settings, upload/approve/rollback `.litematic`, pause, complete, delete, transfer (`/bob transfer`). |
| `ASSISTANT` | **Assistant Owner** | Nearly full control, including upload, preview, approval/rollback, crew, storage, fund, sprints, and prizes. Cannot delete, pause, complete, or transfer the project. |
| `FOREMAN` | **Foreman** | Crew management, material priorities, supply-exchange orders, notes, announcements, sprints, and layer synchronization. |
| `SUPPLIER` | **Supplier** | Supply-focused member with priority access to storage and the supply exchange. |
| `BUILDER` | **Builder** | Standard accepted project member. Counted in the BossBar member total and subscribed to notifications, with an option to unsubscribe. |

> **Guild leader rights:** if a project is linked to a guild (`justTeams`, `SimpleClans`, `Towny`, etc.) and `guilds.leader-has-assistant-rights: true` is enabled, the guild leader automatically receives `ASSISTANT` rights on all projects owned by that guild.

## 4. Plugin Commands (`/bob`)

Primary aliases: `/projects`, `/mcp`, `/boblitematics`, `/cq`.

### Player Commands

| Command | Description |
| --- | --- |
| `/bob` or `/bob gui` | Open the main project menu. |
| `/bob search [name]` | Search projects by name, ID, owner, or description. Without an argument, requests text in chat. |
| `/bob list [player]` | Open all projects for a player, including role and contribution. Without a player, shows your projects. |
| `/bob in <value>` | Compatibility input mode for custom chat plugins (for example, FlectonePulse). |
| `/bob top <id>` | Open the project’s Top-30 builders. |
| `/bob rep [player]` / `/bob qtop [player]` | Quest-point leaderboard for a project owner. |
| `/bob fund <id> <amount>` | Add to a project’s escrow prize fund through Vault. |
| `/bob supply list <id>` | Open the project’s supply exchange. |
| `/bob supply take <id> <orderId>` | Accept a material supply order. |
| `/bob claim` | Collect won prize items safely, including offline delivery. |
| `/bob prizes <id>` | Open the project’s prize-pool menu. |
| `/bob gallery` | Open the gallery of completed projects. |
| `/bob league` | Open the seasonal builder league. |
| `/bob borders` | Toggle your 3D zone borders. |
| `/bob hud` | Toggle the progress HUD while inside a zone. |
| `/bob bossbar` | Toggle the global server-quest BossBar. |
| `/bob outline <id>` | Toggle the particle outline for a zone. |
| `/bob sync` | Re-sync the latest `.litematic` schematics from the server. |
| `/bob help [1|2|3]` | Show command help pages. |

### Guild Commands (`/bob guild`)

| Command | Description |
| --- | --- |
| `/bob guild projects [name]` | Open all projects for your guild or the named guild. |
| `/bob guild top` | Open the server’s construction-guild ranking. |
| `/bob guild link <id>` | Link a project to your current guild. |
| `/bob guild unlink <id>` | Unlink a project from its guild. |
| `/bob guild only <id>` | Toggle guild-only access. |
| `/bob guild inviteall <id>` | Add every guild member to the crew in one click. Officers become `FOREMAN`; other members become `BUILDER`. |
| `/bob guild call <id> [text]` | Send an audible call with the project coordinates to online guild members. |

### Owner and Foreman Commands

| Command | Description |
| --- | --- |
| `/bob pos1` / `/bob pos2` | Set selection corners without WorldEdit. |
| `/bob create <id> <Name>` | Create a project from the current selection. |
| `/bob createcoords <id> <x1 y1 z1 x2 y2 z2> <Name>` | Create a project directly from coordinates. |
| `/bob setcoords <id> <x1 y1 z1 x2 y2 z2>` | Change zone boundaries by coordinates. |
| `/bob manage <id>` | Open the project management panel. |
| `/bob setstorage <id>` | Link a separate storage zone. |
| `/bob move <id> <dx> <dy> <dz>` | Move the zone, storage, borders, hologram, NPC, and `.litematic`. |
| `/bob setdesc <id> <text>` | Change the project description. |
| `/bob setpurpose <id> <text>` | Change the project purpose. |
| `/bob settown <id> <name>` | Manually link a town or guild. |
| `/bob announce <id> <text>` | Send an announcement to the crew and subscribers. |
| `/bob addhand <id> <amount>` | Add the held item (vanilla or custom) to requirements. |
| `/bob priority <id> <item> <NORMAL|HIGH|URGENT>` | Set material priority and multiplier. |
| `/bob team add <id> <player> <role>` | Add a player to the crew (`ASSISTANT`, `FOREMAN`, `SUPPLIER`, `BUILDER`). |
| `/bob team remove <id> <player>` / `/bob team list <id>` | Remove a member or open the crew menu. |
| `/bob supply request <id> <material> <amount> [reward]` | Create a supply-exchange order. |
| `/bob supply cancel <id> <orderId>` | Cancel a supply order. |
| `/bob sprint create <id> <HH:mm> <HH:mm> <goal%> [points]` | Schedule a timed progress sprint (alias: `pquest`). Example: `/bob sprint create tavern 16:00 20:00 25 500`. |
| `/bob sprint info <id>` / `/bob sprint stop <id>` | Show or cancel the active sprint. |
| `/bob schematic list` / `/bob schematic bind` | List or bind schematics. |
| `/bob hologram <id>` | Place or move the project’s 3D hologram at your position. |
| `/bob npc spawn` / `/bob npc remove` | Spawn or remove the project NPC. |
| `/bob transfer <id> <player>` | Start a two-step ownership transfer. Confirm with `/bob transfer confirm` or cancel with `/bob transfer cancel`. The previous owner becomes `ASSISTANT`. |
| `/bob complete <id>` | Complete the project, pay escrow, distribute prize pools, and move it to the gallery. |
| `/bob delete <id>` | Delete the project and automatically return escrow and prize items. |

### Admin Commands (`boblitematics.admin`)

| Command | Description |
| --- | --- |
| `/bob admin` | Open the protected admin panel with all projects, warnings, confirmations, integration status, reload controls, resource-pack controls, and season controls. |
| `/bob reload` | Reload `config.yml`, `projects.yml`, and `quests.yml`; clear schematic caches; refresh holograms and web-map markers. |
| `/bob top sync <id>` | Recalculate project block statistics asynchronously through CoreProtect. |
| `/bob addreq <id> <MATERIAL|provider:id> <amount>` | Add a requirement manually. |
| `/bob importwg <id> <wgRegion> <Name>` | Import a WorldGuard region as a project. |
| `/bob setreward <id> <amount>` | Set the prize fund amount. |
| `/bob resourcepack` | Generate the 3D-border resource pack and configuration. |
| `/bob quest start` / `/bob quest stop` | Start or stop the server quest. |
| `/bob league reward` / `/bob league reset [name]` | Award or reset the seasonal league. |
| `/bob constructor import` / `/bob constructor link` | Import or link a Constructor project. |

## 5. Permissions (LuckPerms)

| Permission | Default | Description |
| --- | --- | --- |
| `boblitematics.use` | `true` | Access to `/bob`, GUI screens, project participation, supply exchange, quests, and `/bob claim`. |
| `boblitematics.propose` | `true` | Submit `.litematic` versions to the owner for preview and approval. |
| `boblitematics.create` | `op` | Create and manage construction projects. |
| `boblitematics.upload` | `op` | Upload and approve `.litematic` schematics. |
| `boblitematics.admin` | `op` | Full admin access, admin-panel visibility, and `[AdminAudit]` logging. |

Legacy `minecavern.projects.*` permissions remain recognized for backward compatibility.

## 6. GUI System and Core Mechanics

- **Main menu (`/bob`):** all projects with visual progress bars (`█░`), search, **My Projects**, 3D borders, HUD, quests, completed-project gallery, seasonal league, and guild project/ranking buttons when a guild integration is available. Buttons for unavailable integrations are hidden automatically.
- **Material sorting and gathering:** the hopper control switches between all materials, uncollected only, and priority order (`×3 → ×2 → ×1`). Clicking a material claims or releases gathering work; a separate button lists all gatherers.
- **Item prize pools (`OVERALL`, `QUESTS`, `IMPACT`):** the owner places real items into three rows of seven slots for first, second, and third place in each category. On completion, items are delivered to winners through `/bob claim`; on deletion, they are returned to the owner.
- **Escrow fund and supply exchange:** donations through `/bob fund` are held in escrow and distributed to top builders on completion, or returned to contributors on deletion. The remaining escrow can fund material supply orders created by the foreman.
- **Owner quests (materials and progress sprints):** quest points are tied to the project owner and visible through `/bob rep <player>`.
  - **Material quests:** the owner sets priorities (`NORMAL ×1`, `HIGH ×2`, `URGENT ×3`). Depositing resources into storage awards points; withdrawing them deducts points.
  - **Timed progress sprints:** the owner or foreman sets a time window (for example, `16:00–20:00`), a target progress increase in percent, and a point pool. Players who place the most blocks during the window receive points. Start a sprint in **Project Management → Fund, Supply & Sprints → Start progress sprint**, or with `/bob sprint create`.
- **Version history and `.litematic` preview:** players with `boblitematics.propose` can submit schematics. Owners and assistants can right-click a version to load an **unlocked preview** that can be moved and rotated freely in Litematica, then approve or roll it back.
- **3D holograms:** built from `TextDisplay` entities with a translucent dark-graphite card, full daytime/night brightness, a 12-segment progress bar, and a configurable HEX palette in `config.yml`. Coordinates are stored in `projects.yml` and restored after restart.
- **Admin panel:** all projects with warning banners for projects owned by other players, confirmation screens for destructive actions, `[AdminAudit]` console logging, and an **Integration Status** screen with green/red concrete indicators and GUI toggles.

## 7. Client Mod (Fabric + Litematica)

### Client Commands

- `/mclitematica` or `/mclitematica gui` — open the mod’s main window.
- `/mclitematica toggle` — show or hide all server 3D schematics.
- `/mclitematica list` — list active server schematics and coordinates.
- `/mclitematica editor` — edit chat-overlay button positions.
- `/mclitematica push <projectId> [autoScan]` — upload the selected Litematica placement to the server.
- `/mclitematica synclayer <projectId>` — synchronize the current Litematica layer to all project members.

### Interface

1. **Chat overlay (does not capture focus or Tab):**
   - By default three buttons with tooltips: **Projects** (`/bob`), **Schematics: ON/OFF**, and **Mod Menu**.
   - The HUD editor can move the panel anywhere, switch between a row and column, hide it, or enable two extra foreman buttons: **Upload schematic** and **Share layer**.
2. **Main mod window (three areas, seven buttons):**
   - **Server (green):** **All projects** (`/bob`), **My projects** (`/bob list`).
   - **Client display (blue):** **World schematics: VISIBLE/HIDDEN**, **Zone borders**, **Re-download schematics**.
   - **Project Owner (gold):** **Upload .litematic** (step-by-step wizard; server copies are hidden automatically) and **Crew layers** (separate project selector, localized layer mode, and layer broadcast).
   - **Interface:** **Chat overlay buttons**.
3. **Direct integration into four Litematica screens (no Mixin):**
   - `GuiMainMenu` (`M`) — **Bob: Mod panel** and **Projects menu (`/bob`)**.
   - `GuiSchematicPlacementsList` — **Upload mine to server** and **Server schematics: ON/OFF**.
   - `GuiPlacementConfiguration` — **Send THIS schematic to server** (only for local personal schematics).
   - `GuiRenderLayer` — **Show this layer to everyone (<project>)**.

## 8. PlaceholderAPI Placeholders

Both prefixes are supported: **`%bob_<key>%`** (primary) and **`%mcprojects_<key>%`** (backward compatibility). Prefix appearance is configured in `config.yml` under `placeholders:`.

### Chat and TAB Prefixes

These return an empty string when the player has no active project or role.

- `%bob_chat_prefix%` — full prefix (role + current project)
- `%bob_chat_prefix_compact%` — compact prefix (role icon + project)
- `%bob_role_prefix%` / `%bob_role_short%` — role prefix / role icon (`★`, `✦`, `⚒`, `📦`, `⛏`)
- `%bob_project_prefix%` — current project tag
- `%bob_league_prefix%` — seasonal-league tier icon (empty at zero points)

### Roles and Projects

- `%bob_role%`, `%bob_role_plain%`, `%bob_role_raw%` (`OWNER`..`NONE`)
- `%bob_highest_role%`, `%bob_highest_role_prefix%`, `%bob_highest_role_short%`, `%bob_highest_role_raw%`
- `%bob_is_owner%`, `%bob_is_member%` (`true`/`false`)
- `%bob_current_project%`, `%bob_current_project_id%`, `%bob_current_project_percent%`, `%bob_current_project_bar%`, `%bob_current_project_role%`, `%bob_current_project_members%`
- `%bob_zone_project%`, `%bob_zone_percent%` (the project whose zone the player is currently in)
- `%bob_projects%`, `%bob_projects_owned%`, `%bob_projects_count%`, `%bob_projects_owned_count%`, `%bob_projects_completed_count%`

### Guilds, Contributions, Quests, Prizes, and League

- `%bob_guild%`, `%bob_guild_provider%`, `%bob_guild_is_leader%`, `%bob_guild_projects_count%`
- `%bob_total_blocks%`, `%bob_total_funded%`, `%bob_quest_points%`, `%bob_pending_prizes%`, `%bob_claimed_materials%`
- `%bob_league_score%`, `%bob_league_tier%`, `%bob_league_tier_plain%`, `%bob_league_rank%`
- `%bob_league_top_<1-30>_name|score|tier|tierplain%`
- `%bob_qtop_<owner>_<1-30>_name|points|materials|progress%`

### Project-Specific and Global

- `%bob_active_count%`, `%bob_completed_count%`, `%bob_total_count%`, `%bob_quest_active%`, `%bob_quest_progress%`, `%bob_quest_goal%`
- `%bob_project_<id>_name|purpose|description|state|owner|town|guild|guild_only|access|members|percent|built|bar|containers|reward%`
- `%bob_project_<id>_player_placed|net|rank|role|role_plain|role_prefix|role_short|role_raw|is_member%`
- `%bob_project_<id>_top_<1-30>_name|placed|net|share%`
- `%bob_project_<id>_mat_<1-45>_name|storage|placed|required|remaining|percent%`

See [PLACEHOLDERS.md](PLACEHOLDERS.md) for the full placeholder reference.

## 9. Third-Party Integrations

All integrations use safe soft hooks and appear in `/bob admin` → **Integration Status**:

- **Selections and regions:** WorldEdit, FastAsyncWorldEdit (FAWE), WorldGuard.
- **Block history and statistics:** CoreProtect (asynchronous Top-30 calculation).
- **Economy and permissions:** Vault (escrow, supply exchange, quests), LuckPerms (temporary titles for Top-1 and the seasonal league).
- **Guilds, clans, teams, and towns:** justTeams, SimpleClans, UltimateClans (UClans), BetterTeams, Guilds, Parties, Factions, SuperiorSkyblock2, Towny, Lands, HuskTowns, GriefPrevention, PlotSquared.
- **Custom items:** CraftEngine, ItemsAdder, Nexo, Oraxen.
- **Visuals, NPCs, and communication:** FancyNpcs (foreman NPC with the owner’s skin), **BulletinBoard 26.3** (physical 3D note board next to the NPC, movable by the owner), Citizens + Constructor 4.1, BlueMap, Squaremap, Dynmap.
- **Infrastructure and compatibility:** PlaceholderAPI, PacketEvents (foreign ActionBar protection), Floodgate / Geyser (Bedrock), HikariCP MySQL/MariaDB + HuskSync, Folia, GameUI / zMenu (`ui.mode: CUSTOM_COMMAND` or `ProjectsUiProvider`).

## 10. Configuration and Customization

Main `config.yml` sections:

- `branding:` — server name, chat prefix, currency name and abbreviation.
- `gui-texts:` — GUI titles and tooltips with `&` color codes and `{server}`, `{project}`, `{currency}` variables. Titles are trimmed automatically to fit.
- `placeholders:` — role prefixes, short role icons, project tags, and chat prefix formats.
- `holograms:` — full HEX palette (`#RRGGBB`) and 3D Hologram background transparency.
- `guilds:` — integration enablement, automatic project linking, assistant rights for guild leaders/officers, and automatic guild-member access to closed projects.
- `performance:` — high-player-count tuning: per-player chunk/tick limits, schematic RAM cache size, concurrent-unpack limit, Round-Robin scanner batch size, and world filtering on join.
- `storage:` — `YAML` (default) or `MYSQL` / `MARIADB` with a HikariCP pool and cross-server synchronization.
- `integrations:`, `bulletin-board:`, `fancy-npcs:`, `coreprotect:`, `zone-hud:`, `zone-borders:`, `webmaps:`, `discord-webhook:`, `litematica-upload:`, `season-league:`, `project-hooks:`.

## 11. Performance and High Player Counts

The plugin and mod are designed for stable 20.0 TPS with 100–300+ players and dozens of active projects:

- **O(1) chunk spatial index (`spatialChunkIndex`):** `BlockPlaceEvent`, `BlockBreakEvent`, container checks, and zone HUD checks do not scan all projects.
- **Incremental block accounting + Round-Robin container scanning:** placed/broken blocks are counted immediately in memory; containers are scanned in batches (`max-projects-scanned-per-cycle`) to avoid periodic lag spikes.
- **Prepared `.litematic` chunk cache + smoothed send queue:** a changed schematic is read and encoded once for all online players; packets are sent no faster than `max-chunks-per-tick-per-player` (default 2 chunks/tick), avoiding Netty pressure and join kicks.
- **Guild reflection cache (5-second TTL):** chat/TAB placeholders do not repeatedly invoke guild APIs.
- **Thread safety (`ConcurrentHashMap`):** safe parallel operation for events, PlaceholderAPI, CoreProtect, and Folia.
- **Non-blocking client mod:** disk writes, SHA-256 hashing, and GZIP/NBT parsing run on the `BobLitematics-IO` background thread. Unchanged schematics are skipped by SHA-256; while the Minecraft window is inactive (`!isWindowActive()`), heavy 3D chunk rebuilding is deferred and applied smoothly at one schematic per tick after returning to the game.

## 12. Security and Exploit Protection

### Server Protection

- **Prize-pool anti-dupe:** exclusive editing (`activePrizeEditors`, one editor per category), forced editor close before returning items on project deletion, and blocked `COLLECT_TO_CURSOR` interactions so decorative icons cannot be extracted by double-clicking.
- **Quest-point anti-dupe:** `activeStorageViewers` tracking per container prevents double point awards when two players open the same chest.
- **Economy protection:** `Double.isFinite()`, range checks (`1..1_000_000_000`), and `NumberFormatException` handling on every money command and chat prompt.
- **`.litematic` upload channel protection:** packet size cap (`40 KB`), file size cap (`2 MB`), unpacked NBT cap (`16 MB`, protecting against GZIP bombs and oversized `Size` dimensions), an unpack semaphore, a global active-session cap (`32`), automatic cleanup of abandoned sessions, a `SYNC_LAYER_STATE` cooldown (`1.5 s`), an unconfirmed-proposal cap (`10` per project), and `guildOnly` checks.
- **ID and chat input protection:** strict project-ID regex `^[a-zA-Z0-9_-]{1,32}$` (blocks `../` and YAML injection) and control-character filtering in chat prompts.

### Client Protection Against Malicious Servers

- **Hard limit in `SyncPayload`:** packets larger than `64 KB` are discarded before buffer allocation.
- **GZIP magic (`0x1F 0x8B`) and path-traversal checks:** the client accepts only valid `.litematic` GZIP archives up to `4 MB` and verifies that the canonical output path starts with the sync directory before writing.
- **Memory and spam limits:** at most `16` concurrent downloads, `40` synchronized schematics, and `16` deferred schematics while the window is inactive; coordinates/names are truncated and incoming layer packets are rate-limited (`200 ms`).

## 13. Building from Source and Developer API

### Build (Java 25 + Gradle)

```bash
# Server plugin
cd server-plugin
./gradlew build
# Output: server-plugin/build/libs/

# Client Fabric mod (MC 26.3)
cd ../client-mod-litematica-sync
./gradlew build
# Output: client-mod-litematica-sync/build/libs/
```

### Developer API

- Static access: `MineCavernProjectsAPI` — read projects and progress, and register a custom `ProjectsUiProvider` to replace chest menus with GameUI or another interface.
- Bukkit events (`me.minecavern.projects.api.event`): `ProjectCreateEvent`, `ProjectDeleteEvent`, `ProjectCompleteEvent`, `ProjectMoveEvent`, `ProjectProgressUpdateEvent`, `ProjectMilestoneEvent`, `ProjectBlueprintUploadEvent`, `ProjectNpcInteractEvent`, `ServerQuestStartEvent`, `ServerQuestCompleteEvent`.

## 14. Use Cases and Server Pitch

### The problem

On a typical survival server, large public builds (spawn, hubs, guild cities, farms) are built by one or two players because nobody knows which blocks are needed, how many are already collected, where to deliver them, where to place them, or how to share the `.litematic` without sending files through Discord.

**Bob Litematics** turns construction into live team content and an economic driver.

### Six player-facing scenarios

1. **Server-wide projects without chaos:** the owner selects a zone and uploads a `.litematic` in-game. Players with the mod immediately receive a 3D hologram; the plugin builds the complete material list. Players without the mod and Bedrock players still see resource lists, storage coordinates, and 3D zone borders.
2. **Synchronized layer-by-layer construction:** the owner or foreman changes a Litematica layer and clicks **Show this layer to everyone**; the whole crew sees the same floor immediately.
3. **Division of labor:** players claim specific materials, accept paid **Supply Exchange** orders, or deliver priority resources (`×1 / ×2 / ×3`) to storage for quest points. Storage deposits and block placement happen in parallel, with automatic progress tracking.
4. **Economy, motivation, and competition:** anyone can contribute to the **escrow fund** (`/bob fund`), the owner configures three **prize pools** (Overall / Quests / Impact for first through third place), and timed sprints (for example, “build +25% between 16:00 and 20:00”) keep the project active. Rewards are delivered safely through `/bob claim`; completed projects move to the gallery with a memorial plaque and gold web-map marker.
5. **Guild cities and bases:** projects link to justTeams, SimpleClans, Towny, Lands, and other guild providers. Guild leaders receive assistant rights, can add the whole guild to the crew in one click, enable guild-only access, and call guild members to the site. Guilds compete in a separate construction ranking, and a **3D BulletinBoard** next to each project NPC lets members leave notes asynchronously.
6. **Safe collaborative architecture:** regular players can submit `.litematic` proposals; the owner reviews them in an **unlocked 3D preview**, then approves or rolls back in one click, with full protection against schematic substitution and griefing.

### Short pitch

> **Bob Litematics** is a collaborative construction ecosystem for Paper/Leaf/Folia 26.3 with a Fabric Litematica companion mod. Upload `.litematic` files in-game, synchronize layers to the whole crew in one click, track storage and placed blocks automatically with CoreProtect Top-30, and motivate players with escrow funds, a supply exchange, item prize chests, timed sprints, and guild rankings. Built for high player counts with an O(1) spatial index, chunk caching, and background client I/O.
