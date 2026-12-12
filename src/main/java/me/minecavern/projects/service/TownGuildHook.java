package me.minecavern.projects.service;

import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.model.BuildProject;
import me.minecavern.projects.model.ProjectRole;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.*;

/**
 * Универсальный интеграционный мост для гильдий, кланов, команд и городов:
 * justTeams, SimpleClans, UltimateClans (UClans), BetterTeams, Guilds, Parties,
 * FactionsUUID/SaberFactions, SuperiorSkyblock2, Towny, Lands, HuskTowns, GriefPrevention, PlotSquared.
 *
 * Все вызовы выполняются через безопасную рефлексию (zero hard dependencies).
 */
public class TownGuildHook {
    public record GuildInfo(
            String provider,
            String name,
            UUID leaderUuid,
            Set<UUID> officerUuids,
            Set<UUID> memberUuids,
            Set<String> memberNames
    ) {
        public boolean isLeader(UUID uuid) {
            return uuid != null && leaderUuid != null && leaderUuid.equals(uuid);
        }

        public boolean isOfficer(UUID uuid) {
            return uuid != null && officerUuids != null && officerUuids.contains(uuid);
        }

        public boolean isMember(UUID uuid, String playerName) {
            if (uuid != null && (isLeader(uuid) || isOfficer(uuid) || (memberUuids != null && memberUuids.contains(uuid)))) {
                return true;
            }
            if (playerName != null && memberNames != null) {
                for (String n : memberNames) {
                    if (n.equalsIgnoreCase(playerName)) return true;
                }
            }
            return false;
        }
    }

    private static volatile TownGuildHook instance;
    private record CachedGuild(GuildInfo info, long expiresAt) {}
    private final Map<UUID, CachedGuild> guildLookupCache = new java.util.concurrent.ConcurrentHashMap<>();

    private final MineCavernProjectsPlugin plugin;
    private final boolean hasJustTeams;
    private final boolean hasSimpleClans;
    private final boolean hasUltimateClans;
    private final boolean hasBetterTeams;
    private final boolean hasGuilds;
    private final boolean hasParties;
    private final boolean hasFactions;
    private final boolean hasSuperiorSkyblock;
    private final boolean hasTowny;
    private final boolean hasLands;
    private final boolean hasHuskTowns;
    private final boolean hasGriefPrevention;
    private final boolean hasPlotSquared;

    public TownGuildHook() {
        this(null);
    }

    public TownGuildHook(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
        instance = this;
        var pm = Bukkit.getPluginManager();
        this.hasJustTeams = pm.isPluginEnabled("justTeams") || pm.isPluginEnabled("JustTeams");
        this.hasSimpleClans = pm.isPluginEnabled("SimpleClans");
        this.hasUltimateClans = pm.isPluginEnabled("UltimateClans") || pm.isPluginEnabled("UClans");
        this.hasBetterTeams = pm.isPluginEnabled("BetterTeams");
        this.hasGuilds = pm.isPluginEnabled("Guilds");
        this.hasParties = pm.isPluginEnabled("Parties");
        this.hasFactions = pm.isPluginEnabled("Factions");
        this.hasSuperiorSkyblock = pm.isPluginEnabled("SuperiorSkyblock2");
        this.hasTowny = pm.isPluginEnabled("Towny");
        this.hasLands = pm.isPluginEnabled("Lands");
        this.hasHuskTowns = pm.isPluginEnabled("HuskTowns");
        this.hasGriefPrevention = pm.isPluginEnabled("GriefPrevention");
        this.hasPlotSquared = pm.isPluginEnabled("PlotSquared");
    }

    public static TownGuildHook getInstance() {
        return instance;
    }

    public boolean hasAnyGuildPlugin() {
        if (!isGuildIntegrationEnabled()) return false;
        return hasJustTeams || hasSimpleClans || hasUltimateClans || hasBetterTeams
                || hasGuilds || hasParties || hasFactions || hasSuperiorSkyblock
                || hasTowny || hasLands || hasHuskTowns;
    }

    public boolean isGuildIntegrationEnabled() {
        return plugin == null || plugin.getConfig().getBoolean("guilds.enabled", true);
    }

