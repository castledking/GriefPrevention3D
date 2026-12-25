package com.griefprevention.fabric.legacy.before1_19_4;

import com.griefprevention.fabric.legacy.annotation.Absent;
import com.griefprevention.fabric.legacy.annotation.ShimFor;
import com.griefprevention.fabric.legacy.annotation.Static;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Position;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.HoeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ShovelItem;
import net.minecraft.world.level.block.state.BlockState;

import java.util.UUID;

@Absent({
        "net.minecraft.world.item.BrushItem as net.minecraft.world.item.Item",
        "com.griefprevention.fabric.FabricGlowingDisplays",
        "com.griefprevention.fabric.FabricDamageKinds",
        "com.griefprevention.fabric.FabricToolKinds",
        "com.griefprevention.fabric.mixin.BlockDisplayAccessor",
        "com.griefprevention.fabric.mixin.DisplayAccessor",
        "com.griefprevention.fabric.mixin.ItemEntityAccessor as net.minecraft.world.entity.item.ItemEntity"
})
final class Shims
{
    private Shims()
    {
    }

    @Static
    @ShimFor("com.griefprevention.fabric.FabricGlowingDisplays")
    static final class GlowingDisplays
    {
        static boolean supported()
        {
            return false;
        }

        static int spawn(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState state, int glowColor)
        {
            throw new UnsupportedOperationException("Minecraft has no block displays before 1.19.4.");
        }

        static void remove(ServerPlayer player, int... entityIds)
        {
        }
    }

    /** Flags and names in place of damage type tags. */
    @Static
    @ShimFor("com.griefprevention.fabric.FabricDamageKinds")
    static final class DamageKinds
    {
        static boolean isExplosion(DamageSource source)
        {
            return source.isExplosion();
        }

        static boolean isProjectile(DamageSource source)
        {
            return source.isProjectile();
        }

        static boolean isEnvironmental(DamageSource source)
        {
            if (source.isFire() || source.isExplosion())
            {
                return true;
            }
            switch (source.getMsgId())
            {
                case "fall":
                case "stalagmite":
                case "drown":
                case "freeze":
                    return true;
                default:
                    return false;
            }
        }
    }

    @Static
    @ShimFor("com.griefprevention.fabric.FabricToolKinds")
    static final class ToolKinds
    {
        static boolean reshapesWorld(ItemStack stack)
        {
            Item item = stack.getItem();
            return item instanceof AxeItem || item instanceof HoeItem || item instanceof ShovelItem;
        }

        static boolean isCopperGolemStatue(BlockState state)
        {
            return false;
        }
    }

    @Static
    @ShimFor("net.minecraft.core.BlockPos")
    static final class Positions
    {
        static BlockPos containing(double x, double y, double z)
        {
            return new BlockPos(x, y, z);
        }

        static BlockPos containing(Position position)
        {
            return new BlockPos(position.x(), position.y(), position.z());
        }
    }

    /** Whom a dropped item is kept for; the word for that was owner. */
    @ShimFor("net.minecraft.world.entity.item.ItemEntity")
    static final class Items
    {
        static void setTarget(ItemEntity item, UUID player)
        {
            item.setOwner(player);
        }
    }

    @ShimFor("com.griefprevention.fabric.mixin.ItemEntityAccessor")
    static final class ItemTargets
    {
        static UUID griefPrevention$getTarget(ItemEntity item)
        {
            return item.getOwner();
        }
    }
}
