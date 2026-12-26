package com.griefprevention.poseidon;

import com.griefprevention.legacy.LegacyClaims;
import net.minecraft.server.Container;
import net.minecraft.server.ContainerChest;
import net.minecraft.server.ContainerDispenser;
import net.minecraft.server.ContainerFurnace;
import net.minecraft.server.Entity;
import net.minecraft.server.EntityHuman;
import net.minecraft.server.EntityPlayer;
import net.minecraft.server.IInventory;
import net.minecraft.server.InventoryLargeChest;
import net.minecraft.server.InventoryPlayer;
import net.minecraft.server.ItemStack;
import net.minecraft.server.TileEntity;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.bukkit.entity.StorageMinecart;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.vehicle.VehicleMoveEvent;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.util.AbstractSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** Beta Bukkit has no portable inventory-click event or server-side close API. */
final class BetaWindows
{
    // A double chest wraps two inventories, with no public access to either backing tile.
    // Resolve once on enable so an incompatible layout fails the plugin's startup check.
    private final Field first = half("b");
    private final Field second = half("c");
    private final Field blocked;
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
        // All five hosts consult this set in Container.c(viewer) immediately before
        // processing a click. Verify its meaning, not just the obfuscated field name.
        try
        {
            blocked = Container.class.getDeclaredField("b");
            blocked.setAccessible(true);
            Container probe = new Container() {
                @Override public boolean b(EntityHuman viewer) { return true; }
            };
            if (!probe.c(null)) throw new IllegalStateException("Unexpected initial Beta transaction state");
            blocked.set(probe, new TransactionGuard(blockedViewers(probe), () -> false));
            if (probe.c(null)) throw new IllegalStateException("Missing Beta inventory transaction check");
        }
        catch (ReflectiveOperationException error)
        {
            throw new IllegalStateException("Expected Beta 1.7.3 inventory transaction check", error);
        }
        this.claims = claims;
    }

    // Bukkit's interact event runs just before the host opens the inventory. For
    // staff-only access and moving carts, perform the same activation once here
    // and consume the event so even the first click is guarded.
    void openBlock(Player player, UUID actor, Block block)
    {
        if (player.getWorld() != block.getWorld()) return;
        EntityPlayer viewer = ((CraftPlayer) player).getHandle();
        net.minecraft.server.Block.byId[block.getTypeId()].interact(viewer.world,
                block.getX(), block.getY(), block.getZ(), viewer);
        recheck(player, actor);
    }

    void openCart(Player player, UUID actor, StorageMinecart cart)
    {
        if (player.getWorld() != cart.getWorld()) return;
        ((CraftPlayer) player).getHandle().c(((CraftEntity) cart).getHandle());
        recheck(player, actor);
    }

    @SuppressWarnings("unchecked")
    private Set<EntityHuman> blockedViewers(Container open) throws IllegalAccessException
    {
        return (Set<EntityHuman>) blocked.get(open);
    }

    // Preserve the server's own transaction rejection and acknowledgement state.
    // This delegate belongs to one window. No change to the server packet registry.
    private static final class TransactionGuard extends AbstractSet<EntityHuman>
    {
        private final Set<EntityHuman> original;
        private final BooleanSupplier access;

        TransactionGuard(Set<EntityHuman> original, BooleanSupplier access)
        {
            this.original = original;
            this.access = access;
        }

        @Override public boolean contains(Object viewer) { return !access.getAsBoolean() || original.contains(viewer); }
        @Override public Iterator<EntityHuman> iterator() { return original.iterator(); }
        @Override public int size() { return original.size(); }
        @Override public boolean add(EntityHuman viewer) { return original.add(viewer); }
        @Override public boolean remove(Object viewer) { return original.remove(viewer); }
    }

    void closeGuarded(Player player)
    {
        EntityPlayer viewer = ((CraftPlayer) player).getHandle();
        try
        {
            if (blockedViewers(viewer.activeContainer) instanceof TransactionGuard) close(viewer);
        }
        catch (IllegalAccessException error)
        {
            throw new IllegalStateException(error);
        }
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

    void teleport(PlayerTeleportEvent event)
    {
        // Original CraftBukkit keeps old-world menus alive across a dimension
        // change and has no PlayerChangedWorldEvent. Close before the transfer.
        if (event.isCancelled() || event.getTo() == null || event.getTo().getWorld() == event.getPlayer().getWorld()) return;
        EntityPlayer viewer = ((CraftPlayer) event.getPlayer()).getHandle();
        if (storage(viewer.activeContainer)) close(viewer);
    }

    private static boolean storage(Container open)
    {
        return open instanceof ContainerChest || open instanceof ContainerFurnace || open instanceof ContainerDispenser;
    }

    void moved(VehicleMoveEvent move, Map<Player, UUID> players)
    {
        if (!(move.getVehicle() instanceof StorageMinecart)) return;
        Location from = move.getFrom();
        Location to = move.getTo();
        if (from.getWorld() == to.getWorld())
        {
            if (from.getBlockX() == to.getBlockX() && from.getBlockY() == to.getBlockY()
                    && from.getBlockZ() == to.getBlockZ()) return;
            if (!claims.claimed(to.getWorld().getName(), to.getBlockX(), to.getBlockY(), to.getBlockZ())) return;
        }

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
        if (!storage(open)) return;
        // In each of these Beta menus slot zero belongs to the opened inventory.
        IInventory inventory = open.b(0).inventory;
        if (cart != null && inventory != cart) return;
        if (!(inventory instanceof Entity) && allowed(inventory, actor, false)) return;
        if (!canTransact(handle, open, inventory, actor))
        {
            close(handle);
            return;
        }

        // Also covers a window which first became staff-only after a change
        // to the claim, trust list or position of its backing cart.
        try
        {
            Set<EntityHuman> original = blockedViewers(open);
            if (!(original instanceof TransactionGuard))
                blocked.set(open, new TransactionGuard(original, () -> {
                    if (handle.activeContainer != open) return false;
                    if (canTransact(handle, open, inventory, actor)) return true;
                    close(handle);
                    return false;
                }));
        }
        catch (IllegalAccessException error)
        {
            close(handle);
            throw new IllegalStateException(error);
        }
    }

    private boolean canTransact(EntityPlayer viewer, Container open, IInventory inventory, UUID actor)
    {
        // Beta checks a cart's life and reach on the next tick, which can be
        // after a click. Its distance check also ignores the world entirely.
        if (inventory instanceof Entity && (((Entity) inventory).world != viewer.world || !open.b(viewer)))
            return false;
        return allowed(inventory, actor, true);
    }

    private static void close(EntityPlayer handle)
    {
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

    private boolean allowed(IInventory inventory, UUID actor, boolean staff)
    {
        if (inventory instanceof InventoryLargeChest)
        {
            try
            {
                return allowed((IInventory) first.get(inventory), actor, staff)
                        && allowed((IInventory) second.get(inventory), actor, staff);
            }
            catch (IllegalAccessException error)
            {
                return false;
            }
        }
        if (inventory instanceof TileEntity)
        {
            TileEntity tile = (TileEntity) inventory;
            return tile.world != null && allowed(actor, tile.world.getWorld().getName(), tile.x, tile.y, tile.z, staff);
        }
        if (inventory instanceof Entity)
        {
            Location at = ((Entity) inventory).getBukkitEntity().getLocation();
            return allowed(actor, at.getWorld().getName(), at.getBlockX(), at.getBlockY(), at.getBlockZ(), staff);
        }
        return false;
    }

    private boolean allowed(UUID actor, String world, int x, int y, int z, boolean staff)
    {
        return staff ? claims.canUse(actor, world, x, y, z) : claims.canUseWithoutStaff(actor, world, x, y, z);
    }
}
