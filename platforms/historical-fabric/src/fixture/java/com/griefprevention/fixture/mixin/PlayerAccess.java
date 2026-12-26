package com.griefprevention.fixture.mixin;

import net.minecraft.server.entity.living.player.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Keep vanilla respawn immunity from hiding a failed PvP hook during the local test. */
@Mixin(ServerPlayerEntity.class)
public interface PlayerAccess
{
    @Accessor("spawnProtectionTicks")
    void gp3dTest$immunity(int ticks);
}
