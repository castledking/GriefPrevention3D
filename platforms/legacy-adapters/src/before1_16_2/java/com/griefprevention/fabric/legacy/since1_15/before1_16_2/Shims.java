package com.griefprevention.fabric.legacy.since1_15.before1_16_2;

import com.griefprevention.fabric.legacy.annotation.ShimFor;
import com.griefprevention.fabric.legacy.annotation.Static;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;

final class Shims
{
    private Shims()
    {
    }

    @Static
    @ShimFor("com.griefprevention.fabric.FabricRegistries")
    static final class Registries
    {
        static String biomeName(ServerLevel level, BlockPos pos)
        {
            Identifier biome = Registry.BIOME.getKey(level.getBiome(pos));
            return biome == null ? "" : biome.getPath();
        }
    }
}
