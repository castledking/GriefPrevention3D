package com.griefprevention.fabric.legacy.before1_16_2;

import com.griefprevention.fabric.ModPlatform;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** What the mod's own mixins call for the events Fabric API did not have yet. */
public final class ServerHook
{
    public static final List<Consumer<MinecraftServer>> STARTED = new ArrayList<>();
    public static final List<Consumer<MinecraftServer>> STOPPING = new ArrayList<>();
    public static final List<Consumer<MinecraftServer>> STOPPED = new ArrayList<>();
    public static final List<Consumer<MinecraftServer>> TICKED = new ArrayList<>();
    public static final List<BiConsumer<ServerPlayer, MinecraftServer>> JOINED = new ArrayList<>();
    public static final List<BiConsumer<ServerPlayer, MinecraftServer>> LEFT = new ArrayList<>();
    public static final List<ModPlatform.BlockBreakBeforeListener> BREAKING = new ArrayList<>();
    public static final List<ModPlatform.BlockBreakListener> BROKEN = new ArrayList<>();
    public static final List<ModPlatform.BlockBreakListener> NOT_BROKEN = new ArrayList<>();

    private ServerHook()
    {
    }

    public static void tell(List<Consumer<MinecraftServer>> listeners, MinecraftServer server)
    {
        for (Consumer<MinecraftServer> listener : listeners)
        {
            listener.accept(server);
        }
    }

    public static void tell(List<BiConsumer<ServerPlayer, MinecraftServer>> listeners, ServerPlayer player, MinecraftServer server)
    {
        for (BiConsumer<ServerPlayer, MinecraftServer> listener : listeners)
        {
            listener.accept(player, server);
        }
    }
}
