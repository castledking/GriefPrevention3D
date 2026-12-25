package com.griefprevention.fabric;

import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import org.jetbrains.annotations.NotNull;

/** Using an entity. Until 1.20 some builds of Fabric API left out half of what a click sends. */
final class FabricUseEntityEvent
{
    private FabricUseEntityEvent()
    {
    }

    static void register(@NotNull ModPlatform.UseEntityListener listener)
    {
        UseEntityCallback.EVENT.register(listener::onUseEntity);
    }
}
