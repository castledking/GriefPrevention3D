package com.griefprevention.fabric.legacy.before1_16;

import com.griefprevention.fabric.legacy.annotation.Absent;
import com.griefprevention.fabric.legacy.annotation.Constants;
import com.griefprevention.fabric.legacy.annotation.Constructor;
import com.griefprevention.fabric.legacy.annotation.Field;
import com.griefprevention.fabric.legacy.annotation.InstanceOf;
import com.griefprevention.fabric.legacy.annotation.ShimFor;
import com.griefprevention.fabric.legacy.annotation.Static;
import com.griefprevention.fabric.legacy.annotation.WasInterface;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.LlamaSpit;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.hurtingprojectile.AbstractHurtingProjectile;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.nio.file.Path;

/** The only keys the shared code holds name dimensions, so a dimension stands in for its key. */
@Absent({
        "net.minecraft.world.level.block.BaseFireBlock as net.minecraft.world.level.block.Block",
        "net.minecraft.world.level.block.RespawnAnchorBlock as net.minecraft.world.level.block.Block",
        "net.minecraft.world.level.block.state.BlockBehaviour$BlockStateBase as net.minecraft.world.level.block.state.BlockState",
        "net.minecraft.world.level.storage.LevelResource",
        "net.minecraft.network.chat.MutableComponent as net.minecraft.network.chat.Component",
        "net.minecraft.resources.ResourceKey as net.minecraft.world.level.dimension.DimensionType",
        // Nylium came with 1.16, and until 1.16.2 PortalForcerMixin sees who travels.
        "com.griefprevention.fabric.mixin.FungusGrowthMixin",
        "com.griefprevention.fabric.mixin.NetherPortalTravelMixin"
})
@WasInterface({
        "net.minecraft.world.level.material.FluidState",
        "net.minecraft.world.entity.projectile.Projectile"
})
final class Shims
{
    private Shims()
    {
    }

    @ShimFor("net.minecraft.world.level.block.Blocks")
    static final class BlockConstants
    {
        /** Nothing is ever one of these. */
        @Constants({"CRYING_OBSIDIAN", "NETHERITE_BLOCK", "NETHER_GOLD_ORE", "SOUL_FIRE", "SOUL_TORCH", "SOUL_WALL_TORCH"})
        static Block missing(String id)
        {
            return null;
        }
    }

    @ShimFor("net.minecraft.world.level.block.BaseFireBlock")
    static final class Fires
    {
        @InstanceOf
        static boolean isFire(Object block)
        {
            return block instanceof FireBlock;
        }
    }

    @ShimFor("net.minecraft.world.level.Level")
    static final class Levels
    {
        @Field
        static DimensionType OVERWORLD()
        {
            return DimensionType.OVERWORLD;
        }

        @Field
        static DimensionType NETHER()
        {
            return DimensionType.NETHER;
        }

        @Field
        static DimensionType END()
        {
            return DimensionType.THE_END;
        }

        static DimensionType dimension(Level level)
        {
            return level.dimensionType().getType();
        }
    }

    @ShimFor("net.minecraft.resources.ResourceKey")
    static final class Keys
    {
        static Identifier identifier(DimensionType dimension)
        {
            return DimensionType.getName(dimension);
        }
    }

    @ShimFor("net.minecraft.world.level.storage.LevelResource")
    static final class LevelResources
    {
        @Field
        static Object ROOT()
        {
            return null;
        }
    }

    @ShimFor("net.minecraft.server.MinecraftServer")
    static final class Servers
    {
        /** Player data is one folder down in the world's folder, which is all that is asked for. */
        static Path getWorldPath(MinecraftServer server, Object resource)
        {
            return server.getLevel(DimensionType.OVERWORLD).getLevelStorage().getFolder().getParentFile().toPath();
        }
    }

    @ShimFor("net.minecraft.world.level.block.state.BlockBehaviour$BlockStateBase")
    static final class BlockStates
    {
        static Block getBlock(BlockState state)
        {
            return state.getBlock();
        }

        static boolean is(BlockState state, Block block)
        {
            return state.getBlock() == block;
        }

        static boolean isAir(BlockState state)
        {
            return state.isAir();
        }

        static VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos)
        {
            return state.getCollisionShape(level, pos);
        }

        /** A method of its own only since 1.14.4. */
        static boolean isCollisionShapeFullBlock(BlockState state, BlockGetter level, BlockPos pos)
        {
            return Block.isShapeFullBlock(state.getCollisionShape(level, pos));
        }

