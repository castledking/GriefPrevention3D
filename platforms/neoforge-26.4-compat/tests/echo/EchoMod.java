package test.echo;

import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/** Disposable server fixture, compiled independently of GP3D and the login fix. */
@Mod("gp3d_echo_test")
public final class EchoMod {
    private record Ping(int sequence) implements CustomPacketPayload {
        static final Type<Ping> TYPE = new Type<>(Identifier.parse("gp3d_echo_test:ping"));

        @Override
        public Type<Ping> type() {
            return TYPE;
        }
    }

    public EchoMod(IEventBus bus) {
        bus.addListener(EchoMod::register);
    }

    private static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").optional().playBidirectional(Ping.TYPE,
                ByteBufCodecs.VAR_INT.map(Ping::new, Ping::sequence), (payload, context) -> {
                    if (!NetworkRegistry.hasChannel(context.listener(), Ping.TYPE.id())) {
                        throw new IllegalStateException("Missing echo channel");
                    }
                    context.reply(payload);
                    // Give the client a barrier to verify the reply count on this connection.
                    context.player().sendSystemMessage(Component.literal("Neo test ping accepted"));
                });
    }
}
