package com.griefprevention.fabric.legacy.before1_15;

import com.griefprevention.fabric.ModPlatform;
import com.griefprevention.fabric.legacy.annotation.Absent;
import com.griefprevention.fabric.legacy.annotation.ShimFor;
import com.griefprevention.fabric.legacy.annotation.Static;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

@Absent("net.minecraft.world.level.block.BeehiveBlock as net.minecraft.world.level.block.Block")
final class Shims
{
    private Shims()
    {
    }

    @ShimFor("net.minecraft.world.entity.Entity")
    static final class Entities
    {
        static double getX(Entity entity)
        {
            return entity.x;
        }

        static double getY(Entity entity)
        {
            return entity.y;
        }

        static double getZ(Entity entity)
        {
            return entity.z;
        }

        static int getBlockY(Entity entity)
        {
            return Mth.floor(entity.y);
        }

        static double getEyeY(Entity entity)
        {
            return entity.y + entity.getEyeHeight();
        }

        static HitResult pick(Entity entity, double distance, float partialTick, boolean fluids)
        {
            Vec3 eye = entity.getEyePosition(partialTick);
            Vec3 look = entity.getViewVector(partialTick);
            return entity.level.clip(new ClipContext(eye, eye.add(look.x * distance, look.y * distance, look.z * distance),
                    ClipContext.Block.OUTLINE, fluids ? ClipContext.Fluid.ANY : ClipContext.Fluid.NONE, entity));
        }
    }

    @ShimFor("net.minecraft.world.level.LevelReader")
    static final class Levels
    {
        static boolean hasChunkAt(Level level, BlockPos pos)
        {
            return level.hasChunkAt(pos);
        }

        static int getHeight(Level level, Heightmap.Types type, int x, int z)
        {
            return level.getHeight(type, x, z);
        }
    }

    @ShimFor("net.minecraft.world.level.chunk.ChunkSource")
    static final class Chunks
    {
        /** Without loading anything; the method that also never waits came with a patch release. */
        static LevelChunk getChunkNow(ServerChunkCache chunks, int x, int z)
        {
            return chunks.getChunk(x, z, false);
        }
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
    /** The event's result did not carry the item in hand yet. */
    @Static
    @ShimFor("com.griefprevention.fabric.FabricUseItemEvent")
    static final class UseItemEvent
    {
        static void register(ModPlatform.UseItemListener listener)
        {
            UseItemCallback.EVENT.register(listener::onUseItem);
        }
    }
}
