package com.griefprevention.historical.mixin;

import com.griefprevention.historical.ConnectionRegistration;
import java.util.List;
import net.minecraft.network.Connection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Connection.class)
abstract class ConnectionMixin implements ConnectionRegistration
{
    @Unique private List<Object> gp3d$pending;

    @Override
    public void gp3d$registerOnActivation(List<Object> connections)
    {
        gp3d$pending = connections;
    }

    // Publish through the original synchronized list once the channel, address and
    // handshake protocol are initialized. Channels that never activate never enter it.
    @Inject(method = "channelActive(Lio/netty/channel/ChannelHandlerContext;)V", at = @At("TAIL"), remap = false)
    private void gp3d$activated(CallbackInfo ci)
    {
        if (gp3d$pending != null)
        {
            gp3d$pending.add(this);
            gp3d$pending = null;
        }
    }
}
