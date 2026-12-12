package me.minecavern.projects.service;

import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.model.BoundingBox3D;
import me.minecavern.projects.model.BuildProject;
import net.md_5.bungee.api.ChatColor;
import org.bukkit.*;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Интеграция с плагином BulletinBoard:
 * - Автоматически ставит физическую 3D-доску записок (кафедра BlockDisplay + Interaction + TextDisplay)
 *   рядом с NPC проекта при создании стройки.
 * - Позволяет Главному строителю свободно переносить доску (/bob board move <id> или кнопка в GUI).
 * - При клике ПКМ открывает GUI доски записок BulletinBoard.
 */
public class BulletinBoardService implements Listener {
    private record BoardEntities(UUID blockDisplayId, UUID interactionId, UUID textDisplayId) {}

    private final MineCavernProjectsPlugin plugin;
    private final NamespacedKey boardProjectKey;
    private final Map<String, BoardEntities> spawnedBoards = new ConcurrentHashMap<>();
    private final Map<UUID, Long> boardClickCooldowns = new ConcurrentHashMap<>();

    public BulletinBoardService(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
        this.boardProjectKey = new NamespacedKey(plugin, "bob_board_project");
    }

    public boolean isPluginInstalled() {
        return Bukkit.getPluginManager().isPluginEnabled("BulletinBoard");
    }

    public boolean isAvailable() {
        return plugin.getConfig().getBoolean("bulletin-board.enabled", true) && isPluginInstalled();
    }

    public void spawnDefaultNearNpc(BuildProject project) {
        if (!isAvailable() || project == null) return;
        Location loc = computeDefaultLocationNearNpc(project);
        if (loc != null) {
            spawnOrMoveBoard(project, loc, true);
        }
    }

    public void moveBoardToPlayer(BuildProject project, Player player) {
        if (project == null || player == null) return;
        Location loc = player.getLocation().clone();
        loc.setX(Math.floor(loc.getX()) + 0.5);
        loc.setY(Math.floor(loc.getY()));
        loc.setZ(Math.floor(loc.getZ()) + 0.5);
        loc.setPitch(0f);
        spawnOrMoveBoard(project, loc, true);
    }

    public void spawnOrMoveBoard(BuildProject project, Location loc, boolean saveLocation) {
        if (project == null || loc == null || loc.getWorld() == null) return;
        removeBoard(project.getId());

        World world = loc.getWorld();
        float yaw = loc.getYaw();

        // 1. Физическая модель доски/кафедры (BlockDisplay LECTERN)
        Location blockLoc = loc.clone().add(-0.45, 0.0, -0.45);
        blockLoc.setYaw(0f);
        blockLoc.setPitch(0f);
        BlockDisplay blockDisplay = world.spawn(blockLoc, BlockDisplay.class, bd -> {
            bd.setBlock(Material.LECTERN.createBlockData());
            bd.setPersistent(true);
            bd.setBrightness(new Display.Brightness(15, 15));
            bd.setTransformation(new Transformation(
                    new Vector3f(0f, 0f, 0f),
                    new AxisAngle4f(0f, 0f, 1f, 0f),
                    new Vector3f(0.9f, 1.0f, 0.9f),
                    new AxisAngle4f(0f, 0f, 1f, 0f)
            ));
        });

        // 2. Интерактивный хитбокс для клика ПКМ
        Interaction interaction = world.spawn(loc, Interaction.class, inter -> {
            inter.setInteractionWidth(1.05f);
            inter.setInteractionHeight(1.65f);
            inter.setResponsive(true);
            inter.setPersistent(true);
            inter.getPersistentDataContainer().set(boardProjectKey, PersistentDataType.STRING, project.getId());
        });

        // 3. Стильная подпись над доской (в единой палитре с голограммами)
        Location labelLoc = loc.clone().add(0.0, 1.85, 0.0);
        String cleanName = org.bukkit.ChatColor.stripColor(project.getDisplayName());
        String text = ChatColor.of("#E09145") + "" + ChatColor.BOLD + "Доска записок\n"
                + ChatColor.of("#F4EFEA") + cleanName + "\n"
                + ChatColor.of("#A8A29E") + "ПКМ — открыть и оставить записку";
        TextDisplay label = world.spawn(labelLoc, TextDisplay.class, td -> {
            td.setBillboard(Display.Billboard.CENTER);
            td.setAlignment(TextDisplay.TextAlignment.CENTER);
            td.setShadowed(true);
            td.setPersistent(true);
            td.setBackgroundColor(Color.fromARGB(170, 15, 20, 30));
            td.setBrightness(new Display.Brightness(15, 15));
            td.setText(text);
        });

        spawnedBoards.put(project.getId().toLowerCase(Locale.ROOT),
                new BoardEntities(blockDisplay.getUniqueId(), interaction.getUniqueId(), label.getUniqueId()));

        if (saveLocation) {
            project.setBoardLocation(world.getName() + ","
                    + String.format(Locale.US, "%.2f", loc.getX()) + ","
                    + String.format(Locale.US, "%.2f", loc.getY()) + ","
                    + String.format(Locale.US, "%.2f", loc.getZ()) + ","
                    + String.format(Locale.US, "%.1f", yaw));
            plugin.getProjectManager().saveAll();
        }
    }

