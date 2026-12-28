package com.griefprevention.poseidon;

import net.minecraft.server.EntityPlayer;
import net.minecraft.server.ItemStack;
import net.minecraft.server.Packet103SetSlot;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/** Resolve the inventory ABI once, before accepting logins. No dependency on either inventory class name. */
final class BetaInventory
{
    private final MethodHandle items;
    private final MethodHandle update;
    private final MethodHandle cursor;
    private final MethodHandle clear;
    private final MethodHandle pickup;
    private final MethodHandle close;

    BetaInventory()
    {
        try
        {
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            // InventoryPlayer became PlayerInventory during 1.0. The field descriptor changed too.
            Class<?> type = EntityPlayer.class.getField("inventory").getType();
            MethodHandle inventory = lookup.findGetter(EntityPlayer.class, "inventory", type);
            items = MethodHandles.filterReturnValue(inventory, lookup.findGetter(type, "items", ItemStack[].class));
            update = MethodHandles.filterReturnValue(inventory, lookup.findVirtual(type, "update", MethodType.methodType(void.class)));
            clear = MethodHandles.filterArguments(lookup.findVirtual(type, "b",
                    MethodType.methodType(void.class, ItemStack.class)), 0, inventory);
            pickup = MethodHandles.filterArguments(lookup.findVirtual(type, "pickup",
                    MethodType.methodType(boolean.class, ItemStack.class)), 0, inventory)
                    .asType(MethodType.methodType(void.class, EntityPlayer.class, ItemStack.class));

            // On Beta 1.8 y() still exists, but sends a cursor update instead of closing the window.
            // Only pair it with the exact Beta 1.7 cursor getter. Other layouts must have closeInventory.
            MethodType getter = MethodType.methodType(ItemStack.class);
            MethodHandle carried;
            String closeName;
            try
            {
                carried = lookup.findVirtual(type, "j", getter);
                closeName = "y";
            }
            catch (NoSuchMethodException moved)
            {
                carried = lookup.findVirtual(type, "l", getter);
                closeName = "closeInventory";
            }
            cursor = MethodHandles.filterReturnValue(inventory, carried);
            close = lookup.findVirtual(EntityPlayer.class, closeName, MethodType.methodType(void.class));
        }
        catch (ReflectiveOperationException error)
        {
            throw new IllegalStateException("Expected known cursor and inventory close methods", error);
        }
    }

    ItemStack[] items(Player player)
    {
        EntityPlayer handle = ((CraftPlayer) player).getHandle();
        try
        {
            return (ItemStack[]) items.invokeExact(handle);
        }
        catch (Throwable failure)
        {
            throw new IllegalStateException("Cannot read the player inventory", failure);
        }
    }

    void update(Player player)
    {
        EntityPlayer handle = ((CraftPlayer) player).getHandle();
        try
        {
            update.invokeExact(handle);
        }
        catch (Throwable failure)
        {
            throw new IllegalStateException("Cannot update the player inventory", failure);
        }
        handle.updateInventory(handle.activeContainer);
    }

    void close(EntityPlayer handle)
    {
        try
        {
            // Normal close drops the cursor. Return what fits to the player before letting the
            // server handle any overflow and synchronously reset the active container.
            ItemStack carried = (ItemStack) cursor.invokeExact(handle);
            if (carried != null)
            {
                pickup.invokeExact(handle, carried);
                if (carried.count == 0) clear.invokeExact(handle, (ItemStack) null);
            }
            close.invokeExact(handle);
            if (carried != null) handle.updateInventory(handle.defaultContainer);
        }
        catch (Throwable failure)
        {
            throw new IllegalStateException("Cannot close the protected inventory", failure);
        }
    }

    // Beta predicts item use locally. A cancelled placement can leave a ghost empty slot.
    void refreshHand(Player player)
    {
        int selected = player.getInventory().getHeldItemSlot();
        EntityPlayer handle = ((CraftPlayer) player).getHandle();
        handle.netServerHandler.sendPacket(new Packet103SetSlot(0, 36 + selected, items(player)[selected]));
    }
}
