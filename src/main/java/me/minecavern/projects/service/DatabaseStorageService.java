package me.minecavern.projects.service;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import me.minecavern.projects.MineCavernProjectsPlugin;
import me.minecavern.projects.model.BuildProject;
import me.minecavern.projects.model.BuilderStat;
import org.bukkit.Bukkit;

import java.sql.*;
import java.util.*;

/**
 * Высокопроизводительное хранилище MySQL / MariaDB на базе HikariCP:
 * - Полностью асинхронный пул соединений (никогда не блокирует главный поток сервера).
 * - Индексированные таблицы и батч-запросы INSERT ... ON DUPLICATE KEY UPDATE.
 * - Поддержка мультисерверной синхронизации статистики Топ-30 (совместимо с HuskSync-сетями).
 */
public class DatabaseStorageService {
    private final MineCavernProjectsPlugin plugin;
    private HikariDataSource dataSource;
    private String prefix;
    private boolean enabled = false;
    private final boolean huskSyncPresent;

    public DatabaseStorageService(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
        this.huskSyncPresent = Bukkit.getPluginManager().isPluginEnabled("HuskSync");
        init();
    }

    private void init() {
        String type = plugin.getConfig().getString("storage.type", "YAML").toUpperCase(Locale.ROOT);
        if (!type.equals("MYSQL") && !type.equals("MARIADB")) return;

        this.prefix = plugin.getConfig().getString("storage.table-prefix", "mcp_").replaceAll("[^a-zA-Z0-9_]", "");
        String host = plugin.getConfig().getString("storage.host", "127.0.0.1");
        int port = plugin.getConfig().getInt("storage.port", 3306);
        String db = plugin.getConfig().getString("storage.database", "minecavern_projects");
        String user = plugin.getConfig().getString("storage.username", "root");
        String pass = plugin.getConfig().getString("storage.password", "");
        int poolSize = Math.max(2, Math.min(16, plugin.getConfig().getInt("storage.pool-size", 6)));
        boolean useSsl = plugin.getConfig().getBoolean("storage.use-ssl", false);

        try {
            HikariConfig hc = new HikariConfig();
            String protocol = type.equals("MARIADB") ? "mariadb" : "mysql";
            hc.setJdbcUrl("jdbc:" + protocol + "://" + host + ":" + port + "/" + db
                    + "?useSSL=" + useSsl + "&autoReconnect=true&useUnicode=true&characterEncoding=utf8");
            hc.setUsername(user);
            hc.setPassword(pass);
            hc.setMaximumPoolSize(poolSize);
            hc.setMinimumIdle(2);
            hc.setConnectionTimeout(5000);
            hc.setPoolName("MineCavernProjects-DB");
            // Оптимизация батчей MySQL/MariaDB
            hc.addDataSourceProperty("cachePrepStmts", "true");
            hc.addDataSourceProperty("prepStmtCacheSize", "250");
            hc.addDataSourceProperty("prepStmtCacheSqlLimit", "2048");
            hc.addDataSourceProperty("useServerPrepStmts", "true");
            hc.addDataSourceProperty("rewriteBatchedStatements", "true");

            this.dataSource = new HikariDataSource(hc);
            createTables();
            this.enabled = true;
            plugin.getLogger().info("Подключено высокопроизводительное хранилище " + type
                    + " (HikariCP, HuskSync=" + huskSyncPresent + ").");

            long syncSec = plugin.getConfig().getLong("storage.cross-server-sync-seconds", 30L);
            if (syncSec > 0) {
                plugin.getScheduler().runAsyncTimer(this::pullAllBuilderStatsFromDb, syncSec, syncSec);
            }
        } catch (Exception e) {
            plugin.getLogger().severe("Не удалось подключиться к " + type + ", используется локальный YAML: " + e.getMessage());
            this.enabled = false;
        }
    }

    public boolean isEnabled() { return enabled; }
    public boolean isHuskSyncPresent() { return huskSyncPresent; }

