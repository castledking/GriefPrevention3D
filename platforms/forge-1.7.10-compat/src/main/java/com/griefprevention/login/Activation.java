package com.griefprevention.login;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import java.util.concurrent.LinkedBlockingQueue;
import net.minecraft.network.NetworkManager;

/** One-shot handler immediately upstream of the new connection's packet handler. */
public final class Activation extends ChannelInboundHandlerAdapter
{
    private final NetworkManager manager;
    private final LinkedBlockingQueue<NetworkManager> ready;

    private Activation(NetworkManager manager, LinkedBlockingQueue<NetworkManager> ready)
    {
        this.manager = manager;
        this.ready = ready;
    }

    public static void stage(NetworkManager manager, Channel channel, LinkedBlockingQueue<NetworkManager> ready)
    {
        channel.pipeline().addLast("gp3d-activation", new Activation(manager, ready));
    }

    @Override public void channelActive(ChannelHandlerContext context) throws Exception
    {
        // NetworkManager forwards channelActive *before* assigning its channel. Both handlers
        // run inline on this channel's event loop, so wait for the downstream call to return.
        context.fireChannelActive();
        context.pipeline().remove(this);
        if (context.channel().isActive() && manager.func_150724_d()) ready.add(manager);
    }
}
