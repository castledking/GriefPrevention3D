package com.griefprevention.fabric.legacy.before1_21_2;

import com.griefprevention.fabric.legacy.annotation.Absent;
import com.griefprevention.fabric.legacy.annotation.Field;
import com.griefprevention.fabric.legacy.annotation.ShimFor;
import com.griefprevention.fabric.legacy.annotation.Static;
import com.griefprevention.fabric.mixin.EntityAccessor;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;

/** What 1.21.2 changed, done the way the releases before it did. */
@Absent({
        // An enum before, so its values were not types of their own.
        "net.minecraft.world.InteractionResult$Success as net.minecraft.world.InteractionResult",
        "net.minecraft.world.InteractionResult$Pass as net.minecraft.world.InteractionResult",
        "net.minecraft.world.InteractionResult$Fail as net.minecraft.world.InteractionResult",
        "com.griefprevention.fabric.FabricVersionCompat",
        "com.griefprevention.fabric.FabricUseItemEvent",
        // Damage to every kind of entity goes through ProtectedEntityDamageMixin instead.
        "com.griefprevention.fabric.mixin.EntityMixin",
        "com.griefprevention.fabric.mixin.LivingDamageMixin",
        // Brittle ice came with 26.3.
        "com.griefprevention.fabric.mixin.BrittleIceBlockMixin"
})
final class Shims
{
    private Shims()
    {
    }

    @ShimFor("net.minecraft.world.InteractionResult")
    static final class InteractionResults
    {
        @Field
        static InteractionResult SUCCESS()
        {
            return InteractionResult.SUCCESS;
        }

        @Field
        static InteractionResult PASS()
        {
            return InteractionResult.PASS;
        }

        @Field
        static InteractionResult FAIL()
        {
            return InteractionResult.FAIL;
        }
    }

    @ShimFor("net.minecraft.world.level.block.state.properties.BlockStateProperties")
    static final class Properties
    {
        @Field
        static EnumProperty<Direction> HORIZONTAL_FACING()
        {
            return BlockStateProperties.HORIZONTAL_FACING;
        }
    }

    @ShimFor("net.minecraft.world.level.block.DispenserBlock")
    static final class Dispensers
    {
        @Field
        static EnumProperty<Direction> FACING()
        {
            return DispenserBlock.FACING;
        }
    }

    @ShimFor("net.minecraft.server.level.ServerPlayer")
    static final class Players
    {
        static CommandSourceStack createCommandSourceStack(ServerPlayer player)
        {
            return player.createCommandSourceStackForNameResolution();
        }

        static void sendSystemMessage(ServerPlayer player, Component message)
        {
            player.displayClientMessage(message, false);
        }
    }

    /** Permission levels where 1.21.11 has permission sets, and one PvP setting for the whole server. */
    @Static
    @ShimFor("com.griefprevention.fabric.FabricVersionCompat")
    static final class VersionCompat
    {
        /** Bukkit's {@code op} default: the permission level of a game master. */
        private static final int GAME_MASTER_LEVEL = 2;

        static void verify()
        {
            // Everything is linked directly here, so the linkage check has already proved it.
        }

        static boolean isGameMaster(Player player)
        {
            return player.hasPermissions(GAME_MASTER_LEVEL);
        }

        static boolean isGameMaster(CommandSourceStack source)
        {
            return source.hasPermission(GAME_MASTER_LEVEL);
        }

        static boolean isPvpAllowed(ServerLevel level)
        {
            return level.getServer().isPvpAllowed();
        }

        static ServerLevel level(ServerPlayer player)
        {
            return (ServerLevel) ((EntityAccessor) player).griefPrevention$getLevel();
        }
    }
}
