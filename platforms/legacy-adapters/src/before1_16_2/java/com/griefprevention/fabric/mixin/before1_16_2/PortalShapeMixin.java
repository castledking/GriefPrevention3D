package com.griefprevention.fabric.mixin.before1_16_2;

import com.griefprevention.fabric.FabricMutationContext;
import com.griefprevention.fabric.FabricWorldProtection;
import com.griefprevention.fabric.legacy.PortalFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.NetherPortalBlock;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.ArrayList;
import java.util.List;

@Mixin(NetherPortalBlock.PortalShape.class)
abstract class PortalShapeMixin implements PortalFrame
{
    @Shadow @Final private LevelAccessor level;
    @Shadow @Final private Direction rightDir;
    @Shadow private BlockPos bottomLeft;
    @Shadow private int height;
    @Shadow private int width;

    @Override
    public boolean griefPrevention$mayLight()
    {
        if (!(this.level instanceof ServerLevel) || this.bottomLeft == null)
        {
            return true;
        }
        List<BlockPos> blocks = new ArrayList<>();
        for (int x = 0; x < this.width; x++)
        {
            for (int y = 0; y < this.height; y++)
            {
                blocks.add(this.bottomLeft.relative(this.rightDir, x).above(y));
            }
        }
        FabricMutationContext.Context context = FabricMutationContext.current();
        return FabricWorldProtection.mayCreatePortal((ServerLevel) this.level, blocks, context == null ? null : context.actor());
    }
}
