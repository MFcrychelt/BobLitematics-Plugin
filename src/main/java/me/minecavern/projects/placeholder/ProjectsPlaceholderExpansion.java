package me.minecavern.projects.placeholder;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.model.BuildProject;
import me.minecavern.projects.model.BuilderStat;
import me.minecavern.projects.model.ProjectRole;
import me.minecavern.projects.model.ProjectState;
import me.minecavern.projects.model.SeasonLeagueEntry;
import me.minecavern.projects.model.ServerQuest;
import org.bukkit.ChatColor;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Полный набор плейсхолдеров Bob Litematics для чата (FlectonePulse, Chatty, TAB),
 * голограмм, скорбордов и кастомных UI.
 *
 * Зарегистрированы оба идентификатора: %bob_<ключ>% и %mcprojects_<ключ>%.
 *
 * === Префиксы для чата и TAB (возвращают "" если нет проекта/роли) ===
 *  %bob_chat_prefix%              — готовый префикс: роль + текущий проект (настраивается в config.yml)
 *  %bob_chat_prefix_compact%      — компактный префикс: значок роли + текущий проект
 *  %bob_role_prefix%              — префикс роли в текущем/главном проекте (напр. [Гл.Строитель])
 *  %bob_role_short%               — короткий значок роли (★ / ◈ / / / )
 *  %bob_project_prefix%           — тег текущего проекта (напр. [Спавн])
 *  %bob_league_prefix%            — значок тира сезонной лиги (пусто при 0 очков)
 *
 * === Роли игрока ===
 *  %bob_role%                     — цветное название роли в текущем проекте (или "Нет")
 *  %bob_role_plain%               — название роли без цветовых кодов
 *  %bob_role_raw%                 — enum-код роли (OWNER/ASSISTANT/FOREMAN/SUPPLIER/BUILDER/NONE)
 *  %bob_highest_role%             — наивысшая роль среди всех активных проектов игрока
 *  %bob_highest_role_prefix%      — префикс наивысшей роли
 *  %bob_highest_role_short%       — короткий значок наивысшей роли
 *  %bob_highest_role_raw%         — enum-код наивысшей роли
 *  %bob_is_owner%                 — true/false (является ли владельцем хотя бы 1 активного проекта)
 *  %bob_is_member%                — true/false (участвует ли хотя бы в 1 активном проекте)
 *
 * === Текущий проект и список проектов игрока ===
 *  %bob_current_project%          — название текущего проекта (зона, в которой стоит, иначе главный проект)
 *  %bob_current_project_id%       — ID текущего проекта (или "")
 *  %bob_current_project_percent%  — % готовности текущего проекта
 *  %bob_current_project_bar%      — полоса прогресса текущего проекта
 *  %bob_current_project_role%     — роль игрока в текущем проекте
 *  %bob_current_project_members%  — число принятых участников текущего проекта
 *  %bob_zone_project%             — название проекта, в зоне которого игрок стоит прямо сейчас (или "")
 *  %bob_zone_percent%             — % проекта, в зоне которого игрок стоит прямо сейчас (или "")
 *  %bob_projects%                 — список всех активных проектов игрока через запятую
 *  %bob_projects_owned%           — список активных проектов, где игрок Главный строитель
 *  %bob_projects_count%           — количество активных проектов игрока
 *  %bob_projects_owned_count%     — количество активных проектов, созданных игроком
 *  %bob_projects_completed_count% — количество завершённых проектов, где участвовал игрок
 *
 * === Личный вклад, квесты, призы и лига ===
 *  %bob_total_blocks%             — суммарно поставлено блоков (net) по всем проектам
 *  %bob_total_funded%             — суммарно внесено в фонды проектов
 *  %bob_quest_points%             — суммарные очки квестов строителей
 *  %bob_pending_prizes%           — количество невыданных призов в /bob claim
 *  %bob_claimed_materials%        — сколько позиций материалов игрок сейчас добывает
 *  %bob_league_score% / %bob_league_tier% / %bob_league_tier_plain% / %bob_league_rank%
 *  %bob_league_top_<1-30>_name|score|tier%
 *  %bob_qtop_<owner>_<1-30>_name|points|materials|progress%
 *
 * === Общие и по конкретному проекту ===
 *  %bob_active_count%, %bob_total_count%, %bob_completed_count%
 *  %bob_quest_active%, %bob_quest_progress%, %bob_quest_goal%
 *  %bob_project_<id>_name|state|owner|town|percent|built|bar|containers|reward|members|access%
 *  %bob_project_<id>_top_<1-30>_name|placed|net|share%
 *  %bob_project_<id>_player_placed|net|rank|role|role_prefix|role_raw|is_member%
 *  %bob_project_<id>_mat_<1-45>_name|storage|placed|required|remaining|percent%
 */
