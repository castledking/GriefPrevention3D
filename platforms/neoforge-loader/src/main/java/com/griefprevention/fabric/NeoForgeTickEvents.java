package com.griefprevention.fabric;

import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.NotNull;

import java.util.function.Consumer;

/** NeoForge had one tick event with phases before 1.20.5; platforms/legacy-adapters has that one. */
final class NeoForgeTickEvents
{
    private NeoForgeTickEvents()
    {
    }

    static void onEndServerTick(@NotNull Consumer<MinecraftServer> listener)
    {
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post event) -> listener.accept(event.getServer()));
    }
}