    private void createTables() throws SQLException {
        try (Connection conn = dataSource.getConnection(); Statement st = conn.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS `" + prefix + "builder_stats` ("
                    + "`project_id` VARCHAR(64) NOT NULL,"
                    + "`player_key` VARCHAR(36) NOT NULL,"
                    + "`player_name` VARCHAR(36) NOT NULL,"
                    + "`placed` INT NOT NULL DEFAULT 0,"
                    + "`broken` INT NOT NULL DEFAULT 0,"
                    + "PRIMARY KEY (`project_id`, `player_key`),"
                    + "INDEX `idx_proj_placed` (`project_id`, `placed` DESC)"
                    + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;");
        }
    }

    /**
     * Асинхронный батч-апсерт статистики строителей в MySQL/MariaDB.
     */
    public void saveBuilderStatsAsync(BuildProject project) {
        if (!enabled || project.getBuilderStats().isEmpty()) return;
        String projectId = project.getId();
        List<BuilderStat> snapshot = new ArrayList<>(project.getBuilderStats().values());

        plugin.getScheduler().runAsync(() -> {
            String sql = "INSERT INTO `" + prefix + "builder_stats` (project_id, player_key, player_name, placed, broken) "
                    + "VALUES (?, ?, ?, ?, ?) "
                    + "ON DUPLICATE KEY UPDATE player_name=VALUES(player_name), placed=GREATEST(placed, VALUES(placed)), broken=GREATEST(broken, VALUES(broken))";
            try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
                for (BuilderStat bs : snapshot) {
                    ps.setString(1, projectId);
                    ps.setString(2, bs.getPlayerName().toLowerCase(Locale.ROOT));
                    ps.setString(3, bs.getPlayerName());
                    ps.setInt(4, bs.getPlaced());
                    ps.setInt(5, bs.getBroken());
                    ps.addBatch();
                }
                ps.executeBatch();
            } catch (SQLException e) {
                plugin.getLogger().warning("Ошибка батч-записи builder_stats в БД: " + e.getMessage());
            }
        });
    }

    /**
     * Асинхронный инкремент одного поставленного/сломанного блока в сети серверов.
     */
    public void incrementBuilderBlockAsync(String projectId, String playerName, boolean placed) {
        if (!enabled) return;
        plugin.getScheduler().runAsync(() -> {
            String sql = placed
                    ? "INSERT INTO `" + prefix + "builder_stats` (project_id, player_key, player_name, placed, broken) VALUES (?, ?, ?, 1, 0) ON DUPLICATE KEY UPDATE placed = placed + 1, player_name = VALUES(player_name)"
                    : "INSERT INTO `" + prefix + "builder_stats` (project_id, player_key, player_name, placed, broken) VALUES (?, ?, ?, 0, 1) ON DUPLICATE KEY UPDATE broken = broken + 1, player_name = VALUES(player_name)";
            try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, projectId);
                ps.setString(2, playerName.toLowerCase(Locale.ROOT));
                ps.setString(3, playerName);
                ps.executeUpdate();
            } catch (SQLException ignored) {}
        });
    }

    public void pullAllBuilderStatsFromDb() {
        if (!enabled) return;
        String sql = "SELECT project_id, player_key, player_name, placed, broken FROM `" + prefix + "builder_stats`";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            Map<String, Map<String, BuilderStat>> perProject = new HashMap<>();
            while (rs.next()) {
                String pid = rs.getString("project_id");
                String key = rs.getString("player_key");
                BuilderStat stat = new BuilderStat(rs.getString("player_name"), rs.getInt("placed"), rs.getInt("broken"));
                perProject.computeIfAbsent(pid, k -> new LinkedHashMap<>()).put(key, stat);
            }
            plugin.getScheduler().runGlobal(() -> {
                for (Map.Entry<String, Map<String, BuilderStat>> e : perProject.entrySet()) {
                    BuildProject p = plugin.getProjectManager().getProject(e.getKey());
                    if (p != null) p.replaceBuilderStats(e.getValue());
                }
            });
        } catch (SQLException ignored) {}
    }

    public void shutdown() {
        if (dataSource != null && !dataSource.isClosed()) {
            dataSource.close();
        }
    }
}
