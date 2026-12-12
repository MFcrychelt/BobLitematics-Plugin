package me.minecavern.projects.gui;

import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.model.*;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.*;

public class ProjectsGuiManager implements Listener {
    private final MineCavernProjectsPlugin plugin;
    private final NamespacedKey actionKey;
    private final NamespacedKey targetKey;
    private final NamespacedKey extraKey;

    private final Map<UUID, PendingEdit> pendingChatEdits = new HashMap<>();
    private final Map<UUID, Integer> sortFilterMode = new HashMap<>(); // 0=Все, 1=Недостающие, 2=По приоритету
    private final Map<UUID, Long> claimCooldowns = new HashMap<>();
    private final Map<String, Long> callBuildersCooldowns = new HashMap<>();
    private final Map<String, UUID> activePrizeEditors = new HashMap<>();

    public ProjectsGuiManager(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
        this.actionKey = new NamespacedKey(plugin, "gui_action");
        this.targetKey = new NamespacedKey(plugin, "gui_target");
        this.extraKey = new NamespacedKey(plugin, "gui_extra");
    }

    public void openMainMenu(Player player) {
        Inventory inv = Bukkit.createInventory(new GuiHolder("MAIN", null, 0), 54,
                plugin.fmtGuiText("main-title", "&3{server} — Стройки", ""));

        fillFullFrame(inv);
        var prof = plugin.getPlayerProfileService().getOrCreate(player.getUniqueId(), player.getName());
        inv.setItem(4, makeButton(new ItemStack(Material.PLAYER_HEAD), me.minecavern.projects.util.BobTheme.COPPER + "Мой профиль строителя",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "▪ Снабженец: " + me.minecavern.projects.util.BobTheme.SAND + "Ур. " + prof.getSupplierLevel(),
                        me.minecavern.projects.util.BobTheme.SLATE + "▪ Каменщик: " + me.minecavern.projects.util.BobTheme.EMERALD + "Ур. " + prof.getMasonLevel(),
                        me.minecavern.projects.util.BobTheme.SLATE + "▪ Декоратор: " + me.minecavern.projects.util.BobTheme.ROSE + "Ур. " + prof.getDecoratorLevel(),
                        me.minecavern.projects.util.BobTheme.SLATE + "▪ Вклад: " + me.minecavern.projects.util.BobTheme.SAGE + String.format(Locale.US, "%.1f алм.", prof.getTotalDiamondImpact()),
                        "", me.minecavern.projects.util.BobTheme.SAND + "▸ ЛКМ — подробный профиль и ордена"),
                "OPEN_PROFILE", "", ""));

        if (plugin.getTownGuildHook().hasAnyGuildPlugin()) {
            var myGuild = plugin.getTownGuildHook().getPlayerGuild(player);
            if (myGuild != null) {
                String gRole = myGuild.isLeader(player.getUniqueId()) ? me.minecavern.projects.util.BobTheme.COPPER + "Лидер гильдии (права Помощника на проекты гильдии)"
                        : (myGuild.isOfficer(player.getUniqueId()) ? me.minecavern.projects.util.BobTheme.SAGE + "Офицер гильдии" : me.minecavern.projects.util.BobTheme.EMERALD + "Участник гильдии");
                inv.setItem(3, makeButton(new ItemStack(Material.SHIELD), me.minecavern.projects.util.BobTheme.SAGE + "Проекты гильдии: " + me.minecavern.projects.util.BobTheme.IVORY + myGuild.name(),
                        List.of(gRole,
                                "",
                                me.minecavern.projects.util.BobTheme.SAND + "ЛКМ — открыть все стройки вашей гильдии"),
                        "OPEN_GUILD_PROJECTS", myGuild.name(), "0"));
            } else {
                inv.setItem(3, makeButton(new ItemStack(Material.SHIELD), me.minecavern.projects.util.BobTheme.SLATE + "Гильдия не найдена",
                        List.of(me.minecavern.projects.util.BobTheme.SLATE + "Вступите в гильдию/команду, чтобы видеть",
                                me.minecavern.projects.util.BobTheme.SLATE + "общие стройки и рейтинг гильдий."),
                        "NONE", "", ""));
            }
            inv.setItem(5, makeButton(new ItemStack(Material.GOLDEN_APPLE), me.minecavern.projects.util.BobTheme.COPPER + "Рейтинг гильдий",
                    List.of(me.minecavern.projects.util.BobTheme.SLATE + "Топ гильдий по завершённым стройкам,",
                            me.minecavern.projects.util.BobTheme.SLATE + "поставленным блокам и общему фонду"),
                    "OPEN_GUILD_TOP", "", ""));
        }

        int slot = 10;
        for (BuildProject project : plugin.getProjectManager().getProjects()) {
            if (slot >= 35) break;
            if (slot % 9 == 8) slot += 2;
            if (slot % 9 == 0) slot += 1;

            Material icon = switch (project.getState()) {
                case ACTIVE -> Material.SCAFFOLDING;
                case PAUSED -> Material.CLOCK;
                case COMPLETED -> Material.EMERALD_BLOCK;
            };
            BoundingBox3D b = project.getBuildRegion();
            String guildBadge = (project.getLinkedSettlement() != null && !project.getLinkedSettlement().isBlank())
                    ? me.minecavern.projects.util.BobTheme.MOSS + " [" + me.minecavern.projects.service.TownGuildHook.stripProviderPrefix(project.getLinkedSettlement()) + "]"
                    : "";
            List<String> lore = new ArrayList<>();
            lore.add(me.minecavern.projects.util.BobTheme.SLATE + project.getDescription());
            lore.add("");
            lore.add(me.minecavern.projects.util.BobTheme.SLATE + "▪ Главный строитель: " + me.minecavern.projects.util.BobTheme.IVORY + project.getOwnerName() + guildBadge);
            lore.add(me.minecavern.projects.util.BobTheme.SLATE + "▪ Прогресс: " + formatGuiProgressBar(project.getOverallPercent()));
            lore.add(me.minecavern.projects.util.BobTheme.SLATE + "▪ Построено: " + me.minecavern.projects.util.BobTheme.EMERALD + String.format(Locale.US, "%.1f%%", project.getBuiltPercent())
                    + me.minecavern.projects.util.BobTheme.CHARCOAL + " • " + me.minecavern.projects.util.BobTheme.SLATE + "Участников: " + me.minecavern.projects.util.BobTheme.SAGE + project.getAcceptedMemberCount());
            lore.add(me.minecavern.projects.util.BobTheme.SLATE + "▪ Координаты: " + me.minecavern.projects.util.BobTheme.IVORY + b.getCenterX() + ", " + b.getCenterY() + ", " + b.getCenterZ());
            if (project.getRewardPool() > 0) {
                lore.add(me.minecavern.projects.util.BobTheme.SLATE + "▪ Призовой фонд: " + me.minecavern.projects.util.BobTheme.COPPER + (int) project.getRewardPool() + " " + plugin.getCurrencyName());
            }
            lore.add("");
            lore.add(me.minecavern.projects.util.BobTheme.SAND + "▸ ЛКМ — открыть стройку");

            inv.setItem(slot++, makeButton(new ItemStack(icon), me.minecavern.projects.util.BobTheme.COPPER + project.getDisplayName(), lore, "OPEN_PROJECT", project.getId(), "0"));
        }

        if (player.hasPermission("boblitematics.create") || player.hasPermission("boblitematics.admin") || player.hasPermission("minecavern.projects.create") || player.hasPermission("minecavern.projects.admin")) {
            inv.setItem(46, makeButton(new ItemStack(Material.WOODEN_AXE), me.minecavern.projects.util.BobTheme.EMERALD + "+ Создать зону постройки",
                    List.of(me.minecavern.projects.util.BobTheme.SLATE + "Выделите территорию и создайте проект", me.minecavern.projects.util.BobTheme.IVORY + "/bob create <id> <название>"),
                    "HINT_CREATE", "", ""));
        }

