# BobLitematics — Server Plugin

The server-side component of **Bob Litematics** for collaborative construction: projects and zones, `.litematic` schematic and layer sync, storage and supply orders, crews and roles, escrow funds, quests, prize pools, seasonal league, guild integrations, CoreProtect, and web maps.

## Download

- **Latest release:** [GitHub Releases](https://github.com/MFcrychelt/BobLitematics-Plugin/releases/latest)
- **Artifact:** `BobLitematics-19.0.4.jar`
- **Repository copy:** [`dist/BobLitematics-19.0.4.jar`](dist/BobLitematics-19.0.4.jar)

## Requirements

- Paper / Leaf / Purpur / Folia `1.21.11+` / `26.3`
- Java 25
- No hard dependencies; integrations are loaded through `softdepend`.
- Bulletin boards near projects require the separate **BulletinBoard** plugin (not included in this repository).

## Installation

1. Place `BobLitematics-19.0.4.jar` in `plugins/`.
2. Restart the server.
3. Configure `plugins/BobLitematics/config.yml`, `quests.yml`, and `projects.yml`.
4. Grant LuckPerms permissions: `boblitematics.use`, `boblitematics.propose`, `boblitematics.create`, `boblitematics.upload`, `boblitematics.admin`.
5. Run `/bob reload`.

## Build

JDK 25 and Gradle 9.x are required:

```bash
gradle build
```

Output: `build/libs/BobLitematics-19.0.4.jar`.

## Documentation

- [Full documentation](DOCUMENTATION.md)
- [PlaceholderAPI placeholders](PLACEHOLDERS.md)

## Client Mod

Automatic Litematica schematic and layer synchronization:

- [BobLitematics-Mod](https://github.com/MFcrychelt/BobLitematics-Mod)

## License

MIT — see [LICENSE](LICENSE).
