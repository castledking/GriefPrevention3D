package com.griefprevention.fabric.legacy.before1_20;

import com.griefprevention.fabric.legacy.annotation.Absent;
import com.griefprevention.fabric.legacy.annotation.InstanceOf;
import com.griefprevention.fabric.legacy.annotation.ShimFor;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;

@Absent({
        "net.minecraft.world.item.InkSacItem as net.minecraft.world.item.Item",
        "net.minecraft.world.item.GlowInkSacItem as net.minecraft.world.item.Item"
})
final class Shims
{
    private Shims()
    {
    }

    @ShimFor("net.minecraft.world.level.block.state.BlockBehaviour$BlockStateBase")
    static final class BlockStates
    {
        static boolean isSolid(BlockBehaviour.BlockStateBase state)
        {
            return state.getMaterial().isSolid();
        }

        static boolean liquid(BlockBehaviour.BlockStateBase state)
        {
            return state.getMaterial().isLiquid();
        }
    }

    @ShimFor("net.minecraft.world.level.block.entity.SignBlockEntity")
    static final class Signs
    {
        /** Clicking a placed sign only ever ran its commands, as it does on a waxed one since. */
        static boolean isWaxed(SignBlockEntity sign)
        {
            return true;
        }
    }

    /** Signs knew these two items by sight. */
    @ShimFor("net.minecraft.world.item.InkSacItem")
    static final class InkSacs
    {
        @InstanceOf
        static boolean isInkSac(Object item)
        {
            return item == Items.INK_SAC;
        }
    }
}
