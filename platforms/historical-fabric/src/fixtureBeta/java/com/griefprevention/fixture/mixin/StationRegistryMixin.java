package com.griefprevention.fixture.mixin;

import com.griefprevention.fixture.ScheduledMachine;
import net.minecraft.block.Block;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Block.class)
abstract class StationRegistryMixin
{
    @Inject(method = "<clinit>", at = @At("TAIL"))
    private static void gp3dTest$register(CallbackInfo ci) throws ReflectiveOperationException
    {
        if (!Boolean.getBoolean("gp3d.integrationTest")) return;
        // Populate Beta's numeric registry before it loads chunks containing this saved block.
        ScheduledMachine scheduled = ScheduledMachine.BLOCK;
        if (System.getProperty("gp3d.stationPort") == null) return;
        // StationAPI closes its registry before the first client connects. Use its
        // public API during bootstrap, without requiring it to compile the fixture.
        String api = "net.modificationstation.stationapi.api.";
        Class<?> registry = Class.forName(api + "registry.Registry");
        Class<?> identifier = Class.forName(api + "util.Identifier");
        Object blocks = Class.forName(api + "registry.BlockRegistry").getField("INSTANCE").get(null);
        Object name = identifier.getMethod("of", String.class).invoke(null, "gp3d_test_fixture:scheduled");
        registry.getMethod("register", registry, identifier, Object.class).invoke(null, blocks, name, scheduled);
    }
}
