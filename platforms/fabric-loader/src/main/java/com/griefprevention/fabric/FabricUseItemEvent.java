package com.griefprevention.fabric;

import net.fabricmc.fabric.api.event.player.UseItemCallback;
import org.jetbrains.annotations.NotNull;

/** Using an item on nothing in particular. Fabric's event returned the item too before 1.21.2. */
final class FabricUseItemEvent
{
    private FabricUseItemEvent()
    {
    }

    static void register(@NotNull ModPlatform.UseItemListener listener)
    {
        UseItemCallback.EVENT.register(listener::onUseItem);
    }
}
