package com.griefprevention.forge.runtime;

import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.legacy.LegacyClaims;
import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

/** Server-only guard calls inserted where 1.7.10 has no Forge event. */
public final class WorldHooks
{
    private WorldHooks() {}

    static boolean machine(MachineHooks.Origin source, World world, int x, int y, int z)
    {
        LegacyClaims claims = ForgeProtection.store;
        if (claims == null || !safeChest(world, x, y, z)) return false;
        if (source.world != world) return !claims.claimed(ForgeProtection.key(world), x, y, z);
        return claims.canCross(ForgeProtection.key(world), source.x, source.y, source.z, x, y, z);
    }

    public static boolean piston(World world, int x, int y, int z, int action, int facing)
    {
        LegacyClaims claims = ForgeProtection.store;
        if (claims == null || world.field_72995_K) return true;
        return claims.piston(ForgeProtection.key(world), x, y, z, action == 0, facing & 7, world::func_147437_c);
    }

    // The same scheduled tick invokes vanilla dispenser and dropper behaviors.
    public static boolean dispense(World world, int x, int y, int z)
    {
        LegacyClaims claims = ForgeProtection.store;
        if (claims == null || world.field_72995_K) return true;
        ForgeDirection face = ForgeDirection.getOrientation(world.func_72805_g(x, y, z) & 7);
        int tx = x + face.offsetX, ty = y + face.offsetY, tz = z + face.offsetZ;
        return face != ForgeDirection.UNKNOWN && claims.canCross(ForgeProtection.key(world), x, y, z, tx, ty, tz)
                && safeChest(world, tx, ty, tz);
    }

    static boolean safeChest(World level, int x, int y, int z)
    {
        Block block = level.func_147439_a(x, y, z);
        if (block != Blocks.field_150486_ae && block != Blocks.field_150447_bR) return true;
        return ForgeProtection.store.safeChest(ForgeProtection.key(level), x, y, z,
                (tx, ty, tz) -> level.func_147439_a(tx, ty, tz) == block);
    }

    public static boolean fluid(World world, int x, int y, int z)
    {
        LegacyClaims claims = ForgeProtection.store;
        if (claims == null || world.field_72995_K) return true;
        String key = ForgeProtection.key(world);
        for (ForgeDirection d : ForgeDirection.VALID_DIRECTIONS)
        {
            if (d != ForgeDirection.UP && !claims.canFlow(key, x, y, z,
                    x + d.offsetX, y + d.offsetY, z + d.offsetZ)) return false;
        }
        return true;
    }

    public static boolean burn(World world, int x, int y, int z)
    {
        LegacyClaims claims = ForgeProtection.store;
        return claims == null || world.field_72995_K || !claims.claimed(ForgeProtection.key(world), x, y, z);
    }

    public static boolean lightningFire(World world, int x, int y, int z, Block fire)
    {
        return burn(world, x, y, z) && world.func_147449_b(x, y, z, fire);
    }

    public static boolean lava(World world, int x, int y, int z)
    {
        LegacyClaims claims = ForgeProtection.store;
        if (claims == null || world.field_72995_K) return true;
        String key = ForgeProtection.key(world);
        // Include the full random ignition reach of stationary lava.
        return !claims.intersects(key, ClaimBounds.rectangle(x - 3, y - 1, z - 3, x + 3, y + 4, z + 3));
    }
}
