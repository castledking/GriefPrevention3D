package com.griefprevention.historical.mixin;

import com.griefprevention.historical.ConnectionRegistration;
import java.util.List;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** The dedicated 1.7.10 server's anonymous TCP channel initializer. */
@Mixin(targets = "net.minecraft.server.network.ConnectionListener__40061135")
abstract class RemoteChannelMixin
{
    // Vanilla publishes the connection before installing its handler. The next server
    // tick can see a null channel and permanently remove the connection as disconnected.
    @Redirect(method = "initChannel(Lio/netty/channel/Channel;)V", remap = false,
            at = @At(value = "INVOKE", target = "Ljava/util/List;add(Ljava/lang/Object;)Z"))
    private boolean gp3d$register(List<Object> connections, Object connection)
    {
        ((ConnectionRegistration) connection).gp3d$registerOnActivation(connections);
        return true;
    }
}
