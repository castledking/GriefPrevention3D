package com.griefprevention.fabric.legacy.since1_16_2.before1_17;

import com.griefprevention.fabric.legacy.annotation.ShimFor;
import com.griefprevention.fabric.legacy.annotation.Static;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;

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
            Biome biome = level.getBiome(pos);
            return level.getServer().registryAccess().registry(Registry.BIOME_REGISTRY)
                    .map(biomes -> biomes.getKey(biome)).map(Identifier::getPath).orElse("");
        }
    }
}