    public void respawnAllSavedBoards() {
        removeAll();
        if (!isAvailable()) return;
        for (BuildProject p : plugin.getProjectManager().getProjects()) {
            String raw = p.getBoardLocation();
            if (raw == null || raw.isBlank()) continue;
            String[] parts = raw.split(",");
            if (parts.length < 4) continue;
            World w = Bukkit.getWorld(parts[0]);
            if (w == null) continue;
            try {
                double x = Double.parseDouble(parts[1]);
                double y = Double.parseDouble(parts[2]);
                double z = Double.parseDouble(parts[3]);
                float yaw = parts.length >= 5 ? Float.parseFloat(parts[4]) : 0f;
                spawnOrMoveBoard(p, new Location(w, x, y, z, yaw, 0f), false);
            } catch (Exception ignored) {}
        }
    }

    public void removeBoard(String projectId) {
        if (projectId == null) return;
        BoardEntities be = spawnedBoards.remove(projectId.toLowerCase(Locale.ROOT));
        if (be == null) return;
        removeEntity(be.blockDisplayId());
        removeEntity(be.interactionId());
        removeEntity(be.textDisplayId());
    }

    public void removeAll() {
        for (String id : new ArrayList<>(spawnedBoards.keySet())) {
            removeBoard(id);
        }
    }

    private void removeEntity(UUID id) {
        if (id == null) return;
        Entity e = Bukkit.getEntity(id);
        if (e != null && !e.isDead()) e.remove();
    }

    private Location computeDefaultLocationNearNpc(BuildProject project) {
        BoundingBox3D b = project.getBuildRegion();
        World w = b.getWorld();
        if (w == null) return null;

        double npcOffset = plugin.getConfig().getDouble("fancy-npcs.offset-blocks", 2.5);
        double boardExtraX = plugin.getConfig().getDouble("bulletin-board.offset-from-npc-x", 2.0);
        String corner = plugin.getConfig().getString("fancy-npcs.corner", "MIN_X_MIN_Z").toUpperCase(Locale.ROOT);

        double x = corner.contains("MAX_X") ? (b.getMaxX() + npcOffset) : (b.getMinX() - npcOffset);
        double z = corner.contains("MAX_Z") ? (b.getMaxZ() + npcOffset) : (b.getMinZ() - npcOffset);
        x += boardExtraX;

        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        int y = Math.max(b.getMinY(), w.getHighestBlockYAt(bx, bz) + 1);
        return new Location(w, bx + 0.5, y, bz + 0.5);
    }

    @EventHandler
    public void onBoardClick(PlayerInteractEntityEvent event) {
        handleBoardClick(event);
    }

    // Interaction entities fire the "at" variant on some client/server combinations.
    @EventHandler
    public void onBoardClickAt(PlayerInteractAtEntityEvent event) {
        handleBoardClick(event);
    }

    private void handleBoardClick(PlayerInteractEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        Entity clicked = event.getRightClicked();
        if (!(clicked instanceof Interaction inter)) return;
        String projectId = inter.getPersistentDataContainer().get(boardProjectKey, PersistentDataType.STRING);
        if (projectId == null || projectId.isBlank()) return;

        Player player = event.getPlayer();
        long now = System.currentTimeMillis();
        Long last = boardClickCooldowns.put(player.getUniqueId(), now);
        if (last != null && now - last < 400L) {
            event.setCancelled(true);
            return;
        }

        event.setCancelled(true);
        player.playSound(player.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 0.8f, 1.1f);

        if (isAvailable()) {
            if (!openBulletinBoardGui(player)) {
                player.performCommand("bb openboard");
            }
        } else {
            BuildProject p = plugin.getProjectManager().getProject(projectId);
            if (p != null) {
                plugin.getUiDispatcher().openProjectDetails(player, p);
            }
        }
    }

    private Class<?> bulletinClass(String name) throws ClassNotFoundException {
        var bb = Bukkit.getPluginManager().getPlugin("BulletinBoard");
        if (bb != null) {
            try {
                return Class.forName(name, true, bb.getClass().getClassLoader());
            } catch (ClassNotFoundException ignored) {
                // Fall back to this plugin's class loader below.
            }
        }
        return Class.forName(name);
    }

    private boolean openBulletinBoardGui(Player player) {
        // Prefer the command: it is classloader-safe even when BulletinBoard is a separate plugin.
        if (player.performCommand("bb openboard")) return true;
        try {
            Class<?> cls = bulletinClass("net.ririfa.bulletinboard.BulletinBoard");
            Method m = cls.getMethod("openBoardForPlayer", Player.class);
            m.invoke(null, player);
            return true;
        } catch (Exception ignored) {}
        try {
            Class<?> gmCls = bulletinClass("net.ririfa.bulletinboard.gui.GUIManager");
            Object inst = gmCls.getField("INSTANCE").get(null);
            Method m = gmCls.getMethod("openMain", Player.class);
            m.invoke(inst, player);
            return true;
        } catch (Exception ignored) {}
        return false;
    }
}
