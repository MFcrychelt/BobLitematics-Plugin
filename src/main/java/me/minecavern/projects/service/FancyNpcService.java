package me.minecavern.projects.service;

import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.api.event.ProjectNpcInteractEvent;
import me.minecavern.projects.model.BoundingBox3D;
import me.minecavern.projects.model.BuildProject;
import me.minecavern.projects.model.ProjectState;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.EventExecutor;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.*;
import java.util.function.Function;

/**
 * Глубокая интеграция с FancyNpcs 2.x (через безопасную рефлексию):
 * - Автоматически спавнит NPC немного отступив от угла прямоугольника зоны стройки.
 * - Настраиваемый угол, отступ, привязка к земле, скин главного строителя (OWNER), поворот к игроку.
 * - Клик по NPC показывает карточку объекта (название, описание, назначение, главный строитель, %) и открывает меню зоны.
 */
public class FancyNpcService implements Listener {
    private final MineCavernProjectsPlugin plugin;
    private final boolean available;
    private final Map<String, String> projectToNpcName = new HashMap<>();
    private final Map<String, String> npcNameToProjectId = new HashMap<>();
    private final Map<UUID, Long> clickCooldowns = new HashMap<>();

    public FancyNpcService(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
        boolean foliaDisabled = plugin.getScheduler().isFolia() && plugin.getConfig().getBoolean("folia.disable-fancynpcs-on-folia", false);
        this.available = !foliaDisabled && plugin.getConfig().getBoolean("fancy-npcs.enabled", true)
                && Bukkit.getPluginManager().isPluginEnabled("FancyNpcs");
        if (available) {
            registerFancyNpcInteractListener();
        }
    }

    public boolean isAvailable() { return available; }

    public void syncAllActiveNpcs() {
        if (!available) return;
        for (BuildProject p : plugin.getProjectManager().getProjects()) {
            if (p.getState() == ProjectState.ACTIVE) {
                spawnOrUpdateNpc(p);
            }
        }
    }

    public void spawnOrUpdateNpc(BuildProject project) {
        if (!available || project.getState() != ProjectState.ACTIVE) return;
        removeNpc(project.getId());

        Location loc = computeCornerLocation(project.getBuildRegion());
        if (loc == null) return;

        String npcName = "mcp_" + project.getId();
        try {
            Class<?> pluginCls = fancyClass("de.oliver.fancynpcs.api.FancyNpcsPlugin");
            Class<?> npcApi = fancyClass("de.oliver.fancynpcs.api.Npc");
            Object fnPlugin = pluginCls.getMethod("get").invoke(null);
            Object npcManager = pluginCls.getMethod("getNpcManager").invoke(fnPlugin);

            // Если старый NPC с таким именем уже остался в FancyNpcs — удаляем перед пересозданием
            Object existing = npcManager.getClass().getMethod("getNpc", String.class).invoke(npcManager, npcName);
            if (existing != null) {
                existing.getClass().getMethod("removeForAll").invoke(existing);
                npcManager.getClass().getMethod("removeNpc", npcApi).invoke(npcManager, existing);
            }

            Class<?> dataCls = fancyClass("de.oliver.fancynpcs.api.NpcData");
            Constructor<?> ctor = dataCls.getConstructor(String.class, UUID.class, Location.class);
            UUID creator = project.getOwnerUuid() != null ? project.getOwnerUuid() : UUID.randomUUID();
            Object data = ctor.newInstance(npcName, creator, loc);

            String displayName = formatDisplayName(project);
            invokeIfPresent(data, "setDisplayName", new Class<?>[]{String.class}, displayName);
            invokeIfPresent(data, "setTurnToPlayer", new Class<?>[]{boolean.class},
                    plugin.getConfig().getBoolean("fancy-npcs.turn-to-player", true));
            invokeIfPresent(data, "setTurnToPlayerDistance", new Class<?>[]{int.class},
                    plugin.getConfig().getInt("fancy-npcs.turn-to-player-distance", 8));
            invokeIfPresent(data, "setGlowing", new Class<?>[]{boolean.class},
                    plugin.getConfig().getBoolean("fancy-npcs.glowing", false));
            invokeIfPresent(data, "setScale", new Class<?>[]{float.class},
                    (float) plugin.getConfig().getDouble("fancy-npcs.scale", 1.0));

            String typeStr = plugin.getConfig().getString("fancy-npcs.entity-type", "PLAYER").toUpperCase(Locale.ROOT);
            try {
                EntityType et = EntityType.valueOf(typeStr);
                invokeIfPresent(data, "setType", new Class<?>[]{EntityType.class}, et);
            } catch (IllegalArgumentException ignored) {}

            // Скин главного строителя (владельца зоны) или фиксированный
            String skinMode = plugin.getConfig().getString("fancy-npcs.skin-mode", "OWNER").toUpperCase(Locale.ROOT);
            String skinTarget = switch (skinMode) {
                case "OWNER" -> project.getOwnerName();
                case "FIXED" -> plugin.getConfig().getString("fancy-npcs.fixed-skin", "MHF_Steve");
                default -> null;
            };
            if (skinTarget != null && !skinTarget.isBlank() && !skinTarget.equalsIgnoreCase("Server")) {
                invokeIfPresent(data, "setSkin", new Class<?>[]{String.class}, skinTarget);
            }

            Object adapter = pluginCls.getMethod("getNpcAdapter").invoke(fnPlugin);
            Object npc = Function.class.getMethod("apply", Object.class).invoke(adapter, data);
            npc.getClass().getMethod("setSaveToFile", boolean.class).invoke(npc, false);
            npc.getClass().getMethod("create").invoke(npc);
            npcManager.getClass().getMethod("registerNpc", npcApi).invoke(npcManager, npc);
            npc.getClass().getMethod("spawnForAll").invoke(npc);

            projectToNpcName.put(project.getId(), npcName);
            npcNameToProjectId.put(npcName.toLowerCase(Locale.ROOT), project.getId());
        } catch (Exception e) {
            plugin.getLogger().log(java.util.logging.Level.WARNING,
                    "Не удалось создать FancyNpc для " + project.getId(), e);
        }
    }