public class ProjectsPlaceholderExpansion extends PlaceholderExpansion {
    private final MineCavernProjectsPlugin plugin;
    private final String identifier;

    public ProjectsPlaceholderExpansion(MineCavernProjectsPlugin plugin) {
        this(plugin, "bob");
    }

    public ProjectsPlaceholderExpansion(MineCavernProjectsPlugin plugin, String identifier) {
        this.plugin = plugin;
        this.identifier = identifier;
    }

    @Override public @NotNull String getIdentifier() { return identifier; }
    @Override public @NotNull String getAuthor() { return "Bob Litematics"; }
    @Override public @NotNull String getVersion() { return "18.0.0"; }
    @Override public boolean persist() { return true; }

    @Override
    public @Nullable String onRequest(OfflinePlayer player, @NotNull String params) {
        try {
            return resolvePlaceholder(player, params);
        } catch (Exception e) {
            return "";
        }
    }

    private @Nullable String resolvePlaceholder(OfflinePlayer player, @NotNull String params) {
        String low = params.toLowerCase(Locale.ROOT);

        // === 1. Глобальные счётчики ===
        if (low.equals("active_count")) {
            return String.valueOf(plugin.getProjectManager().getProjects().stream()
                    .filter(p -> p.getState() == ProjectState.ACTIVE).count());
        }
        if (low.equals("completed_count")) {
            return String.valueOf(plugin.getProjectManager().getProjects().stream()
                    .filter(p -> p.getState() == ProjectState.COMPLETED).count());
        }
        if (low.equals("total_count")) {
            return String.valueOf(plugin.getProjectManager().getProjects().size());
        }
        if (low.equals("quest_active")) {
            ServerQuest q = plugin.getQuestManager().getActiveQuest();
            return q != null ? q.getName() : "Нет";
        }
        if (low.equals("quest_progress")) {
            ServerQuest q = plugin.getQuestManager().getActiveQuest();
            return q != null ? String.valueOf(q.getCurrentProgress()) : "0";
        }
        if (low.equals("quest_goal")) {
            ServerQuest q = plugin.getQuestManager().getActiveQuest();
            return q != null ? String.valueOf(q.getGoal()) : "0";
        }

        // === 2. Персональные плейсхолдеры игрока (префиксы чата, роли, текущие проекты, статистика) ===
        String personal = handlePlayerPlaceholders(player, low);
        if (personal != null) return personal;

        // === 3. Сезонная лига ===
        if (low.startsWith("league_")) {
            String rest = low.substring(7);
            if (rest.startsWith("top_")) {
                String[] p = rest.split("_");
                if (p.length == 3) {
                    try {
                        int rank = Integer.parseInt(p[1]);
                        var list = plugin.getSeasonLeagueService().getTop(30);
                        if (rank < 1 || rank > list.size()) return "—";
                        var e = list.get(rank - 1);
                        return switch (p[2]) {
                            case "name" -> e.getPlayerName();
                            case "score" -> String.valueOf(e.getTotalScore());
                            case "tier" -> e.getTierName();
                            case "tierplain" -> ChatColor.stripColor(e.getTierName());
                            default -> "";
                        };
                    } catch (Exception ignored) { return ""; }
                }
            }
            if (player != null && player.getName() != null) {
                SeasonLeagueEntry e = plugin.getSeasonLeagueService().getEntry(player.getName());
                switch (rest) {
                    case "player_score", "score" -> { return e != null ? String.valueOf(e.getTotalScore()) : "0"; }
                    case "player_tier", "tier" -> { return e != null ? e.getTierName() : "§cБронза"; }
                    case "player_tier_plain", "tier_plain" -> {
                        return ChatColor.stripColor(e != null ? e.getTierName() : "Бронза");
                    }
                    case "player_rank", "rank" -> {
                        int r = plugin.getSeasonLeagueService().getRank(player.getName());
                        return r > 0 ? ("#" + r) : "—";
                    }
                    case "prefix" -> {
                        if (e == null || e.getTotalScore() <= 0) return "";
                        String fmt = plugin.getConfig().getString("placeholders.league-prefix-format", "&8[{tier}&8] ");
                        return color(fmt.replace("{tier}", e.getTierName()));
                    }
                    default -> {}
                }
            }
        }

        // === 4. Топ квестов по Главному строителю ===
        if (low.startsWith("qtop_")) {
            String[] parts = params.substring(5).split("_");
            if (parts.length == 3) {
                try {
                    String owner = parts[0];
                    int rank = Integer.parseInt(parts[1]);
                    var list = plugin.getBuilderQuestService().getOwnerLeaderboard(owner, 30);
                    if (rank < 1 || rank > list.size()) return "—";
                    var entry = list.get(rank - 1);
                    return switch (parts[2].toLowerCase(Locale.ROOT)) {
                        case "name" -> entry.getPlayerName();
                        case "points" -> String.valueOf(entry.getTotalPoints());
                        case "materials" -> String.valueOf(entry.getMaterialPoints());
                        case "progress" -> String.valueOf(entry.getProgressPoints());
                        default -> "";
                    };
                } catch (NumberFormatException ignored) { return ""; }
            }
        }

        // === 5. Плейсхолдеры конкретного проекта: project_<id>_... ===
        if (low.startsWith("project_")) {
            String rest = params.substring("project_".length());
            BuildProject matched = null;
            String tail = null;
            for (BuildProject p : plugin.getProjectManager().getProjects()) {
                String prefix = p.getId() + "_";
                if (rest.toLowerCase(Locale.ROOT).startsWith(prefix)) {
                    matched = p;
                    tail = rest.substring(prefix.length()).toLowerCase(Locale.ROOT);
                    break;
                }
            }
            if (matched == null || tail == null) return "";

            if (tail.startsWith("mat_")) {
                String[] parts = tail.split("_");
                if (parts.length == 3) {
                    try {
                        int idx = Integer.parseInt(parts[1]) - 1;
                        var list = matched.getProgressCache().values().stream().toList();
                        if (idx < 0 || idx >= list.size()) return "";
                        var mp = list.get(idx);
                        return switch (parts[2]) {
                            case "name" -> plugin.getCustomItemService().prettyName(mp.getItemKey());
                            case "storage" -> String.valueOf(mp.getInStorage());
                            case "placed" -> String.valueOf(mp.getPlacedInZone());
                            case "required" -> String.valueOf(mp.getRequired());
                            case "remaining" -> String.valueOf(mp.getRemainingToGather());
                            case "percent" -> String.format(Locale.US, "%.1f", mp.getPercent());
                            default -> "";
                        };
                    } catch (NumberFormatException ignored) {
                        return "";
                    }
                }
            }

            if (tail.startsWith("top_")) {
                String[] parts = tail.split("_");
                if (parts.length == 3) {
                    try {
                        int rank = Integer.parseInt(parts[1]);
                        List<BuilderStat> top = matched.getTopBuilders(30);
                        if (rank < 1 || rank > top.size()) return "—";
                        BuilderStat bs = top.get(rank - 1);
                        int total = Math.max(1, matched.getTotalNetPlacedByBuilders());
                        return switch (parts[2]) {
                            case "name" -> bs.getPlayerName();
                            case "placed" -> String.valueOf(bs.getPlaced());
                            case "net" -> String.valueOf(bs.getNetPlaced());
                            case "share" -> String.format(Locale.US, "%.1f%%", (bs.getNetPlaced() * 100.0) / total);
                            default -> "";
                        };
                    } catch (NumberFormatException ignored) {
                        return "";
                    }
                }
            }

            if (tail.startsWith("player_") && player != null && player.getName() != null) {
                BuilderStat bs = matched.getBuilderStats().get(player.getName().toLowerCase(Locale.ROOT));
                ProjectRole role = matched.getRole(player.getUniqueId(), player.getName());
                return switch (tail) {
                    case "player_placed" -> bs != null ? String.valueOf(bs.getPlaced()) : "0";
                    case "player_net" -> bs != null ? String.valueOf(bs.getNetPlaced()) : "0";
                    case "player_rank" -> {
                        int r = matched.getBuilderRank(player.getName());
                        yield r > 0 ? ("#" + r) : "—";
                    }
                    case "player_role" -> role != null ? role.getDisplay() : noRoleText();
                    case "player_role_plain" -> role != null ? ChatColor.stripColor(role.getDisplay()) : noRoleText();
                    case "player_role_prefix" -> getRolePrefix(role);
                    case "player_role_short" -> getRoleShort(role);
                    case "player_role_raw" -> role != null ? role.name() : "NONE";
                    case "player_is_member" -> String.valueOf(role != null);
                    default -> "";
                };
            }

            return switch (tail) {
                case "name" -> matched.getDisplayName();
                case "purpose" -> matched.getPurpose();
                case "description" -> matched.getDescription();
                case "state" -> matched.getState().name();
                case "owner" -> matched.getOwnerName();
                case "town" -> matched.getLinkedSettlement() != null ? matched.getLinkedSettlement() : "Общий";
                case "percent" -> String.format(Locale.US, "%.1f", matched.getOverallPercent());
                case "built" -> String.format(Locale.US, "%.1f", matched.getBuiltPercent());
                case "bar" -> buildProgressBar(matched.getOverallPercent());
                case "containers" -> String.valueOf(matched.getContainerCount());
                case "reward" -> String.valueOf((int) matched.getRewardPool());
                case "members" -> String.valueOf(matched.getAcceptedMemberCount());
                case "access" -> matched.isClosed() ? "Закрытый" : "Открытый";
                case "guild" -> matched.getLinkedSettlement() != null ? me.minecavern.projects.service.TownGuildHook.stripProviderPrefix(matched.getLinkedSettlement()) : "Общий";
                case "guild_only" -> String.valueOf(matched.isGuildOnly());
                default -> "";
            };
        }

        return null;
    }

