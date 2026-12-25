package com.griefprevention.fabric.legacy.before1_19_1;

import com.griefprevention.fabric.legacy.annotation.ShimFor;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/** Messages from the server: 1.19 named a chat type for them, and earlier releases had no such thing. */
final class Shims
{
    private Shims()
    {
    }

    @ShimFor("net.minecraft.commands.CommandSourceStack")
    static final class CommandSources
    {
        static void sendSystemMessage(CommandSourceStack source, Component message)
        {
            Entity entity = source.getEntity();
            if (entity instanceof ServerPlayer)
            {
                ((ServerPlayer) entity).displayClientMessage(message, false);
            }
            else
            {
                source.sendSuccess(message, false);
            }
        }
    }

    @ShimFor("net.minecraft.server.level.ServerPlayer")
    static final class Players
    {
        static void sendSystemMessage(ServerPlayer player, Component message, boolean actionBar)
        {
            player.displayClientMessage(message, actionBar);
        }
    }
}