    public void updateNpcDisplayName(BuildProject project) {
        if (!available) return;
        String npcName = projectToNpcName.get(project.getId());
        if (npcName == null) return;
        try {
            Class<?> pluginCls = fancyClass("de.oliver.fancynpcs.api.FancyNpcsPlugin");
            Object fnPlugin = pluginCls.getMethod("get").invoke(null);
            Object npcManager = pluginCls.getMethod("getNpcManager").invoke(fnPlugin);
            Object npc = npcManager.getClass().getMethod("getNpc", String.class).invoke(npcManager, npcName);
            if (npc != null) {
                Object data = npc.getClass().getMethod("getData").invoke(npc);
                invokeIfPresent(data, "setDisplayName", new Class<?>[]{String.class}, formatDisplayName(project));
                npc.getClass().getMethod("updateForAll").invoke(npc);
            }
        } catch (Exception ignored) {}
    }

    public void removeNpc(String projectId) {
        String npcName = projectToNpcName.remove(projectId.toLowerCase(Locale.ROOT));
        if (npcName == null) return;
        npcNameToProjectId.remove(npcName.toLowerCase(Locale.ROOT));
        if (!available) return;
        try {
            Class<?> pluginCls = fancyClass("de.oliver.fancynpcs.api.FancyNpcsPlugin");
            Class<?> npcApi = fancyClass("de.oliver.fancynpcs.api.Npc");
            Object fnPlugin = pluginCls.getMethod("get").invoke(null);
            Object npcManager = pluginCls.getMethod("getNpcManager").invoke(fnPlugin);
            Object npc = npcManager.getClass().getMethod("getNpc", String.class).invoke(npcManager, npcName);
            if (npc != null) {
                npc.getClass().getMethod("removeForAll").invoke(npc);
                npcManager.getClass().getMethod("removeNpc", npcApi).invoke(npcManager, npc);
            }
        } catch (Exception ignored) {}
    }

    public void removeAll() {
        for (String id : new ArrayList<>(projectToNpcName.keySet())) {
            removeNpc(id);
        }
    }

    private Location computeCornerLocation(BoundingBox3D b) {
        World w = b.getWorld();
        if (w == null) return null;
        double offset = Math.max(0.5, plugin.getConfig().getDouble("fancy-npcs.offset-blocks", 2.5));
        String corner = plugin.getConfig().getString("fancy-npcs.corner", "MIN_X_MIN_Z").toUpperCase(Locale.ROOT);

        double x, z;
        switch (corner) {
            case "MAX_X_MIN_Z" -> { x = b.getMaxX() + 1 + offset; z = b.getMinZ() - offset; }
            case "MIN_X_MAX_Z" -> { x = b.getMinX() - offset; z = b.getMaxZ() + 1 + offset; }
            case "MAX_X_MAX_Z" -> { x = b.getMaxX() + 1 + offset; z = b.getMaxZ() + 1 + offset; }
            default -> { x = b.getMinX() - offset; z = b.getMinZ() - offset; }
        }

        double y = b.getMinY();
        if (plugin.getConfig().getBoolean("fancy-npcs.snap-to-ground", true)) {
            int bx = (int) Math.floor(x);
            int bz = (int) Math.floor(z);
            int startY = b.getMinY() + 3;
            for (int cy = startY; cy >= Math.max(w.getMinHeight(), b.getMinY() - 8); cy--) {
                if (w.getBlockAt(bx, cy, bz).getType().isSolid()
                        && w.getBlockAt(bx, cy + 1, bz).isPassable()
                        && w.getBlockAt(bx, cy + 2, bz).isPassable()) {
                    y = cy + 1.0;
                    break;
                }
            }
        }

        // Поворачиваем NPC лицом к центру постройки
        double dx = b.getCenterX() - x;
        double dz = b.getCenterZ() - z;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        return new Location(w, x, y, z, yaw, 0f);
    }

