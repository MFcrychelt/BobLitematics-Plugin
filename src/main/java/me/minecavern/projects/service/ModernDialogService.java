package me.minecavern.projects.service;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.model.AntiMisplaceMode;
import me.minecavern.projects.model.BuildProject;
import me.minecavern.projects.model.StorageCategory;
import me.minecavern.projects.model.StorageRegistry;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Современные нативные диалоговые меню Paper 1.21.11 / 26.3 (ползунки, списки, переключатели, поля ввода)
 * по образцу ModernMenu — используются для удобной настройки Умного склада и категорий.
 */
public class ModernDialogService {
    private final MineCavernProjectsPlugin plugin;

    public ModernDialogService(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * Диалог создания новой категории ресурсов склада с выбором пресета и переходом в интерактивный GUI-сундук (Вариант A).
     */
    public void openCreateCategoryDialog(Player player, BuildProject project) {
        if (player == null || project == null || !project.canManage(player)) return;
        player.closeInventory();

        List<SingleOptionDialogInput.OptionEntry> presets = List.of(
                SingleOptionDialogInput.OptionEntry.create("EMPTY", Component.text("Пустая (наполню в сундуке)", me.minecavern.projects.util.BobTheme.TC_SLATE), true),
                SingleOptionDialogInput.OptionEntry.create("WOOD", Component.text("Всё дерево (брёвна, доски, ступеньки)", me.minecavern.projects.util.BobTheme.TC_COPPER), false),
                SingleOptionDialogInput.OptionEntry.create("STONE", Component.text("Весь камень (сланец, кирпич, туф)", me.minecavern.projects.util.BobTheme.TC_IVORY), false),
                SingleOptionDialogInput.OptionEntry.create("DYES", Component.text("Все красители, шерсть и бетон", me.minecavern.projects.util.BobTheme.TC_ROSE), false),
                SingleOptionDialogInput.OptionEntry.create("ALL_PROJECT", Component.text("Стройка (любые ресурсы схемы)", me.minecavern.projects.util.BobTheme.TC_EMERALD), false)
        );

        List<DialogInput> inputs = List.of(
                DialogInput.text("cat_name", 220, Component.text("Название категории (напр. Дерево, Красители)", me.minecavern.projects.util.BobTheme.TC_SAGE),
                        true, "", 32, null),
                DialogInput.singleOption("cat_preset", 220, presets, Component.text("Стартовый пресет наполнения", me.minecavern.projects.util.BobTheme.TC_SAND), true)
        );

        ActionButton createBtn = ActionButton.create(
                Component.text("✓ Создать и открыть сундук", me.minecavern.projects.util.BobTheme.TC_EMERALD),
                Component.text("Создаст категорию и откроет сундук для добавления примеров блоков", me.minecavern.projects.util.BobTheme.TC_SLATE),
                170,
                DialogAction.customClick((DialogResponseView resp, net.kyori.adventure.audience.Audience aud) -> {
                    if (!(aud instanceof Player p)) return;
                    String rawName = resp.getText("cat_name");
                    String preset = resp.getText("cat_preset");
                    String name = (rawName == null || rawName.isBlank()) ? defaultPresetName(preset) : rawName.trim();
                    plugin.getScheduler().runGlobal(() -> {
                        StorageCategory cat = plugin.getSmartStorageService().createCategoryWithPreset(project, name, preset);
                        plugin.getProjectManager().saveAll();
                        p.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "Категория «" + cat.getDisplayName()
                                + "» создана! Перетащите примеры блоков в открывшийся сундук (предметы не тратятся).");
                        plugin.getGuiManager().openCategoryChestEditor(p, project, cat);
                    });
                }, ClickCallback.Options.builder().uses(1).build())
        );

        ActionButton cancelBtn = ActionButton.create(
                Component.text("← Назад", me.minecavern.projects.util.BobTheme.TC_SLATE),
                Component.text("Вернуться в меню Умного склада", me.minecavern.projects.util.BobTheme.TC_SLATE),
                100,
                DialogAction.customClick((resp, aud) -> {
                    if (aud instanceof Player p) {
                        plugin.getScheduler().runGlobal(() -> plugin.getGuiManager().openStorageHubMenu(p, project));
                    }
                }, ClickCallback.Options.builder().uses(1).build())
        );

        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(Component.text("Новая категория склада: " + ChatColor.stripColor(project.getDisplayName()), me.minecavern.projects.util.BobTheme.TC_SAGE))
                        .body(List.of(DialogBody.plainMessage(
                                Component.text("Укажите название (оно же используется на табличках [bob]) и выберите стартовый пресет.", me.minecavern.projects.util.BobTheme.TC_SLATE))))
                        .inputs(inputs)
                        .build())
                .type(DialogType.multiAction(List.of(createBtn, cancelBtn), null, 2))
        );

        showDialogSafely(player, dialog, "Используйте /bob storage cat для создания категории.");
    }

    /**
     * Диалог настроек Умного склада с ползунками (макс. длина ряда, радиус подсветки отладки) и переключателями фильтра мусора.
     */
    public void openStorageSettingsDialog(Player player, BuildProject project) {
        if (player == null || project == null || !project.canManage(player)) return;
        player.closeInventory();

        StorageRegistry reg = project.getStorageRegistry();
        String curFilter = reg.getTrashFilterMode().toUpperCase(Locale.ROOT);
        int curDebugRadius = plugin.getStorageDebugVisualizer().getPlayerRadius(player.getUniqueId());

        List<SingleOptionDialogInput.OptionEntry> filterOptions = List.of(
                SingleOptionDialogInput.OptionEntry.create("INHERIT", Component.text("По конфигу сервера", me.minecavern.projects.util.BobTheme.TC_SLATE), curFilter.equals("INHERIT")),
                SingleOptionDialogInput.OptionEntry.create("REJECT_DROP", Component.text("Запрещать лишнее (REJECT_DROP)", me.minecavern.projects.util.BobTheme.TC_CORAL), curFilter.equals("REJECT_DROP")),
                SingleOptionDialogInput.OptionEntry.create("IGNORE_LOG", Component.text("Не засчитывать + в журнал (IGNORE_LOG)", me.minecavern.projects.util.BobTheme.TC_SAND), curFilter.equals("IGNORE_LOG")),
                SingleOptionDialogInput.OptionEntry.create("OFF", Component.text("Фильтр выключен (OFF)", me.minecavern.projects.util.BobTheme.TC_CHARCOAL), curFilter.equals("OFF"))
        );

        List<DialogInput> inputs = List.of(
                DialogInput.singleOption("filter_mode", 230, filterOptions, Component.text("Фильтр «мусора» на складе", me.minecavern.projects.util.BobTheme.TC_COPPER), true),
                DialogInput.numberRange("max_row", 230, Component.text("Макс. длина ряда на 1 табличку [bob]", me.minecavern.projects.util.BobTheme.TC_SAGE),
                        "%s: %s шт.", 8.0f, 64.0f, (float) reg.getMaxRowLength(), 4.0f),
                DialogInput.numberRange("debug_radius", 230, Component.text("Радиус подсветки отладки склада", me.minecavern.projects.util.BobTheme.TC_ROSE),
                        "%s: %s бл.", 8.0f, 48.0f, (float) curDebugRadius, 4.0f),
                DialogInput.bool("only_req", Component.text("Принимать только блоки, нужные схеме", me.minecavern.projects.util.BobTheme.TC_EMERALD),
                        reg.isOnlyRequiredInSchematic(), "true", "false"),
                DialogInput.bool("protect_build", Component.text("Защищать помеченные сундуки от сноса строителями", me.minecavern.projects.util.BobTheme.TC_SAND),
                        reg.isProtectContainersFromBuilders(), "true", "false")
        );

        ActionButton saveBtn = ActionButton.create(
                Component.text("✓ Сохранить настройки", me.minecavern.projects.util.BobTheme.TC_EMERALD),
                Component.text("Применит настройки фильтра, ползунки длины ряда и радиуса отладки", me.minecavern.projects.util.BobTheme.TC_SLATE),
                170,
                DialogAction.customClick((DialogResponseView resp, net.kyori.adventure.audience.Audience aud) -> {
                    if (!(aud instanceof Player p)) return;
                    String fm = resp.getText("filter_mode");
                    Float maxRow = resp.getFloat("max_row");
                    Float dbgRad = resp.getFloat("debug_radius");
                    Boolean onlyReq = resp.getBoolean("only_req");
                    Boolean protect = resp.getBoolean("protect_build");

                    plugin.getScheduler().runGlobal(() -> {
                        if (fm != null && !fm.isBlank()) reg.setTrashFilterMode(fm);
                        if (maxRow != null) reg.setMaxRowLength(Math.round(maxRow));
                        if (dbgRad != null) plugin.getStorageDebugVisualizer().setPlayerRadius(p.getUniqueId(), Math.round(dbgRad));
                        if (onlyReq != null) reg.setOnlyRequiredInSchematic(onlyReq);
                        if (protect != null) reg.setProtectContainersFromBuilders(protect);
                        plugin.getProjectManager().saveAll();
                        p.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "Настройки Умного склада сохранены!");
                        plugin.getGuiManager().openStorageHubMenu(p, project);
                    });
                }, ClickCallback.Options.builder().uses(1).build())
        );

        ActionButton backBtn = ActionButton.create(
                Component.text("← Назад", me.minecavern.projects.util.BobTheme.TC_SLATE),
                Component.text("Вернуться без сохранения", me.minecavern.projects.util.BobTheme.TC_SLATE),
                100,
                DialogAction.customClick((resp, aud) -> {
                    if (aud instanceof Player p) {
                        plugin.getScheduler().runGlobal(() -> plugin.getGuiManager().openStorageHubMenu(p, project));
                    }
                }, ClickCallback.Options.builder().uses(1).build())
        );

        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(Component.text("Настройки склада: " + ChatColor.stripColor(project.getDisplayName()), me.minecavern.projects.util.BobTheme.TC_COPPER))
                        .body(List.of(DialogBody.plainMessage(
                                Component.text("Используйте ползунки и переключатели для точной настройки склада проекта.", me.minecavern.projects.util.BobTheme.TC_SLATE))))
                        .inputs(inputs)
                        .build())
                .type(DialogType.multiAction(List.of(saveBtn, backBtn), null, 2))
        );

        showDialogSafely(player, dialog, "Настройки склада доступны в меню или через config.yml.");
    }


    /**
     * Современный диалог создания Бартерного контракта (ползунок стаков + выбор дефицитного материала).
     * Физическая награда берётся прямо из основной руки игрока!
     */
    public void openCreateBarterDialog(Player player, BuildProject project) {
        if (player == null || project == null || !project.canManage(player)) return;
        var hand = player.getInventory().getItemInMainHand();
        if (hand.getType().isAir()) {
            player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.CORAL + "Возьмите в основную руку физическую награду (например, 32 Алмаза), затем нажмите снова!");
            return;
        }
        player.closeInventory();

        List<SingleOptionDialogInput.OptionEntry> matEntries = new ArrayList<>();
        boolean first = true;
        for (var mp : project.getProgressCache().values()) {
            if (mp.isComplete()) continue;
            String pretty = plugin.getCustomItemService().prettyName(mp.getItemKey());
            matEntries.add(SingleOptionDialogInput.OptionEntry.create(mp.getItemKey(),
                    Component.text(pretty + " (ост. " + mp.getRemainingToGather() + ")", me.minecavern.projects.util.BobTheme.TC_IVORY), first));
            first = false;
            if (matEntries.size() >= 12) break;
        }
        if (matEntries.isEmpty()) {
            matEntries.add(SingleOptionDialogInput.OptionEntry.create("vanilla:COBBLED_DEEPSLATE",
                    Component.text("Глубинный сланец", me.minecavern.projects.util.BobTheme.TC_IVORY), true));
        }

        List<DialogInput> inputs = List.of(
                DialogInput.singleOption("req_mat", 230, matEntries, Component.text("Какой ресурс нужно принести?", me.minecavern.projects.util.BobTheme.TC_SAGE), true),
                DialogInput.numberRange("stacks", 230, Component.text("Количество (в стаках по 64 шт.)", me.minecavern.projects.util.BobTheme.TC_COPPER),
                        "%s: %s ст.", 1.0f, 32.0f, 4.0f, 1.0f)
        );

        ActionButton createBtn = ActionButton.create(
                Component.text("✓ Создать контракт (залог из руки)", me.minecavern.projects.util.BobTheme.TC_EMERALD),
                Component.text("Зарезервирует " + hand.getType().name() + " ×" + hand.getAmount() + " из вашей руки", me.minecavern.projects.util.BobTheme.TC_SLATE),
                195,
                DialogAction.customClick((DialogResponseView resp, net.kyori.adventure.audience.Audience aud) -> {
                    if (!(aud instanceof Player p)) return;
                    String matKey = resp.getText("req_mat");
                    Float stacks = resp.getFloat("stacks");
                    int qty = Math.max(64, Math.round(stacks != null ? stacks : 1.0f) * 64);
                    plugin.getScheduler().runGlobal(() -> {
                        plugin.getVanillaEconomyService().createBarterContract(project, p, matKey, qty, p.getInventory().getItemInMainHand());
                        plugin.getGuiManager().openSupplyMenu(p, project);
                    });
                }, ClickCallback.Options.builder().uses(1).build())
        );

        ActionButton cancelBtn = ActionButton.create(
                Component.text("← Назад", me.minecavern.projects.util.BobTheme.TC_SLATE),
                Component.text("Отмена", me.minecavern.projects.util.BobTheme.TC_SLATE),
                90,
                DialogAction.customClick((resp, aud) -> {
                    if (aud instanceof Player p) plugin.getScheduler().runGlobal(() -> plugin.getGuiManager().openSupplyMenu(p, project));
                }, ClickCallback.Options.builder().uses(1).build())
        );

        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(Component.text("Бартерный контракт", me.minecavern.projects.util.BobTheme.TC_COPPER))
                        .body(List.of(DialogBody.plainMessage(
                                Component.text("Награда из вашей руки: " + hand.getType().name() + " ×" + hand.getAmount() + ". Выберите нужный ресурс и объём.", me.minecavern.projects.util.BobTheme.TC_SLATE))))
                        .inputs(inputs)
                        .build())
                .type(DialogType.multiAction(List.of(createBtn, cancelBtn), null, 2))
        );
        showDialogSafely(player, dialog, "Для бартерного контракта используйте клиент Java 1.21.11+.");
    }

    /**
     * Современный диалог требований специализаций для входа в проект (3 ползунка 0..10).
     */
    public void openSpecRequirementsDialog(Player player, BuildProject project) {
        if (player == null || project == null || !project.canManage(player)) return;
        player.closeInventory();

        List<DialogInput> inputs = List.of(
                DialogInput.numberRange("min_sup", 220, Component.text("Мин. уровень «Снабженец» (0 = не требуется)", me.minecavern.projects.util.BobTheme.TC_SAND),
                        "%s: Ур. %s", 0.0f, 10.0f, (float) project.getMinSupplierLevel(), 1.0f),
                DialogInput.numberRange("min_mas", 220, Component.text("Мин. уровень «Каменщик» (0 = не требуется)", me.minecavern.projects.util.BobTheme.TC_EMERALD),
                        "%s: Ур. %s", 0.0f, 10.0f, (float) project.getMinMasonLevel(), 1.0f),
                DialogInput.numberRange("min_dec", 220, Component.text("Мин. уровень «Декоратор» (0 = не требуется)", me.minecavern.projects.util.BobTheme.TC_ROSE),
                        "%s: Ур. %s", 0.0f, 10.0f, (float) project.getMinDecoratorLevel(), 1.0f)
        );

        ActionButton saveBtn = ActionButton.create(
                Component.text("✓ Сохранить требования", me.minecavern.projects.util.BobTheme.TC_EMERALD),
                Component.text("Игроки ниже этих уровней не смогут вступить в проект", me.minecavern.projects.util.BobTheme.TC_SLATE),
                170,
                DialogAction.customClick((DialogResponseView resp, net.kyori.adventure.audience.Audience aud) -> {
                    if (!(aud instanceof Player p)) return;
                    Float s = resp.getFloat("min_sup");
                    Float m = resp.getFloat("min_mas");
                    Float d = resp.getFloat("min_dec");
                    plugin.getScheduler().runGlobal(() -> {
                        if (s != null) project.setMinSupplierLevel(Math.round(s));
                        if (m != null) project.setMinMasonLevel(Math.round(m));
                        if (d != null) project.setMinDecoratorLevel(Math.round(d));
                        plugin.getProjectManager().saveAll();
                        p.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "Требования специализаций для проекта сохранены!");
                        plugin.getGuiManager().openTeamMenu(p, project);
                    });
                }, ClickCallback.Options.builder().uses(1).build())
        );

        ActionButton cancelBtn = ActionButton.create(
                Component.text("← Назад", me.minecavern.projects.util.BobTheme.TC_SLATE),
                Component.text("Отмена", me.minecavern.projects.util.BobTheme.TC_SLATE),
                90,
                DialogAction.customClick((resp, aud) -> {
                    if (aud instanceof Player p) plugin.getScheduler().runGlobal(() -> plugin.getGuiManager().openTeamMenu(p, project));
                }, ClickCallback.Options.builder().uses(1).build())
        );

        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(Component.text("Порог специализаций", me.minecavern.projects.util.BobTheme.TC_SAGE))
                        .body(List.of(DialogBody.plainMessage(
                                Component.text("Задайте минимальные уровни навыков для вступления в закрытый/элитный проект.", me.minecavern.projects.util.BobTheme.TC_SLATE))))
                        .inputs(inputs)
                        .build())
                .type(DialogType.multiAction(List.of(saveBtn, cancelBtn), null, 2))
        );
        showDialogSafely(player, dialog, "Диалоги специализаций требуют клиент Java 1.21.11+.");
    }

    /**
     * Современный диалог настроек Умной стройки (Этап 3):
     * Anti-Misplace, Очередь слоёв, Порог перехода слоя (90-100%) и Золотой блок.
     */
    public void openSmartBuildDialog(Player player, BuildProject project) {
        if (player == null || project == null || !project.canManage(player)) return;
        player.closeInventory();

        AntiMisplaceMode curMode = project.getAntiMisplaceMode();
        List<SingleOptionDialogInput.OptionEntry> misplaceOpts = List.of(
                SingleOptionDialogInput.OptionEntry.create("OFF", Component.text("Выключен (OFF)", me.minecavern.projects.util.BobTheme.TC_SLATE), curMode == AntiMisplaceMode.OFF),
                SingleOptionDialogInput.OptionEntry.create("HIGHLIGHT", Component.text("Подсветка ошибки + ActionBar", me.minecavern.projects.util.BobTheme.TC_SAND), curMode == AntiMisplaceMode.HIGHLIGHT),
                SingleOptionDialogInput.OptionEntry.create("STRICT_CANCEL", Component.text("Строгий (отменять неверный блок)", me.minecavern.projects.util.BobTheme.TC_CORAL), curMode == AntiMisplaceMode.STRICT_CANCEL)
        );

        List<DialogInput> inputs = List.of(
                DialogInput.singleOption("misplace_mode", 230, misplaceOpts, Component.text("Проверка блоков (Anti-Misplace)", me.minecavern.projects.util.BobTheme.TC_SAGE), true),
                DialogInput.bool("layer_queue", Component.text("Режим «Очередь слоёв» (авто-переход + Финишёр)", me.minecavern.projects.util.BobTheme.TC_EMERALD),
                        project.isLayerQueueEnabled(), "true", "false"),
                DialogInput.numberRange("layer_thresh", 230, Component.text("Порог завершения слоя (%)", me.minecavern.projects.util.BobTheme.TC_COPPER),
                        "%s: %s%%", 90.0f, 100.0f, (float) project.getLayerQueueThreshold(), 1.0f),
                DialogInput.bool("golden_block", Component.text("«Золотой блок» (случайная точка фокуса +40 очков)", me.minecavern.projects.util.BobTheme.TC_SAND),
                        project.isGoldenBlockEnabled(), "true", "false")
        );

        ActionButton saveBtn = ActionButton.create(
                Component.text("✓ Сохранить настройки", me.minecavern.projects.util.BobTheme.TC_EMERALD),
                Component.text("Применит настройки умной стройки к проекту", me.minecavern.projects.util.BobTheme.TC_SLATE),
                170,
                DialogAction.customClick((DialogResponseView resp, net.kyori.adventure.audience.Audience aud) -> {
                    if (!(aud instanceof Player p)) return;
                    String mm = resp.getText("misplace_mode");
                    Boolean lq = resp.getBoolean("layer_queue");
                    Float lt = resp.getFloat("layer_thresh");
                    Boolean gb = resp.getBoolean("golden_block");
                    plugin.getScheduler().runGlobal(() -> {
                        if (mm != null && !mm.isBlank()) project.setAntiMisplaceMode(AntiMisplaceMode.fromString(mm));
                        if (lq != null) project.setLayerQueueEnabled(lq);
                        if (lt != null) project.setLayerQueueThreshold(Math.round(lt));
                        if (gb != null) project.setGoldenBlockEnabled(gb);
                        plugin.getProjectManager().saveAll();
                        p.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.EMERALD + "Настройки Умной стройки сохранены!");
                        plugin.getGuiManager().openZoneManager(p, project);
                    });
                }, ClickCallback.Options.builder().uses(1).build())
        );

        ActionButton cancelBtn = ActionButton.create(
                Component.text("← Назад", me.minecavern.projects.util.BobTheme.TC_SLATE),
                Component.text("Вернуться без сохранения", me.minecavern.projects.util.BobTheme.TC_SLATE),
                90,
                DialogAction.customClick((resp, aud) -> {
                    if (aud instanceof Player p) plugin.getScheduler().runGlobal(() -> plugin.getGuiManager().openZoneManager(p, project));
                }, ClickCallback.Options.builder().uses(1).build())
        );

        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(Component.text("Умная стройка: " + ChatColor.stripColor(project.getDisplayName()), me.minecavern.projects.util.BobTheme.TC_SAGE))
                        .body(List.of(DialogBody.plainMessage(
                                Component.text("Настройте проверку блоков по .litematic, очередь слоёв и Золотой блок.", me.minecavern.projects.util.BobTheme.TC_SLATE))))
                        .inputs(inputs)
                        .build())
                .type(DialogType.multiAction(List.of(saveBtn, cancelBtn), null, 2))
        );
        showDialogSafely(player, dialog, "Настройки Умной стройки требуют клиент Java 1.21.11+.");
    }

    private void showDialogSafely(Player player, Dialog dialog, String fallbackHint) {
        if (plugin.getBedrockHook() != null && plugin.getBedrockHook().isBedrockPlayer(player)) {
            player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAND + "Нативные диалоги Paper недоступны на Bedrock. " + fallbackHint);
            return;
        }
        try {
            player.showDialog(dialog);
        } catch (Throwable t) {
            plugin.getLogger().warning("[ModernDialog] Ошибка открытия диалога для " + player.getName() + ": " + t.getMessage());
            player.sendMessage(plugin.getChatPrefix() + me.minecavern.projects.util.BobTheme.SAND + "Не удалось открыть диалоговое окно. " + fallbackHint);
        }
    }

    private String defaultPresetName(String preset) {
        if (preset == null) return "Ресурсы";
        return switch (preset) {
            case "WOOD" -> "Дерево";
            case "STONE" -> "Камень";
            case "DYES" -> "Красители";
            case "ALL_PROJECT" -> "Стройка";
            default -> "Ресурсы";
        };
    }
}