        if (player.hasPermission("boblitematics.admin")) {
            inv.setItem(47, makeButton(new ItemStack(Material.COMMAND_BLOCK), me.minecavern.projects.util.BobTheme.CORAL + "Админ-панель",
                    List.of(me.minecavern.projects.util.BobTheme.SLATE + "Все проекты, перезагрузка, статистика, сезон"), "OPEN_ADMIN", "", ""));
        }
        inv.setItem(48, makeButton(new ItemStack(Material.GLASS_PANE), me.minecavern.projects.util.BobTheme.SAGE + "3D-границы зон (Вкл/Выкл)",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Скрыть или показать градиентные стены у себя"), "TOGGLE_BORDERS", "", ""));

        ServerQuest quest = plugin.getQuestManager().getActiveQuest();
        if (quest != null) {
            List<String> qLore = new ArrayList<>();
            qLore.add(me.minecavern.projects.util.BobTheme.SLATE + quest.getDescription());
            qLore.add(me.minecavern.projects.util.BobTheme.SAND + "Прогресс: " + me.minecavern.projects.util.BobTheme.IVORY + quest.getCurrentProgress() + " / " + quest.getGoal());
            qLore.add(me.minecavern.projects.util.BobTheme.SAGE + "Режим: " + me.minecavern.projects.util.BobTheme.IVORY + (quest.getMode() == QuestMode.COOP ? "Кооператив" : "Соревнование"));
            qLore.add("");
            qLore.add(me.minecavern.projects.util.BobTheme.COPPER + "ЛКМ — открыть меню квестов и Топ-10");
            inv.setItem(49, makeButton(new ItemStack(Material.NETHER_STAR), me.minecavern.projects.util.BobTheme.ROSE + "Квест: " + quest.getName(),
                    qLore, "OPEN_QUESTS", "", ""));
        } else {
            inv.setItem(49, makeButton(new ItemStack(Material.BOOK), me.minecavern.projects.util.BobTheme.ROSE + "Общие квесты сервера",
                    List.of(me.minecavern.projects.util.BobTheme.SLATE + "Сейчас квест не активен", me.minecavern.projects.util.BobTheme.SAND + "ЛКМ — открыть список квестов"),
                    "OPEN_QUESTS", "", ""));
        }

        inv.setItem(51, makeButton(new ItemStack(Material.PAINTING), me.minecavern.projects.util.BobTheme.COPPER + "Витрина завершённых проектов",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Галерея построенных объектов сервера"), "OPEN_GALLERY", "", ""));
        inv.setItem(52, makeButton(new ItemStack(Material.DIAMOND_PICKAXE), me.minecavern.projects.util.BobTheme.ROSE + "Сезонная лига строителей",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Общий рейтинг за сезон (блоки + фонд + поставки)"), "OPEN_LEAGUE", "", ""));
        inv.setItem(45, makeButton(new ItemStack(Material.SPYGLASS), me.minecavern.projects.util.BobTheme.SAGE + "Поиск проекта",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Найти проект по названию, ID или автору",
                        me.minecavern.projects.util.BobTheme.SAND + "Также: /bob search <название>"), "PROMPT_SEARCH", "", ""));
        inv.setItem(50, makeButton(new ItemStack(Material.COMPASS), me.minecavern.projects.util.BobTheme.SAND + "HUD при входе в зону (Вкл/Выкл)",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Полоса прогресса при входе в зону стройки"), "TOGGLE_HUD", "", ""));
        inv.setItem(53, makeButton(new ItemStack(Material.WRITABLE_BOOK), me.minecavern.projects.util.BobTheme.EMERALD + "Мои проекты",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Показать все проекты, где вы участвуете",
                        me.minecavern.projects.util.BobTheme.SAND + "Также: /bob list <ник игрока>"), "OPEN_PLAYER_LIST", player.getName(), "0"));

        player.openInventory(inv);
    }

    public void promptProjectSearch(Player player) {
        player.closeInventory();
        pendingChatEdits.put(player.getUniqueId(), new PendingEdit("", "SEARCH_PROJECT", System.currentTimeMillis() + 60_000L));
        player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAGE + "Введите название проекта для поиска в чат (или «отмена»):");
        sendBobInHintOnce(player);
    }

    public void openSearchProjectsMenu(Player player, String rawQuery, int page) {
        String query = rawQuery == null ? "" : rawQuery.trim();
        String qLow = query.toLowerCase(Locale.ROOT);

        List<BuildProject> matched = new ArrayList<>();
        for (BuildProject proj : plugin.getProjectManager().getProjects()) {
            String dName = ChatColor.stripColor(proj.getDisplayName()).toLowerCase(Locale.ROOT);
            String id = proj.getId().toLowerCase(Locale.ROOT);
            String owner = proj.getOwnerName().toLowerCase(Locale.ROOT);
            String purpose = proj.getPurpose().toLowerCase(Locale.ROOT);
            String desc = proj.getDescription() != null ? proj.getDescription().toLowerCase(Locale.ROOT) : "";
            if (qLow.isEmpty() || dName.contains(qLow) || id.contains(qLow) || owner.contains(qLow) || purpose.contains(qLow) || desc.contains(qLow)) {
                matched.add(proj);
            }
        }

        matched.sort((a, b) -> {
            String an = ChatColor.stripColor(a.getDisplayName()).toLowerCase(Locale.ROOT);
            String bn = ChatColor.stripColor(b.getDisplayName()).toLowerCase(Locale.ROOT);
            int aExact = (an.equals(qLow) || a.getId().equalsIgnoreCase(qLow)) ? 0 : (an.startsWith(qLow) ? 1 : 2);
            int bExact = (bn.equals(qLow) || b.getId().equalsIgnoreCase(qLow)) ? 0 : (bn.startsWith(qLow) ? 1 : 2);
            if (aExact != bExact) return Integer.compare(aExact, bExact);
            return Integer.compare(a.getState().ordinal(), b.getState().ordinal());
        });

        int perPage = 45;
        int totalPages = Math.max(1, (int) Math.ceil(matched.size() / (double) perPage));
        int safePage = Math.max(0, Math.min(page, totalPages - 1));
        String shortQ = query.length() > 18 ? query.substring(0, 18) + "…" : query;
        String title = me.minecavern.projects.util.BobTheme.MOSS + "Поиск: " + me.minecavern.projects.util.BobTheme.IVORY + (shortQ.isEmpty() ? "Все" : shortQ)
                + (totalPages > 1 ? me.minecavern.projects.util.BobTheme.SLATE + " (" + (safePage + 1) + "/" + totalPages + ")" : "");

        Inventory inv = Bukkit.createInventory(new GuiHolder("SEARCH", query, safePage), 54, title);
        fillBorderRow(inv, 45, 53);

        if (matched.isEmpty()) {
            inv.setItem(22, makeButton(new ItemStack(Material.BARRIER), me.minecavern.projects.util.BobTheme.CORAL + "Проекты не найдены",
                    List.of(me.minecavern.projects.util.BobTheme.SLATE + "По запросу «" + me.minecavern.projects.util.BobTheme.IVORY + query + me.minecavern.projects.util.BobTheme.SLATE + "» ничего нет.",
                            "",
                            me.minecavern.projects.util.BobTheme.SAND + "Нажмите на подзорную трубу ниже для нового поиска."),
                    "NONE", "", ""));
        } else {
            int start = safePage * perPage;
            int end = Math.min(matched.size(), start + perPage);
            int slot = 0;
            for (int i = start; i < end; i++) {
                BuildProject proj = matched.get(i);
                inv.setItem(slot++, buildProjectCardItem(proj, null, null));
            }
        }

        inv.setItem(45, makeButton(new ItemStack(Material.ARROW), me.minecavern.projects.util.BobTheme.SAND + "← Главное меню",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Вернуться ко всем проектам"), "OPEN_MAIN", "", ""));
        if (safePage > 0) {
            inv.setItem(48, makeButton(new ItemStack(Material.PAPER), me.minecavern.projects.util.BobTheme.SAGE + "← Предыдущая страница",
                    List.of(me.minecavern.projects.util.BobTheme.SLATE + "Страница " + safePage + " из " + totalPages),
                    "SEARCH_PAGE", query, String.valueOf(safePage - 1)));
        }
        inv.setItem(49, makeButton(new ItemStack(Material.SPYGLASS), me.minecavern.projects.util.BobTheme.SAGE + "Новый поиск",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Найдено проектов: " + me.minecavern.projects.util.BobTheme.IVORY + matched.size(),
                        me.minecavern.projects.util.BobTheme.SAND + "ЛКМ — ввести новый запрос"),
                "PROMPT_SEARCH", "", ""));
        if (safePage + 1 < totalPages) {
            inv.setItem(50, makeButton(new ItemStack(Material.PAPER), me.minecavern.projects.util.BobTheme.SAGE + "Следующая страница →",
                    List.of(me.minecavern.projects.util.BobTheme.SLATE + "Страница " + (safePage + 2) + " из " + totalPages),
                    "SEARCH_PAGE", query, String.valueOf(safePage + 1)));
        }
        player.openInventory(inv);
    }

    public void openPlayerProjectsMenu(Player viewer, String targetName, int page) {
        String cleanTarget = (targetName == null || targetName.isBlank()) ? viewer.getName() : targetName.trim();
        Player onlineTarget = Bukkit.getPlayerExact(cleanTarget);
        UUID targetUuid = onlineTarget != null ? onlineTarget.getUniqueId() : null;
        String displayTarget = onlineTarget != null ? onlineTarget.getName() : cleanTarget;

        List<BuildProject> matched = new ArrayList<>();
        int ownedCount = 0;
        int activeCount = 0;
        int completedCount = 0;

        for (BuildProject proj : plugin.getProjectManager().getProjects()) {
            ProjectRole role = proj.getRole(targetUuid, displayTarget);
            if (role != null) {
                matched.add(proj);
                if (role == ProjectRole.OWNER) ownedCount++;
                if (proj.getState() == ProjectState.ACTIVE) activeCount++;
                else if (proj.getState() == ProjectState.COMPLETED) completedCount++;
            }
        }

        matched.sort((a, b) -> {
            ProjectRole ra = a.getRole(targetUuid, displayTarget);
            ProjectRole rb = b.getRole(targetUuid, displayTarget);
            int wa = ra != null ? ra.ordinal() : 99;
            int wb = rb != null ? rb.ordinal() : 99;
            if (wa != wb) return Integer.compare(wa, wb);
            return Integer.compare(a.getState().ordinal(), b.getState().ordinal());
        });

        int perPage = 45;
        int totalPages = Math.max(1, (int) Math.ceil(matched.size() / (double) perPage));
        int safePage = Math.max(0, Math.min(page, totalPages - 1));
        String shortName = displayTarget.length() > 18 ? displayTarget.substring(0, 18) + "…" : displayTarget;
        String title = ChatColor.DARK_GREEN + "Проекты: " + me.minecavern.projects.util.BobTheme.IVORY + shortName
                + (totalPages > 1 ? me.minecavern.projects.util.BobTheme.SLATE + " (" + (safePage + 1) + "/" + totalPages + ")" : "");

        Inventory inv = Bukkit.createInventory(new GuiHolder("PLAYER_PROJECTS", displayTarget, safePage), 54, title);
        fillBorderRow(inv, 45, 53);

        if (matched.isEmpty()) {
            inv.setItem(22, makeButton(new ItemStack(Material.BARRIER), me.minecavern.projects.util.BobTheme.CORAL + "Проектов не найдено",
                    List.of(me.minecavern.projects.util.BobTheme.SLATE + "Игрок " + me.minecavern.projects.util.BobTheme.IVORY + displayTarget + me.minecavern.projects.util.BobTheme.SLATE + " не участвует",
                            me.minecavern.projects.util.BobTheme.SLATE + "ни в одном строительном проекте."),
                    "NONE", "", ""));
        } else {
            int start = safePage * perPage;
            int end = Math.min(matched.size(), start + perPage);
            int slot = 0;
            for (int i = start; i < end; i++) {
                BuildProject proj = matched.get(i);
                inv.setItem(slot++, buildProjectCardItem(proj, targetUuid, displayTarget));
            }
        }

        inv.setItem(45, makeButton(new ItemStack(Material.ARROW), me.minecavern.projects.util.BobTheme.SAND + "← Главное меню",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Вернуться ко всем проектам сервера"), "OPEN_MAIN", "", ""));
        if (safePage > 0) {
            inv.setItem(48, makeButton(new ItemStack(Material.PAPER), me.minecavern.projects.util.BobTheme.SAGE + "← Предыдущая страница",
                    List.of(me.minecavern.projects.util.BobTheme.SLATE + "Страница " + safePage + " из " + totalPages),
                    "PLAYER_LIST_PAGE", displayTarget, String.valueOf(safePage - 1)));
        }
        inv.setItem(49, makeButton(new ItemStack(Material.BOOK), me.minecavern.projects.util.BobTheme.COPPER + "Статистика: " + me.minecavern.projects.util.BobTheme.IVORY + displayTarget,
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Всего проектов: " + me.minecavern.projects.util.BobTheme.IVORY + matched.size(),
                        me.minecavern.projects.util.BobTheme.COPPER + "Главный строитель в: " + me.minecavern.projects.util.BobTheme.IVORY + ownedCount,
                        me.minecavern.projects.util.BobTheme.EMERALD + "Активных: " + me.minecavern.projects.util.BobTheme.IVORY + activeCount
                                + me.minecavern.projects.util.BobTheme.SLATE + " | Завершённых: " + me.minecavern.projects.util.BobTheme.IVORY + completedCount),
                "NONE", "", ""));
        if (safePage + 1 < totalPages) {
            inv.setItem(50, makeButton(new ItemStack(Material.PAPER), me.minecavern.projects.util.BobTheme.SAGE + "Следующая страница →",
                    List.of(me.minecavern.projects.util.BobTheme.SLATE + "Страница " + (safePage + 2) + " из " + totalPages),
                    "PLAYER_LIST_PAGE", displayTarget, String.valueOf(safePage + 1)));
        }
        viewer.openInventory(inv);
    }

    private ItemStack buildProjectCardItem(BuildProject project, UUID highlightUuid, String highlightPlayer) {
        Material icon = switch (project.getState()) {
            case ACTIVE -> Material.SCAFFOLDING;
            case PAUSED -> Material.CLOCK;
            case COMPLETED -> Material.EMERALD_BLOCK;
        };
        String stateStr = switch (project.getState()) {
            case ACTIVE -> me.minecavern.projects.util.BobTheme.EMERALD + "Активен";
            case PAUSED -> me.minecavern.projects.util.BobTheme.SAND + "На паузе";
            case COMPLETED -> me.minecavern.projects.util.BobTheme.SAGE + "Завершён";
        };
        BoundingBox3D b = project.getBuildRegion();
        List<String> lore = new ArrayList<>();
        lore.add(me.minecavern.projects.util.BobTheme.CHARCOAL + "ID: " + project.getId() + me.minecavern.projects.util.BobTheme.SLATE + " | " + stateStr);
        if (highlightPlayer != null) {
            ProjectRole r = project.getRole(highlightUuid, highlightPlayer);
            if (r != null) {
                lore.add(me.minecavern.projects.util.BobTheme.ROSE + "Роль: " + r.getDisplay());
            }
            BuilderStat bs = project.getBuilderStats().get(highlightPlayer.toLowerCase(Locale.ROOT));
            if (bs != null && bs.getNetPlaced() > 0) {
                lore.add(me.minecavern.projects.util.BobTheme.EMERALD + "Вклад игрока: " + me.minecavern.projects.util.BobTheme.IVORY + bs.getNetPlaced() + " блоков");
            }
        }
        String guildBadge = (project.getLinkedSettlement() != null && !project.getLinkedSettlement().isBlank())
                ? me.minecavern.projects.util.BobTheme.MOSS + " [" + me.minecavern.projects.service.TownGuildHook.stripProviderPrefix(project.getLinkedSettlement()) + "]"
                : "";
        lore.add(me.minecavern.projects.util.BobTheme.SLATE + project.getDescription());
        lore.add("");
        lore.add(me.minecavern.projects.util.BobTheme.SLATE + "▪ Главный строитель: " + me.minecavern.projects.util.BobTheme.IVORY + project.getOwnerName() + guildBadge);
        lore.add(me.minecavern.projects.util.BobTheme.SLATE + "▪ Прогресс: " + formatGuiProgressBar(project.getOverallPercent()));
        lore.add(me.minecavern.projects.util.BobTheme.SLATE + "▪ Участников: " + me.minecavern.projects.util.BobTheme.SAGE + project.getAcceptedMemberCount()
                + me.minecavern.projects.util.BobTheme.CHARCOAL + " • " + me.minecavern.projects.util.BobTheme.SLATE + "Координаты: " + me.minecavern.projects.util.BobTheme.IVORY + b.getCenterX() + ", " + b.getCenterY() + ", " + b.getCenterZ());
        lore.add("");
        lore.add(me.minecavern.projects.util.BobTheme.SAND + "▸ ЛКМ — открыть стройку");
        return makeButton(new ItemStack(icon), me.minecavern.projects.util.BobTheme.COPPER + project.getDisplayName(), lore, "OPEN_PROJECT", project.getId(), "0");
    }

    public void openGuildProjectsMenu(Player viewer, String guildName, int page) {
        String cleanGuild = me.minecavern.projects.service.TownGuildHook.stripProviderPrefix(guildName);
        List<BuildProject> matched = new ArrayList<>();
        int activeCount = 0;
        int completedCount = 0;
        long totalBlocks = 0;

        for (BuildProject proj : plugin.getProjectManager().getProjects()) {
            if (me.minecavern.projects.service.TownGuildHook.matchesSettlement(cleanGuild, proj.getLinkedSettlement())) {
                matched.add(proj);
                if (proj.getState() == ProjectState.ACTIVE) activeCount++;
                else if (proj.getState() == ProjectState.COMPLETED) completedCount++;
                totalBlocks += proj.getTotalNetPlacedByBuilders();
            }
        }
        matched.sort(Comparator.comparingInt(p -> p.getState().ordinal()));

        int perPage = 45;
        int totalPages = Math.max(1, (int) Math.ceil(matched.size() / (double) perPage));
        int safePage = Math.max(0, Math.min(page, totalPages - 1));
        String shortG = cleanGuild.length() > 18 ? cleanGuild.substring(0, 18) + "…" : cleanGuild;
        Inventory inv = Bukkit.createInventory(new GuiHolder("GUILD_PROJECTS", cleanGuild, safePage), 54,
                me.minecavern.projects.util.BobTheme.MOSS + "Гильдия: " + me.minecavern.projects.util.BobTheme.IVORY + shortG
                        + (totalPages > 1 ? me.minecavern.projects.util.BobTheme.SLATE + " (" + (safePage + 1) + "/" + totalPages + ")" : ""));
        fillBorderRow(inv, 45, 53);

        if (matched.isEmpty()) {
            inv.setItem(22, makeButton(new ItemStack(Material.BARRIER), me.minecavern.projects.util.BobTheme.CORAL + "У гильдии пока нет проектов",
                    List.of(me.minecavern.projects.util.BobTheme.SLATE + "Привяжите существующую стройку через",
                            me.minecavern.projects.util.BobTheme.SAND + "/bob guild link <id>" + me.minecavern.projects.util.BobTheme.SLATE + " или создайте новую."),
                    "NONE", "", ""));
        } else {
            int start = safePage * perPage;
            int end = Math.min(matched.size(), start + perPage);
            int slot = 0;
            for (int i = start; i < end; i++) {
                inv.setItem(slot++, buildProjectCardItem(matched.get(i), null, null));
            }
        }

        inv.setItem(45, makeButton(new ItemStack(Material.ARROW), me.minecavern.projects.util.BobTheme.SAND + "← Главное меню", List.of(), "OPEN_MAIN", "", ""));
        if (safePage > 0) {
            inv.setItem(48, makeButton(new ItemStack(Material.PAPER), me.minecavern.projects.util.BobTheme.SAGE + "← Пред. страница", List.of(),
                    "OPEN_GUILD_PROJECTS", cleanGuild, String.valueOf(safePage - 1)));
        }
        inv.setItem(49, makeButton(new ItemStack(Material.SHIELD), me.minecavern.projects.util.BobTheme.SAGE + "Гильдия: " + me.minecavern.projects.util.BobTheme.IVORY + cleanGuild,
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Всего проектов: " + me.minecavern.projects.util.BobTheme.IVORY + matched.size(),
                        me.minecavern.projects.util.BobTheme.EMERALD + "Активных: " + me.minecavern.projects.util.BobTheme.IVORY + activeCount
                                + me.minecavern.projects.util.BobTheme.SLATE + " | Завершённых: " + me.minecavern.projects.util.BobTheme.IVORY + completedCount,
                        me.minecavern.projects.util.BobTheme.SAND + "Поставлено блоков: " + me.minecavern.projects.util.BobTheme.IVORY + totalBlocks),
                "NONE", "", ""));
        if (safePage + 1 < totalPages) {
            inv.setItem(50, makeButton(new ItemStack(Material.PAPER), me.minecavern.projects.util.BobTheme.SAGE + "След. страница →", List.of(),
                    "OPEN_GUILD_PROJECTS", cleanGuild, String.valueOf(safePage + 1)));
        }
        inv.setItem(53, makeButton(new ItemStack(Material.GOLDEN_APPLE), me.minecavern.projects.util.BobTheme.COPPER + "Рейтинг гильдий", List.of(), "OPEN_GUILD_TOP", "", ""));
        viewer.openInventory(inv);
    }

    public void openGuildLeaderboardMenu(Player viewer) {
        record GuildScore(String name, int active, int completed, long blocks, double funded) {
            long score() { return completed * 5000L + blocks + Math.round(funded * 10.0); }
        }
        Map<String, List<BuildProject>> grouped = new LinkedHashMap<>();
        for (BuildProject p : plugin.getProjectManager().getProjects()) {
            String g = me.minecavern.projects.service.TownGuildHook.stripProviderPrefix(p.getLinkedSettlement());
            if (g.isEmpty() || g.equalsIgnoreCase("Общий")) continue;
            grouped.computeIfAbsent(g, k -> new ArrayList<>()).add(p);
        }
        List<GuildScore> top = new ArrayList<>();
        for (var entry : grouped.entrySet()) {
            int act = 0, comp = 0;
            long bl = 0;
            double fund = 0;
            for (BuildProject p : entry.getValue()) {
                if (p.getState() == ProjectState.ACTIVE) act++;
                else if (p.getState() == ProjectState.COMPLETED) comp++;
                bl += p.getTotalNetPlacedByBuilders();
                fund += p.getRewardPool();
            }
            top.add(new GuildScore(entry.getKey(), act, comp, bl, fund));
        }
        top.sort(Comparator.comparingLong(GuildScore::score).reversed());

        Inventory inv = Bukkit.createInventory(new GuiHolder("GUILD_TOP", null, 0), 54,
                me.minecavern.projects.util.BobTheme.COPPER + "Рейтинг строительных гильдий");
        fillBorderRow(inv, 45, 53);

        if (top.isEmpty()) {
            inv.setItem(22, makeButton(new ItemStack(Material.BARRIER), me.minecavern.projects.util.BobTheme.SLATE + "Пока нет проектов, привязанных к гильдиям",
                    List.of(me.minecavern.projects.util.BobTheme.SLATE + "Привяжите стройку через /bob guild link <id>"), "NONE", "", ""));
        } else {
            int slot = 0;
            for (int i = 0; i < Math.min(top.size(), 45); i++) {
                GuildScore gs = top.get(i);
                Material mat = i == 0 ? Material.GOLD_BLOCK : (i == 1 ? Material.IRON_BLOCK : (i == 2 ? Material.COPPER_BLOCK : Material.SHIELD));
                inv.setItem(slot++, makeButton(new ItemStack(mat),
                        me.minecavern.projects.util.BobTheme.COPPER + "#" + (i + 1) + " " + me.minecavern.projects.util.BobTheme.IVORY + gs.name(),
                        List.of(me.minecavern.projects.util.BobTheme.SAND + "Очки гильдии: " + me.minecavern.projects.util.BobTheme.IVORY + gs.score(),
                                me.minecavern.projects.util.BobTheme.EMERALD + "Завершено строек: " + me.minecavern.projects.util.BobTheme.IVORY + gs.completed()
                                        + me.minecavern.projects.util.BobTheme.SLATE + " | Активных: " + me.minecavern.projects.util.BobTheme.IVORY + gs.active(),
                                me.minecavern.projects.util.BobTheme.SAGE + "Поставлено блоков: " + me.minecavern.projects.util.BobTheme.IVORY + gs.blocks(),
                                me.minecavern.projects.util.BobTheme.COPPER + "Фонд строек: " + me.minecavern.projects.util.BobTheme.IVORY + (int) gs.funded() + " " + plugin.getCurrencyName(),
                                "",
                                me.minecavern.projects.util.BobTheme.SAND + "ЛКМ — открыть проекты этой гильдии"),
                        "OPEN_GUILD_PROJECTS", gs.name(), "0"));
            }
        }
        inv.setItem(45, makeButton(new ItemStack(Material.ARROW), me.minecavern.projects.util.BobTheme.SAND + "← Главное меню", List.of(), "OPEN_MAIN", "", ""));
        viewer.openInventory(inv);
    }

    public void openGuildManageMenu(Player player, BuildProject project) {
        if (!project.canManage(player)) return;
        Inventory inv = Bukkit.createInventory(new GuiHolder("MGR_GUILD", project.getId(), 0), 27,
                me.minecavern.projects.util.BobTheme.SAGE + "Гильдия: " + ChatColor.stripColor(project.getDisplayName()));
        fillBorderRow(inv, 0, 8);
        fillBorderRow(inv, 18, 26);

        var myGuild = plugin.getTownGuildHook().getPlayerGuild(player);
        String linked = (project.getLinkedSettlement() != null && !project.getLinkedSettlement().isBlank()) ? me.minecavern.projects.service.TownGuildHook.stripProviderPrefix(project.getLinkedSettlement()) : "Не привязан (Общий)";

        inv.setItem(10, makeButton(new ItemStack(Material.SHIELD), me.minecavern.projects.util.BobTheme.EMERALD + "Привязать к моей гильдии",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Текущая привязка: " + me.minecavern.projects.util.BobTheme.IVORY + linked,
                        myGuild != null
                                ? me.minecavern.projects.util.BobTheme.SAGE + "Ваша гильдия: " + me.minecavern.projects.util.BobTheme.IVORY + myGuild.name()
                                : me.minecavern.projects.util.BobTheme.CORAL + "Вы сейчас не состоите в гильдии"),
                "MGR_GUILD_LINK_MINE", project.getId(), ""));

        inv.setItem(11, makeButton(new ItemStack(Material.NAME_TAG), me.minecavern.projects.util.BobTheme.SAND + "Указать название вручную",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Ввести название города/гильдии в чат"),
                "MGR_EDIT_TOWN", project.getId(), ""));

        inv.setItem(12, makeButton(new ItemStack(project.isGuildOnly() ? Material.IRON_DOOR : Material.OAK_DOOR),
                project.isGuildOnly() ? me.minecavern.projects.util.BobTheme.COPPER + "Только для гильдии: ВКЛ" : me.minecavern.projects.util.BobTheme.EMERALD + "Только для гильдии: ВЫКЛ",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Если ВКЛ — вступать в стройку могут только",
                        me.minecavern.projects.util.BobTheme.SLATE + "участники привязанной гильдии.",
                        me.minecavern.projects.util.BobTheme.SAND + "ЛКМ — переключить"),
                "MGR_GUILD_TOGGLE_ONLY", project.getId(), ""));

        inv.setItem(14, makeButton(new ItemStack(Material.PLAYER_HEAD), me.minecavern.projects.util.BobTheme.SAGE + "Добавить всю гильдию в бригаду",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Автоматически добавит участников вашей гильдии",
                        me.minecavern.projects.util.BobTheme.SLATE + "в стройку (офицеры → Прораб, остальные → Строитель)"),
                "MGR_GUILD_INVITE_ALL", project.getId(), ""));

        inv.setItem(15, makeButton(new ItemStack(Material.BELL), me.minecavern.projects.util.BobTheme.COPPER + "Созвать гильдию на стройку!",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Отправит уведомление со звуком и координатами",
                        me.minecavern.projects.util.BobTheme.SLATE + "всем онлайн-участникам привязанной гильдии"),
                "MGR_GUILD_CALL", project.getId(), ""));

        inv.setItem(16, makeButton(new ItemStack(Material.BARRIER), me.minecavern.projects.util.BobTheme.CORAL + "Отвязать от гильдии",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Сделает проект общим и отключит режим «Только для гильдии»"),
                "MGR_GUILD_UNLINK", project.getId(), ""));

        inv.setItem(22, makeButton(new ItemStack(Material.ARROW), me.minecavern.projects.util.BobTheme.SAND + "← Назад", List.of(), "OPEN_MGR_INFO", project.getId(), ""));
        player.openInventory(inv);
    }

    public void openProjectDetails(Player player, BuildProject project) {
        openProjectDetails(player, project, 0);
    }

    public void openProjectDetails(Player player, BuildProject project, int page) {
        int filterMode = sortFilterMode.getOrDefault(player.getUniqueId(), 0);
        List<MaterialProgress> items = project.getProgressCache().values().stream()
                .filter(mp -> filterMode != 1 || !mp.isComplete())
                .sorted((a, b) -> {
                    if (filterMode == 2) {
                        int pa = project.getMaterialPriority(a.getItemKey()).getMultiplier();
                        int pb = project.getMaterialPriority(b.getItemKey()).getMultiplier();
                        if (pa != pb) return Integer.compare(pb, pa);
                    }
                    return Integer.compare(b.getRemainingToGather(), a.getRemainingToGather());
                })
                .toList();

        int perPage = 36;
        int maxPage = Math.max(0, (items.size() - 1) / perPage);
        int safePage = Math.max(0, Math.min(page, maxPage));

        Inventory inv = Bukkit.createInventory(new GuiHolder("DETAIL", project.getId(), safePage), 54,
                ChatColor.DARK_GREEN + ChatColor.stripColor(project.getDisplayName()) + me.minecavern.projects.util.BobTheme.SLATE + " (" + (safePage + 1) + "/" + (maxPage + 1) + ")");

        int start = safePage * perPage;
        for (int i = 0; i < perPage && (start + i) < items.size(); i++) {
            MaterialProgress mp = items.get(start + i);
            String color = mp.isComplete() ? me.minecavern.projects.util.BobTheme.EMERALD.toString() : me.minecavern.projects.util.BobTheme.SAND.toString();
            Set<String> claimers = project.getMaterialClaimers().get(mp.getItemKey());
            boolean claimedByMe = project.isClaimedBy(mp.getItemKey(), player.getName());

            List<String> lore = new ArrayList<>();
            lore.add(me.minecavern.projects.util.BobTheme.SLATE + "────────────────────");
            lore.add(me.minecavern.projects.util.BobTheme.SAGE + "В сундуках склада: " + me.minecavern.projects.util.BobTheme.IVORY + mp.getInStorage());
            lore.add(me.minecavern.projects.util.BobTheme.EMERALD + "Уже поставлено в зоне: " + me.minecavern.projects.util.BobTheme.IVORY + mp.getPlacedInZone());
            lore.add(me.minecavern.projects.util.BobTheme.SAND + "Итого учтено: " + me.minecavern.projects.util.BobTheme.IVORY + mp.getEffectiveTotal() + " / " + mp.getRequired());
            lore.add(me.minecavern.projects.util.BobTheme.CORAL + "Осталось добыть: " + me.minecavern.projects.util.BobTheme.IVORY + mp.getRemainingToGather());
            MaterialPriority prio = project.getMaterialPriority(mp.getItemKey());
            lore.add(me.minecavern.projects.util.BobTheme.SLATE + "Готовность: " + color + String.format(Locale.US, "%.1f%%", mp.getPercent()));
            lore.add(me.minecavern.projects.util.BobTheme.SAND + "Приоритет квеста: " + prio.getDisplay());
            if (claimers != null && !claimers.isEmpty() && !mp.isComplete()) {
                lore.add(me.minecavern.projects.util.BobTheme.ROSE + "Сейчас добывают: " + me.minecavern.projects.util.BobTheme.IVORY + String.join(", ", claimers));
            }
            lore.add(me.minecavern.projects.util.BobTheme.SLATE + "────────────────────");
            if (!mp.isComplete()) {
                lore.add(claimedByMe ? me.minecavern.projects.util.BobTheme.CORAL + "ЛКМ — ОТМЕНИТЬ (снять себя с добычи)" : me.minecavern.projects.util.BobTheme.COPPER + "ЛКМ — взяться за добычу (увидят все!)");
                if (project.canManage(player)) lore.add(me.minecavern.projects.util.BobTheme.SAGE + "ПКМ — сменить приоритет (×1 / ×2 / ×3)");
            } else {
                lore.add(me.minecavern.projects.util.BobTheme.EMERALD + "✔ Ресурс полностью собран!");
            }

            ItemStack icon = plugin.getCustomItemService().buildDisplayIcon(
                    mp.getItemKey(), project.getCustomIcons().get(mp.getItemKey()));
            String label = plugin.getCustomItemService().prettyName(mp.getItemKey());
            inv.setItem(i, makeButton(icon, color + label, lore, mp.isComplete() ? "NONE" : "CLAIM_MATERIAL", project.getId(), mp.getItemKey()));
        }

        // Строка 4 (слоты 36-44): Пагинация, Фильтр, Заметки прораба, Подписка, Навигатор
        fillBorderRow(inv, 36, 44);
        if (safePage > 0) {
            inv.setItem(36, makeButton(new ItemStack(Material.SPECTRAL_ARROW), me.minecavern.projects.util.BobTheme.SAND + "◀ Предыдущая страница",
                    List.of(), "OPEN_PROJECT", project.getId(), String.valueOf(safePage - 1)));
        }
        int gathererTasks = project.getMaterialClaimers().values().stream().mapToInt(Set::size).sum();
        inv.setItem(37, makeButton(new ItemStack(Material.BOOKSHELF), me.minecavern.projects.util.BobTheme.ROSE + "Кто что добывает (" + gathererTasks + ")",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Список всех игроков, взявшихся за ресурсы", me.minecavern.projects.util.BobTheme.SAND + "ЛКМ — открыть список и снять свою задачу"),
                "OPEN_GATHERERS", project.getId(), ""));
        List<String> hopperLore = List.of(
                (filterMode == 0 ? me.minecavern.projects.util.BobTheme.IVORY + "" + ChatColor.BOLD + "▶ Все материалы (по остатку)" : me.minecavern.projects.util.BobTheme.CHARCOAL + "  Все материалы (по остатку)"),
                (filterMode == 1 ? me.minecavern.projects.util.BobTheme.IVORY + "" + ChatColor.BOLD + "▶ Только недостающие" : me.minecavern.projects.util.BobTheme.CHARCOAL + "  Только недостающие"),
                (filterMode == 2 ? me.minecavern.projects.util.BobTheme.IVORY + "" + ChatColor.BOLD + "▶ По приоритету (СРОЧНЫЙ → Обычный)" : me.minecavern.projects.util.BobTheme.CHARCOAL + "  По приоритету (СРОЧНЫЙ → Обычный)"),
                "",
                me.minecavern.projects.util.BobTheme.SAND + "ЛКМ — переключить режим"
        );
        inv.setItem(38, makeButton(new ItemStack(Material.HOPPER), me.minecavern.projects.util.BobTheme.SAGE + "Сортировка и фильтр",
                hopperLore, "TOGGLE_FILTER", project.getId(), "0"));

        // Кнопка вступления / подачи заявки прямо в открытом проекте (можно смотреть проект не вступая!)
        if (!project.isMember(player)) {
            boolean requested = project.getPendingJoinRequests().stream().anyMatch(n -> n.equalsIgnoreCase(player.getName()));
            String joinTitle = project.isClosed()
                    ? (requested ? me.minecavern.projects.util.BobTheme.SAND + "Заявка отправлена (ожидает)" : me.minecavern.projects.util.BobTheme.COPPER + "Подать заявку на вступление")
                    : me.minecavern.projects.util.BobTheme.EMERALD + "Вступить в стройку (1 клик)";
            List<String> joinLore = project.isClosed()
                    ? List.of(me.minecavern.projects.util.BobTheme.SLATE + "Проект закрытый — заявку одобрит Главный строитель", me.minecavern.projects.util.BobTheme.SLATE + "При принятии вы автоматически подпишитесь на уведомления")
                    : List.of(me.minecavern.projects.util.BobTheme.SLATE + "Проект открытый — вы сразу станете участником", me.minecavern.projects.util.BobTheme.SLATE + "Участники по умолчанию подписаны (можно отписаться)");
            inv.setItem(43, makeButton(new ItemStack(project.isClosed() ? Material.IRON_DOOR : Material.OAK_DOOR),
                    joinTitle, joinLore, "JOIN_PROJECT", project.getId(), String.valueOf(safePage)));
        }

        List<String> noteLore = new ArrayList<>();
        if (project.getForemanNotes().isEmpty()) {
            noteLore.add(me.minecavern.projects.util.BobTheme.SLATE + "Прораб ещё не оставлял заметок.");
        } else {
            for (String n : project.getForemanNotes()) {
                noteLore.add(me.minecavern.projects.util.BobTheme.IVORY + "• " + n);
            }
        }
        inv.setItem(40, makeButton(new ItemStack(Material.LECTERN), me.minecavern.projects.util.BobTheme.COPPER + "Заметки прораба (" + project.getForemanNotes().size() + ")",
                noteLore, "NONE", "", ""));

        boolean sub = project.getSubscribers().contains(player.getUniqueId());
        inv.setItem(41, makeButton(new ItemStack(sub ? Material.BELL : Material.GRAY_DYE),
                sub ? me.minecavern.projects.util.BobTheme.EMERALD + "Подписка на стройку: ВКЛ" : me.minecavern.projects.util.BobTheme.SLATE + "Подписаться на стройку",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Уведомления о сборе и смене слоёв"), "TOGGLE_SUB", project.getId(), String.valueOf(safePage)));

        inv.setItem(39, makeButton(new ItemStack(Material.CHEST_MINECART), me.minecavern.projects.util.BobTheme.COPPER + "Биржа поставок (" + project.getSupplyOrders().values().stream().filter(o -> !o.isCompleted()).count() + ")",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Заказы прораба с оплатой из фонда (" + (int) project.getRewardPool() + " опалов)"),
                "OPEN_SUPPLY", project.getId(), ""));
        inv.setItem(42, makeButton(new ItemStack(Material.COMPASS), me.minecavern.projects.util.BobTheme.SAGE + "Навигатор до стройки",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Покажет расстояние, направление и координаты"), "NAVIGATE_PROJECT", project.getId(), ""));

        if (safePage < maxPage) {
            inv.setItem(44, makeButton(new ItemStack(Material.SPECTRAL_ARROW), me.minecavern.projects.util.BobTheme.SAND + "Следующая страница ▶",
                    List.of(), "OPEN_PROJECT", project.getId(), String.valueOf(safePage + 1)));
        }

        // Строка 5 (слоты 45-53): Главные действия
        inv.setItem(45, makeButton(new ItemStack(Material.ARROW), me.minecavern.projects.util.BobTheme.SAND + "← Назад к списку", List.of(), "OPEN_MAIN", "", ""));
        inv.setItem(46, makeButton(new ItemStack(Material.EMERALD), me.minecavern.projects.util.BobTheme.EMERALD + "Лидерборд квестов (" + project.getOwnerName() + ")",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Топ игроков по очкам импакта именно", me.minecavern.projects.util.BobTheme.SLATE + "этому главному строителю (материалы + спринты)"),
                "OPEN_OWNER_QTOP", project.getOwnerName(), project.getId()));
        boolean canEditPrizes = project.canManage(player);
        inv.setItem(48, makeButton(new ItemStack(Material.SHULKER_BOX), me.minecavern.projects.util.BobTheme.COPPER + "Призы проекта (" + project.getTotalPrizeItemsCount() + ")",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Призовые пулы: Overall, Квесты и Импакт",
                        canEditPrizes ? me.minecavern.projects.util.BobTheme.EMERALD + "ЛКМ — открыть и настроить награды (1-3 места)" : me.minecavern.projects.util.BobTheme.SAND + "ЛКМ — посмотреть награды за 1-3 места"),
                "OPEN_PRIZE_HUB", project.getId(), canEditPrizes ? "EDIT" : "VIEW"));
        inv.setItem(47, makeButton(new ItemStack(Material.GOLDEN_PICKAXE), me.minecavern.projects.util.BobTheme.COPPER + "Топ-30 строителей зоны",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Рейтинг игроков по поставленным блокам"), "OPEN_TOP30", project.getId(), ""));

        boolean outlineOn = plugin.getParticleCuboidService().isEnabledFor(player, project.getId());
        inv.setItem(49, makeButton(new ItemStack(outlineOn ? Material.GLOWSTONE_DUST : Material.SPYGLASS),
                outlineOn ? me.minecavern.projects.util.BobTheme.EMERALD + "3D-параллелепипед: ВКЛ" : me.minecavern.projects.util.BobTheme.SAGE + "3D-параллелепипед: ВЫКЛ",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Постоянный 3D-контур со всеми 12 рёбрами", me.minecavern.projects.util.BobTheme.SAND + "ЛКМ — вкл/выкл"),
                "SHOW_OUTLINE", project.getId(), String.valueOf(safePage)));

        inv.setItem(50, makeButton(new ItemStack(Material.PAPER), me.minecavern.projects.util.BobTheme.ROSE + "Схема Litematica",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "ЛКМ — синхронизировать схему с сервера",
                        me.minecavern.projects.util.BobTheme.SLATE + "С клиента: кнопка 'Загрузить лайтматику' в чате"),
                "SYNC_LITEMATICA", project.getId(), ""));

        inv.setItem(51, makeButton(new ItemStack(Material.SPYGLASS), me.minecavern.projects.util.BobTheme.SAGE + "Найти пропуски (/bob missing)",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Подсветит до 10 забытых блоков на слое",
                        me.minecavern.projects.util.BobTheme.SLATE + "Открывается при 98% готовности слоя"),
                "FIND_MISSING", project.getId(), ""));
        if (project.canManage(player)) {
            inv.setItem(52, makeButton(new ItemStack(Material.WRITABLE_BOOK), me.minecavern.projects.util.BobTheme.COPPER + "Панель Главного строителя",
                    List.of(me.minecavern.projects.util.BobTheme.SLATE + "Заметки, созыв игроков, границы, описание, удаление"), "OPEN_MANAGE", project.getId(), ""));
        }
        inv.setItem(53, makeButton(new ItemStack(Material.SUNFLOWER), me.minecavern.projects.util.BobTheme.EMERALD + "Обновить подсчёт",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Пересканировать сундуки и блоки сейчас"), "REFRESH_PROJECT", project.getId(), String.valueOf(safePage)));

        player.openInventory(inv);
    }

    public void openZoneManager(Player player, BuildProject project) {
        if (!project.canManage(player)) {
            player.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Управлять этой зоной может только главный строитель, прораб или админ.");
            return;
        }
        if (project.isAdmin(player) && (project.getOwnerUuid() == null || !project.getOwnerUuid().equals(player.getUniqueId()))) {
            player.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "[Админ-режим] " + me.minecavern.projects.util.BobTheme.SAND + "Вы открыли управление ЧУЖИМ проектом «"
                    + project.getDisplayName() + "» (Главный строитель: " + me.minecavern.projects.util.BobTheme.IVORY + project.getOwnerName()
                    + me.minecavern.projects.util.BobTheme.SAND + "). Будьте осторожны, чтобы случайно ничего не изменить!");
            plugin.getLogger().info("[AdminAudit] " + player.getName() + " opened Zone Manager for project '"
                    + project.getId() + "' owned by " + project.getOwnerName());
        }
        Inventory inv = Bukkit.createInventory(new GuiHolder("MANAGE", project.getId(), 0), 27,
                me.minecavern.projects.util.BobTheme.COPPER + "Управление: " + ChatColor.stripColor(project.getDisplayName()));
        fillBorderRow(inv, 0, 8);
        fillBorderRow(inv, 18, 26);

        inv.setItem(10, makeButton(new ItemStack(Material.BOOK), me.minecavern.projects.util.BobTheme.SAGE + "О проекте и Заметки",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Название, описание, назначение,", me.minecavern.projects.util.BobTheme.SLATE + "город/гильдия и заметки прораба"),
                "OPEN_MGR_INFO", project.getId(), ""));
        inv.setItem(11, makeButton(new ItemStack(Material.PLAYER_HEAD), me.minecavern.projects.util.BobTheme.EMERALD + "Бригада и роли (" + project.getTeamRoles().size() + ")",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Назначение прорабов, снабженцев и строителей"), "OPEN_TEAM", project.getId(), ""));
        inv.setItem(12, makeButton(new ItemStack(Material.EMERALD), me.minecavern.projects.util.BobTheme.COPPER + "Фонд, Биржа и Спринты",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Фонд: " + me.minecavern.projects.util.BobTheme.IVORY + (int) project.getRewardPool() + " " + plugin.getCurrencyName(),
                        me.minecavern.projects.util.BobTheme.SLATE + "Пополнение эскроу, заявки поставок и спринты"),
                "OPEN_MGR_ECO", project.getId(), ""));
        inv.setItem(13, makeButton(new ItemStack(Material.FILLED_MAP), me.minecavern.projects.util.BobTheme.ROSE + "Схемы Litematica (" + project.getSchematicHistory().size() + ")",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "История версий, утверждение и откат"), "OPEN_SCHEM_HIST", project.getId(), ""));
        inv.setItem(14, makeButton(new ItemStack(Material.WOODEN_AXE), me.minecavern.projects.util.BobTheme.SAND + "Зона, Склад и Требования",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Границы зоны, склад, сдвиг,", me.minecavern.projects.util.BobTheme.SLATE + "голограмма, NPC-прораб и требования"),
                "OPEN_MGR_GEO", project.getId(), ""));
        inv.setItem(15, makeButton(new ItemStack(Material.BELL), me.minecavern.projects.util.BobTheme.COPPER + "Позвать всех на стройку!",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Серверный созыв со звуком (кд 10м)"), "MGR_CALL_BUILDERS", project.getId(), ""));

        boolean paused = project.getState() == ProjectState.PAUSED;
        inv.setItem(16, makeButton(new ItemStack(paused ? Material.LIME_DYE : Material.EMERALD_BLOCK),
                paused ? me.minecavern.projects.util.BobTheme.EMERALD + "Возобновить проект" : me.minecavern.projects.util.BobTheme.EMERALD + "Статус / Завершить / Удалить",
                List.of(me.minecavern.projects.util.BobTheme.SAND + "ЛКМ — Пауза/Возобновить", me.minecavern.projects.util.BobTheme.EMERALD + "Shift+ЛКМ — Завершить проект",
                        me.minecavern.projects.util.BobTheme.CORAL + "ПКМ — Удалить зону (возврат эскроу)"), "MGR_LIFECYCLE", project.getId(), ""));

        inv.setItem(20, makeButton(new ItemStack(Material.REDSTONE_TORCH), me.minecavern.projects.util.BobTheme.SAGE + "Умная стройка и Слои",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Anti-Misplace: " + me.minecavern.projects.util.BobTheme.IVORY + project.getAntiMisplaceMode().getDisplayName(),
                        me.minecavern.projects.util.BobTheme.SLATE + "Очередь слоёв: " + (project.isLayerQueueEnabled() ? me.minecavern.projects.util.BobTheme.EMERALD + "ВКЛ (" + (int) project.getLayerQueueThreshold() + "%)" : me.minecavern.projects.util.BobTheme.CORAL + "ВЫКЛ"),
                        me.minecavern.projects.util.BobTheme.SLATE + "Золотой блок: " + (project.isGoldenBlockEnabled() ? me.minecavern.projects.util.BobTheme.EMERALD + "ВКЛ" : me.minecavern.projects.util.BobTheme.CORAL + "ВЫКЛ"),
                        "", me.minecavern.projects.util.BobTheme.SAND + "ЛКМ — открыть диалог с ползунками"),
                "OPEN_SMART_DIALOG", project.getId(), ""));
        inv.setItem(22, makeButton(new ItemStack(Material.ARROW), me.minecavern.projects.util.BobTheme.SAND + "← Назад к проекту", List.of(), "OPEN_PROJECT", project.getId(), "0"));
        if (project.canRadicalManage(player)) {
            inv.setItem(24, makeButton(new ItemStack(Material.GOLDEN_HELMET), me.minecavern.projects.util.BobTheme.COPPER + "Передать проект другому Гл. строителю",
                    List.of(me.minecavern.projects.util.BobTheme.SLATE + "Текущий Главный строитель: " + me.minecavern.projects.util.BobTheme.IVORY + project.getOwnerName(),
                            me.minecavern.projects.util.BobTheme.SLATE + "Вы сохраните роль Помощника (ASSISTANT).",
                            "",
                            me.minecavern.projects.util.BobTheme.SAND + "ЛКМ — выбрать нового Главного строителя"),
                    "MGR_TRANSFER_PROMPT", project.getId(), ""));
        }
        player.openInventory(inv);
    }

    public void openProjectInfoEditor(Player player, BuildProject project) {
        Inventory inv = Bukkit.createInventory(new GuiHolder("MGR_INFO", project.getId(), 0), 27,
                me.minecavern.projects.util.BobTheme.SAGE + "О проекте: " + ChatColor.stripColor(project.getDisplayName()));
        fillFullFrame(inv);
        inv.setItem(10, makeButton(new ItemStack(Material.NAME_TAG), me.minecavern.projects.util.BobTheme.COPPER + "Изменить название",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Текущее: " + me.minecavern.projects.util.BobTheme.IVORY + project.getDisplayName()), "MGR_EDIT_NAME", project.getId(), ""));
        inv.setItem(11, makeButton(new ItemStack(Material.BOOK), me.minecavern.projects.util.BobTheme.SAGE + "Изменить описание",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Текущее: " + me.minecavern.projects.util.BobTheme.IVORY + project.getDescription()), "MGR_EDIT_DESC", project.getId(), ""));
        inv.setItem(12, makeButton(new ItemStack(Material.OAK_SIGN), me.minecavern.projects.util.BobTheme.SAND + "Изменить назначение",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Текущее: " + me.minecavern.projects.util.BobTheme.IVORY + project.getPurpose()), "MGR_EDIT_PURPOSE", project.getId(), ""));
        if (plugin.getTownGuildHook().hasAnyGuildPlugin()) {
            inv.setItem(14, makeButton(new ItemStack(Material.SHIELD), me.minecavern.projects.util.BobTheme.SAGE + "Гильдия и Доступ гильдии",
                    List.of(me.minecavern.projects.util.BobTheme.SLATE + "Привязка: " + me.minecavern.projects.util.BobTheme.IVORY + ((project.getLinkedSettlement() != null && !project.getLinkedSettlement().isBlank()) ? me.minecavern.projects.service.TownGuildHook.stripProviderPrefix(project.getLinkedSettlement()) : "Общий"),
                            me.minecavern.projects.util.BobTheme.SLATE + "Только для гильдии: " + (project.isGuildOnly() ? me.minecavern.projects.util.BobTheme.COPPER + "ДА" : me.minecavern.projects.util.BobTheme.EMERALD + "НЕТ"),
                            "",
                            me.minecavern.projects.util.BobTheme.SAND + "ЛКМ — настройки гильдии, созыв и массовый инвайт"),
                    "OPEN_MGR_GUILD", project.getId(), ""));
        }
        inv.setItem(13, makeButton(new ItemStack(project.isClosed() ? Material.IRON_DOOR : Material.OAK_DOOR),
                project.isClosed() ? me.minecavern.projects.util.BobTheme.CORAL + "Доступ: ЗАКРЫТЫЙ (по заявке)" : me.minecavern.projects.util.BobTheme.EMERALD + "Доступ: ОТКРЫТЫЙ (свободный вход)",
                List.of(me.minecavern.projects.util.BobTheme.SAND + "ЛКМ — переключить открытый/закрытый статус"), "MGR_TOGGLE_CLOSED", project.getId(), ""));
        inv.setItem(15, makeButton(new ItemStack(Material.GOAT_HORN), me.minecavern.projects.util.BobTheme.COPPER + "Объявление участникам",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Личное оповещение только бригаде и подписчикам", me.minecavern.projects.util.BobTheme.SAND + "ЛКМ — написать сообщение"),
                "MGR_ANNOUNCE_TEAM", project.getId(), ""));
        inv.setItem(16, makeButton(new ItemStack(Material.FEATHER), me.minecavern.projects.util.BobTheme.EMERALD + "Заметки прораба (" + project.getForemanNotes().size() + ")",
                List.of(me.minecavern.projects.util.BobTheme.SAND + "ЛКМ — добавить | ПКМ — очистить"), "MGR_ADD_NOTE", project.getId(), ""));
        inv.setItem(17, makeButton(new ItemStack(Material.COMPASS), me.minecavern.projects.util.BobTheme.SAGE + "Поделиться координатами в чат",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Отправит координаты зоны и склада всем игрокам"), "MGR_SHARE_COORDS", project.getId(), ""));
        inv.setItem(20, makeButton(new ItemStack(Material.SHULKER_BOX), me.minecavern.projects.util.BobTheme.COPPER + "Настроить призовые пулы",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Положить предметы в ячейки за #1, #2, #3",
                        me.minecavern.projects.util.BobTheme.SLATE + "Отдельные пулы: Overall / Квесты / Импакт"),
                "OPEN_PRIZE_HUB", project.getId(), "EDIT"));
        inv.setItem(24, makeButton(new ItemStack(Material.BARREL), me.minecavern.projects.util.BobTheme.COPPER + "Умный склад и категории",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Категории ресурсов, таблички [bob],",
                        me.minecavern.projects.util.BobTheme.SLATE + "Жезл склада, фильтр мусора и отладка",
                        me.minecavern.projects.util.BobTheme.SAND + "▸ ЛКМ — открыть управление складом"),
                "OPEN_STORAGE_HUB", project.getId(), ""));
        inv.setItem(24, makeButton(new ItemStack(Material.WRITTEN_BOOK), me.minecavern.projects.util.BobTheme.SAGE + "Журнал Прораба (" + project.getJournal().size() + ")",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Автоматическая хроника вех, контрактов",
                        me.minecavern.projects.util.BobTheme.SLATE + "и предупреждений склада",
                        me.minecavern.projects.util.BobTheme.SAND + "▸ ЛКМ — открыть журнал"),
                "OPEN_JOURNAL", project.getId(), "ALL"));
        inv.setItem(21, makeButton(new ItemStack(Material.CARTOGRAPHY_TABLE), me.minecavern.projects.util.BobTheme.SAGE + "Привязать Чертёжный стол",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Смотрите на Картографический стол или",
                        me.minecavern.projects.util.BobTheme.SLATE + "Ткацкий станок (ПКМ — меню, Shift+ПКМ — ваниль)"),
                "MGR_BIND_TABLE", project.getId(), ""));
        inv.setItem(22, makeButton(new ItemStack(Material.ARROW), me.minecavern.projects.util.BobTheme.SAND + "← Назад", List.of(), "OPEN_MANAGE", project.getId(), ""));
        player.openInventory(inv);
    }

    public void openEconomyManageMenu(Player player, BuildProject project) {
        Inventory inv = Bukkit.createInventory(new GuiHolder("MGR_ECO", project.getId(), 0), 27,
                me.minecavern.projects.util.BobTheme.COPPER + "Фонд и Спринты: " + ChatColor.stripColor(project.getDisplayName()));
        inv.setItem(11, makeButton(new ItemStack(Material.EMERALD), me.minecavern.projects.util.BobTheme.EMERALD + "Пополнить фонд (Эскроу)",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Сейчас в фонде: " + me.minecavern.projects.util.BobTheme.IVORY + (int) project.getRewardPool() + " " + plugin.getCurrencyName()),
                "MGR_FUND", project.getId(), ""));
        inv.setItem(13, makeButton(new ItemStack(Material.CHEST_MINECART), me.minecavern.projects.util.BobTheme.COPPER + "+ Заявка на Биржу поставок",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Держите предмет в руке и нажмите ЛКМ"), "MGR_SUPPLY_NEW", project.getId(), ""));
        inv.setItem(10, makeButton(new ItemStack(Material.ENDER_CHEST), me.minecavern.projects.util.BobTheme.SAGE + "Привязать Физический Сейф фонда",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Наведите прицел на сундук/бочку перед собой",
                        me.minecavern.projects.util.BobTheme.SLATE + "Сейчас в сейфе: " + me.minecavern.projects.util.BobTheme.EMERALD + String.format(Locale.US, "%.1f алм.", project.getPhysicalEscrowDiamonds()),
                        me.minecavern.projects.util.BobTheme.SAND + "▸ ЛКМ — привязать сундук как сейф алмазов"),
                "MGR_BIND_SAFE", project.getId(), ""));
        inv.setItem(14, makeButton(new ItemStack(Material.DIAMOND), me.minecavern.projects.util.BobTheme.SAGE + "+ Бартерный контракт (за алмазы)",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Держите награду в руке (напр. 32 алмаза)",
                        me.minecavern.projects.util.BobTheme.SLATE + "и выберите нужный ресурс ползунком!"),
                "MGR_BARTER_NEW", project.getId(), ""));
        inv.setItem(15, makeButton(new ItemStack(Material.CLOCK), me.minecavern.projects.util.BobTheme.ROSE + "Запустить спринт прогресса",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Например: 16:00 20:00 25 500"), "MGR_SPRINT_NEW", project.getId(), ""));
        inv.setItem(22, makeButton(new ItemStack(Material.ARROW), me.minecavern.projects.util.BobTheme.SAND + "← Назад", List.of(), "OPEN_MANAGE", project.getId(), ""));
        player.openInventory(inv);
    }

    public void openGeometryManageMenu(Player player, BuildProject project) {
        Inventory inv = Bukkit.createInventory(new GuiHolder("MGR_GEO", project.getId(), 0), 27,
                me.minecavern.projects.util.BobTheme.SAND + "Зона и постройка: " + ChatColor.stripColor(project.getDisplayName()));
        fillFullFrame(inv);
        if (plugin.getWorldEditHook().isWorldEditPresent() && plugin.getConfig().getBoolean("integrations.worldedit-enabled", true)) {
            inv.setItem(10, makeButton(new ItemStack(Material.WOODEN_AXE), me.minecavern.projects.util.BobTheme.SAGE + "Обновить границы зоны",
                    List.of(me.minecavern.projects.util.BobTheme.SLATE + "По вашему текущему выделению"), "MGR_RESIZE", project.getId(), ""));
            inv.setItem(11, makeButton(new ItemStack(Material.CHEST), me.minecavern.projects.util.BobTheme.SAND + "Обновить зону склада",
                    List.of(me.minecavern.projects.util.BobTheme.SLATE + "Отдельная зона сундуков"), "MGR_STORAGE", project.getId(), ""));
        }
        inv.setItem(12, makeButton(new ItemStack(Material.PISTON), me.minecavern.projects.util.BobTheme.ROSE + "Сдвинуть зону и схему",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Ввести <dx> <dy> <dz> в чат"), "MGR_MOVE_PROMPT", project.getId(), ""));
        inv.setItem(13, makeButton(new ItemStack(Material.MAP), me.minecavern.projects.util.BobTheme.SAGE + "Границы по координатам",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Указать координаты x1 y1 z1 x2 y2 z2 вручную"), "MGR_SET_COORDS", project.getId(), ""));
        inv.setItem(14, makeButton(new ItemStack(Material.BEACON), me.minecavern.projects.util.BobTheme.EMERALD + "3D-голограмма здесь",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Поставить информационную голограмму здесь"), "MGR_HOLOGRAM", project.getId(), ""));
        if (plugin.getFancyNpcService().isAvailable()) {
            inv.setItem(15, makeButton(new ItemStack(Material.ARMOR_STAND), me.minecavern.projects.util.BobTheme.SAGE + "Поставить / обновить NPC-прораба",
                    List.of(me.minecavern.projects.util.BobTheme.SLATE + "Поставить NPC у угла зоны"), "MGR_NPC_SPAWN", project.getId(), ""));
        }
        inv.setItem(16, makeButton(new ItemStack(Material.GOLD_INGOT), me.minecavern.projects.util.BobTheme.COPPER + "+ Требование из руки",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Добавить предмет из вашей руки в список"), "MGR_ADD_HAND", project.getId(), ""));
        if (plugin.getBulletinBoardService().isAvailable()) {
            inv.setItem(20, makeButton(new ItemStack(Material.LECTERN), me.minecavern.projects.util.BobTheme.SAGE + "Перенести доску записок сюда",
                    List.of(me.minecavern.projects.util.BobTheme.SLATE + "Поставит доску объявлений проекта прямо",
                            me.minecavern.projects.util.BobTheme.SLATE + "на вашу текущую позицию (ПКМ — записки)"),
                    "MGR_BOARD_MOVE", project.getId(), ""));
        }
        inv.setItem(22, makeButton(new ItemStack(Material.ARROW), me.minecavern.projects.util.BobTheme.SAND + "← Назад", List.of(), "OPEN_MANAGE", project.getId(), ""));
        player.openInventory(inv);
    }

    public void openPlayerProfileMenu(Player player) {
        PlayerProfile prof = plugin.getPlayerProfileService().getOrCreate(player.getUniqueId(), player.getName());
        Inventory inv = Bukkit.createInventory(new GuiHolder("PROFILE", "", 0), 27,
                me.minecavern.projects.util.BobTheme.COPPER + "Профиль: " + player.getName());
        fillFullFrame(inv);

        inv.setItem(10, makeButton(new ItemStack(Material.CHEST), me.minecavern.projects.util.BobTheme.SAND + "Снабженец — Ур. " + prof.getSupplierLevel(),
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Опыт: " + me.minecavern.projects.util.BobTheme.IVORY + prof.getSupplierXp() + " / " + PlayerProfile.nextLevelXp(prof.getSupplierLevel()),
                        me.minecavern.projects.util.BobTheme.SLATE + "Растёт за сдачу ресурсов на склад,",
                        me.minecavern.projects.util.BobTheme.SLATE + "бартерные контракты и вложения в сейф"), "NONE", "", ""));
        inv.setItem(12, makeButton(new ItemStack(Material.IRON_PICKAXE), me.minecavern.projects.util.BobTheme.EMERALD + "Каменщик — Ур. " + prof.getMasonLevel(),
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Опыт: " + me.minecavern.projects.util.BobTheme.IVORY + prof.getMasonXp() + " / " + PlayerProfile.nextLevelXp(prof.getMasonLevel()),
                        me.minecavern.projects.util.BobTheme.SLATE + "Растёт за объём поставленных блоков"), "NONE", "", ""));
        inv.setItem(14, makeButton(new ItemStack(Material.LANTERN), me.minecavern.projects.util.BobTheme.ROSE + "Декоратор — Ур. " + prof.getDecoratorLevel(),
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Опыт: " + me.minecavern.projects.util.BobTheme.IVORY + prof.getDecoratorXp() + " / " + PlayerProfile.nextLevelXp(prof.getDecoratorLevel()),
                        me.minecavern.projects.util.BobTheme.SLATE + "Растёт за сложные блоки: ступеньки,",
                        me.minecavern.projects.util.BobTheme.SLATE + "люки, редстоун, фонари и декор"), "NONE", "", ""));
        inv.setItem(16, makeButton(new ItemStack(Material.DIAMOND), me.minecavern.projects.util.BobTheme.SAGE + "Вклад и Ордена",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Оценочный вклад: " + me.minecavern.projects.util.BobTheme.EMERALD + String.format(Locale.US, "%.1f алм.", prof.getTotalDiamondImpact()),
                        me.minecavern.projects.util.BobTheme.SLATE + "Получено орденов сезона: " + me.minecavern.projects.util.BobTheme.COPPER + prof.getEarnedOrdersCount(),
                        "", me.minecavern.projects.util.BobTheme.SLATE + "Забрать награды: " + me.minecavern.projects.util.BobTheme.SAND + "/bob claim"), "NONE", "", ""));
        boolean radarOn = plugin.getSmartBuildService() != null && plugin.getSmartBuildService().isRadarEnabled(player.getUniqueId());
        boolean soundsOn = plugin.getSmartBuildService() == null || !plugin.getSmartBuildService().isSoundMuted(player.getUniqueId());
        inv.setItem(20, makeButton(new ItemStack(radarOn ? Material.AMETHYST_SHARD : Material.FLINT),
                radarOn ? me.minecavern.projects.util.BobTheme.EMERALD + "Радар блоков: ВКЛ" : me.minecavern.projects.util.BobTheme.SLATE + "Радар блоков: ВЫКЛ",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Подсказывает кликом и частицей при наведении",
                        me.minecavern.projects.util.BobTheme.SLATE + "на нужную точку схемы (/bob radar)",
                        "", me.minecavern.projects.util.BobTheme.SAND + "ЛКМ — переключить"),
                "TOGGLE_RADAR", "", ""));
        inv.setItem(24, makeButton(new ItemStack(soundsOn ? Material.NOTE_BLOCK : Material.GRAY_DYE),
                soundsOn ? me.minecavern.projects.util.BobTheme.EMERALD + "Звуки комбо: ВКЛ" : me.minecavern.projects.util.BobTheme.SLATE + "Звуки комбо: ВЫКЛ",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Нарастающий звон аметиста при серии блоков",
                        me.minecavern.projects.util.BobTheme.SLATE + "и клик радара (/bob sounds)",
                        "", me.minecavern.projects.util.BobTheme.SAND + "ЛКМ — переключить"),
                "TOGGLE_SOUNDS", "", ""));
        inv.setItem(22, makeButton(new ItemStack(Material.ARROW), me.minecavern.projects.util.BobTheme.SAND + "← Главное меню", List.of(), "OPEN_MAIN", "", ""));
        player.openInventory(inv);
    }

    public void openProjectJournalMenu(Player player, BuildProject project, String filter) {
        boolean onlyWarn = "WARN".equalsIgnoreCase(filter);
        Inventory inv = Bukkit.createInventory(new GuiHolder("JOURNAL", project.getId(), 0), 54,
                me.minecavern.projects.util.BobTheme.MOSS + "Журнал: " + ChatColor.stripColor(project.getDisplayName()));
        fillBorderRow(inv, 45, 53);

        int slot = 0;
        for (ProjectJournalEntry je : project.getJournal()) {
            if (slot >= 45) break;
            if (onlyWarn && !je.category().equals("SECURITY") && !je.message().contains("")) continue;
            Material icon = switch (je.category()) {
                case "ECONOMY" -> Material.DIAMOND;
                case "SECURITY" -> Material.REDSTONE_TORCH;
                case "MILESTONE" -> Material.NETHER_STAR;
                default -> Material.PAPER;
            };
            inv.setItem(slot++, makeButton(new ItemStack(icon), me.minecavern.projects.util.BobTheme.SAGE + "[" + je.time() + "] " + je.category(),
                    List.of(me.minecavern.projects.util.BobTheme.IVORY + je.message()), "NONE", "", ""));
        }
        if (slot == 0) {
            inv.setItem(22, makeButton(new ItemStack(Material.PAPER), me.minecavern.projects.util.BobTheme.SLATE + "Записей пока нет", List.of(), "NONE", "", ""));
        }

        inv.setItem(45, makeButton(new ItemStack(Material.ARROW), me.minecavern.projects.util.BobTheme.SAND + "← Назад", List.of(), "OPEN_MGR_INFO", project.getId(), ""));
        inv.setItem(49, makeButton(new ItemStack(Material.HOPPER),
                onlyWarn ? me.minecavern.projects.util.BobTheme.SAND + "Фильтр: Только предупреждения" : me.minecavern.projects.util.BobTheme.EMERALD + "Фильтр: Все записи",
                List.of(me.minecavern.projects.util.BobTheme.SAND + "▸ ЛКМ — переключить фильтр"),
                "OPEN_JOURNAL", project.getId(), onlyWarn ? "ALL" : "WARN"));
        inv.setItem(53, makeButton(new ItemStack(Material.WRITTEN_BOOK), me.minecavern.projects.util.BobTheme.COPPER + "Выдать книгу журнала",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Сгенерирует ванильную книгу с хроникой"), "JOURNAL_GIVE_BOOK", project.getId(), ""));
        player.openInventory(inv);
    }

    public void openStorageHubMenu(Player player, BuildProject project) {
        if (!plugin.getSmartStorageService().canConfigureStorage(project, player)) {
            player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "Управлять складом могут Снабженец, Прораб, Помощник или Главный строитель.");
            return;
        }
        StorageRegistry reg = project.getStorageRegistry();
        Inventory inv = Bukkit.createInventory(new GuiHolder("STORAGE_HUB", project.getId(), 0), 54,
                me.minecavern.projects.util.BobTheme.COPPER + "Склад: " + ChatColor.stripColor(project.getDisplayName()));
        fillBorderRow(inv, 45, 53);

        int slot = 0;
        for (StorageCategory cat : reg.getCategories().values()) {
            if (slot >= 45) break;
            long boundCount = reg.getAnchors().values().stream()
                    .filter(a -> a.getCategoryId().equals(cat.getId()))
                    .mapToLong(a -> a.getBoundCoords().size()).sum();
            List<String> lore = new ArrayList<>();
            lore.add(me.minecavern.projects.util.BobTheme.SLATE + "▪ Тип: " + (cat.isAllowAllProjectMaterials()
                    ? me.minecavern.projects.util.BobTheme.EMERALD + "Любые ресурсы из схемы"
                    : me.minecavern.projects.util.BobTheme.IVORY + "Предметов в категории: " + cat.getAllowedItemKeys().size()));
            lore.add(me.minecavern.projects.util.BobTheme.SLATE + "▪ Привязано контейнеров: " + me.minecavern.projects.util.BobTheme.SAGE + boundCount);
            lore.add(me.minecavern.projects.util.BobTheme.SLATE + "▪ На табличке: " + me.minecavern.projects.util.BobTheme.EMERALD + "[bob]" + me.minecavern.projects.util.BobTheme.SLATE + " / " + me.minecavern.projects.util.BobTheme.IVORY + cat.getDisplayName());
            lore.add("");
            lore.add(me.minecavern.projects.util.BobTheme.SAND + "▸ ЛКМ — открыть сундук категории (добавить/убрать блоки)");
            lore.add(me.minecavern.projects.util.BobTheme.SAGE + "▸ ПКМ — взять Жезл склада для этой категории");
            lore.add(me.minecavern.projects.util.BobTheme.CORAL + "▸ Shift+ПКМ — удалить категорию");
            inv.setItem(slot++, makeButton(new ItemStack(cat.getIcon()), me.minecavern.projects.util.BobTheme.COPPER + cat.getDisplayName(), lore,
                    "STORAGE_CAT_CLICK", project.getId(), cat.getId()));
        }

        if (slot == 0) {
            inv.setItem(22, makeButton(new ItemStack(Material.OAK_SIGN), me.minecavern.projects.util.BobTheme.SAND + "Категории ещё не созданы",
                    List.of(me.minecavern.projects.util.BobTheme.SLATE + "Нажмите «+ Создать категорию» внизу",
                            me.minecavern.projects.util.BobTheme.SLATE + "или повесьте табличку [bob] на сундук!"), "NONE", "", ""));
        }

        inv.setItem(45, makeButton(new ItemStack(Material.ARROW), me.minecavern.projects.util.BobTheme.SAND + "← Назад", List.of(), "OPEN_MGR_GEO", project.getId(), ""));
        inv.setItem(47, makeButton(new ItemStack(Material.LIME_CONCRETE), me.minecavern.projects.util.BobTheme.EMERALD + "+ Создать категорию",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Откроет современное меню с выбором пресета",
                        me.minecavern.projects.util.BobTheme.SLATE + "и интерактивный сундук для наполнения"), "STORAGE_NEW_CAT", project.getId(), ""));
        inv.setItem(48, makeButton(new ItemStack(Material.COMPARATOR), me.minecavern.projects.util.BobTheme.COPPER + "Настройки и фильтр мусора",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Ползунки длины ряда и радиуса отладки,",
                        me.minecavern.projects.util.BobTheme.SLATE + "режим фильтра мусора и защита сундуков"), "STORAGE_SETTINGS_DLG", project.getId(), ""));
        boolean dbg = plugin.getStorageDebugVisualizer().isDebugging(player.getUniqueId());
        inv.setItem(50, makeButton(new ItemStack(dbg ? Material.LIME_DYE : Material.ENDER_EYE),
                dbg ? me.minecavern.projects.util.BobTheme.EMERALD + "Отладка склада: ВКЛ" : me.minecavern.projects.util.BobTheme.SAGE + "Отладка склада: ВЫКЛ",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Подсветка рядов цветными частицами,",
                        me.minecavern.projects.util.BobTheme.SLATE + "якорей, конфликтов и инспектор взгляда"), "STORAGE_TOGGLE_DBG", project.getId(), ""));
        inv.setItem(51, makeButton(new ItemStack(Material.BLAZE_ROD), me.minecavern.projects.util.BobTheme.SAGE + "Выдать Жезл склада",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "2 клика отрезком или Shift+ПКМ по ряду"), "STORAGE_GIVE_WAND", project.getId(), ""));
        if (plugin.getCoreProtectHook().isAvailable()) {
            inv.setItem(53, makeButton(new ItemStack(Material.COMPASS), me.minecavern.projects.util.BobTheme.SAND + "Аудит мусора",
                    List.of(me.minecavern.projects.util.BobTheme.SLATE + "Проверить историю сундука перед вами"), "STORAGE_AUDIT_CP", project.getId(), ""));
        }
        player.openInventory(inv);
    }

    /**
     * Вариант A: Интерактивный GUI-сундук категории ресурсов.
     * Игрок кликает по любому предмету в своём инвентаре (предмет НЕ тратится!) чтобы добавить его тип в категорию,
     * или кликает по предмету внутри сундука категории чтобы убрать его тип.
     */
    public void openCategoryChestEditor(Player player, BuildProject project, StorageCategory cat) {
        if (!plugin.getSmartStorageService().canConfigureStorage(project, player)) return;
        Inventory inv = Bukkit.createInventory(new GuiHolder("CAT_EDIT|" + cat.getId(), project.getId(), 0), 54,
                me.minecavern.projects.util.BobTheme.MOSS + "Категория: " + cat.getDisplayName());
        fillBorderRow(inv, 45, 53);

        int slot = 0;
        for (String key : cat.getAllowedItemKeys()) {
            if (slot >= 45) break;
            ItemStack icon = plugin.getCustomItemService().buildDisplayIcon(key, project.getCustomIcons().get(key));
            inv.setItem(slot++, makeButton(icon, me.minecavern.projects.util.BobTheme.IVORY + plugin.getCustomItemService().prettyName(key),
                    List.of(me.minecavern.projects.util.BobTheme.CORAL + "▸ ЛКМ — убрать этот тип из категории"),
                    "CAT_REMOVE_ITEM", project.getId(), cat.getId() + "|" + key));
        }

        inv.setItem(45, makeButton(new ItemStack(Material.ARROW), me.minecavern.projects.util.BobTheme.SAND + "← Назад к складу", List.of(), "OPEN_STORAGE_HUB", project.getId(), ""));
        inv.setItem(49, makeButton(new ItemStack(Material.BOOK), me.minecavern.projects.util.BobTheme.EMERALD + "Как добавлять блоки?",
                List.of(me.minecavern.projects.util.BobTheme.IVORY + "Просто нажмите ЛКМ по любому предмету",
                        me.minecavern.projects.util.BobTheme.IVORY + "в ВАШЕМ инвентаре ниже!",
                        me.minecavern.projects.util.BobTheme.SLATE + "Предмет не тратится — сохраняется только его тип.",
                        me.minecavern.projects.util.BobTheme.SLATE + "Сейчас в категории: " + me.minecavern.projects.util.BobTheme.SAGE + cat.getAllowedItemKeys().size() + " типов"),
                "NONE", "", ""));
        inv.setItem(53, makeButton(new ItemStack(cat.isAllowAllProjectMaterials() ? Material.LIME_CONCRETE : Material.GRAY_CONCRETE),
                cat.isAllowAllProjectMaterials() ? me.minecavern.projects.util.BobTheme.EMERALD + "Все блоки схемы: ДА" : me.minecavern.projects.util.BobTheme.SLATE + "Все блоки схемы: НЕТ",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Если ДА — категория принимает любые",
                        me.minecavern.projects.util.BobTheme.SLATE + "блоки, нужные в .litematic схеме",
                        me.minecavern.projects.util.BobTheme.SAND + "▸ ЛКМ — переключить"),
                "CAT_TOGGLE_ALL", project.getId(), cat.getId()));
        player.openInventory(inv);
    }

    public void openAdminMenu(Player player) {
        if (!player.hasPermission("boblitematics.admin")) return;
        Inventory inv = Bukkit.createInventory(new GuiHolder("ADMIN", null, 0), 36,
                me.minecavern.projects.util.BobTheme.CORAL + "Админ-панель " + plugin.getServerBrand());
        fillBorderRow(inv, 0, 8);
        fillBorderRow(inv, 27, 35);

        inv.setItem(10, makeButton(new ItemStack(Material.BOOKSHELF), me.minecavern.projects.util.BobTheme.COPPER + "Все проекты сервера (" + plugin.getProjectManager().getProjects().size() + ")",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Безопасное управление, пауза, перенос,", me.minecavern.projects.util.BobTheme.SLATE + "завершение и удаление любых проектов",
                        me.minecavern.projects.util.BobTheme.CORAL + "Все опасные действия с подтверждением!"), "ADM_LIST_PROJECTS", "", ""));
        inv.setItem(11, makeButton(new ItemStack(Material.REPEATER), me.minecavern.projects.util.BobTheme.EMERALD + "Перезагрузить конфиги",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Перечитывает config.yml, projects.yml и quests.yml"), "ADM_RELOAD", "", ""));
        inv.setItem(12, makeButton(new ItemStack(Material.PAINTING), me.minecavern.projects.util.BobTheme.SAGE + "Сгенерировать ресурспак границ",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Пересоберёт ресурспак 3D-границ"), "ADM_RP", "", ""));
        if (plugin.getCoreProtectHook().isAvailable() && plugin.getConfig().getBoolean("coreprotect.enabled", true)) {
            inv.setItem(14, makeButton(new ItemStack(Material.COMPASS), me.minecavern.projects.util.BobTheme.SAND + "Пересчитать статистику всех зон",
                    List.of(me.minecavern.projects.util.BobTheme.SLATE + "Асинхронно обновит Топ-30 всех активных зон"), "ADM_CP_ALL", "", ""));
        }
        inv.setItem(15, makeButton(new ItemStack(Material.DIAMOND), me.minecavern.projects.util.BobTheme.ROSE + "Выдать награды Сезонной лиги",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Выдаст титулы Топ-3 строителям сезона", me.minecavern.projects.util.BobTheme.SAND + "Потребует подтверждения"),
                "ADM_CONFIRM_ASK", "LEAGUE_REWARD", "Выдать награды Топ-3 сезона"));
        inv.setItem(16, makeButton(new ItemStack(Material.TNT), me.minecavern.projects.util.BobTheme.CORAL + "Сбросить Сезонную лигу",
                List.of(ChatColor.DARK_RED + "Обнулит сезонный счёт всех игроков!", me.minecavern.projects.util.BobTheme.SAND + "Потребует подтверждения"),
                "ADM_CONFIRM_ASK", "LEAGUE_RESET", "СБРОСИТЬ Сезонную лигу"));

        inv.setItem(22, makeButton(new ItemStack(Material.COMPARATOR), me.minecavern.projects.util.BobTheme.SAGE + "Статус интеграций",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Посмотреть подключённые сторонние плагины",
                        me.minecavern.projects.util.BobTheme.SLATE + "(WorldEdit, CoreProtect, гильдии, NPC, карты и др.)",
                        me.minecavern.projects.util.BobTheme.SAND + "▸ ЛКМ — открыть панель интеграций"),
                "ADM_INTEGRATIONS", "", ""));
        inv.setItem(31, makeButton(new ItemStack(Material.ARROW), me.minecavern.projects.util.BobTheme.SAND + "← Назад", List.of(), "OPEN_MAIN", "", ""));
        player.openInventory(inv);
    }

    public void openAdminIntegrationsMenu(Player player) {
        if (!player.hasPermission("boblitematics.admin")) return;
        Inventory inv = Bukkit.createInventory(new GuiHolder("ADM_INTEGRATIONS", null, 0), 54,
                me.minecavern.projects.util.BobTheme.MOSS + "Админ: Интеграции");
        fillBorderRow(inv, 45, 53);
        ItemStack sep = makeButton(new ItemStack(Material.GRAY_STAINED_GLASS_PANE), " ", List.of(), "NONE", "", "");
        for (int r = 0; r < 5; r++) {
            inv.setItem(r * 9, sep);
            inv.setItem(r * 9 + 4, sep);
            inv.setItem(r * 9 + 8, sep);
        }

        var pm = Bukkit.getPluginManager();

        boolean weInstalled = plugin.getWorldEditHook().isWorldEditPresent();
        boolean weCfg = plugin.getConfig().getBoolean("integrations.worldedit-enabled", true);
        boolean wgInstalled = pm.isPluginEnabled("WorldGuard");
        boolean cpInstalled = plugin.getCoreProtectHook().isAvailable();
        boolean cpCfg = plugin.getConfig().getBoolean("coreprotect.enabled", true);
        boolean vaultActive = plugin.getEconomy() != null;
        boolean papiInstalled = pm.isPluginEnabled("PlaceholderAPI");
        boolean guildAny = plugin.getTownGuildHook().hasAnyGuildPlugin();
        boolean guildCfg = plugin.getConfig().getBoolean("guilds.enabled", true);
        boolean npcInstalled = pm.isPluginEnabled("FancyNpcs");
        boolean npcCfg = plugin.getConfig().getBoolean("fancy-npcs.enabled", true);
        boolean mapsInstalled = pm.isPluginEnabled("BlueMap") || pm.isPluginEnabled("squaremap") || pm.isPluginEnabled("dynmap");
        boolean customItemsInstalled = pm.isPluginEnabled("CraftEngine") || pm.isPluginEnabled("ItemsAdder")
                || pm.isPluginEnabled("Nexo") || pm.isPluginEnabled("Oraxen");
        boolean lpInstalled = pm.isPluginEnabled("LuckPerms");

        int activeCount = 0;
        // Левая колонка: (iconSlot, indicatorSlot)
        if (placeIntegrationRow(inv, 1, 2, Material.WOODEN_AXE, "WorldEdit / FAWE",
                "Выделение зон топором", weInstalled, weCfg, "integrations.worldedit-enabled", null)) activeCount++;
        boolean bbInstalled = plugin.getBulletinBoardService().isPluginInstalled();
        boolean bbCfg = plugin.getConfig().getBoolean("bulletin-board.enabled", true);
        if (placeIntegrationRow(inv, 10, 11, Material.LECTERN, "BulletinBoard",
                "3D-доска записок возле NPC стройки", bbInstalled, bbCfg, "bulletin-board.enabled", null)) activeCount++;
        if (placeIntegrationRow(inv, 19, 20, Material.COMPASS, "CoreProtect",
                "История блоков и Топ-30 строителей", cpInstalled, cpCfg, "coreprotect.enabled", null)) activeCount++;
        if (placeIntegrationRow(inv, 28, 29, Material.GOLD_INGOT, "Vault (Экономика)",
                "Призовые фонды, эскроу и биржа", vaultActive, true, null, null)) activeCount++;
        if (placeIntegrationRow(inv, 37, 38, Material.NAME_TAG, "PlaceholderAPI",
                "Плейсхолдеры %bob_...% для чата и TAB", papiInstalled, true, null, null)) activeCount++;

        // Правая колонка: (iconSlot, indicatorSlot)
        if (placeIntegrationRow(inv, 5, 6, Material.SHIELD, "Гильдии и Кланы",
                "justTeams, SimpleClans, Towny, Lands и др.", guildAny || !guildCfg && !plugin.getTownGuildHook().getActiveProvidersSummary().equals("Manual"),
                guildCfg, "guilds.enabled", "Найдено: " + plugin.getTownGuildHook().getActiveProvidersSummary())) activeCount++;
        if (placeIntegrationRow(inv, 14, 15, Material.ARMOR_STAND, "FancyNpcs",
                "NPC-прорабы у углов строительных зон", npcInstalled, npcCfg, "fancy-npcs.enabled", null)) activeCount++;
        if (placeIntegrationRow(inv, 23, 24, Material.FILLED_MAP, "Веб-карты",
                "BlueMap / Squaremap / Dynmap маркеры", mapsInstalled, true, null, null)) activeCount++;
        if (placeIntegrationRow(inv, 32, 33, Material.NETHER_STAR, "Кастомные предметы",
                "CraftEngine / ItemsAdder / Nexo / Oraxen", customItemsInstalled, true, null, null)) activeCount++;
        if (placeIntegrationRow(inv, 41, 42, Material.EXPERIENCE_BOTTLE, "LuckPerms",
                "Временные титулы за Топ-1 и Сезонную лигу", lpInstalled, true, null, null)) activeCount++;

        inv.setItem(45, makeButton(new ItemStack(Material.ARROW), me.minecavern.projects.util.BobTheme.SAND + "← Назад в админ-панель", List.of(), "OPEN_ADMIN", "", ""));
        inv.setItem(49, makeButton(new ItemStack(Material.BOOK), me.minecavern.projects.util.BobTheme.COPPER + "Сводка интеграций: " + me.minecavern.projects.util.BobTheme.IVORY + activeCount + " / 10",
                List.of(me.minecavern.projects.util.BobTheme.EMERALD + "Зелёный бетон" + me.minecavern.projects.util.BobTheme.SLATE + " — подключено и активно",
                        me.minecavern.projects.util.BobTheme.CORAL + "Красный бетон" + me.minecavern.projects.util.BobTheme.SLATE + " — не найден или отключён",
                        me.minecavern.projects.util.BobTheme.SLATE + "Клик по бетону с настройкой — вкл/выкл в config.yml"),
                "NONE", "", ""));
        player.openInventory(inv);
    }

    private boolean placeIntegrationRow(Inventory inv, int iconSlot, int indicatorSlot, Material icon,
                                        String title, String desc, boolean pluginFound, boolean configEnabled,
                                        String configToggleKey, String extraLine) {
        boolean active = pluginFound && configEnabled;
        List<String> iconLore = new ArrayList<>();
        iconLore.add(me.minecavern.projects.util.BobTheme.SLATE + desc);
        if (extraLine != null && !extraLine.isBlank()) {
            iconLore.add(me.minecavern.projects.util.BobTheme.MOSS + extraLine);
        }
        iconLore.add("");
        iconLore.add(active ? me.minecavern.projects.util.BobTheme.EMERALD + "Статус: Подключено"
                : (!pluginFound ? me.minecavern.projects.util.BobTheme.CORAL + "Статус: Плагин не установлен" : me.minecavern.projects.util.BobTheme.SAND + "Статус: Отключено в config.yml"));

        inv.setItem(iconSlot, makeButton(new ItemStack(icon),
                (active ? me.minecavern.projects.util.BobTheme.EMERALD : me.minecavern.projects.util.BobTheme.CORAL) + title, iconLore, "NONE", "", ""));

        Material concrete = active ? Material.LIME_CONCRETE : Material.RED_CONCRETE;
        String indTitle = active ? me.minecavern.projects.util.BobTheme.EMERALD + "✔ Подключено" : me.minecavern.projects.util.BobTheme.CORAL + "✖ Не подключено";
        List<String> indLore = new ArrayList<>();
        indLore.add(me.minecavern.projects.util.BobTheme.SLATE + "Плагин на сервере: " + (pluginFound ? me.minecavern.projects.util.BobTheme.EMERALD + "Найден" : me.minecavern.projects.util.BobTheme.CORAL + "Нет"));
        if (configToggleKey != null) {
            indLore.add(me.minecavern.projects.util.BobTheme.SLATE + "В config.yml: " + (configEnabled ? me.minecavern.projects.util.BobTheme.EMERALD + "ВКЛ" : me.minecavern.projects.util.BobTheme.CORAL + "ВЫКЛ"));
            indLore.add("");
            indLore.add(me.minecavern.projects.util.BobTheme.SAND + "▸ ЛКМ — переключить в config.yml");
            inv.setItem(indicatorSlot, makeButton(new ItemStack(concrete), indTitle, indLore, "ADM_TOGGLE_INT", configToggleKey, ""));
        } else {
            inv.setItem(indicatorSlot, makeButton(new ItemStack(concrete), indTitle, indLore, "NONE", "", ""));
        }
        return active;
    }

    public void openAdminProjectsList(Player player) {
        if (!player.hasPermission("boblitematics.admin")) return;
        Inventory inv = Bukkit.createInventory(new GuiHolder("ADM_PROJ_LIST", null, 0), 54,
                me.minecavern.projects.util.BobTheme.CORAL + "Админ: Все проекты сервера");
        fillBorderRow(inv, 45, 53);
        int slot = 0;
        for (BuildProject p : plugin.getProjectManager().getProjects()) {
            if (slot >= 45) break;
            Material icon = switch (p.getState()) {
                case ACTIVE -> Material.SCAFFOLDING;
                case PAUSED -> Material.CLOCK;
                case COMPLETED -> Material.EMERALD_BLOCK;
            };
            List<String> lore = List.of(
                    me.minecavern.projects.util.BobTheme.SLATE + "ID: " + me.minecavern.projects.util.BobTheme.IVORY + p.getId() + " | Статус: " + p.getState().name(),
                    me.minecavern.projects.util.BobTheme.SAGE + "Главный строитель: " + me.minecavern.projects.util.BobTheme.IVORY + p.getOwnerName(),
                    me.minecavern.projects.util.BobTheme.SAND + "Прогресс: " + me.minecavern.projects.util.BobTheme.IVORY + String.format(Locale.US, "%.1f%%", p.getOverallPercent())
                            + me.minecavern.projects.util.BobTheme.SLATE + " | Участников: " + p.getAcceptedMemberCount(),
                    me.minecavern.projects.util.BobTheme.COPPER + "Фонд: " + me.minecavern.projects.util.BobTheme.IVORY + (int) p.getRewardPool() + " " + plugin.getCurrencyName()
                            + me.minecavern.projects.util.BobTheme.SLATE + " | Призов: " + p.getTotalPrizeItemsCount(),
                    "",
                    me.minecavern.projects.util.BobTheme.CORAL + "ЛКМ — открыть админ-действия (с защитой)"
            );
            inv.setItem(slot++, makeButton(new ItemStack(icon), me.minecavern.projects.util.BobTheme.COPPER + p.getDisplayName(), lore,
                    "ADM_OPEN_PROJ", p.getId(), ""));
        }
        inv.setItem(45, makeButton(new ItemStack(Material.ARROW), me.minecavern.projects.util.BobTheme.SAND + "← Назад в админ-панель", List.of(), "OPEN_ADMIN", "", ""));
        player.openInventory(inv);
    }

    public void openAdminProjectControl(Player player, BuildProject project) {
        if (!player.hasPermission("boblitematics.admin")) return;
        Inventory inv = Bukkit.createInventory(new GuiHolder("ADM_PROJ_CTRL", project.getId(), 0), 36,
                ChatColor.DARK_RED + "Админ-контроль: " + project.getId());
        fillBorderRow(inv, 0, 8);
        fillBorderRow(inv, 27, 35);

        // Яркое предупреждение в центре сверху!
        inv.setItem(4, makeButton(new ItemStack(Material.REDSTONE_BLOCK), me.minecavern.projects.util.BobTheme.CORAL + "" + ChatColor.BOLD + "ВНИМАНИЕ: ЧУЖОЙ ПРОЕКТ!",
                List.of(me.minecavern.projects.util.BobTheme.SAND + "Главный строитель: " + me.minecavern.projects.util.BobTheme.IVORY + project.getOwnerName(),
                        me.minecavern.projects.util.BobTheme.SLATE + "Не меняйте настройки без причины —",
                        me.minecavern.projects.util.BobTheme.SLATE + "это напрямую влияет на стройку игроков!"), "NONE", "", ""));

        inv.setItem(10, makeButton(new ItemStack(Material.WRITABLE_BOOK), me.minecavern.projects.util.BobTheme.SAND + "Войти в панель владельца",
                List.of(me.minecavern.projects.util.BobTheme.CORAL + "Осторожно: вы будете менять чужой проект!"), "OPEN_MANAGE", project.getId(), ""));
        if (plugin.getCoreProtectHook().isAvailable() && plugin.getConfig().getBoolean("coreprotect.enabled", true)) {
            inv.setItem(11, makeButton(new ItemStack(Material.COMPASS), me.minecavern.projects.util.BobTheme.SAGE + "Пересчитать статистику зоны",
                    List.of(me.minecavern.projects.util.BobTheme.EMERALD + "Безопасно: обновит статистику Топ-30"), "SYNC_COREPROTECT", project.getId(), ""));
        }
        inv.setItem(12, makeButton(new ItemStack(Material.ARMOR_STAND), me.minecavern.projects.util.BobTheme.SAGE + "Пересоздать NPC и 3D-границы",
                List.of(me.minecavern.projects.util.BobTheme.EMERALD + "Безопасно: починит визуал зоны"), "ADM_FIX_VISUALS", project.getId(), ""));
        inv.setItem(14, makeButton(new ItemStack(Material.ORANGE_DYE), me.minecavern.projects.util.BobTheme.COPPER + "Пауза / Возобновить проект",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Текущий статус: " + project.getState().name(), me.minecavern.projects.util.BobTheme.CORAL + "Потребует подтверждения"),
                "ADM_CONFIRM_ASK", "PROJ_PAUSE|" + project.getId(), "Сменить паузу проекта " + project.getId()));
        inv.setItem(15, makeButton(new ItemStack(Material.EMERALD_BLOCK), me.minecavern.projects.util.BobTheme.EMERALD + "Принудительно завершить",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Выплатит фонд и призы победителям", me.minecavern.projects.util.BobTheme.CORAL + "Потребует подтверждения"),
                "ADM_CONFIRM_ASK", "PROJ_COMPLETE|" + project.getId(), "ЗАВЕРШИТЬ проект " + project.getId()));
        inv.setItem(16, makeButton(new ItemStack(Material.TNT), me.minecavern.projects.util.BobTheme.CORAL + "УДАЛИТЬ проект",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Вернёт эскроу и призовые предметы владельцу", ChatColor.DARK_RED + "Потребует подтверждения!"),
                "ADM_CONFIRM_ASK", "PROJ_DELETE|" + project.getId(), "УДАЛИТЬ проект " + project.getId()));

        inv.setItem(31, makeButton(new ItemStack(Material.ARROW), me.minecavern.projects.util.BobTheme.SAND + "← Назад к списку проектов", List.of(), "ADM_LIST_PROJECTS", "", ""));
        player.openInventory(inv);
    }

    public void openAdminActionConfirm(Player player, String actionPayload, String description) {
        if (!player.hasPermission("boblitematics.admin")) return;
        Inventory inv = Bukkit.createInventory(new GuiHolder("ADM_CONFIRM", actionPayload, 0), 27,
                ChatColor.DARK_RED + "Подтверждение админа");
        fillFullFrame(inv);
        inv.setItem(4, makeButton(new ItemStack(Material.REDSTONE_BLOCK), me.minecavern.projects.util.BobTheme.CORAL + "ВЫ УВЕРЕНЫ?",
                List.of(me.minecavern.projects.util.BobTheme.SAND + "Действие: " + me.minecavern.projects.util.BobTheme.IVORY + description,
                        me.minecavern.projects.util.BobTheme.SLATE + "Убедитесь, что не ломаете работу Главного строителя!"), "NONE", "", ""));
        inv.setItem(11, makeButton(new ItemStack(Material.RED_WOOL), me.minecavern.projects.util.BobTheme.CORAL + "" + ChatColor.BOLD + "ДА, ВЫПОЛНИТЬ",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + description), "ADM_CONFIRM_EXEC", actionPayload, ""));
        inv.setItem(15, makeButton(new ItemStack(Material.LIME_WOOL), me.minecavern.projects.util.BobTheme.EMERALD + "ОТМЕНА (ничего не менять)",
                List.of(), "OPEN_ADMIN", "", ""));
        player.openInventory(inv);
    }

    public void openGatherersMenu(Player player, BuildProject project) {
        Inventory inv = Bukkit.createInventory(new GuiHolder("GATHERERS", project.getId(), 0), 54,
                me.minecavern.projects.util.BobTheme.ROSE + "Кто что добывает: " + ChatColor.stripColor(project.getDisplayName()));
        fillBorderRow(inv, 45, 53);
        int slot = 0;
        for (Map.Entry<String, Set<String>> e : project.getMaterialClaimers().entrySet()) {
            String key = e.getKey();
            MaterialProgress mp = project.getProgressCache().get(key);
            if (mp == null || mp.isComplete()) continue;
            for (String gatherer : e.getValue()) {
                if (slot >= 45) break;
                boolean isMe = gatherer.equalsIgnoreCase(player.getName());
                ItemStack icon = plugin.getCustomItemService().buildDisplayIcon(key, project.getCustomIcons().get(key));
                String matName = plugin.getCustomItemService().prettyName(key);
                List<String> lore = new ArrayList<>();
                lore.add(me.minecavern.projects.util.BobTheme.SAGE + "Ресурс: " + me.minecavern.projects.util.BobTheme.IVORY + matName);
                lore.add(me.minecavern.projects.util.BobTheme.CORAL + "Осталось собрать: " + me.minecavern.projects.util.BobTheme.IVORY + mp.getRemainingToGather());
                if (isMe || project.canManage(player)) {
                    lore.add("");
                    lore.add(me.minecavern.projects.util.BobTheme.CORAL + "ЛКМ — снять с добычи");
                }
                inv.setItem(slot++, makeButton(icon, me.minecavern.projects.util.BobTheme.SAND + gatherer + me.minecavern.projects.util.BobTheme.SLATE + " → " + matName,
                        lore, (isMe || project.canManage(player)) ? "UNCLAIM_GATHERER" : "NONE", project.getId(), key + "|" + gatherer));
            }
        }
        if (slot == 0) {
            inv.setItem(22, makeButton(new ItemStack(Material.BARRIER), me.minecavern.projects.util.BobTheme.SLATE + "Пока никто не взялся за добычу",
                    List.of(me.minecavern.projects.util.BobTheme.CHARCOAL + "Кликните по любому материалу в меню проекта!"), "NONE", "", ""));
        }
        for (BarterContract bc : project.getBarterContracts().values()) {
            if (bc.isCompleted() || slot >= 45) continue;
            ItemStack icon = plugin.getCustomItemService().buildDisplayIcon(bc.getRequiredItemKey(), project.getCustomIcons().get(bc.getRequiredItemKey()));
            ItemStack rew = bc.getRewardItem();
            String rewStr = rew != null ? (rew.getType().name() + " ×" + rew.getAmount()) : "Предмет";
            List<String> lore = List.of(
                    me.minecavern.projects.util.BobTheme.SAGE + "БАРТЕРНЫЙ КОНТРАКТ (физическая награда)",
                    me.minecavern.projects.util.BobTheme.SLATE + "▪ Сдано: " + me.minecavern.projects.util.BobTheme.IVORY + bc.getDeliveredAmount() + " / " + bc.getRequiredAmount(),
                    me.minecavern.projects.util.BobTheme.SLATE + "▪ Награда: " + me.minecavern.projects.util.BobTheme.EMERALD + rewStr,
                    me.minecavern.projects.util.BobTheme.SLATE + "▪ Статус: " + (bc.isClaimed() ? me.minecavern.projects.util.BobTheme.SAND + "Выполняет " + bc.getClaimerName() : me.minecavern.projects.util.BobTheme.EMERALD + "Свободен!"),
                    "",
                    bc.isClaimed() ? me.minecavern.projects.util.BobTheme.CORAL + "▸ Shift+ПКМ — отменить (для прораба)" : me.minecavern.projects.util.BobTheme.SAND + "▸ ЛКМ — взять бартерный контракт"
            );
            inv.setItem(slot++, makeButton(icon, me.minecavern.projects.util.BobTheme.SAGE + plugin.getCustomItemService().prettyName(bc.getRequiredItemKey()) + " ×" + bc.getRequiredAmount(),
                    lore, "BARTER_CLICK", project.getId(), bc.getId()));
        }
        if (project.canManage(player)) {
            inv.setItem(49, makeButton(new ItemStack(Material.DIAMOND), me.minecavern.projects.util.BobTheme.EMERALD + "+ Создать бартерный контракт",
                    List.of(me.minecavern.projects.util.BobTheme.SLATE + "Возьмите награду (алмазы) в руку и нажмите ЛКМ"), "MGR_BARTER_NEW", project.getId(), ""));
        }
        inv.setItem(45, makeButton(new ItemStack(Material.ARROW), me.minecavern.projects.util.BobTheme.SAND + "← Назад к проекту", List.of(), "OPEN_PROJECT", project.getId(), "0"));
        player.openInventory(inv);
    }

    public void openTeamMenu(Player player, BuildProject project) {
        Inventory inv = Bukkit.createInventory(new GuiHolder("TEAM", project.getId(), 0), 54,
                me.minecavern.projects.util.BobTheme.EMERALD + "Бригада: " + ChatColor.stripColor(project.getDisplayName()));
        fillBorderRow(inv, 45, 53);
        int slot = 0;
        for (Map.Entry<String, ProjectRole> e : project.getTeamRoles().entrySet()) {
            if (slot >= 45) break;
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            if (head.getItemMeta() instanceof SkullMeta sm) {
                sm.setOwningPlayer(Bukkit.getOfflinePlayer(e.getKey()));
                sm.setDisplayName(me.minecavern.projects.util.BobTheme.IVORY + e.getKey() + " — " + e.getValue().getDisplay());
                sm.setLore(List.of(me.minecavern.projects.util.BobTheme.SAND + "ЛКМ — сменить роль", me.minecavern.projects.util.BobTheme.CORAL + "ПКМ — удалить из бригады"));
                head.setItemMeta(sm);
            }
            inv.setItem(slot++, makeButton(head, me.minecavern.projects.util.BobTheme.IVORY + e.getKey() + " — " + e.getValue().getDisplay(),
                    List.of(me.minecavern.projects.util.BobTheme.SAND + "ЛКМ — сменить роль", me.minecavern.projects.util.BobTheme.CORAL + "ПКМ — удалить из бригады"),
                    "TEAM_EDIT_MEMBER", project.getId(), e.getKey()));
        }
        int reqSlot = 36;
        for (String reqNick : project.getPendingJoinRequests()) {
            if (reqSlot >= 45) break;
            inv.setItem(reqSlot++, makeButton(new ItemStack(Material.PAPER), me.minecavern.projects.util.BobTheme.SAND + "Заявка: " + me.minecavern.projects.util.BobTheme.IVORY + reqNick,
                    List.of(me.minecavern.projects.util.BobTheme.EMERALD + "ЛКМ — принять в стройку (+ авто-подписка)", me.minecavern.projects.util.BobTheme.CORAL + "ПКМ — отклонить заявку"),
                    "TEAM_HANDLE_REQ", project.getId(), reqNick));
        }
        inv.setItem(45, makeButton(new ItemStack(Material.ARROW), me.minecavern.projects.util.BobTheme.SAND + "← Назад в управление", List.of(), "OPEN_MANAGE", project.getId(), ""));
        inv.setItem(49, makeButton(new ItemStack(Material.EMERALD), me.minecavern.projects.util.BobTheme.EMERALD + "+ Добавить участника в бригаду",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "ЛКМ — ввести ник игрока в чат"), "MGR_TEAM_ADD", project.getId(), ""));
        player.openInventory(inv);
    }

    public void openSchematicHistoryMenu(Player player, BuildProject project) {
        Inventory inv = Bukkit.createInventory(new GuiHolder("SCHEM_HIST", project.getId(), 0), 54,
                me.minecavern.projects.util.BobTheme.ROSE + "Версии схем: " + ChatColor.stripColor(project.getDisplayName()));
        fillBorderRow(inv, 45, 53);
        int slot = 0;
        for (SchematicVersion sv : project.getSchematicHistory()) {
            if (slot >= 45) break;
            Material mat = sv.isApproved() ? Material.FILLED_MAP : Material.PAPER;
            List<String> lore = List.of(
                    me.minecavern.projects.util.BobTheme.SLATE + "Загрузил: " + me.minecavern.projects.util.BobTheme.IVORY + sv.getUploadedBy(),
                    me.minecavern.projects.util.BobTheme.SLATE + "Дата: " + me.minecavern.projects.util.BobTheme.IVORY + sv.getTimestamp(),
                    me.minecavern.projects.util.BobTheme.SLATE + "SHA-256: " + me.minecavern.projects.util.BobTheme.SAGE + sv.getShortHash(),
                    me.minecavern.projects.util.BobTheme.SLATE + "Блоков: " + me.minecavern.projects.util.BobTheme.IVORY + sv.getTotalBlocks() + " (" + sv.getBlockTypes() + " типов)",
                    me.minecavern.projects.util.BobTheme.SLATE + "Статус: " + (sv.isApproved() ? me.minecavern.projects.util.BobTheme.EMERALD + "УТВЕРЖДЕНА" : me.minecavern.projects.util.BobTheme.CORAL + "ОЖИДАЕТ УТВЕРЖДЕНИЯ"),
                    "",
                    sv.isApproved() ? me.minecavern.projects.util.BobTheme.SAND + "ЛКМ — откатиться | ПКМ — Оценить (предпросмотр)" : me.minecavern.projects.util.BobTheme.EMERALD + "ЛКМ — УТВЕРДИТЬ | ПКМ — Оценить (предпросмотр)"
            );
            inv.setItem(slot++, makeButton(new ItemStack(mat), me.minecavern.projects.util.BobTheme.COPPER + "Версия v" + sv.getVersion(),
                    lore, sv.isApproved() ? "SCHEM_ROLLBACK" : "SCHEM_APPROVE", project.getId(), String.valueOf(sv.getVersion())));
        }
        inv.setItem(45, makeButton(new ItemStack(Material.ARROW), me.minecavern.projects.util.BobTheme.SAND + "← Назад в управление", List.of(), "OPEN_MANAGE", project.getId(), ""));
        player.openInventory(inv);
    }

    public void openPrizePoolHub(Player player, BuildProject project, boolean editMode) {
        Inventory inv = Bukkit.createInventory(new GuiHolder("PRIZE_HUB", project.getId(), 0), 27,
                (editMode ? me.minecavern.projects.util.BobTheme.COPPER + "Настройка призов: " : me.minecavern.projects.util.BobTheme.COPPER + "Призы: ") + ChatColor.stripColor(project.getDisplayName()));
        fillBorderRow(inv, 0, 8);
        fillBorderRow(inv, 18, 26);

        int[] slots = {11, 13, 15};
        PrizePoolCategory[] cats = PrizePoolCategory.values();
        for (int i = 0; i < cats.length; i++) {
            PrizePoolCategory c = cats[i];
            int p1 = project.getPrizeItems(c, 1).size();
            int p2 = project.getPrizeItems(c, 2).size();
            int p3 = project.getPrizeItems(c, 3).size();
            List<String> lore = List.of(
                    me.minecavern.projects.util.BobTheme.SLATE + c.getDescription(),
                    "",
                    me.minecavern.projects.util.BobTheme.COPPER + "1 место: " + me.minecavern.projects.util.BobTheme.IVORY + p1 + " предм.",
                    me.minecavern.projects.util.BobTheme.IVORY + "2 место: " + me.minecavern.projects.util.BobTheme.IVORY + p2 + " предм.",
                    me.minecavern.projects.util.BobTheme.SAND + "3 место: " + me.minecavern.projects.util.BobTheme.IVORY + p3 + " предм.",
                    "",
                    editMode ? me.minecavern.projects.util.BobTheme.EMERALD + "ЛКМ — открыть сундук и положить призы" : me.minecavern.projects.util.BobTheme.SAGE + "ЛКМ — посмотреть призы"
            );
            inv.setItem(slots[i], makeButton(new ItemStack(c.getIcon()), c.getTitle(), lore,
                    "OPEN_PRIZE_CAT", project.getId(), c.name() + "|" + (editMode ? "EDIT" : "VIEW")));
        }

        inv.setItem(22, makeButton(new ItemStack(Material.ARROW), me.minecavern.projects.util.BobTheme.SAND + "← Назад",
                List.of(), editMode ? "OPEN_MGR_ECO" : "OPEN_PROJECT", project.getId(), "0"));
        player.openInventory(inv);
    }

    public void openPrizePoolChest(Player player, BuildProject project, PrizePoolCategory cat, boolean editMode) {
        if (editMode) {
            String lockKey = project.getId().toLowerCase(Locale.ROOT) + "|" + cat.name();
            UUID existing = activePrizeEditors.putIfAbsent(lockKey, player.getUniqueId());
            if (existing != null && !existing.equals(player.getUniqueId())) {
                Player who = Bukkit.getPlayer(existing);
                if (who != null && who.isOnline()) {
                    player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAND + "Этот призовой пул сейчас редактирует "
                            + me.minecavern.projects.util.BobTheme.IVORY + who.getName() + me.minecavern.projects.util.BobTheme.SAND + ". Открыт режим просмотра.");
                    editMode = false;
                } else {
                    activePrizeEditors.put(lockKey, player.getUniqueId());
                }
            }
        }
        String holderType = (editMode ? "PRIZE_EDIT_" : "PRIZE_VIEW_") + cat.name();
        Inventory inv = Bukkit.createInventory(new GuiHolder(holderType, project.getId(), 0), 45,
                (editMode ? ChatColor.DARK_GREEN + "Клади призы: " : me.minecavern.projects.util.BobTheme.COPPER + "Призы: ") + ChatColor.stripColor(cat.getTitle()));

        fillBorderRow(inv, 0, 8);
        fillBorderRow(inv, 36, 44);
        inv.setItem(17, makeButton(new ItemStack(Material.GRAY_STAINED_GLASS_PANE), " ", List.of(), "NONE", "", ""));
        inv.setItem(26, makeButton(new ItemStack(Material.GRAY_STAINED_GLASS_PANE), " ", List.of(), "NONE", "", ""));
        inv.setItem(35, makeButton(new ItemStack(Material.GRAY_STAINED_GLASS_PANE), " ", List.of(), "NONE", "", ""));

        inv.setItem(9, makeButton(new ItemStack(Material.GOLD_BLOCK), me.minecavern.projects.util.BobTheme.COPPER + "1. 1-е место (7 слотов →)",
                List.of(editMode ? me.minecavern.projects.util.BobTheme.EMERALD + "Положите предметы в ячейки справа" : me.minecavern.projects.util.BobTheme.SLATE + "Награда за 1 место"), "NONE", "", ""));
        inv.setItem(18, makeButton(new ItemStack(Material.IRON_BLOCK), me.minecavern.projects.util.BobTheme.IVORY + "2. 2-е место (7 слотов →)",
                List.of(editMode ? me.minecavern.projects.util.BobTheme.EMERALD + "Положите предметы в ячейки справа" : me.minecavern.projects.util.BobTheme.SLATE + "Награда за 2 место"), "NONE", "", ""));
        inv.setItem(27, makeButton(new ItemStack(Material.COPPER_BLOCK), me.minecavern.projects.util.BobTheme.SAND + "3. 3-е место (7 слотов →)",
                List.of(editMode ? me.minecavern.projects.util.BobTheme.EMERALD + "Положите предметы в ячейки справа" : me.minecavern.projects.util.BobTheme.SLATE + "Награда за 3 место"), "NONE", "", ""));

        int[][] rows = {{10, 16}, {19, 25}, {28, 34}};
        for (int place = 1; place <= 3; place++) {
            List<ItemStack> items = project.getPrizeItems(cat, place);
            for (int i = 0; i < items.size() && (rows[place - 1][0] + i) <= rows[place - 1][1]; i++) {
                inv.setItem(rows[place - 1][0] + i, items.get(i).clone());
            }
        }

        inv.setItem(40, makeButton(new ItemStack(Material.ARROW),
                editMode ? me.minecavern.projects.util.BobTheme.EMERALD + "Сохранить и назад" : me.minecavern.projects.util.BobTheme.SAND + "← Назад",
                List.of(editMode ? me.minecavern.projects.util.BobTheme.SLATE + "Призы сохраняются автоматически при закрытии" : ""),
                "OPEN_PRIZE_HUB", project.getId(), editMode ? "EDIT" : "VIEW"));
        player.openInventory(inv);
    }

    public void openSupplyMenu(Player player, BuildProject project) {
        Inventory inv = Bukkit.createInventory(new GuiHolder("SUPPLY", project.getId(), 0), 54,
                me.minecavern.projects.util.BobTheme.COPPER + "Биржа поставок: " + ChatColor.stripColor(project.getDisplayName()));
        fillBorderRow(inv, 45, 53);
        int slot = 0;
        for (SupplyOrder o : project.getSupplyOrders().values()) {
            if (o.isCompleted() || slot >= 45) continue;
            ItemStack icon = plugin.getCustomItemService().buildDisplayIcon(o.getItemKey(), project.getCustomIcons().get(o.getItemKey()));
            String matName = plugin.getCustomItemService().prettyName(o.getItemKey());
            List<String> lore = List.of(
                    me.minecavern.projects.util.BobTheme.SLATE + "Заявка: " + me.minecavern.projects.util.BobTheme.IVORY + o.getOrderId() + " (от " + o.getCreatedBy() + ")",
                    me.minecavern.projects.util.BobTheme.SAGE + "Осталось принести: " + me.minecavern.projects.util.BobTheme.IVORY + o.getRemaining() + " / " + o.getRequiredAmount(),
                    me.minecavern.projects.util.BobTheme.EMERALD + "Награда из фонда: " + me.minecavern.projects.util.BobTheme.IVORY + (int) o.getRewardAmount() + " " + plugin.getCurrencyName(),
                    me.minecavern.projects.util.BobTheme.SAND + "Исполнитель: " + me.minecavern.projects.util.BobTheme.IVORY + (o.getClaimedBy() != null ? o.getClaimedBy() : "Свободно"),
                    "",
                    me.minecavern.projects.util.BobTheme.COPPER + "ЛКМ — взять заявку на себя"
            );
            inv.setItem(slot++, makeButton(icon, me.minecavern.projects.util.BobTheme.SAND + matName + " x" + o.getRemaining(), lore, "TAKE_SUPPLY", project.getId(), o.getOrderId()));
        }
        inv.setItem(45, makeButton(new ItemStack(Material.ARROW), me.minecavern.projects.util.BobTheme.SAND + "← Назад к проекту", List.of(), "OPEN_PROJECT", project.getId(), "0"));
        inv.setItem(49, makeButton(new ItemStack(Material.GOLD_BLOCK), me.minecavern.projects.util.BobTheme.COPPER + "Фонд проекта (Эскроу): " + (int) project.getRewardPool(),
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Пополнить: /bob fund " + project.getId() + " <сумма>",
                        me.minecavern.projects.util.BobTheme.SLATE + "Создать заявку: /bob supply request " + project.getId() + " <мат> <кол-во> [награда]"), "NONE", "", ""));
        player.openInventory(inv);
    }

    public void openGalleryMenu(Player player) {
        Inventory inv = Bukkit.createInventory(new GuiHolder("GALLERY", null, 0), 54,
                me.minecavern.projects.util.BobTheme.COPPER + "Витрина завершённых проектов");
        fillBorderRow(inv, 45, 53);
        int slot = 10;
        for (BuildProject p : plugin.getProjectManager().getProjects()) {
            if (p.getState() != ProjectState.COMPLETED || slot >= 44) continue;
            if (slot % 9 == 8) slot += 2;
            if (slot % 9 == 0) slot += 1;
            List<String> lore = new ArrayList<>();
            lore.add(me.minecavern.projects.util.BobTheme.SAGE + "Архитектор: " + me.minecavern.projects.util.BobTheme.IVORY + p.getOwnerName());
            lore.add(me.minecavern.projects.util.BobTheme.SLATE + "Дата завершения: " + me.minecavern.projects.util.BobTheme.IVORY + (p.getCompletedAt() != null ? p.getCompletedAt() : "—"));
            lore.add(me.minecavern.projects.util.BobTheme.SAND + "Затрачено материалов: " + me.minecavern.projects.util.BobTheme.IVORY + p.getTotalRequiredBlocksCount() + " блоков");
            lore.add(me.minecavern.projects.util.BobTheme.EMERALD + "Бригада: " + me.minecavern.projects.util.BobTheme.IVORY + (p.getTeamRoles().isEmpty() ? "—" : String.join(", ", p.getTeamRoles().keySet())));
            if (p.getFirstBlockPlacer() != null) {
                lore.add(me.minecavern.projects.util.BobTheme.COPPER + "Первый камень: " + me.minecavern.projects.util.BobTheme.IVORY + p.getFirstBlockPlacer() + me.minecavern.projects.util.BobTheme.CHARCOAL + " (" + p.getFirstBlockAt() + ")");
            }
            if (p.getLastBlockPlacer() != null) {
                lore.add(me.minecavern.projects.util.BobTheme.ROSE + "Последний камень: " + me.minecavern.projects.util.BobTheme.IVORY + p.getLastBlockPlacer() + me.minecavern.projects.util.BobTheme.CHARCOAL + " (" + p.getLastBlockAt() + ")");
            }
            lore.add("");
            lore.add(me.minecavern.projects.util.BobTheme.COPPER + "ЛКМ — посмотреть Топ-30 строителей");
            inv.setItem(slot++, makeButton(new ItemStack(Material.EMERALD_BLOCK), me.minecavern.projects.util.BobTheme.COPPER + "◈ " + p.getDisplayName(), lore, "OPEN_TOP30", p.getId(), ""));
        }
        inv.setItem(45, makeButton(new ItemStack(Material.ARROW), me.minecavern.projects.util.BobTheme.SAND + "← Назад", List.of(), "OPEN_MAIN", "", ""));
        player.openInventory(inv);
    }

    public void openSeasonLeagueMenu(Player player) {
        Inventory inv = Bukkit.createInventory(new GuiHolder("LEAGUE", null, 0), 54,
                me.minecavern.projects.util.BobTheme.ROSE + "Лига строителей — " + plugin.getSeasonLeagueService().getSeasonName());
        fillBorderRow(inv, 45, 53);
        List<SeasonLeagueEntry> top = plugin.getSeasonLeagueService().getTop(30);
        for (int i = 0; i < top.size() && i < 30; i++) {
            SeasonLeagueEntry e = top.get(i);
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            if (head.getItemMeta() instanceof SkullMeta sm) {
                sm.setOwningPlayer(Bukkit.getOfflinePlayer(e.getPlayerName()));
                sm.setDisplayName(me.minecavern.projects.util.BobTheme.COPPER + "#" + (i + 1) + " " + me.minecavern.projects.util.BobTheme.IVORY + e.getPlayerName() + " " + e.getTierName());
                sm.setLore(List.of(
                        me.minecavern.projects.util.BobTheme.SAND + "Сезонный счёт: " + me.minecavern.projects.util.BobTheme.IVORY + e.getTotalScore(),
                        me.minecavern.projects.util.BobTheme.EMERALD + "Чистые блоки: " + me.minecavern.projects.util.BobTheme.IVORY + e.getNetBlocks(),
                        me.minecavern.projects.util.BobTheme.COPPER + "Вклад в фонды: " + me.minecavern.projects.util.BobTheme.IVORY + (int) e.getFundedAmount() + " " + plugin.getCurrencyName(),
                        me.minecavern.projects.util.BobTheme.SAGE + "Закрыто поставок: " + me.minecavern.projects.util.BobTheme.IVORY + e.getClosedSupplies()
                ));
                head.setItemMeta(sm);
            }
            inv.setItem(i, head);
        }
        inv.setItem(45, makeButton(new ItemStack(Material.ARROW), me.minecavern.projects.util.BobTheme.SAND + "← Назад", List.of(), "OPEN_MAIN", "", ""));
        player.openInventory(inv);
    }

    public void openQuestsMenu(Player player) {
        Inventory inv = Bukkit.createInventory(new GuiHolder("QUESTS", null, 0), 54,
                me.minecavern.projects.util.BobTheme.ROSE + "Общие квесты сервера");
        fillBorderRow(inv, 45, 53);

        ServerQuest active = plugin.getQuestManager().getActiveQuest();
        if (active != null) {
            inv.setItem(4, makeButton(new ItemStack(Material.NETHER_STAR), me.minecavern.projects.util.BobTheme.COPPER + "Активный: " + active.getName(),
                    List.of(me.minecavern.projects.util.BobTheme.SLATE + active.getDescription(),
                            me.minecavern.projects.util.BobTheme.SAND + "Прогресс: " + me.minecavern.projects.util.BobTheme.IVORY + active.getCurrentProgress() + " / " + active.getGoal(),
                            me.minecavern.projects.util.BobTheme.EMERALD + "Награда: " + me.minecavern.projects.util.BobTheme.IVORY + (int) active.getRewardMoney() + " " + plugin.getCurrencyName(),
                            me.minecavern.projects.util.BobTheme.SAGE + "ЛКМ — показать/скрыть полосу квеста"), "TOGGLE_BOSSBAR", "", ""));

            int slot = 19;
            int rank = 1;
            for (Map.Entry<UUID, Integer> e : active.getTopContributors(10)) {
                if (slot == 26) slot = 28;
                OfflinePlayer op = Bukkit.getOfflinePlayer(e.getKey());
                ItemStack head = new ItemStack(Material.PLAYER_HEAD);
                if (head.getItemMeta() instanceof SkullMeta sm) {
                    sm.setOwningPlayer(op);
                    sm.setDisplayName(me.minecavern.projects.util.BobTheme.SAND + "#" + rank++ + " " + me.minecavern.projects.util.BobTheme.IVORY + (op.getName() != null ? op.getName() : "Player"));
                    sm.setLore(List.of(me.minecavern.projects.util.BobTheme.EMERALD + "Вклад в квест: " + me.minecavern.projects.util.BobTheme.IVORY + e.getValue()));
                    head.setItemMeta(sm);
                }
                inv.setItem(slot++, head);
            }
        } else {
            inv.setItem(4, makeButton(new ItemStack(Material.BOOK), me.minecavern.projects.util.BobTheme.SLATE + "Сейчас нет активного квеста",
                    List.of(), "NONE", "", ""));
        }

        if (player.hasPermission("boblitematics.admin") || player.hasPermission("minecavern.projects.admin")) {
            int slot = 37;
            for (ServerQuest tpl : plugin.getQuestManager().getTemplates()) {
                if (slot >= 44) break;
                inv.setItem(slot++, makeButton(new ItemStack(Material.LIME_DYE), me.minecavern.projects.util.BobTheme.EMERALD + "Запустить: " + tpl.getName(),
                        List.of(me.minecavern.projects.util.BobTheme.SLATE + tpl.getDescription(), me.minecavern.projects.util.BobTheme.SAND + "Цель: " + tpl.getGoal()),
                        "ADMIN_START_QUEST", tpl.getId(), ""));
            }
            if (active != null) {
                inv.setItem(53, makeButton(new ItemStack(Material.RED_WOOL), me.minecavern.projects.util.BobTheme.CORAL + "Остановить квест",
                        List.of(), "ADMIN_STOP_QUEST", "", ""));
            }
        }

        inv.setItem(45, makeButton(new ItemStack(Material.ARROW), me.minecavern.projects.util.BobTheme.SAND + "← Назад к проектам", List.of(), "OPEN_MAIN", "", ""));
        player.openInventory(inv);
    }

    public void openTransferConfirm(Player player, BuildProject project, String targetName) {
        Inventory inv = Bukkit.createInventory(new GuiHolder("TRANSFER_CONFIRM", project.getId(), 0), 27,
                me.minecavern.projects.util.BobTheme.COPPER + "Передать проект: " + ChatColor.stripColor(project.getDisplayName()));
        fillBorderRow(inv, 0, 8);
        fillBorderRow(inv, 18, 26);

        inv.setItem(4, makeButton(new ItemStack(Material.GOLDEN_HELMET),
                me.minecavern.projects.util.BobTheme.COPPER + "ПОДТВЕРЖДЕНИЕ ПЕРЕДАЧИ ПРАВ",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Проект: " + me.minecavern.projects.util.BobTheme.IVORY + project.getDisplayName(),
                        me.minecavern.projects.util.BobTheme.SLATE + "Новый Главный строитель: " + me.minecavern.projects.util.BobTheme.COPPER + targetName,
                        me.minecavern.projects.util.BobTheme.SLATE + "Ваша новая роль: " + me.minecavern.projects.util.BobTheme.ROSE + "Помощник Гл. строителя",
                        "",
                        me.minecavern.projects.util.BobTheme.CORAL + "После передачи удалять, завершать и передавать",
                        me.minecavern.projects.util.BobTheme.CORAL + "проект сможет только новый Главный строитель!"),
                "NONE", "", ""));
        inv.setItem(11, makeButton(new ItemStack(Material.LIME_WOOL), me.minecavern.projects.util.BobTheme.EMERALD + "✔ ДА, ПЕРЕДАТЬ ПРОЕКТ",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Назначить " + me.minecavern.projects.util.BobTheme.IVORY + targetName + me.minecavern.projects.util.BobTheme.SLATE + " Главным строителем"),
                "MGR_TRANSFER_EXEC", project.getId(), targetName));
        inv.setItem(15, makeButton(new ItemStack(Material.RED_WOOL), me.minecavern.projects.util.BobTheme.CORAL + "✖ ОТМЕНА",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Вернуться в управление проектом"),
                "OPEN_MANAGE", project.getId(), ""));
        player.openInventory(inv);
    }

    public void openDeleteConfirm(Player player, BuildProject project) {
        Inventory inv = Bukkit.createInventory(new GuiHolder("CONFIRM_DELETE", project.getId(), 0), 27,
                ChatColor.DARK_RED + "Удалить " + project.getId() + "?");
        inv.setItem(11, makeButton(new ItemStack(Material.RED_WOOL), me.minecavern.projects.util.BobTheme.CORAL + "ДА, УДАЛИТЬ ЗОНУ",
                List.of(me.minecavern.projects.util.BobTheme.SLATE + "Блоки в мире останутся нетронутыми"), "MGR_DELETE_CONFIRM", project.getId(), ""));
        inv.setItem(15, makeButton(new ItemStack(Material.LIME_WOOL), me.minecavern.projects.util.BobTheme.EMERALD + "Отмена",
                List.of(), "OPEN_MANAGE", project.getId(), ""));
        player.openInventory(inv);
    }

    public void openOwnerQuestLeaderboard(Player player, String ownerName, String backProjectId) {
        Inventory inv = Bukkit.createInventory(new GuiHolder("OWNER_QTOP", ownerName, 0), 54,
                me.minecavern.projects.util.BobTheme.EMERALD + "Квест-импакт для " + ownerName);
        fillBorderRow(inv, 45, 53);

        List<QuestPointsEntry> top = plugin.getBuilderQuestService().getOwnerLeaderboard(ownerName, 30);
        for (int i = 0; i < top.size() && i < 30; i++) {
            QuestPointsEntry e = top.get(i);
            int rank = i + 1;
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            if (head.getItemMeta() instanceof SkullMeta sm) {
                sm.setOwningPlayer(Bukkit.getOfflinePlayer(e.getPlayerName()));
                String rc = rank == 1 ? me.minecavern.projects.util.BobTheme.COPPER.toString() : (rank <= 3 ? me.minecavern.projects.util.BobTheme.SAND.toString() : me.minecavern.projects.util.BobTheme.SAGE.toString());
                sm.setDisplayName(rc + "#" + rank + " " + me.minecavern.projects.util.BobTheme.IVORY + e.getPlayerName());
                sm.setLore(List.of(
                        me.minecavern.projects.util.BobTheme.COPPER + "Всего очков квестов: " + me.minecavern.projects.util.BobTheme.IVORY + e.getTotalPoints(),
                        me.minecavern.projects.util.BobTheme.SAGE + "За принос материалов: " + me.minecavern.projects.util.BobTheme.IVORY + e.getMaterialPoints(),
                        me.minecavern.projects.util.BobTheme.EMERALD + "За спринты прогресса: " + me.minecavern.projects.util.BobTheme.IVORY + e.getProgressPoints()
                ));
                head.setItemMeta(sm);
            }
            inv.setItem(i, head);
        }
        if (top.isEmpty()) {
            inv.setItem(13, makeButton(new ItemStack(Material.BARRIER), me.minecavern.projects.util.BobTheme.SLATE + "Очков квестов пока нет",
                    List.of(me.minecavern.projects.util.BobTheme.CHARCOAL + "Приносите приоритетные ресурсы в сундуки или участвуйте в спринтах!"), "NONE", "", ""));
        }
        if (backProjectId != null && !backProjectId.isEmpty()) {
            inv.setItem(45, makeButton(new ItemStack(Material.ARROW), me.minecavern.projects.util.BobTheme.SAND + "← Назад к проекту", List.of(), "OPEN_PROJECT", backProjectId, "0"));
        } else {
            inv.setItem(45, makeButton(new ItemStack(Material.ARROW), me.minecavern.projects.util.BobTheme.SAND + "← Назад", List.of(), "OPEN_MAIN", "", ""));
        }
        player.openInventory(inv);
    }

    public void openTop30Builders(Player player, BuildProject project) {
        Inventory inv = Bukkit.createInventory(new GuiHolder("TOP30", project.getId(), 0), 54,
                me.minecavern.projects.util.BobTheme.COPPER + "Топ-30: " + ChatColor.stripColor(project.getDisplayName()));
        fillBorderRow(inv, 45, 53);

        List<BuilderStat> top = project.getTopBuilders(30);
        int totalNet = Math.max(1, project.getTotalNetPlacedByBuilders());

        for (int i = 0; i < top.size() && i < 30; i++) {
            BuilderStat stat = top.get(i);
            int rank = i + 1;
            double share = (stat.getNetPlaced() * 100.0) / totalNet;

            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            if (head.getItemMeta() instanceof SkullMeta meta) {
                meta.setOwningPlayer(Bukkit.getOfflinePlayer(stat.getPlayerName()));
                String rankColor = rank == 1 ? me.minecavern.projects.util.BobTheme.COPPER.toString() : (rank <= 3 ? me.minecavern.projects.util.BobTheme.SAND.toString() : me.minecavern.projects.util.BobTheme.SAGE.toString());
                meta.setDisplayName(rankColor + "#" + rank + " " + me.minecavern.projects.util.BobTheme.IVORY + stat.getPlayerName());
                meta.setLore(List.of(
                        me.minecavern.projects.util.BobTheme.EMERALD + "Чистый вклад: " + me.minecavern.projects.util.BobTheme.IVORY + stat.getNetPlaced(),
                        me.minecavern.projects.util.BobTheme.SLATE + "Поставлено: " + me.minecavern.projects.util.BobTheme.IVORY + stat.getPlaced() + " | Сломано: " + stat.getBroken(),
                        me.minecavern.projects.util.BobTheme.SAND + "Доля в стройке: " + me.minecavern.projects.util.BobTheme.IVORY + String.format(Locale.US, "%.1f%%", share)
                ));
                head.setItemMeta(meta);
            }
            inv.setItem(i, head);
        }

        inv.setItem(45, makeButton(new ItemStack(Material.ARROW), me.minecavern.projects.util.BobTheme.SAND + "← Назад к проекту", List.of(), "OPEN_PROJECT", project.getId(), "0"));
        if (project.canManage(player)) {
            inv.setItem(49, makeButton(new ItemStack(Material.COMPASS), me.minecavern.projects.util.BobTheme.SAGE + "Обновить статистику блоков",
                    List.of(me.minecavern.projects.util.BobTheme.SLATE + "Пересчитать вклад всех строителей зоны"), "SYNC_COREPROTECT", project.getId(), ""));
        }
        player.openInventory(inv);
    }

    private void fillBorderRow(Inventory inv, int from, int to) {
        ItemStack pane = makeButton(new ItemStack(Material.BLACK_STAINED_GLASS_PANE), " ", List.of(), "NONE", "", "");
        for (int i = from; i <= to; i++) inv.setItem(i, pane);
    }

    private void fillFullFrame(Inventory inv) {
        int size = inv.getSize();
        fillBorderRow(inv, 0, 8);
        fillBorderRow(inv, size - 9, size - 1);
        ItemStack side = makeButton(new ItemStack(Material.GRAY_STAINED_GLASS_PANE), " ", List.of(), "NONE", "", "");
        for (int r = 1; r < (size / 9) - 1; r++) {
            inv.setItem(r * 9, side);
            inv.setItem(r * 9 + 8, side);
        }
    }

    private String formatGuiProgressBar(double percent) {
        int filled = (int) Math.round(Math.max(0.0, Math.min(100.0, percent)) / 10.0);
        return me.minecavern.projects.util.BobTheme.EMERALD + "█".repeat(filled) + me.minecavern.projects.util.BobTheme.CHARCOAL + "░".repeat(10 - filled)
                + me.minecavern.projects.util.BobTheme.IVORY + " " + String.format(Locale.US, "%.1f%%", percent);
    }

    private ItemStack makeButton(ItemStack stack, String title, List<String> lore, String action, String target, String extra) {
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(title);
            meta.setLore(lore);
            meta.addItemFlags(ItemFlag.values());
            meta.getPersistentDataContainer().set(actionKey, PersistentDataType.STRING, action);
            meta.getPersistentDataContainer().set(targetKey, PersistentDataType.STRING, target);
            meta.getPersistentDataContainer().set(extraKey, PersistentDataType.STRING, extra);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private boolean isPrizeEditableSlot(int rawSlot) {
        return (rawSlot >= 10 && rawSlot <= 16) || (rawSlot >= 19 && rawSlot <= 25) || (rawSlot >= 28 && rawSlot <= 34);
    }

    @EventHandler
    public void onCategoryEditorClick(InventoryClickEvent event) {
        Inventory topInv = event.getView().getTopInventory();
        if (!(topInv.getHolder() instanceof GuiHolder holder)) return;
        if (!holder.type().startsWith("CAT_EDIT|")) return;
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (event.getRawSlot() < topInv.getSize()) return;
        ItemStack clickedInvItem = event.getCurrentItem();
        if (clickedInvItem == null || clickedInvItem.getType().isAir()) return;
        BuildProject proj = plugin.getProjectManager().getProject(holder.projectId());
        if (proj == null) return;
        String cid = holder.type().substring("CAT_EDIT|".length());
        StorageCategory cat = proj.getStorageRegistry().getCategories().get(cid);
        if (cat == null) return;
        String key = plugin.getCustomItemService().identify(clickedInvItem);
        if (key == null) return;
        event.setCancelled(true);
        if (cat.getAllowedItemKeys().add(key)) {
            if (cat.getIcon() == Material.CHEST) cat.setIcon(clickedInvItem.getType());
            plugin.getProjectManager().saveAll();
            player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.4f);
        }
        Bukkit.getScheduler().runTask(plugin, () -> openCategoryChestEditor(player, proj, cat));
    }

    @EventHandler
    public void onPrizeEditorClose(InventoryCloseEvent event) {
        Inventory topInv = event.getView().getTopInventory();
        if (!(topInv.getHolder() instanceof GuiHolder holder)) return;
        if (!holder.type().startsWith("PRIZE_EDIT_")) return;
        BuildProject p = plugin.getProjectManager().getProject(holder.projectId());
        if (p == null) return;
        PrizePoolCategory cat = PrizePoolCategory.valueOf(holder.type().substring("PRIZE_EDIT_".length()));
        String lockKey = p.getId().toLowerCase(Locale.ROOT) + "|" + cat.name();
        UUID lockOwner = activePrizeEditors.get(lockKey);
        if (lockOwner != null && !lockOwner.equals(event.getPlayer().getUniqueId())) return;
        activePrizeEditors.remove(lockKey);
        Inventory inv = topInv;

        int[][] rows = {{10, 16}, {19, 25}, {28, 34}};
        for (int place = 1; place <= 3; place++) {
            List<ItemStack> items = new ArrayList<>();
            for (int s = rows[place - 1][0]; s <= rows[place - 1][1]; s++) {
                ItemStack is = inv.getItem(s);
                if (is != null && !is.getType().isAir()) items.add(is.clone());
            }
            p.setPrizeItems(cat, place, items);
        }
        plugin.getProjectManager().saveAll();
        if (event.getPlayer() instanceof Player pl) {
            pl.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "Призовой пул «" + cat.getTitle() + me.minecavern.projects.util.BobTheme.EMERALD + "» сохранён!");
        }
    }

    @EventHandler
    public void onPrizeDrag(InventoryDragEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof GuiHolder holder)) return;
        if (!holder.type().startsWith("PRIZE_EDIT_")) {
            event.setCancelled(true);
            return;
        }
        int topSize = event.getView().getTopInventory().getSize();
        for (int rawSlot : event.getRawSlots()) {
            if (rawSlot < topSize && !isPrizeEditableSlot(rawSlot)) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        Inventory topInv = event.getView().getTopInventory();
        if (!(topInv.getHolder() instanceof GuiHolder holder)) return;
        if (holder.type().startsWith("PRIZE_EDIT_")) {
            int raw = event.getRawSlot();
            int topSize = topInv.getSize();
            // Защита от вытягивания декоративных иконок двойным кликом (COLLECT_TO_CURSOR)
            if (event.getAction() == org.bukkit.event.inventory.InventoryAction.COLLECT_TO_CURSOR) {
                event.setCancelled(true);
                return;
            }
            // Разрешаем свободно класть/забирать/перетаскивать предметы в нижний инвентарь и в 21 призовую ячейку!
            if (raw < 0 || raw >= topSize || isPrizeEditableSlot(raw)) {
                event.setCancelled(false);
                return;
            }
        }
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) return;

        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || clicked.getItemMeta() == null) return;
        var pdc = clicked.getItemMeta().getPersistentDataContainer();
        String action = pdc.get(actionKey, PersistentDataType.STRING);
        String target = pdc.get(targetKey, PersistentDataType.STRING);
        String extra = pdc.get(extraKey, PersistentDataType.STRING);
        if (action == null || action.equals("NONE")) return;

        BuildProject p = (target != null && !target.isEmpty()) ? plugin.getProjectManager().getProject(target) : null;
        int page = 0;
        try { if (extra != null && !extra.isEmpty()) page = Integer.parseInt(extra); } catch (NumberFormatException ignored) {}

        try {
            handleGuiAction(event, player, p, action, target, extra, page);
        } catch (Exception e) {
            plugin.getLogger().warning("Ошибка в GUI-действии '" + action + "': " + e.getMessage());
            player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "Произошла ошибка при обработке кнопки. Попробуйте снова.");
        }
    }

    private void handleGuiAction(InventoryClickEvent event, Player player, BuildProject p, String action, String target, String extra, int page) {
        switch (action) {
            case "OPEN_PROFILE" -> openPlayerProfileMenu(player);
            case "FIND_MISSING" -> {
                if (p != null && plugin.getSmartBuildService() != null) {
                    player.closeInventory();
                    plugin.getSmartBuildService().triggerMissingHighlight(player, p);
                }
            }
            case "OPEN_SMART_DIALOG" -> {
                if (p != null && p.canManage(player)) {
                    plugin.getModernDialogService().openSmartBuildDialog(player, p);
                }
            }
            case "MGR_BIND_TABLE" -> {
                if (p != null && p.canManage(player) && plugin.getSmartBuildService() != null) {
                    player.closeInventory();
                    plugin.getSmartBuildService().bindBlueprintTable(p, player, player.getTargetBlockExact(6));
                }
            }
            case "TOGGLE_RADAR" -> {
                if (plugin.getSmartBuildService() != null) {
                    boolean on = plugin.getSmartBuildService().toggleRadar(player);
                    player.sendMessage(plugin.getChatPrefix() + (on ? me.minecavern.projects.util.BobTheme.EMERALD + "Радар блоков включён!" : me.minecavern.projects.util.BobTheme.SAND + "Радар блоков выключен."));
                    openPlayerProfileMenu(player);
                }
            }
            case "TOGGLE_SOUNDS" -> {
                if (plugin.getSmartBuildService() != null) {
                    boolean on = plugin.getSmartBuildService().toggleSounds(player);
                    player.sendMessage(plugin.getChatPrefix() + (on ? me.minecavern.projects.util.BobTheme.EMERALD + "Звуки комбо включены!" : me.minecavern.projects.util.BobTheme.SAND + "Звуки комбо выключены."));
                    openPlayerProfileMenu(player);
                }
            }
            case "OPEN_JOURNAL" -> { if (p != null) openProjectJournalMenu(player, p, extra != null ? extra : "ALL"); }
            case "JOURNAL_GIVE_BOOK" -> {
                if (p == null) return;
                ItemStack book = new ItemStack(Material.WRITTEN_BOOK);
                org.bukkit.inventory.meta.BookMeta bm = (org.bukkit.inventory.meta.BookMeta) book.getItemMeta();
                if (bm != null) {
                    bm.setTitle("Журнал: " + ChatColor.stripColor(p.getDisplayName()));
                    bm.setAuthor(p.getOwnerName());
                    StringBuilder pageBuf = new StringBuilder("Журнал стройки\n«" + ChatColor.stripColor(p.getDisplayName()) + "»\n\n");
                    int count = 0;
                    for (ProjectJournalEntry je : p.getJournal()) {
                        String line = "[" + je.time() + "] " + je.message() + "\n";
                        if (pageBuf.length() + line.length() > 230) {
                            bm.addPage(pageBuf.toString());
                            pageBuf.setLength(0);
                        }
                        pageBuf.append(line);
                        if (++count >= 25) break;
                    }
                    if (!pageBuf.isEmpty()) bm.addPage(pageBuf.toString());
                    book.setItemMeta(bm);
                }
                player.getInventory().addItem(book);
                player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "Ванильная книга Журнала Прораба выдана вам в инвентарь!");
                player.closeInventory();
            }
            case "MGR_BIND_SAFE" -> {
                if (p == null || !p.canManage(player)) return;
                player.closeInventory();
                org.bukkit.block.Block tb = player.getTargetBlockExact(6);
                plugin.getVanillaEconomyService().bindEscrowSafe(p, player, tb);
            }
            case "MGR_BARTER_NEW" -> { if (p != null) plugin.getModernDialogService().openCreateBarterDialog(player, p); }
            case "OPEN_SPEC_DLG" -> { if (p != null) plugin.getModernDialogService().openSpecRequirementsDialog(player, p); }
            case "BARTER_CLICK" -> {
                if (p == null || extra == null) return;
                if (event.isShiftClick() && event.isRightClick() && p.canManage(player)) {
                    plugin.getVanillaEconomyService().cancelBarterContract(p, player, extra);
                } else {
                    plugin.getVanillaEconomyService().claimBarterContract(p, player, extra);
                }
                openSupplyMenu(player, p);
            }
            case "OPEN_STORAGE_HUB" -> { if (p != null) openStorageHubMenu(player, p); }
            case "STORAGE_NEW_CAT" -> { if (p != null) plugin.getModernDialogService().openCreateCategoryDialog(player, p); }
            case "STORAGE_SETTINGS_DLG" -> { if (p != null) plugin.getModernDialogService().openStorageSettingsDialog(player, p); }
            case "STORAGE_TOGGLE_DBG" -> {
                if (p != null) {
                    plugin.getStorageDebugVisualizer().toggle(player, p);
                    openStorageHubMenu(player, p);
                }
            }
            case "STORAGE_GIVE_WAND" -> {
                if (p != null) {
                    plugin.getSmartStorageService().giveStorageWand(player, p, "стройка");
                    player.closeInventory();
                }
            }
            case "STORAGE_AUDIT_CP" -> {
                if (p != null) {
                    player.closeInventory();
                    plugin.getSmartStorageService().auditTargetContainerWithCoreProtect(player, p);
                }
            }
            case "STORAGE_CAT_CLICK" -> {
                if (p == null || extra == null) return;
                StorageCategory cat = p.getStorageRegistry().getCategories().get(extra);
                if (cat == null) { openStorageHubMenu(player, p); return; }
                if (event.isShiftClick() && event.isRightClick()) {
                    p.getStorageRegistry().getCategories().remove(extra);
                    plugin.getProjectManager().saveAll();
                    player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAND + "Категория «" + cat.getDisplayName() + "» удалена.");
                    openStorageHubMenu(player, p);
                } else if (event.isRightClick()) {
                    plugin.getSmartStorageService().giveStorageWand(player, p, cat.getId());
                    player.closeInventory();
                } else {
                    openCategoryChestEditor(player, p, cat);
                }
            }
            case "CAT_REMOVE_ITEM" -> {
                if (p == null || extra == null || !extra.contains("|")) return;
                String[] parts = extra.split("\\|", 2);
                StorageCategory cat = p.getStorageRegistry().getCategories().get(parts[0]);
                if (cat != null) {
                    cat.getAllowedItemKeys().remove(parts[1]);
                    plugin.getProjectManager().saveAll();
                    openCategoryChestEditor(player, p, cat);
                }
            }
            case "CAT_TOGGLE_ALL" -> {
                if (p == null || extra == null) return;
                StorageCategory cat = p.getStorageRegistry().getCategories().get(extra);
                if (cat != null) {
                    cat.setAllowAllProjectMaterials(!cat.isAllowAllProjectMaterials());
                    plugin.getProjectManager().saveAll();
                    openCategoryChestEditor(player, p, cat);
                }
            }
            case "OPEN_GUILD_PROJECTS" -> openGuildProjectsMenu(player, target != null ? target : "", page);
            case "OPEN_GUILD_TOP" -> openGuildLeaderboardMenu(player);
            case "OPEN_MGR_GUILD" -> { if (p != null) openGuildManageMenu(player, p); }
            case "MGR_GUILD_LINK_MINE" -> {
                if (p == null || !p.canManage(player)) return;
                var info = plugin.getTownGuildHook().getPlayerGuild(player);
                if (info == null) {
                    player.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Вы сейчас не состоите в гильдии.");
                    return;
                }
                p.setLinkedSettlement(info.provider() + ": " + info.name());
                plugin.getProjectManager().saveAll();
                plugin.getWebMapService().refreshAllMaps();
                player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "Проект привязан к гильдии " + me.minecavern.projects.util.BobTheme.SAGE + info.name() + "!");
                openGuildManageMenu(player, p);
            }
            case "MGR_GUILD_UNLINK" -> {
                if (p == null || !p.canManage(player)) return;
                p.setLinkedSettlement(null);
                p.setGuildOnly(false);
                plugin.getProjectManager().saveAll();
                plugin.getWebMapService().refreshAllMaps();
                player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAND + "Проект отвязан от гильдии.");
                openGuildManageMenu(player, p);
            }
            case "MGR_GUILD_TOGGLE_ONLY" -> {
                if (p == null || !p.canManage(player)) return;
                if (p.getLinkedSettlement() == null || p.getLinkedSettlement().isBlank()) {
                    player.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Сначала привяжите проект к гильдии!");
                    return;
                }
                p.setGuildOnly(!p.isGuildOnly());
                plugin.getProjectManager().saveAll();
                openGuildManageMenu(player, p);
            }
            case "MGR_GUILD_INVITE_ALL" -> {
                if (p == null || !p.canManage(player)) return;
                int added = plugin.getTownGuildHook().inviteEntireGuildToProject(p, player);
                if (added < 0) player.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Вы не состоите в гильдии.");
                else player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "Добавлено участников гильдии в бригаду: " + me.minecavern.projects.util.BobTheme.IVORY + added);
                openGuildManageMenu(player, p);
            }
            case "MGR_GUILD_CALL" -> {
                if (p == null || !p.canManage(player)) return;
                if (p.getLinkedSettlement() == null || p.getLinkedSettlement().isBlank()) {
                    player.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Проект не привязан к гильдии.");
                    return;
                }
                int sent = plugin.getTownGuildHook().rallyGuildForProject(p, player, "");
                player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "Созыв гильдии отправлен (" + sent + " онлайн).");
            }
            case "OPEN_MAIN" -> openMainMenu(player);
            case "PROMPT_SEARCH" -> promptProjectSearch(player);
            case "SEARCH_PAGE" -> openSearchProjectsMenu(player, target != null ? target : "", page);
            case "OPEN_PLAYER_LIST", "PLAYER_LIST_PAGE" -> openPlayerProjectsMenu(player, target != null ? target : player.getName(), page);
            case "OPEN_QUESTS" -> openQuestsMenu(player);
            case "OPEN_GALLERY" -> openGalleryMenu(player);
            case "OPEN_LEAGUE" -> openSeasonLeagueMenu(player);
            case "OPEN_SUPPLY" -> { if (p != null) openSupplyMenu(player, p); }
            case "OPEN_PRIZE_HUB" -> {
                if (p != null) openPrizePoolHub(player, p, "EDIT".equals(extra) && p.canManage(player));
            }
            case "OPEN_PRIZE_CAT" -> {
                if (p != null && extra != null && extra.contains("|")) {
                    String[] parts = extra.split("\\|", 2);
                    PrizePoolCategory cat = PrizePoolCategory.valueOf(parts[0]);
                    boolean editMode = "EDIT".equals(parts[1]) && p.canManage(player);
                    openPrizePoolChest(player, p, cat, editMode);
                }
            }
            case "OPEN_GATHERERS" -> { if (p != null) openGatherersMenu(player, p); }
            case "JOIN_PROJECT" -> {
                if (p == null) return;
                if (!plugin.getPlayerProfileService().meetsProjectRequirements(player, p)) {
                    player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "Для вступления требуются уровни специализаций: Снабженец "
                            + p.getMinSupplierLevel() + ", Каменщик " + p.getMinMasonLevel() + ", Декоратор " + p.getMinDecoratorLevel() + " (/bob profile).");
                    return;
                }
                boolean inLinkedGuild = plugin.getTownGuildHook().isPlayerInLinkedGuild(player, p.getLinkedSettlement());
                if (p.isGuildOnly() && !inLinkedGuild && !p.isAdmin(player)) {
                    String gName = me.minecavern.projects.service.TownGuildHook.stripProviderPrefix(p.getLinkedSettlement());
                    player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "Эта стройка доступна только участникам гильдии «" + gName + "»!");
                    return;
                }
                if (p.isClosed() && !(inLinkedGuild && plugin.getTownGuildHook().isAutoAcceptGuildMembersEnabled())) {
                    p.getPendingJoinRequests().add(player.getName());
                    plugin.getProjectManager().saveAll();
                    player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAND + "Заявка на вступление в «" + p.getDisplayName() + "» отправлена Главному строителю!");
                    Player owner = p.getOwnerUuid() != null ? Bukkit.getPlayer(p.getOwnerUuid()) : Bukkit.getPlayerExact(p.getOwnerName());
                    if (owner != null && owner.isOnline()) {
                        owner.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAGE + player.getName() + " подал заявку в стройку «" + p.getDisplayName() + "» (откройте Бригада и роли).");
                    }
                } else {
                    p.acceptMember(player.getName(), player.getUniqueId(), ProjectRole.BUILDER);
                    plugin.getProjectManager().saveAll();
                    player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "Вы вступили в стройку «" + p.getDisplayName() + "» и автоматически подписались на уведомления!");
                }
                openProjectDetails(player, p, page);
            }
            case "TEAM_HANDLE_REQ" -> {
                if (p == null || !p.canManage(player) || extra == null) return;
                if (event.isRightClick()) {
                    p.getPendingJoinRequests().removeIf(n -> n.equalsIgnoreCase(extra));
                    player.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Заявка от " + extra + " отклонена.");
                } else {
                    Player targetP = Bukkit.getPlayerExact(extra);
                    p.acceptMember(extra, targetP != null ? targetP.getUniqueId() : null, ProjectRole.BUILDER);
                    player.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Игрок " + extra + " принят в стройку (+ авто-подписка)!");
                    if (targetP != null && targetP.isOnline()) {
                        targetP.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "Вашу заявку в стройку «" + p.getDisplayName() + "» одобрили!");
                    }
                }
                plugin.getProjectManager().saveAll();
                openTeamMenu(player, p);
            }
            case "MGR_TOGGLE_CLOSED" -> {
                if (p == null || !p.canManage(player)) return;
                p.setClosed(!p.isClosed());
                plugin.getProjectManager().saveAll();
                openProjectInfoEditor(player, p);
            }
            case "MGR_ANNOUNCE_TEAM" -> startChatPrompt(player, p, "ANNOUNCE", me.minecavern.projects.util.BobTheme.COPPER + "Напишите объявление для бригады и подписчиков (или «отмена»):");
            case "MGR_SHARE_COORDS" -> {
                if (p == null || !p.canManage(player)) return;
                var b = p.getBuildRegion();
                var s = p.getStorageRegion();
                Bukkit.broadcastMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.IVORY + player.getName()
                        + me.minecavern.projects.util.BobTheme.SLATE + " поделился координатами «" + p.getDisplayName() + "»: "
                        + me.minecavern.projects.util.BobTheme.SAND + "Стройка " + b.getCenterX() + ", " + b.getCenterY() + ", " + b.getCenterZ()
                        + me.minecavern.projects.util.BobTheme.SLATE + " | " + me.minecavern.projects.util.BobTheme.SAGE + "Склад " + s.getCenterX() + ", " + s.getCenterY() + ", " + s.getCenterZ());
                player.closeInventory();
            }
            case "MGR_SET_COORDS" -> startChatPrompt(player, p, "SET_COORDS", me.minecavern.projects.util.BobTheme.SAGE + "Введите 6 чисел <x1 y1 z1 x2 y2 z2> (или «отмена»):");
            case "OPEN_TEAM" -> { if (p != null && p.canManage(player)) openTeamMenu(player, p); }
            case "OPEN_SCHEM_HIST" -> { if (p != null && p.canManage(player)) openSchematicHistoryMenu(player, p); }
            case "UNCLAIM_GATHERER" -> {
                if (p != null && extra != null && extra.contains("|")) {
                    String[] parts = extra.split("\\|", 2);
                    p.toggleMaterialClaim(parts[0], parts[1]);
                    player.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Заявка на добычу снята.");
                    openGatherersMenu(player, p);
                }
            }
            case "TEAM_EDIT_MEMBER" -> {
                if (p == null || !p.canManage(player) || extra == null) return;
                if (event.isRightClick()) {
                    p.getTeamRoles().remove(extra);
                    player.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Игрок " + extra + " удалён из бригады.");
                } else {
                    ProjectRole cur = p.getTeamRoles().getOrDefault(extra, ProjectRole.BUILDER);
                    ProjectRole next = switch (cur) {
                        case BUILDER -> ProjectRole.SUPPLIER;
                        case SUPPLIER -> ProjectRole.FOREMAN;
                        case FOREMAN -> ProjectRole.ASSISTANT;
                        default -> ProjectRole.BUILDER;
                    };
                    p.getTeamRoles().put(extra, next);
                    player.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Роль " + extra + " изменена на " + next.getDisplay());
                }
                plugin.getProjectManager().saveAll();
                openTeamMenu(player, p);
            }
            case "SCHEM_APPROVE" -> {
                if (p != null && p.canApproveSchematic(player)) {
                    if (event.isRightClick() && extra != null) {
                        try { plugin.getSchematicVersionService().sendPreviewToReviewer(p, Integer.parseInt(extra), player); } catch (NumberFormatException ignored) {}
                        player.closeInventory();
                        return;
                    }
                    plugin.getSchematicVersionService().approveLatestPending(p, player);
                    openSchematicHistoryMenu(player, p);
                }
            }
            case "SCHEM_ROLLBACK" -> {
                if (p != null && p.canApproveSchematic(player) && extra != null) {
                    if (event.isRightClick()) {
                        try { plugin.getSchematicVersionService().sendPreviewToReviewer(p, Integer.parseInt(extra), player); } catch (NumberFormatException ignored) {}
                        player.closeInventory();
                        return;
                    }
                    try { plugin.getSchematicVersionService().rollbackToVersion(p, Integer.parseInt(extra), player); } catch (NumberFormatException ignored) {}
                    openSchematicHistoryMenu(player, p);
                }
            }
            case "MGR_TRANSFER_PROMPT" -> {
                if (p == null || !p.canRadicalManage(player)) {
                    player.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Передать проект может только Главный строитель или администратор.");
                    return;
                }
                player.closeInventory();
                pendingChatEdits.put(player.getUniqueId(), new PendingEdit(p.getId(), "TRANSFER_OWNER", System.currentTimeMillis() + 60_000L));
                player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.COPPER + "Введите ник игрока (онлайн), которому хотите передать проект «"
                        + p.getDisplayName() + "» (или «отмена»):");
                sendBobInHintOnce(player);
            }
            case "MGR_TRANSFER_EXEC" -> {
                if (p == null || !p.canRadicalManage(player) || extra == null || extra.isBlank()) return;
                Player newOwner = Bukkit.getPlayerExact(extra);
                if (newOwner == null) {
                    player.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Игрок '" + extra + "' сейчас не в сети. Передача отменена.");
                    openZoneManager(player, p);
                    return;
                }
                plugin.getProjectManager().transferOwnership(p, player, newOwner);
                openProjectDetails(player, p, 0);
            }
            case "MGR_EDIT_NAME" -> startChatPrompt(player, p, "NAME", me.minecavern.projects.util.BobTheme.COPPER + "Введите новое название проекта (или 'отмена'):");
            case "MGR_EDIT_TOWN" -> startChatPrompt(player, p, "TOWN", me.minecavern.projects.util.BobTheme.SAGE + "Введите название города/гильдии (или 'отмена'):");
            case "MGR_FUND" -> startChatPrompt(player, p, "FUND", me.minecavern.projects.util.BobTheme.EMERALD + "Введите сумму пополнения фонда проекта (или 'отмена'):");
            case "MGR_TEAM_ADD" -> startChatPrompt(player, p, "TEAM_ADD", me.minecavern.projects.util.BobTheme.EMERALD + "Введите ник игрока для добавления в бригаду (или 'отмена'):");
            case "MGR_SUPPLY_NEW" -> {
                if (p == null || !p.canCreateSupplyRequest(player)) return;
                if (player.getInventory().getItemInMainHand().getType().isAir()) {
                    player.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Возьмите нужный предмет в основную руку!");
                    return;
                }
                startChatPrompt(player, p, "SUPPLY_NEW", me.minecavern.projects.util.BobTheme.COPPER + "Введите <кол-во> <награда> через пробел (например: 256 100):");
            }
            case "MGR_SPRINT_NEW" -> startChatPrompt(player, p, "SPRINT_NEW", me.minecavern.projects.util.BobTheme.ROSE + "Введите <начало> <конец> <цель%> <очки> (например: 16:00 20:00 25 500):");
            case "MGR_MOVE_PROMPT" -> startChatPrompt(player, p, "MOVE", me.minecavern.projects.util.BobTheme.ROSE + "Введите сдвиг <dx> <dy> <dz> через пробел (например: 5 0 -2):");
            case "TAKE_SUPPLY" -> {
                if (p != null && extra != null) {
                    plugin.getSupplyExchangeService().claimOrder(p, player, extra);
                    openSupplyMenu(player, p);
                }
            }
            case "OPEN_PROJECT" -> { if (p != null) openProjectDetails(player, p, page); }
            case "REFRESH_PROJECT" -> {
                if (p != null) {
                    if (plugin.getProjectManager().canManualRescan(p.getId())) {
                        plugin.getProjectManager().scanProject(p);
                        player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "Прогресс сундуков и блоков обновлён.");
                    }
                    openProjectDetails(player, p, page);
                }
            }
            case "OPEN_MGR_INFO" -> { if (p != null && p.canManage(player)) openProjectInfoEditor(player, p); }
            case "OPEN_MGR_ECO" -> { if (p != null && p.canManage(player)) openEconomyManageMenu(player, p); }
            case "OPEN_MGR_GEO" -> { if (p != null && p.canManage(player)) openGeometryManageMenu(player, p); }
            case "OPEN_ADMIN" -> openAdminMenu(player);
            case "ADM_INTEGRATIONS" -> openAdminIntegrationsMenu(player);
            case "ADM_TOGGLE_INT" -> {
                if (!player.hasPermission("boblitematics.admin") || target == null || target.isBlank()) return;
                boolean next = !plugin.getConfig().getBoolean(target, true);
                plugin.getConfig().set(target, next);
                plugin.saveConfig();
                player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAND + "Интеграция " + me.minecavern.projects.util.BobTheme.IVORY + target
                        + me.minecavern.projects.util.BobTheme.SAND + " переключена: " + (next ? me.minecavern.projects.util.BobTheme.EMERALD + "ВКЛ" : me.minecavern.projects.util.BobTheme.CORAL + "ВЫКЛ"));
                openAdminIntegrationsMenu(player);
            }
            case "ADM_LIST_PROJECTS" -> openAdminProjectsList(player);
            case "ADM_OPEN_PROJ" -> { if (p != null) openAdminProjectControl(player, p); }
            case "ADM_FIX_VISUALS" -> {
                if (!player.hasPermission("boblitematics.admin") || p == null) return;
                plugin.getBorderDisplayService().spawnBordersForProject(p);
                plugin.getFancyNpcService().spawnOrUpdateNpc(p);
                plugin.getWebMapService().refreshAllMaps();
                player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "Границы, FancyNPC и маркеры карт для '" + p.getId() + "' пересозданы.");
                openAdminProjectControl(player, p);
            }
            case "ADM_CONFIRM_ASK" -> {
                if (!player.hasPermission("boblitematics.admin") || target == null) return;
                openAdminActionConfirm(player, target, extra != null ? extra : target);
            }
            case "ADM_CONFIRM_EXEC" -> {
                if (!player.hasPermission("boblitematics.admin") || target == null) return;
                plugin.getLogger().info("[AdminAudit] " + player.getName() + " confirmed admin action: " + target);
                if (target.equals("LEAGUE_REWARD")) {
                    plugin.getSeasonLeagueService().distributeSeasonRewards();
                    openAdminMenu(player);
                } else if (target.equals("LEAGUE_RESET")) {
                    plugin.getSeasonLeagueService().resetSeason("Новый сезон");
                    player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAND + "Сезонная лига сброшена.");
                    openAdminMenu(player);
                } else if (target.startsWith("PROJ_PAUSE|")) {
                    BuildProject proj = plugin.getProjectManager().getProject(target.substring("PROJ_PAUSE|".length()));
                    if (proj != null) {
                        proj.setState(proj.getState() == ProjectState.PAUSED ? ProjectState.ACTIVE : ProjectState.PAUSED);
                        plugin.getProjectManager().saveAll();
                        plugin.getWebMapService().refreshAllMaps();
                        player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAND + "Статус проекта '" + proj.getId() + "' изменён на " + proj.getState().name());
                    }
                    openAdminProjectsList(player);
                } else if (target.startsWith("PROJ_COMPLETE|")) {
                    BuildProject proj = plugin.getProjectManager().getProject(target.substring("PROJ_COMPLETE|".length()));
                    if (proj != null) {
                        plugin.getProjectManager().completeProject(proj);
                        player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "Проект '" + proj.getId() + "' принудительно завершён.");
                    }
                    openAdminProjectsList(player);
                } else if (target.startsWith("PROJ_DELETE|")) {
                    String pid = target.substring("PROJ_DELETE|".length());
                    if (plugin.getProjectManager().deleteProject(pid)) {
                        player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "Проект '" + pid + "' удалён (эскроу и призовые пулы возвращены владельцу).");
                    }
                    openAdminProjectsList(player);
                }
            }
            case "MGR_LIFECYCLE" -> {
                if (p == null || !p.canRadicalManage(player)) {
                    player.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Пауза, завершение и удаление доступны только Главному строителю (владельцу) или админу.");
                    return;
                }
                if (event.isRightClick()) {
                    openDeleteConfirm(player, p);
                } else if (event.isShiftClick()) {
                    plugin.getProjectManager().completeProject(p);
                    player.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Проект завершён и добавлен в Витрину!");
                    openMainMenu(player);
                } else {
                    p.setState(p.getState() == ProjectState.PAUSED ? ProjectState.ACTIVE : ProjectState.PAUSED);
                    plugin.getProjectManager().saveAll();
                    plugin.getWebMapService().refreshAllMaps();
                    openZoneManager(player, p);
                }
            }
            case "ADM_RELOAD" -> {
                if (!player.hasPermission("boblitematics.admin") && !player.hasPermission("minecavern.projects.admin")) return;
                Bukkit.dispatchCommand(player, "bob reload");
                player.closeInventory();
            }
            case "ADM_RP" -> {
                if (!player.hasPermission("boblitematics.admin") && !player.hasPermission("minecavern.projects.admin")) return;
                Bukkit.dispatchCommand(player, "bob resourcepack");
                player.closeInventory();
            }
            case "ADM_CP_ALL" -> {
                if (!player.hasPermission("boblitematics.admin") && !player.hasPermission("minecavern.projects.admin")) return;
                for (BuildProject proj : plugin.getProjectManager().getProjects()) {
                    if (proj.getState() == ProjectState.ACTIVE) plugin.getCoreProtectHook().syncProjectStatsAsync(proj, null);
                }
                player.sendMessage(me.minecavern.projects.util.BobTheme.SAGE + "[CoreProtect] Запущена асинхронная синхронизация всех активных зон.");
                player.closeInventory();
            }
            case "ADM_LEAGUE_REWARD" -> {
                if (!player.hasPermission("boblitematics.admin") && !player.hasPermission("minecavern.projects.admin")) return;
                plugin.getSeasonLeagueService().distributeSeasonRewards();
                player.closeInventory();
            }
            case "OPEN_TOP30" -> { if (p != null) openTop30Builders(player, p); }
            case "OPEN_MANAGE" -> { if (p != null) openZoneManager(player, p); }
            case "TOGGLE_BORDERS" -> {
                boolean vis = plugin.getBorderDisplayService().toggleForPlayer(player);
                player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAGE + "3D-границы зон " + (vis ? "включены." : "скрыты."));
            }
            case "TOGGLE_HUD" -> {
                boolean on = plugin.getZonePresenceHudService().toggle(player);
                player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.COPPER + "HUD зон " + (on ? "включён." : "отключён."));
            }
            case "TOGGLE_FILTER" -> {
                sortFilterMode.put(player.getUniqueId(), (sortFilterMode.getOrDefault(player.getUniqueId(), 0) + 1) % 3);
                if (p != null) openProjectDetails(player, p, 0);
            }
            case "TOGGLE_SUB" -> {
                if (p != null) {
                    boolean sub = p.toggleSubscriber(player.getUniqueId());
                    player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.COPPER + "Вы " + (sub ? "подписались на «" : "отписались от «") + p.getDisplayName() + "».");
                    openProjectDetails(player, p, page);
                }
            }
            case "OPEN_OWNER_QTOP" -> {
                if (target != null && !target.isEmpty()) openOwnerQuestLeaderboard(player, target, extra);
            }
            case "CLAIM_MATERIAL" -> {
                if (p != null && extra != null && event.isRightClick() && p.canManage(player)) {
                    MaterialPriority next = p.getMaterialPriority(extra).next();
                    p.setMaterialPriority(extra, next);
                    plugin.getProjectManager().saveAll();
                    player.sendMessage(me.minecavern.projects.util.BobTheme.COPPER + "[Приоритет] " + plugin.getCustomItemService().prettyName(extra) + " → " + next.getDisplay());
                    openProjectDetails(player, p, 0);
                    return;
                }
                if (p == null || extra == null) return;
                MaterialProgress mp = p.getProgressCache().get(extra);
                if (mp == null) return;
                boolean already = p.isClaimedBy(extra, player.getName());
                if (!already) {
                    long now = System.currentTimeMillis();
                    if (now - claimCooldowns.getOrDefault(player.getUniqueId(), 0L) < 10_000L) {
                        player.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Подождите пару секунд перед следующей заявкой.");
                        return;
                    }
                    claimCooldowns.put(player.getUniqueId(), now);
                }
                boolean nowClaimed = p.toggleMaterialClaim(extra, player.getName());
                String name = plugin.getCustomItemService().prettyName(extra);
                if (nowClaimed) {
                    Bukkit.broadcastMessage(me.minecavern.projects.util.BobTheme.COPPER + "[Стройка] " + me.minecavern.projects.util.BobTheme.IVORY + player.getName()
                            + me.minecavern.projects.util.BobTheme.SLATE + " взялся добыть " + me.minecavern.projects.util.BobTheme.SAGE + name
                            + me.minecavern.projects.util.BobTheme.SLATE + " (осталось " + mp.getRemainingToGather() + ") для «" + p.getDisplayName() + "»!");
                } else {
                    player.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "[Стройка] Вы сняли себя с добычи " + name + ".");
                }
                openProjectDetails(player, p, page);
            }
            case "NAVIGATE_PROJECT" -> {
                if (p == null) return;
                player.closeInventory();
                BoundingBox3D b = p.getBuildRegion();
                if (b.getWorld() != null && b.getWorld().equals(player.getWorld())) {
                    double dx = b.getCenterX() - player.getLocation().getX();
                    double dz = b.getCenterZ() - player.getLocation().getZ();
                    int dist = (int) Math.round(Math.hypot(dx, dz));
                    String dir = (dz < -10 ? "С" : (dz > 10 ? "Ю" : "")) + (dx > 10 ? "В" : (dx < -10 ? "З" : ""));
                    if (dir.isEmpty()) dir = "рядом";
                    player.sendMessage(me.minecavern.projects.util.BobTheme.SAGE + "[Навигатор] До «" + p.getDisplayName() + "»: "
                            + me.minecavern.projects.util.BobTheme.IVORY + dist + " блоков (" + dir + ") → "
                            + me.minecavern.projects.util.BobTheme.SAND + b.getCenterX() + ", " + b.getCenterY() + ", " + b.getCenterZ());
                } else {
                    player.sendMessage(me.minecavern.projects.util.BobTheme.SAGE + "[Навигатор] Проект «" + p.getDisplayName() + "» в мире "
                            + b.getWorldName() + " → " + b.getCenterX() + ", " + b.getCenterY() + ", " + b.getCenterZ());
                }
            }
            case "MGR_CALL_BUILDERS" -> {
                if (p == null || !p.canManage(player)) return;
                long now = System.currentTimeMillis();
                long prev = callBuildersCooldowns.getOrDefault(p.getId(), 0L);
                if (now - prev < 600_000L) {
                    long mins = Math.max(1, (600_000L - (now - prev)) / 60_000L);
                    player.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Следующий общий созыв доступен через " + mins + " мин.");
                    return;
                }
                callBuildersCooldowns.put(p.getId(), now);
                BoundingBox3D b = p.getBuildRegion();
                String topNeed = p.getProgressCache().values().stream()
                        .filter(m -> !m.isComplete())
                        .max(Comparator.comparingInt(MaterialProgress::getRemainingToGather))
                        .map(m -> plugin.getCustomItemService().prettyName(m.getItemKey()) + " (" + m.getRemainingToGather() + ")")
                        .orElse("помощь в строительстве");
                Bukkit.broadcastMessage(me.minecavern.projects.util.BobTheme.COPPER + "[Сбор на стройку] " + me.minecavern.projects.util.BobTheme.IVORY + player.getName()
                        + me.minecavern.projects.util.BobTheme.SAND + " зовёт всех на «" + p.getDisplayName() + "»! "
                        + me.minecavern.projects.util.BobTheme.SLATE + "Координаты: " + me.minecavern.projects.util.BobTheme.IVORY + b.getCenterX() + ", " + b.getCenterY() + ", " + b.getCenterZ()
                        + me.minecavern.projects.util.BobTheme.SLATE + " | Нужнее всего: " + me.minecavern.projects.util.BobTheme.SAGE + topNeed);
                for (Player online : Bukkit.getOnlinePlayers()) {
                    online.playSound(online.getLocation(), Sound.BLOCK_BELL_USE, 0.7f, 1.1f);
                }
                player.closeInventory();
            }
            case "MGR_ADD_NOTE" -> {
                if (p == null || !p.canManage(player)) return;
                if (event.isRightClick()) {
                    p.getForemanNotes().clear();
                    plugin.getProjectManager().saveAll();
                    player.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Заметки прораба очищены.");
                    openZoneManager(player, p);
                    return;
                }
                startChatPrompt(player, p, "NOTE", me.minecavern.projects.util.BobTheme.EMERALD + "Напишите заметку прораба в чат (или 'отмена'):");
            }
            case "MGR_CLEAR_NOTES" -> {
                if (p == null || !p.canManage(player)) return;
                p.getForemanNotes().clear();
                plugin.getProjectManager().saveAll();
                player.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Все заметки прораба очищены.");
                openZoneManager(player, p);
            }
            case "MGR_ADD_HAND" -> {
                if (p == null || !p.canManage(player)) return;
                pendingChatEdits.put(player.getUniqueId(), new PendingEdit(p.getId(), "ADD_HAND", System.currentTimeMillis() + 60_000L));
                player.closeInventory();
                player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.COPPER + "Напишите «добавить» (или «добавить <кол-во>»), чтобы добавить предмет из руки.");
                sendBobInHintOnce(player);
            }
            case "MGR_BOARD_MOVE" -> {
                if (p == null || !p.canManage(player)) return;
                plugin.getBulletinBoardService().moveBoardToPlayer(p, player);
                player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "Доска записок проекта «" + p.getDisplayName() + "» перенесена на вашу позицию!");
                player.closeInventory();
            }
            case "MGR_NPC_SPAWN" -> {
                if (p == null || !p.canManage(player)) return;
                plugin.getFancyNpcService().spawnOrUpdateNpc(p);
                player.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "NPC-прораб для зоны «" + p.getDisplayName() + "» создан/обновлён!");
                player.closeInventory();
            }
            case "MGR_EDIT_DESC" -> {
                if (p == null || !p.canManage(player)) return;
                pendingChatEdits.put(player.getUniqueId(), new PendingEdit(p.getId(), "DESC", System.currentTimeMillis() + 60_000L));
                player.closeInventory();
                player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAGE + "Введите новое описание проекта '" + p.getId() + "' в чат (или 'отмена'):");
            }
            case "MGR_EDIT_PURPOSE" -> {
                if (p == null || !p.canManage(player)) return;
                pendingChatEdits.put(player.getUniqueId(), new PendingEdit(p.getId(), "PURPOSE", System.currentTimeMillis() + 60_000L));
                player.closeInventory();
                player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAND + "Введите новое назначение объекта '" + p.getId() + "' в чат (или 'отмена'):");
            }
            case "HINT_CREATE" -> {
                player.closeInventory();
                player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "Выделите территорию (/bob pos1 и /bob pos2 или топором) и введите: /bob create <id> <Название>");
            }
            case "HINT_MOVE" -> {
                player.closeInventory();
                player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.ROSE + "Сдвиг зоны и схемы: /bob move " + target + " <dx> <dy> <dz>");
            }
            case "HINT_LITEMATICA_UPLOAD" -> {
                if (p == null) return;
                player.closeInventory();
                player.sendMessage(me.minecavern.projects.util.BobTheme.ROSE + "Откройте чат и нажмите кнопку «Загрузить лайтматику» (или /bob schematic bind " + p.getId() + " <файл>)");
            }
            case "MGR_RESIZE" -> {
                if (p == null || !p.canManage(player)) return;
                BoundingBox3D box = plugin.getWorldEditHook().getSelection(player);
                if (box == null) { player.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Сначала выделите новую территорию."); return; }
                p.setBuildRegion(box);
                plugin.getProjectManager().saveAll();
                plugin.getProjectManager().scanProject(p);
                plugin.getBorderDisplayService().spawnBordersForProject(p);
                plugin.getWebMapService().refreshAllMaps();
                player.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Границы зоны обновлены!");
                openZoneManager(player, p);
            }
            case "MGR_STORAGE" -> {
                if (p == null || !p.canManage(player)) return;
                BoundingBox3D box = plugin.getWorldEditHook().getSelection(player);
                if (box == null) { player.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Сначала выделите территорию склада."); return; }
                p.setStorageRegion(box);
                plugin.getProjectManager().saveAll();
                plugin.getProjectManager().scanProject(p);
                plugin.getBorderDisplayService().spawnBordersForProject(p);
                player.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Зона склада обновлена!");
                openZoneManager(player, p);
            }
            case "MGR_HOLOGRAM" -> {
                if (p == null || !p.canManage(player)) return;
                plugin.getHologramService().spawnOrMoveHologram(p, player.getLocation().add(0, 2.2, 0));
                player.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "3D-голограмма проекта перемещена к вам.");
                player.closeInventory();
            }
            case "MGR_TOGGLE_PAUSE" -> {
                if (p == null || !p.canManage(player)) return;
                p.setState(p.getState() == ProjectState.PAUSED ? ProjectState.ACTIVE : ProjectState.PAUSED);
                plugin.getProjectManager().saveAll();
                plugin.getWebMapService().refreshAllMaps();
                openZoneManager(player, p);
            }
            case "MGR_COMPLETE" -> {
                if (p == null || !p.canManage(player)) return;
                plugin.getProjectManager().completeProject(p);
                player.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Проект завершён!");
                openMainMenu(player);
            }
            case "MGR_DELETE_ASK" -> { if (p != null && p.canManage(player)) openDeleteConfirm(player, p); }
            case "MGR_DELETE_CONFIRM" -> {
                if (p == null || !p.canManage(player)) return;
                plugin.getProjectManager().deleteProject(p.getId());
                player.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Зона удалена.");
                openMainMenu(player);
            }
            case "SYNC_COREPROTECT" -> {
                if (p == null || !p.canManage(player)) return;
                player.sendMessage(me.minecavern.projects.util.BobTheme.SAGE + "[CoreProtect] Синхронизация статистики...");
                plugin.getCoreProtectHook().syncProjectStatsAsync(p, count -> {
                    player.sendMessage(count < 0 ? me.minecavern.projects.util.BobTheme.CORAL + "[CoreProtect] API недоступен."
                            : me.minecavern.projects.util.BobTheme.EMERALD + "[CoreProtect] Обновлено! Строителей: " + count);
                    if (player.isOnline()) openTop30Builders(player, p);
                });
            }
            case "SHOW_OUTLINE" -> {
                if (p != null) {
                    boolean nowOn = plugin.getParticleCuboidService().toggle(player, p.getId());
                    player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAGE + "3D-параллелепипед для '" + p.getDisplayName() + "' "
                            + (nowOn ? me.minecavern.projects.util.BobTheme.EMERALD + "включён." : me.minecavern.projects.util.BobTheme.SAND + "выключен."));
                    openProjectDetails(player, p, page);
                }
            }
            case "SYNC_LITEMATICA" -> {
                if (p != null && p.getLitematic() != null) {
                    plugin.getLitematicaSyncService().syncProjectToPlayer(player, p);
                    player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.ROSE + "Схема Litematica отправлена на ваш клиент.");
                } else if (p != null) {
                    player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAND + "Схема ещё не привязана. Откройте чат → «Загрузить лайтматику» или /bob schematic bind " + p.getId() + " <файл>");
                }
            }
            case "TOGGLE_BOSSBAR" -> {
                boolean shown = plugin.getQuestManager().toggleBossBar(player);
                player.sendMessage(me.minecavern.projects.util.BobTheme.COPPER + "[Квест] Верхняя полоса прогресса " + (shown ? "включена." : "скрыта."));
            }
            case "ADMIN_START_QUEST" -> {
                if ((!player.hasPermission("boblitematics.admin") && !player.hasPermission("minecavern.projects.admin")) || target == null) return;
                plugin.getQuestManager().startQuest(target);
                openQuestsMenu(player);
            }
            case "ADMIN_STOP_QUEST" -> {
                if (!player.hasPermission("boblitematics.admin") && !player.hasPermission("minecavern.projects.admin")) return;
                plugin.getQuestManager().stopQuest(true);
                openQuestsMenu(player);
            }
        }
    }

    public void closePrizeEditorsForProject(String projectId) {
        if (projectId == null) return;
        String prefix = projectId.toLowerCase(Locale.ROOT) + "|";
        for (Player online : Bukkit.getOnlinePlayers()) {
            Inventory top = online.getOpenInventory().getTopInventory();
            if (top.getHolder() instanceof GuiHolder holder
                    && holder.type().startsWith("PRIZE_EDIT_")
                    && projectId.equals(holder.projectId())) {
                online.closeInventory();
            }
        }
        activePrizeEditors.keySet().removeIf(key -> key.startsWith(prefix));
    }

    public void onPlayerQuit(UUID playerId) {
        activePrizeEditors.entrySet().removeIf(entry -> playerId.equals(entry.getValue()));
        pendingChatEdits.remove(playerId);
    }

    private void sendBobInHintOnce(Player player) {
        player.sendActionBar(net.kyori.adventure.text.Component.text(
                "Напишите ответ в чат или «отмена»", net.kyori.adventure.text.format.NamedTextColor.YELLOW));
    }

    private void startChatPrompt(Player player, BuildProject p, String field, String promptMsg) {
        if (p == null || !p.canManage(player)) return;
        pendingChatEdits.put(player.getUniqueId(), new PendingEdit(p.getId(), field, System.currentTimeMillis() + 90_000L));
        player.closeInventory();
        player.sendMessage(plugin.getChatPrefix() + promptMsg);
        sendBobInHintOnce(player);
    }

    public boolean handleContextInput(Player player, String rawInput) {
        PendingEdit edit = pendingChatEdits.remove(player.getUniqueId());
        if (edit == null || System.currentTimeMillis() > edit.expiresAt()) return false;
        processPendingInput(player, edit, rawInput.trim());
        return true;
    }

    @EventHandler(priority = org.bukkit.event.EventPriority.LOWEST)
    public void onChatEdit(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        PendingEdit edit = pendingChatEdits.remove(player.getUniqueId());
        if (edit == null || System.currentTimeMillis() > edit.expiresAt()) return;
        event.setCancelled(true);
        processPendingInput(player, edit, event.getMessage().trim());
    }

    private void processPendingInput(Player player, PendingEdit edit, String rawMsg) {
        String cleaned = rawMsg.replaceAll("[\r\n\u0000]", "").trim();
        if (cleaned.length() > 160) cleaned = cleaned.substring(0, 160);
        if (cleaned.equalsIgnoreCase("отмена") || cleaned.equalsIgnoreCase("cancel")) {
            player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SLATE + "Отменено.");
            return;
        }
        final String msg = cleaned;
        plugin.getScheduler().runGlobal(() -> {
            if ("SEARCH_PROJECT".equals(edit.field())) {
                openSearchProjectsMenu(player, msg, 0);
                return;
            }
            BuildProject proj = plugin.getProjectManager().getProject(edit.projectId());
            if (proj == null || !proj.canManage(player)) return;
            switch (edit.field()) {
                case "NAME" -> {
                    proj.setDisplayName(msg);
                    player.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Название обновлено: " + me.minecavern.projects.util.BobTheme.IVORY + msg);
                }
                case "DESC" -> {
                    proj.setDescription(msg);
                    player.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Описание обновлено: " + me.minecavern.projects.util.BobTheme.IVORY + msg);
                }
                case "TOWN" -> {
                    proj.setLinkedSettlement(msg);
                    plugin.getWebMapService().refreshAllMaps();
                    player.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Привязано к: " + me.minecavern.projects.util.BobTheme.IVORY + msg);
                }
                case "FUND" -> {
                    if (msg.matches("^[0-9.]+$")) Bukkit.dispatchCommand(player, "bob fund " + proj.getId() + " " + msg); else player.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Введите только число.");
                }
                case "TEAM_ADD" -> {
                    proj.getTeamRoles().put(msg.toLowerCase(Locale.ROOT), ProjectRole.BUILDER);
                    player.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Игрок " + msg + " добавлен в бригаду (роль: Строитель).");
                }
                case "SUPPLY_NEW" -> {
                    String[] parts = msg.split("\\s+");
                    if (parts.length >= 1) {
                        try {
                            int qty = Integer.parseInt(parts[0]);
                            double rew = parts.length >= 2 ? Double.parseDouble(parts[1]) : 0.0;
                            if (qty < 1 || qty > 1_000_000 || !Double.isFinite(rew) || rew < 0 || rew > 1_000_000_000.0) {
                                player.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Некорректные числа: введите <кол-во> <награда>.");
                                return;
                            }
                            String key = plugin.getCustomItemService().identify(player.getInventory().getItemInMainHand());
                            if (key != null) plugin.getSupplyExchangeService().createOrder(proj, player, key, qty, rew);
                        } catch (NumberFormatException e) {
                            player.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Введите корректные числа: <кол-во> <награда>.");
                            return;
                        }
                    }
                }
                case "SPRINT_NEW" -> {
                    String[] parts = msg.split("\\s+");
                    if (parts.length >= 3) {
                        Bukkit.dispatchCommand(player, "bob sprint create " + proj.getId() + " " + msg);
                    }
                }
                case "MOVE" -> {
                    if (msg.matches("^[-0-9 ]+$")) Bukkit.dispatchCommand(player, "bob move " + proj.getId() + " " + msg); else player.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Введите 3 целых числа: <dx> <dy> <dz>.");
                }
                case "PURPOSE" -> {
                    proj.setPurpose(msg);
                    player.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Назначение обновлено!");
                }
                case "NOTE" -> {
                    proj.addForemanNote(msg);
                    player.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Заметка прораба добавлена!");
                }
                case "ADD_HAND" -> {
                    ItemStack hand = player.getInventory().getItemInMainHand();
                    String key = plugin.getCustomItemService().identify(hand);
                    if (key == null) {
                        player.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Возьмите предмет в основную руку!");
                        return;
                    }
                    int qty = Math.max(1, hand.getAmount());
                    String low = msg.toLowerCase(Locale.ROOT);
                    if (low.startsWith("добавить")) {
                        String rest = msg.substring(8).trim();
                        if (!rest.isEmpty()) {
                            try { qty = Integer.parseInt(rest); } catch (NumberFormatException ignored) {}
                        }
                    } else {
                        try { qty = Integer.parseInt(msg); } catch (NumberFormatException e) {
                            player.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Напишите «добавить» или «добавить <кол-во>»!");
                            return;
                        }
                    }
                    proj.setRequirement(key, Math.max(1, qty), hand);
                    plugin.getProjectManager().scanProject(proj);
                    player.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Добавлено требование из руки: " + key + " x" + qty);
                }
                case "ANNOUNCE" -> {
                    String line = plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.COPPER + "[" + proj.getDisplayName() + "] "
                            + me.minecavern.projects.util.BobTheme.IVORY + player.getName() + ": " + me.minecavern.projects.util.BobTheme.SAND + msg;
                    for (Player online : Bukkit.getOnlinePlayers()) {
                        if (proj.isMember(online) || proj.getSubscribers().contains(online.getUniqueId())) {
                            online.sendMessage(line);
                            online.playSound(online.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.2f);
                        }
                    }
                }
                case "TRANSFER_OWNER" -> {
                    if (!proj.canRadicalManage(player)) {
                        player.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Передать проект может только Главный строитель или администратор.");
                        return;
                    }
                    Player target = Bukkit.getPlayerExact(msg);
                    if (target == null) {
                        player.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Игрок '" + msg + "' должен быть онлайн на сервере.");
                        return;
                    }
                    if (proj.getOwnerUuid() != null && proj.getOwnerUuid().equals(target.getUniqueId())) {
                        player.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Игрок " + target.getName() + " уже является Главным строителем этого проекта.");
                        return;
                    }
                    openTransferConfirm(player, proj, target.getName());
                    return;
                }
                case "SET_COORDS" -> {
                    if (msg.matches("^[-0-9 ]+$")) Bukkit.dispatchCommand(player, "bob setcoords " + proj.getId() + " " + msg); else player.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Введите 6 целых чисел: <x1 y1 z1 x2 y2 z2>.");
                }
            }
            plugin.getProjectManager().saveAll();
            plugin.getHologramService().updateHologram(proj);
            plugin.getFancyNpcService().updateNpcDisplayName(proj);
            openZoneManager(player, proj);
        });
    }

    private record PendingEdit(String projectId, String field, long expiresAt) {}
    private record GuiHolder(String type, String projectId, int page) implements InventoryHolder {
        @Override public Inventory getInventory() { return null; }
    }
}
