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
import net.minecraft.server.InventoryPlayer;
import net.minecraft.server.ItemStack;
import net.minecraft.server.TileEntity;
import org.bukkit.Location;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.bukkit.entity.StorageMinecart;
import org.bukkit.event.vehicle.VehicleMoveEvent;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.util.Map;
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
        // Beta 1.8 still has y(), but it sends a cursor update instead of closing
        // the window. Its j() returns void. Check the exact pair before login.
        try
        {
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            lookup.findVirtual(InventoryPlayer.class, "j", MethodType.methodType(ItemStack.class));
            lookup.findVirtual(EntityPlayer.class, "y", MethodType.methodType(void.class));
        }
        catch (ReflectiveOperationException error)
        {
            throw new IllegalStateException("Expected Beta 1.7.3 cursor and inventory close methods", error);
        }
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

    void moved(VehicleMoveEvent move, Map<Player, UUID> players)
    {
        if (!(move.getVehicle() instanceof StorageMinecart)) return;
        Location from = move.getFrom();
        Location to = move.getTo();
        if (from.getWorld() == to.getWorld() && from.getBlockX() == to.getBlockX()
                && from.getBlockY() == to.getBlockY() && from.getBlockZ() == to.getBlockZ()) return;
        if (!claims.claimed(to.getWorld().getName(), to.getBlockX(), to.getBlockY(), to.getBlockZ())) return;

        // Beta does not expose a viewer list. Only inspect the permissions of
        // players whose current menu is backed by this exact moving cart.
        Entity cart = ((CraftEntity) move.getVehicle()).getHandle();
        players.forEach((player, actor) -> recheck(player, actor, cart));
    }

    void recheck(Player player, UUID actor)
    {
        recheck(player, actor, null);
    }

    private void recheck(Player player, UUID actor, Entity cart)
    {
        EntityPlayer handle = ((CraftPlayer) player).getHandle();
        Container open = handle.activeContainer;
        if (!(open instanceof ContainerChest || open instanceof ContainerFurnace || open instanceof ContainerDispenser))
            return;
        // In each of these Beta menus slot zero belongs to the opened inventory.
        IInventory inventory = open.b(0).inventory;
        if (cart != null && inventory != cart) return;
        if (allowed(inventory, actor)) return;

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
