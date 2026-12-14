package com.griefprevention.compat.modern;

import com.google.gson.JsonObject;
import dev.faststats.FastStatsContext;
import dev.faststats.SimpleContext;
import dev.faststats.config.SimpleConfig;
import dev.faststats.data.Metric;
import dev.faststats.internal.PlatformLoggerFactory;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * FastStats usage reporting for the Bukkit plugin, loaded reflectively by the Java 8 main code
 * only on Java 17+ runtimes (the FastStats core is compiled for Java 17, and legacy servers must
 * never link it). Custom metrics reuse the settings snapshot from
 * {@code com.griefprevention.metrics.MetricsHandler}, so both services report the same settings.
 */
public final class ModernFastStats
{
    private static FastStatsContext context;

    private ModernFastStats()
    {
    }

    public static void init(Plugin plugin, Supplier<Map<String, String>> values)
    {
        if (context != null)
        {
            return;
        }
        PlatformLoggerFactory loggerFactory = new PlatformLoggerFactory(
                (level, throwable, message) -> plugin.getLogger().log(level.getLevel(), message, throwable));
        SimpleConfig config = SimpleConfig.read(configPath(plugin), loggerFactory);
        FastStatsContext built = new SimpleContext.Builder("bukkit")
                .loggerFactory(loggerFactory)
                .config(config)
                .projectName(plugin.getName())
                .tokenResource(plugin.getClass().getClassLoader(), plugin.getName())
                .scheduler(scheduler(plugin))
                .defaultMetrics((ignored, metrics) -> appendDefaultMetrics(plugin, metrics))
                .metrics(factory -> {
                    for (Map.Entry<String, String> entry : values.get().entrySet())
                    {
                        String id = entry.getKey();
                        if ("manual_delivery_delay".equals(id))
                        {
                            factory.addMetric(Metric.number(id, () -> parseNumber(values.get().get(id))));
                        }
                        else if ("true".equals(entry.getValue()) || "false".equals(entry.getValue()))
                        {
                            factory.addMetric(Metric.bool(id, () -> {
                                String value = values.get().get(id);
                                return value == null ? null : Boolean.valueOf(value);
                            }));
                        }
                        else
                        {
                            factory.addMetric(Metric.string(id, () -> values.get().get(id)));
                        }
                    }
                    return factory.create();
                })
                .build();
        context = built;
        built.ready();
        if (config.preSubmissionStart(loggerFactory))
        {
            ((SimpleContext) built).startSubmission();
        }
    }

    public static void shutdown()
    {
        FastStatsContext current = context;
        context = null;
        if (current != null)
        {
            current.shutdown();
        }
    }

    private static Number parseNumber(String value)
    {
        if (value == null)
        {
            return null;
        }
        try
        {
            return Integer.valueOf(value);
        }
        catch (NumberFormatException ignored)
        {
            return null;
        }
    }

    private static Path configPath(Plugin plugin)
    {
        File pluginsFolder = pluginsFolder(plugin);
        Path base = pluginsFolder != null ? pluginsFolder.toPath() : plugin.getDataFolder().getParentFile().toPath();
        return base.resolve("faststats").resolve("config.properties");
    }

    // Paper-only Server#getPluginsFolder, called reflectively so Spigot servers use the fallback.
    private static File pluginsFolder(Plugin plugin)
    {
        try
        {
            Method method = plugin.getServer().getClass().getMethod("getPluginsFolder");
            Object result = method.invoke(plugin.getServer());
            return result instanceof File ? (File) result : null;
        }
        catch (Throwable ignored)
        {
            return null;
        }
    }

    private static SimpleContext.Scheduler scheduler(Plugin plugin)
    {
        return (task, initialDelay, period, unit) -> {
            Runnable async = asyncScheduler(plugin, task, initialDelay, period, unit);
            if (async != null)
            {
                return async;
            }
            return plugin.getServer().getScheduler()
                    .runTaskTimerAsynchronously(plugin, task, toTicks(initialDelay, unit), toTicks(period, unit))::cancel;
        };
    }

