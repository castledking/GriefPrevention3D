package com.griefprevention.fixture.mixin;

import com.griefprevention.fixture.ScheduledMachine;
import net.minecraft.block.Block;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Block.class)
abstract class BlockRegistryMixin
{
    @Inject(method = "init()V", at = @At("TAIL"))
    private static void gp3dTest$register(CallbackInfo ci)
    {
        // OSL freezes registries before the first login.
        if (Boolean.getBoolean("gp3d.integrationTest"))
            Block.REGISTRY.register(ScheduledMachine.ID, "gp3d_test_fixture:scheduled", ScheduledMachine.BLOCK);
    }
}
