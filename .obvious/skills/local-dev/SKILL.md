---
name: local-dev
description: Build, test, and runtime-verify the BobLitematics Paper plugin (Java 25 + Gradle 9 + Paper 1.21.11 smoke server)
---

# local-dev — BobLitematics-Plugin

Durable record of the LOCAL-DEV onboarding run (2026-12-13, snapshot
`bc93szoukzpvwaxdv52j:default`). Everything below was executed and verified live.

## Toolchain (already installed in the sandbox snapshot)

- OpenJDK 25: `/usr/lib/jvm/java-25-openjdk-amd64` (`java` on PATH)
- Gradle 9.2.1: `/opt/gradle-9.2.1/bin/gradle` (NOT on PATH by default; repo has no wrapper)
- Run as: `/opt/gradle-9.2.1/bin/gradle build --no-daemon` from the repo root

## Build & test

```bash
/opt/gradle-9.2.1/bin/gradle build --no-daemon   # ~40s cold; jar at build/libs/BobLitematics-<v>.jar
/opt/gradle-9.2.1/bin/gradle test --no-daemon    # JUnit 5: SmartBuildMathTest, StorageRegistryTest, VanillaEconomyTest
/opt/gradle-9.2.1/bin/gradle check --no-daemon
```

Expected: BUILD SUCCESSFUL; 3 test suites, 7 tests, 0 failures.
Deprecation notes during `compileJava` are pre-existing and harmless.

## Runtime smoke test (verified recipe)

The plugin is only fully exercisable inside a Paper server. Verified setup at
`/home/user/paper-test` (kept in the snapshot):

1. **Paper 1.21.11**: download from the fill API
   (`https://fill.papermc.io/v3/projects/paper/versions/1.21.11/builds/latest` →
   `downloads["server:default"].url`). The old `api.papermc.io/v2` is sunset — use v3.
   Create `eula.txt` with `eula=true`.
2. **FastAsyncWorldEdit**: GitHub release jar
   (`IntellectualSites/FastAsyncWorldEdit` releases, `FastAsyncWorldEdit-Paper-<v>.jar`).
   WARNING: the `worldedit-bukkit` jar on `maven.enginehub.org` is an adapter-only API
   artifact — it does NOT load standalone and will not satisfy the hook.
3. **WorldGuard**: Modrinth project `worldguard` (`worldguard-bukkit-7.0.17.jar`,
   supports MC 1.21.11). EngineHub maven jars are API-only too.
4. **packetevents**: Modrinth project `packetevents` → `packetevents-spigot-2.15.1.jar`
   (pick the `+spigot` artifact).
5. Copy `build/libs/BobLitematics-*.jar` into `plugins/`, then:
   `java -Xmx1G -jar paper.jar --nogui` (boot ~20s; first boot generates worlds).

**Critical ordering note:** `onEnable` constructs hook objects directly
(`new WorldEditHook()` etc.), so missing softdepend classes fail class *verification*
of the plugin class — the plugin's internal try/catch cannot save it and the plugin
disables itself. FAWE + WorldGuard + packetevents must be installed BEFORE
BobLitematics enable for a clean boot.

If you changed/remapped plugin jars and Paper caches a broken remap, delete
`plugins/.paper-remapped/` before restarting.

Success line in the log:
`[BobLitematics] Bob Litematics v19.0.4 enabled | Folia=false | DB=YAML | PacketEventsGuard=true | Claims=Manual`

## Exercising the primary flow

Paper's console does not read piped stdin in a sandbox. Use RCON:

1. In `server.properties`: `enable-rcon=true`, `rcon.port=25575`, `rcon.password=<pw>`.
2. Connect with a ~30-line Python RCON client (login type 3, command type 2 — see
   `/home/user/paper-test/EVIDENCE.md` run history) and send:
   - `bob` → renders the multi-page colored help screen (player + admin commands)
   - `bob reload` → "Конфиги, локализация, проекты, сетки схем и кэш перезагружены."

Storage defaults to YAML — no database needed for the smoke test. For DB-mode testing,
set `storage.type` in `plugins/BobLitematics/config.yml` to MySQL/MariaDB and provision
the DB (`bob_litematics`, prefix `bob_`) — TODO(confirm exact schema bootstrap behavior).

## Environment

No required env vars or secrets. All configuration lives in `config.yml` /
`quests.yml` / `projects.yml`, generated into `plugins/BobLitematics/` on first run.
