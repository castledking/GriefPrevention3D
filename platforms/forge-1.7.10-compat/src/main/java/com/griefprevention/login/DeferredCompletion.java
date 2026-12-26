package com.griefprevention.login;

import cpw.mods.fml.common.network.handshake.NetworkDispatcher;
import cpw.mods.fml.common.network.internal.FMLMessage.CompleteHandshake;
import cpw.mods.fml.common.network.internal.FMLNetworkHandler;
import cpw.mods.fml.common.network.internal.FMLProxyPacket;
import cpw.mods.fml.relauncher.Side;
import io.netty.buffer.Unpooled;
import java.util.Collections;
import java.util.List;
import net.minecraft.network.INetHandler;
import net.minecraft.network.PacketBuffer;

/**
 * FML's per-connection handshake already accepted the client's mod list. Keep its
 * internal completion in that connection's incoming queue until the server tick.
 * A lock around forwardHandshake alone would still let a later write overwrite
 * the shared embedded channel's dispatcher before the first packet is consumed.
 */
public final class DeferredCompletion extends FMLProxyPacket
{
    private final CompleteHandshake completion;
    private final NetworkDispatcher dispatcher;

    private DeferredCompletion(CompleteHandshake completion, NetworkDispatcher dispatcher)
    {
        super(Unpooled.EMPTY_BUFFER, "FML");
        this.completion = completion;
        this.dispatcher = dispatcher;
    }

    public static List<FMLProxyPacket> forwardHandshake(CompleteHandshake message, NetworkDispatcher dispatcher, Side side)
    {
        if (side != Side.SERVER) throw new IllegalArgumentException("Expected server-side FML completion");
        return Collections.<FMLProxyPacket>singletonList(new DeferredCompletion(message, dispatcher));
    }

    @Override public void func_148833_a(INetHandler handler)
    {
        if (!dispatcher.manager.func_150724_d() || dispatcher.manager.func_150729_e() != handler) return;
        if (dispatcher instanceof VanillaLogin.Finish && !VanillaLogin.stillAllowed(dispatcher, handler)) return;

        // Produce and consume the original completion together on the server thread.
        // FML retains its normal codec, validation, player setup and login events.
        for (FMLProxyPacket packet : FMLNetworkHandler.forwardHandshake(completion, dispatcher, Side.SERVER))
        {
            packet.setTarget(Side.SERVER);
            packet.payload().resetReaderIndex();
            packet.func_148833_a(handler);
        }
    }

    // Only the locally generated marker enters the queue. Never serialize it.
    @Override public void func_148837_a(PacketBuffer buffer) { throw new UnsupportedOperationException(); }
    @Override public void func_148840_b(PacketBuffer buffer) { throw new UnsupportedOperationException(); }
}
