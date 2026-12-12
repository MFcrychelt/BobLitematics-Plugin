package me.minecavern.projects.service;

import me.minecavern.projects.MineCavernProjectsPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;

import java.lang.reflect.Method;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Универсальный планировщик для Paper/Leaf и Folia.
 * На Folia автоматически маршрутизирует задачи в RegionScheduler / GlobalRegionScheduler / AsyncScheduler / EntityScheduler,
 * предотвращая падения ThreadFailedCheckException.
 */
public class FoliaCompatScheduler {
    private final MineCavernProjectsPlugin plugin;
    private final boolean folia;

    public FoliaCompatScheduler(MineCavernProjectsPlugin plugin) {
        this.plugin = plugin;
        this.folia = detectFolia();
        if (folia) {
            plugin.getLogger().info("Обнаружено ядро Folia! Включён режим региональной совместимости.");
        }
    }

    private boolean detectFolia() {
        try {
            Class.forName("io.papermc.paper.threadedregions.RegionizedServer");
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    public boolean isFolia() {
        return folia;
    }

    public void runAsync(Runnable task) {
        if (!plugin.isEnabled()) {
            task.run();
            return;
        }
        if (!folia) {
            Bukkit.getScheduler().runTaskAsynchronously(plugin, task);
            return;
        }
        try {
            Object async = Bukkit.class.getMethod("getAsyncScheduler").invoke(null);
            Consumer<Object> consumer = ignored -> task.run();
            async.getClass().getMethod("runNow", org.bukkit.plugin.Plugin.class, Consumer.class)
                    .invoke(async, plugin, consumer);
        } catch (Exception e) {
            task.run();
        }
    }

    public void runAsyncTimer(Runnable task, long delaySeconds, long periodSeconds) {
        if (!plugin.isEnabled()) return;
        if (!folia) {
            Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, task, delaySeconds * 20L, periodSeconds * 20L);
            return;
        }
        try {
            Object async = Bukkit.class.getMethod("getAsyncScheduler").invoke(null);
            Consumer<Object> consumer = ignored -> task.run();
            async.getClass().getMethod("runAtFixedRate",
                            org.bukkit.plugin.Plugin.class, Consumer.class, long.class, long.class, TimeUnit.class)
                    .invoke(async, plugin, consumer, Math.max(1L, delaySeconds), Math.max(1L, periodSeconds), TimeUnit.SECONDS);
        } catch (Exception ignored) {
        }
    }

    public void runGlobal(Runnable task) {
        if (!plugin.isEnabled()) {
            if (Bukkit.isPrimaryThread()) task.run();
            return;
        }
        if (!folia) {
            Bukkit.getScheduler().runTask(plugin, task);
            return;
        }
        try {
            Object global = Bukkit.class.getMethod("getGlobalRegionScheduler").invoke(null);
            Consumer<Object> consumer = ignored -> task.run();
            global.getClass().getMethod("run", org.bukkit.plugin.Plugin.class, Consumer.class)
                    .invoke(global, plugin, consumer);
        } catch (Exception ignored) {
        }
    }

    public void runGlobalDelayed(Runnable task, long delayTicks) {
        if (!plugin.isEnabled()) return;
        if (!folia) {
            Bukkit.getScheduler().runTaskLater(plugin, task, Math.max(1L, delayTicks));
            return;
        }
        try {
            Object global = Bukkit.class.getMethod("getGlobalRegionScheduler").invoke(null);
            Consumer<Object> consumer = ignored -> task.run();
            global.getClass().getMethod("runDelayed", org.bukkit.plugin.Plugin.class, Consumer.class, long.class)
                    .invoke(global, plugin, consumer, Math.max(1L, delayTicks));
        } catch (Exception ignored) {
        }
    }

    public void runGlobalTimer(Runnable task, long delayTicks, long periodTicks) {
        if (!plugin.isEnabled()) return;
        if (!folia) {
            Bukkit.getScheduler().runTaskTimer(plugin, task, delayTicks, periodTicks);
            return;
        }
        try {
            Object global = Bukkit.class.getMethod("getGlobalRegionScheduler").invoke(null);
            Consumer<Object> consumer = ignored -> task.run();
            global.getClass().getMethod("runAtFixedRate",
                            org.bukkit.plugin.Plugin.class, Consumer.class, long.class, long.class)
                    .invoke(global, plugin, consumer, Math.max(1L, delayTicks), Math.max(1L, periodTicks));
        } catch (Exception ignored) {
        }
    }

    /**
     * Выполняет задачу в потоке конкретного региона (критично для сканирования сундуков и блоков на Folia).
     */
    public void runAtLocation(Location loc, Runnable task) {
        if (!plugin.isEnabled()) return;
        if (!folia || loc == null || loc.getWorld() == null) {
            Bukkit.getScheduler().runTask(plugin, task);
            return;
        }
        try {
            Object region = Bukkit.class.getMethod("getRegionScheduler").invoke(null);
            Consumer<Object> consumer = ignored -> task.run();
            region.getClass().getMethod("run", org.bukkit.plugin.Plugin.class, Location.class, Consumer.class)
                    .invoke(region, plugin, loc, consumer);
        } catch (Exception ignored) {
        }
    }

    public void runForEntityDelayed(Entity entity, Runnable task, long delayTicks) {
        if (!plugin.isEnabled()) return;
        if (!folia) {
            Bukkit.getScheduler().runTaskLater(plugin, task, Math.max(1L, delayTicks));
            return;
        }
        try {
            Object es = entity.getClass().getMethod("getScheduler").invoke(entity);
            Consumer<Object> consumer = ignored -> task.run();
            Method m = es.getClass().getMethod("runDelayed",
                    org.bukkit.plugin.Plugin.class, Consumer.class, Runnable.class, long.class);
            m.invoke(es, plugin, consumer, null, Math.max(1L, delayTicks));
        } catch (Exception ignored) {
        }
    }
}
