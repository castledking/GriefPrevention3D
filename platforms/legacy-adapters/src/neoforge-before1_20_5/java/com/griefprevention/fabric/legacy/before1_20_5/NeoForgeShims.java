package com.griefprevention.fabric.legacy.before1_20_5;

import com.griefprevention.fabric.legacy.annotation.Absent;
import com.griefprevention.fabric.legacy.annotation.ShimFor;
import com.griefprevention.fabric.legacy.annotation.Static;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.TickEvent;

import java.util.function.Consumer;

@Absent("com.griefprevention.fabric.NeoForgeTickEvents")
final class NeoForgeShims
{
    private NeoForgeShims()
    {
    }

    @Static
    @ShimFor("com.griefprevention.fabric.NeoForgeTickEvents")
    static final class TickEvents
    {
        static void onEndServerTick(Consumer<MinecraftServer> listener)
        {
            NeoForge.EVENT_BUS.addListener((TickEvent.ServerTickEvent event) -> {
                if (event.phase == TickEvent.Phase.END)
                {
                    listener.accept(event.getServer());
                }
            });
        }
    }
}
