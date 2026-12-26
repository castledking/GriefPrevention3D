package com.griefprevention.historical.mixin;

import net.minecraft.block.Block;
import net.minecraft.network.packet.s2c.play.BlockUpdateS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(BlockUpdateS2CPacket.class)
public interface BlockUpdateAccessor
{
    @Accessor("block") void gp3d$block(Block block);
    @Accessor("metadata") void gp3d$metadata(int metadata);
}
