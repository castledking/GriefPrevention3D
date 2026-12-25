package com.griefprevention.fabric.legacy.before1_19;

import com.griefprevention.fabric.legacy.annotation.Absent;
import com.griefprevention.fabric.legacy.annotation.Field;
import com.griefprevention.fabric.legacy.annotation.ShimFor;
import com.griefprevention.fabric.legacy.annotation.Static;
import com.griefprevention.fabric.legacy.annotation.WasInterface;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.TextComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;

import java.util.function.Consumer;

@Absent("com.griefprevention.fabric.FabricCommandEvent")
@WasInterface("net.minecraft.network.chat.MutableComponent")
final class Shims
{
    private Shims()
    {
    }

    @Static
    @ShimFor("net.minecraft.network.chat.Component")
    static final class Components
    {
        static MutableComponent literal(String text)
        {
            return new TextComponent(text);
        }

        static MutableComponent empty()
        {
            return new TextComponent("");
        }
    }

    @ShimFor("net.minecraft.commands.CommandSourceStack")
    static final class CommandSources
    {
        static ServerPlayer getPlayer(CommandSourceStack source)
        {
            Entity entity = source.getEntity();
            return entity instanceof ServerPlayer ? (ServerPlayer) entity : null;
        }
    }

    @ShimFor("net.minecraft.world.level.block.Blocks")
    static final class BlockConstants
    {
        @Field
        static Block MUD_BRICKS()
        {
            return null;
        }
    }

    @Static
    @ShimFor("com.griefprevention.fabric.FabricCommandEvent")
    static final class CommandEvent
    {
        static void register(Consumer<CommandDispatcher<CommandSourceStack>> listener)
        {
            CommandHook.register(listener);
        }
    }
}
