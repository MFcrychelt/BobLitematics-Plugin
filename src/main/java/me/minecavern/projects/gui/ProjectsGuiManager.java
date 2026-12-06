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

        if (plugin.getTownGuildHook().hasAnyGuildPlugin()) {
            var myGuild = plugin.getTownGuildHook().getPlayerGuild(player);
            if (myGuild != null) {
                String gRole = myGuild.isLeader(player.getUniqueId()) ? ChatColor.GOLD + "Лидер гильдии (права Помощника на проекты гильдии)"
                        : (myGuild.isOfficer(player.getUniqueId()) ? ChatColor.AQUA + "Офицер гильдии" : ChatColor.GREEN + "Участник гильдии");
                inv.setItem(3, makeButton(new ItemStack(Material.SHIELD), ChatColor.AQUA + "🛡 Проекты гильдии: " + ChatColor.WHITE + myGuild.name(),
                        List.of(gRole,
                                "",
                                ChatColor.YELLOW + "ЛКМ — открыть все стройки вашей гильдии"),
                        "OPEN_GUILD_PROJECTS", myGuild.name(), "0"));
            } else {
                inv.setItem(3, makeButton(new ItemStack(Material.SHIELD), ChatColor.GRAY + "🛡 Гильдия не найдена",
                        List.of(ChatColor.GRAY + "Вступите в гильдию/команду, чтобы видеть",
                                ChatColor.GRAY + "общие стройки и рейтинг гильдий."),
                        "NONE", "", ""));
            }
            inv.setItem(5, makeButton(new ItemStack(Material.GOLDEN_APPLE), ChatColor.GOLD + "🏆 Рейтинг гильдий",
                    List.of(ChatColor.GRAY + "Топ гильдий по завершённым стройкам,",
                            ChatColor.GRAY + "поставленным блокам и общему фонду"),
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
                    ? ChatColor.DARK_AQUA + " [" + me.minecavern.projects.service.TownGuildHook.stripProviderPrefix(project.getLinkedSettlement()) + "]"
                    : "";
            List<String> lore = new ArrayList<>();
            lore.add(ChatColor.GRAY + project.getDescription());
            lore.add("");
            lore.add(ChatColor.GRAY + "▪ Главный строитель: " + ChatColor.WHITE + project.getOwnerName() + guildBadge);
            lore.add(ChatColor.GRAY + "▪ Прогресс: " + formatGuiProgressBar(project.getOverallPercent()));
            lore.add(ChatColor.GRAY + "▪ Построено: " + ChatColor.GREEN + String.format(Locale.US, "%.1f%%", project.getBuiltPercent())
                    + ChatColor.DARK_GRAY + " • " + ChatColor.GRAY + "Участников: " + ChatColor.AQUA + project.getAcceptedMemberCount());
            lore.add(ChatColor.GRAY + "▪ Координаты: " + ChatColor.WHITE + b.getCenterX() + ", " + b.getCenterY() + ", " + b.getCenterZ());
            if (project.getRewardPool() > 0) {
                lore.add(ChatColor.GRAY + "▪ Призовой фонд: " + ChatColor.GOLD + (int) project.getRewardPool() + " " + plugin.getCurrencyName());
            }
            lore.add("");
            lore.add(ChatColor.YELLOW + "▸ ЛКМ — открыть стройку");

            inv.setItem(slot++, makeButton(new ItemStack(icon), ChatColor.GOLD + project.getDisplayName(), lore, "OPEN_PROJECT", project.getId(), "0"));
        }

        if (player.hasPermission("boblitematics.create") || player.hasPermission("boblitematics.admin") || player.hasPermission("minecavern.projects.create") || player.hasPermission("minecavern.projects.admin")) {
            inv.setItem(46, makeButton(new ItemStack(Material.WOODEN_AXE), ChatColor.GREEN + "+ Создать зону постройки",
                    List.of(ChatColor.GRAY + "Выделите территорию и создайте проект", ChatColor.WHITE + "/bob create <id> <название>"),
                    "HINT_CREATE", "", ""));
        }

        if (player.hasPermission("boblitematics.admin")) {
            inv.setItem(47, makeButton(new ItemStack(Material.COMMAND_BLOCK), ChatColor.RED + "⚙ Админ-панель",
                    List.of(ChatColor.GRAY + "Все проекты, перезагрузка, статистика, сезон"), "OPEN_ADMIN", "", ""));
        }
        inv.setItem(48, makeButton(new ItemStack(Material.GLASS_PANE), ChatColor.AQUA + "3D-границы зон (Вкл/Выкл)",
                List.of(ChatColor.GRAY + "Скрыть или показать градиентные стены у себя"), "TOGGLE_BORDERS", "", ""));

        ServerQuest quest = plugin.getQuestManager().getActiveQuest();
        if (quest != null) {
            List<String> qLore = new ArrayList<>();
            qLore.add(ChatColor.GRAY + quest.getDescription());
            qLore.add(ChatColor.YELLOW + "Прогресс: " + ChatColor.WHITE + quest.getCurrentProgress() + " / " + quest.getGoal());
            qLore.add(ChatColor.AQUA + "Режим: " + ChatColor.WHITE + (quest.getMode() == QuestMode.COOP ? "Кооператив" : "Соревнование"));
            qLore.add("");
            qLore.add(ChatColor.GOLD + "ЛКМ — открыть меню квестов и Топ-10");
            inv.setItem(49, makeButton(new ItemStack(Material.NETHER_STAR), ChatColor.LIGHT_PURPLE + "Квест: " + quest.getName(),
                    qLore, "OPEN_QUESTS", "", ""));
        } else {
            inv.setItem(49, makeButton(new ItemStack(Material.BOOK), ChatColor.LIGHT_PURPLE + "Общие квесты сервера",
                    List.of(ChatColor.GRAY + "Сейчас квест не активен", ChatColor.YELLOW + "ЛКМ — открыть список квестов"),
                    "OPEN_QUESTS", "", ""));
        }

        inv.setItem(51, makeButton(new ItemStack(Material.PAINTING), ChatColor.GOLD + "Витрина завершённых проектов",
                List.of(ChatColor.GRAY + "Галерея построенных объектов сервера"), "OPEN_GALLERY", "", ""));
        inv.setItem(52, makeButton(new ItemStack(Material.DIAMOND_PICKAXE), ChatColor.LIGHT_PURPLE + "Сезонная лига строителей",
                List.of(ChatColor.GRAY + "Общий рейтинг за сезон (блоки + фонд + поставки)"), "OPEN_LEAGUE", "", ""));
        inv.setItem(45, makeButton(new ItemStack(Material.SPYGLASS), ChatColor.AQUA + "🔍 Поиск проекта",
                List.of(ChatColor.GRAY + "Найти проект по названию, ID или автору",
                        ChatColor.YELLOW + "Также: /bob search <название>"), "PROMPT_SEARCH", "", ""));
        inv.setItem(50, makeButton(new ItemStack(Material.COMPASS), ChatColor.YELLOW + "HUD при входе в зону (Вкл/Выкл)",
                List.of(ChatColor.GRAY + "Полоса прогресса при входе в зону стройки"), "TOGGLE_HUD", "", ""));
        inv.setItem(53, makeButton(new ItemStack(Material.WRITABLE_BOOK), ChatColor.GREEN + "📋 Мои проекты",
                List.of(ChatColor.GRAY + "Показать все проекты, где вы участвуете",
                        ChatColor.YELLOW + "Также: /bob list <ник игрока>"), "OPEN_PLAYER_LIST", player.getName(), "0"));

        player.openInventory(inv);
    }

    public void promptProjectSearch(Player player) {
        player.closeInventory();
        pendingChatEdits.put(player.getUniqueId(), new PendingEdit("", "SEARCH_PROJECT", System.currentTimeMillis() + 60_000L));
        player.sendMessage(plugin.getChatPrefix() + ChatColor.AQUA + "Введите название проекта для поиска в чат (или «отмена»):");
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
        String title = ChatColor.DARK_AQUA + "Поиск: " + ChatColor.WHITE + (shortQ.isEmpty() ? "Все" : shortQ)
                + (totalPages > 1 ? ChatColor.GRAY + " (" + (safePage + 1) + "/" + totalPages + ")" : "");

        Inventory inv = Bukkit.createInventory(new GuiHolder("SEARCH", query, safePage), 54, title);
        fillBorderRow(inv, 45, 53);

        if (matched.isEmpty()) {
            inv.setItem(22, makeButton(new ItemStack(Material.BARRIER), ChatColor.RED + "Проекты не найдены",
                    List.of(ChatColor.GRAY + "По запросу «" + ChatColor.WHITE + query + ChatColor.GRAY + "» ничего нет.",
                            "",
                            ChatColor.YELLOW + "Нажмите на подзорную трубу ниже для нового поиска."),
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

        inv.setItem(45, makeButton(new ItemStack(Material.ARROW), ChatColor.YELLOW + "← Главное меню",
                List.of(ChatColor.GRAY + "Вернуться ко всем проектам"), "OPEN_MAIN", "", ""));
        if (safePage > 0) {
            inv.setItem(48, makeButton(new ItemStack(Material.PAPER), ChatColor.AQUA + "← Предыдущая страница",
                    List.of(ChatColor.GRAY + "Страница " + safePage + " из " + totalPages),
                    "SEARCH_PAGE", query, String.valueOf(safePage - 1)));
        }
        inv.setItem(49, makeButton(new ItemStack(Material.SPYGLASS), ChatColor.AQUA + "🔍 Новый поиск",
                List.of(ChatColor.GRAY + "Найдено проектов: " + ChatColor.WHITE + matched.size(),
                        ChatColor.YELLOW + "ЛКМ — ввести новый запрос"),
                "PROMPT_SEARCH", "", ""));
        if (safePage + 1 < totalPages) {
            inv.setItem(50, makeButton(new ItemStack(Material.PAPER), ChatColor.AQUA + "Следующая страница →",
                    List.of(ChatColor.GRAY + "Страница " + (safePage + 2) + " из " + totalPages),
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
        String title = ChatColor.DARK_GREEN + "Проекты: " + ChatColor.WHITE + shortName
                + (totalPages > 1 ? ChatColor.GRAY + " (" + (safePage + 1) + "/" + totalPages + ")" : "");

        Inventory inv = Bukkit.createInventory(new GuiHolder("PLAYER_PROJECTS", displayTarget, safePage), 54, title);
        fillBorderRow(inv, 45, 53);

        if (matched.isEmpty()) {
            inv.setItem(22, makeButton(new ItemStack(Material.BARRIER), ChatColor.RED + "Проектов не найдено",
                    List.of(ChatColor.GRAY + "Игрок " + ChatColor.WHITE + displayTarget + ChatColor.GRAY + " не участвует",
                            ChatColor.GRAY + "ни в одном строительном проекте."),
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

        inv.setItem(45, makeButton(new ItemStack(Material.ARROW), ChatColor.YELLOW + "← Главное меню",
                List.of(ChatColor.GRAY + "Вернуться ко всем проектам сервера"), "OPEN_MAIN", "", ""));
        if (safePage > 0) {
            inv.setItem(48, makeButton(new ItemStack(Material.PAPER), ChatColor.AQUA + "← Предыдущая страница",
                    List.of(ChatColor.GRAY + "Страница " + safePage + " из " + totalPages),
                    "PLAYER_LIST_PAGE", displayTarget, String.valueOf(safePage - 1)));
        }
        inv.setItem(49, makeButton(new ItemStack(Material.BOOK), ChatColor.GOLD + "Статистика: " + ChatColor.WHITE + displayTarget,
                List.of(ChatColor.GRAY + "Всего проектов: " + ChatColor.WHITE + matched.size(),
                        ChatColor.GOLD + "Главный строитель в: " + ChatColor.WHITE + ownedCount,
                        ChatColor.GREEN + "Активных: " + ChatColor.WHITE + activeCount
                                + ChatColor.GRAY + " | Завершённых: " + ChatColor.WHITE + completedCount),
                "NONE", "", ""));
        if (safePage + 1 < totalPages) {
            inv.setItem(50, makeButton(new ItemStack(Material.PAPER), ChatColor.AQUA + "Следующая страница →",
                    List.of(ChatColor.GRAY + "Страница " + (safePage + 2) + " из " + totalPages),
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
            case ACTIVE -> ChatColor.GREEN + "Активен";
            case PAUSED -> ChatColor.YELLOW + "На паузе";
            case COMPLETED -> ChatColor.AQUA + "Завершён";
        };
        BoundingBox3D b = project.getBuildRegion();
        List<String> lore = new ArrayList<>();
        lore.add(ChatColor.DARK_GRAY + "ID: " + project.getId() + ChatColor.GRAY + " | " + stateStr);
        if (highlightPlayer != null) {
            ProjectRole r = project.getRole(highlightUuid, highlightPlayer);
            if (r != null) {
                lore.add(ChatColor.LIGHT_PURPLE + "Роль: " + r.getDisplay());
            }
            BuilderStat bs = project.getBuilderStats().get(highlightPlayer.toLowerCase(Locale.ROOT));
            if (bs != null && bs.getNetPlaced() > 0) {
                lore.add(ChatColor.GREEN + "Вклад игрока: " + ChatColor.WHITE + bs.getNetPlaced() + " блоков");
            }
        }
        String guildBadge = (project.getLinkedSettlement() != null && !project.getLinkedSettlement().isBlank())
                ? ChatColor.DARK_AQUA + " [" + me.minecavern.projects.service.TownGuildHook.stripProviderPrefix(project.getLinkedSettlement()) + "]"
                : "";
        lore.add(ChatColor.GRAY + project.getDescription());
        lore.add("");
        lore.add(ChatColor.GRAY + "▪ Главный строитель: " + ChatColor.WHITE + project.getOwnerName() + guildBadge);
        lore.add(ChatColor.GRAY + "▪ Прогресс: " + formatGuiProgressBar(project.getOverallPercent()));
        lore.add(ChatColor.GRAY + "▪ Участников: " + ChatColor.AQUA + project.getAcceptedMemberCount()
                + ChatColor.DARK_GRAY + " • " + ChatColor.GRAY + "Координаты: " + ChatColor.WHITE + b.getCenterX() + ", " + b.getCenterY() + ", " + b.getCenterZ());
        lore.add("");
        lore.add(ChatColor.YELLOW + "▸ ЛКМ — открыть стройку");
        return makeButton(new ItemStack(icon), ChatColor.GOLD + project.getDisplayName(), lore, "OPEN_PROJECT", project.getId(), "0");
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
                ChatColor.DARK_AQUA + "Гильдия: " + ChatColor.WHITE + shortG
                        + (totalPages > 1 ? ChatColor.GRAY + " (" + (safePage + 1) + "/" + totalPages + ")" : ""));
        fillBorderRow(inv, 45, 53);

        if (matched.isEmpty()) {
            inv.setItem(22, makeButton(new ItemStack(Material.BARRIER), ChatColor.RED + "У гильдии пока нет проектов",
                    List.of(ChatColor.GRAY + "Привяжите существующую стройку через",
                            ChatColor.YELLOW + "/bob guild link <id>" + ChatColor.GRAY + " или создайте новую."),
                    "NONE", "", ""));
        } else {
            int start = safePage * perPage;
            int end = Math.min(matched.size(), start + perPage);
            int slot = 0;
            for (int i = start; i < end; i++) {
                inv.setItem(slot++, buildProjectCardItem(matched.get(i), null, null));
            }
        }

        inv.setItem(45, makeButton(new ItemStack(Material.ARROW), ChatColor.YELLOW + "← Главное меню", List.of(), "OPEN_MAIN", "", ""));
        if (safePage > 0) {
            inv.setItem(48, makeButton(new ItemStack(Material.PAPER), ChatColor.AQUA + "← Пред. страница", List.of(),
                    "OPEN_GUILD_PROJECTS", cleanGuild, String.valueOf(safePage - 1)));
        }
        inv.setItem(49, makeButton(new ItemStack(Material.SHIELD), ChatColor.AQUA + "Гильдия: " + ChatColor.WHITE + cleanGuild,
                List.of(ChatColor.GRAY + "Всего проектов: " + ChatColor.WHITE + matched.size(),
                        ChatColor.GREEN + "Активных: " + ChatColor.WHITE + activeCount
                                + ChatColor.GRAY + " | Завершённых: " + ChatColor.WHITE + completedCount,
                        ChatColor.YELLOW + "Поставлено блоков: " + ChatColor.WHITE + totalBlocks),
                "NONE", "", ""));
        if (safePage + 1 < totalPages) {
            inv.setItem(50, makeButton(new ItemStack(Material.PAPER), ChatColor.AQUA + "След. страница →", List.of(),
                    "OPEN_GUILD_PROJECTS", cleanGuild, String.valueOf(safePage + 1)));
        }
        inv.setItem(53, makeButton(new ItemStack(Material.GOLDEN_APPLE), ChatColor.GOLD + "🏆 Рейтинг гильдий", List.of(), "OPEN_GUILD_TOP", "", ""));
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
                ChatColor.GOLD + "🏆 Рейтинг строительных гильдий");
        fillBorderRow(inv, 45, 53);

        if (top.isEmpty()) {
            inv.setItem(22, makeButton(new ItemStack(Material.BARRIER), ChatColor.GRAY + "Пока нет проектов, привязанных к гильдиям",
                    List.of(ChatColor.GRAY + "Привяжите стройку через /bob guild link <id>"), "NONE", "", ""));
        } else {
            int slot = 0;
            for (int i = 0; i < Math.min(top.size(), 45); i++) {
                GuildScore gs = top.get(i);
                Material mat = i == 0 ? Material.GOLD_BLOCK : (i == 1 ? Material.IRON_BLOCK : (i == 2 ? Material.COPPER_BLOCK : Material.SHIELD));
                inv.setItem(slot++, makeButton(new ItemStack(mat),
                        ChatColor.GOLD + "#" + (i + 1) + " " + ChatColor.WHITE + gs.name(),
                        List.of(ChatColor.YELLOW + "Очки гильдии: " + ChatColor.WHITE + gs.score(),
                                ChatColor.GREEN + "Завершено строек: " + ChatColor.WHITE + gs.completed()
                                        + ChatColor.GRAY + " | Активных: " + ChatColor.WHITE + gs.active(),
                                ChatColor.AQUA + "Поставлено блоков: " + ChatColor.WHITE + gs.blocks(),
                                ChatColor.GOLD + "Фонд строек: " + ChatColor.WHITE + (int) gs.funded() + " " + plugin.getCurrencyName(),
                                "",
                                ChatColor.YELLOW + "ЛКМ — открыть проекты этой гильдии"),
                        "OPEN_GUILD_PROJECTS", gs.name(), "0"));
            }
        }
        inv.setItem(45, makeButton(new ItemStack(Material.ARROW), ChatColor.YELLOW + "← Главное меню", List.of(), "OPEN_MAIN", "", ""));
        viewer.openInventory(inv);
    }

    public void openGuildManageMenu(Player player, BuildProject project) {
        if (!project.canManage(player)) return;
        Inventory inv = Bukkit.createInventory(new GuiHolder("MGR_GUILD", project.getId(), 0), 27,
                ChatColor.AQUA + "Гильдия: " + ChatColor.stripColor(project.getDisplayName()));
        fillBorderRow(inv, 0, 8);
        fillBorderRow(inv, 18, 26);

        var myGuild = plugin.getTownGuildHook().getPlayerGuild(player);
        String linked = (project.getLinkedSettlement() != null && !project.getLinkedSettlement().isBlank()) ? me.minecavern.projects.service.TownGuildHook.stripProviderPrefix(project.getLinkedSettlement()) : "Не привязан (Общий)";

        inv.setItem(10, makeButton(new ItemStack(Material.SHIELD), ChatColor.GREEN + "🔗 Привязать к моей гильдии",
                List.of(ChatColor.GRAY + "Текущая привязка: " + ChatColor.WHITE + linked,
                        myGuild != null
                                ? ChatColor.AQUA + "Ваша гильдия: " + ChatColor.WHITE + myGuild.name()
                                : ChatColor.RED + "Вы сейчас не состоите в гильдии"),
                "MGR_GUILD_LINK_MINE", project.getId(), ""));

        inv.setItem(11, makeButton(new ItemStack(Material.NAME_TAG), ChatColor.YELLOW + "✏ Указать название вручную",
                List.of(ChatColor.GRAY + "Ввести название города/гильдии в чат"),
                "MGR_EDIT_TOWN", project.getId(), ""));

        inv.setItem(12, makeButton(new ItemStack(project.isGuildOnly() ? Material.IRON_DOOR : Material.OAK_DOOR),
                project.isGuildOnly() ? ChatColor.GOLD + "🛡 Только для гильдии: ВКЛ" : ChatColor.GREEN + "🛡 Только для гильдии: ВЫКЛ",
                List.of(ChatColor.GRAY + "Если ВКЛ — вступать в стройку могут только",
                        ChatColor.GRAY + "участники привязанной гильдии.",
                        ChatColor.YELLOW + "ЛКМ — переключить"),
                "MGR_GUILD_TOGGLE_ONLY", project.getId(), ""));

        inv.setItem(14, makeButton(new ItemStack(Material.PLAYER_HEAD), ChatColor.AQUA + "👥 Добавить всю гильдию в бригаду",
                List.of(ChatColor.GRAY + "Автоматически добавит участников вашей гильдии",
                        ChatColor.GRAY + "в стройку (офицеры → Прораб, остальные → Строитель)"),
                "MGR_GUILD_INVITE_ALL", project.getId(), ""));

        inv.setItem(15, makeButton(new ItemStack(Material.BELL), ChatColor.GOLD + "📣 Созвать гильдию на стройку!",
                List.of(ChatColor.GRAY + "Отправит уведомление со звуком и координатами",
                        ChatColor.GRAY + "всем онлайн-участникам привязанной гильдии"),
                "MGR_GUILD_CALL", project.getId(), ""));

        inv.setItem(16, makeButton(new ItemStack(Material.BARRIER), ChatColor.RED + "🔓 Отвязать от гильдии",
                List.of(ChatColor.GRAY + "Сделает проект общим и отключит режим «Только для гильдии»"),
                "MGR_GUILD_UNLINK", project.getId(), ""));

        inv.setItem(22, makeButton(new ItemStack(Material.ARROW), ChatColor.YELLOW + "← Назад", List.of(), "OPEN_MGR_INFO", project.getId(), ""));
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
                ChatColor.DARK_GREEN + ChatColor.stripColor(project.getDisplayName()) + ChatColor.GRAY + " (" + (safePage + 1) + "/" + (maxPage + 1) + ")");

        int start = safePage * perPage;
        for (int i = 0; i < perPage && (start + i) < items.size(); i++) {
            MaterialProgress mp = items.get(start + i);
            String color = mp.isComplete() ? ChatColor.GREEN.toString() : ChatColor.YELLOW.toString();
            Set<String> claimers = project.getMaterialClaimers().get(mp.getItemKey());
            boolean claimedByMe = project.isClaimedBy(mp.getItemKey(), player.getName());

            List<String> lore = new ArrayList<>();
            lore.add(ChatColor.GRAY + "────────────────────");
            lore.add(ChatColor.AQUA + "В сундуках склада: " + ChatColor.WHITE + mp.getInStorage());
            lore.add(ChatColor.GREEN + "Уже поставлено в зоне: " + ChatColor.WHITE + mp.getPlacedInZone());
            lore.add(ChatColor.YELLOW + "Итого учтено: " + ChatColor.WHITE + mp.getEffectiveTotal() + " / " + mp.getRequired());
            lore.add(ChatColor.RED + "Осталось добыть: " + ChatColor.WHITE + mp.getRemainingToGather());
            MaterialPriority prio = project.getMaterialPriority(mp.getItemKey());
            lore.add(ChatColor.GRAY + "Готовность: " + color + String.format(Locale.US, "%.1f%%", mp.getPercent()));
            lore.add(ChatColor.YELLOW + "Приоритет квеста: " + prio.getDisplay());
            if (claimers != null && !claimers.isEmpty() && !mp.isComplete()) {
                lore.add(ChatColor.LIGHT_PURPLE + "Сейчас добывают: " + ChatColor.WHITE + String.join(", ", claimers));
            }
            lore.add(ChatColor.GRAY + "────────────────────");
            if (!mp.isComplete()) {
                lore.add(claimedByMe ? ChatColor.RED + "ЛКМ — ОТМЕНИТЬ (снять себя с добычи)" : ChatColor.GOLD + "ЛКМ — взяться за добычу (увидят все!)");
                if (project.canManage(player)) lore.add(ChatColor.AQUA + "ПКМ — сменить приоритет (×1 / ×2 / ×3)");
            } else {
                lore.add(ChatColor.GREEN + "✔ Ресурс полностью собран!");
            }

            ItemStack icon = plugin.getCustomItemService().buildDisplayIcon(
                    mp.getItemKey(), project.getCustomIcons().get(mp.getItemKey()));
            String label = plugin.getCustomItemService().prettyName(mp.getItemKey());
            inv.setItem(i, makeButton(icon, color + label, lore, mp.isComplete() ? "NONE" : "CLAIM_MATERIAL", project.getId(), mp.getItemKey()));
        }

        // Строка 4 (слоты 36-44): Пагинация, Фильтр, Заметки прораба, Подписка, Навигатор
        fillBorderRow(inv, 36, 44);
        if (safePage > 0) {
            inv.setItem(36, makeButton(new ItemStack(Material.SPECTRAL_ARROW), ChatColor.YELLOW + "◀ Предыдущая страница",
                    List.of(), "OPEN_PROJECT", project.getId(), String.valueOf(safePage - 1)));
        }
        int gathererTasks = project.getMaterialClaimers().values().stream().mapToInt(Set::size).sum();
        inv.setItem(37, makeButton(new ItemStack(Material.BOOKSHELF), ChatColor.LIGHT_PURPLE + "Кто что добывает (" + gathererTasks + ")",
                List.of(ChatColor.GRAY + "Список всех игроков, взявшихся за ресурсы", ChatColor.YELLOW + "ЛКМ — открыть список и снять свою задачу"),
                "OPEN_GATHERERS", project.getId(), ""));
        List<String> hopperLore = List.of(
                (filterMode == 0 ? ChatColor.WHITE + "" + ChatColor.BOLD + "▶ Все материалы (по остатку)" : ChatColor.DARK_GRAY + "  Все материалы (по остатку)"),
                (filterMode == 1 ? ChatColor.WHITE + "" + ChatColor.BOLD + "▶ Только недостающие" : ChatColor.DARK_GRAY + "  Только недостающие"),
                (filterMode == 2 ? ChatColor.WHITE + "" + ChatColor.BOLD + "▶ По приоритету (СРОЧНЫЙ → Обычный)" : ChatColor.DARK_GRAY + "  По приоритету (СРОЧНЫЙ → Обычный)"),
                "",
                ChatColor.YELLOW + "ЛКМ — переключить режим"
        );
        inv.setItem(38, makeButton(new ItemStack(Material.HOPPER), ChatColor.AQUA + "Сортировка и фильтр",
                hopperLore, "TOGGLE_FILTER", project.getId(), "0"));

        // Кнопка вступления / подачи заявки прямо в открытом проекте (можно смотреть проект не вступая!)
        if (!project.isMember(player)) {
            boolean requested = project.getPendingJoinRequests().stream().anyMatch(n -> n.equalsIgnoreCase(player.getName()));
            String joinTitle = project.isClosed()
                    ? (requested ? ChatColor.YELLOW + "Заявка отправлена (ожидает)" : ChatColor.GOLD + "Подать заявку на вступление")
                    : ChatColor.GREEN + "Вступить в стройку (1 клик)";
            List<String> joinLore = project.isClosed()
                    ? List.of(ChatColor.GRAY + "Проект закрытый — заявку одобрит Главный строитель", ChatColor.GRAY + "При принятии вы автоматически подпишитесь на уведомления")
                    : List.of(ChatColor.GRAY + "Проект открытый — вы сразу станете участником", ChatColor.GRAY + "Участники по умолчанию подписаны (можно отписаться)");
            inv.setItem(43, makeButton(new ItemStack(project.isClosed() ? Material.IRON_DOOR : Material.OAK_DOOR),
                    joinTitle, joinLore, "JOIN_PROJECT", project.getId(), String.valueOf(safePage)));
        }

        List<String> noteLore = new ArrayList<>();
        if (project.getForemanNotes().isEmpty()) {
            noteLore.add(ChatColor.GRAY + "Прораб ещё не оставлял заметок.");
        } else {
            for (String n : project.getForemanNotes()) {
                noteLore.add(ChatColor.WHITE + "• " + n);
            }
        }
        inv.setItem(40, makeButton(new ItemStack(Material.LECTERN), ChatColor.GOLD + "Заметки прораба (" + project.getForemanNotes().size() + ")",
                noteLore, "NONE", "", ""));

        boolean sub = project.getSubscribers().contains(player.getUniqueId());
        inv.setItem(41, makeButton(new ItemStack(sub ? Material.BELL : Material.GRAY_DYE),
                sub ? ChatColor.GREEN + "Подписка на стройку: ВКЛ" : ChatColor.GRAY + "Подписаться на стройку",
                List.of(ChatColor.GRAY + "Уведомления о сборе и смене слоёв"), "TOGGLE_SUB", project.getId(), String.valueOf(safePage)));

        inv.setItem(39, makeButton(new ItemStack(Material.CHEST_MINECART), ChatColor.GOLD + "Биржа поставок (" + project.getSupplyOrders().values().stream().filter(o -> !o.isCompleted()).count() + ")",
                List.of(ChatColor.GRAY + "Заказы прораба с оплатой из фонда (" + (int) project.getRewardPool() + " опалов)"),
                "OPEN_SUPPLY", project.getId(), ""));
        inv.setItem(42, makeButton(new ItemStack(Material.COMPASS), ChatColor.AQUA + "Навигатор до стройки",
                List.of(ChatColor.GRAY + "Покажет расстояние, направление и координаты"), "NAVIGATE_PROJECT", project.getId(), ""));

        if (safePage < maxPage) {
            inv.setItem(44, makeButton(new ItemStack(Material.SPECTRAL_ARROW), ChatColor.YELLOW + "Следующая страница ▶",
                    List.of(), "OPEN_PROJECT", project.getId(), String.valueOf(safePage + 1)));
        }

        // Строка 5 (слоты 45-53): Главные действия
        inv.setItem(45, makeButton(new ItemStack(Material.ARROW), ChatColor.YELLOW + "← Назад к списку", List.of(), "OPEN_MAIN", "", ""));
        inv.setItem(46, makeButton(new ItemStack(Material.EMERALD), ChatColor.GREEN + "Лидерборд квестов (" + project.getOwnerName() + ")",
                List.of(ChatColor.GRAY + "Топ игроков по очкам импакта именно", ChatColor.GRAY + "этому главному строителю (материалы + спринты)"),
                "OPEN_OWNER_QTOP", project.getOwnerName(), project.getId()));
        boolean canEditPrizes = project.canManage(player);
        inv.setItem(48, makeButton(new ItemStack(Material.SHULKER_BOX), ChatColor.GOLD + "🎁 Призы проекта (" + project.getTotalPrizeItemsCount() + ")",
                List.of(ChatColor.GRAY + "Призовые пулы: Overall, Квесты и Импакт",
                        canEditPrizes ? ChatColor.GREEN + "ЛКМ — открыть и настроить награды (1-3 места)" : ChatColor.YELLOW + "ЛКМ — посмотреть награды за 1-3 места"),
                "OPEN_PRIZE_HUB", project.getId(), canEditPrizes ? "EDIT" : "VIEW"));
        inv.setItem(47, makeButton(new ItemStack(Material.GOLDEN_PICKAXE), ChatColor.GOLD + "Топ-30 строителей зоны",
                List.of(ChatColor.GRAY + "Рейтинг игроков по поставленным блокам"), "OPEN_TOP30", project.getId(), ""));

        boolean outlineOn = plugin.getParticleCuboidService().isEnabledFor(player, project.getId());
        inv.setItem(49, makeButton(new ItemStack(outlineOn ? Material.GLOWSTONE_DUST : Material.SPYGLASS),
                outlineOn ? ChatColor.GREEN + "3D-параллелепипед: ВКЛ" : ChatColor.AQUA + "3D-параллелепипед: ВЫКЛ",
                List.of(ChatColor.GRAY + "Постоянный 3D-контур со всеми 12 рёбрами", ChatColor.YELLOW + "ЛКМ — вкл/выкл"),
                "SHOW_OUTLINE", project.getId(), String.valueOf(safePage)));

        inv.setItem(50, makeButton(new ItemStack(Material.PAPER), ChatColor.LIGHT_PURPLE + "Схема Litematica",
                List.of(ChatColor.GRAY + "ЛКМ — синхронизировать схему с сервера",
                        ChatColor.GRAY + "С клиента: кнопка 'Загрузить лайтматику' в чате"),
                "SYNC_LITEMATICA", project.getId(), ""));

        if (project.canManage(player)) {
            inv.setItem(52, makeButton(new ItemStack(Material.WRITABLE_BOOK), ChatColor.GOLD + "Панель Главного строителя",
                    List.of(ChatColor.GRAY + "Заметки, созыв игроков, границы, описание, удаление"), "OPEN_MANAGE", project.getId(), ""));
        }
        inv.setItem(53, makeButton(new ItemStack(Material.SUNFLOWER), ChatColor.GREEN + "Обновить подсчёт",
                List.of(ChatColor.GRAY + "Пересканировать сундуки и блоки сейчас"), "REFRESH_PROJECT", project.getId(), String.valueOf(safePage)));

        player.openInventory(inv);
    }

    public void openZoneManager(Player player, BuildProject project) {
        if (!project.canManage(player)) {
            player.sendMessage(ChatColor.RED + "Управлять этой зоной может только главный строитель, прораб или админ.");
            return;
        }
        if (project.isAdmin(player) && (project.getOwnerUuid() == null || !project.getOwnerUuid().equals(player.getUniqueId()))) {
            player.sendMessage(ChatColor.RED + "⚠ [Админ-режим] " + ChatColor.YELLOW + "Вы открыли управление ЧУЖИМ проектом «"
                    + project.getDisplayName() + "» (Главный строитель: " + ChatColor.WHITE + project.getOwnerName()
                    + ChatColor.YELLOW + "). Будьте осторожны, чтобы случайно ничего не изменить!");
            plugin.getLogger().info("[AdminAudit] " + player.getName() + " opened Zone Manager for project '"
                    + project.getId() + "' owned by " + project.getOwnerName());
        }
        Inventory inv = Bukkit.createInventory(new GuiHolder("MANAGE", project.getId(), 0), 27,
                ChatColor.GOLD + "Управление: " + ChatColor.stripColor(project.getDisplayName()));
        fillBorderRow(inv, 0, 8);
        fillBorderRow(inv, 18, 26);

        inv.setItem(10, makeButton(new ItemStack(Material.BOOK), ChatColor.AQUA + "О проекте и Заметки",
                List.of(ChatColor.GRAY + "Название, описание, назначение,", ChatColor.GRAY + "город/гильдия и заметки прораба"),
                "OPEN_MGR_INFO", project.getId(), ""));
        inv.setItem(11, makeButton(new ItemStack(Material.PLAYER_HEAD), ChatColor.GREEN + "Бригада и роли (" + project.getTeamRoles().size() + ")",
                List.of(ChatColor.GRAY + "Назначение прорабов, снабженцев и строителей"), "OPEN_TEAM", project.getId(), ""));
        inv.setItem(12, makeButton(new ItemStack(Material.EMERALD), ChatColor.GOLD + "Фонд, Биржа и Спринты",
                List.of(ChatColor.GRAY + "Фонд: " + ChatColor.WHITE + (int) project.getRewardPool() + " " + plugin.getCurrencyName(),
                        ChatColor.GRAY + "Пополнение эскроу, заявки поставок и спринты"),
                "OPEN_MGR_ECO", project.getId(), ""));
        inv.setItem(13, makeButton(new ItemStack(Material.FILLED_MAP), ChatColor.LIGHT_PURPLE + "Схемы Litematica (" + project.getSchematicHistory().size() + ")",
                List.of(ChatColor.GRAY + "История версий, утверждение и откат"), "OPEN_SCHEM_HIST", project.getId(), ""));
        inv.setItem(14, makeButton(new ItemStack(Material.WOODEN_AXE), ChatColor.YELLOW + "Зона, Склад и Требования",
                List.of(ChatColor.GRAY + "Границы зоны, склад, сдвиг,", ChatColor.GRAY + "голограмма, NPC-прораб и требования"),
                "OPEN_MGR_GEO", project.getId(), ""));
        inv.setItem(15, makeButton(new ItemStack(Material.BELL), ChatColor.GOLD + "Позвать всех на стройку!",
                List.of(ChatColor.GRAY + "Серверный созыв со звуком (кд 10м)"), "MGR_CALL_BUILDERS", project.getId(), ""));

        boolean paused = project.getState() == ProjectState.PAUSED;
        inv.setItem(16, makeButton(new ItemStack(paused ? Material.LIME_DYE : Material.EMERALD_BLOCK),
                paused ? ChatColor.GREEN + "Возобновить проект" : ChatColor.GREEN + "Статус / Завершить / Удалить",
                List.of(ChatColor.YELLOW + "ЛКМ — Пауза/Возобновить", ChatColor.GREEN + "Shift+ЛКМ — Завершить проект",
                        ChatColor.RED + "ПКМ — Удалить зону (возврат эскроу)"), "MGR_LIFECYCLE", project.getId(), ""));

        inv.setItem(22, makeButton(new ItemStack(Material.ARROW), ChatColor.YELLOW + "← Назад к проекту", List.of(), "OPEN_PROJECT", project.getId(), "0"));
        if (project.canRadicalManage(player)) {
            inv.setItem(24, makeButton(new ItemStack(Material.GOLDEN_HELMET), ChatColor.GOLD + "👑 Передать проект другому Гл. строителю",
                    List.of(ChatColor.GRAY + "Текущий Главный строитель: " + ChatColor.WHITE + project.getOwnerName(),
                            ChatColor.GRAY + "Вы сохраните роль Помощника (ASSISTANT).",
                            "",
                            ChatColor.YELLOW + "ЛКМ — выбрать нового Главного строителя"),
                    "MGR_TRANSFER_PROMPT", project.getId(), ""));
        }
        player.openInventory(inv);
    }

    public void openProjectInfoEditor(Player player, BuildProject project) {
        Inventory inv = Bukkit.createInventory(new GuiHolder("MGR_INFO", project.getId(), 0), 27,
                ChatColor.AQUA + "О проекте: " + ChatColor.stripColor(project.getDisplayName()));
        fillFullFrame(inv);
        inv.setItem(10, makeButton(new ItemStack(Material.NAME_TAG), ChatColor.GOLD + "Изменить название",
                List.of(ChatColor.GRAY + "Текущее: " + ChatColor.WHITE + project.getDisplayName()), "MGR_EDIT_NAME", project.getId(), ""));
        inv.setItem(11, makeButton(new ItemStack(Material.BOOK), ChatColor.AQUA + "Изменить описание",
                List.of(ChatColor.GRAY + "Текущее: " + ChatColor.WHITE + project.getDescription()), "MGR_EDIT_DESC", project.getId(), ""));
        inv.setItem(12, makeButton(new ItemStack(Material.OAK_SIGN), ChatColor.YELLOW + "Изменить назначение",
                List.of(ChatColor.GRAY + "Текущее: " + ChatColor.WHITE + project.getPurpose()), "MGR_EDIT_PURPOSE", project.getId(), ""));
        if (plugin.getTownGuildHook().hasAnyGuildPlugin()) {
            inv.setItem(14, makeButton(new ItemStack(Material.SHIELD), ChatColor.AQUA + "🛡 Гильдия и Доступ гильдии",
                    List.of(ChatColor.GRAY + "Привязка: " + ChatColor.WHITE + ((project.getLinkedSettlement() != null && !project.getLinkedSettlement().isBlank()) ? me.minecavern.projects.service.TownGuildHook.stripProviderPrefix(project.getLinkedSettlement()) : "Общий"),
                            ChatColor.GRAY + "Только для гильдии: " + (project.isGuildOnly() ? ChatColor.GOLD + "ДА" : ChatColor.GREEN + "НЕТ"),
                            "",
                            ChatColor.YELLOW + "ЛКМ — настройки гильдии, созыв и массовый инвайт"),
                    "OPEN_MGR_GUILD", project.getId(), ""));
        }
        inv.setItem(13, makeButton(new ItemStack(project.isClosed() ? Material.IRON_DOOR : Material.OAK_DOOR),
                project.isClosed() ? ChatColor.RED + "Доступ: ЗАКРЫТЫЙ (по заявке)" : ChatColor.GREEN + "Доступ: ОТКРЫТЫЙ (свободный вход)",
                List.of(ChatColor.YELLOW + "ЛКМ — переключить открытый/закрытый статус"), "MGR_TOGGLE_CLOSED", project.getId(), ""));
        inv.setItem(15, makeButton(new ItemStack(Material.GOAT_HORN), ChatColor.GOLD + "Объявление участникам",
                List.of(ChatColor.GRAY + "Личное оповещение только бригаде и подписчикам", ChatColor.YELLOW + "ЛКМ — написать сообщение"),
                "MGR_ANNOUNCE_TEAM", project.getId(), ""));
        inv.setItem(16, makeButton(new ItemStack(Material.FEATHER), ChatColor.GREEN + "Заметки прораба (" + project.getForemanNotes().size() + ")",
                List.of(ChatColor.YELLOW + "ЛКМ — добавить | ПКМ — очистить"), "MGR_ADD_NOTE", project.getId(), ""));
        inv.setItem(17, makeButton(new ItemStack(Material.COMPASS), ChatColor.AQUA + "Поделиться координатами в чат",
                List.of(ChatColor.GRAY + "Отправит координаты зоны и склада всем игрокам"), "MGR_SHARE_COORDS", project.getId(), ""));
        inv.setItem(20, makeButton(new ItemStack(Material.SHULKER_BOX), ChatColor.GOLD + "🎁 Настроить призовые пулы",
                List.of(ChatColor.GRAY + "Положить предметы в ячейки за #1, #2, #3",
                        ChatColor.GRAY + "Отдельные пулы: Overall / Квесты / Импакт"),
                "OPEN_PRIZE_HUB", project.getId(), "EDIT"));
        inv.setItem(22, makeButton(new ItemStack(Material.ARROW), ChatColor.YELLOW + "← Назад", List.of(), "OPEN_MANAGE", project.getId(), ""));
        player.openInventory(inv);
    }

    public void openEconomyManageMenu(Player player, BuildProject project) {
        Inventory inv = Bukkit.createInventory(new GuiHolder("MGR_ECO", project.getId(), 0), 27,
                ChatColor.GOLD + "Фонд и Спринты: " + ChatColor.stripColor(project.getDisplayName()));
        inv.setItem(11, makeButton(new ItemStack(Material.EMERALD), ChatColor.GREEN + "Пополнить фонд (Эскроу)",
                List.of(ChatColor.GRAY + "Сейчас в фонде: " + ChatColor.WHITE + (int) project.getRewardPool() + " " + plugin.getCurrencyName()),
                "MGR_FUND", project.getId(), ""));
        inv.setItem(13, makeButton(new ItemStack(Material.CHEST_MINECART), ChatColor.GOLD + "+ Заявка на Биржу поставок",
                List.of(ChatColor.GRAY + "Держите предмет в руке и нажмите ЛКМ"), "MGR_SUPPLY_NEW", project.getId(), ""));
        inv.setItem(15, makeButton(new ItemStack(Material.CLOCK), ChatColor.LIGHT_PURPLE + "Запустить спринт прогресса",
                List.of(ChatColor.GRAY + "Например: 16:00 20:00 25 500"), "MGR_SPRINT_NEW", project.getId(), ""));
        inv.setItem(22, makeButton(new ItemStack(Material.ARROW), ChatColor.YELLOW + "← Назад", List.of(), "OPEN_MANAGE", project.getId(), ""));
        player.openInventory(inv);
    }

    public void openGeometryManageMenu(Player player, BuildProject project) {
        Inventory inv = Bukkit.createInventory(new GuiHolder("MGR_GEO", project.getId(), 0), 27,
                ChatColor.YELLOW + "Зона и постройка: " + ChatColor.stripColor(project.getDisplayName()));
        fillFullFrame(inv);
        if (plugin.getWorldEditHook().isWorldEditPresent() && plugin.getConfig().getBoolean("integrations.worldedit-enabled", true)) {
            inv.setItem(10, makeButton(new ItemStack(Material.WOODEN_AXE), ChatColor.AQUA + "Обновить границы зоны",
                    List.of(ChatColor.GRAY + "По вашему текущему выделению"), "MGR_RESIZE", project.getId(), ""));
            inv.setItem(11, makeButton(new ItemStack(Material.CHEST), ChatColor.YELLOW + "Обновить зону склада",
                    List.of(ChatColor.GRAY + "Отдельная зона сундуков"), "MGR_STORAGE", project.getId(), ""));
        }
        inv.setItem(12, makeButton(new ItemStack(Material.PISTON), ChatColor.LIGHT_PURPLE + "Сдвинуть зону и схему",
                List.of(ChatColor.GRAY + "Ввести <dx> <dy> <dz> в чат"), "MGR_MOVE_PROMPT", project.getId(), ""));
        inv.setItem(13, makeButton(new ItemStack(Material.MAP), ChatColor.AQUA + "Границы по координатам",
                List.of(ChatColor.GRAY + "Указать координаты x1 y1 z1 x2 y2 z2 вручную"), "MGR_SET_COORDS", project.getId(), ""));
        inv.setItem(14, makeButton(new ItemStack(Material.BEACON), ChatColor.GREEN + "3D-голограмма здесь",
                List.of(ChatColor.GRAY + "Поставить информационную голограмму здесь"), "MGR_HOLOGRAM", project.getId(), ""));
        if (plugin.getFancyNpcService().isAvailable()) {
            inv.setItem(15, makeButton(new ItemStack(Material.ARMOR_STAND), ChatColor.AQUA + "Поставить / обновить NPC-прораба",
                    List.of(ChatColor.GRAY + "Поставить NPC у угла зоны"), "MGR_NPC_SPAWN", project.getId(), ""));
        }
        inv.setItem(16, makeButton(new ItemStack(Material.GOLD_INGOT), ChatColor.GOLD + "+ Требование из руки",
                List.of(ChatColor.GRAY + "Добавить предмет из вашей руки в список"), "MGR_ADD_HAND", project.getId(), ""));
        if (plugin.getBulletinBoardService().isAvailable()) {
            inv.setItem(20, makeButton(new ItemStack(Material.LECTERN), ChatColor.AQUA + "📋 Перенести доску записок сюда",
                    List.of(ChatColor.GRAY + "Поставит доску объявлений проекта прямо",
                            ChatColor.GRAY + "на вашу текущую позицию (ПКМ — записки)"),
                    "MGR_BOARD_MOVE", project.getId(), ""));
        }
        inv.setItem(22, makeButton(new ItemStack(Material.ARROW), ChatColor.YELLOW + "← Назад", List.of(), "OPEN_MANAGE", project.getId(), ""));
        player.openInventory(inv);
    }

    public void openAdminMenu(Player player) {
        if (!player.hasPermission("boblitematics.admin")) return;
        Inventory inv = Bukkit.createInventory(new GuiHolder("ADMIN", null, 0), 36,
                ChatColor.RED + "⚙ Админ-панель " + plugin.getServerBrand());
        fillBorderRow(inv, 0, 8);
        fillBorderRow(inv, 27, 35);

        inv.setItem(10, makeButton(new ItemStack(Material.BOOKSHELF), ChatColor.GOLD + "Все проекты сервера (" + plugin.getProjectManager().getProjects().size() + ")",
                List.of(ChatColor.GRAY + "Безопасное управление, пауза, перенос,", ChatColor.GRAY + "завершение и удаление любых проектов",
                        ChatColor.RED + "Все опасные действия с подтверждением!"), "ADM_LIST_PROJECTS", "", ""));
        inv.setItem(11, makeButton(new ItemStack(Material.REPEATER), ChatColor.GREEN + "Перезагрузить конфиги",
                List.of(ChatColor.GRAY + "Перечитывает config.yml, projects.yml и quests.yml"), "ADM_RELOAD", "", ""));
        inv.setItem(12, makeButton(new ItemStack(Material.PAINTING), ChatColor.AQUA + "Сгенерировать ресурспак границ",
                List.of(ChatColor.GRAY + "Пересоберёт ресурспак 3D-границ"), "ADM_RP", "", ""));
        if (plugin.getCoreProtectHook().isAvailable() && plugin.getConfig().getBoolean("coreprotect.enabled", true)) {
            inv.setItem(14, makeButton(new ItemStack(Material.COMPASS), ChatColor.YELLOW + "Пересчитать статистику всех зон",
                    List.of(ChatColor.GRAY + "Асинхронно обновит Топ-30 всех активных зон"), "ADM_CP_ALL", "", ""));
        }
        inv.setItem(15, makeButton(new ItemStack(Material.DIAMOND), ChatColor.LIGHT_PURPLE + "Выдать награды Сезонной лиги",
                List.of(ChatColor.GRAY + "Выдаст титулы Топ-3 строителям сезона", ChatColor.YELLOW + "Потребует подтверждения"),
                "ADM_CONFIRM_ASK", "LEAGUE_REWARD", "Выдать награды Топ-3 сезона"));
        inv.setItem(16, makeButton(new ItemStack(Material.TNT), ChatColor.RED + "Сбросить Сезонную лигу",
                List.of(ChatColor.DARK_RED + "Обнулит сезонный счёт всех игроков!", ChatColor.YELLOW + "Потребует подтверждения"),
                "ADM_CONFIRM_ASK", "LEAGUE_RESET", "СБРОСИТЬ Сезонную лигу"));

        inv.setItem(22, makeButton(new ItemStack(Material.COMPARATOR), ChatColor.AQUA + "🔌 Статус интеграций",
                List.of(ChatColor.GRAY + "Посмотреть подключённые сторонние плагины",
                        ChatColor.GRAY + "(WorldEdit, CoreProtect, гильдии, NPC, карты и др.)",
                        ChatColor.YELLOW + "▸ ЛКМ — открыть панель интеграций"),
                "ADM_INTEGRATIONS", "", ""));
        inv.setItem(31, makeButton(new ItemStack(Material.ARROW), ChatColor.YELLOW + "← Назад", List.of(), "OPEN_MAIN", "", ""));
        player.openInventory(inv);
    }

    public void openAdminIntegrationsMenu(Player player) {
        if (!player.hasPermission("boblitematics.admin")) return;
        Inventory inv = Bukkit.createInventory(new GuiHolder("ADM_INTEGRATIONS", null, 0), 54,
                ChatColor.DARK_AQUA + "⚙ Админ: Интеграции");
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

        inv.setItem(45, makeButton(new ItemStack(Material.ARROW), ChatColor.YELLOW + "← Назад в админ-панель", List.of(), "OPEN_ADMIN", "", ""));
        inv.setItem(49, makeButton(new ItemStack(Material.BOOK), ChatColor.GOLD + "Сводка интеграций: " + ChatColor.WHITE + activeCount + " / 10",
                List.of(ChatColor.GREEN + "Зелёный бетон" + ChatColor.GRAY + " — подключено и активно",
                        ChatColor.RED + "Красный бетон" + ChatColor.GRAY + " — не найден или отключён",
                        ChatColor.GRAY + "Клик по бетону с настройкой — вкл/выкл в config.yml"),
                "NONE", "", ""));
        player.openInventory(inv);
    }

    private boolean placeIntegrationRow(Inventory inv, int iconSlot, int indicatorSlot, Material icon,
                                        String title, String desc, boolean pluginFound, boolean configEnabled,
                                        String configToggleKey, String extraLine) {
        boolean active = pluginFound && configEnabled;
        List<String> iconLore = new ArrayList<>();
        iconLore.add(ChatColor.GRAY + desc);
        if (extraLine != null && !extraLine.isBlank()) {
            iconLore.add(ChatColor.DARK_AQUA + extraLine);
        }
        iconLore.add("");
        iconLore.add(active ? ChatColor.GREEN + "Статус: Подключено"
                : (!pluginFound ? ChatColor.RED + "Статус: Плагин не установлен" : ChatColor.YELLOW + "Статус: Отключено в config.yml"));

        inv.setItem(iconSlot, makeButton(new ItemStack(icon),
                (active ? ChatColor.GREEN : ChatColor.RED) + title, iconLore, "NONE", "", ""));

        Material concrete = active ? Material.LIME_CONCRETE : Material.RED_CONCRETE;
        String indTitle = active ? ChatColor.GREEN + "✔ Подключено" : ChatColor.RED + "✖ Не подключено";
        List<String> indLore = new ArrayList<>();
        indLore.add(ChatColor.GRAY + "Плагин на сервере: " + (pluginFound ? ChatColor.GREEN + "Найден" : ChatColor.RED + "Нет"));
        if (configToggleKey != null) {
            indLore.add(ChatColor.GRAY + "В config.yml: " + (configEnabled ? ChatColor.GREEN + "ВКЛ" : ChatColor.RED + "ВЫКЛ"));
            indLore.add("");
            indLore.add(ChatColor.YELLOW + "▸ ЛКМ — переключить в config.yml");
            inv.setItem(indicatorSlot, makeButton(new ItemStack(concrete), indTitle, indLore, "ADM_TOGGLE_INT", configToggleKey, ""));
        } else {
            inv.setItem(indicatorSlot, makeButton(new ItemStack(concrete), indTitle, indLore, "NONE", "", ""));
        }
        return active;
    }

    public void openAdminProjectsList(Player player) {
        if (!player.hasPermission("boblitematics.admin")) return;
        Inventory inv = Bukkit.createInventory(new GuiHolder("ADM_PROJ_LIST", null, 0), 54,
                ChatColor.RED + "Админ: Все проекты сервера");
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
                    ChatColor.GRAY + "ID: " + ChatColor.WHITE + p.getId() + " | Статус: " + p.getState().name(),
                    ChatColor.AQUA + "Главный строитель: " + ChatColor.WHITE + p.getOwnerName(),
                    ChatColor.YELLOW + "Прогресс: " + ChatColor.WHITE + String.format(Locale.US, "%.1f%%", p.getOverallPercent())
                            + ChatColor.GRAY + " | Участников: " + p.getAcceptedMemberCount(),
                    ChatColor.GOLD + "Фонд: " + ChatColor.WHITE + (int) p.getRewardPool() + " " + plugin.getCurrencyName()
                            + ChatColor.GRAY + " | Призов: " + p.getTotalPrizeItemsCount(),
                    "",
                    ChatColor.RED + "⚠ ЛКМ — открыть админ-действия (с защитой)"
            );
            inv.setItem(slot++, makeButton(new ItemStack(icon), ChatColor.GOLD + p.getDisplayName(), lore,
                    "ADM_OPEN_PROJ", p.getId(), ""));
        }
        inv.setItem(45, makeButton(new ItemStack(Material.ARROW), ChatColor.YELLOW + "← Назад в админ-панель", List.of(), "OPEN_ADMIN", "", ""));
        player.openInventory(inv);
    }

    public void openAdminProjectControl(Player player, BuildProject project) {
        if (!player.hasPermission("boblitematics.admin")) return;
        Inventory inv = Bukkit.createInventory(new GuiHolder("ADM_PROJ_CTRL", project.getId(), 0), 36,
                ChatColor.DARK_RED + "Админ-контроль: " + project.getId());
        fillBorderRow(inv, 0, 8);
        fillBorderRow(inv, 27, 35);

        // Яркое предупреждение в центре сверху!
        inv.setItem(4, makeButton(new ItemStack(Material.REDSTONE_BLOCK), ChatColor.RED + "" + ChatColor.BOLD + "⚠ ВНИМАНИЕ: ЧУЖОЙ ПРОЕКТ!",
                List.of(ChatColor.YELLOW + "Главный строитель: " + ChatColor.WHITE + project.getOwnerName(),
                        ChatColor.GRAY + "Не меняйте настройки без причины —",
                        ChatColor.GRAY + "это напрямую влияет на стройку игроков!"), "NONE", "", ""));

        inv.setItem(10, makeButton(new ItemStack(Material.WRITABLE_BOOK), ChatColor.YELLOW + "Войти в панель владельца",
                List.of(ChatColor.RED + "⚠ Осторожно: вы будете менять чужой проект!"), "OPEN_MANAGE", project.getId(), ""));
        if (plugin.getCoreProtectHook().isAvailable() && plugin.getConfig().getBoolean("coreprotect.enabled", true)) {
            inv.setItem(11, makeButton(new ItemStack(Material.COMPASS), ChatColor.AQUA + "Пересчитать статистику зоны",
                    List.of(ChatColor.GREEN + "Безопасно: обновит статистику Топ-30"), "SYNC_COREPROTECT", project.getId(), ""));
        }
        inv.setItem(12, makeButton(new ItemStack(Material.ARMOR_STAND), ChatColor.AQUA + "Пересоздать NPC и 3D-границы",
                List.of(ChatColor.GREEN + "Безопасно: починит визуал зоны"), "ADM_FIX_VISUALS", project.getId(), ""));
        inv.setItem(14, makeButton(new ItemStack(Material.ORANGE_DYE), ChatColor.GOLD + "Пауза / Возобновить проект",
                List.of(ChatColor.GRAY + "Текущий статус: " + project.getState().name(), ChatColor.RED + "Потребует подтверждения"),
                "ADM_CONFIRM_ASK", "PROJ_PAUSE|" + project.getId(), "Сменить паузу проекта " + project.getId()));
        inv.setItem(15, makeButton(new ItemStack(Material.EMERALD_BLOCK), ChatColor.GREEN + "Принудительно завершить",
                List.of(ChatColor.GRAY + "Выплатит фонд и призы победителям", ChatColor.RED + "Потребует подтверждения"),
                "ADM_CONFIRM_ASK", "PROJ_COMPLETE|" + project.getId(), "ЗАВЕРШИТЬ проект " + project.getId()));
        inv.setItem(16, makeButton(new ItemStack(Material.TNT), ChatColor.RED + "УДАЛИТЬ проект",
                List.of(ChatColor.GRAY + "Вернёт эскроу и призовые предметы владельцу", ChatColor.DARK_RED + "Потребует подтверждения!"),
                "ADM_CONFIRM_ASK", "PROJ_DELETE|" + project.getId(), "УДАЛИТЬ проект " + project.getId()));

        inv.setItem(31, makeButton(new ItemStack(Material.ARROW), ChatColor.YELLOW + "← Назад к списку проектов", List.of(), "ADM_LIST_PROJECTS", "", ""));
        player.openInventory(inv);
    }

    public void openAdminActionConfirm(Player player, String actionPayload, String description) {
        if (!player.hasPermission("boblitematics.admin")) return;
        Inventory inv = Bukkit.createInventory(new GuiHolder("ADM_CONFIRM", actionPayload, 0), 27,
                ChatColor.DARK_RED + "⚠ Подтверждение админа");
        fillFullFrame(inv);
        inv.setItem(4, makeButton(new ItemStack(Material.REDSTONE_BLOCK), ChatColor.RED + "⚠ ВЫ УВЕРЕНЫ?",
                List.of(ChatColor.YELLOW + "Действие: " + ChatColor.WHITE + description,
                        ChatColor.GRAY + "Убедитесь, что не ломаете работу Главного строителя!"), "NONE", "", ""));
        inv.setItem(11, makeButton(new ItemStack(Material.RED_WOOL), ChatColor.RED + "" + ChatColor.BOLD + "ДА, ВЫПОЛНИТЬ",
                List.of(ChatColor.GRAY + description), "ADM_CONFIRM_EXEC", actionPayload, ""));
        inv.setItem(15, makeButton(new ItemStack(Material.LIME_WOOL), ChatColor.GREEN + "ОТМЕНА (ничего не менять)",
                List.of(), "OPEN_ADMIN", "", ""));
        player.openInventory(inv);
    }

    public void openGatherersMenu(Player player, BuildProject project) {
        Inventory inv = Bukkit.createInventory(new GuiHolder("GATHERERS", project.getId(), 0), 54,
                ChatColor.LIGHT_PURPLE + "Кто что добывает: " + ChatColor.stripColor(project.getDisplayName()));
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
                lore.add(ChatColor.AQUA + "Ресурс: " + ChatColor.WHITE + matName);
                lore.add(ChatColor.RED + "Осталось собрать: " + ChatColor.WHITE + mp.getRemainingToGather());
                if (isMe || project.canManage(player)) {
                    lore.add("");
                    lore.add(ChatColor.RED + "ЛКМ — снять с добычи");
                }
                inv.setItem(slot++, makeButton(icon, ChatColor.YELLOW + gatherer + ChatColor.GRAY + " → " + matName,
                        lore, (isMe || project.canManage(player)) ? "UNCLAIM_GATHERER" : "NONE", project.getId(), key + "|" + gatherer));
            }
        }
        if (slot == 0) {
            inv.setItem(22, makeButton(new ItemStack(Material.BARRIER), ChatColor.GRAY + "Пока никто не взялся за добычу",
                    List.of(ChatColor.DARK_GRAY + "Кликните по любому материалу в меню проекта!"), "NONE", "", ""));
        }
        inv.setItem(45, makeButton(new ItemStack(Material.ARROW), ChatColor.YELLOW + "← Назад к проекту", List.of(), "OPEN_PROJECT", project.getId(), "0"));
        player.openInventory(inv);
    }

    public void openTeamMenu(Player player, BuildProject project) {
        Inventory inv = Bukkit.createInventory(new GuiHolder("TEAM", project.getId(), 0), 54,
                ChatColor.GREEN + "Бригада: " + ChatColor.stripColor(project.getDisplayName()));
        fillBorderRow(inv, 45, 53);
        int slot = 0;
        for (Map.Entry<String, ProjectRole> e : project.getTeamRoles().entrySet()) {
            if (slot >= 45) break;
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            if (head.getItemMeta() instanceof SkullMeta sm) {
                sm.setOwningPlayer(Bukkit.getOfflinePlayer(e.getKey()));
                sm.setDisplayName(ChatColor.WHITE + e.getKey() + " — " + e.getValue().getDisplay());
                sm.setLore(List.of(ChatColor.YELLOW + "ЛКМ — сменить роль", ChatColor.RED + "ПКМ — удалить из бригады"));
                head.setItemMeta(sm);
            }
            inv.setItem(slot++, makeButton(head, ChatColor.WHITE + e.getKey() + " — " + e.getValue().getDisplay(),
                    List.of(ChatColor.YELLOW + "ЛКМ — сменить роль", ChatColor.RED + "ПКМ — удалить из бригады"),
                    "TEAM_EDIT_MEMBER", project.getId(), e.getKey()));
        }
        int reqSlot = 36;
        for (String reqNick : project.getPendingJoinRequests()) {
            if (reqSlot >= 45) break;
            inv.setItem(reqSlot++, makeButton(new ItemStack(Material.PAPER), ChatColor.YELLOW + "Заявка: " + ChatColor.WHITE + reqNick,
                    List.of(ChatColor.GREEN + "ЛКМ — принять в стройку (+ авто-подписка)", ChatColor.RED + "ПКМ — отклонить заявку"),
                    "TEAM_HANDLE_REQ", project.getId(), reqNick));
        }
        inv.setItem(45, makeButton(new ItemStack(Material.ARROW), ChatColor.YELLOW + "← Назад в управление", List.of(), "OPEN_MANAGE", project.getId(), ""));
        inv.setItem(49, makeButton(new ItemStack(Material.EMERALD), ChatColor.GREEN + "+ Добавить участника в бригаду",
                List.of(ChatColor.GRAY + "ЛКМ — ввести ник игрока в чат"), "MGR_TEAM_ADD", project.getId(), ""));
        player.openInventory(inv);
    }

    public void openSchematicHistoryMenu(Player player, BuildProject project) {
        Inventory inv = Bukkit.createInventory(new GuiHolder("SCHEM_HIST", project.getId(), 0), 54,
                ChatColor.LIGHT_PURPLE + "Версии схем: " + ChatColor.stripColor(project.getDisplayName()));
        fillBorderRow(inv, 45, 53);
        int slot = 0;
        for (SchematicVersion sv : project.getSchematicHistory()) {
            if (slot >= 45) break;
            Material mat = sv.isApproved() ? Material.FILLED_MAP : Material.PAPER;
            List<String> lore = List.of(
                    ChatColor.GRAY + "Загрузил: " + ChatColor.WHITE + sv.getUploadedBy(),
                    ChatColor.GRAY + "Дата: " + ChatColor.WHITE + sv.getTimestamp(),
                    ChatColor.GRAY + "SHA-256: " + ChatColor.AQUA + sv.getShortHash(),
                    ChatColor.GRAY + "Блоков: " + ChatColor.WHITE + sv.getTotalBlocks() + " (" + sv.getBlockTypes() + " типов)",
                    ChatColor.GRAY + "Статус: " + (sv.isApproved() ? ChatColor.GREEN + "УТВЕРЖДЕНА" : ChatColor.RED + "ОЖИДАЕТ УТВЕРЖДЕНИЯ"),
                    "",
                    sv.isApproved() ? ChatColor.YELLOW + "ЛКМ — откатиться | ПКМ — Оценить (предпросмотр)" : ChatColor.GREEN + "ЛКМ — УТВЕРДИТЬ | ПКМ — Оценить (предпросмотр)"
            );
            inv.setItem(slot++, makeButton(new ItemStack(mat), ChatColor.GOLD + "Версия v" + sv.getVersion(),
                    lore, sv.isApproved() ? "SCHEM_ROLLBACK" : "SCHEM_APPROVE", project.getId(), String.valueOf(sv.getVersion())));
        }
        inv.setItem(45, makeButton(new ItemStack(Material.ARROW), ChatColor.YELLOW + "← Назад в управление", List.of(), "OPEN_MANAGE", project.getId(), ""));
        player.openInventory(inv);
    }

    public void openPrizePoolHub(Player player, BuildProject project, boolean editMode) {
        Inventory inv = Bukkit.createInventory(new GuiHolder("PRIZE_HUB", project.getId(), 0), 27,
                (editMode ? ChatColor.GOLD + "Настройка призов: " : ChatColor.GOLD + "Призы: ") + ChatColor.stripColor(project.getDisplayName()));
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
                    ChatColor.GRAY + c.getDescription(),
                    "",
                    ChatColor.GOLD + "1 место: " + ChatColor.WHITE + p1 + " предм.",
                    ChatColor.WHITE + "2 место: " + ChatColor.WHITE + p2 + " предм.",
                    ChatColor.YELLOW + "3 место: " + ChatColor.WHITE + p3 + " предм.",
                    "",
                    editMode ? ChatColor.GREEN + "ЛКМ — открыть сундук и положить призы" : ChatColor.AQUA + "ЛКМ — посмотреть призы"
            );
            inv.setItem(slots[i], makeButton(new ItemStack(c.getIcon()), c.getTitle(), lore,
                    "OPEN_PRIZE_CAT", project.getId(), c.name() + "|" + (editMode ? "EDIT" : "VIEW")));
        }

        inv.setItem(22, makeButton(new ItemStack(Material.ARROW), ChatColor.YELLOW + "← Назад",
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
                    player.sendMessage(plugin.getChatPrefix() + ChatColor.YELLOW + "Этот призовой пул сейчас редактирует "
                            + ChatColor.WHITE + who.getName() + ChatColor.YELLOW + ". Открыт режим просмотра.");
                    editMode = false;
                } else {
                    activePrizeEditors.put(lockKey, player.getUniqueId());
                }
            }
        }
        String holderType = (editMode ? "PRIZE_EDIT_" : "PRIZE_VIEW_") + cat.name();
        Inventory inv = Bukkit.createInventory(new GuiHolder(holderType, project.getId(), 0), 45,
                (editMode ? ChatColor.DARK_GREEN + "Клади призы: " : ChatColor.GOLD + "Призы: ") + ChatColor.stripColor(cat.getTitle()));

        fillBorderRow(inv, 0, 8);
        fillBorderRow(inv, 36, 44);
        inv.setItem(17, makeButton(new ItemStack(Material.GRAY_STAINED_GLASS_PANE), " ", List.of(), "NONE", "", ""));
        inv.setItem(26, makeButton(new ItemStack(Material.GRAY_STAINED_GLASS_PANE), " ", List.of(), "NONE", "", ""));
        inv.setItem(35, makeButton(new ItemStack(Material.GRAY_STAINED_GLASS_PANE), " ", List.of(), "NONE", "", ""));

        inv.setItem(9, makeButton(new ItemStack(Material.GOLD_BLOCK), ChatColor.GOLD + "🥇 1-е место (7 слотов →)",
                List.of(editMode ? ChatColor.GREEN + "Положите предметы в ячейки справа" : ChatColor.GRAY + "Награда за 1 место"), "NONE", "", ""));
        inv.setItem(18, makeButton(new ItemStack(Material.IRON_BLOCK), ChatColor.WHITE + "🥈 2-е место (7 слотов →)",
                List.of(editMode ? ChatColor.GREEN + "Положите предметы в ячейки справа" : ChatColor.GRAY + "Награда за 2 место"), "NONE", "", ""));
        inv.setItem(27, makeButton(new ItemStack(Material.COPPER_BLOCK), ChatColor.YELLOW + "🥉 3-е место (7 слотов →)",
                List.of(editMode ? ChatColor.GREEN + "Положите предметы в ячейки справа" : ChatColor.GRAY + "Награда за 3 место"), "NONE", "", ""));

        int[][] rows = {{10, 16}, {19, 25}, {28, 34}};
        for (int place = 1; place <= 3; place++) {
            List<ItemStack> items = project.getPrizeItems(cat, place);
            for (int i = 0; i < items.size() && (rows[place - 1][0] + i) <= rows[place - 1][1]; i++) {
                inv.setItem(rows[place - 1][0] + i, items.get(i).clone());
            }
        }

        inv.setItem(40, makeButton(new ItemStack(Material.ARROW),
                editMode ? ChatColor.GREEN + "Сохранить и назад" : ChatColor.YELLOW + "← Назад",
                List.of(editMode ? ChatColor.GRAY + "Призы сохраняются автоматически при закрытии" : ""),
                "OPEN_PRIZE_HUB", project.getId(), editMode ? "EDIT" : "VIEW"));
        player.openInventory(inv);
    }

    public void openSupplyMenu(Player player, BuildProject project) {
        Inventory inv = Bukkit.createInventory(new GuiHolder("SUPPLY", project.getId(), 0), 54,
                ChatColor.GOLD + "Биржа поставок: " + ChatColor.stripColor(project.getDisplayName()));
        fillBorderRow(inv, 45, 53);
        int slot = 0;
        for (SupplyOrder o : project.getSupplyOrders().values()) {
            if (o.isCompleted() || slot >= 45) continue;
            ItemStack icon = plugin.getCustomItemService().buildDisplayIcon(o.getItemKey(), project.getCustomIcons().get(o.getItemKey()));
            String matName = plugin.getCustomItemService().prettyName(o.getItemKey());
            List<String> lore = List.of(
                    ChatColor.GRAY + "Заявка: " + ChatColor.WHITE + o.getOrderId() + " (от " + o.getCreatedBy() + ")",
                    ChatColor.AQUA + "Осталось принести: " + ChatColor.WHITE + o.getRemaining() + " / " + o.getRequiredAmount(),
                    ChatColor.GREEN + "Награда из фонда: " + ChatColor.WHITE + (int) o.getRewardAmount() + " " + plugin.getCurrencyName(),
                    ChatColor.YELLOW + "Исполнитель: " + ChatColor.WHITE + (o.getClaimedBy() != null ? o.getClaimedBy() : "Свободно"),
                    "",
                    ChatColor.GOLD + "ЛКМ — взять заявку на себя"
            );
            inv.setItem(slot++, makeButton(icon, ChatColor.YELLOW + matName + " x" + o.getRemaining(), lore, "TAKE_SUPPLY", project.getId(), o.getOrderId()));
        }
        inv.setItem(45, makeButton(new ItemStack(Material.ARROW), ChatColor.YELLOW + "← Назад к проекту", List.of(), "OPEN_PROJECT", project.getId(), "0"));
        inv.setItem(49, makeButton(new ItemStack(Material.GOLD_BLOCK), ChatColor.GOLD + "Фонд проекта (Эскроу): " + (int) project.getRewardPool(),
                List.of(ChatColor.GRAY + "Пополнить: /bob fund " + project.getId() + " <сумма>",
                        ChatColor.GRAY + "Создать заявку: /bob supply request " + project.getId() + " <мат> <кол-во> [награда]"), "NONE", "", ""));
        player.openInventory(inv);
    }

    public void openGalleryMenu(Player player) {
        Inventory inv = Bukkit.createInventory(new GuiHolder("GALLERY", null, 0), 54,
                ChatColor.GOLD + "Витрина завершённых проектов");
        fillBorderRow(inv, 45, 53);
        int slot = 10;
        for (BuildProject p : plugin.getProjectManager().getProjects()) {
            if (p.getState() != ProjectState.COMPLETED || slot >= 44) continue;
            if (slot % 9 == 8) slot += 2;
            if (slot % 9 == 0) slot += 1;
            List<String> lore = new ArrayList<>();
            lore.add(ChatColor.AQUA + "Архитектор: " + ChatColor.WHITE + p.getOwnerName());
            lore.add(ChatColor.GRAY + "Дата завершения: " + ChatColor.WHITE + (p.getCompletedAt() != null ? p.getCompletedAt() : "—"));
            lore.add(ChatColor.YELLOW + "Затрачено материалов: " + ChatColor.WHITE + p.getTotalRequiredBlocksCount() + " блоков");
            lore.add(ChatColor.GREEN + "Бригада: " + ChatColor.WHITE + (p.getTeamRoles().isEmpty() ? "—" : String.join(", ", p.getTeamRoles().keySet())));
            lore.add("");
            lore.add(ChatColor.GOLD + "ЛКМ — посмотреть Топ-30 строителей");
            inv.setItem(slot++, makeButton(new ItemStack(Material.EMERALD_BLOCK), ChatColor.GOLD + "✦ " + p.getDisplayName(), lore, "OPEN_TOP30", p.getId(), ""));
        }
        inv.setItem(45, makeButton(new ItemStack(Material.ARROW), ChatColor.YELLOW + "← Назад", List.of(), "OPEN_MAIN", "", ""));
        player.openInventory(inv);
    }

    public void openSeasonLeagueMenu(Player player) {
        Inventory inv = Bukkit.createInventory(new GuiHolder("LEAGUE", null, 0), 54,
                ChatColor.LIGHT_PURPLE + "Лига строителей — " + plugin.getSeasonLeagueService().getSeasonName());
        fillBorderRow(inv, 45, 53);
        List<SeasonLeagueEntry> top = plugin.getSeasonLeagueService().getTop(30);
        for (int i = 0; i < top.size() && i < 30; i++) {
            SeasonLeagueEntry e = top.get(i);
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            if (head.getItemMeta() instanceof SkullMeta sm) {
                sm.setOwningPlayer(Bukkit.getOfflinePlayer(e.getPlayerName()));
                sm.setDisplayName(ChatColor.GOLD + "#" + (i + 1) + " " + ChatColor.WHITE + e.getPlayerName() + " " + e.getTierName());
                sm.setLore(List.of(
                        ChatColor.YELLOW + "Сезонный счёт: " + ChatColor.WHITE + e.getTotalScore(),
                        ChatColor.GREEN + "Чистые блоки: " + ChatColor.WHITE + e.getNetBlocks(),
                        ChatColor.GOLD + "Вклад в фонды: " + ChatColor.WHITE + (int) e.getFundedAmount() + " " + plugin.getCurrencyName(),
                        ChatColor.AQUA + "Закрыто поставок: " + ChatColor.WHITE + e.getClosedSupplies()
                ));
                head.setItemMeta(sm);
            }
            inv.setItem(i, head);
        }
        inv.setItem(45, makeButton(new ItemStack(Material.ARROW), ChatColor.YELLOW + "← Назад", List.of(), "OPEN_MAIN", "", ""));
        player.openInventory(inv);
    }

    public void openQuestsMenu(Player player) {
        Inventory inv = Bukkit.createInventory(new GuiHolder("QUESTS", null, 0), 54,
                ChatColor.LIGHT_PURPLE + "Общие квесты сервера");
        fillBorderRow(inv, 45, 53);

        ServerQuest active = plugin.getQuestManager().getActiveQuest();
        if (active != null) {
            inv.setItem(4, makeButton(new ItemStack(Material.NETHER_STAR), ChatColor.GOLD + "Активный: " + active.getName(),
                    List.of(ChatColor.GRAY + active.getDescription(),
                            ChatColor.YELLOW + "Прогресс: " + ChatColor.WHITE + active.getCurrentProgress() + " / " + active.getGoal(),
                            ChatColor.GREEN + "Награда: " + ChatColor.WHITE + (int) active.getRewardMoney() + " " + plugin.getCurrencyName(),
                            ChatColor.AQUA + "ЛКМ — показать/скрыть полосу квеста"), "TOGGLE_BOSSBAR", "", ""));

            int slot = 19;
            int rank = 1;
            for (Map.Entry<UUID, Integer> e : active.getTopContributors(10)) {
                if (slot == 26) slot = 28;
                OfflinePlayer op = Bukkit.getOfflinePlayer(e.getKey());
                ItemStack head = new ItemStack(Material.PLAYER_HEAD);
                if (head.getItemMeta() instanceof SkullMeta sm) {
                    sm.setOwningPlayer(op);
                    sm.setDisplayName(ChatColor.YELLOW + "#" + rank++ + " " + ChatColor.WHITE + (op.getName() != null ? op.getName() : "Player"));
                    sm.setLore(List.of(ChatColor.GREEN + "Вклад в квест: " + ChatColor.WHITE + e.getValue()));
                    head.setItemMeta(sm);
                }
                inv.setItem(slot++, head);
            }
        } else {
            inv.setItem(4, makeButton(new ItemStack(Material.BOOK), ChatColor.GRAY + "Сейчас нет активного квеста",
                    List.of(), "NONE", "", ""));
        }

        if (player.hasPermission("boblitematics.admin") || player.hasPermission("minecavern.projects.admin")) {
            int slot = 37;
            for (ServerQuest tpl : plugin.getQuestManager().getTemplates()) {
                if (slot >= 44) break;
                inv.setItem(slot++, makeButton(new ItemStack(Material.LIME_DYE), ChatColor.GREEN + "Запустить: " + tpl.getName(),
                        List.of(ChatColor.GRAY + tpl.getDescription(), ChatColor.YELLOW + "Цель: " + tpl.getGoal()),
                        "ADMIN_START_QUEST", tpl.getId(), ""));
            }
            if (active != null) {
                inv.setItem(53, makeButton(new ItemStack(Material.RED_WOOL), ChatColor.RED + "Остановить квест",
                        List.of(), "ADMIN_STOP_QUEST", "", ""));
            }
        }

        inv.setItem(45, makeButton(new ItemStack(Material.ARROW), ChatColor.YELLOW + "← Назад к проектам", List.of(), "OPEN_MAIN", "", ""));
        player.openInventory(inv);
    }

    public void openTransferConfirm(Player player, BuildProject project, String targetName) {
        Inventory inv = Bukkit.createInventory(new GuiHolder("TRANSFER_CONFIRM", project.getId(), 0), 27,
                ChatColor.GOLD + "Передать проект: " + ChatColor.stripColor(project.getDisplayName()));
        fillBorderRow(inv, 0, 8);
        fillBorderRow(inv, 18, 26);

        inv.setItem(4, makeButton(new ItemStack(Material.GOLDEN_HELMET),
                ChatColor.GOLD + "⚠ ПОДТВЕРЖДЕНИЕ ПЕРЕДАЧИ ПРАВ",
                List.of(ChatColor.GRAY + "Проект: " + ChatColor.WHITE + project.getDisplayName(),
                        ChatColor.GRAY + "Новый Главный строитель: " + ChatColor.GOLD + targetName,
                        ChatColor.GRAY + "Ваша новая роль: " + ChatColor.LIGHT_PURPLE + "Помощник Гл. строителя",
                        "",
                        ChatColor.RED + "После передачи удалять, завершать и передавать",
                        ChatColor.RED + "проект сможет только новый Главный строитель!"),
                "NONE", "", ""));
        inv.setItem(11, makeButton(new ItemStack(Material.LIME_WOOL), ChatColor.GREEN + "✔ ДА, ПЕРЕДАТЬ ПРОЕКТ",
                List.of(ChatColor.GRAY + "Назначить " + ChatColor.WHITE + targetName + ChatColor.GRAY + " Главным строителем"),
                "MGR_TRANSFER_EXEC", project.getId(), targetName));
        inv.setItem(15, makeButton(new ItemStack(Material.RED_WOOL), ChatColor.RED + "✖ ОТМЕНА",
                List.of(ChatColor.GRAY + "Вернуться в управление проектом"),
                "OPEN_MANAGE", project.getId(), ""));
        player.openInventory(inv);
    }

    public void openDeleteConfirm(Player player, BuildProject project) {
        Inventory inv = Bukkit.createInventory(new GuiHolder("CONFIRM_DELETE", project.getId(), 0), 27,
                ChatColor.DARK_RED + "Удалить " + project.getId() + "?");
        inv.setItem(11, makeButton(new ItemStack(Material.RED_WOOL), ChatColor.RED + "ДА, УДАЛИТЬ ЗОНУ",
                List.of(ChatColor.GRAY + "Блоки в мире останутся нетронутыми"), "MGR_DELETE_CONFIRM", project.getId(), ""));
        inv.setItem(15, makeButton(new ItemStack(Material.LIME_WOOL), ChatColor.GREEN + "Отмена",
                List.of(), "OPEN_MANAGE", project.getId(), ""));
        player.openInventory(inv);
    }

    public void openOwnerQuestLeaderboard(Player player, String ownerName, String backProjectId) {
        Inventory inv = Bukkit.createInventory(new GuiHolder("OWNER_QTOP", ownerName, 0), 54,
                ChatColor.GREEN + "Квест-импакт для " + ownerName);
        fillBorderRow(inv, 45, 53);

        List<QuestPointsEntry> top = plugin.getBuilderQuestService().getOwnerLeaderboard(ownerName, 30);
        for (int i = 0; i < top.size() && i < 30; i++) {
            QuestPointsEntry e = top.get(i);
            int rank = i + 1;
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            if (head.getItemMeta() instanceof SkullMeta sm) {
                sm.setOwningPlayer(Bukkit.getOfflinePlayer(e.getPlayerName()));
                String rc = rank == 1 ? ChatColor.GOLD.toString() : (rank <= 3 ? ChatColor.YELLOW.toString() : ChatColor.AQUA.toString());
                sm.setDisplayName(rc + "#" + rank + " " + ChatColor.WHITE + e.getPlayerName());
                sm.setLore(List.of(
                        ChatColor.GOLD + "Всего очков квестов: " + ChatColor.WHITE + e.getTotalPoints(),
                        ChatColor.AQUA + "За принос материалов: " + ChatColor.WHITE + e.getMaterialPoints(),
                        ChatColor.GREEN + "За спринты прогресса: " + ChatColor.WHITE + e.getProgressPoints()
                ));
                head.setItemMeta(sm);
            }
            inv.setItem(i, head);
        }
        if (top.isEmpty()) {
            inv.setItem(13, makeButton(new ItemStack(Material.BARRIER), ChatColor.GRAY + "Очков квестов пока нет",
                    List.of(ChatColor.DARK_GRAY + "Приносите приоритетные ресурсы в сундуки или участвуйте в спринтах!"), "NONE", "", ""));
        }
        if (backProjectId != null && !backProjectId.isEmpty()) {
            inv.setItem(45, makeButton(new ItemStack(Material.ARROW), ChatColor.YELLOW + "← Назад к проекту", List.of(), "OPEN_PROJECT", backProjectId, "0"));
        } else {
            inv.setItem(45, makeButton(new ItemStack(Material.ARROW), ChatColor.YELLOW + "← Назад", List.of(), "OPEN_MAIN", "", ""));
        }
        player.openInventory(inv);
    }

    public void openTop30Builders(Player player, BuildProject project) {
        Inventory inv = Bukkit.createInventory(new GuiHolder("TOP30", project.getId(), 0), 54,
                ChatColor.GOLD + "Топ-30: " + ChatColor.stripColor(project.getDisplayName()));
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
                String rankColor = rank == 1 ? ChatColor.GOLD.toString() : (rank <= 3 ? ChatColor.YELLOW.toString() : ChatColor.AQUA.toString());
                meta.setDisplayName(rankColor + "#" + rank + " " + ChatColor.WHITE + stat.getPlayerName());
                meta.setLore(List.of(
                        ChatColor.GREEN + "Чистый вклад: " + ChatColor.WHITE + stat.getNetPlaced(),
                        ChatColor.GRAY + "Поставлено: " + ChatColor.WHITE + stat.getPlaced() + " | Сломано: " + stat.getBroken(),
                        ChatColor.YELLOW + "Доля в стройке: " + ChatColor.WHITE + String.format(Locale.US, "%.1f%%", share)
                ));
                head.setItemMeta(meta);
            }
            inv.setItem(i, head);
        }

        inv.setItem(45, makeButton(new ItemStack(Material.ARROW), ChatColor.YELLOW + "← Назад к проекту", List.of(), "OPEN_PROJECT", project.getId(), "0"));
        if (project.canManage(player)) {
            inv.setItem(49, makeButton(new ItemStack(Material.COMPASS), ChatColor.AQUA + "Обновить статистику блоков",
                    List.of(ChatColor.GRAY + "Пересчитать вклад всех строителей зоны"), "SYNC_COREPROTECT", project.getId(), ""));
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
        return ChatColor.GREEN + "█".repeat(filled) + ChatColor.DARK_GRAY + "░".repeat(10 - filled)
                + ChatColor.WHITE + " " + String.format(Locale.US, "%.1f%%", percent);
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
            pl.sendMessage(plugin.getChatPrefix() + ChatColor.GREEN + "Призовой пул «" + cat.getTitle() + ChatColor.GREEN + "» сохранён!");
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
            player.sendMessage(plugin.getChatPrefix() + ChatColor.RED + "Произошла ошибка при обработке кнопки. Попробуйте снова.");
        }
    }

    private void handleGuiAction(InventoryClickEvent event, Player player, BuildProject p, String action, String target, String extra, int page) {
        switch (action) {
            case "OPEN_GUILD_PROJECTS" -> openGuildProjectsMenu(player, target != null ? target : "", page);
            case "OPEN_GUILD_TOP" -> openGuildLeaderboardMenu(player);
            case "OPEN_MGR_GUILD" -> { if (p != null) openGuildManageMenu(player, p); }
            case "MGR_GUILD_LINK_MINE" -> {
                if (p == null || !p.canManage(player)) return;
                var info = plugin.getTownGuildHook().getPlayerGuild(player);
                if (info == null) {
                    player.sendMessage(ChatColor.RED + "Вы сейчас не состоите в гильдии.");
                    return;
                }
                p.setLinkedSettlement(info.provider() + ": " + info.name());
                plugin.getProjectManager().saveAll();
                plugin.getWebMapService().refreshAllMaps();
                player.sendMessage(plugin.getChatPrefix() + ChatColor.GREEN + "Проект привязан к гильдии " + ChatColor.AQUA + info.name() + "!");
                openGuildManageMenu(player, p);
            }
            case "MGR_GUILD_UNLINK" -> {
                if (p == null || !p.canManage(player)) return;
                p.setLinkedSettlement(null);
                p.setGuildOnly(false);
                plugin.getProjectManager().saveAll();
                plugin.getWebMapService().refreshAllMaps();
                player.sendMessage(plugin.getChatPrefix() + ChatColor.YELLOW + "Проект отвязан от гильдии.");
                openGuildManageMenu(player, p);
            }
            case "MGR_GUILD_TOGGLE_ONLY" -> {
                if (p == null || !p.canManage(player)) return;
                if (p.getLinkedSettlement() == null || p.getLinkedSettlement().isBlank()) {
                    player.sendMessage(ChatColor.RED + "Сначала привяжите проект к гильдии!");
                    return;
                }
                p.setGuildOnly(!p.isGuildOnly());
                plugin.getProjectManager().saveAll();
                openGuildManageMenu(player, p);
            }
            case "MGR_GUILD_INVITE_ALL" -> {
                if (p == null || !p.canManage(player)) return;
                int added = plugin.getTownGuildHook().inviteEntireGuildToProject(p, player);
                if (added < 0) player.sendMessage(ChatColor.RED + "Вы не состоите в гильдии.");
                else player.sendMessage(plugin.getChatPrefix() + ChatColor.GREEN + "Добавлено участников гильдии в бригаду: " + ChatColor.WHITE + added);
                openGuildManageMenu(player, p);
            }
            case "MGR_GUILD_CALL" -> {
                if (p == null || !p.canManage(player)) return;
                if (p.getLinkedSettlement() == null || p.getLinkedSettlement().isBlank()) {
                    player.sendMessage(ChatColor.RED + "Проект не привязан к гильдии.");
                    return;
                }
                int sent = plugin.getTownGuildHook().rallyGuildForProject(p, player, "");
                player.sendMessage(plugin.getChatPrefix() + ChatColor.GREEN + "Созыв гильдии отправлен (" + sent + " онлайн).");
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
                boolean inLinkedGuild = plugin.getTownGuildHook().isPlayerInLinkedGuild(player, p.getLinkedSettlement());
                if (p.isGuildOnly() && !inLinkedGuild && !p.isAdmin(player)) {
                    String gName = me.minecavern.projects.service.TownGuildHook.stripProviderPrefix(p.getLinkedSettlement());
                    player.sendMessage(plugin.getChatPrefix() + ChatColor.RED + "Эта стройка доступна только участникам гильдии «" + gName + "»!");
                    return;
                }
                if (p.isClosed() && !(inLinkedGuild && plugin.getTownGuildHook().isAutoAcceptGuildMembersEnabled())) {
                    p.getPendingJoinRequests().add(player.getName());
                    plugin.getProjectManager().saveAll();
                    player.sendMessage(plugin.getChatPrefix() + ChatColor.YELLOW + "Заявка на вступление в «" + p.getDisplayName() + "» отправлена Главному строителю!");
                    Player owner = p.getOwnerUuid() != null ? Bukkit.getPlayer(p.getOwnerUuid()) : Bukkit.getPlayerExact(p.getOwnerName());
                    if (owner != null && owner.isOnline()) {
                        owner.sendMessage(plugin.getChatPrefix() + ChatColor.AQUA + player.getName() + " подал заявку в стройку «" + p.getDisplayName() + "» (откройте Бригада и роли).");
                    }
                } else {
                    p.acceptMember(player.getName(), player.getUniqueId(), ProjectRole.BUILDER);
                    plugin.getProjectManager().saveAll();
                    player.sendMessage(plugin.getChatPrefix() + ChatColor.GREEN + "Вы вступили в стройку «" + p.getDisplayName() + "» и автоматически подписались на уведомления!");
                }
                openProjectDetails(player, p, page);
            }
            case "TEAM_HANDLE_REQ" -> {
                if (p == null || !p.canManage(player) || extra == null) return;
                if (event.isRightClick()) {
                    p.getPendingJoinRequests().removeIf(n -> n.equalsIgnoreCase(extra));
                    player.sendMessage(ChatColor.YELLOW + "Заявка от " + extra + " отклонена.");
                } else {
                    Player targetP = Bukkit.getPlayerExact(extra);
                    p.acceptMember(extra, targetP != null ? targetP.getUniqueId() : null, ProjectRole.BUILDER);
                    player.sendMessage(ChatColor.GREEN + "Игрок " + extra + " принят в стройку (+ авто-подписка)!");
                    if (targetP != null && targetP.isOnline()) {
                        targetP.sendMessage(plugin.getChatPrefix() + ChatColor.GREEN + "Вашу заявку в стройку «" + p.getDisplayName() + "» одобрили!");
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
            case "MGR_ANNOUNCE_TEAM" -> startChatPrompt(player, p, "ANNOUNCE", ChatColor.GOLD + "Напишите объявление для бригады и подписчиков (или «отмена»):");
            case "MGR_SHARE_COORDS" -> {
                if (p == null || !p.canManage(player)) return;
                var b = p.getBuildRegion();
                var s = p.getStorageRegion();
                Bukkit.broadcastMessage(plugin.getChatPrefix() + ChatColor.WHITE + player.getName()
                        + ChatColor.GRAY + " поделился координатами «" + p.getDisplayName() + "»: "
                        + ChatColor.YELLOW + "Стройка " + b.getCenterX() + ", " + b.getCenterY() + ", " + b.getCenterZ()
                        + ChatColor.GRAY + " | " + ChatColor.AQUA + "Склад " + s.getCenterX() + ", " + s.getCenterY() + ", " + s.getCenterZ());
                player.closeInventory();
            }
            case "MGR_SET_COORDS" -> startChatPrompt(player, p, "SET_COORDS", ChatColor.AQUA + "Введите 6 чисел <x1 y1 z1 x2 y2 z2> (или «отмена»):");
            case "OPEN_TEAM" -> { if (p != null && p.canManage(player)) openTeamMenu(player, p); }
            case "OPEN_SCHEM_HIST" -> { if (p != null && p.canManage(player)) openSchematicHistoryMenu(player, p); }
            case "UNCLAIM_GATHERER" -> {
                if (p != null && extra != null && extra.contains("|")) {
                    String[] parts = extra.split("\\|", 2);
                    p.toggleMaterialClaim(parts[0], parts[1]);
                    player.sendMessage(ChatColor.YELLOW + "Заявка на добычу снята.");
                    openGatherersMenu(player, p);
                }
            }
            case "TEAM_EDIT_MEMBER" -> {
                if (p == null || !p.canManage(player) || extra == null) return;
                if (event.isRightClick()) {
                    p.getTeamRoles().remove(extra);
                    player.sendMessage(ChatColor.YELLOW + "Игрок " + extra + " удалён из бригады.");
                } else {
                    ProjectRole cur = p.getTeamRoles().getOrDefault(extra, ProjectRole.BUILDER);
                    ProjectRole next = switch (cur) {
                        case BUILDER -> ProjectRole.SUPPLIER;
                        case SUPPLIER -> ProjectRole.FOREMAN;
                        case FOREMAN -> ProjectRole.ASSISTANT;
                        default -> ProjectRole.BUILDER;
                    };
                    p.getTeamRoles().put(extra, next);
                    player.sendMessage(ChatColor.GREEN + "Роль " + extra + " изменена на " + next.getDisplay());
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
                    player.sendMessage(ChatColor.RED + "Передать проект может только Главный строитель или администратор.");
                    return;
                }
                player.closeInventory();
                pendingChatEdits.put(player.getUniqueId(), new PendingEdit(p.getId(), "TRANSFER_OWNER", System.currentTimeMillis() + 60_000L));
                player.sendMessage(plugin.getChatPrefix() + ChatColor.GOLD + "Введите ник игрока (онлайн), которому хотите передать проект «"
                        + p.getDisplayName() + "» (или «отмена»):");
                sendBobInHintOnce(player);
            }
            case "MGR_TRANSFER_EXEC" -> {
                if (p == null || !p.canRadicalManage(player) || extra == null || extra.isBlank()) return;
                Player newOwner = Bukkit.getPlayerExact(extra);
                if (newOwner == null) {
                    player.sendMessage(ChatColor.RED + "Игрок '" + extra + "' сейчас не в сети. Передача отменена.");
                    openZoneManager(player, p);
                    return;
                }
                plugin.getProjectManager().transferOwnership(p, player, newOwner);
                openProjectDetails(player, p, 0);
            }
            case "MGR_EDIT_NAME" -> startChatPrompt(player, p, "NAME", ChatColor.GOLD + "Введите новое название проекта (или 'отмена'):");
            case "MGR_EDIT_TOWN" -> startChatPrompt(player, p, "TOWN", ChatColor.AQUA + "Введите название города/гильдии (или 'отмена'):");
            case "MGR_FUND" -> startChatPrompt(player, p, "FUND", ChatColor.GREEN + "Введите сумму пополнения фонда проекта (или 'отмена'):");
            case "MGR_TEAM_ADD" -> startChatPrompt(player, p, "TEAM_ADD", ChatColor.GREEN + "Введите ник игрока для добавления в бригаду (или 'отмена'):");
            case "MGR_SUPPLY_NEW" -> {
                if (p == null || !p.canCreateSupplyRequest(player)) return;
                if (player.getInventory().getItemInMainHand().getType().isAir()) {
                    player.sendMessage(ChatColor.RED + "Возьмите нужный предмет в основную руку!");
                    return;
                }
                startChatPrompt(player, p, "SUPPLY_NEW", ChatColor.GOLD + "Введите <кол-во> <награда> через пробел (например: 256 100):");
            }
            case "MGR_SPRINT_NEW" -> startChatPrompt(player, p, "SPRINT_NEW", ChatColor.LIGHT_PURPLE + "Введите <начало> <конец> <цель%> <очки> (например: 16:00 20:00 25 500):");
            case "MGR_MOVE_PROMPT" -> startChatPrompt(player, p, "MOVE", ChatColor.LIGHT_PURPLE + "Введите сдвиг <dx> <dy> <dz> через пробел (например: 5 0 -2):");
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
                        player.sendMessage(plugin.getChatPrefix() + ChatColor.GREEN + "Прогресс сундуков и блоков обновлён.");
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
                player.sendMessage(plugin.getChatPrefix() + ChatColor.YELLOW + "Интеграция " + ChatColor.WHITE + target
                        + ChatColor.YELLOW + " переключена: " + (next ? ChatColor.GREEN + "ВКЛ" : ChatColor.RED + "ВЫКЛ"));
                openAdminIntegrationsMenu(player);
            }
            case "ADM_LIST_PROJECTS" -> openAdminProjectsList(player);
            case "ADM_OPEN_PROJ" -> { if (p != null) openAdminProjectControl(player, p); }
            case "ADM_FIX_VISUALS" -> {
                if (!player.hasPermission("boblitematics.admin") || p == null) return;
                plugin.getBorderDisplayService().spawnBordersForProject(p);
                plugin.getFancyNpcService().spawnOrUpdateNpc(p);
                plugin.getWebMapService().refreshAllMaps();
                player.sendMessage(plugin.getChatPrefix() + ChatColor.GREEN + "Границы, FancyNPC и маркеры карт для '" + p.getId() + "' пересозданы.");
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
                    player.sendMessage(plugin.getChatPrefix() + ChatColor.YELLOW + "Сезонная лига сброшена.");
                    openAdminMenu(player);
                } else if (target.startsWith("PROJ_PAUSE|")) {
                    BuildProject proj = plugin.getProjectManager().getProject(target.substring("PROJ_PAUSE|".length()));
                    if (proj != null) {
                        proj.setState(proj.getState() == ProjectState.PAUSED ? ProjectState.ACTIVE : ProjectState.PAUSED);
                        plugin.getProjectManager().saveAll();
                        plugin.getWebMapService().refreshAllMaps();
                        player.sendMessage(plugin.getChatPrefix() + ChatColor.YELLOW + "Статус проекта '" + proj.getId() + "' изменён на " + proj.getState().name());
                    }
                    openAdminProjectsList(player);
                } else if (target.startsWith("PROJ_COMPLETE|")) {
                    BuildProject proj = plugin.getProjectManager().getProject(target.substring("PROJ_COMPLETE|".length()));
                    if (proj != null) {
                        plugin.getProjectManager().completeProject(proj);
                        player.sendMessage(plugin.getChatPrefix() + ChatColor.GREEN + "Проект '" + proj.getId() + "' принудительно завершён.");
                    }
                    openAdminProjectsList(player);
                } else if (target.startsWith("PROJ_DELETE|")) {
                    String pid = target.substring("PROJ_DELETE|".length());
                    if (plugin.getProjectManager().deleteProject(pid)) {
                        player.sendMessage(plugin.getChatPrefix() + ChatColor.RED + "Проект '" + pid + "' удалён (эскроу и призовые пулы возвращены владельцу).");
                    }
                    openAdminProjectsList(player);
                }
            }
            case "MGR_LIFECYCLE" -> {
                if (p == null || !p.canRadicalManage(player)) {
                    player.sendMessage(ChatColor.RED + "Пауза, завершение и удаление доступны только Главному строителю (владельцу) или админу.");
                    return;
                }
                if (event.isRightClick()) {
                    openDeleteConfirm(player, p);
                } else if (event.isShiftClick()) {
                    plugin.getProjectManager().completeProject(p);
                    player.sendMessage(ChatColor.GREEN + "Проект завершён и добавлен в Витрину!");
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
                player.sendMessage(ChatColor.AQUA + "[CoreProtect] Запущена асинхронная синхронизация всех активных зон.");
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
                player.sendMessage(plugin.getChatPrefix() + ChatColor.AQUA + "3D-границы зон " + (vis ? "включены." : "скрыты."));
            }
            case "TOGGLE_HUD" -> {
                boolean on = plugin.getZonePresenceHudService().toggle(player);
                player.sendMessage(plugin.getChatPrefix() + ChatColor.GOLD + "HUD зон " + (on ? "включён." : "отключён."));
            }
            case "TOGGLE_FILTER" -> {
                sortFilterMode.put(player.getUniqueId(), (sortFilterMode.getOrDefault(player.getUniqueId(), 0) + 1) % 3);
                if (p != null) openProjectDetails(player, p, 0);
            }
            case "TOGGLE_SUB" -> {
                if (p != null) {
                    boolean sub = p.toggleSubscriber(player.getUniqueId());
                    player.sendMessage(plugin.getChatPrefix() + ChatColor.GOLD + "Вы " + (sub ? "подписались на «" : "отписались от «") + p.getDisplayName() + "».");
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
                    player.sendMessage(ChatColor.GOLD + "[Приоритет] " + plugin.getCustomItemService().prettyName(extra) + " → " + next.getDisplay());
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
                        player.sendMessage(ChatColor.YELLOW + "Подождите пару секунд перед следующей заявкой.");
                        return;
                    }
                    claimCooldowns.put(player.getUniqueId(), now);
                }
                boolean nowClaimed = p.toggleMaterialClaim(extra, player.getName());
                String name = plugin.getCustomItemService().prettyName(extra);
                if (nowClaimed) {
                    Bukkit.broadcastMessage(ChatColor.GOLD + "[Стройка] " + ChatColor.WHITE + player.getName()
                            + ChatColor.GRAY + " взялся добыть " + ChatColor.AQUA + name
                            + ChatColor.GRAY + " (осталось " + mp.getRemainingToGather() + ") для «" + p.getDisplayName() + "»!");
                } else {
                    player.sendMessage(ChatColor.YELLOW + "[Стройка] Вы сняли себя с добычи " + name + ".");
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
                    player.sendMessage(ChatColor.AQUA + "[Навигатор] До «" + p.getDisplayName() + "»: "
                            + ChatColor.WHITE + dist + " блоков (" + dir + ") → "
                            + ChatColor.YELLOW + b.getCenterX() + ", " + b.getCenterY() + ", " + b.getCenterZ());
                } else {
                    player.sendMessage(ChatColor.AQUA + "[Навигатор] Проект «" + p.getDisplayName() + "» в мире "
                            + b.getWorldName() + " → " + b.getCenterX() + ", " + b.getCenterY() + ", " + b.getCenterZ());
                }
            }
            case "MGR_CALL_BUILDERS" -> {
                if (p == null || !p.canManage(player)) return;
                long now = System.currentTimeMillis();
                long prev = callBuildersCooldowns.getOrDefault(p.getId(), 0L);
                if (now - prev < 600_000L) {
                    long mins = Math.max(1, (600_000L - (now - prev)) / 60_000L);
                    player.sendMessage(ChatColor.YELLOW + "Следующий общий созыв доступен через " + mins + " мин.");
                    return;
                }
                callBuildersCooldowns.put(p.getId(), now);
                BoundingBox3D b = p.getBuildRegion();
                String topNeed = p.getProgressCache().values().stream()
                        .filter(m -> !m.isComplete())
                        .max(Comparator.comparingInt(MaterialProgress::getRemainingToGather))
                        .map(m -> plugin.getCustomItemService().prettyName(m.getItemKey()) + " (" + m.getRemainingToGather() + ")")
                        .orElse("помощь в строительстве");
                Bukkit.broadcastMessage(ChatColor.GOLD + "🔔 [Сбор на стройку] " + ChatColor.WHITE + player.getName()
                        + ChatColor.YELLOW + " зовёт всех на «" + p.getDisplayName() + "»! "
                        + ChatColor.GRAY + "Координаты: " + ChatColor.WHITE + b.getCenterX() + ", " + b.getCenterY() + ", " + b.getCenterZ()
                        + ChatColor.GRAY + " | Нужнее всего: " + ChatColor.AQUA + topNeed);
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
                    player.sendMessage(ChatColor.YELLOW + "Заметки прораба очищены.");
                    openZoneManager(player, p);
                    return;
                }
                startChatPrompt(player, p, "NOTE", ChatColor.GREEN + "Напишите заметку прораба в чат (или 'отмена'):");
            }
            case "MGR_CLEAR_NOTES" -> {
                if (p == null || !p.canManage(player)) return;
                p.getForemanNotes().clear();
                plugin.getProjectManager().saveAll();
                player.sendMessage(ChatColor.YELLOW + "Все заметки прораба очищены.");
                openZoneManager(player, p);
            }
            case "MGR_ADD_HAND" -> {
                if (p == null || !p.canManage(player)) return;
                pendingChatEdits.put(player.getUniqueId(), new PendingEdit(p.getId(), "ADD_HAND", System.currentTimeMillis() + 60_000L));
                player.closeInventory();
                player.sendMessage(plugin.getChatPrefix() + ChatColor.GOLD + "Напишите «добавить» (или «добавить <кол-во>»), чтобы добавить предмет из руки.");
                sendBobInHintOnce(player);
            }
            case "MGR_BOARD_MOVE" -> {
                if (p == null || !p.canManage(player)) return;
                plugin.getBulletinBoardService().moveBoardToPlayer(p, player);
                player.sendMessage(plugin.getChatPrefix() + ChatColor.GREEN + "Доска записок проекта «" + p.getDisplayName() + "» перенесена на вашу позицию!");
                player.closeInventory();
            }
            case "MGR_NPC_SPAWN" -> {
                if (p == null || !p.canManage(player)) return;
                plugin.getFancyNpcService().spawnOrUpdateNpc(p);
                player.sendMessage(ChatColor.GREEN + "NPC-прораб для зоны «" + p.getDisplayName() + "» создан/обновлён!");
                player.closeInventory();
            }
            case "MGR_EDIT_DESC" -> {
                if (p == null || !p.canManage(player)) return;
                pendingChatEdits.put(player.getUniqueId(), new PendingEdit(p.getId(), "DESC", System.currentTimeMillis() + 60_000L));
                player.closeInventory();
                player.sendMessage(plugin.getChatPrefix() + ChatColor.AQUA + "Введите новое описание проекта '" + p.getId() + "' в чат (или 'отмена'):");
            }
            case "MGR_EDIT_PURPOSE" -> {
                if (p == null || !p.canManage(player)) return;
                pendingChatEdits.put(player.getUniqueId(), new PendingEdit(p.getId(), "PURPOSE", System.currentTimeMillis() + 60_000L));
                player.closeInventory();
                player.sendMessage(plugin.getChatPrefix() + ChatColor.YELLOW + "Введите новое назначение объекта '" + p.getId() + "' в чат (или 'отмена'):");
            }
            case "HINT_CREATE" -> {
                player.closeInventory();
                player.sendMessage(plugin.getChatPrefix() + ChatColor.GREEN + "Выделите территорию (/bob pos1 и /bob pos2 или топором) и введите: /bob create <id> <Название>");
            }
            case "HINT_MOVE" -> {
                player.closeInventory();
                player.sendMessage(plugin.getChatPrefix() + ChatColor.LIGHT_PURPLE + "Сдвиг зоны и схемы: /bob move " + target + " <dx> <dy> <dz>");
            }
            case "HINT_LITEMATICA_UPLOAD" -> {
                if (p == null) return;
                player.closeInventory();
                player.sendMessage(ChatColor.LIGHT_PURPLE + "Откройте чат и нажмите кнопку «Загрузить лайтматику» (или /bob schematic bind " + p.getId() + " <файл>)");
            }
            case "MGR_RESIZE" -> {
                if (p == null || !p.canManage(player)) return;
                BoundingBox3D box = plugin.getWorldEditHook().getSelection(player);
                if (box == null) { player.sendMessage(ChatColor.RED + "Сначала выделите новую территорию."); return; }
                p.setBuildRegion(box);
                plugin.getProjectManager().saveAll();
                plugin.getProjectManager().scanProject(p);
                plugin.getBorderDisplayService().spawnBordersForProject(p);
                plugin.getWebMapService().refreshAllMaps();
                player.sendMessage(ChatColor.GREEN + "Границы зоны обновлены!");
                openZoneManager(player, p);
            }
            case "MGR_STORAGE" -> {
                if (p == null || !p.canManage(player)) return;
                BoundingBox3D box = plugin.getWorldEditHook().getSelection(player);
                if (box == null) { player.sendMessage(ChatColor.RED + "Сначала выделите территорию склада."); return; }
                p.setStorageRegion(box);
                plugin.getProjectManager().saveAll();
                plugin.getProjectManager().scanProject(p);
                plugin.getBorderDisplayService().spawnBordersForProject(p);
                player.sendMessage(ChatColor.GREEN + "Зона склада обновлена!");
                openZoneManager(player, p);
            }
            case "MGR_HOLOGRAM" -> {
                if (p == null || !p.canManage(player)) return;
                plugin.getHologramService().spawnOrMoveHologram(p, player.getLocation().add(0, 2.2, 0));
                player.sendMessage(ChatColor.GREEN + "3D-голограмма проекта перемещена к вам.");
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
                player.sendMessage(ChatColor.GREEN + "Проект завершён!");
                openMainMenu(player);
            }
            case "MGR_DELETE_ASK" -> { if (p != null && p.canManage(player)) openDeleteConfirm(player, p); }
            case "MGR_DELETE_CONFIRM" -> {
                if (p == null || !p.canManage(player)) return;
                plugin.getProjectManager().deleteProject(p.getId());
                player.sendMessage(ChatColor.YELLOW + "Зона удалена.");
                openMainMenu(player);
            }
            case "SYNC_COREPROTECT" -> {
                if (p == null || !p.canManage(player)) return;
                player.sendMessage(ChatColor.AQUA + "[CoreProtect] Синхронизация статистики...");
                plugin.getCoreProtectHook().syncProjectStatsAsync(p, count -> {
                    player.sendMessage(count < 0 ? ChatColor.RED + "[CoreProtect] API недоступен."
                            : ChatColor.GREEN + "[CoreProtect] Обновлено! Строителей: " + count);
                    if (player.isOnline()) openTop30Builders(player, p);
                });
            }
            case "SHOW_OUTLINE" -> {
                if (p != null) {
                    boolean nowOn = plugin.getParticleCuboidService().toggle(player, p.getId());
                    player.sendMessage(plugin.getChatPrefix() + ChatColor.AQUA + "3D-параллелепипед для '" + p.getDisplayName() + "' "
                            + (nowOn ? ChatColor.GREEN + "включён." : ChatColor.YELLOW + "выключен."));
                    openProjectDetails(player, p, page);
                }
            }
            case "SYNC_LITEMATICA" -> {
                if (p != null && p.getLitematic() != null) {
                    plugin.getLitematicaSyncService().syncProjectToPlayer(player, p);
                    player.sendMessage(plugin.getChatPrefix() + ChatColor.LIGHT_PURPLE + "Схема Litematica отправлена на ваш клиент.");
                } else if (p != null) {
                    player.sendMessage(plugin.getChatPrefix() + ChatColor.YELLOW + "Схема ещё не привязана. Откройте чат → «Загрузить лайтматику» или /bob schematic bind " + p.getId() + " <файл>");
                }
            }
            case "TOGGLE_BOSSBAR" -> {
                boolean shown = plugin.getQuestManager().toggleBossBar(player);
                player.sendMessage(ChatColor.GOLD + "[Квест] Верхняя полоса прогресса " + (shown ? "включена." : "скрыта."));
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
            player.sendMessage(plugin.getChatPrefix() + ChatColor.GRAY + "Отменено.");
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
                    player.sendMessage(ChatColor.GREEN + "Название обновлено: " + ChatColor.WHITE + msg);
                }
                case "DESC" -> {
                    proj.setDescription(msg);
                    player.sendMessage(ChatColor.GREEN + "Описание обновлено: " + ChatColor.WHITE + msg);
                }
                case "TOWN" -> {
                    proj.setLinkedSettlement(msg);
                    plugin.getWebMapService().refreshAllMaps();
                    player.sendMessage(ChatColor.GREEN + "Привязано к: " + ChatColor.WHITE + msg);
                }
                case "FUND" -> {
                    if (msg.matches("^[0-9.]+$")) Bukkit.dispatchCommand(player, "bob fund " + proj.getId() + " " + msg); else player.sendMessage(ChatColor.RED + "Введите только число.");
                }
                case "TEAM_ADD" -> {
                    proj.getTeamRoles().put(msg.toLowerCase(Locale.ROOT), ProjectRole.BUILDER);
                    player.sendMessage(ChatColor.GREEN + "Игрок " + msg + " добавлен в бригаду (роль: Строитель).");
                }
                case "SUPPLY_NEW" -> {
                    String[] parts = msg.split("\\s+");
                    if (parts.length >= 1) {
                        try {
                            int qty = Integer.parseInt(parts[0]);
                            double rew = parts.length >= 2 ? Double.parseDouble(parts[1]) : 0.0;
                            if (qty < 1 || qty > 1_000_000 || !Double.isFinite(rew) || rew < 0 || rew > 1_000_000_000.0) {
                                player.sendMessage(ChatColor.RED + "Некорректные числа: введите <кол-во> <награда>.");
                                return;
                            }
                            String key = plugin.getCustomItemService().identify(player.getInventory().getItemInMainHand());
                            if (key != null) plugin.getSupplyExchangeService().createOrder(proj, player, key, qty, rew);
                        } catch (NumberFormatException e) {
                            player.sendMessage(ChatColor.RED + "Введите корректные числа: <кол-во> <награда>.");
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
                    if (msg.matches("^[-0-9 ]+$")) Bukkit.dispatchCommand(player, "bob move " + proj.getId() + " " + msg); else player.sendMessage(ChatColor.RED + "Введите 3 целых числа: <dx> <dy> <dz>.");
                }
                case "PURPOSE" -> {
                    proj.setPurpose(msg);
                    player.sendMessage(ChatColor.GREEN + "Назначение обновлено!");
                }
                case "NOTE" -> {
                    proj.addForemanNote(msg);
                    player.sendMessage(ChatColor.GREEN + "Заметка прораба добавлена!");
                }
                case "ADD_HAND" -> {
                    ItemStack hand = player.getInventory().getItemInMainHand();
                    String key = plugin.getCustomItemService().identify(hand);
                    if (key == null) {
                        player.sendMessage(ChatColor.RED + "Возьмите предмет в основную руку!");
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
                            player.sendMessage(ChatColor.YELLOW + "Напишите «добавить» или «добавить <кол-во>»!");
                            return;
                        }
                    }
                    proj.setRequirement(key, Math.max(1, qty), hand);
                    plugin.getProjectManager().scanProject(proj);
                    player.sendMessage(ChatColor.GREEN + "Добавлено требование из руки: " + key + " x" + qty);
                }
                case "ANNOUNCE" -> {
                    String line = plugin.getChatPrefix() + ChatColor.GOLD + "[" + proj.getDisplayName() + "] "
                            + ChatColor.WHITE + player.getName() + ": " + ChatColor.YELLOW + msg;
                    for (Player online : Bukkit.getOnlinePlayers()) {
                        if (proj.isMember(online) || proj.getSubscribers().contains(online.getUniqueId())) {
                            online.sendMessage(line);
                            online.playSound(online.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.2f);
                        }
                    }
                }
                case "TRANSFER_OWNER" -> {
                    if (!proj.canRadicalManage(player)) {
                        player.sendMessage(ChatColor.RED + "Передать проект может только Главный строитель или администратор.");
                        return;
                    }
                    Player target = Bukkit.getPlayerExact(msg);
                    if (target == null) {
                        player.sendMessage(ChatColor.RED + "Игрок '" + msg + "' должен быть онлайн на сервере.");
                        return;
                    }
                    if (proj.getOwnerUuid() != null && proj.getOwnerUuid().equals(target.getUniqueId())) {
                        player.sendMessage(ChatColor.YELLOW + "Игрок " + target.getName() + " уже является Главным строителем этого проекта.");
                        return;
                    }
                    openTransferConfirm(player, proj, target.getName());
                    return;
                }
                case "SET_COORDS" -> {
                    if (msg.matches("^[-0-9 ]+$")) Bukkit.dispatchCommand(player, "bob setcoords " + proj.getId() + " " + msg); else player.sendMessage(ChatColor.RED + "Введите 6 целых чисел: <x1 y1 z1 x2 y2 z2>.");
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
