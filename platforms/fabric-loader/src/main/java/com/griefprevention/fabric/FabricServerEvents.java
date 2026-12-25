package com.griefprevention.fabric;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.NotNull;

import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** The server starting, ticking and stopping, and players coming and going. */
final class FabricServerEvents
{
    private FabricServerEvents()
    {
    }

    static void onStarted(@NotNull Consumer<MinecraftServer> listener)
    {
        ServerLifecycleEvents.SERVER_STARTED.register(listener::accept);
    }

    static void onStopping(@NotNull Consumer<MinecraftServer> listener)
    {
        ServerLifecycleEvents.SERVER_STOPPING.register(listener::accept);
    }

    static void onStopped(@NotNull Consumer<MinecraftServer> listener)
    {
        ServerLifecycleEvents.SERVER_STOPPED.register(listener::accept);
    }

    static void onEndTick(@NotNull Consumer<MinecraftServer> listener)
    {
        ServerTickEvents.END_SERVER_TICK.register(listener::accept);
    }

    static void onJoin(@NotNull BiConsumer<ServerPlayer, MinecraftServer> listener)
    {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                listener.accept(handler.player, server));
    }

    static void onDisconnect(@NotNull BiConsumer<ServerPlayer, MinecraftServer> listener)
    {
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                listener.accept(handler.player, server));
    }
}
