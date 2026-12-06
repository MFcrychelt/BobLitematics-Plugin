# BobLitematics — серверный плагин

Серверная часть **Bob Litematics** для совместного строительства: проекты и зоны, синхронизация `.litematic`-схем и слоёв, склад и поставки, бригады и роли, эскроу-фонд, квесты, призовые пулы, сезонная лига, интеграции с гильдиями, CoreProtect и веб-картами.

## Скачать

- **Последний релиз:** [GitHub Releases](https://github.com/MFcrychelt/BobLitematics-Plugin/releases/latest)
- **Артефакт:** `BobLitematics-18.3.2.jar`
- **Прямая копия в репозитории:** [`dist/BobLitematics-18.3.2.jar`](dist/BobLitematics-18.3.2.jar)

## Требования

- Paper / Leaf / Purpur / Folia `1.21.11+` / `26.3`
- Java 25
- Обязательных зависимостей нет; интеграции подключаются через `softdepend`.
- Для досок записок возле проектов нужен отдельный плагин **BulletinBoard** (в этот репозиторий не входит).

## Установка

1. Положите `BobLitematics-18.3.2.jar` в `plugins/`.
2. Перезапустите сервер.
3. Настройте `plugins/BobLitematics/config.yml`, `quests.yml` и `projects.yml`.
4. Выдайте права LuckPerms: `boblitematics.use`, `boblitematics.propose`, `boblitematics.create`, `boblitematics.upload`, `boblitematics.admin`.
5. Выполните `/bob reload`.

## Сборка

Нужен JDK 25 и Gradle 9.x:

```bash
gradle build
```

Готовый jar: `build/libs/BobLitematics-18.3.2.jar`.

## Документация

- [Полная документация](DOCUMENTATION.md)
- [PlaceholderAPI-плейсхолдеры](PLACEHOLDERS.md)

## Клиентский мод

Автоматическая синхронизация схем и слоёв Litematica:

- [BobLitematics-Mod](https://github.com/MFcrychelt/BobLitematics-Mod)

## Лицензия

MIT — см. [LICENSE](LICENSE).