    // Paper/Folia's async scheduler, called reflectively so plain Spigot falls back to the
    // Bukkit scheduler above. Returns the cancellation handle, or null when unavailable.
    @SuppressWarnings("unchecked")
    private static Runnable asyncScheduler(Plugin plugin, Runnable task, long initialDelay, long period, TimeUnit unit)
    {
        try
        {
            Method getter = plugin.getServer().getClass().getMethod("getAsyncScheduler");
            Object scheduler = getter.invoke(plugin.getServer());
            Method runAtFixedRate = scheduler.getClass().getMethod(
                    "runAtFixedRate", Plugin.class, Consumer.class, long.class, long.class, TimeUnit.class);
            Object scheduledTask = runAtFixedRate.invoke(scheduler, plugin, (Consumer<Object>) ignored -> task.run(), initialDelay, period, unit);
            Method cancel = scheduledTask.getClass().getMethod("cancel");
            return () -> {
                try
                {
                    cancel.invoke(scheduledTask);
                }
                catch (Throwable ignored)
                {
                }
            };
        }
        catch (IllegalPluginAccessException e)
        {
            throw e;
        }
        catch (Throwable t)
        {
            return null;
        }
    }

    private static long toTicks(long time, TimeUnit unit)
    {
        return Math.max(1L, unit.toMillis(time) / 50L);
    }

    private static void appendDefaultMetrics(Plugin plugin, JsonObject metrics)
    {
        metrics.addProperty("game_version", minecraftVersion(plugin));
        metrics.addProperty("online_mode", onlineMode(plugin));
        metrics.addProperty("player_count", playerCount(plugin));
        metrics.addProperty("plugin_version", pluginVersion(plugin));
        metrics.addProperty("server_type", serverType(plugin));
        metrics.addProperty("platform_version", serverVersion(plugin));
    }

    private static String serverVersion(Plugin plugin)
    {
        try
        {
            String version = plugin.getServer().getVersion();
            String[] parts = version.split("\\(MC: |\\)", 2);
            return parts[0].trim();
        }
        catch (Throwable ignored)
        {
            return "";
        }
    }

    private static String minecraftVersion(Plugin plugin)
    {
        // Paper-only Server#getMinecraftVersion, called reflectively with the Bukkit version as fallback.
        try
        {
            Method method = plugin.getServer().getClass().getMethod("getMinecraftVersion");
            Object result = method.invoke(plugin.getServer());
            if (result instanceof String)
            {
                return (String) result;
            }
        }
        catch (Throwable ignored)
        {
        }
        try
        {
            return plugin.getServer().getBukkitVersion().split("-", 2)[0];
        }
        catch (Throwable ignored)
        {
            return serverVersion(plugin);
        }
    }

    private static String pluginVersion(Plugin plugin)
    {
        // Paper-only Plugin#getPluginMeta, called reflectively with the description as fallback.
        try
        {
            Method method = plugin.getClass().getMethod("getPluginMeta");
            Object meta = method.invoke(plugin);
            Object version = meta.getClass().getMethod("getVersion").invoke(meta);
            if (version instanceof String)
            {
                return (String) version;
            }
        }
        catch (Throwable ignored)
        {
        }
        return plugin.getDescription().getVersion();
    }

    private static String serverType(Plugin plugin)
    {
        try
        {
            return plugin.getServer().getName();
        }
        catch (Throwable ignored)
        {
            return "";
        }
    }

    private static boolean onlineMode(Plugin plugin)
    {
        try
        {
            return plugin.getServer().getOnlineMode();
        }
        catch (Throwable ignored)
        {
            return true;
        }
    }

    private static int playerCount(Plugin plugin)
    {
        try
        {
            return plugin.getServer().getOnlinePlayers().size();
        }
        catch (Throwable ignored)
        {
            return 0;
        }
    }
}