    private @Nullable String handlePlayerPlaceholders(OfflinePlayer player, String low) {
        if (player == null) {
            return switch (low) {
                case "chat_prefix", "chat_prefix_compact", "role_prefix", "role_short",
                     "highest_role_prefix", "highest_role_short", "project_prefix",
                     "current_project_id", "zone_project", "zone_percent" -> "";
                case "role", "role_plain", "highest_role", "current_project_role" -> noRoleText();
                case "role_raw", "highest_role_raw" -> "NONE";
                case "current_project", "projects", "projects_owned" -> noProjectText();
                case "is_owner", "is_member" -> "false";
                case "current_project_percent", "current_project_members",
                     "projects_count", "projects_owned_count", "projects_completed_count",
                     "total_blocks", "total_funded", "quest_points", "pending_prizes",
                     "claimed_materials" -> "0";
                case "current_project_bar" -> buildProgressBar(0.0);
                default -> null;
            };
        }

        UUID uuid = player.getUniqueId();
        String name = player.getName();

        return switch (low) {
            // === Готовые префиксы для чата и TAB ===
            case "chat_prefix" -> {
                BuildProject cur = resolveCurrentProject(player);
                ProjectRole role = cur != null ? cur.getRole(uuid, name) : resolveHighestRole(uuid, name);
                if (role == null && cur == null) yield "";
                String rPref = getRolePrefix(role);
                String pName = cur != null ? cur.getDisplayName() : "";
                if (cur == null) yield rPref.isEmpty() ? "" : (rPref + " ");
                String fmt = plugin.getConfig().getString("placeholders.chat-prefix-format", "{role_prefix} &8[&f{project}&8] ");
                String out = fmt.replace("{role_prefix}", rPref)
                        .replace("{role_short}", getRoleShort(role))
                        .replace("{project}", pName)
                        .replace("{project_id}", cur.getId());
                yield color(out).replace("  ", " ").trim() + (out.endsWith(" ") ? " " : "");
            }
            case "chat_prefix_compact" -> {
                BuildProject cur = resolveCurrentProject(player);
                ProjectRole role = cur != null ? cur.getRole(uuid, name) : resolveHighestRole(uuid, name);
                if (role == null && cur == null) yield "";
                String rShort = getRoleShort(role);
                String pName = cur != null ? cur.getDisplayName() : "";
                if (cur == null) yield rShort.isEmpty() ? "" : (rShort + " ");
                String fmt = plugin.getConfig().getString("placeholders.chat-prefix-compact-format", "{role_short} &7{project} ");
                String out = fmt.replace("{role_short}", rShort)
                        .replace("{role_prefix}", getRolePrefix(role))
                        .replace("{project}", pName)
                        .replace("{project_id}", cur.getId());
                yield color(out).replace("  ", " ").trim() + (out.endsWith(" ") ? " " : "");
            }
            case "role_prefix" -> {
                ProjectRole role = resolveCurrentOrHighestRole(player);
                yield getRolePrefix(role);
            }
            case "role_short" -> {
                ProjectRole role = resolveCurrentOrHighestRole(player);
                yield getRoleShort(role);
            }
            case "project_prefix" -> {
                BuildProject cur = resolveCurrentProject(player);
                if (cur == null) yield "";
                String fmt = plugin.getConfig().getString("placeholders.project-prefix-format", "&8[&a{project}&8]");
                yield color(fmt.replace("{project}", cur.getDisplayName()).replace("{project_id}", cur.getId()));
            }

            // === Роли ===
            case "role" -> {
                ProjectRole role = resolveCurrentOrHighestRole(player);
                yield role != null ? role.getDisplay() : noRoleText();
            }
            case "role_plain" -> {
                ProjectRole role = resolveCurrentOrHighestRole(player);
                yield role != null ? ChatColor.stripColor(role.getDisplay()) : noRoleText();
            }
            case "role_raw" -> {
                ProjectRole role = resolveCurrentOrHighestRole(player);
                yield role != null ? role.name() : "NONE";
            }
            case "highest_role" -> {
                ProjectRole role = resolveHighestRole(uuid, name);
                yield role != null ? role.getDisplay() : noRoleText();
            }
            case "highest_role_prefix" -> getRolePrefix(resolveHighestRole(uuid, name));
            case "highest_role_short" -> getRoleShort(resolveHighestRole(uuid, name));
            case "highest_role_raw" -> {
                ProjectRole role = resolveHighestRole(uuid, name);
                yield role != null ? role.name() : "NONE";
            }
            case "is_owner" -> String.valueOf(resolveHighestRole(uuid, name) == ProjectRole.OWNER);
            case "is_member" -> String.valueOf(resolveHighestRole(uuid, name) != null);

            // === Текущий проект и зона ===
            case "current_project" -> {
                BuildProject cur = resolveCurrentProject(player);
                yield cur != null ? cur.getDisplayName() : noProjectText();
            }
            case "current_project_id" -> {
                BuildProject cur = resolveCurrentProject(player);
                yield cur != null ? cur.getId() : "";
            }
            case "current_project_percent" -> {
                BuildProject cur = resolveCurrentProject(player);
                yield cur != null ? String.format(Locale.US, "%.1f", cur.getOverallPercent()) : "0.0";
            }
            case "current_project_bar" -> {
                BuildProject cur = resolveCurrentProject(player);
                yield buildProgressBar(cur != null ? cur.getOverallPercent() : 0.0);
            }
            case "current_project_role" -> {
                BuildProject cur = resolveCurrentProject(player);
                ProjectRole r = cur != null ? cur.getRole(uuid, name) : null;
                yield r != null ? r.getDisplay() : noRoleText();
            }
            case "current_project_members" -> {
                BuildProject cur = resolveCurrentProject(player);
                yield cur != null ? String.valueOf(cur.getAcceptedMemberCount()) : "0";
            }
            case "zone_project" -> {
                BuildProject z = resolveZoneProject(player);
                yield z != null ? z.getDisplayName() : "";
            }
            case "zone_percent" -> {
                BuildProject z = resolveZoneProject(player);
                yield z != null ? String.format(Locale.US, "%.1f", z.getOverallPercent()) : "";
            }

            // === Списки и счётчики проектов игрока ===
            case "projects" -> {
                List<String> names = new ArrayList<>();
                for (BuildProject p : plugin.getProjectManager().getProjects()) {
                    if (p.getState() == ProjectState.ACTIVE && p.isMember(uuid, name)) {
                        names.add(p.getDisplayName());
                    }
                }
                yield names.isEmpty() ? noProjectText() : String.join(listSeparator(), names);
            }
            case "projects_owned" -> {
                List<String> names = new ArrayList<>();
                for (BuildProject p : plugin.getProjectManager().getProjects()) {
                    if (p.getState() == ProjectState.ACTIVE && p.getRole(uuid, name) == ProjectRole.OWNER) {
                        names.add(p.getDisplayName());
                    }
                }
                yield names.isEmpty() ? noProjectText() : String.join(listSeparator(), names);
            }
            case "projects_count" -> {
                int count = 0;
                for (BuildProject p : plugin.getProjectManager().getProjects()) {
                    if (p.getState() == ProjectState.ACTIVE && p.isMember(uuid, name)) count++;
                }
                yield String.valueOf(count);
            }
            case "projects_owned_count" -> {
                int count = 0;
                for (BuildProject p : plugin.getProjectManager().getProjects()) {
                    if (p.getState() == ProjectState.ACTIVE && p.getRole(uuid, name) == ProjectRole.OWNER) count++;
                }
                yield String.valueOf(count);
            }
            case "projects_completed_count" -> {
                int count = 0;
                for (BuildProject p : plugin.getProjectManager().getProjects()) {
                    if (p.getState() == ProjectState.COMPLETED && p.isMember(uuid, name)) count++;
                }
                yield String.valueOf(count);
            }

            // === Личный вклад, квесты, призы и добыча ===
            case "total_blocks" -> {
                if (name == null) yield "0";
                String key = name.toLowerCase(Locale.ROOT);
                long sum = 0;
                for (BuildProject p : plugin.getProjectManager().getProjects()) {
                    BuilderStat bs = p.getBuilderStats().get(key);
                    if (bs != null) sum += Math.max(0, bs.getNetPlaced());
                }
                yield String.valueOf(sum);
            }
            case "total_funded" -> {
                double sum = 0.0;
                for (BuildProject p : plugin.getProjectManager().getProjects()) {
                    Double val = p.getEscrowContributors().get(uuid);
                    if (val != null) sum += val;
                }
                yield String.valueOf((long) Math.round(sum));
            }
            case "quest_points" -> String.valueOf(plugin.getBuilderQuestService().getTotalQuestPointsForPlayer(name));
            case "impact_diamonds" -> {
                var prof = plugin.getPlayerProfileService().getOrCreate(uuid, name);
                yield String.format(Locale.US, "%.1f", prof.getTotalDiamondImpact());
            }
            case "supplier_level" -> String.valueOf(plugin.getPlayerProfileService().getOrCreate(uuid, name).getSupplierLevel());
            case "mason_level" -> String.valueOf(plugin.getPlayerProfileService().getOrCreate(uuid, name).getMasonLevel());
            case "decorator_level" -> String.valueOf(plugin.getPlayerProfileService().getOrCreate(uuid, name).getDecoratorLevel());
            case "streak" -> String.valueOf(plugin.getSmartBuildService() != null ? plugin.getSmartBuildService().getStreak(uuid) : 0);
            case "radar" -> (plugin.getSmartBuildService() != null && plugin.getSmartBuildService().isRadarEnabled(uuid)) ? "ON" : "OFF";
            case "respect_received" -> String.valueOf(plugin.getSmartBuildService() != null ? plugin.getSmartBuildService().getRespectReceived(uuid) : 0);
            case "guild" -> {
                var g = plugin.getTownGuildHook().getPlayerGuild(uuid, name);
                yield g != null ? g.name() : noProjectText();
            }
            case "guild_provider" -> {
                var g = plugin.getTownGuildHook().getPlayerGuild(uuid, name);
                yield g != null ? g.provider() : "";
            }
            case "guild_is_leader" -> {
                var g = plugin.getTownGuildHook().getPlayerGuild(uuid, name);
                yield String.valueOf(g != null && g.isLeader(uuid));
            }
            case "guild_projects_count" -> {
                var g = plugin.getTownGuildHook().getPlayerGuild(uuid, name);
                if (g == null) yield "0";
                int c = 0;
                for (BuildProject bp : plugin.getProjectManager().getProjects()) {
                    if (bp.getState() == ProjectState.ACTIVE
                            && me.minecavern.projects.service.TownGuildHook.matchesSettlement(g.name(), bp.getLinkedSettlement())) c++;
                }
                yield String.valueOf(c);
            }
            case "pending_prizes" -> String.valueOf(name != null ? plugin.getPrizePoolService().countPendingFor(name) : 0);
            case "claimed_materials" -> {
                if (name == null) yield "0";
                int count = 0;
                for (BuildProject p : plugin.getProjectManager().getProjects()) {
                    if (p.getState() != ProjectState.ACTIVE) continue;
                    for (Set<String> claimers : p.getMaterialClaimers().values()) {
                        for (String c : claimers) {
                            if (c.equalsIgnoreCase(name)) { count++; break; }
                        }
                    }
                }
                yield String.valueOf(count);
            }

            default -> null;
        };
    }

