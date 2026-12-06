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
            sender.sendMessage(plugin.getChatPrefix() + ChatColor.RED + "Не удалось выполнить команду. Проверьте аргументы (/bob help).");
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
                    sender.sendMessage(ChatColor.YELLOW + "Использование: /bob in <значение для активного действия GUI>");
                    return true;
                }
                String value = String.join(" ", Arrays.copyOfRange(args, 1, args.length));
                if (!plugin.getGuiManager().handleContextInput(p, value)) {
                    p.sendMessage(ChatColor.GRAY + "Сейчас нет активного запроса ввода из GUI.");
                }
            }
            case "createcoords" -> {
                if (!(sender instanceof Player p) || !canCreate(p)) return true;
                if (args.length < 9) {
                    p.sendMessage(ChatColor.YELLOW + "Использование: /bob createcoords <id> <x1> <y1> <z1> <x2> <y2> <z2> <Название>");
                    return true;
                }
                try {
                    BoundingBox3D box = new BoundingBox3D(p.getWorld().getName(),
                            Integer.parseInt(args[2]), Integer.parseInt(args[3]), Integer.parseInt(args[4]),
                            Integer.parseInt(args[5]), Integer.parseInt(args[6]), Integer.parseInt(args[7]));
                    String name = String.join(" ", Arrays.copyOfRange(args, 8, args.length));
                    if (plugin.getProjectManager().createProject(args[1], name, box, p)) {
                        p.sendMessage(ChatColor.GREEN + "Проект '" + name + "' создан по координатам!");
                    } else p.sendMessage(ChatColor.RED + "Проект с таким ID уже существует.");
                } catch (NumberFormatException e) {
                    p.sendMessage(ChatColor.RED + "Координаты должны быть целыми числами.");
                }
            }
            case "setcoords" -> {
                if (!(sender instanceof Player p) || args.length < 8) {
                    sender.sendMessage(ChatColor.YELLOW + "Использование: /bob setcoords <id> <x1> <y1> <z1> <x2> <y2> <z2>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[1]);
                if (proj == null || !proj.canManage(p)) { p.sendMessage(ChatColor.RED + "Нет прав или проект не найден."); return true; }
                try {
                    BoundingBox3D box = new BoundingBox3D(p.getWorld().getName(),
                            Integer.parseInt(args[2]), Integer.parseInt(args[3]), Integer.parseInt(args[4]),
                            Integer.parseInt(args[5]), Integer.parseInt(args[6]), Integer.parseInt(args[7]));
                    proj.setBuildRegion(box);
                    plugin.getProjectManager().saveAll();
                    plugin.getProjectManager().scanProject(proj);
                    plugin.getBorderDisplayService().spawnBordersForProject(proj);
                    plugin.getWebMapService().refreshAllMaps();
                    p.sendMessage(ChatColor.GREEN + "Границы проекта '" + proj.getId() + "' обновлены по координатам!");
                } catch (NumberFormatException e) {
                    p.sendMessage(ChatColor.RED + "Координаты должны быть целыми числами.");
                }
            }
            case "announce" -> {
                if (!(sender instanceof Player p) || args.length < 3) {
                    sender.sendMessage(ChatColor.YELLOW + "Использование: /bob announce <id> <сообщение бригаде>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[1]);
                if (proj == null || !proj.canManage(p)) return true;
                String text = String.join(" ", Arrays.copyOfRange(args, 2, args.length));
                String line = plugin.getChatPrefix() + ChatColor.GOLD + "[" + proj.getDisplayName() + "] "
                        + ChatColor.WHITE + p.getName() + ": " + ChatColor.YELLOW + text;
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
            case "gui" -> {
                if (sender instanceof Player p) plugin.getUiDispatcher().openMainMenu(p);
                else sendHelp(sender, 1);
            }
            case "search" -> {
                if (!(sender instanceof Player p)) {
                    sender.sendMessage(ChatColor.RED + "Команда доступна только игрокам.");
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
                    sender.sendMessage(ChatColor.RED + "Команда доступна только игрокам.");
                    return true;
                }
                String targetName = args.length >= 2 ? args[1] : p.getName();
                plugin.getGuiManager().openPlayerProjectsMenu(p, targetName, 0);
            }
            case "borders" -> {
                if (sender instanceof Player p) {
                    boolean visible = plugin.getBorderDisplayService().toggleForPlayer(p);
                    p.sendMessage(plugin.getChatPrefix() + ChatColor.AQUA + "Градиентные границы строительных зон " + (visible ? "включены." : "скрыты для вас."));
                }
            }
            case "hud" -> {
                if (sender instanceof Player p) {
                    boolean on = plugin.getZonePresenceHudService().toggle(p);
                    p.sendMessage(plugin.getChatPrefix() + ChatColor.GOLD + "HUD прогресса в зоне " + (on ? "включён." : "отключён для вас."));
                }
            }
            case "bossbar" -> {
                if (sender instanceof Player p) {
                    boolean shown = plugin.getQuestManager().toggleBossBar(p);
                    p.sendMessage(ChatColor.GOLD + "[Квест] BossBar " + (shown ? "включён." : "скрыт."));
                }
            }
            case "sync" -> {
                if (sender instanceof Player p) {
                    plugin.getLitematicaSyncService().syncAllActiveToPlayer(p);
                    p.sendMessage(plugin.getChatPrefix() + ChatColor.LIGHT_PURPLE + "Запрошена синхронизация всех активных схем Litematica.");
                }
            }
            case "outline" -> {
                if (!(sender instanceof Player p) || args.length < 2) {
                    sender.sendMessage(ChatColor.YELLOW + "Использование: /bob outline <id>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[1]);
                if (proj == null) {
                    p.sendMessage(ChatColor.RED + "Проект '" + args[1] + "' не найден.");
                    return true;
                }
                boolean on = plugin.getParticleCuboidService().toggle(p, proj.getId());
                p.sendMessage(ChatColor.AQUA + "Постоянный 3D-параллелепипед для '" + proj.getDisplayName() + "' " + (on ? ChatColor.GREEN + "включён." : ChatColor.YELLOW + "выключен."));
            }
            case "pos1" -> {
                if (!(sender instanceof Player p) || !canCreate(p)) return true;
                plugin.getWorldEditHook().setPos1(p, p.getLocation());
                p.sendMessage(ChatColor.GREEN + "Точка 1 установлена (" + p.getLocation().getBlockX() + ", " + p.getLocation().getBlockY() + ", " + p.getLocation().getBlockZ() + ").");
            }
            case "pos2" -> {
                if (!(sender instanceof Player p) || !canCreate(p)) return true;
                plugin.getWorldEditHook().setPos2(p, p.getLocation());
                p.sendMessage(ChatColor.GREEN + "Точка 2 установлена (" + p.getLocation().getBlockX() + ", " + p.getLocation().getBlockY() + ", " + p.getLocation().getBlockZ() + ").");
            }
            case "create" -> {
                if (!(sender instanceof Player p) || !canCreate(p)) return true;
                if (args.length < 3) {
                    p.sendMessage(ChatColor.YELLOW + "Использование: /bob create <id> <Название проекта>");
                    return true;
                }
                int limit = plugin.getConfig().getInt("settings.max-projects-per-player", 3);
                if (!p.hasPermission("boblitematics.admin") && plugin.getProjectManager().countOwnedBy(p.getUniqueId()) >= limit) {
                    p.sendMessage(ChatColor.RED + "Вы достигли лимита строительных зон (" + limit + ").");
                    return true;
                }
                BoundingBox3D box = plugin.getWorldEditHook().getSelection(p);
                if (box == null) {
                    p.sendMessage(ChatColor.RED + "Сначала выделите зону топором WorldEdit (или /bob pos1 и /bob pos2).");
                    return true;
                }
                if (!args[1].matches("^[a-zA-Z0-9_-]{1,32}$")) { p.sendMessage(ChatColor.RED + "ID проекта может содержать только латиницу, цифры, _ и - (от 1 до 32 символов)."); return true; }
                String name = String.join(" ", Arrays.copyOfRange(args, 2, args.length));
                if (plugin.getProjectManager().createProject(args[1], name, box, p)) {
                    p.sendMessage(ChatColor.GREEN + "Зона '" + name + "' (" + args[1] + ") создана! Управление: /bob manage " + args[1]);
                } else {
                    p.sendMessage(ChatColor.RED + "Проект с таким ID уже существует.");
                }
            }
            case "manage" -> {
                if (!(sender instanceof Player p) || args.length < 2) {
                    sender.sendMessage(ChatColor.YELLOW + "Использование: /bob manage <id>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[1]);
                if (proj == null) { p.sendMessage(ChatColor.RED + "Проект не найден."); return true; }
                plugin.getUiDispatcher().openZoneManager(p, proj);
            }
            case "move" -> {
                if (!(sender instanceof Player p) || args.length < 5) {
                    sender.sendMessage(ChatColor.YELLOW + "Использование: /bob move <id> <dx> <dy> <dz>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[1]);
                if (proj == null || !proj.canManage(p)) {
                    p.sendMessage(ChatColor.RED + "Проект не найден или у вас нет прав владельца.");
                    return true;
                }
                try {
                    int dx = Integer.parseInt(args[2]);
                    int dy = Integer.parseInt(args[3]);
                    int dz = Integer.parseInt(args[4]);
                    proj.shiftZone(dx, dy, dz);
                    plugin.getProjectManager().saveAll();
                    plugin.getProjectManager().scanProject(proj);
                    plugin.getBorderDisplayService().spawnBordersForProject(proj);
                    plugin.getFancyNpcService().spawnOrUpdateNpc(proj);
                    if (plugin.getBulletinBoardService() != null) plugin.getBulletinBoardService().respawnAllSavedBoards();
                    plugin.getWebMapService().refreshAllMaps();
                    Bukkit.getPluginManager().callEvent(new ProjectMoveEvent(proj, dx, dy, dz));
                    if (proj.getLitematic() != null) plugin.getLitematicaSyncService().broadcastProject(proj);
                    p.sendMessage(ChatColor.GREEN + "Зона, границы, NPC и схема сдвинуты на (" + dx + ", " + dy + ", " + dz + ").");
                } catch (NumberFormatException e) {
                    p.sendMessage(ChatColor.RED + "dx, dy, dz должны быть целыми числами.");
                }
            }
            case "cobuilder" -> {
                if (!(sender instanceof Player p) || args.length < 4) {
                    sender.sendMessage(ChatColor.YELLOW + "Использование: /bob cobuilder add|remove <id> <ник>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[2]);
                if (proj == null || !proj.canManage(p)) { p.sendMessage(ChatColor.RED + "Нет прав или проект не найден."); return true; }
                String nick = args[3].toLowerCase(Locale.ROOT);
                if (args[1].equalsIgnoreCase("add")) {
                    proj.getCoBuilders().add(nick);
                    plugin.getProjectManager().saveAll();
                    p.sendMessage(ChatColor.GREEN + "Помощник прораба '" + args[3] + "' добавлен в проект " + proj.getId());
                } else if (args[1].equalsIgnoreCase("remove")) {
                    proj.getCoBuilders().remove(nick);
                    plugin.getProjectManager().saveAll();
                    p.sendMessage(ChatColor.YELLOW + "Помощник '" + args[3] + "' удалён из проекта " + proj.getId());
                }
            }
            case "transfer" -> {
                if (!(sender instanceof Player p)) {
                    sender.sendMessage(ChatColor.RED + "Команда доступна только игрокам.");
                    return true;
                }
                if (args.length == 2 && args[1].equalsIgnoreCase("confirm")) {
                    PendingTransfer pt = pendingTransfers.remove(p.getUniqueId());
                    if (pt == null || System.currentTimeMillis() > pt.expiresAt()) {
                        p.sendMessage(ChatColor.RED + "Нет активного запроса на передачу проекта (или время 60с истекло).");
                        return true;
                    }
                    BuildProject proj = plugin.getProjectManager().getProject(pt.projectId());
                    if (proj == null || !proj.canRadicalManage(p)) {
                        p.sendMessage(ChatColor.RED + "Проект не найден или у вас нет прав владельца.");
                        return true;
                    }
                    Player target = Bukkit.getPlayer(pt.targetUuid());
                    if (target == null) {
                        p.sendMessage(ChatColor.RED + "Игрок " + pt.targetName() + " вышел с сервера. Передача отменена.");
                        return true;
                    }
                    plugin.getProjectManager().transferOwnership(proj, p, target);
                    return true;
                }
                if (args.length == 2 && args[1].equalsIgnoreCase("cancel")) {
                    if (pendingTransfers.remove(p.getUniqueId()) != null) {
                        p.sendMessage(ChatColor.GRAY + "Передача проекта отменена.");
                    } else {
                        p.sendMessage(ChatColor.GRAY + "Активных запросов на передачу нет.");
                    }
                    return true;
                }
                if (args.length < 3) {
                    sender.sendMessage(ChatColor.YELLOW + "Использование: /bob transfer <id проекта> <ник нового Гл. строителя>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[1]);
                if (proj == null) {
                    p.sendMessage(ChatColor.RED + "Проект '" + args[1] + "' не найден.");
                    return true;
                }
                if (!proj.canRadicalManage(p)) {
                    p.sendMessage(ChatColor.RED + "Передать проект может только текущий Главный строитель или администратор.");
                    return true;
                }
                Player target = Bukkit.getPlayerExact(args[2]);
                if (target == null) {
                    p.sendMessage(ChatColor.RED + "Игрок '" + args[2] + "' должен быть онлайн на сервере.");
                    return true;
                }
                if (proj.getOwnerUuid() != null && proj.getOwnerUuid().equals(target.getUniqueId())) {
                    p.sendMessage(ChatColor.YELLOW + "Игрок " + target.getName() + " уже является Главным строителем этого проекта.");
                    return true;
                }
                pendingTransfers.put(p.getUniqueId(), new PendingTransfer(
                        proj.getId(), target.getUniqueId(), target.getName(), System.currentTimeMillis() + 60_000L));
                p.sendMessage(ChatColor.GOLD + "⚠ Подтверждение передачи проекта «" + proj.getDisplayName() + "»:");
                p.sendMessage(ChatColor.YELLOW + "Новый Главный строитель: " + ChatColor.WHITE + target.getName()
                        + ChatColor.GRAY + " (вы останетесь Помощником Гл. строителя).");
                p.sendMessage(ChatColor.GREEN + "Подтвердить (60с): " + ChatColor.WHITE + "/bob transfer confirm"
                        + ChatColor.GRAY + " | Отмена: " + ChatColor.RED + "/bob transfer cancel");
            }
            case "setpurpose" -> {
                if (!(sender instanceof Player p) || args.length < 3) {
                    sender.sendMessage(ChatColor.YELLOW + "Использование: /bob setpurpose <id> <Назначение объекта>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[1]);
                if (proj == null || !proj.canManage(p)) { p.sendMessage(ChatColor.RED + "Нет прав или проект не найден."); return true; }
                proj.setPurpose(String.join(" ", Arrays.copyOfRange(args, 2, args.length)));
                plugin.getProjectManager().saveAll();
                plugin.getHologramService().updateHologram(proj);
                p.sendMessage(ChatColor.GREEN + "Назначение объекта обновлено: " + ChatColor.WHITE + proj.getPurpose());
            }
            case "setdesc" -> {
                if (!(sender instanceof Player p) || args.length < 3) {
                    sender.sendMessage(ChatColor.YELLOW + "Использование: /bob setdesc <id> <Описание постройки>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[1]);
                if (proj == null || !proj.canManage(p)) { p.sendMessage(ChatColor.RED + "Нет прав или проект не найден."); return true; }
                proj.setDescription(String.join(" ", Arrays.copyOfRange(args, 2, args.length)));
                plugin.getProjectManager().saveAll();
                p.sendMessage(ChatColor.GREEN + "Описание обновлено: " + ChatColor.WHITE + proj.getDescription());
            }
            case "settown" -> {
                if (!(sender instanceof Player p) || args.length < 3) {
                    sender.sendMessage(ChatColor.YELLOW + "Использование: /bob settown <id> <Город или Гильдия>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[1]);
                if (proj == null || !proj.canManage(p)) { p.sendMessage(ChatColor.RED + "Нет прав или проект не найден."); return true; }
                String town = String.join(" ", Arrays.copyOfRange(args, 2, args.length));
                proj.setLinkedSettlement(town);
                plugin.getProjectManager().saveAll();
                plugin.getWebMapService().refreshAllMaps();
                p.sendMessage(ChatColor.GREEN + "Проект привязан к: " + town);
            }
            case "addhand" -> {
                if (!(sender instanceof Player p) || args.length < 3) {
                    sender.sendMessage(ChatColor.YELLOW + "Возьмите предмет в руку и введите: /bob addhand <id> <кол-во>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[1]);
                if (proj == null || !proj.canManage(p)) { p.sendMessage(ChatColor.RED + "Нет прав или проект не найден."); return true; }
                ItemStack hand = p.getInventory().getItemInMainHand();
                String key = plugin.getCustomItemService().identify(hand);
                if (key == null) { p.sendMessage(ChatColor.RED + "Возьмите предмет в основную руку."); return true; }
                try {
                    int qty = Integer.parseInt(args[2]);
                    proj.setRequirement(key, qty, hand);
                    plugin.getProjectManager().saveAll();
                    plugin.getProjectManager().scanProject(proj);
                    p.sendMessage(ChatColor.GREEN + "Добавлено требование: " + key + " x" + qty);
                } catch (NumberFormatException e) {
                    p.sendMessage(ChatColor.RED + "Количество должно быть целым числом.");
                }
            }
            case "addreq" -> {
                if (!checkAdmin(sender) || args.length < 4) {
                    sender.sendMessage(ChatColor.YELLOW + "Использование: /bob addreq <id> <MATERIAL|provider:id> <кол-во>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[1]);
                if (proj == null) { sender.sendMessage(ChatColor.RED + "Проект не найден."); return true; }
                try {
                    int qty = Integer.parseInt(args[3]);
                    if (args[2].contains(":")) {
                        proj.setRequirement(args[2].toLowerCase(Locale.ROOT), qty, null);
                    } else {
                        Material mat = Material.matchMaterial(args[2]);
                        if (mat == null) { sender.sendMessage(ChatColor.RED + "Неизвестный материал: " + args[2]); return true; }
                        proj.setVanillaRequirement(mat, qty);
                    }
                    plugin.getProjectManager().saveAll();
                    plugin.getProjectManager().scanProject(proj);
                    sender.sendMessage(ChatColor.GREEN + "Требование обновлено: " + args[2] + " x" + qty);
                } catch (NumberFormatException e) {
                    sender.sendMessage(ChatColor.RED + "Количество должно быть целым числом.");
                }
            }
            case "setstorage" -> {
                if (!(sender instanceof Player p) || args.length < 2) {
                    sender.sendMessage(ChatColor.YELLOW + "Выделите зону склада WorldEdit и введите: /bob setstorage <id>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[1]);
                BoundingBox3D box = plugin.getWorldEditHook().getSelection(p);
                if (proj == null || !proj.canManage(p) || box == null) {
                    p.sendMessage(ChatColor.RED + "Проверьте ID проекта, права владельца и выделение WorldEdit.");
                    return true;
                }
                proj.setStorageRegion(box);
                plugin.getProjectManager().saveAll();
                plugin.getProjectManager().scanProject(proj);
                plugin.getBorderDisplayService().spawnBordersForProject(proj);
                p.sendMessage(ChatColor.GREEN + "Отдельная зона склада привязана к " + proj.getId() + ".");
            }
            case "importwg" -> {
                if (!checkAdmin(sender) || !(sender instanceof Player p) || args.length < 4) {
                    sender.sendMessage(ChatColor.YELLOW + "Использование: /bob importwg <id> <wgRegion> <Название>");
                    return true;
                }
                BoundingBox3D box = plugin.getWorldGuardHook().importRegion(p.getWorld(), args[2]);
                if (box == null) { p.sendMessage(ChatColor.RED + "Регион WorldGuard '" + args[2] + "' не найден."); return true; }
                String name = String.join(" ", Arrays.copyOfRange(args, 3, args.length));
                if (plugin.getProjectManager().createProject(args[1], name, box, p)) {
                    p.sendMessage(ChatColor.GREEN + "Проект '" + name + "' импортирован из WorldGuard " + args[2] + "!");
                } else {
                    p.sendMessage(ChatColor.RED + "Проект с таким ID уже существует.");
                }
            }
            case "hologram" -> {
                if (!(sender instanceof Player p) || args.length < 2) {
                    sender.sendMessage(ChatColor.YELLOW + "Использование: /bob hologram <id>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[1]);
                if (proj == null || !proj.canManage(p)) { p.sendMessage(ChatColor.RED + "Нет прав или проект не найден."); return true; }
                plugin.getHologramService().spawnOrMoveHologram(proj, p.getLocation().add(0, 2.2, 0));
                p.sendMessage(ChatColor.GREEN + "3D-голограмма проекта '" + proj.getDisplayName() + "' установлена!");
            }
            case "board" -> {
                if (!(sender instanceof Player p) || args.length < 3) {
                    sender.sendMessage(ChatColor.YELLOW + "Использование: /bob board move|spawn|remove <id>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[2]);
                if (proj == null || !proj.canManage(p)) { p.sendMessage(ChatColor.RED + "Нет прав или проект не найден."); return true; }
                switch (args[1].toLowerCase(Locale.ROOT)) {
                    case "move" -> {
                        plugin.getBulletinBoardService().moveBoardToPlayer(proj, p);
                        p.sendMessage(plugin.getChatPrefix() + ChatColor.GREEN + "Доска записок проекта «" + proj.getDisplayName() + "» перенесена на вашу позицию!");
                    }
                    case "spawn" -> {
                        plugin.getBulletinBoardService().spawnDefaultNearNpc(proj);
                        p.sendMessage(plugin.getChatPrefix() + ChatColor.GREEN + "Доска записок установлена рядом с NPC проекта «" + proj.getDisplayName() + "»!");
                    }
                    case "remove" -> {
                        plugin.getBulletinBoardService().removeBoard(proj.getId());
                        proj.setBoardLocation(null);
                        plugin.getProjectManager().saveAll();
                        p.sendMessage(plugin.getChatPrefix() + ChatColor.YELLOW + "Доска записок проекта удалена.");
                    }
                    default -> sender.sendMessage(ChatColor.YELLOW + "Использование: /bob board move|spawn|remove <id>");
                }
            }
            case "npc" -> {
                if (!(sender instanceof Player p) || args.length < 3) {
                    sender.sendMessage(ChatColor.YELLOW + "Использование: /bob npc spawn <id> | /bob npc remove <id>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[2]);
                if (proj == null || !proj.canManage(p)) { p.sendMessage(ChatColor.RED + "Нет прав или проект не найден."); return true; }
                if (args[1].equalsIgnoreCase("spawn")) {
                    plugin.getFancyNpcService().spawnOrUpdateNpc(proj);
                    p.sendMessage(ChatColor.GREEN + "FancyNPC для зоны '" + proj.getId() + "' создан у угла постройки!");
                } else if (args[1].equalsIgnoreCase("remove")) {
                    plugin.getFancyNpcService().removeNpc(proj.getId());
                    p.sendMessage(ChatColor.YELLOW + "FancyNPC зоны удалён.");
                } else {
                    sender.sendMessage(ChatColor.YELLOW + "Использование: /bob npc spawn <id> | /bob npc remove <id>");
                }
            }
            case "setreward" -> {
                if (!checkAdmin(sender) || args.length < 3) {
                    sender.sendMessage(ChatColor.YELLOW + "Использование: /bob setreward <id> <сумма>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[1]);
                if (proj == null) { sender.sendMessage(ChatColor.RED + "Проект не найден."); return true; }
                try {
                    double val = Double.parseDouble(args[2]);
                    if (!Double.isFinite(val) || val < 0 || val > 1_000_000_000.0) {
                        sender.sendMessage(ChatColor.RED + "Введите корректную сумму от 0 до 1 000 000 000.");
                        return true;
                    }
                    proj.setRewardPool(val);
                    plugin.getProjectManager().saveAll();
                    sender.sendMessage(ChatColor.GREEN + "Призовой фонд проекта " + proj.getId() + ": " + (long) val + " " + plugin.getCurrencyName());
                } catch (NumberFormatException e) {
                    sender.sendMessage(ChatColor.RED + "Сумма должна быть числом.");
                }
            }
            case "resourcepack" -> {
                if (!checkAdmin(sender)) return true;
                try {
                    Path rp = plugin.getResourcePackGenerator().generateAll();
                    sender.sendMessage(ChatColor.GREEN + "Ресурспак границ и конфиг CraftEngine сгенерированы в: " + rp);
                } catch (Exception e) {
                    sender.sendMessage(ChatColor.RED + "Ошибка генерации ресурспака: " + e.getMessage());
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
                    p.sendMessage(plugin.getChatPrefix() + ChatColor.GREEN + "Вы забрали " + given + " призовых предметов!");
                } else {
                    p.sendMessage(ChatColor.GRAY + "У вас пока нет невостребованных призов.");
                }
            }
            case "prizes" -> {
                if (!(sender instanceof Player p) || args.length < 2) {
                    sender.sendMessage(ChatColor.YELLOW + "Использование: /bob prizes <projectId>");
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
                    sender.sendMessage(ChatColor.YELLOW + "Использование: /bob complete <id>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[1]);
                if (proj != null && proj.canRadicalManage(p)) {
                    plugin.getProjectManager().completeProject(proj);
                    p.sendMessage(ChatColor.GREEN + "Проект '" + proj.getDisplayName() + "' завершён!");
                } else {
                    p.sendMessage(ChatColor.RED + "Нет прав или проект не найден.");
                }
            }
            case "delete" -> {
                if (!(sender instanceof Player p) || args.length < 2) {
                    sender.sendMessage(ChatColor.YELLOW + "Использование: /bob delete <id>");
                    return true;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[1]);
                if (proj != null && proj.canRadicalManage(p)) {
                    plugin.getProjectManager().deleteProject(proj.getId());
                    p.sendMessage(ChatColor.YELLOW + "Проект удалён.");
                } else {
                    p.sendMessage(ChatColor.RED + "Нет прав или проект не найден.");
                }
            }
            case "reload" -> {
                if (!checkAdmin(sender)) return true;
                plugin.reloadConfig();
                plugin.getLitematicaSyncService().clearCache();
                plugin.getProjectManager().loadAll();
                plugin.getQuestManager().loadTemplates();
                plugin.getWebMapService().refreshAllMaps();
                sender.sendMessage(plugin.getChatPrefix() + ChatColor.GREEN + "Конфиги, проекты, голограммы и кэш схем перезагружены.");
            }
            default -> sendHelp(sender, 1);
        }
        return true;
    }

    private void handleTop(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(ChatColor.YELLOW + "Использование: /bob top <id> | /bob top sync <id>");
            return;
        }
        if (args[1].equalsIgnoreCase("sync")) {
            if (!checkAdmin(sender) || args.length < 3) {
                sender.sendMessage(ChatColor.YELLOW + "Использование: /bob top sync <id>");
                return;
            }
            BuildProject proj = plugin.getProjectManager().getProject(args[2]);
            if (proj == null) { sender.sendMessage(ChatColor.RED + "Проект не найден."); return; }
            sender.sendMessage(ChatColor.AQUA + "[CoreProtect] Синхронизация статистики зоны " + proj.getId() + "...");
            plugin.getCoreProtectHook().syncProjectStatsAsync(proj, count ->
                    sender.sendMessage(count < 0 ? ChatColor.RED + "[CoreProtect] API недоступен."
                            : ChatColor.GREEN + "[CoreProtect] Готово! Строителей: " + count));
            return;
        }
        BuildProject proj = plugin.getProjectManager().getProject(args[1]);
        if (proj == null) { sender.sendMessage(ChatColor.RED + "Проект не найден."); return; }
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
                sender.sendMessage(ChatColor.YELLOW + "Папка plugins/Bob Litematics/schematics/ пуста.");
                sender.sendMessage(ChatColor.GRAY + "Положите .litematic туда или загрузите с клиента через /mclitematica!");
            } else {
                sender.sendMessage(ChatColor.LIGHT_PURPLE + "Файлы в schematics/ (" + files.size() + "): " + ChatColor.WHITE + String.join(", ", files));
            }
            return;
        }

        if (args.length < 3) {
            sendSchematicHelp(sender);
            return;
        }
        BuildProject proj = plugin.getProjectManager().getProject(args[2]);
        if (proj == null) {
            sender.sendMessage(ChatColor.RED + "Проект '" + args[2] + "' не найден.");
            return;
        }
        if (sender instanceof Player p && !proj.canManage(p) && !p.hasPermission("boblitematics.upload") && !p.hasPermission("minecavern.projects.upload")) {
            p.sendMessage(ChatColor.RED + "Недостаточно прав для изменения схемы этого проекта.");
            return;
        }

        switch (action) {
            case "bind" -> {
                if (args.length < 4) {
                    sender.sendMessage(ChatColor.YELLOW + "Использование: /bob schematic bind <id> <file.litematic> [rotation] [mirror]");
                    return;
                }
                Path file = plugin.getLitematicaSyncService().resolveSchematic(args[3]);
                if (!Files.isRegularFile(file)) {
                    sender.sendMessage(ChatColor.RED + "Файл не найден: plugins/Bob Litematics/schematics/" + args[3]);
                    sender.sendMessage(ChatColor.GRAY + "Проверьте список файлов командой /bob schematic list");
                    return;
                }
                BoundingBox3D b = proj.getBuildRegion();
                String rot = args.length >= 5 ? args[4].toUpperCase(Locale.ROOT) : "NONE";
                String mir = args.length >= 6 ? args[5].toUpperCase(Locale.ROOT) : "NONE";
                proj.setLitematic(new LitematicPlacementInfo(args[3], b.getWorldName(), b.getMinX(), b.getMinY(), b.getMinZ(), rot, mir));
                plugin.getProjectManager().saveAll();
                plugin.getLitematicaSyncService().broadcastProject(proj);
                sender.sendMessage(ChatColor.LIGHT_PURPLE + "Схема '" + args[3] + "' привязана к '" + proj.getId() + "' и разослана игрокам!");
                sender.sendMessage(ChatColor.GRAY + "Подсказка: введите /bob schematic scan " + proj.getId() + ", чтобы авто-загрузить список нужных блоков.");
            }
            case "scan" -> {
                if (proj.getLitematic() == null) {
                    sender.sendMessage(ChatColor.RED + "К проекту ещё не привязана схема. Сначала выполните /bob schematic bind " + proj.getId() + " <файл>");
                    return;
                }
                try {
                    Map<Material, Integer> mats = LitematicParser.parseMaterialCounts(
                            plugin.getLitematicaSyncService().resolveSchematic(proj.getLitematic().getFileName()));
                    proj.replaceVanillaRequirements(mats);
                    plugin.getProjectManager().saveAll();
                    plugin.getProjectManager().scanProject(proj);
                    sender.sendMessage(ChatColor.GREEN + "Из .litematic автоматически загружено " + mats.size() + " типов блоков!");
                } catch (Exception e) {
                    sender.sendMessage(ChatColor.RED + "Ошибка разбора .litematic: " + e.getMessage());
                }
            }
            case "history" -> {
                if (proj.getSchematicHistory().isEmpty()) {
                    sender.sendMessage(ChatColor.GRAY + "История версий схем для '" + proj.getId() + "' пока пуста.");
                    return;
                }
                sender.sendMessage(ChatColor.LIGHT_PURPLE + "=== История .litematic для " + proj.getId() + " ===");
                for (SchematicVersion sv : proj.getSchematicHistory()) {
                    sender.sendMessage(ChatColor.YELLOW + "v" + sv.getVersion() + ChatColor.GRAY + " | " + sv.getTimestamp()
                            + " | " + ChatColor.WHITE + sv.getUploadedBy()
                            + ChatColor.GRAY + " | SHA:" + sv.getShortHash()
                            + " | " + (sv.isApproved() ? ChatColor.GREEN + "УТВЕРЖДЕНА" : ChatColor.RED + "ОЖИДАЕТ"));
                }
            }
            case "approve" -> {
                if (!(sender instanceof Player p) || !proj.canApproveSchematic(p)) {
                    sender.sendMessage(ChatColor.RED + "Утверждать схемы может только архитектор (владелец) или админ.");
                    return;
                }
                if (!plugin.getSchematicVersionService().approveLatestPending(proj, p)) {
                    p.sendMessage(ChatColor.GRAY + "Нет ожидающих утверждения версий схемы.");
                }
            }
            case "rollback" -> {
                if (!(sender instanceof Player p) || !proj.canApproveSchematic(p) || args.length < 4) {
                    sender.sendMessage(ChatColor.YELLOW + "Использование: /bob schematic rollback <id> <номерВерсии>");
                    return;
                }
                try {
                    int ver = Integer.parseInt(args[3].replace("v", "").replace("V", ""));
                    if (!plugin.getSchematicVersionService().rollbackToVersion(proj, ver, p)) {
                        p.sendMessage(ChatColor.RED + "Версия v" + ver + " не найдена.");
                    }
                } catch (NumberFormatException e) {
                    p.sendMessage(ChatColor.RED + "Укажите номер версии (например: 1).");
                }
            }
            case "clear" -> {
                proj.setLitematic(null);
                plugin.getProjectManager().saveAll();
                plugin.getLitematicaSyncService().broadcastRemoval(proj.getId());
                sender.sendMessage(ChatColor.YELLOW + "Схема отвязана от проекта '" + proj.getId() + "'.");
            }
            default -> sendSchematicHelp(sender);
        }
    }

    private void sendSchematicHelp(CommandSender s) {
        s.sendMessage(ChatColor.LIGHT_PURPLE + "=== Управление Litematica-схемами ===");
        s.sendMessage(ChatColor.YELLOW + "/bob schematic list" + ChatColor.GRAY + " — список .litematic файлов на сервере");
        s.sendMessage(ChatColor.YELLOW + "/bob schematic bind <id> <файл.litematic> [rotation] [mirror]" + ChatColor.GRAY + " — привязать схему");
        s.sendMessage(ChatColor.YELLOW + "/bob schematic scan <id>" + ChatColor.GRAY + " — авто-подсчёт нужных блоков из схемы");
        s.sendMessage(ChatColor.YELLOW + "/bob schematic clear <id>" + ChatColor.GRAY + " — убрать схему с проекта");
        s.sendMessage(ChatColor.AQUA + "С клиента (Fabric мод): " + ChatColor.WHITE + "/mclitematica" + ChatColor.GRAY + " (GUI) или " + ChatColor.WHITE + "/mclitematica push <id>");
    }

    private void handleConstructor(CommandSender sender, String[] args) {
        if (!checkAdmin(sender)) return;
        if (!plugin.getConstructorHook().isAvailable()) {
            sender.sendMessage(ChatColor.RED + "Плагин Constructor не установлен на сервере.");
            return;
        }
        if (args.length < 3) {
            sender.sendMessage(ChatColor.GOLD + "=== Интеграция Constructor ===");
            sender.sendMessage(ChatColor.YELLOW + "/bob constructor import <projectId> <schematic>" + ChatColor.GRAY + " — импорт материалов из схемы Constructor");
            sender.sendMessage(ChatColor.YELLOW + "/bob constructor link <projectId> <npcId> <schematic>" + ChatColor.GRAY + " — привязать Citizens NPC-строителя");
            sender.sendMessage(ChatColor.YELLOW + "/bob constructor build <projectId>" + ChatColor.GRAY + " — запустить постройку привязанным NPC");
            return;
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        BuildProject proj = plugin.getProjectManager().getProject(args[2]);
        if (proj == null) { sender.sendMessage(ChatColor.RED + "Проект не найден."); return; }

        switch (action) {
            case "import" -> {
                if (args.length < 4) return;
                Map<Material, Integer> mats = plugin.getConstructorHook().importMaterialsFromSchematic(args[3]);
                if (mats.isEmpty()) {
                    sender.sendMessage(ChatColor.RED + "Схема Constructor '" + args[3] + "' не найдена или пуста.");
                    return;
                }
                proj.replaceVanillaRequirements(mats);
                plugin.getProjectManager().saveAll();
                plugin.getProjectManager().scanProject(proj);
                sender.sendMessage(ChatColor.GREEN + "Из схемы Constructor импортировано " + mats.size() + " типов блоков!");
            }
            case "link" -> {
                if (args.length < 5) return;
                try { proj.setConstructorNpcId(Integer.parseInt(args[3])); } catch (NumberFormatException e) { sender.sendMessage(ChatColor.RED + "ID NPC должен быть целым числом."); return; }
                proj.setConstructorSchematic(args[4]);
                plugin.getProjectManager().saveAll();
                sender.sendMessage(ChatColor.GREEN + "Citizens NPC #" + args[3] + " и схема '" + args[4] + "' привязаны к проекту " + proj.getId());
            }
            case "build" -> {
                if (proj.getConstructorNpcId() < 0 || proj.getConstructorSchematic() == null) {
                    sender.sendMessage(ChatColor.RED + "Сначала привяжите NPC через /bob constructor link <id> <npcId> <schematic>");
                    return;
                }
                Player p = sender instanceof Player pl ? pl : null;
                boolean ok = plugin.getConstructorHook().startNpcBuild(proj.getConstructorNpcId(), proj.getConstructorSchematic(), p);
                sender.sendMessage(ok ? ChatColor.GREEN + "NPC-строитель Constructor запущен!" : ChatColor.RED + "Не удалось запустить NPC-строителя.");
            }
        }
    }

    private void handleFund(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p) || args.length < 3) {
            sender.sendMessage(ChatColor.YELLOW + "Использование: /bob fund <projectId> <сумма>");
            return;
        }
        BuildProject proj = plugin.getProjectManager().getProject(args[1]);
        if (proj == null) { p.sendMessage(ChatColor.RED + "Проект не найден."); return; }
        if (plugin.getEconomy() == null) { p.sendMessage(ChatColor.RED + "Экономика Vault не подключена."); return; }
        try {
            double amt = Double.parseDouble(args[2]);
            if (!Double.isFinite(amt) || amt < 1.0 || amt > 1_000_000_000.0) { p.sendMessage(ChatColor.RED + "Сумма должна быть числом от 1 до 1 000 000 000."); return; }
            if (!plugin.getEconomy().has(p, amt)) { p.sendMessage(ChatColor.RED + "Недостаточно средств на балансе."); return; }
            plugin.getEconomy().withdrawPlayer(p, amt);
            proj.addEscrowDeposit(p.getUniqueId(), amt);
            plugin.getSeasonLeagueService().recordFundContribution(p.getName(), amt);
            plugin.getProjectManager().saveAll();
            Bukkit.broadcastMessage(ChatColor.GOLD + "💰 [Фонд проекта] " + ChatColor.WHITE + p.getName()
                    + ChatColor.YELLOW + " внёс " + ChatColor.GREEN + (long) amt + " " + plugin.getCurrencyName() + " "
                    + ChatColor.GRAY + "в эскроу «" + proj.getDisplayName() + "» (всего: " + (int) proj.getRewardPool() + ").");
        } catch (NumberFormatException e) {
            p.sendMessage(ChatColor.RED + "Введите корректную сумму.");
        }
    }

    private void handleTeam(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p) || args.length < 3) {
            sender.sendMessage(ChatColor.YELLOW + "Использование: /bob team add <id> <ник> <ASSISTANT|FOREMAN|SUPPLIER|BUILDER> | remove <id> <ник> | list <id>");
            return;
        }
        String act = args[1].toLowerCase(Locale.ROOT);
        BuildProject proj = plugin.getProjectManager().getProject(args[2]);
        if (proj == null) { p.sendMessage(ChatColor.RED + "Проект не найден."); return; }

        if (act.equals("list")) {
            p.sendMessage(ChatColor.GOLD + "=== Бригада «" + proj.getDisplayName() + "» ===");
            p.sendMessage(ChatColor.GOLD + " • " + proj.getOwnerName() + " — " + ProjectRole.OWNER.getDisplay());
            for (Map.Entry<String, ProjectRole> e : proj.getTeamRoles().entrySet()) {
                p.sendMessage(ChatColor.WHITE + " • " + e.getKey() + " — " + e.getValue().getDisplay());
            }
            return;
        }
        if (!proj.canManage(p)) { p.sendMessage(ChatColor.RED + "Управлять бригадой может только архитектор или прораб."); return; }
        if (act.equals("add") && args.length >= 5) {
            try {
                ProjectRole role = ProjectRole.valueOf(args[4].toUpperCase(Locale.ROOT));
                if (role == ProjectRole.OWNER) { p.sendMessage(ChatColor.RED + "Для передачи владельца используйте /bob transfer."); return; }
                proj.getTeamRoles().put(args[3].toLowerCase(Locale.ROOT), role);
                plugin.getProjectManager().saveAll();
                p.sendMessage(ChatColor.GREEN + "Игрок " + args[3] + " добавлен в бригаду с ролью " + role.getDisplay());
            } catch (IllegalArgumentException e) {
                p.sendMessage(ChatColor.RED + "Доступные роли: ASSISTANT, FOREMAN, SUPPLIER, BUILDER");
            }
        } else if (act.equals("remove") && args.length >= 4) {
            proj.getTeamRoles().remove(args[3].toLowerCase(Locale.ROOT));
            plugin.getProjectManager().saveAll();
            p.sendMessage(ChatColor.YELLOW + "Игрок " + args[3] + " удалён из бригады.");
        }
    }

    private void handleSupply(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p) || args.length < 3) {
            sender.sendMessage(ChatColor.GOLD + "=== Биржа поставок ===");
            sender.sendMessage(ChatColor.YELLOW + "/bob supply list <id>" + ChatColor.GRAY + " — открыть GUI заявок");
            sender.sendMessage(ChatColor.YELLOW + "/bob supply request <id> <MATERIAL|hand> <кол-во> [награда]" + ChatColor.GRAY + " — создать заявку (из фонда)");
            sender.sendMessage(ChatColor.YELLOW + "/bob supply take <id> <orderId>" + ChatColor.GRAY + " — взять заявку");
            sender.sendMessage(ChatColor.YELLOW + "/bob supply cancel <id> <orderId>" + ChatColor.GRAY + " — отменить заявку");
            return;
        }
        String act = args[1].toLowerCase(Locale.ROOT);
        BuildProject proj = plugin.getProjectManager().getProject(args[2]);
        if (proj == null) { p.sendMessage(ChatColor.RED + "Проект не найден."); return; }

        switch (act) {
            case "list" -> plugin.getGuiManager().openSupplyMenu(p, proj);
            case "take" -> {
                if (args.length < 4) return;
                plugin.getSupplyExchangeService().claimOrder(proj, p, args[3]);
            }
            case "cancel" -> {
                if (!proj.canCreateSupplyRequest(p) || args.length < 4) return;
                boolean ok = plugin.getSupplyExchangeService().cancelOrder(proj, args[3]);
                p.sendMessage(ok ? ChatColor.YELLOW + "Заявка отменена." : ChatColor.RED + "Заявка не найдена.");
            }
            case "request" -> {
                if (!proj.canCreateSupplyRequest(p) || args.length < 5) {
                    p.sendMessage(ChatColor.RED + "Нет прав или неверные аргументы.");
                    return;
                }
                String itemKey;
                if (args[3].equalsIgnoreCase("hand")) {
                    itemKey = plugin.getCustomItemService().identify(p.getInventory().getItemInMainHand());
                    if (itemKey == null) { p.sendMessage(ChatColor.RED + "Возьмите предмет в руку."); return; }
                } else {
                    itemKey = args[3].contains(":") ? args[3].toLowerCase(Locale.ROOT) : ("vanilla:" + args[3].toUpperCase(Locale.ROOT));
                }
                int qty;
                double reward;
                try {
                    qty = Integer.parseInt(args[4]);
                    reward = args.length >= 6 ? Double.parseDouble(args[5]) : 0.0;
                    if (qty < 1 || qty > 1_000_000 || !Double.isFinite(reward) || reward < 0 || reward > 1_000_000_000.0) {
                        p.sendMessage(ChatColor.RED + "Укажите корректное количество (1..1000000) и награду (>= 0).");
                        return;
                    }
                } catch (NumberFormatException e) {
                    p.sendMessage(ChatColor.RED + "Количество и награда должны быть числами.");
                    return;
                }
                plugin.getSupplyExchangeService().createOrder(proj, p, itemKey, qty, reward);
            }
        }
    }


    private void handleGuild(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage(ChatColor.RED + "Команда доступна только игрокам.");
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
                    p.sendMessage(ChatColor.YELLOW + "Вы не состоите в гильдии. Укажите название: /bob guild projects <название> или откройте рейтинг /bob guild top");
                    return;
                }
                plugin.getGuiManager().openGuildProjectsMenu(p, guildName, 0);
            }
            case "top", "leaderboard" -> plugin.getGuiManager().openGuildLeaderboardMenu(p);
            case "link" -> {
                if (args.length < 3) {
                    p.sendMessage(ChatColor.YELLOW + "Использование: /bob guild link <id проекта>");
                    return;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[2]);
                if (proj == null || !proj.canManage(p)) { p.sendMessage(ChatColor.RED + "Нет прав или проект не найден."); return; }
                var info = plugin.getTownGuildHook().getPlayerGuild(p);
                if (info == null) {
                    p.sendMessage(ChatColor.RED + "Ваша гильдия не обнаружена (" + plugin.getTownGuildHook().getActiveProvidersSummary() + ").");
                    return;
                }
                proj.setLinkedSettlement(info.provider() + ": " + info.name());
                plugin.getProjectManager().saveAll();
                plugin.getWebMapService().refreshAllMaps();
                p.sendMessage(plugin.getChatPrefix() + ChatColor.GREEN + "Проект «" + proj.getDisplayName()
                        + "» привязан к гильдии " + ChatColor.AQUA + info.name() + ChatColor.GRAY + " (" + info.provider() + ").");
            }
            case "unlink" -> {
                if (args.length < 3) {
                    p.sendMessage(ChatColor.YELLOW + "Использование: /bob guild unlink <id проекта>");
                    return;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[2]);
                if (proj == null || !proj.canManage(p)) { p.sendMessage(ChatColor.RED + "Нет прав или проект не найден."); return; }
                proj.setLinkedSettlement(null);
                proj.setGuildOnly(false);
                plugin.getProjectManager().saveAll();
                plugin.getWebMapService().refreshAllMaps();
                p.sendMessage(plugin.getChatPrefix() + ChatColor.YELLOW + "Проект «" + proj.getDisplayName() + "» отвязан от гильдии.");
            }
            case "only" -> {
                if (args.length < 3) {
                    p.sendMessage(ChatColor.YELLOW + "Использование: /bob guild only <id проекта>");
                    return;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[2]);
                if (proj == null || !proj.canManage(p)) { p.sendMessage(ChatColor.RED + "Нет прав или проект не найден."); return; }
                if (proj.getLinkedSettlement() == null || proj.getLinkedSettlement().isBlank()) {
                    p.sendMessage(ChatColor.RED + "Сначала привяжите проект к гильдии: /bob guild link " + proj.getId());
                    return;
                }
                proj.setGuildOnly(!proj.isGuildOnly());
                plugin.getProjectManager().saveAll();
                p.sendMessage(plugin.getChatPrefix() + (proj.isGuildOnly()
                        ? ChatColor.GOLD + "Включён режим «Только для гильдии " + me.minecavern.projects.service.TownGuildHook.stripProviderPrefix(proj.getLinkedSettlement()) + "»."
                        : ChatColor.GREEN + "Режим «Только для гильдии» отключён — вступать могут все."));
            }
            case "inviteall" -> {
                if (args.length < 3) {
                    p.sendMessage(ChatColor.YELLOW + "Использование: /bob guild inviteall <id проекта>");
                    return;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[2]);
                if (proj == null || !proj.canManage(p)) { p.sendMessage(ChatColor.RED + "Нет прав или проект не найден."); return; }
                int added = plugin.getTownGuildHook().inviteEntireGuildToProject(proj, p);
                if (added < 0) {
                    p.sendMessage(ChatColor.RED + "Вы не состоите в гильдии.");
                } else {
                    p.sendMessage(plugin.getChatPrefix() + ChatColor.GREEN + "В бригаду проекта «" + proj.getDisplayName()
                            + "» добавлено участников гильдии: " + ChatColor.WHITE + added);
                }
            }
            case "call" -> {
                if (args.length < 3) {
                    p.sendMessage(ChatColor.YELLOW + "Использование: /bob guild call <id проекта> [сообщение]");
                    return;
                }
                BuildProject proj = plugin.getProjectManager().getProject(args[2]);
                if (proj == null || !proj.canManage(p)) { p.sendMessage(ChatColor.RED + "Нет прав или проект не найден."); return; }
                if (proj.getLinkedSettlement() == null || proj.getLinkedSettlement().isBlank()) {
                    p.sendMessage(ChatColor.RED + "Проект не привязан к гильдии.");
                    return;
                }
                String msg = args.length >= 4 ? String.join(" ", Arrays.copyOfRange(args, 3, args.length)) : "";
                int sent = plugin.getTownGuildHook().rallyGuildForProject(proj, p, msg);
                p.sendMessage(plugin.getChatPrefix() + ChatColor.GREEN + "Созыв гильдии отправлен (" + sent + " онлайн).");
            }
            default -> {
                p.sendMessage(ChatColor.GOLD + "Команды гильдий (/bob guild):");
                p.sendMessage(ChatColor.YELLOW + " /bob guild projects [название]" + ChatColor.GRAY + " — GUI проектов гильдии");
                p.sendMessage(ChatColor.YELLOW + " /bob guild top" + ChatColor.GRAY + " — рейтинг гильдий сервера");
                p.sendMessage(ChatColor.YELLOW + " /bob guild link|unlink <id>" + ChatColor.GRAY + " — привязать/отвязать проект к вашей гильдии");
                p.sendMessage(ChatColor.YELLOW + " /bob guild only <id>" + ChatColor.GRAY + " — вкл/выкл доступ только для гильдии");
                p.sendMessage(ChatColor.YELLOW + " /bob guild inviteall <id>" + ChatColor.GRAY + " — добавить всю гильдию в бригаду проекта");
                p.sendMessage(ChatColor.YELLOW + " /bob guild call <id> [текст]" + ChatColor.GRAY + " — созвать участников гильдии на стройку");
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
            sender.sendMessage(ChatColor.GREEN + "Сезонная лига сброшена! Запущен: " + name);
        }
    }

    private void handlePriority(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p) || args.length < 4) {
            sender.sendMessage(ChatColor.YELLOW + "Использование: /bob priority <projectId> <MATERIAL> <NORMAL|HIGH|URGENT>");
            return;
        }
        BuildProject proj = plugin.getProjectManager().getProject(args[1]);
        if (proj == null || !proj.canManage(p)) { p.sendMessage(ChatColor.RED + "Нет прав или проект не найден."); return; }
        String key = args[2].contains(":") ? args[2].toLowerCase(Locale.ROOT) : ("vanilla:" + args[2].toUpperCase(Locale.ROOT));
        try {
            MaterialPriority prio = MaterialPriority.valueOf(args[3].toUpperCase(Locale.ROOT));
            proj.setMaterialPriority(key, prio);
            plugin.getProjectManager().saveAll();
            p.sendMessage(ChatColor.GOLD + "Приоритет для " + key + " установлен: " + prio.getDisplay());
        } catch (IllegalArgumentException e) {
            p.sendMessage(ChatColor.RED + "Доступные приоритеты: NORMAL, HIGH, URGENT");
        }
    }

    private void handleProgressQuest(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p) || args.length < 3) {
            sender.sendMessage(ChatColor.GOLD + "=== Квесты на прогресс стройки (спринты) ===");
            sender.sendMessage(ChatColor.YELLOW + "/bob pquest create <id> <HH:mm> <HH:mm> <цель%> [очки]" + ChatColor.GRAY + " — пример: /bob pquest create tavern 16:00 20:00 25 500");
            sender.sendMessage(ChatColor.YELLOW + "/bob pquest info <id>" + ChatColor.GRAY + " — статус активного спринта");
            sender.sendMessage(ChatColor.YELLOW + "/bob pquest stop <id>" + ChatColor.GRAY + " — отменить спринт");
            return;
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        BuildProject proj = plugin.getProjectManager().getProject(args[2]);
        if (proj == null || !proj.canManage(p)) { p.sendMessage(ChatColor.RED + "Нет прав или проект не найден."); return; }

        switch (action) {
            case "create" -> {
                if (args.length < 6) {
                    p.sendMessage(ChatColor.YELLOW + "Использование: /bob pquest create <id> <HH:mm> <HH:mm> <цель%> [очки]");
                    return;
                }
                try {
                    java.time.LocalTime start = java.time.LocalTime.parse(args[3]);
                    java.time.LocalTime end = java.time.LocalTime.parse(args[4]);
                    double pct = Double.parseDouble(args[5]);
                    int pool = args.length >= 7 ? Integer.parseInt(args[6]) : 500;
                    plugin.getBuilderQuestService().scheduleProgressSprint(proj, start, end, pct, pool);
                } catch (Exception e) {
                    p.sendMessage(ChatColor.RED + "Ошибка формата! Время пишите как 16:00 20:00, цель как число (например 25).");
                }
            }
            case "info" -> {
                ProgressSprintQuest q = plugin.getBuilderQuestService().getSprintQuest(proj.getId());
                if (q == null) { p.sendMessage(ChatColor.GRAY + "Для проекта сейчас нет спринта."); return; }
                p.sendMessage(ChatColor.GOLD + "Спринт «" + proj.getDisplayName() + "»: " + q.getStartTime() + "–" + q.getEndTime()
                        + " | Цель: +" + q.getTargetDeltaPercent() + "% | Статус: " + (q.isStarted() ? "ИДЁТ" : "ОЖИДАЕТ"));
            }
            case "stop" -> {
                boolean ok = plugin.getBuilderQuestService().stopProgressSprint(proj.getId());
                p.sendMessage(ok ? ChatColor.YELLOW + "Спринт прогресса остановлен." : ChatColor.GRAY + "Активного спринта нет.");
            }
        }
    }

    private void handleQuest(CommandSender sender, String[] args) {
        if (!checkAdmin(sender) || args.length < 2) {
            sender.sendMessage(ChatColor.YELLOW + "Использование: /bob quest start <id> | stop | list");
            return;
        }
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "start" -> {
                if (args.length < 3) { sender.sendMessage(ChatColor.YELLOW + "Использование: /bob quest start <id>"); return; }
                if (!plugin.getQuestManager().startQuest(args[2])) {
                    sender.sendMessage(ChatColor.RED + "Шаблон квеста '" + args[2] + "' не найден в quests.yml.");
                }
            }
            case "stop" -> plugin.getQuestManager().stopQuest(true);
            case "list" -> {
                sender.sendMessage(ChatColor.GOLD + "Шаблоны квестов:");
                for (ServerQuest q : plugin.getQuestManager().getTemplates()) {
                    sender.sendMessage(ChatColor.YELLOW + " - " + q.getId() + ChatColor.GRAY + " (" + q.getName() + ", цель: " + q.getGoal() + ")");
                }
            }
            default -> sender.sendMessage(ChatColor.YELLOW + "Использование: /bob quest start <id> | stop | list");
        }
    }

    private boolean canCreate(Player p) {
        if (p.hasPermission("boblitematics.create") || p.hasPermission("boblitematics.admin") || p.hasPermission("minecavern.projects.create") || p.hasPermission("minecavern.projects.admin")) return true;
        p.sendMessage(ChatColor.RED + "Нет права boblitematics.create.");
        return false;
    }

    private boolean checkAdmin(CommandSender s) {
        if (s.hasPermission("boblitematics.admin") || s.hasPermission("minecavern.projects.admin")) return true;
        s.sendMessage(ChatColor.RED + "Недостаточно прав (требуется boblitematics.admin).");
        return false;
    }

    private void sendHelp(CommandSender s, int page) {
        if (page == 1) {
            s.sendMessage(ChatColor.GOLD + "═══ Bob Litematics — Справка (стр. 1/2: Игроки и Владельцы) ═══");
            s.sendMessage(ChatColor.YELLOW + "/projects" + ChatColor.GRAY + " — открыть GUI всех зон, материалов, Топ-30 и квестов");
            s.sendMessage(ChatColor.YELLOW + "/bob top <id>" + ChatColor.GRAY + " — открыть таблицу лидеров Топ-30 строителей зоны");
            s.sendMessage(ChatColor.YELLOW + "/bob borders" + ChatColor.GRAY + " — скрыть/показать 3D градиентные границы зон у себя");
            s.sendMessage(ChatColor.YELLOW + "/bob hud" + ChatColor.GRAY + " — вкл/выкл ActionBar/BossBar прогресса при входе в зону");
            s.sendMessage(ChatColor.YELLOW + "/bob outline <id>" + ChatColor.GRAY + " — подсветить границы проекта частицами на 10 сек");
            s.sendMessage(ChatColor.YELLOW + "/bob sync" + ChatColor.GRAY + " — заново загрузить активные схемы Litematica в мод");
            s.sendMessage(ChatColor.YELLOW + "/bob bossbar" + ChatColor.GRAY + " — скрыть/показать BossBar общего квеста");
            s.sendMessage(ChatColor.AQUA + "/bob create <id> <название>" + ChatColor.GRAY + " — создать зону по WorldEdit (или pos1/pos2)");
            s.sendMessage(ChatColor.AQUA + "/bob manage <id>" + ChatColor.GRAY + " — GUI управления зоной (описание, назначение, сдвиг, удаление)");
            s.sendMessage(ChatColor.AQUA + "/bob setdesc <id> <текст>" + ChatColor.GRAY + " / " + ChatColor.AQUA + "/bob setpurpose <id> <текст>");
            s.sendMessage(ChatColor.AQUA + "/bob addhand <id> <кол-во>" + ChatColor.GRAY + " — добавить предмет из руки (ванилла/CraftEngine/IA/Nexo)");
            s.sendMessage(ChatColor.DARK_GRAY + "Введите " + ChatColor.WHITE + "/bob help 2" + ChatColor.DARK_GRAY + " для команд схем, NPC, квестов и администрирования.");
        } else {
            s.sendMessage(ChatColor.GOLD + "═══ Bob Litematics — Справка (стр. 2/2: Схемы, NPC, Админ) ═══");
            s.sendMessage(ChatColor.LIGHT_PURPLE + "/bob schematic list|bind|scan|clear" + ChatColor.GRAY + " — работа с .litematic на сервере");
            s.sendMessage(ChatColor.LIGHT_PURPLE + "/mclitematica" + ChatColor.GRAY + " — (клиентский мод) открыть GUI загрузки/переключения схем");
            s.sendMessage(ChatColor.AQUA + "/bob move <id> <dx> <dy> <dz>" + ChatColor.GRAY + " — сдвинуть зону, границы, NPC и Litematica");
            s.sendMessage(ChatColor.AQUA + "/bob setstorage <id>" + ChatColor.GRAY + " — задать отдельную зону склада сундуков");
            s.sendMessage(ChatColor.AQUA + "/bob settown <id> <название>" + ChatColor.GRAY + " — привязать к городу/гильдии");
            s.sendMessage(ChatColor.AQUA + "/bob hologram <id>" + ChatColor.GRAY + " — поставить 3D-голограмму прогресса над собой");
            s.sendMessage(ChatColor.AQUA + "/bob npc spawn|remove <id>" + ChatColor.GRAY + " — создать/удалить FancyNPC у угла зоны");
            s.sendMessage(ChatColor.AQUA + "/bob transfer <id> <ник>" + ChatColor.GRAY + " — передать права владельца зоны");
            s.sendMessage(ChatColor.GREEN + "/bob importwg <id> <wgRegion> <название>" + ChatColor.GRAY + " — импорт из WorldGuard");
            s.sendMessage(ChatColor.GREEN + "/bob addreq <id> <MATERIAL> <кол-во>" + ChatColor.GRAY + " — добавить материал командой");
            s.sendMessage(ChatColor.GREEN + "/bob setreward <id> <сумма>" + ChatColor.GRAY + " — призовой фонд строителям (Vault)");
            s.sendMessage(ChatColor.GREEN + "/bob top sync <id>" + ChatColor.GRAY + " — синхронизировать Топ-30 из БД CoreProtect");
            s.sendMessage(ChatColor.GREEN + "/bob quest start|stop|list" + ChatColor.GRAY + " | " + ChatColor.GREEN + "/bob resourcepack" + ChatColor.GRAY + " | " + ChatColor.GREEN + "/bob reload");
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
            List<String> cmds = new ArrayList<>(List.of("help", "gui", "search", "list", "guild", "in", "top", "rep", "fund", "team", "supply", "claim", "prizes", "gallery", "league", "borders", "hud", "outline", "sync", "bossbar"));
            if (sender.hasPermission("boblitematics.create") || sender.hasPermission("boblitematics.admin")) {
                cmds.addAll(List.of("create", "createcoords", "setcoords", "announce", "manage", "move", "setdesc", "setpurpose", "settown", "setstorage",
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
                case "rep", "qtop" -> filter(Bukkit.getOnlinePlayers().stream().map(Player::getName).toList(), last);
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
            if ((sub.equals("guild") && List.of("link", "unlink", "only", "inviteall", "call").contains(args[1].toLowerCase(Locale.ROOT))) || sub.equals("npc") || sub.equals("board") || sub.equals("constructor") || sub.equals("cobuilder") || sub.equals("sprint") || sub.equals("pquest") || sub.equals("team") || sub.equals("supply") || (sub.equals("top") && args[1].equalsIgnoreCase("sync"))) {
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