    public boolean isLeaderAssistantRightsEnabled() {
        return plugin == null || plugin.getConfig().getBoolean("guilds.leader-has-assistant-rights", true);
    }

    public boolean isOfficersCanManageEnabled() {
        return plugin != null && plugin.getConfig().getBoolean("guilds.officers-can-manage", false);
    }

    public boolean isAutoAcceptGuildMembersEnabled() {
        return plugin == null || plugin.getConfig().getBoolean("guilds.auto-accept-guild-members", true);
    }

    public String getActiveProvidersSummary() {
        List<String> list = new ArrayList<>();
        if (hasJustTeams) list.add("justTeams");
        if (hasSimpleClans) list.add("SimpleClans");
        if (hasUltimateClans) list.add("UltimateClans");
        if (hasBetterTeams) list.add("BetterTeams");
        if (hasGuilds) list.add("Guilds");
        if (hasParties) list.add("Parties");
        if (hasFactions) list.add("Factions");
        if (hasSuperiorSkyblock) list.add("SuperiorSkyblock2");
        if (hasTowny) list.add("Towny");
        if (hasLands) list.add("Lands");
        if (hasHuskTowns) list.add("HuskTowns");
        if (hasGriefPrevention) list.add("GriefPrevention");
        if (hasPlotSquared) list.add("PlotSquared");
        return list.isEmpty() ? "Manual" : String.join(", ", list);
    }

    /**
     * Статический помощник для BuildProject.canManage / canApproveSchematic.
     */
    public static boolean isGuildLeaderOf(Player player, String linkedSettlement) {
        TownGuildHook hook = instance;
        if (hook == null || player == null || linkedSettlement == null || linkedSettlement.isBlank()) return false;
        if (!hook.isGuildIntegrationEnabled() || !hook.isLeaderAssistantRightsEnabled()) return false;
        GuildInfo info = hook.getPlayerGuild(player);
        if (info == null || !matchesSettlement(info.name(), linkedSettlement)) return false;
        if (info.isLeader(player.getUniqueId())) return true;
        return hook.isOfficersCanManageEnabled() && info.isOfficer(player.getUniqueId());
    }

    public boolean isPlayerInLinkedGuild(Player player, String linkedSettlement) {
        if (player == null || linkedSettlement == null || linkedSettlement.isBlank()) return false;
        GuildInfo info = getPlayerGuild(player);
        return info != null && matchesSettlement(info.name(), linkedSettlement);
    }

    public static String stripProviderPrefix(String linkedSettlement) {
        if (linkedSettlement == null) return "";
        String clean = ChatColor.stripColor(linkedSettlement).trim();
        int idx = clean.indexOf(':');
        if (idx > 0 && idx < 22) {
            return clean.substring(idx + 1).trim();
        }
        return clean;
    }

    public static boolean matchesSettlement(String guildName, String linkedSettlement) {
        if (guildName == null || linkedSettlement == null) return false;
        String g1 = ChatColor.stripColor(guildName).trim();
        String g2 = stripProviderPrefix(linkedSettlement);
        return !g1.isEmpty() && g1.equalsIgnoreCase(g2);
    }

    public GuildInfo getPlayerGuild(Player player) {
        if (player == null) return null;
        return getPlayerGuild(player.getUniqueId(), player.getName());
    }

    public void onPlayerQuit(UUID uuid) {
        if (uuid != null) guildLookupCache.remove(uuid);
    }

    public GuildInfo getPlayerGuild(UUID uuid, String playerName) {
        if (!isGuildIntegrationEnabled() || uuid == null) return null;
        long now = System.currentTimeMillis();
        CachedGuild cached = guildLookupCache.get(uuid);
        if (cached != null && now < cached.expiresAt()) {
            return cached.info();
        }
        GuildInfo resolved = resolvePlayerGuildUncached(uuid, playerName);
        guildLookupCache.put(uuid, new CachedGuild(resolved, now + 5000L));
        return resolved;
    }