    @SuppressWarnings("unchecked")
    private void registerFancyNpcInteractListener() {
        try {
            Class<? extends Event> eventCls = (Class<? extends Event>) fancyClass("de.oliver.fancynpcs.api.events.NpcInteractEvent");
            EventExecutor executor = (listener, event) -> {
                if (!eventCls.isInstance(event)) return;
                try {
                    Object npc = eventCls.getMethod("getNpc").invoke(event);
                    Player player = (Player) eventCls.getMethod("getPlayer").invoke(event);
                    Object data = npc.getClass().getMethod("getData").invoke(npc);
                    String npcName = String.valueOf(data.getClass().getMethod("getName").invoke(data));
                    String projectId = npcNameToProjectId.get(npcName.toLowerCase(Locale.ROOT));
                    if (projectId == null) return;
                    BuildProject project = plugin.getProjectManager().getProject(projectId);
                    if (project == null) return;
                    handleNpcClick(player, project);
                } catch (Exception ignored) {}
            };
            Bukkit.getPluginManager().registerEvent(eventCls, this, EventPriority.NORMAL, executor, plugin, true);
            plugin.getLogger().info("FancyNpcs подключён — интерактивные NPC строительных зон активны.");
        } catch (Exception e) {
            plugin.getLogger().warning("Не удалось подписаться на FancyNpcs NpcInteractEvent: " + e.getMessage());
        }
    }

    private void handleNpcClick(Player player, BuildProject project) {
        long cdMs = (long) (plugin.getConfig().getDouble("fancy-npcs.interaction-cooldown-seconds", 1.5) * 1000.0);
        long now = System.currentTimeMillis();
        if (now - clickCooldowns.getOrDefault(player.getUniqueId(), 0L) < cdMs) return;
        clickCooldowns.put(player.getUniqueId(), now);

        ProjectNpcInteractEvent customEvent = new ProjectNpcInteractEvent(project, player);
        Bukkit.getPluginManager().callEvent(customEvent);
        if (customEvent.isCancelled()) return;

        if (plugin.getConfig().getBoolean("fancy-npcs.chat-card-on-click", true)) {
            player.sendMessage(me.minecavern.projects.util.BobTheme.CHARCOAL + "▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬");
            player.sendMessage(me.minecavern.projects.util.BobTheme.COPPER + "◈ Объект: " + me.minecavern.projects.util.BobTheme.IVORY + project.getDisplayName());
            player.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Назначение: " + me.minecavern.projects.util.BobTheme.IVORY + project.getPurpose());
            player.sendMessage(me.minecavern.projects.util.BobTheme.SLATE + "Описание: " + me.minecavern.projects.util.BobTheme.IVORY + project.getDescription());
            player.sendMessage(me.minecavern.projects.util.BobTheme.SAGE + "Главный строитель: " + me.minecavern.projects.util.BobTheme.IVORY + project.getOwnerName()
                    + (project.getLinkedSettlement() != null ? me.minecavern.projects.util.BobTheme.MOSS + " [" + project.getLinkedSettlement() + "]" : ""));
            player.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Готовность: " + me.minecavern.projects.util.BobTheme.IVORY + String.format(Locale.US, "%.1f%%", project.getOverallPercent())
                    + me.minecavern.projects.util.BobTheme.SLATE + " (построено: " + String.format(Locale.US, "%.1f%%", project.getBuiltPercent()) + ")");
            player.sendMessage(me.minecavern.projects.util.BobTheme.CHARCOAL + "▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬");
        }

        if (plugin.getConfig().getBoolean("fancy-npcs.open-ui-on-click", true)) {
            plugin.getUiDispatcher().openProjectDetails(player, project);
        }
    }

    private String formatDisplayName(BuildProject p) {
        String raw = plugin.getConfig().getString("fancy-npcs.display-name-format", "&6{project_name} &7({percent}%)");
        return ChatColor.translateAlternateColorCodes('&', raw
                .replace("{project_name}", ChatColor.stripColor(p.getDisplayName()))
                .replace("{owner}", p.getOwnerName())
                .replace("{percent}", String.format(Locale.US, "%.0f", p.getOverallPercent())));
    }

    private Class<?> fancyClass(String name) throws ClassNotFoundException {
        var fn = Bukkit.getPluginManager().getPlugin("FancyNpcs");
        if (fn != null) {
            try {
                return Class.forName(name, true, fn.getClass().getClassLoader());
            } catch (ClassNotFoundException ignored) {
                // Fall back to this plugin's class loader below.
            }
        }
        return Class.forName(name);
    }

    private void invokeIfPresent(Object target, String method, Class<?>[] types, Object... args) {
        try {
            Method m = target.getClass().getMethod(method, types);
            m.invoke(target, args);
        } catch (Exception ignored) {}
    }
}
