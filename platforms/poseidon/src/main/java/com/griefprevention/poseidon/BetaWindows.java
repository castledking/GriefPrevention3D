package com.griefprevention.poseidon;

import com.griefprevention.legacy.LegacyClaims;
import net.minecraft.server.Container;
import net.minecraft.server.ContainerChest;
import net.minecraft.server.ContainerDispenser;
import net.minecraft.server.ContainerFurnace;
import net.minecraft.server.Entity;
import net.minecraft.server.EntityPlayer;
import net.minecraft.server.IInventory;
import net.minecraft.server.InventoryLargeChest;
import net.minecraft.server.ItemStack;
import net.minecraft.server.TileEntity;
import org.bukkit.Location;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;

import java.lang.reflect.Field;
import java.util.UUID;

/** Beta Bukkit has no portable inventory-click event or server-side close API. */
final class BetaWindows
{
    // A double chest wraps two inventories, with no public access to either backing tile.
    // Resolve once on enable so an incompatible layout fails the plugin's startup check.
    private final Field first = half("b");
    private final Field second = half("c");
    private final LegacyClaims claims;

    BetaWindows(LegacyClaims claims)
    {
        this.claims = claims;
    }

    private static Field half(String name)
    {
        try
        {
            Field field = InventoryLargeChest.class.getDeclaredField(name);
            if (field.getType() != IInventory.class)
                throw new IllegalStateException("Unexpected combined chest field " + name);
            field.setAccessible(true);
            return field;
        }
        catch (NoSuchFieldException error)
        {
            throw new IllegalStateException("Missing combined chest field " + name, error);
        }
    }

    void recheck(Player player, UUID actor)
    {
        EntityPlayer handle = ((CraftPlayer) player).getHandle();
        Container open = handle.activeContainer;
        if (!(open instanceof ContainerChest || open instanceof ContainerFurnace || open instanceof ContainerDispenser))
            return;
        // In each of these Beta menus slot zero belongs to the opened inventory.
        if (allowed(open.b(0).inventory, actor)) return;

        // A normal Beta close drops the carried stack. Return as much as fits to
        // the player before closing. Only a leftover stack follows vanilla's drop path.
        ItemStack carried = handle.inventory.j();
        if (carried != null)
        {
            handle.inventory.pickup(carried);
            if (carried.count == 0) handle.inventory.b((ItemStack) null);
        }
        handle.y(); // Send Packet101CloseWindow and reset the active container synchronously.
        if (carried != null) handle.updateInventory(handle.defaultContainer);
    }

    private boolean allowed(IInventory inventory, UUID actor)
    {
        if (inventory instanceof InventoryLargeChest)
        {
            try
            {
                return allowed((IInventory) first.get(inventory), actor)
                        && allowed((IInventory) second.get(inventory), actor);
            }
            catch (IllegalAccessException error)
            {
                return false;
            }
        }
        if (inventory instanceof TileEntity)
        {
            TileEntity tile = (TileEntity) inventory;
            return tile.world != null && claims.canUse(actor, tile.world.getWorld().getName(), tile.x, tile.y, tile.z);
        }
        if (inventory instanceof Entity)
        {
            Location at = ((Entity) inventory).getBukkitEntity().getLocation();
            return claims.canUse(actor, at.getWorld().getName(), at.getBlockX(), at.getBlockY(), at.getBlockZ());
        }
        return false;
    }
}
