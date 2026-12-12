package me.minecavern.projects.command;

import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.api.event.ProjectMoveEvent;
import me.minecavern.projects.model.*;
import me.minecavern.projects.service.LitematicParser;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

public class ProjectsCommand implements CommandExecutor, TabCompleter {
    private final MineCavernProjectsPlugin plugin;
    private final Map<UUID, PendingTransfer> pendingTransfers = new java.util.concurrent.ConcurrentHashMap<>();
    private record PendingTransfer(String projectId, UUID targetUuid, String targetName, long expiresAt) {}

    public ProjectsCommand(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        try {
            return executeCommand(sender, command, label, args);
        } catch (Exception e) {
            plugin.getLogger().warning("Ошибка выполнения команды /" + label + ": " + e.getMessage());
            sender.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "Не удалось выполнить команду. Проверьте аргументы (/bob help).");
            return true;
        }
    }

    private boolean executeCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            if (sender instanceof Player p) plugin.getUiDispatcher().openMainMenu(p);
            else sendHelp(sender, 1);
            return true;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "in" -> {
                if (!(sender instanceof Player p) || args.length < 2) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob in <значение для активного действия GUI>");
                    return true;
                }
                String value = String.join(" ", Arrays.copyOfRange(args, 1, args.length));
                if (!plugin.getGuiManager().handleContextInput(p, value)) {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.SLATE + "Сейчас нет активного запроса ввода из GUI.");
                }
            }
            case "createcoords" -> {
                if (!(sender instanceof Player p) || !canCreate(p)) return true;
                if (args.length < 9) {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob createcoords <id> <x1> <y1> <z1> <x2> <y2> <z2> <Название>");
                    return true;
                }
                try {
                    BoundingBox3D box = new BoundingBox3D(p.getWorld().getName(),
                            Integer.parseInt(args[2]), Integer.parseInt(args[3]), Integer.parseInt(args[4]),
                            Integer.parseInt(args[5]), Integer.parseInt(args[6]), Integer.parseInt(args[7]));
                    String name = String.join(" ", Arrays.copyOfRange(args, 8, args.length));
                    if (plugin.getProjectManager().createProject(args[1], name, box, p)) {
                        p.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Проект '" + name + "' создан по координатам!");
                    } else p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Проект с таким ID уже существует.");
                } catch (NumberFormatException e) {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Координаты должны быть целыми числами.");
                }
            }
            case "setcoords" -> {
                if (!(sender instanceof Player p) || args.length < 8) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob setcoords <id> <x1> <y1> <z1> <x2> <y2> <z2>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[1]);
                if (proj == null || !proj.canManage(p)) { p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Нет прав или проект не найден."); return true; }
                try {
                    BoundingBox3D box = new BoundingBox3D(p.getWorld().getName(),
                            Integer.parseInt(args[2]), Integer.parseInt(args[3]), Integer.parseInt(args[4]),
                            Integer.parseInt(args[5]), Integer.parseInt(args[6]), Integer.parseInt(args[7]));
                    proj.setBuildRegion(box);
                    plugin.getProjectManager().saveAll();
                    plugin.getProjectManager().scanProject(proj);
                    plugin.getBorderDisplayService().spawnBordersForProject(proj);
                    plugin.getWebMapService().refreshAllMaps();
                    p.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Границы проекта '" + proj.getId() + "' обновлены по координатам!");
                } catch (NumberFormatException e) {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Координаты должны быть целыми числами.");
                }
            }
            case "announce" -> {
                if (!(sender instanceof Player p) || args.length < 3) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob announce <id> <сообщение бригаде>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[1]);
                if (proj == null || !proj.canManage(p)) return true;
                String text = String.join(" ", Arrays.copyOfRange(args, 2, args.length));
                String line = plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.COPPER + "[" + proj.getDisplayName() + "] "
                        + me.minecavern.projects.util.BobTheme.IVORY + p.getName() + ": " + me.minecavern.projects.util.BobTheme.SAND + text;
                for (Player online : Bukkit.getOnlinePlayers()) {
                    if (proj.isMember(online) || proj.getSubscribers().contains(online.getUniqueId())) online.sendMessage(line);
                }
            }
            case "help" -> {
                int page = 1;
                if (args.length >= 2) {
                    if (args[1].equalsIgnoreCase("admin") || args[1].equals("2")) page = 2;
                }
                sendHelp(sender, page);
            }
            case "missing" -> {
                if (!(sender instanceof Player player)) return true;
                BuildProject p = args.length >= 2 ? plugin.getProjectManager().getProject(args[1]) : null;
                if (p == null) {
                    var near = plugin.getProjectManager().findProjectsContaining(player.getLocation());
                    if (!near.isEmpty()) p = near.get(0);
                }
                if (p == null) {
                    player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "Встаньте в зону стройки или укажите ID: /bob missing <id>");
                    return true;
                }
                plugin.getSmartBuildService().triggerMissingHighlight(player, p);
                return true;
            }
            case "radar" -> {
                if (!(sender instanceof Player player)) return true;
                boolean on = plugin.getSmartBuildService().toggleRadar(player);
                player.sendMessage(plugin.getChatPrefix() + plugin.getLangService().get(
                        on ? "smart-build.radar-on" : "smart-build.radar-off",
                        on ? "&aРадар блоков (Hot/Cold) включён!" : "&eРадар блоков выключен."));
                return true;
            }
            case "sounds" -> {
                if (!(sender instanceof Player player)) return true;
                boolean on = plugin.getSmartBuildService().toggleSounds(player);
                player.sendMessage(plugin.getChatPrefix() + plugin.getLangService().get(
                        on ? "smart-build.sounds-on" : "smart-build.sounds-off",
                        on ? "&aЗвуки строительного комбо включены!" : "&eЗвуки строительного комбо выключены."));
                return true;
            }
            case "respect" -> {
                if (!(sender instanceof Player player)) return true;
                if (args.length < 2) {
                    player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob respect <ник>");
                    return true;
                }
                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null || !target.isOnline()) {
                    player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "Игрок не в сети.");
                    return true;
                }
                plugin.getSmartBuildService().giveRespect(player, target);
                return true;
            }
            case "table" -> {
                if (!(sender instanceof Player player)) return true;
                if (args.length < 3 || !args[1].equalsIgnoreCase("set")) {
                    player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAND + "Смотрите на Картографический стол/Ткацкий станок и введите: /bob table set <id>");
                    return true;
                }
                BuildProject p = plugin.getProjectManager().getProject(args[2]);
                if (p == null || !p.canManage(player)) {
                    player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "Проект не найден или нет прав.");
                    return true;
                }
                plugin.getSmartBuildService().bindBlueprintTable(p, player, player.getTargetBlockExact(6));
                return true;
            }
            case "smart" -> {
                if (!(sender instanceof Player player)) return true;
                if (args.length < 2) {
                    player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob smart <id>");
                    return true;
                }
                BuildProject p = plugin.getProjectManager().getProject(args[1]);
                if (p == null || !p.canManage(player)) {
                    player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "Проект не найден или нет прав.");
                    return true;
                }
                plugin.getModernDialogService().openSmartBuildDialog(player, p);
                return true;
            }
            case "gui" -> {
                if (sender instanceof Player p) plugin.getUiDispatcher().openMainMenu(p);
                else sendHelp(sender, 1);
            }
            case "search" -> {
                if (!(sender instanceof Player p)) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Команда доступна только игрокам.");
                    return true;
                }
                if (args.length < 2) {
                    plugin.getGuiManager().promptProjectSearch(p);
                } else {
                    String query = String.join(" ", Arrays.copyOfRange(args, 1, args.length));
                    plugin.getGuiManager().openSearchProjectsMenu(p, query, 0);
                }
            }
            case "list" -> {
                if (!(sender instanceof Player p)) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Команда доступна только игрокам.");
                    return true;
                }
                String targetName = args.length >= 2 ? args[1] : p.getName();
                plugin.getGuiManager().openPlayerProjectsMenu(p, targetName, 0);
            }
            case "borders" -> {
                if (sender instanceof Player p) {
                    boolean visible = plugin.getBorderDisplayService().toggleForPlayer(p);
                    p.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAGE + "Градиентные границы строительных зон " + (visible ? "включены." : "скрыты для вас."));
                }
            }
            case "hud" -> {
                if (sender instanceof Player p) {
                    boolean on = plugin.getZonePresenceHudService().toggle(p);
                    p.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.COPPER + "HUD прогресса в зоне " + (on ? "включён." : "отключён для вас."));
                }
            }
            case "bossbar" -> {
                if (sender instanceof Player p) {
                    boolean shown = plugin.getQuestManager().toggleBossBar(p);
                    p.sendMessage(me.minecavern.projects.util.BobTheme.COPPER + "[Квест] BossBar " + (shown ? "включён." : "скрыт."));
                }
            }
            case "sync" -> {
                if (sender instanceof Player p) {
                    plugin.getLitematicaSyncService().syncAllActiveToPlayer(p);
                    p.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.ROSE + "Запрошена синхронизация всех активных схем Litematica.");
                }
            }
            case "outline" -> {
                if (!(sender instanceof Player p) || args.length < 2) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob outline <id>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[1]);
                if (proj == null) {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Проект '" + args[1] + "' не найден.");
                    return true;
                }
                boolean on = plugin.getParticleCuboidService().toggle(p, proj.getId());
                p.sendMessage(me.minecavern.projects.util.BobTheme.SAGE + "Постоянный 3D-параллелепипед для '" + proj.getDisplayName() + "' " + (on ? me.minecavern.projects.util.BobTheme.EMERALD + "включён." : me.minecavern.projects.util.BobTheme.SAND + "выключен."));
            }
            case "pos1" -> {
                if (!(sender instanceof Player p) || !canCreate(p)) return true;
                plugin.getWorldEditHook().setPos1(p, p.getLocation());
                p.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Точка 1 установлена (" + p.getLocation().getBlockX() + ", " + p.getLocation().getBlockY() + ", " + p.getLocation().getBlockZ() + ").");
            }
            case "pos2" -> {
                if (!(sender instanceof Player p) || !canCreate(p)) return true;
                plugin.getWorldEditHook().setPos2(p, p.getLocation());
                p.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Точка 2 установлена (" + p.getLocation().getBlockX() + ", " + p.getLocation().getBlockY() + ", " + p.getLocation().getBlockZ() + ").");
            }
            case "create" -> {
                if (!(sender instanceof Player p) || !canCreate(p)) return true;
                if (args.length < 3) {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob create <id> <Название проекта>");
                    return true;
                }
                int limit = plugin.getConfig().getInt("settings.max-projects-per-player", 3);
                if (!p.hasPermission("boblitematics.admin") && plugin.getProjectManager().countOwnedBy(p.getUniqueId()) >= limit) {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Вы достигли лимита строительных зон (" + limit + ").");
                    return true;
                }
                BoundingBox3D box = plugin.getWorldEditHook().getSelection(p);
                if (box == null) {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Сначала выделите зону топором WorldEdit (или /bob pos1 и /bob pos2).");
                    return true;
                }
                if (!args[1].matches("^[a-zA-Z0-9_-]{1,32}$")) { p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "ID проекта может содержать только латиницу, цифры, _ и - (от 1 до 32 символов)."); return true; }
                String name = String.join(" ", Arrays.copyOfRange(args, 2, args.length));
                if (plugin.getProjectManager().createProject(args[1], name, box, p)) {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Зона '" + name + "' (" + args[1] + ") создана! Управление: /bob manage " + args[1]);
                } else {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Проект с таким ID уже существует.");
                }
            }
            case "manage" -> {
                if (!(sender instanceof Player p) || args.length < 2) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob manage <id>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[1]);
                if (proj == null) { p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Проект не найден."); return true; }
                plugin.getUiDispatcher().openZoneManager(p, proj);
            }
            case "move" -> {
                if (!(sender instanceof Player p) || args.length < 5) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob move <id> <dx> <dy> <dz>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[1]);
                if (proj == null || !proj.canManage(p)) {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Проект не найден или у вас нет прав владельца.");
                    return true;
                }
                try {
                    int dx = Integer.parseInt(args[2]);
                    int dy = Integer.parseInt(args[3]);
                    int dz = Integer.parseInt(args[4]);
                    proj.shiftZone(dx, dy, dz);
                if (plugin.getSmartBuildService() != null) plugin.getSmartBuildService().loadGridAsync(proj);
                    plugin.getProjectManager().saveAll();
                    plugin.getProjectManager().scanProject(proj);
                    plugin.getBorderDisplayService().spawnBordersForProject(proj);
                    plugin.getFancyNpcService().spawnOrUpdateNpc(proj);
                    if (plugin.getBulletinBoardService() != null) plugin.getBulletinBoardService().respawnAllSavedBoards();
                    plugin.getWebMapService().refreshAllMaps();
                    Bukkit.getPluginManager().callEvent(new ProjectMoveEvent(proj, dx, dy, dz));
                    if (proj.getLitematic() != null) plugin.getLitematicaSyncService().broadcastProject(proj);
                    p.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Зона, границы, NPC и схема сдвинуты на (" + dx + ", " + dy + ", " + dz + ").");
                } catch (NumberFormatException e) {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "dx, dy, dz должны быть целыми числами.");
                }
            }
            case "cobuilder" -> {
                if (!(sender instanceof Player p) || args.length < 4) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob cobuilder add|remove <id> <ник>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[2]);
                if (proj == null || !proj.canManage(p)) { p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Нет прав или проект не найден."); return true; }
                String nick = args[3].toLowerCase(Locale.ROOT);
                if (args[1].equalsIgnoreCase("add")) {
                    proj.getCoBuilders().add(nick);
                    plugin.getProjectManager().saveAll();
                    p.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Помощник прораба '" + args[3] + "' добавлен в проект " + proj.getId());
                } else if (args[1].equalsIgnoreCase("remove")) {
                    proj.getCoBuilders().remove(nick);
                    plugin.getProjectManager().saveAll();
                    p.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Помощник '" + args[3] + "' удалён из проекта " + proj.getId());
                }
            }
            case "transfer" -> {
                if (!(sender instanceof Player p)) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Команда доступна только игрокам.");
                    return true;
                }
                if (args.length == 2 && args[1].equalsIgnoreCase("confirm")) {
                    PendingTransfer pt = pendingTransfers.remove(p.getUniqueId());
                    if (pt == null || System.currentTimeMillis() > pt.expiresAt()) {
                        p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Нет активного запроса на передачу проекта (или время 60с истекло).");
                        return true;
                    }
                    BuildProject proj = plugin.getProjectManager().getProject(pt.projectId());
                    if (proj == null || !proj.canRadicalManage(p)) {
                        p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Проект не найден или у вас нет прав владельца.");
                        return true;
                    }
                    Player target = Bukkit.getPlayer(pt.targetUuid());
                    if (target == null) {
                        p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Игрок " + pt.targetName() + " вышел с сервера. Передача отменена.");
                        return true;
                    }
                    plugin.getProjectManager().transferOwnership(proj, p, target);
                    return true;
                }
                if (args.length == 2 && args[1].equalsIgnoreCase("cancel")) {
                    if (pendingTransfers.remove(p.getUniqueId()) != null) {
                        p.sendMessage(me.minecavern.projects.util.BobTheme.SLATE + "Передача проекта отменена.");
                    } else {
                        p.sendMessage(me.minecavern.projects.util.BobTheme.SLATE + "Активных запросов на передачу нет.");
                    }
                    return true;
                }
                if (args.length < 3) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob transfer <id проекта> <ник нового Гл. строителя>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[1]);
                if (proj == null) {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Проект '" + args[1] + "' не найден.");
                    return true;
                }
                if (!proj.canRadicalManage(p)) {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Передать проект может только текущий Главный строитель или администратор.");
                    return true;
                }
                Player target = Bukkit.getPlayerExact(args[2]);
                if (target == null) {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Игрок '" + args[2] + "' должен быть онлайн на сервере.");
                    return true;
                }
                if (proj.getOwnerUuid() != null && proj.getOwnerUuid().equals(target.getUniqueId())) {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Игрок " + target.getName() + " уже является Главным строителем этого проекта.");
                    return true;
                }
                pendingTransfers.put(p.getUniqueId(), new PendingTransfer(
                        proj.getId(), target.getUniqueId(), target.getName(), System.currentTimeMillis() + 60_000L));
                p.sendMessage(me.minecavern.projects.util.BobTheme.COPPER + "Подтверждение передачи проекта «" + proj.getDisplayName() + "»:");
                p.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Новый Главный строитель: " + me.minecavern.projects.util.BobTheme.IVORY + target.getName()
                        + me.minecavern.projects.util.BobTheme.SLATE + " (вы останетесь Помощником Гл. строителя).");
                p.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Подтвердить (60с): " + me.minecavern.projects.util.BobTheme.IVORY + "/bob transfer confirm"
                        + me.minecavern.projects.util.BobTheme.SLATE + " | Отмена: " + me.minecavern.projects.util.BobTheme.CORAL + "/bob transfer cancel");
            }
            case "setpurpose" -> {
                if (!(sender instanceof Player p) || args.length < 3) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob setpurpose <id> <Назначение объекта>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[1]);
                if (proj == null || !proj.canManage(p)) { p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Нет прав или проект не найден."); return true; }
                proj.setPurpose(String.join(" ", Arrays.copyOfRange(args, 2, args.length)));
                plugin.getProjectManager().saveAll();
                plugin.getHologramService().updateHologram(proj);
                p.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Назначение объекта обновлено: " + me.minecavern.projects.util.BobTheme.IVORY + proj.getPurpose());
            }
            case "setdesc" -> {
                if (!(sender instanceof Player p) || args.length < 3) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob setdesc <id> <Описание постройки>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[1]);
                if (proj == null || !proj.canManage(p)) { p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Нет прав или проект не найден."); return true; }
                proj.setDescription(String.join(" ", Arrays.copyOfRange(args, 2, args.length)));
                plugin.getProjectManager().saveAll();
                p.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Описание обновлено: " + me.minecavern.projects.util.BobTheme.IVORY + proj.getDescription());
            }
            case "settown" -> {
                if (!(sender instanceof Player p) || args.length < 3) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob settown <id> <Город или Гильдия>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[1]);
                if (proj == null || !proj.canManage(p)) { p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Нет прав или проект не найден."); return true; }
                String town = String.join(" ", Arrays.copyOfRange(args, 2, args.length));
                proj.setLinkedSettlement(town);
                plugin.getProjectManager().saveAll();
                plugin.getWebMapService().refreshAllMaps();
                p.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Проект привязан к: " + town);
            }
            case "addhand" -> {
                if (!(sender instanceof Player p) || args.length < 3) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Возьмите предмет в руку и введите: /bob addhand <id> <кол-во>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[1]);
                if (proj == null || !proj.canManage(p)) { p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Нет прав или проект не найден."); return true; }
                ItemStack hand = p.getInventory().getItemInMainHand();
                String key = plugin.getCustomItemService().identify(hand);
                if (key == null) { p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Возьмите предмет в основную руку."); return true; }
                try {
                    int qty = Integer.parseInt(args[2]);
                    proj.setRequirement(key, qty, hand);
                    plugin.getProjectManager().saveAll();
                    plugin.getProjectManager().scanProject(proj);
                    p.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Добавлено требование: " + key + " x" + qty);
                } catch (NumberFormatException e) {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Количество должно быть целым числом.");
                }
            }
            case "addreq" -> {
                if (!checkAdmin(sender) || args.length < 4) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob addreq <id> <MATERIAL|provider:id> <кол-во>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[1]);
                if (proj == null) { sender.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Проект не найден."); return true; }
                try {
                    int qty = Integer.parseInt(args[3]);
                    if (args[2].contains(":")) {
                        proj.setRequirement(args[2].toLowerCase(Locale.ROOT), qty, null);
                    } else {
                        Material mat = Material.matchMaterial(args[2]);
                        if (mat == null) { sender.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Неизвестный материал: " + args[2]); return true; }
                        proj.setVanillaRequirement(mat, qty);
                    }
                    plugin.getProjectManager().saveAll();
                    plugin.getProjectManager().scanProject(proj);
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Требование обновлено: " + args[2] + " x" + qty);
                } catch (NumberFormatException e) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Количество должно быть целым числом.");
                }
            }
            case "setstorage" -> {
                if (!(sender instanceof Player p) || args.length < 2) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Выделите зону склада WorldEdit и введите: /bob setstorage <id>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[1]);
                BoundingBox3D box = plugin.getWorldEditHook().getSelection(p);
                if (proj == null || !proj.canManage(p) || box == null) {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Проверьте ID проекта, права владельца и выделение WorldEdit.");
                    return true;
                }
                proj.setStorageRegion(box);
                plugin.getProjectManager().saveAll();
                plugin.getProjectManager().scanProject(proj);
                plugin.getBorderDisplayService().spawnBordersForProject(proj);
                p.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Отдельная зона склада привязана к " + proj.getId() + ".");
            }
            case "importwg" -> {
                if (!checkAdmin(sender) || !(sender instanceof Player p) || args.length < 4) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob importwg <id> <wgRegion> <Название>");
                    return true;
                }
                BoundingBox3D box = plugin.getWorldGuardHook().importRegion(p.getWorld(), args[2]);
                if (box == null) { p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Регион WorldGuard '" + args[2] + "' не найден."); return true; }
                String name = String.join(" ", Arrays.copyOfRange(args, 3, args.length));
                if (plugin.getProjectManager().createProject(args[1], name, box, p)) {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Проект '" + name + "' импортирован из WorldGuard " + args[2] + "!");
                } else {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Проект с таким ID уже существует.");
                }
            }
            case "hologram" -> {
                if (!(sender instanceof Player p) || args.length < 2) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob hologram <id>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[1]);
                if (proj == null || !proj.canManage(p)) { p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Нет прав или проект не найден."); return true; }
                plugin.getHologramService().spawnOrMoveHologram(proj, p.getLocation().add(0, 2.2, 0));
                p.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "3D-голограмма проекта '" + proj.getDisplayName() + "' установлена!");
            }
            case "profile" -> {
                if (sender instanceof Player p) plugin.getGuiManager().openPlayerProfileMenu(p);
            }
            case "vault" -> {
                if (!(sender instanceof Player p) || args.length < 3 || !args[1].equalsIgnoreCase("set")) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob vault set <id> (глядя на сундук/бочку)");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[2]);
                if (proj == null || !proj.canManage(p)) { p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Нет прав или проект не найден."); return true; }
                plugin.getVanillaEconomyService().bindEscrowSafe(proj, p, p.getTargetBlockExact(6));
            }
            case "trust" -> {
                if (!(sender instanceof Player p) || args.length < 4) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob trust <id> <ник> <APPRENTICE|TRUSTED|MASTER>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[1]);
                if (proj == null || !proj.canManage(p)) { p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Нет прав или проект не найден."); return true; }
                try {
                    TrustLevel lvl = TrustLevel.valueOf(args[3].toUpperCase(Locale.ROOT));
                    proj.setTrustLevel(args[2], lvl);
                    proj.addJournalEntry("SECURITY", p.getName() + " установил доверие " + args[2] + " → " + ChatColor.stripColor(lvl.getDisplay()));
                    plugin.getProjectManager().saveAll();
                    p.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "Уровень доверия для " + args[2] + ": " + lvl.getDisplay());
                } catch (IllegalArgumentException e) {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Доступные уровни: APPRENTICE, TRUSTED, MASTER");
                }
            }
            case "storage" -> {
                if (!(sender instanceof Player p)) return true;
                if (args.length < 2) {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.COPPER + "Команды Умного склада (/bob storage):");
                    p.sendMessage(me.minecavern.projects.util.BobTheme.SAND + " /bob storage <id>" + me.minecavern.projects.util.BobTheme.SLATE + " — открыть меню категорий и склада");
                    p.sendMessage(me.minecavern.projects.util.BobTheme.SAND + " /bob storage debug <id>" + me.minecavern.projects.util.BobTheme.SLATE + " — вкл/выкл подсветку рядов и конфликтов");
                    p.sendMessage(me.minecavern.projects.util.BobTheme.SAND + " /bob storage mark <id> <категория>" + me.minecavern.projects.util.BobTheme.SLATE + " — выдать Жезл склада");
                    p.sendMessage(me.minecavern.projects.util.BobTheme.SAND + " /bob storage settings <id>" + me.minecavern.projects.util.BobTheme.SLATE + " — настройки с ползунками (новое меню)");
                    p.sendMessage(me.minecavern.projects.util.BobTheme.SAND + " /bob storage cat <id>" + me.minecavern.projects.util.BobTheme.SLATE + " — создать категорию (новое меню)");
                    return true;
                }
                String subAct = args[1].toLowerCase(Locale.ROOT);
                if (subAct.equals("debug") && args.length >= 3) {
                    BuildProject proj = plugin.getProjectManager().getProject(args[2]);
                    if (proj != null && plugin.getSmartStorageService().canConfigureStorage(proj, p)) {
                        plugin.getStorageDebugVisualizer().toggle(p, proj);
                    } else p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Нет прав или проект не найден.");
                } else if ((subAct.equals("mark") || subAct.equals("wand")) && args.length >= 3) {
                    BuildProject proj = plugin.getProjectManager().getProject(args[2]);
                    String catName = args.length >= 4 ? String.join(" ", Arrays.copyOfRange(args, 3, args.length)) : "Стройка";
                    if (proj != null && plugin.getSmartStorageService().canConfigureStorage(proj, p)) {
                        plugin.getSmartStorageService().giveStorageWand(p, proj, catName);
                    } else p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Нет прав или проект не найден.");
                } else if (subAct.equals("settings") && args.length >= 3) {
                    BuildProject proj = plugin.getProjectManager().getProject(args[2]);
                    if (proj != null && proj.canManage(p)) plugin.getModernDialogService().openStorageSettingsDialog(p, proj);
                    else p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Нет прав или проект не найден.");
                } else if (subAct.equals("cat") && args.length >= 3) {
                    BuildProject proj = plugin.getProjectManager().getProject(args[2]);
                    if (proj != null && proj.canManage(p)) plugin.getModernDialogService().openCreateCategoryDialog(p, proj);
                    else p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Нет прав или проект не найден.");
                } else {
                    BuildProject proj = plugin.getProjectManager().getProject(args[1]);
                    if (proj != null) plugin.getGuiManager().openStorageHubMenu(p, proj);
                    else p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Проект '" + args[1] + "' не найден.");
                }
            }
            case "board" -> {
                if (!(sender instanceof Player p) || args.length < 3) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob board move|spawn|remove <id>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[2]);
                if (proj == null || !proj.canManage(p)) { p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Нет прав или проект не найден."); return true; }
                switch (args[1].toLowerCase(Locale.ROOT)) {
                    case "move" -> {
                        plugin.getBulletinBoardService().moveBoardToPlayer(proj, p);
                        p.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "Доска записок проекта «" + proj.getDisplayName() + "» перенесена на вашу позицию!");
                    }
                    case "spawn" -> {
                        plugin.getBulletinBoardService().spawnDefaultNearNpc(proj);
                        p.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "Доска записок установлена рядом с NPC проекта «" + proj.getDisplayName() + "»!");
                    }
                    case "remove" -> {
                        plugin.getBulletinBoardService().removeBoard(proj.getId());
                        proj.setBoardLocation(null);
                        plugin.getProjectManager().saveAll();
                        p.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAND + "Доска записок проекта удалена.");
                    }
                    default -> sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob board move|spawn|remove <id>");
                }
            }
            case "npc" -> {
                if (!(sender instanceof Player p) || args.length < 3) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob npc spawn <id> | /bob npc remove <id>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[2]);
                if (proj == null || !proj.canManage(p)) { p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Нет прав или проект не найден."); return true; }
                if (args[1].equalsIgnoreCase("spawn")) {
                    plugin.getFancyNpcService().spawnOrUpdateNpc(proj);
                    p.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "FancyNPC для зоны '" + proj.getId() + "' создан у угла постройки!");
                } else if (args[1].equalsIgnoreCase("remove")) {
                    plugin.getFancyNpcService().removeNpc(proj.getId());
                    p.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "FancyNPC зоны удалён.");
                } else {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob npc spawn <id> | /bob npc remove <id>");
                }
            }
            case "setreward" -> {
                if (!checkAdmin(sender) || args.length < 3) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob setreward <id> <сумма>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[1]);
                if (proj == null) { sender.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Проект не найден."); return true; }
                try {
                    double val = Double.parseDouble(args[2]);
                    if (!Double.isFinite(val) || val < 0 || val > 1_000_000_000.0) {
                        sender.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Введите корректную сумму от 0 до 1 000 000 000.");
                        return true;
                    }
                    proj.setRewardPool(val);
                    plugin.getProjectManager().saveAll();
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Призовой фонд проекта " + proj.getId() + ": " + (long) val + " " + plugin.getCurrencyName());
                } catch (NumberFormatException e) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Сумма должна быть числом.");
                }
            }
            case "resourcepack" -> {
                if (!checkAdmin(sender)) return true;
                try {
                    Path rp = plugin.getResourcePackGenerator().generateAll();
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Ресурспак границ и конфиг CraftEngine сгенерированы в: " + rp);
                } catch (Exception e) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Ошибка генерации ресурспака: " + e.getMessage());
                }
            }
            case "top" -> handleTop(sender, args);
            case "schematic" -> handleSchematic(sender, args);
            case "constructor" -> handleConstructor(sender, args);
            case "fund" -> handleFund(sender, args);
            case "team" -> handleTeam(sender, args);
            case "supply" -> handleSupply(sender, args);
            case "claim" -> {
                if (!(sender instanceof Player p)) return true;
                int given = plugin.getPrizePoolService().claimAllFor(p);
                if (given > 0) {
                    p.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "Вы забрали " + given + " призовых предметов!");
                } else {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.SLATE + "У вас пока нет невостребованных призов.");
                }
            }
            case "prizes" -> {
                if (!(sender instanceof Player p) || args.length < 2) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob prizes <projectId>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[1]);
                if (proj != null) plugin.getGuiManager().openPrizePoolHub(p, proj, proj.canManage(p));
            }
            case "gallery" -> { if (sender instanceof Player p) plugin.getGuiManager().openGalleryMenu(p); }
            case "league" -> handleLeague(sender, args);
            case "guild" -> handleGuild(sender, args);
            case "priority" -> handlePriority(sender, args);
            case "sprint", "pquest" -> handleProgressQuest(sender, args);
            case "admin" -> { if (sender instanceof Player p && checkAdmin(p)) plugin.getGuiManager().openAdminMenu(p); }
            case "rep", "qtop" -> {
                String owner = args.length >= 2 ? args[1] : sender.getName();
                if (sender instanceof Player p) {
                    plugin.getGuiManager().openOwnerQuestLeaderboard(p, owner, "");
                } else {
                    int r = 1;
                    for (QuestPointsEntry e : plugin.getBuilderQuestService().getOwnerLeaderboard(owner, 30)) {
                        sender.sendMessage("#" + r++ + " " + e.getPlayerName() + " — " + e.getTotalPoints() + " pts");
                    }
                }
            }
            case "quest" -> handleQuest(sender, args);
            case "complete" -> {
                if (!(sender instanceof Player p) || args.length < 2) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob complete <id>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[1]);
                if (proj != null && proj.canRadicalManage(p)) {
                    plugin.getProjectManager().completeProject(proj);
                    p.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Проект '" + proj.getDisplayName() + "' завершён!");
                } else {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Нет прав или проект не найден.");
                }
            }
            case "delete" -> {
                if (!(sender instanceof Player p) || args.length < 2) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob delete <id>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[1]);
                if (proj != null && proj.canRadicalManage(p)) {
                    plugin.getProjectManager().deleteProject(proj.getId());
                    p.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Проект удалён.");
                } else {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Нет прав или проект не найден.");
                }
            }
            case "replace" -> handleReplace(sender, args);
            case "reload" -> {
                if (!checkAdmin(sender)) return true;
                plugin.reloadConfig();
                if (plugin.getLangService() != null) plugin.getLangService().reload();
                plugin.getLitematicaSyncService().clearCache();
                plugin.getProjectManager().loadAll();
                plugin.getQuestManager().loadTemplates();
                plugin.getWebMapService().refreshAllMaps();
                if (plugin.getSmartBuildService() != null) plugin.getSmartBuildService().reloadAllGridsAsync();
                if (plugin.getWebApiService() != null) plugin.getWebApiService().refreshNow();
                sender.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "Конфиги, локализация, проекты, сетки схем и кэш перезагружены.");
            }
            default -> sendHelp(sender, 1);
        }
        return true;
    }

    private void handleReplace(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Команда доступна только игрокам.");
            return;
        }
        if (args.length >= 3 && args[1].equalsIgnoreCase("list")) {
            BuildProject project = plugin.getProjectManager().getProject(args[2]);
            if (project == null) {
                player.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Проект не найден.");
                return;
            }
            if (!project.canManage(player)) {
                player.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Нет прав на управление этим проектом.");
                return;
            }
            if (project.getPlaceholderMappings().isEmpty()) {
                player.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Замены блоков не настроены.");
                return;
            }
            player.sendMessage(me.minecavern.projects.util.BobTheme.COPPER + "Замены блоков «" + project.getDisplayName() + "»:");
            project.getPlaceholderMappings().forEach((material, customKey) ->
                    player.sendMessage(me.minecavern.projects.util.BobTheme.SLATE + " • " + material.name()
                            + " -> " + me.minecavern.projects.util.BobTheme.EMERALD + customKey));
            return;
        }
        if (args.length < 4) {
            player.sendMessage(me.minecavern.projects.util.BobTheme.SAND
                    + "Использование: /bob replace <проект> <ванильный_блок> <craftengine:блок>");
            player.sendMessage(me.minecavern.projects.util.BobTheme.SLATE
                    + "Или: /bob replace list <проект>");
            return;
        }
        if ((args.length - 2) % 2 != 0) {
            player.sendMessage(me.minecavern.projects.util.BobTheme.SAND
                    + "Использование: /bob replace <проект> <ванильный_блок> <craftengine:блок> [<ванильный_блок> <craftengine:блок> ...]");
            return;
        }
        BuildProject project = plugin.getProjectManager().getProject(args[1]);
        if (project == null) {
            player.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Проект не найден.");
            return;
        }
        if (!project.canManage(player)) {
            player.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Нет прав на управление этим проектом.");
            return;
        }
        int applied = 0;
        for (int i = 2; i + 1 < args.length; i += 2) {
            Material placeholder = Material.matchMaterial(args[i]);
            if (placeholder == null || placeholder.isAir() || !placeholder.isBlock()) {
                player.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Неизвестный ванильный блок: " + args[i]);
                continue;
            }
            String customKey = normalizeCustomKey(args[i + 1]);
            project.setPlaceholderMapping(placeholder, customKey);
            applied++;
        }
        if (applied == 0) {
            player.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Замены не сохранены.");
            return;
        }
        plugin.getProjectManager().saveAll();
        plugin.getProjectManager().scanProject(project);
        player.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Сохранено замен: " + applied
                + " для проекта «" + project.getDisplayName() + "».");
    }

    private String normalizeCustomKey(String raw) {
        String key = raw.toLowerCase(Locale.ROOT);
        if (!key.contains(":")) return "craftengine:minecavern:" + key;
        if (!key.startsWith("craftengine:")) return "craftengine:" + key;
        return key;
    }

    private void handleTop(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob top <id> | /bob top sync <id>");
            return;
        }
        if (args[1].equalsIgnoreCase("sync")) {
            if (!checkAdmin(sender) || args.length < 3) {
                sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob top sync <id>");
                return;
            }
            BuildProject proj = plugin.getProjectManager().getProject(args[2]);
            if (proj == null) { sender.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Проект не найден."); return; }
            sender.sendMessage(me.minecavern.projects.util.BobTheme.SAGE + "[CoreProtect] Синхронизация статистики зоны " + proj.getId() + "...");
            plugin.getCoreProtectHook().syncProjectStatsAsync(proj, count ->
                    sender.sendMessage(count < 0 ? me.minecavern.projects.util.BobTheme.CORAL + "[CoreProtect] API недоступен."
                            : me.minecavern.projects.util.BobTheme.EMERALD + "[CoreProtect] Готово! Строителей: " + count));
            return;
        }
        BuildProject proj = plugin.getProjectManager().getProject(args[1]);
        if (proj == null) { sender.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Проект не найден."); return; }
        if (sender instanceof Player p) plugin.getUiDispatcher().openTop30Builders(p, proj);
    }

    private void handleSchematic(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sendSchematicHelp(sender);
            return;
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        if (action.equals("list")) {
            List<String> files = listSchematicFiles();
            if (files.isEmpty()) {
                sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Папка plugins/Bob Litematics/schematics/ пуста.");
                sender.sendMessage(me.minecavern.projects.util.BobTheme.SLATE + "Положите .litematic туда или загрузите с клиента через /mclitematica!");
            } else {
                sender.sendMessage(me.minecavern.projects.util.BobTheme.ROSE + "Файлы в schematics/ (" + files.size() + "): " + me.minecavern.projects.util.BobTheme.IVORY + String.join(", ", files));
            }
            return;
        }

        if (args.length < 3) {
            sendSchematicHelp(sender);
            return;
        }
        BuildProject proj = plugin.getProjectManager().getProject(args[2]);
        if (proj == null) {
            sender.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Проект '" + args[2] + "' не найден.");
            return;
        }
        if (sender instanceof Player p && !proj.canManage(p) && !p.hasPermission("boblitematics.upload") && !p.hasPermission("minecavern.projects.upload")) {
            p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Недостаточно прав для изменения схемы этого проекта.");
            return;
        }

        switch (action) {
            case "bind" -> {
                if (args.length < 4) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob schematic bind <id> <file.litematic> [rotation] [mirror]");
                    return;
                }
                Path file = plugin.getLitematicaSyncService().resolveSchematic(args[3]);
                if (!Files.isRegularFile(file)) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Файл не найден: plugins/Bob Litematics/schematics/" + args[3]);
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.SLATE + "Проверьте список файлов командой /bob schematic list");
                    return;
                }
                BoundingBox3D b = proj.getBuildRegion();
                String rot = args.length >= 5 ? args[4].toUpperCase(Locale.ROOT) : "NONE";
                String mir = args.length >= 6 ? args[5].toUpperCase(Locale.ROOT) : "NONE";
                proj.setLitematic(new LitematicPlacementInfo(args[3], b.getWorldName(), b.getMinX(), b.getMinY(), b.getMinZ(), rot, mir));
                if (plugin.getSmartBuildService() != null) plugin.getSmartBuildService().loadGridAsync(proj);
                plugin.getProjectManager().saveAll();
                plugin.getLitematicaSyncService().broadcastProject(proj);
                sender.sendMessage(me.minecavern.projects.util.BobTheme.ROSE + "Схема '" + args[3] + "' привязана к '" + proj.getId() + "' и разослана игрокам!");
                sender.sendMessage(me.minecavern.projects.util.BobTheme.SLATE + "Подсказка: введите /bob schematic scan " + proj.getId() + ", чтобы авто-загрузить список нужных блоков.");
            }
            case "scan" -> {
                if (proj.getLitematic() == null) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "К проекту ещё не привязана схема. Сначала выполните /bob schematic bind " + proj.getId() + " <файл>");
                    return;
                }
                try {
                    Map<Material, Integer> mats = LitematicParser.parseMaterialCounts(
                            plugin.getLitematicaSyncService().resolveSchematic(proj.getLitematic().getFileName()));
                    proj.replaceVanillaRequirements(mats);
                    plugin.getProjectManager().saveAll();
                    plugin.getProjectManager().scanProject(proj);
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Из .litematic автоматически загружено " + mats.size() + " типов блоков!");
                } catch (Exception e) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Ошибка разбора .litematic: " + e.getMessage());
                }
            }
            case "history" -> {
                if (proj.getSchematicHistory().isEmpty()) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.SLATE + "История версий схем для '" + proj.getId() + "' пока пуста.");
                    return;
                }
                sender.sendMessage(me.minecavern.projects.util.BobTheme.ROSE + "=== История .litematic для " + proj.getId() + " ===");
                for (SchematicVersion sv : proj.getSchematicHistory()) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "v" + sv.getVersion() + me.minecavern.projects.util.BobTheme.SLATE + " | " + sv.getTimestamp()
                            + " | " + me.minecavern.projects.util.BobTheme.IVORY + sv.getUploadedBy()
                            + me.minecavern.projects.util.BobTheme.SLATE + " | SHA:" + sv.getShortHash()
                            + " | " + (sv.isApproved() ? me.minecavern.projects.util.BobTheme.EMERALD + "УТВЕРЖДЕНА" : me.minecavern.projects.util.BobTheme.CORAL + "ОЖИДАЕТ"));
                }
            }
            case "approve" -> {
                if (!(sender instanceof Player p) || !proj.canApproveSchematic(p)) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Утверждать схемы может только архитектор (владелец) или админ.");
                    return;
                }
                if (!plugin.getSchematicVersionService().approveLatestPending(proj, p)) {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.SLATE + "Нет ожидающих утверждения версий схемы.");
                }
            }
            case "rollback" -> {
                if (!(sender instanceof Player p) || !proj.canApproveSchematic(p) || args.length < 4) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob schematic rollback <id> <номерВерсии>");
                    return;
                }
                try {
                    int ver = Integer.parseInt(args[3].replace("v", "").replace("V", ""));
                    if (!plugin.getSchematicVersionService().rollbackToVersion(proj, ver, p)) {
                        p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Версия v" + ver + " не найдена.");
                    }
                } catch (NumberFormatException e) {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Укажите номер версии (например: 1).");
                }
            }
            case "clear" -> {
                proj.setLitematic(null);
                if (plugin.getSmartBuildService() != null) plugin.getSmartBuildService().invalidateGrid(proj.getId());
                plugin.getProjectManager().saveAll();
                plugin.getLitematicaSyncService().broadcastRemoval(proj.getId());
                sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Схема отвязана от проекта '" + proj.getId() + "'.");
            }
            default -> sendSchematicHelp(sender);
        }
    }

    private void sendSchematicHelp(CommandSender s) {
        s.sendMessage(me.minecavern.projects.util.BobTheme.ROSE + "=== Управление Litematica-схемами ===");
        s.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "/bob schematic list" + me.minecavern.projects.util.BobTheme.SLATE + " — список .litematic файлов на сервере");
        s.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "/bob schematic bind <id> <файл.litematic> [rotation] [mirror]" + me.minecavern.projects.util.BobTheme.SLATE + " — привязать схему");
        s.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "/bob schematic scan <id>" + me.minecavern.projects.util.BobTheme.SLATE + " — авто-подсчёт нужных блоков из схемы");
        s.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "/bob schematic clear <id>" + me.minecavern.projects.util.BobTheme.SLATE + " — убрать схему с проекта");
        s.sendMessage(me.minecavern.projects.util.BobTheme.SAGE + "С клиента (Fabric мод): " + me.minecavern.projects.util.BobTheme.IVORY + "/mclitematica" + me.minecavern.projects.util.BobTheme.SLATE + " (GUI) или " + me.minecavern.projects.util.BobTheme.IVORY + "/mclitematica push <id>");
    }

    private void handleConstructor(CommandSender sender, String[] args) {
        if (!checkAdmin(sender)) return;
        if (!plugin.getConstructorHook().isAvailable()) {
            sender.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Плагин Constructor не установлен на сервере.");
            return;
        }
        if (args.length < 3) {
            sender.sendMessage(me.minecavern.projects.util.BobTheme.COPPER + "=== Интеграция Constructor ===");
            sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "/bob constructor import <projectId> <schematic>" + me.minecavern.projects.util.BobTheme.SLATE + " — импорт материалов из схемы Constructor");
            sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "/bob constructor link <projectId> <npcId> <schematic>" + me.minecavern.projects.util.BobTheme.SLATE + " — привязать Citizens NPC-строителя");
            sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "/bob constructor build <projectId>" + me.minecavern.projects.util.BobTheme.SLATE + " — запустить постройку привязанным NPC");
            return;
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        BuildProject proj = plugin.getProjectManager().getProject(args[2]);
        if (proj == null) { sender.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Проект не найден."); return; }

        switch (action) {
            case "import" -> {
                if (args.length < 4) return;
                Map<Material, Integer> mats = plugin.getConstructorHook().importMaterialsFromSchematic(args[3]);
                if (mats.isEmpty()) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Схема Constructor '" + args[3] + "' не найдена или пуста.");
                    return;
                }
                proj.replaceVanillaRequirements(mats);
                plugin.getProjectManager().saveAll();
                plugin.getProjectManager().scanProject(proj);
                sender.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Из схемы Constructor импортировано " + mats.size() + " типов блоков!");
            }
            case "link" -> {
                if (args.length < 5) return;
                try { proj.setConstructorNpcId(Integer.parseInt(args[3])); } catch (NumberFormatException e) { sender.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "ID NPC должен быть целым числом."); return; }
                proj.setConstructorSchematic(args[4]);
                plugin.getProjectManager().saveAll();
                sender.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Citizens NPC #" + args[3] + " и схема '" + args[4] + "' привязаны к проекту " + proj.getId());
            }
            case "build" -> {
                if (proj.getConstructorNpcId() < 0 || proj.getConstructorSchematic() == null) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Сначала привяжите NPC через /bob constructor link <id> <npcId> <schematic>");
                    return;
                }
                Player p = sender instanceof Player pl ? pl : null;
                boolean ok = plugin.getConstructorHook().startNpcBuild(proj.getConstructorNpcId(), proj.getConstructorSchematic(), p);
                sender.sendMessage(ok ? me.minecavern.projects.util.BobTheme.EMERALD + "NPC-строитель Constructor запущен!" : me.minecavern.projects.util.BobTheme.CORAL + "Не удалось запустить NPC-строителя.");
            }
        }
    }

    private void handleFund(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p) || args.length < 3) {
            sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob fund <projectId> <сумма>");
            return;
        }
        BuildProject proj = plugin.getProjectManager().getProject(args[1]);
        if (proj == null) { p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Проект не найден."); return; }
        if (plugin.getEconomy() == null) { p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Экономика Vault не подключена."); return; }
        try {
            double amt = Double.parseDouble(args[2]);
            if (!Double.isFinite(amt) || amt < 1.0 || amt > 1_000_000_000.0) { p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Сумма должна быть числом от 1 до 1 000 000 000."); return; }
            if (!plugin.getEconomy().has(p, amt)) { p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Недостаточно средств на балансе."); return; }
            plugin.getEconomy().withdrawPlayer(p, amt);
            proj.addEscrowDeposit(p.getUniqueId(), amt);
            plugin.getSeasonLeagueService().recordFundContribution(p.getName(), amt);
            plugin.getProjectManager().saveAll();
            Bukkit.broadcastMessage(me.minecavern.projects.util.BobTheme.COPPER + "[Фонд проекта] " + me.minecavern.projects.util.BobTheme.IVORY + p.getName()
                    + me.minecavern.projects.util.BobTheme.SAND + " внёс " + me.minecavern.projects.util.BobTheme.EMERALD + (long) amt + " " + plugin.getCurrencyName() + " "
                    + me.minecavern.projects.util.BobTheme.SLATE + "в эскроу «" + proj.getDisplayName() + "» (всего: " + (int) proj.getRewardPool() + ").");
        } catch (NumberFormatException e) {
            p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Введите корректную сумму.");
        }
    }

    private void handleTeam(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p) || args.length < 3) {
            sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob team add <id> <ник> <ASSISTANT|FOREMAN|SUPPLIER|BUILDER> | remove <id> <ник> | list <id>");
            return;
        }
        String act = args[1].toLowerCase(Locale.ROOT);
        BuildProject proj = plugin.getProjectManager().getProject(args[2]);
        if (proj == null) { p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Проект не найден."); return; }

        if (act.equals("list")) {
            p.sendMessage(me.minecavern.projects.util.BobTheme.COPPER + "=== Бригада «" + proj.getDisplayName() + "» ===");
            p.sendMessage(me.minecavern.projects.util.BobTheme.COPPER + " • " + proj.getOwnerName() + " — " + ProjectRole.OWNER.getDisplay());
            for (Map.Entry<String, ProjectRole> e : proj.getTeamRoles().entrySet()) {
                p.sendMessage(me.minecavern.projects.util.BobTheme.IVORY + " • " + e.getKey() + " — " + e.getValue().getDisplay());
            }
            return;
        }
        if (!proj.canManage(p)) { p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Управлять бригадой может только архитектор или прораб."); return; }
        if (act.equals("add") && args.length >= 5) {
            try {
                ProjectRole role = ProjectRole.valueOf(args[4].toUpperCase(Locale.ROOT));
                if (role == ProjectRole.OWNER) { p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Для передачи владельца используйте /bob transfer."); return; }
                proj.getTeamRoles().put(args[3].toLowerCase(Locale.ROOT), role);
                plugin.getProjectManager().saveAll();
                p.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Игрок " + args[3] + " добавлен в бригаду с ролью " + role.getDisplay());
            } catch (IllegalArgumentException e) {
                p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Доступные роли: ASSISTANT, FOREMAN, SUPPLIER, BUILDER");
            }
        } else if (act.equals("remove") && args.length >= 4) {
            proj.getTeamRoles().remove(args[3].toLowerCase(Locale.ROOT));
            plugin.getProjectManager().saveAll();
            p.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Игрок " + args[3] + " удалён из бригады.");
        }
    }

    private void handleSupply(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p) || args.length < 3) {
            sender.sendMessage(me.minecavern.projects.util.BobTheme.COPPER + "=== Биржа поставок ===");
            sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "/bob supply list <id>" + me.minecavern.projects.util.BobTheme.SLATE + " — открыть GUI заявок");
            sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "/bob supply request <id> <MATERIAL|hand> <кол-во> [награда]" + me.minecavern.projects.util.BobTheme.SLATE + " — создать заявку (из фонда)");
            sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "/bob supply take <id> <orderId>" + me.minecavern.projects.util.BobTheme.SLATE + " — взять заявку");
            sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "/bob supply cancel <id> <orderId>" + me.minecavern.projects.util.BobTheme.SLATE + " — отменить заявку");
            return;
        }
        String act = args[1].toLowerCase(Locale.ROOT);
        BuildProject proj = plugin.getProjectManager().getProject(args[2]);
        if (proj == null) { p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Проект не найден."); return; }

        switch (act) {
            case "list" -> plugin.getGuiManager().openSupplyMenu(p, proj);
            case "take" -> {
                if (args.length < 4) return;
                plugin.getSupplyExchangeService().claimOrder(proj, p, args[3]);
            }
            case "cancel" -> {
                if (!proj.canCreateSupplyRequest(p) || args.length < 4) return;
                boolean ok = plugin.getSupplyExchangeService().cancelOrder(proj, args[3]);
                p.sendMessage(ok ? me.minecavern.projects.util.BobTheme.SAND + "Заявка отменена." : me.minecavern.projects.util.BobTheme.CORAL + "Заявка не найдена.");
            }
            case "request" -> {
                if (!proj.canCreateSupplyRequest(p) || args.length < 5) {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Нет прав или неверные аргументы.");
                    return;
                }
                String itemKey;
                if (args[3].equalsIgnoreCase("hand")) {
                    itemKey = plugin.getCustomItemService().identify(p.getInventory().getItemInMainHand());
                    if (itemKey == null) { p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Возьмите предмет в руку."); return; }
                } else {
                    itemKey = args[3].contains(":") ? args[3].toLowerCase(Locale.ROOT) : ("vanilla:" + args[3].toUpperCase(Locale.ROOT));
                }
                int qty;
                double reward;
                try {
                    qty = Integer.parseInt(args[4]);
                    reward = args.length >= 6 ? Double.parseDouble(args[5]) : 0.0;
                    if (qty < 1 || qty > 1_000_000 || !Double.isFinite(reward) || reward < 0 || reward > 1_000_000_000.0) {
                        p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Укажите корректное количество (1..1000000) и награду (>= 0).");
                        return;
                    }
                } catch (NumberFormatException e) {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Количество и награда должны быть числами.");
                    return;
                }
                plugin.getSupplyExchangeService().createOrder(proj, p, itemKey, qty, reward);
            }
        }
    }


    private void handleGuild(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Команда доступна только игрокам.");
            return;
        }
        String sub = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "projects";
        switch (sub) {
            case "projects", "list" -> {
                String guildName = null;
                if (args.length >= 3) {
                    guildName = String.join(" ", Arrays.copyOfRange(args, 2, args.length));
                } else {
                    var info = plugin.getTownGuildHook().getPlayerGuild(p);
                    if (info != null) guildName = info.name();
                }
                if (guildName == null || guildName.isBlank()) {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Вы не состоите в гильдии. Укажите название: /bob guild projects <название> или откройте рейтинг /bob guild top");
                    return;
                }
                plugin.getGuiManager().openGuildProjectsMenu(p, guildName, 0);
            }
            case "top", "leaderboard" -> plugin.getGuiManager().openGuildLeaderboardMenu(p);
            case "link" -> {
                if (args.length < 3) {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob guild link <id проекта>");
                    return;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[2]);
                if (proj == null || !proj.canManage(p)) { p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Нет прав или проект не найден."); return; }
                var info = plugin.getTownGuildHook().getPlayerGuild(p);
                if (info == null) {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Ваша гильдия не обнаружена (" + plugin.getTownGuildHook().getActiveProvidersSummary() + ").");
                    return;
                }
                proj.setLinkedSettlement(info.provider() + ": " + info.name());
                plugin.getProjectManager().saveAll();
                plugin.getWebMapService().refreshAllMaps();
                p.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "Проект «" + proj.getDisplayName()
                        + "» привязан к гильдии " + me.minecavern.projects.util.BobTheme.SAGE + info.name() + me.minecavern.projects.util.BobTheme.SLATE + " (" + info.provider() + ").");
            }
            case "unlink" -> {
                if (args.length < 3) {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob guild unlink <id проекта>");
                    return;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[2]);
                if (proj == null || !proj.canManage(p)) { p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Нет прав или проект не найден."); return; }
                proj.setLinkedSettlement(null);
                proj.setGuildOnly(false);
                plugin.getProjectManager().saveAll();
                plugin.getWebMapService().refreshAllMaps();
                p.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAND + "Проект «" + proj.getDisplayName() + "» отвязан от гильдии.");
            }
            case "only" -> {
                if (args.length < 3) {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob guild only <id проекта>");
                    return;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[2]);
                if (proj == null || !proj.canManage(p)) { p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Нет прав или проект не найден."); return; }
                if (proj.getLinkedSettlement() == null || proj.getLinkedSettlement().isBlank()) {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Сначала привяжите проект к гильдии: /bob guild link " + proj.getId());
                    return;
                }
                proj.setGuildOnly(!proj.isGuildOnly());
                plugin.getProjectManager().saveAll();
                p.sendMessage(plugin.getChatPrefix() + (proj.isGuildOnly()
                        ? me.minecavern.projects.util.BobTheme.COPPER + "Включён режим «Только для гильдии " + me.minecavern.projects.service.TownGuildHook.stripProviderPrefix(proj.getLinkedSettlement()) + "»."
                        : me.minecavern.projects.util.BobTheme.EMERALD + "Режим «Только для гильдии» отключён — вступать могут все."));
            }
            case "inviteall" -> {
                if (args.length < 3) {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob guild inviteall <id проекта>");
                    return;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[2]);
                if (proj == null || !proj.canManage(p)) { p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Нет прав или проект не найден."); return; }
                int added = plugin.getTownGuildHook().inviteEntireGuildToProject(proj, p);
                if (added < 0) {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Вы не состоите в гильдии.");
                } else {
                    p.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "В бригаду проекта «" + proj.getDisplayName()
                            + "» добавлено участников гильдии: " + me.minecavern.projects.util.BobTheme.IVORY + added);
                }
            }
            case "call" -> {
                if (args.length < 3) {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob guild call <id проекта> [сообщение]");
                    return;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[2]);
                if (proj == null || !proj.canManage(p)) { p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Нет прав или проект не найден."); return; }
                if (proj.getLinkedSettlement() == null || proj.getLinkedSettlement().isBlank()) {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Проект не привязан к гильдии.");
                    return;
                }
                String msg = args.length >= 4 ? String.join(" ", Arrays.copyOfRange(args, 3, args.length)) : "";
                int sent = plugin.getTownGuildHook().rallyGuildForProject(proj, p, msg);
                p.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "Созыв гильдии отправлен (" + sent + " онлайн).");
            }
            default -> {
                p.sendMessage(me.minecavern.projects.util.BobTheme.COPPER + "Команды гильдий (/bob guild):");
                p.sendMessage(me.minecavern.projects.util.BobTheme.SAND + " /bob guild projects [название]" + me.minecavern.projects.util.BobTheme.SLATE + " — GUI проектов гильдии");
                p.sendMessage(me.minecavern.projects.util.BobTheme.SAND + " /bob guild top" + me.minecavern.projects.util.BobTheme.SLATE + " — рейтинг гильдий сервера");
                p.sendMessage(me.minecavern.projects.util.BobTheme.SAND + " /bob guild link|unlink <id>" + me.minecavern.projects.util.BobTheme.SLATE + " — привязать/отвязать проект к вашей гильдии");
                p.sendMessage(me.minecavern.projects.util.BobTheme.SAND + " /bob guild only <id>" + me.minecavern.projects.util.BobTheme.SLATE + " — вкл/выкл доступ только для гильдии");
                p.sendMessage(me.minecavern.projects.util.BobTheme.SAND + " /bob guild inviteall <id>" + me.minecavern.projects.util.BobTheme.SLATE + " — добавить всю гильдию в бригаду проекта");
                p.sendMessage(me.minecavern.projects.util.BobTheme.SAND + " /bob guild call <id> [текст]" + me.minecavern.projects.util.BobTheme.SLATE + " — созвать участников гильдии на стройку");
            }
        }
    }

    private void handleLeague(CommandSender sender, String[] args) {
        if (args.length == 1) {
            if (sender instanceof Player p) plugin.getGuiManager().openSeasonLeagueMenu(p);
            return;
        }
        if (args[1].equalsIgnoreCase("reward") && checkAdmin(sender)) {
            plugin.getSeasonLeagueService().distributeSeasonRewards();
        } else if (args[1].equalsIgnoreCase("reset") && checkAdmin(sender)) {
            String name = args.length >= 3 ? String.join(" ", Arrays.copyOfRange(args, 2, args.length)) : "Новый сезон";
            plugin.getSeasonLeagueService().resetSeason(name);
            sender.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "Сезонная лига сброшена! Запущен: " + name);
        }
    }

    private void handlePriority(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p) || args.length < 4) {
            sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob priority <projectId> <MATERIAL> <NORMAL|HIGH|URGENT>");
            return;
        }
        BuildProject proj = plugin.getProjectManager().getProject(args[1]);
        if (proj == null || !proj.canManage(p)) { p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Нет прав или проект не найден."); return; }
        String key = args[2].contains(":") ? args[2].toLowerCase(Locale.ROOT) : ("vanilla:" + args[2].toUpperCase(Locale.ROOT));
        try {
            MaterialPriority prio = MaterialPriority.valueOf(args[3].toUpperCase(Locale.ROOT));
            proj.setMaterialPriority(key, prio);
            plugin.getProjectManager().saveAll();
            p.sendMessage(me.minecavern.projects.util.BobTheme.COPPER + "Приоритет для " + key + " установлен: " + prio.getDisplay());
        } catch (IllegalArgumentException e) {
            p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Доступные приоритеты: NORMAL, HIGH, URGENT");
        }
    }

    private void handleProgressQuest(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p) || args.length < 3) {
            sender.sendMessage(me.minecavern.projects.util.BobTheme.COPPER + "=== Квесты на прогресс стройки (спринты) ===");
            sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "/bob pquest create <id> <HH:mm> <HH:mm> <цель%> [очки]" + me.minecavern.projects.util.BobTheme.SLATE + " — пример: /bob pquest create tavern 16:00 20:00 25 500");
            sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "/bob pquest info <id>" + me.minecavern.projects.util.BobTheme.SLATE + " — статус активного спринта");
            sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "/bob pquest stop <id>" + me.minecavern.projects.util.BobTheme.SLATE + " — отменить спринт");
            return;
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        BuildProject proj = plugin.getProjectManager().getProject(args[2]);
        if (proj == null || !proj.canManage(p)) { p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Нет прав или проект не найден."); return; }

        switch (action) {
            case "create" -> {
                if (args.length < 6) {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob pquest create <id> <HH:mm> <HH:mm> <цель%> [очки]");
                    return;
                }
                try {
                    java.time.LocalTime start = java.time.LocalTime.parse(args[3]);
                    java.time.LocalTime end = java.time.LocalTime.parse(args[4]);
                    double pct = Double.parseDouble(args[5]);
                    int pool = args.length >= 7 ? Integer.parseInt(args[6]) : 500;
                    plugin.getBuilderQuestService().scheduleProgressSprint(proj, start, end, pct, pool);
                } catch (Exception e) {
                    p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Ошибка формата! Время пишите как 16:00 20:00, цель как число (например 25).");
                }
            }
            case "info" -> {
                ProgressSprintQuest q = plugin.getBuilderQuestService().getSprintQuest(proj.getId());
                if (q == null) { p.sendMessage(me.minecavern.projects.util.BobTheme.SLATE + "Для проекта сейчас нет спринта."); return; }
                p.sendMessage(me.minecavern.projects.util.BobTheme.COPPER + "Спринт «" + proj.getDisplayName() + "»: " + q.getStartTime() + "–" + q.getEndTime()
                        + " | Цель: +" + q.getTargetDeltaPercent() + "% | Статус: " + (q.isStarted() ? "ИДЁТ" : "ОЖИДАЕТ"));
            }
            case "stop" -> {
                boolean ok = plugin.getBuilderQuestService().stopProgressSprint(proj.getId());
                p.sendMessage(ok ? me.minecavern.projects.util.BobTheme.SAND + "Спринт прогресса остановлен." : me.minecavern.projects.util.BobTheme.SLATE + "Активного спринта нет.");
            }
        }
    }

    private void handleQuest(CommandSender sender, String[] args) {
        if (!checkAdmin(sender) || args.length < 2) {
            sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob quest start <id> | stop | list");
            return;
        }
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "start" -> {
                if (args.length < 3) { sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob quest start <id>"); return; }
                if (!plugin.getQuestManager().startQuest(args[2])) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Шаблон квеста '" + args[2] + "' не найден в quests.yml.");
                }
            }
            case "stop" -> plugin.getQuestManager().stopQuest(true);
            case "list" -> {
                sender.sendMessage(me.minecavern.projects.util.BobTheme.COPPER + "Шаблоны квестов:");
                for (ServerQuest q : plugin.getQuestManager().getTemplates()) {
                    sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + " - " + q.getId() + me.minecavern.projects.util.BobTheme.SLATE + " (" + q.getName() + ", цель: " + q.getGoal() + ")");
                }
            }
            default -> sender.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "Использование: /bob quest start <id> | stop | list");
        }
    }

    private boolean canCreate(Player p) {
        if (p.hasPermission("boblitematics.create") || p.hasPermission("boblitematics.admin") || p.hasPermission("minecavern.projects.create") || p.hasPermission("minecavern.projects.admin")) return true;
        p.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Нет права boblitematics.create.");
        return false;
    }

    private boolean checkAdmin(CommandSender s) {
        if (s.hasPermission("boblitematics.admin") || s.hasPermission("minecavern.projects.admin")) return true;
        s.sendMessage(me.minecavern.projects.util.BobTheme.CORAL + "Недостаточно прав (требуется boblitematics.admin).");
        return false;
    }

    private void sendHelp(CommandSender s, int page) {
        if (page == 1) {
            s.sendMessage(me.minecavern.projects.util.BobTheme.COPPER + "═══ Bob Litematics — Справка (стр. 1/2: Игроки и Владельцы) ═══");
            s.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "/projects" + me.minecavern.projects.util.BobTheme.SLATE + " — открыть GUI всех зон, материалов, Топ-30 и квестов");
            s.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "/bob top <id>" + me.minecavern.projects.util.BobTheme.SLATE + " — открыть таблицу лидеров Топ-30 строителей зоны");
            s.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "/bob borders" + me.minecavern.projects.util.BobTheme.SLATE + " — скрыть/показать 3D градиентные границы зон у себя");
            s.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "/bob hud" + me.minecavern.projects.util.BobTheme.SLATE + " — вкл/выкл ActionBar/BossBar прогресса при входе в зону");
            s.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "/bob outline <id>" + me.minecavern.projects.util.BobTheme.SLATE + " — подсветить границы проекта частицами на 10 сек");
            s.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "/bob sync" + me.minecavern.projects.util.BobTheme.SLATE + " — заново загрузить активные схемы Litematica в мод");
            s.sendMessage(me.minecavern.projects.util.BobTheme.SAND + "/bob bossbar" + me.minecavern.projects.util.BobTheme.SLATE + " — скрыть/показать BossBar общего квеста");
            s.sendMessage(me.minecavern.projects.util.BobTheme.SAGE + "/bob create <id> <название>" + me.minecavern.projects.util.BobTheme.SLATE + " — создать зону по WorldEdit (или pos1/pos2)");
            s.sendMessage(me.minecavern.projects.util.BobTheme.SAGE + "/bob manage <id>" + me.minecavern.projects.util.BobTheme.SLATE + " — GUI управления зоной (описание, назначение, сдвиг, удаление)");
            s.sendMessage(me.minecavern.projects.util.BobTheme.SAGE + "/bob setdesc <id> <текст>" + me.minecavern.projects.util.BobTheme.SLATE + " / " + me.minecavern.projects.util.BobTheme.SAGE + "/bob setpurpose <id> <текст>");
            s.sendMessage(me.minecavern.projects.util.BobTheme.SAGE + "/bob addhand <id> <кол-во>" + me.minecavern.projects.util.BobTheme.SLATE + " — добавить предмет из руки (ванилла/CraftEngine/IA/Nexo)");
            s.sendMessage(me.minecavern.projects.util.BobTheme.CHARCOAL + "Введите " + me.minecavern.projects.util.BobTheme.IVORY + "/bob help 2" + me.minecavern.projects.util.BobTheme.CHARCOAL + " для команд схем, NPC, квестов и администрирования.");
        } else {
            s.sendMessage(me.minecavern.projects.util.BobTheme.COPPER + "═══ Bob Litematics — Справка (стр. 2/2: Схемы, NPC, Админ) ═══");
            s.sendMessage(me.minecavern.projects.util.BobTheme.ROSE + "/bob schematic list|bind|scan|clear" + me.minecavern.projects.util.BobTheme.SLATE + " — работа с .litematic на сервере");
            s.sendMessage(me.minecavern.projects.util.BobTheme.ROSE + "/mclitematica" + me.minecavern.projects.util.BobTheme.SLATE + " — (клиентский мод) открыть GUI загрузки/переключения схем");
            s.sendMessage(me.minecavern.projects.util.BobTheme.SAGE + "/bob move <id> <dx> <dy> <dz>" + me.minecavern.projects.util.BobTheme.SLATE + " — сдвинуть зону, границы, NPC и Litematica");
            s.sendMessage(me.minecavern.projects.util.BobTheme.SAGE + "/bob setstorage <id>" + me.minecavern.projects.util.BobTheme.SLATE + " — задать отдельную зону склада сундуков");
            s.sendMessage(me.minecavern.projects.util.BobTheme.SAGE + "/bob settown <id> <название>" + me.minecavern.projects.util.BobTheme.SLATE + " — привязать к городу/гильдии");
            s.sendMessage(me.minecavern.projects.util.BobTheme.SAGE + "/bob hologram <id>" + me.minecavern.projects.util.BobTheme.SLATE + " — поставить 3D-голограмму прогресса над собой");
            s.sendMessage(me.minecavern.projects.util.BobTheme.SAGE + "/bob npc spawn|remove <id>" + me.minecavern.projects.util.BobTheme.SLATE + " — создать/удалить FancyNPC у угла зоны");
            s.sendMessage(me.minecavern.projects.util.BobTheme.SAGE + "/bob transfer <id> <ник>" + me.minecavern.projects.util.BobTheme.SLATE + " — передать права владельца зоны");
            s.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "/bob importwg <id> <wgRegion> <название>" + me.minecavern.projects.util.BobTheme.SLATE + " — импорт из WorldGuard");
            s.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "/bob addreq <id> <MATERIAL> <кол-во>" + me.minecavern.projects.util.BobTheme.SLATE + " — добавить материал командой");
            s.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "/bob setreward <id> <сумма>" + me.minecavern.projects.util.BobTheme.SLATE + " — призовой фонд строителям (Vault)");
            s.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "/bob top sync <id>" + me.minecavern.projects.util.BobTheme.SLATE + " — синхронизировать Топ-30 из БД CoreProtect");
            s.sendMessage(me.minecavern.projects.util.BobTheme.EMERALD + "/bob quest start|stop|list" + me.minecavern.projects.util.BobTheme.SLATE + " | " + me.minecavern.projects.util.BobTheme.EMERALD + "/bob resourcepack" + me.minecavern.projects.util.BobTheme.SLATE + " | " + me.minecavern.projects.util.BobTheme.EMERALD + "/bob reload");
        }
    }

    private List<String> listSchematicFiles() {
        Path dir = plugin.getLitematicaSyncService().getSchematicsDir();
        if (!Files.isDirectory(dir)) return List.of();
        try (Stream<Path> s = Files.list(dir)) {
            return s.filter(Files::isRegularFile)
                    .map(p -> p.getFileName().toString())
                    .filter(n -> n.toLowerCase(Locale.ROOT).endsWith(".litematic"))
                    .sorted()
                    .toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        String last = args[args.length - 1].toLowerCase(Locale.ROOT);
        List<String> projectIds = plugin.getProjectManager().getProjects().stream().map(BuildProject::getId).toList();

        if (args.length == 1) {
            List<String> cmds = new ArrayList<>(List.of("help", "gui", "profile", "missing", "radar", "sounds", "respect", "table", "smart", "search", "list", "guild", "in", "top", "rep", "fund", "team", "supply", "claim", "prizes", "gallery", "league", "borders", "hud", "outline", "sync", "bossbar"));
            if (sender.hasPermission("boblitematics.create") || sender.hasPermission("boblitematics.admin")) {
                cmds.addAll(List.of("create", "createcoords", "setcoords", "announce", "manage", "move", "setdesc", "setpurpose", "settown", "setstorage", "storage", "vault", "trust",
                        "addhand", "priority", "sprint", "hologram", "npc", "board", "schematic", "cobuilder", "transfer", "complete", "delete", "pos1", "pos2"));
            }
            if (sender.hasPermission("boblitematics.admin")) {
                cmds.addAll(List.of("addreq", "importwg", "constructor", "setreward", "quest", "resourcepack", "admin", "reload"));
            }
            return filter(cmds, last);
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2) {
            return switch (sub) {
                case "help" -> filter(List.of("1", "2", "admin"), last);
                case "schematic" -> filter(List.of("list", "bind", "scan", "history", "approve", "rollback", "clear"), last);
                case "npc" -> filter(List.of("spawn", "remove"), last);
                case "board" -> filter(List.of("move", "spawn", "remove"), last);
                case "storage" -> {
                    List<String> opts = new ArrayList<>(List.of("debug", "mark", "wand", "settings", "cat"));
                    opts.addAll(projectIds);
                    yield filter(opts, last);
                }
                case "cobuilder" -> filter(List.of("add", "remove"), last);
                case "quest" -> filter(List.of("start", "stop", "list"), last);
                case "sprint", "pquest" -> filter(List.of("create", "info", "stop"), last);
                case "team" -> filter(List.of("add", "remove", "list"), last);
                case "supply" -> filter(List.of("list", "request", "take", "cancel"), last);
                case "league" -> filter(List.of("reward", "reset"), last);
                case "guild" -> filter(List.of("projects", "top", "link", "unlink", "only", "inviteall", "call"), last);
                case "search" -> {
                    Set<String> names = new LinkedHashSet<>();
                    for (BuildProject bp : plugin.getProjectManager().getProjects()) {
                        names.add(ChatColor.stripColor(bp.getDisplayName()));
                        names.add(bp.getId());
                    }
                    yield filter(new ArrayList<>(names), last);
                }
                case "list" -> {
                    Set<String> players = new LinkedHashSet<>();
                    for (Player online : Bukkit.getOnlinePlayers()) players.add(online.getName());
                    for (BuildProject bp : plugin.getProjectManager().getProjects()) {
                        if (bp.getOwnerName() != null && !bp.getOwnerName().equalsIgnoreCase("Server")) {
                            players.add(bp.getOwnerName());
                        }
                        players.addAll(bp.getTeamRoles().keySet());
                    }
                    yield filter(new ArrayList<>(players), last);
                }
                case "rep", "qtop", "respect" -> filter(Bukkit.getOnlinePlayers().stream().map(Player::getName).toList(), last);
                case "table" -> filter(List.of("set"), last);
                case "missing", "smart" -> filter(plugin.getProjectManager().getProjects().stream().map(BuildProject::getId).toList(), last);
                case "constructor" -> filter(List.of("import", "link", "build"), last);
                case "top" -> {
                    List<String> opts = new ArrayList<>(projectIds);
                    if (sender.hasPermission("boblitematics.admin")) opts.add(0, "sync");
                    yield filter(opts, last);
                }
                case "transfer" -> {
                    List<String> opts = new ArrayList<>(projectIds);
                    opts.add(0, "confirm");
                    opts.add(1, "cancel");
                    yield filter(opts, last);
                }
                case "manage", "prizes", "move", "priority", "fund", "setdesc", "setpurpose", "settown", "setstorage", "addhand",
                        "addreq", "outline", "hologram", "setreward", "complete", "delete" -> filter(projectIds, last);
                default -> List.of();
            };
        }

        if (args.length == 3) {
            if (sub.equals("schematic") && List.of("bind", "scan", "history", "approve", "rollback", "clear").contains(args[1].toLowerCase(Locale.ROOT))) {
                return filter(projectIds, last);
            }
            if ((sub.equals("guild") && List.of("link", "unlink", "only", "inviteall", "call").contains(args[1].toLowerCase(Locale.ROOT))) || sub.equals("npc") || sub.equals("board") || sub.equals("storage") || sub.equals("constructor") || sub.equals("cobuilder") || sub.equals("sprint") || sub.equals("pquest") || sub.equals("team") || sub.equals("supply") || (sub.equals("top") && args[1].equalsIgnoreCase("sync"))) {
                return filter(projectIds, last);
            }
            if (sub.equals("quest") && args[1].equalsIgnoreCase("start")) {
                return filter(plugin.getQuestManager().getTemplates().stream().map(ServerQuest::getId).toList(), last);
            }
            if (sub.equals("transfer")) {
                return filter(Bukkit.getOnlinePlayers().stream().map(Player::getName).toList(), last);
            }
            if (sub.equals("addhand") || sub.equals("setreward")) {
                return filter(List.of("64", "128", "256", "512", "1024", "5000"), last);
            }
            if (sub.equals("move")) {
                return filter(List.of("0", "1", "-1", "5", "-5", "10", "-10"), last);
            }
            if (sub.equals("addreq")) {
                return Arrays.stream(Material.values())
                        .filter(Material::isItem)
                        .map(Enum::name)
                        .filter(n -> n.toLowerCase(Locale.ROOT).startsWith(last))
                        .limit(40)
                        .toList();
            }
        }

        if (args.length == 4) {
            if (sub.equals("schematic") && args[1].equalsIgnoreCase("bind")) {
                return filter(listSchematicFiles(), last);
            }
            if (sub.equals("addreq")) {
                return filter(List.of("64", "128", "256", "512", "1024"), last);
            }
            if (sub.equals("move")) {
                return filter(List.of("0", "1", "-1", "5", "-5"), last);
            }
        }

        if (args.length == 5) {
            if (sub.equals("schematic") && args[1].equalsIgnoreCase("bind")) {
                return filter(List.of("NONE", "CLOCKWISE_90", "CLOCKWISE_180", "COUNTERCLOCKWISE_90"), last);
            }
            if (sub.equals("move")) {
                return filter(List.of("0", "1", "-1", "5", "-5"), last);
            }
        }

        if (args.length == 6 && sub.equals("schematic") && args[1].equalsIgnoreCase("bind")) {
            return filter(List.of("NONE", "LEFT_RIGHT", "FRONT_BACK"), last);
        }

        return List.of();
    }

    private List<String> filter(List<String> list, String prefix) {
        return list.stream().filter(s -> s.toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
    }
}
