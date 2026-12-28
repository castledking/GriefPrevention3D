package test.nativeprobe;

import net.minecraft.network.ConnectionProtocol;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.registration.ChannelAttributes;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/** Dedicated test server only. Report the actual negotiated type through both NeoForge APIs. */
@Mod("gp3d_native_probe")
public final class NativeProbe {
    public NativeProbe() {
        NeoForge.EVENT_BUS.addListener(NativeProbe::onLogin);
    }

    private static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        // The covariant getter returning ServerPlayer was absent in 26.4.0.4-beta.
        ServerPlayer player = (ServerPlayer) ((PlayerEvent) event).getEntity();
        var listener = player.connection;
        System.out.println("GP3D_NATIVE " + player.getGameProfile().name()
                + " listener=" + listener.getConnectionType()
                + " registry=" + NetworkRegistry.getConnectionType(listener.getConnection()));
        var setup = ChannelAttributes.getPayloadSetup(listener.getConnection());
        if (setup != null) {
            var channels = setup.getChannels(ConnectionProtocol.PLAY).keySet().stream()
                    .map(Object::toString).sorted().toList();
            System.out.println("GP3D_PLAY " + player.getGameProfile().name() + " " + channels);
        }
    }
}
