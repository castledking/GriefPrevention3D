package com.griefprevention.fixture.mixin;

import com.griefprevention.fixture.TestWorld;
import net.minecraft.server.entity.living.player.ServerPlayerEntity;
import net.minecraft.server.network.handler.ServerPlayNetworkHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlayNetworkHandler.class)
abstract class FixtureMixin
{
    @Shadow private ServerPlayerEntity player;

    @Inject(method = "runCommand(Ljava/lang/String;)V", at = @At("HEAD"), cancellable = true)
    private void gp3dTest$setup(String command, CallbackInfo ci)
    {
        if (!Boolean.getBoolean("gp3d.integrationTest") || !command.startsWith("/fixture ")) return;
        TestWorld.run(player, command.substring(9));
        ci.cancel();
    }
}
