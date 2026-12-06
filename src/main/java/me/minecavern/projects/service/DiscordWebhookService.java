package me.minecavern.projects.service;

import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.model.BuildProject;
import me.minecavern.projects.model.BuilderStat;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Locale;

/**
 * Автономная асинхронная отправка красивых Discord Embed-уведомлений (без сторонних зависимостей).
 */
public class DiscordWebhookService {
    private final MineCavernProjectsPlugin plugin;
    private final HttpClient http;

    public DiscordWebhookService(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    public boolean isEnabled() {
        return plugin.getConfig().getBoolean("discord-webhook.enabled", false)
                && !plugin.getConfig().getString("discord-webhook.url", "").isBlank();
    }

    public void notifyBlueprintUpdated(BuildProject project, String uploaderName, int blockTypes) {
        if (!isEnabled()) return;
        String desc = "Строитель **" + escape(uploaderName) + "** обновил схему Litematica.\n"
                + "Координаты: `" + project.getBuildRegion().getCenterX() + ", "
                + project.getBuildRegion().getCenterY() + ", " + project.getBuildRegion().getCenterZ() + "`\n"
                + "Типов блоков к сбору: **" + blockTypes + "**";
        sendEmbed("📐 Новая схема стройки: " + clean(project.getDisplayName()), desc, 10181046);
    }

    public void notifyMilestone(BuildProject project, int milestone) {
        if (!isEnabled()) return;
        String desc = "Прогресс стройки достиг **" + milestone + "%**!\n"
                + "Построено в зоне: **" + String.format(Locale.US, "%.1f%%", project.getBuiltPercent()) + "**\n"
                + "Сундуков на складе: **" + project.getContainerCount() + "**";
        sendEmbed("🏗 Веха стройки: " + clean(project.getDisplayName()), desc, 15844367);
    }

    public void notifyCompleted(BuildProject project, double rewardPool) {
        if (!isEnabled()) return;
        StringBuilder sb = new StringBuilder();
        sb.append("Строительный проект успешно завершён!\n");
        if (rewardPool > 0) {
            sb.append("Призовой фонд распределён между строителями: **").append((int) rewardPool).append(" опалов**\n");
        }
        List<BuilderStat> top = project.getTopBuilders(5);
        if (!top.isEmpty()) {
            sb.append("\n**Топ-5 строителей (CoreProtect):**\n");
            int rank = 1;
            for (BuilderStat bs : top) {
                sb.append(rank++).append(". **").append(escape(bs.getPlayerName())).append("** — ")
                        .append(bs.getNetPlaced()).append(" блоков\n");
            }
        }
        sendEmbed("🎉 Проект завершён: " + clean(project.getDisplayName()), sb.toString(), 3066993);
    }

    private void sendEmbed(String title, String description, int color) {
        String url = plugin.getConfig().getString("discord-webhook.url", "").trim();
        String username = plugin.getConfig().getString("discord-webhook.username", "Bob Litematics");
        String json = "{"
                + "\"username\":\"" + escape(username) + "\","
                + "\"embeds\":[{"
                + "\"title\":\"" + escape(title) + "\","
                + "\"description\":\"" + description + "\","
                + "\"color\":" + color
                + "}]}";

        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create(url))
                        .header("Content-Type", "application/json")
                        .timeout(Duration.ofSeconds(6))
                        .POST(HttpRequest.BodyPublishers.ofString(json))
                        .build();
                http.send(req, HttpResponse.BodyHandlers.discarding());
            } catch (Exception e) {
                plugin.getLogger().warning("Ошибка отправки Discord Webhook: " + e.getMessage());
            }
        });
    }

    private String clean(String s) {
        return ChatColor.stripColor(s != null ? s : "");
    }

    private String escape(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
