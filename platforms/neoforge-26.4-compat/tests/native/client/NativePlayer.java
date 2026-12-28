package test.nativeplayer;

import java.nio.file.Files;
import java.nio.file.Path;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Disposable client only. Local barriers advance a fixed command sequence, one step at a time. */
@Mod("gp3d_native_player")
public final class NativePlayer {
    private static final BlockPos TARGET = new BlockPos(106, -60, 99);
    private final String[] commands = {"claim create 5", "containertrust LegacyGuest", "untrust LegacyGuest",
            "claimslist", "trust NeoHelper", "untrust NeoHelper"};
    private int step;
    private int trial;
    private int ticks;

    public NativePlayer() {
        NeoForge.EVENT_BUS.addListener(this::tick);
        NeoForge.EVENT_BUS.addListener(NativePlayer::chat);
    }

    private void tick(ClientTickEvent.Post event) {
        var game = Minecraft.getInstance();
        if (game.player == null) return;
        if (trial < 4 && Files.exists(Path.of("mine" + trial))) mine(game);
        if (step >= commands.length || !Files.exists(Path.of("go" + step))) return;
        String command = commands[step++];
        System.out.println("GP3D_SEND " + command);
        game.player.connection.sendCommand(command);
    }

    // Drive the normal survival controls. Never target the adjacent block inside the claim.
    private void mine(Minecraft game) {
        if (++ticks == 1) game.mouseHandler.grabMouse();
        game.options.keyShift.setDown(true);
        if (ticks <= 10) return;
        boolean mined = game.level.getBlockState(TARGET).isAir();
        if (mined || ticks >= 90) {
            game.options.keyAttack.setDown(false);
            game.gameMode.stopDestroyBlock();
            game.options.keyShift.setDown(false);
            System.out.println((mined ? "GP3D_MINED " : "GP3D_TIMEOUT ") + trial + " ticks=" + ticks);
            trial++;
            ticks = 0;
            return;
        }
        if (!game.player.isShiftKeyDown() || !(game.hitResult instanceof BlockHitResult hit)
                || !hit.getBlockPos().equals(TARGET)) {
            game.options.keyAttack.setDown(false);
            return;
        }
        game.options.keyAttack.setDown(true);
        if (!game.gameMode.isDestroying()) {
            System.out.println("GP3D_FACING " + hit.getBlockPos() + " sneak=" + game.player.isShiftKeyDown());
            game.gameMode.startDestroyBlock(TARGET, hit.getDirection());
        }
    }

    private static void chat(ClientChatReceivedEvent event) {
        System.out.println("GP3D_REPLY " + event.getMessage().getString());
    }
}
