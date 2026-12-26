package me.ryanhamshire.GriefPrevention;

import java.lang.reflect.Method;
import org.bukkit.event.Event;
import org.bukkit.event.EventException;
import org.bukkit.event.EventHandler;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;

/** Bukkit 1.7 only. Mirror JavaPluginLoader's registration for declared player events. */
final class LegacyPlayerEvents {
    private LegacyPlayerEvents() {}

    static void register(PluginManager manager, PlayerEventHandler listener, Plugin plugin) {
        for (Method method : PlayerEventHandler.class.getDeclaredMethods()) {
            EventHandler handler = method.getAnnotation(EventHandler.class);
            if (handler == null || method.isSynthetic() || method.isBridge()) continue;
            Class<? extends Event> type = method.getParameterTypes()[0].asSubclass(Event.class);
            method.setAccessible(true);
            manager.registerEvent(type, listener, handler.priority(), (target, event) -> {
                if (!type.isInstance(event)) return;
                try {
                    method.invoke(target, event);
                } catch (ReflectiveOperationException e) {
                    throw new EventException(e.getCause() == null ? e : e.getCause());
                }
            }, plugin, handler.ignoreCancelled());
        }
    }
}
