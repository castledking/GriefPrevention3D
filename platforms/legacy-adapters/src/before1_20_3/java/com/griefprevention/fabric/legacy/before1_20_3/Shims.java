package com.griefprevention.fabric.legacy.before1_20_3;

import com.griefprevention.fabric.FabricRegistries;
import com.griefprevention.fabric.legacy.annotation.Absent;
import com.griefprevention.fabric.legacy.annotation.Constants;
import com.griefprevention.fabric.legacy.annotation.Field;
import com.griefprevention.fabric.legacy.annotation.InstanceOf;
import com.griefprevention.fabric.legacy.annotation.ShimFor;
import net.minecraft.world.entity.vehicle.boat.Boat;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.Block;

@Absent("net.minecraft.world.entity.vehicle.VehicleEntity as net.minecraft.world.entity.Entity")
final class Shims
{
    private Shims()
    {
    }

    @ShimFor("net.minecraft.world.entity.vehicle.VehicleEntity")
    static final class Vehicles
    {
        @InstanceOf
        static boolean isVehicle(Object entity)
        {
            return entity instanceof Boat || entity instanceof AbstractMinecart;
        }
    }

    /** These fields had more particular types. */
    @ShimFor("net.minecraft.world.level.block.Blocks")
    static final class BlockConstants
    {
        @Constants({"MELON", "MELON_STEM", "ATTACHED_MELON_STEM", "PUMPKIN", "PUMPKIN_STEM", "ATTACHED_PUMPKIN_STEM"})
        static Block block(String id)
        {
            return FabricRegistries.block(id);
        }

        /** Its field was renamed with it, which NeoForge notices. */
        @Constants("SHORT_GRASS")
        static Block shortGrass(String id)
        {
            return FabricRegistries.block("grass");
        }
    }

    @ShimFor("net.minecraft.world.level.Explosion$BlockInteraction")
    static final class BlockInteractions
    {
        /** Came with the wind charge, so no explosion has it. */
        @Field
        static Explosion.BlockInteraction TRIGGER_BLOCK()
        {
            return null;
        }
    }
}
