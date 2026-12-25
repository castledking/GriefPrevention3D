package com.griefprevention.fabric.legacy.before1_16_2;

import com.griefprevention.fabric.ModPlatform;
import com.griefprevention.fabric.legacy.annotation.Absent;
import com.griefprevention.fabric.legacy.annotation.Constructor;
import com.griefprevention.fabric.legacy.annotation.ShimFor;
import com.griefprevention.fabric.legacy.annotation.Static;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

@Absent({
        "com.griefprevention.fabric.FabricServerEvents",
        "com.griefprevention.fabric.FabricBlockBreakEvents"
})
final class Shims
{
    private Shims()
    {
    }

    /** Fabric API has all of these events on some of these releases only, so the mod brings its own. */
    @Static
    @ShimFor("com.griefprevention.fabric.FabricServerEvents")
    static final class ServerEvents
    {
        static void onStarted(Consumer<MinecraftServer> listener)
        {
            ServerHook.STARTED.add(listener);
        }

        static void onStopping(Consumer<MinecraftServer> listener)
        {
            ServerHook.STOPPING.add(listener);
        }

        static void onStopped(Consumer<MinecraftServer> listener)
        {
            ServerHook.STOPPED.add(listener);
        }

        static void onEndTick(Consumer<MinecraftServer> listener)
        {
            ServerHook.TICKED.add(listener);
        }

        static void onJoin(BiConsumer<ServerPlayer, MinecraftServer> listener)
        {
            ServerHook.JOINED.add(listener);
        }

        static void onDisconnect(BiConsumer<ServerPlayer, MinecraftServer> listener)
        {
            ServerHook.LEFT.add(listener);
        }
    }

    @Static
    @ShimFor("com.griefprevention.fabric.FabricBlockBreakEvents")
    static final class BlockBreakEvents
    {
        static void before(ModPlatform.BlockBreakBeforeListener listener)
        {
            ServerHook.BREAKING.add(listener);
        }

        static void after(ModPlatform.BlockBreakListener listener)
        {
            ServerHook.BROKEN.add(listener);
        }

        static void canceled(ModPlatform.BlockBreakListener listener)
        {
            ServerHook.NOT_BROKEN.add(listener);
        }
    }

    @ShimFor("net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket")
    static final class BlockUpdates
    {
        /** The packet could only be made from what is in the world, or read. */
        @Constructor
        static ClientboundBlockUpdatePacket create(BlockPos pos, BlockState state)
        {
            FriendlyByteBuf content = new FriendlyByteBuf(Unpooled.buffer(13));
            content.writeBlockPos(pos);
            content.writeVarInt(Block.getId(state));
            ClientboundBlockUpdatePacket packet = new ClientboundBlockUpdatePacket();
            try
            {
                packet.read(content);
            }
            catch (IOException impossible)
            {
                throw new UncheckedIOException(impossible);
            }
            return packet;
        }
    }
}
