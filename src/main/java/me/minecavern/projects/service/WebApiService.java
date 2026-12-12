package me.minecavern.projects.service;

import com.sun.net.httpserver.HttpServer;
import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.model.BuildProject;
import me.minecavern.projects.model.SeasonLeagueEntry;
import org.bukkit.ChatColor;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

/**
 * Веб-дашборд / JSON API:
 * - Периодический экспорт plugins/BobLitematics/web/status.json (раз в 30 сек).
 * - Опциональный лёгкий встроенный HTTP-эндпоинт (ВЫКЛЮЧЕН по умолчанию в config.yml).
 */
public class WebApiService {
    private final MineCavernProjectsPlugin plugin;
    private final Path jsonFile;
    private volatile String cachedJson = "{}";
    private HttpServer httpServer;

    public WebApiService(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
        this.jsonFile = plugin.getDataFolder().toPath().resolve("web").resolve("status.json");
    }

    public void start() {
        boolean exportJson = plugin.getConfig().getBoolean("web-api.export-json", true);
        boolean httpEnabled = plugin.getConfig().getBoolean("web-api.http.enabled", false);

        if (exportJson || httpEnabled) {
            long intervalTicks = Math.max(200L, plugin.getConfig().getLong("web-api.refresh-seconds", 30L) * 20L);
            refreshNow();
            plugin.getScheduler().runGlobalTimer(this::refreshNow, intervalTicks, intervalTicks);
        }

        if (httpEnabled) {
            String host = plugin.getConfig().getString("web-api.http.host", "127.0.0.1");
            int port = plugin.getConfig().getInt("web-api.http.port", 8765);
            try {
                httpServer = HttpServer.create(new InetSocketAddress(host, port), 0);
                httpServer.createContext("/api/status", exchange -> {
                    byte[] data = cachedJson.getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
                    exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
                    exchange.sendResponseHeaders(200, data.length);
                    try (OutputStream os = exchange.getResponseBody()) {
                        os.write(data);
                    }
                });
                httpServer.setExecutor(null);
                httpServer.start();
                plugin.getLogger().info("[WebAPI] HTTP-эндпоинт запущен на http://" + host + ":" + port + "/api/status");
            } catch (IOException e) {
                plugin.getLogger().warning("[WebAPI] Не удалось запустить HTTP-сервер: " + e.getMessage());
            }
        }
    }

    public void refreshNow() {
        String json = buildStatusJson();
        this.cachedJson = json;
        if (plugin.getConfig().getBoolean("web-api.export-json", true)) {
            plugin.getScheduler().runAsync(() -> {
                try {
                    Files.createDirectories(jsonFile.getParent());
                    Files.writeString(jsonFile, json, StandardCharsets.UTF_8);
                } catch (IOException ignored) {}
            });
        }
    }

    public void shutdown() {
        if (httpServer != null) {
            httpServer.stop(0);
            httpServer = null;
        }
    }

    public String buildStatusJson() {
        StringBuilder sb = new StringBuilder(2048);
        sb.append("{\n");
        sb.append("  \"server\": \"").append(esc(plugin.getServerBrand())).append("\",\n");
        sb.append("  \"generatedAt\": \"").append(Instant.now()).append("\",\n");
        sb.append("  \"projects\": [\n");
        var projects = plugin.getProjectManager().getProjects().stream().toList();
        for (int i = 0; i < projects.size(); i++) {
            BuildProject p = projects.get(i);
            sb.append("    {");
            sb.append("\"id\":\"").append(esc(p.getId())).append("\",");
            sb.append("\"name\":\"").append(esc(ChatColor.stripColor(p.getDisplayName()))).append("\",");
            sb.append("\"state\":\"").append(p.getState().name()).append("\",");
            sb.append("\"owner\":\"").append(esc(p.getOwnerName())).append("\",");
            sb.append("\"progressPercent\":").append(String.format(Locale.US, "%.2f", p.getOverallPercent())).append(",");
            sb.append("\"members\":").append(p.getAcceptedMemberCount()).append(",");
            sb.append("\"escrowDiamonds\":").append(String.format(Locale.US, "%.1f", p.getPhysicalEscrowDiamonds())).append(",");
            sb.append("\"firstStone\":\"").append(esc(p.getFirstBlockPlacer() != null ? p.getFirstBlockPlacer() : "")).append("\",");
            sb.append("\"lastStone\":\"").append(esc(p.getLastBlockPlacer() != null ? p.getLastBlockPlacer() : "")).append("\"");
            sb.append("}").append(i + 1 < projects.size() ? "," : "").append("\n");
        }
        sb.append("  ],\n");
        sb.append("  \"seasonLeague\": [\n");
        List<SeasonLeagueEntry> top = plugin.getSeasonLeagueService().getTop(10);
        for (int i = 0; i < top.size(); i++) {
            SeasonLeagueEntry e = top.get(i);
            sb.append("    {\"rank\":").append(i + 1)
                    .append(",\"player\":\"").append(esc(e.getPlayerName())).append("\"")
                    .append(",\"score\":").append(e.getTotalScore())
                    .append("}").append(i + 1 < top.size() ? "," : "").append("\n");
        }
        sb.append("  ]\n");
        sb.append("}\n");
        return sb.toString();
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", "");
    }
}
