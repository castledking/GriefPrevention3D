package com.griefprevention.fabric.legacy.since1_15.before1_21_2;

import com.griefprevention.fabric.ModPlatform;
import com.griefprevention.fabric.legacy.annotation.ShimFor;
import com.griefprevention.fabric.legacy.annotation.Static;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.world.InteractionResultHolder;

final class Shims
{
    private Shims()
    {
    }

    /** The event's result carried the item in hand as well. */
    @Static
    @ShimFor("com.griefprevention.fabric.FabricUseItemEvent")
    static final class UseItemEvent
    {
        static void register(ModPlatform.UseItemListener listener)
        {
            UseItemCallback.EVENT.register((player, level, hand) -> new InteractionResultHolder<>(
                    listener.onUseItem(player, level, hand), player.getItemInHand(hand)));
        }
    }
}