    private BuildProject resolveZoneProject(OfflinePlayer player) {
        if (player == null || !player.isOnline()) return null;
        Player online = player.getPlayer();
        if (online == null) return null;
        List<BuildProject> inZone = plugin.getProjectManager().findProjectsContaining(online.getLocation());
        if (inZone.isEmpty()) return null;
        UUID uuid = player.getUniqueId();
        String name = player.getName();
        for (BuildProject p : inZone) {
            if (p.isMember(uuid, name)) return p;
        }
        return inZone.get(0);
    }

    private BuildProject resolveCurrentProject(OfflinePlayer player) {
        if (player == null) return null;
        UUID uuid = player.getUniqueId();
        String name = player.getName();

        // 1. Если игрок онлайн и стоит в зоне активного проекта — приоритет этой стройке
        BuildProject inZone = resolveZoneProject(player);
        if (inZone != null && inZone.isMember(uuid, name)) {
            return inZone;
        }

        // 2. Иначе — активный проект, где у игрока наивысшая роль (OWNER > ASSISTANT > FOREMAN > SUPPLIER > BUILDER)
        BuildProject best = null;
        int bestWeight = Integer.MAX_VALUE;
        for (BuildProject p : plugin.getProjectManager().getProjects()) {
            if (p.getState() != ProjectState.ACTIVE) continue;
            ProjectRole r = p.getRole(uuid, name);
            if (r != null && r.ordinal() < bestWeight) {
                bestWeight = r.ordinal();
                best = p;
            }
        }
        if (best != null) return best;

        // 3. Если стоит в чужой зоне — возвращаем её
        if (inZone != null) return inZone;

        // 4. Подписка на активный проект
        for (BuildProject p : plugin.getProjectManager().getProjects()) {
            if (p.getState() == ProjectState.ACTIVE && p.getSubscribers().contains(uuid)) {
                return p;
            }
        }
        return null;
    }

