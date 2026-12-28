package test.nativeplayer;

import java.nio.file.Files;
import java.nio.file.Path;

import net.minecraft.client.Minecraft;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Disposable client only. Local barriers advance a fixed command sequence, one step at a time. */
@Mod("gp3d_native_player")
public final class NativePlayer {
    private final String[] commands = {"claim create 5", "containertrust LegacyGuest", "untrust LegacyGuest", "claimslist"};
    private int step;

    public NativePlayer() {
        NeoForge.EVENT_BUS.addListener(this::tick);
        NeoForge.EVENT_BUS.addListener(NativePlayer::chat);
    }

    private void tick(ClientTickEvent.Post event) {
        var player = Minecraft.getInstance().player;
        if (player == null || step >= commands.length || !Files.exists(Path.of("go" + step))) return;
        String command = commands[step++];
        System.out.println("GP3D_SEND " + command);
        player.connection.sendCommand(command);
    }

    private static void chat(ClientChatReceivedEvent event) {
        System.out.println("GP3D_REPLY " + event.getMessage().getString());
    }
}