        static boolean isSolid(BlockState state)
        {
            return state.getMaterial().isSolid();
        }

        static boolean liquid(BlockState state)
        {
            return state.getMaterial().isLiquid();
        }

        static MenuProvider getMenuProvider(BlockState state, Level level, BlockPos pos)
        {
            return state.getMenuProvider(level, pos);
        }
    }

    @ShimFor("net.minecraft.world.level.block.state.StateHolder")
    static final class States
    {
        static boolean hasProperty(BlockState state, Property<?> property)
        {
            return state.getValues().containsKey(property);
        }
    }

    @ShimFor("net.minecraft.world.level.material.FluidState")
    static final class FluidStates
    {
        static boolean is(FluidState state, Identifier id)
        {
            return id.getPath().equals("lava") && state.is(FluidTags.LAVA);
        }
    }

    @ShimFor("net.minecraft.world.level.entity.EntityAccess")
    static final class Entities
    {
        static BlockPos blockPosition(Entity entity)
        {
            return new BlockPos(entity);
        }
    }

    @ShimFor("net.minecraft.world.entity.TraceableEntity")
    static final class Projectiles
    {
        static Entity getOwner(Projectile projectile)
        {
            if (projectile instanceof AbstractArrow)
            {
                return ((AbstractArrow) projectile).getOwner();
            }
            if (projectile instanceof ThrowableProjectile)
            {
                return ((ThrowableProjectile) projectile).getOwner();
            }
            if (projectile instanceof AbstractHurtingProjectile)
            {
                return ((AbstractHurtingProjectile) projectile).owner;
            }
            return projectile instanceof LlamaSpit ? ((LlamaSpit) projectile).owner : null;
        }
    }

    @Static
    @ShimFor("net.minecraft.world.phys.Vec3")
    static final class Vectors
    {
        static Vec3 atCenterOf(Vec3i block)
        {
            return new Vec3(block.getX() + 0.5, block.getY() + 0.5, block.getZ() + 0.5);
        }
    }

    @ShimFor("net.minecraft.world.item.context.BlockPlaceContext")
    static final class PlaceContexts
    {
        @Constructor
        static BlockPlaceContext create(Player player, InteractionHand hand, ItemStack stack, BlockHitResult hit)
        {
            return new BlockPlaceContext(new UseOnContext(player, hand, hit));
        }
    }

    @ShimFor("net.minecraft.network.chat.MutableComponent")
    static final class Messages
    {
        static Component append(Component message, Component part)
        {
            return message.append(part);
        }

        static Component withStyle(Component message, Style style)
        {
            return message.setStyle(style);
        }

        static Component withStyle(Component message, ChatFormatting style)
        {
            return message.withStyle(style);
        }
    }

    /** Styles were changed in place, and had the sixteen named colors only. */
    @ShimFor("net.minecraft.network.chat.Style")
    static final class Styles
    {
        private static final int[] COLORS = {
                0x000000, 0x0000AA, 0x00AA00, 0x00AAAA, 0xAA0000, 0xAA00AA, 0xFFAA00, 0xAAAAAA,
                0x555555, 0x5555FF, 0x55FF55, 0x55FFFF, 0xFF5555, 0xFF55FF, 0xFFFF55, 0xFFFFFF
        };

        @Field
        static Style EMPTY()
        {
            return new Style();
        }

        static Style withColor(Style style, int rgb)
        {
            int best = 0;
            int least = Integer.MAX_VALUE;
            for (int i = 0; i < COLORS.length; i++)
            {
                int red = (COLORS[i] >> 16 & 255) - (rgb >> 16 & 255);
                int green = (COLORS[i] >> 8 & 255) - (rgb >> 8 & 255);
                int blue = (COLORS[i] & 255) - (rgb & 255);
                int distance = red * red + green * green + blue * blue;
                if (distance < least)
                {
                    least = distance;
                    best = i;
                }
            }
            return style.withColor(ChatFormatting.values()[best]);
        }

        static Style withObfuscated(Style style, Boolean on)
        {
            return style.setObfuscated(on);
        }

        static Style withStrikethrough(Style style, Boolean on)
        {
            return style.setStrikethrough(on);
        }

        static Style withUnderlined(Style style, Boolean on)
        {
            return style.setUnderlined(on);
        }
    }
}