    private GuildInfo resolvePlayerGuildUncached(UUID uuid, String playerName) {
        GuildInfo info;
        if (hasJustTeams && (info = queryJustTeams(uuid)) != null) return info;
        if (hasSimpleClans && (info = querySimpleClans(uuid)) != null) return info;
        if (hasUltimateClans && (info = queryUltimateClans(uuid)) != null) return info;
        if (hasBetterTeams && (info = queryBetterTeams(uuid)) != null) return info;
        if (hasGuilds && (info = queryGuilds(uuid)) != null) return info;
        if (hasParties && (info = queryParties(uuid)) != null) return info;
        if (hasFactions && (info = queryFactions(uuid)) != null) return info;
        if (hasSuperiorSkyblock && (info = querySuperiorSkyblock(uuid)) != null) return info;
        if (hasTowny && (info = queryTownyByPlayer(uuid, playerName)) != null) return info;
        if (hasLands && (info = queryLandsByPlayer(uuid)) != null) return info;
        if (hasHuskTowns && (info = queryHuskTownsByPlayer(uuid)) != null) return info;
        return null;
    }

    public List<Player> getOnlineGuildMembers(String linkedSettlement) {
        List<Player> result = new ArrayList<>();
        if (linkedSettlement == null || linkedSettlement.isBlank()) return result;
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (isPlayerInLinkedGuild(online, linkedSettlement)) {
                result.add(online);
            }
        }
        return result;
    }

    /**
     * Массовое добавление всех участников гильдии в бригаду проекта (Лидер/Офицеры -> FOREMAN, остальные -> BUILDER).
     */
    public int inviteEntireGuildToProject(BuildProject project, Player actor) {
        if (project == null || actor == null) return 0;
        GuildInfo guild = getPlayerGuild(actor);
        if (guild == null) return -1;
        if (project.getLinkedSettlement() == null || project.getLinkedSettlement().isBlank()) {
            project.setLinkedSettlement(guild.provider() + ": " + guild.name());
        }

        int added = 0;
        // 1. Сначала онлайн-участники (с точными UUID и никами)
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (!guild.isMember(online.getUniqueId(), online.getName())) continue;
            if (project.getRole(online) != null) continue;
            ProjectRole role = (guild.isLeader(online.getUniqueId()) || guild.isOfficer(online.getUniqueId()))
                    ? ProjectRole.FOREMAN : ProjectRole.BUILDER;
            project.acceptMember(online.getName(), online.getUniqueId(), role);
            online.sendMessage((plugin != null ? plugin.getChatPrefix() : me.minecavern.projects.util.BobTheme.COPPER + "[Bob Litematics] ")
                    + me.minecavern.projects.util.BobTheme.EMERALD + "Вы автоматически добавлены в проект гильдии «" + project.getDisplayName()
                    + "» (роль: " + role.getDisplay() + me.minecavern.projects.util.BobTheme.EMERALD + ")!");
            added++;
        }
        // 2. Оффлайн-участники по UUID/никам из гильдии
        for (UUID mUuid : guild.memberUuids()) {
            OfflinePlayer op = Bukkit.getOfflinePlayer(mUuid);
            String mName = op.getName();
            if (mName == null || mName.isBlank()) continue;
            if (project.getRole(mUuid, mName) != null) continue;
            ProjectRole role = (guild.isLeader(mUuid) || guild.isOfficer(mUuid))
                    ? ProjectRole.FOREMAN : ProjectRole.BUILDER;
            project.acceptMember(mName, mUuid, role);
            added++;
        }
        for (String mName : guild.memberNames()) {
            if (mName == null || mName.isBlank()) continue;
            if (project.getRole(null, mName) != null) continue;
            project.acceptMember(mName, null, ProjectRole.BUILDER);
            added++;
        }
        if (plugin != null) {
            plugin.getProjectManager().saveAll();
            plugin.getHologramService().updateHologram(project);
            plugin.getWebMapService().refreshAllMaps();
        }
        return added;
    }

    /**
     * Созыв всех онлайн-участников гильдии на стройку проекта со звуком и координатами.
     */
    public int rallyGuildForProject(BuildProject project, Player actor, String customText) {
        if (project == null || project.getLinkedSettlement() == null || project.getLinkedSettlement().isBlank()) return 0;
        String guildTitle = stripProviderPrefix(project.getLinkedSettlement());
        var b = project.getBuildRegion();
        String msg = (plugin != null ? plugin.getChatPrefix() : me.minecavern.projects.util.BobTheme.COPPER + "[Bob Litematics] ")
                + me.minecavern.projects.util.BobTheme.ROSE + "[Гильдия " + guildTitle + "] "
                + me.minecavern.projects.util.BobTheme.COPPER + actor.getName() + me.minecavern.projects.util.BobTheme.SAND + " созывает на стройку «"
                + project.getDisplayName() + "»! "
                + (customText != null && !customText.isBlank() ? me.minecavern.projects.util.BobTheme.IVORY + customText + " " : "")
                + me.minecavern.projects.util.BobTheme.SAGE + "(" + b.getCenterX() + ", " + b.getCenterY() + ", " + b.getCenterZ() + ")";
        int sent = 0;
        for (Player member : getOnlineGuildMembers(project.getLinkedSettlement())) {
            member.sendMessage(msg);
            member.playSound(member.getLocation(), Sound.BLOCK_BELL_USE, 0.9f, 1.15f);
            sent++;
        }
        return sent;
    }

    public String detectSettlementFor(Player player, Location location) {
        // 1. Приоритет гильдии/команде игрока (justTeams, SimpleClans, BetterTeams, UltimateClans, Guilds, Parties...)
        if (player != null) {
            GuildInfo g = getPlayerGuild(player);
            if (g != null) return g.provider() + ": " + g.name();
        }
        // 2. Территориальные приваты/города по локации
        if (location != null) {
            if (hasTowny) {
                String t = detectTowny(location);
                if (t != null) return "Towny: " + t;
            }
            if (hasLands) {
                String l = detectLands(location);
                if (l != null) return "Lands: " + l;
            }
            if (hasHuskTowns) {
                String ht = detectHuskTowns(location);
                if (ht != null) return "HuskTowns: " + ht;
            }
            if (hasPlotSquared) {
                String ps = detectPlotSquared(location);
                if (ps != null) return "PlotSquared: " + ps;
            }
            if (hasGriefPrevention) {
                String gp = detectGriefPrevention(location);
                if (gp != null) return "GP Claim: " + gp;
            }
        }
        return null;
    }

    // =========================================================================
    // Reflection adapters for each Guild / Clan / Team / Town plugin
    // =========================================================================

    private GuildInfo queryJustTeams(UUID playerId) {
        try {
            Plugin jt = Bukkit.getPluginManager().getPlugin("justTeams");
            if (jt == null) jt = Bukkit.getPluginManager().getPlugin("JustTeams");
            if (jt == null) return null;
            Object mgr = invokeZeroArg(jt, "getTeamManager", "getTeamsManager", "getManager");
            if (mgr == null) return null;
            Object team = null;
            for (Method m : mgr.getClass().getMethods()) {
                if ((m.getName().equals("getTeamByPlayer") || m.getName().equals("getPlayerTeam")
                        || m.getName().equals("getTeamByMember") || m.getName().equals("getTeam"))
                        && m.getParameterCount() == 1) {
                    Class<?> pt = m.getParameterTypes()[0];
                    if (pt == UUID.class) {
                        team = unwrapOptional(m.invoke(mgr, playerId));
                        if (team != null) break;
                    } else if (pt == Player.class) {
                        Player p = Bukkit.getPlayer(playerId);
                        if (p != null) {
                            team = unwrapOptional(m.invoke(mgr, p));
                            if (team != null) break;
                        }
                    }
                }
            }
            if (team == null) return null;
            String name = strVal(invokeZeroArg(team, "getName", "getTeamName", "getDisplayName"));
            if (name == null || name.isBlank()) return null;

            UUID leader = extractUuid(invokeZeroArg(team, "getOwner", "getOwnerUuid", "getLeader", "getLeaderUuid"));
            Set<UUID> officers = new HashSet<>();
            Set<UUID> members = new HashSet<>();
            Set<String> names = new HashSet<>();
            if (leader != null) members.add(leader);

            collectMembers(invokeZeroArg(team, "getCoOwners", "getOfficers", "getModerators", "getAdmins"), officers, names);
            collectMembers(invokeZeroArg(team, "getMembers", "getAllMembers", "getPlayers", "getMemberUuids"), members, names);
            members.addAll(officers);

            return new GuildInfo("justTeams", name, leader, officers, members, names);
        } catch (Exception ignored) {}
        return null;
    }

    private GuildInfo querySimpleClans(UUID playerId) {
        try {
            Class<?> scCls = Class.forName("net.sacredlabyrinth.phaed.simpleclans.SimpleClans");
            Object sc = scCls.getMethod("getInstance").invoke(null);
            Object cm = sc.getClass().getMethod("getClanManager").invoke(sc);
            Object clan = cm.getClass().getMethod("getClanByPlayerUniqueId", UUID.class).invoke(cm, playerId);
            if (clan == null) return null;
            String name = strVal(invokeZeroArg(clan, "getName", "getTag"));
            if (name == null || name.isBlank()) return null;
            Set<UUID> officers = new HashSet<>();
            Set<UUID> members = new HashSet<>();
            Set<String> names = new HashSet<>();
            collectMembers(invokeZeroArg(clan, "getLeaders"), officers, names);
            collectMembers(invokeZeroArg(clan, "getAllMembers", "getMembers"), members, names);
            UUID leader = officers.isEmpty() ? null : officers.iterator().next();
            return new GuildInfo("SimpleClans", name, leader, officers, members, names);
        } catch (Exception ignored) {}
        return null;
    }

    private GuildInfo queryUltimateClans(UUID playerId) {
        try {
            Plugin uc = Bukkit.getPluginManager().getPlugin("UltimateClans");
            if (uc == null) uc = Bukkit.getPluginManager().getPlugin("UClans");
            if (uc == null) return null;
            Object api = invokeZeroArg(uc, "getClanAPI", "getAPI");
            if (api == null) return null;
            Object clan = null;
            for (Method m : api.getClass().getMethods()) {
                if (m.getName().toLowerCase(Locale.ROOT).contains("clanbyplayer") && m.getParameterCount() == 1 && m.getParameterTypes()[0] == UUID.class) {
                    clan = unwrapOptional(m.invoke(api, playerId));
                    if (clan != null) break;
                }
            }
            if (clan == null) return null;
            String name = strVal(invokeZeroArg(clan, "getTag", "getName", "getClanName"));
            if (name == null || name.isBlank()) return null;
            UUID leader = extractUuid(invokeZeroArg(clan, "getLeader", "getOwner"));
            Set<UUID> officers = new HashSet<>();
            Set<UUID> members = new HashSet<>();
            Set<String> names = new HashSet<>();
            if (leader != null) members.add(leader);
            collectMembers(invokeZeroArg(clan, "getMembers", "getAllMembers"), members, names);
            return new GuildInfo("UltimateClans", name, leader, officers, members, names);
        } catch (Exception ignored) {}
        return null;
    }

    private GuildInfo queryBetterTeams(UUID playerId) {
        try {
            Class<?> teamCls = Class.forName("com.booksaw.betterTeams.Team");
            OfflinePlayer op = Bukkit.getOfflinePlayer(playerId);
            Object team = teamCls.getMethod("getTeam", OfflinePlayer.class).invoke(null, op);
            if (team == null) return null;
            String name = strVal(invokeZeroArg(team, "getName"));
            if (name == null || name.isBlank()) return null;
            UUID leader = null;
            Set<UUID> officers = new HashSet<>();
            Set<UUID> members = new HashSet<>();
            Set<String> names = new HashSet<>();
            Object memObj = invokeZeroArg(team, "getMembers");
            Object listObj = memObj != null ? invokeZeroArg(memObj, "getClone", "get") : null;
            if (listObj instanceof Iterable<?> it) {
                for (Object tp : it) {
                    UUID u = extractUuid(tp);
                    if (u != null) {
                        members.add(u);
                        Object rank = invokeZeroArg(tp, "getRank");
                        String rStr = rank != null ? rank.toString().toUpperCase(Locale.ROOT) : "";
                        if (rStr.contains("OWNER")) leader = u;
                        else if (rStr.contains("ADMIN")) officers.add(u);
                    }
                }
            }
            return new GuildInfo("BetterTeams", name, leader, officers, members, names);
        } catch (Exception ignored) {}
        return null;
    }

    private GuildInfo queryGuilds(UUID playerId) {
        try {
            Class<?> gCls = Class.forName("me.glaremasters.guilds.Guilds");
            Object api = gCls.getMethod("getApi").invoke(null);
            Object guild = api.getClass().getMethod("getGuild", OfflinePlayer.class).invoke(api, Bukkit.getOfflinePlayer(playerId));
            if (guild == null) return null;
            String name = strVal(invokeZeroArg(guild, "getName"));
            if (name == null || name.isBlank()) return null;
            UUID leader = extractUuid(invokeZeroArg(guild, "getGuildMaster"));
            Set<UUID> officers = new HashSet<>();
            Set<UUID> members = new HashSet<>();
            Set<String> names = new HashSet<>();
            if (leader != null) members.add(leader);
            collectMembers(invokeZeroArg(guild, "getMembers"), members, names);
            return new GuildInfo("Guilds", name, leader, officers, members, names);
        } catch (Exception ignored) {}
        return null;
    }

    private GuildInfo queryParties(UUID playerId) {
        try {
            Class<?> pCls = Class.forName("com.alessiodp.parties.api.Parties");
            Object api = pCls.getMethod("getApi").invoke(null);
            Object party = api.getClass().getMethod("getPartyOfPlayer", UUID.class).invoke(api, playerId);
            if (party == null) return null;
            String name = strVal(invokeZeroArg(party, "getName"));
            if (name == null || name.isBlank()) return null;
            UUID leader = extractUuid(invokeZeroArg(party, "getLeader"));
            Set<UUID> officers = new HashSet<>();
            Set<UUID> members = new HashSet<>();
            Set<String> names = new HashSet<>();
            if (leader != null) members.add(leader);
            collectMembers(invokeZeroArg(party, "getMembers"), members, names);
            return new GuildInfo("Parties", name, leader, officers, members, names);
        } catch (Exception ignored) {}
        return null;
    }

    private GuildInfo queryFactions(UUID playerId) {
        try {
            Class<?> fpCls = Class.forName("com.massivecraft.factions.FPlayers");
            Object inst = fpCls.getMethod("getInstance").invoke(null);
            Object fp = inst.getClass().getMethod("getById", String.class).invoke(inst, playerId.toString());
            if (fp == null) return null;
            Object faction = invokeZeroArg(fp, "getFaction");
            if (faction == null) return null;
            Object isWild = invokeZeroArg(faction, "isWilderness", "isNone");
            if (Boolean.TRUE.equals(isWild)) return null;
            String name = strVal(invokeZeroArg(faction, "getTag", "getName"));
            if (name == null || name.isBlank()) return null;
            UUID leader = extractUuid(invokeZeroArg(faction, "getFPlayerAdmin"));
            Set<UUID> officers = new HashSet<>();
            Set<UUID> members = new HashSet<>();
            Set<String> names = new HashSet<>();
            if (leader != null) members.add(leader);
            collectMembers(invokeZeroArg(faction, "getFPlayers"), members, names);
            return new GuildInfo("Factions", name, leader, officers, members, names);
        } catch (Exception ignored) {}
        return null;
    }

    private GuildInfo querySuperiorSkyblock(UUID playerId) {
        try {
            Class<?> apiCls = Class.forName("com.bgsoftware.superiorskyblock.api.SuperiorSkyblockAPI");
            Object sp = apiCls.getMethod("getPlayer", UUID.class).invoke(null, playerId);
            if (sp == null) return null;
            Object island = invokeZeroArg(sp, "getIsland");
            if (island == null) return null;
            String name = strVal(invokeZeroArg(island, "getName"));
            UUID leader = extractUuid(invokeZeroArg(island, "getOwner"));
            if (name == null || name.isBlank()) {
                OfflinePlayer op = leader != null ? Bukkit.getOfflinePlayer(leader) : null;
                name = op != null && op.getName() != null ? ("Остров " + op.getName()) : "Остров";
            }
            Set<UUID> officers = new HashSet<>();
            Set<UUID> members = new HashSet<>();
            Set<String> names = new HashSet<>();
            if (leader != null) members.add(leader);
            try {
                Object mems = island.getClass().getMethod("getIslandMembers", boolean.class).invoke(island, true);
                collectMembers(mems, members, names);
            } catch (Exception ignored) {}
            return new GuildInfo("Skyblock", name, leader, officers, members, names);
        } catch (Exception ignored) {}
        return null;
    }

    private GuildInfo queryTownyByPlayer(UUID playerId, String playerName) {
        try {
            Class<?> apiCls = Class.forName("com.palmergames.bukkit.towny.TownyAPI");
            Object api = apiCls.getMethod("getInstance").invoke(null);
            Object resident = apiCls.getMethod("getResident", UUID.class).invoke(api, playerId);
            if (resident == null) return null;
            Object town = invokeZeroArg(resident, "getTownOrNull");
            if (town == null) return null;
            String name = strVal(invokeZeroArg(town, "getName"));
            if (name == null || name.isBlank()) return null;
            UUID leader = extractUuid(invokeZeroArg(town, "getMayor"));
            Set<UUID> officers = new HashSet<>();
            Set<UUID> members = new HashSet<>();
            Set<String> names = new HashSet<>();
            if (leader != null) members.add(leader);
            collectMembers(invokeZeroArg(town, "getResidents"), members, names);
            return new GuildInfo("Towny", name, leader, officers, members, names);
        } catch (Exception ignored) {}
        return null;
    }

    private GuildInfo queryLandsByPlayer(UUID playerId) {
        try {
            if (plugin == null) return null;
            Class<?> apiCls = Class.forName("me.angeschossen.lands.api.LandsIntegration");
            Object api = apiCls.getMethod("of", Plugin.class).invoke(null, plugin);
            Object lp = apiCls.getMethod("getLandPlayer", UUID.class).invoke(api, playerId);
            if (lp == null) return null;
            Object lands = invokeZeroArg(lp, "getLands");
            if (lands instanceof Iterable<?> it) {
                for (Object land : it) {
                    String name = strVal(invokeZeroArg(land, "getName"));
                    if (name == null || name.isBlank()) continue;
                    UUID leader = extractUuid(invokeZeroArg(land, "getOwnerUID"));
                    Set<UUID> members = new HashSet<>();
                    Set<String> names = new HashSet<>();
                    if (leader != null) members.add(leader);
                    collectMembers(invokeZeroArg(land, "getTrustedPlayers"), members, names);
                    return new GuildInfo("Lands", name, leader, Set.of(), members, names);
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    private GuildInfo queryHuskTownsByPlayer(UUID playerId) {
        try {
            Class<?> apiCls = Class.forName("net.william278.husktowns.api.BukkitHuskTownsAPI");
            Object api = apiCls.getMethod("getInstance").invoke(null);
            Object townOpt = apiCls.getMethod("getUserTown", UUID.class).invoke(api, playerId);
            Object member = unwrapOptional(townOpt);
            if (member == null) return null;
            Object town = invokeZeroArg(member, "town");
            if (town == null) return null;
            String name = strVal(invokeZeroArg(town, "getName"));
            if (name == null || name.isBlank()) return null;
            UUID leader = extractUuid(invokeZeroArg(town, "getMayor"));
            Set<UUID> members = new HashSet<>();
            Set<String> names = new HashSet<>();
            if (leader != null) members.add(leader);
            Object map = invokeZeroArg(town, "getMembers");
            if (map instanceof Map<?, ?> m) {
                for (Object k : m.keySet()) {
                    UUID u = extractUuid(k);
                    if (u != null) members.add(u);
                }
            }
            return new GuildInfo("HuskTowns", name, leader, Set.of(), members, names);
        } catch (Exception ignored) {}
        return null;
    }

    // Location-based fallbacks
    private String detectTowny(Location loc) {
        try {
            Class<?> apiCls = Class.forName("com.palmergames.bukkit.towny.TownyAPI");
            Object api = apiCls.getMethod("getInstance").invoke(null);
            Object town = apiCls.getMethod("getTown", Location.class).invoke(api, loc);
            if (town != null) return strVal(invokeZeroArg(town, "getName"));
        } catch (Exception ignored) {}
        return null;
    }

    private String detectLands(Location loc) {
        try {
            if (plugin == null) return null;
            Class<?> apiCls = Class.forName("me.angeschossen.lands.api.LandsIntegration");
            Object api = apiCls.getMethod("of", Plugin.class).invoke(null, plugin);
            Object area = apiCls.getMethod("getArea", Location.class).invoke(api, loc);
            if (area != null) {
                Object land = invokeZeroArg(area, "getLand");
                if (land != null) return strVal(invokeZeroArg(land, "getName"));
            }
        } catch (Exception ignored) {}
        return null;
    }

    private String detectHuskTowns(Location loc) {
        try {
            Class<?> apiCls = Class.forName("net.william278.husktowns.api.BukkitHuskTownsAPI");
            Object api = apiCls.getMethod("getInstance").invoke(null);
            Object townClaim = unwrapOptional(apiCls.getMethod("getClaimAt", Location.class).invoke(api, loc));
            if (townClaim != null) {
                Object town = invokeZeroArg(townClaim, "town");
                if (town != null) return strVal(invokeZeroArg(town, "getName"));
            }
        } catch (Exception ignored) {}
        return null;
    }

    private String detectGriefPrevention(Location loc) {
        try {
            Class<?> gpCls = Class.forName("me.ryanhamshire.GriefPrevention.GriefPrevention");
            Object gp = gpCls.getField("instance").get(null);
            Object dataStore = gpCls.getField("dataStore").get(gp);
            Class<?> claimCls = Class.forName("me.ryanhamshire.GriefPrevention.Claim");
            Object claim = dataStore.getClass().getMethod("getClaimAt", Location.class, boolean.class, claimCls)
                    .invoke(dataStore, loc, true, null);
            if (claim != null) {
                Object ownerName = invokeZeroArg(claim, "getOwnerName");
                return ownerName != null ? ownerName.toString() : "Claim";
            }
        } catch (Exception ignored) {}
        return null;
    }

    private String detectPlotSquared(Location loc) {
        try {
            Class<?> locCls = Class.forName("com.plotsquared.core.location.Location");
            Object psLoc = locCls.getMethod("at", String.class, int.class, int.class, int.class)
                    .invoke(null, loc.getWorld().getName(), loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());
            Object plot = invokeZeroArg(psLoc, "getPlot");
            if (plot != null) {
                Object id = invokeZeroArg(plot, "getId");
                return "Plot " + id;
            }
        } catch (Exception ignored) {}
        return null;
    }

    // === Reflection Utilities ===
    private static Object invokeZeroArg(Object target, String... methodNames) {
        if (target == null) return null;
        for (String name : methodNames) {
            try {
                Method m = target.getClass().getMethod(name);
                return m.invoke(target);
            } catch (Exception ignored) {}
        }
        return null;
    }

    private static Object unwrapOptional(Object obj) {
        if (obj instanceof Optional<?> opt) return opt.orElse(null);
        return obj;
    }

    private static String strVal(Object obj) {
        return obj == null ? null : ChatColor.stripColor(obj.toString()).trim();
    }

    private static UUID extractUuid(Object obj) {
        if (obj == null) return null;
        if (obj instanceof UUID u) return u;
        if (obj instanceof OfflinePlayer op) return op.getUniqueId();
        if (obj instanceof String s) {
            try { return UUID.fromString(s); } catch (Exception ignored) { return null; }
        }
        Object u = invokeZeroArg(obj, "getUniqueId", "getUuid", "getUUID", "getPlayerUUID", "getId");
        if (u instanceof UUID uuid) return uuid;
        if (u instanceof String s) {
            try { return UUID.fromString(s); } catch (Exception ignored) {}
        }
        return null;
    }

    private static void collectMembers(Object col, Set<UUID> uuids, Set<String> names) {
        if (col == null) return;
        Iterable<?> iter = null;
        if (col instanceof Iterable<?> it) iter = it;
        else if (col instanceof Map<?, ?> map) iter = map.keySet();
        else if (col.getClass().isArray()) iter = Arrays.asList((Object[]) col);
        if (iter == null) return;

        for (Object item : iter) {
            if (item == null) continue;
            UUID u = extractUuid(item);
            if (u != null) {
                uuids.add(u);
            } else if (item instanceof String s && !s.isBlank()) {
                names.add(s);
            } else {
                String n = strVal(invokeZeroArg(item, "getName", "getPlayerName"));
                if (n != null && !n.isBlank()) names.add(n);
            }
        }
    }
}
