package com.griefprevention.fabric.legacy.since1_17.before1_20;

import com.griefprevention.fabric.legacy.annotation.InstanceOf;
import com.griefprevention.fabric.legacy.annotation.ShimFor;
import net.minecraft.world.item.Items;

final class Shims
{
    private Shims()
    {
    }

    @ShimFor("net.minecraft.world.item.GlowInkSacItem")
    static final class GlowInkSacs
    {
        @InstanceOf
        static boolean isGlowInkSac(Object item)
        {
            return item == Items.GLOW_INK_SAC;
        }
    }
}
