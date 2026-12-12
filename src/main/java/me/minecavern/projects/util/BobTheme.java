package me.minecavern.projects.util;

import net.kyori.adventure.text.format.TextColor;
import net.md_5.bungee.api.ChatColor;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Фирменная цветовая палитра Bob Litematics («Медь, Шалфей и Пергамент»).
 * Мягкие архитектурные RGB-оттенки без резкого стандартного жёлтого и синего.
 */
public final class BobTheme {
    private static final Pattern HEX_PATTERN = Pattern.compile("&#([A-Fa-f0-9]{6})");

    // Legacy RGB-строки для чата, GUI, лора и голограмм
    public static final String COPPER   = ChatColor.of("#E09145").toString(); // Главный тёплый медный акцент
    public static final String SAND     = ChatColor.of("#E8C496").toString(); // Мягкий пергамент (вместо жёлтого)
    public static final String SAGE     = ChatColor.of("#6FD6A5").toString(); // Шалфейно-мятный (вместо синего/голубого)
    public static final String MOSS     = ChatColor.of("#4FA882").toString(); // Глубокий мох (вместо тёмно-бирюзового)
    public static final String EMERALD  = ChatColor.of("#5CCB8F").toString(); // Спокойный изумруд (успех/готово)
    public static final String CORAL    = ChatColor.of("#E06C75").toString(); // Приглушённый коралл (ошибка/важно)
    public static final String ROSE     = ChatColor.of("#D988B9").toString(); // Пыльная роза (схемы/особое)
    public static final String IVORY    = ChatColor.of("#F4EFEA").toString(); // Тёплая слоновая кость (основной текст)
    public static final String SLATE    = ChatColor.of("#A8A29E").toString(); // Тёплый камень (подписи и лор)
    public static final String CHARCOAL = ChatColor.of("#6E6A66").toString(); // Графит (разделители)

    // Adventure TextColor для нативных Paper Dialogs и ActionBar
    public static final TextColor TC_COPPER   = TextColor.color(0xE09145);
    public static final TextColor TC_SAND     = TextColor.color(0xE8C496);
    public static final TextColor TC_SAGE     = TextColor.color(0x6FD6A5);
    public static final TextColor TC_MOSS     = TextColor.color(0x4FA882);
    public static final TextColor TC_EMERALD  = TextColor.color(0x5CCB8F);
    public static final TextColor TC_CORAL    = TextColor.color(0xE06C75);
    public static final TextColor TC_ROSE     = TextColor.color(0xD988B9);
    public static final TextColor TC_IVORY    = TextColor.color(0xF4EFEA);
    public static final TextColor TC_SLATE    = TextColor.color(0xA8A29E);
    public static final TextColor TC_CHARCOAL = TextColor.color(0x6E6A66);

    private BobTheme() {}

    /**
     * Поддерживает как RGB-коды формата &#RRGGBB, так и обычные &-коды.
     */
    public static String colorize(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        Matcher m = HEX_PATTERN.matcher(raw);
        StringBuilder sb = new StringBuilder(raw.length() + 16);
        while (m.find()) {
            m.appendReplacement(sb, Matcher.quoteReplacement(ChatColor.of("#" + m.group(1)).toString()));
        }
        m.appendTail(sb);
        return org.bukkit.ChatColor.translateAlternateColorCodes('&', sb.toString());
    }
}
