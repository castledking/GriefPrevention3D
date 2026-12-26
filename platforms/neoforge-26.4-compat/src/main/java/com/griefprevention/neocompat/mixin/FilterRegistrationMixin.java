package com.griefprevention.neocompat.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.netty.util.AttributeKey;
import net.minecraft.network.Connection;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.filters.NetworkFilters;
import net.neoforged.neoforge.network.registration.ChannelAttributes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(value = NetworkFilters.class, remap = false)
abstract class FilterRegistrationMixin {
    @Unique
    private static final AttributeKey<Object> GP3D_FILTER_LOCK = AttributeKey.valueOf("gp3d_neocompat:filter_lock");

    @WrapMethod(method = "injectIfNecessary(Lnet/minecraft/network/Connection;)V", require = 1)
    private static void gp3d$serializeRegistration(Connection connection, Operation<Void> original) {
        if (ChannelAttributes.getConnectionType(connection) != ConnectionType.OTHER) {
            original.call(connection);
            return;
        }
        // During the switch to play, the outbound configuration task and the server
        // thread can both run the remove/add sequence. Preserve both calls on their
        // original threads. Only this connection shares the private attribute.
        synchronized (connection.channel().attr(GP3D_FILTER_LOCK)) {
            original.call(connection);
        }
        if (Boolean.getBoolean("griefprevention3d.verifyMixins")) {
            System.out.println("GP3D NeoForge filter registration completed on "
                    + (connection.channel().eventLoop().inEventLoop() ? "event loop" : "server thread"));
        }
    }
}
