package com.griefprevention.forge.runtime;

import com.griefprevention.legacy.LegacyClaims;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.inventory.IInventory;
import net.minecraft.tileentity.IHopper;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityHopper;
import net.minecraft.world.World;

import java.util.Collections;
import java.util.List;

/** Native Forge only. Minecarts and direct hopper updates run outside the tile tick. */
public final class HopperHooks
{
    private HopperHooks() {}

    public static IInventory lookup(World world, double x, double y, double z, IHopper hopper)
    {
        if (!accessible(hopper) || !allowed(hopper, world, x, y, z) || !WorldHooks.safeChest(world, floor(x), floor(y), floor(z))) return null;
        IInventory target = TileEntityHopper.func_145893_b(world, x, y, z);
        // A chest minecart can overlap the lookup box while its centre is outside the claim.
        if (target instanceof Entity && !allowed(hopper, (Entity) target)) return null;
        return target;
    }

    public static List<?> eligible(List<?> items, IHopper cart)
    {
        if (items.isEmpty()) return items;
        return firstEligible(items, cart.func_145831_w(), cart.func_96107_aA(), cart.func_96109_aB(), cart.func_96108_aC());
    }

    public static List<?> eligible(List<?> items, World world, double x, double y, double z)
    {
        // The static pickup scan starts one block above the hopper or cart.
        return firstEligible(items, world, x, y - 1, z);
    }

    private static List<?> firstEligible(List<?> items, World world, double x, double y, double z)
    {
        for (int i = 0; i < items.size(); ++i)
        {
            EntityItem drop = (EntityItem) items.get(i);
            if (allowed(world, x, y, z, drop.field_70165_t, drop.field_70163_u, drop.field_70161_v))
                return i == 0 ? items : Collections.singletonList(drop);
        }
        return Collections.emptyList();
    }

    public static boolean pickup(IInventory target, EntityItem item)
    {
        return item != null && accessible(target) && accessible(item)
                && (!(target instanceof IHopper) || allowed((IHopper) target, item));
    }

    public static boolean accessible(IInventory inventory)
    {
        if (inventory instanceof TileEntity) return MachineHooks.inventory((TileEntity) inventory);
        return !(inventory instanceof Entity) || accessible((Entity) inventory);
    }

    private static boolean accessible(Entity entity)
    {
        return MachineHooks.machine(entity.field_70170_p, floor(entity.field_70165_t),
                floor(entity.field_70163_u), floor(entity.field_70161_v));
    }

    private static boolean allowed(IHopper hopper, Entity entity)
    {
        return allowed(hopper, entity.field_70170_p, entity.field_70165_t, entity.field_70163_u, entity.field_70161_v);
    }

    private static boolean allowed(IHopper hopper, World world, double x, double y, double z)
    {
        return world == hopper.func_145831_w() && allowed(world, hopper.func_96107_aA(), hopper.func_96109_aB(),
                hopper.func_96108_aC(), x, y, z);
    }

    private static boolean allowed(World world, double x, double y, double z, double tx, double ty, double tz)
    {
        LegacyClaims claims = ForgeProtection.store;
        return claims != null && claims.canCross(ForgeProtection.key(world),
                floor(x), floor(y), floor(z), floor(tx), floor(ty), floor(tz));
    }

    private static int floor(double value)
    {
        return (int) Math.floor(value);
    }
}