    private ProjectRole resolveHighestRole(UUID uuid, String name) {
        ProjectRole best = null;
        for (BuildProject p : plugin.getProjectManager().getProjects()) {
            if (p.getState() != ProjectState.ACTIVE) continue;
            ProjectRole r = p.getRole(uuid, name);
            if (r != null && (best == null || r.ordinal() < best.ordinal())) {
                best = r;
            }
        }
        return best;
    }

    private ProjectRole resolveCurrentOrHighestRole(OfflinePlayer player) {
        if (player == null) return null;
        UUID uuid = player.getUniqueId();
        String name = player.getName();
        BuildProject cur = resolveCurrentProject(player);
        if (cur != null) {
            ProjectRole inCur = cur.getRole(uuid, name);
            if (inCur != null) return inCur;
        }
        return resolveHighestRole(uuid, name);
    }

    private String getRolePrefix(ProjectRole role) {
        String key = role != null ? role.name() : "NONE";
        String def = switch (key) {
            case "OWNER" -> "&6[Гл.Строитель]";
            case "ASSISTANT" -> "&d[Пом.Строителя]";
            case "FOREMAN" -> "&b[Прораб]";
            case "SUPPLIER" -> "&e[Снабженец]";
            case "BUILDER" -> "&a[Строитель]";
            default -> "";
        };
        return color(plugin.getConfig().getString("placeholders.role-prefixes." + key, def));
    }

    private String getRoleShort(ProjectRole role) {
        String key = role != null ? role.name() : "NONE";
        String def = switch (key) {
            case "OWNER" -> "&6★";
            case "ASSISTANT" -> "&d◈";
            case "FOREMAN" -> "&b";
            case "SUPPLIER" -> "&e";
            case "BUILDER" -> "&a";
            default -> "";
        };
        return color(plugin.getConfig().getString("placeholders.role-short." + key, def));
    }

    private String noProjectText() {
        return color(plugin.getConfig().getString("placeholders.no-project-text", "Нет"));
    }

    private String noRoleText() {
        return color(plugin.getConfig().getString("placeholders.no-role-text", "Нет"));
    }

    private String listSeparator() {
        return color(plugin.getConfig().getString("placeholders.list-separator", ", "));
    }

    private String color(String s) {
        return s == null ? "" : ChatColor.translateAlternateColorCodes('&', s);
    }

    private String buildProgressBar(double percent) {
        int filled = (int) Math.round(Math.max(0, Math.min(100, percent)) / 10.0);
        return "§a" + "█".repeat(filled) + "§7" + "░".repeat(10 - filled);
    }
}
