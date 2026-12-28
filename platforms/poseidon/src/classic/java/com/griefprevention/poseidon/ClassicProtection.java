package com.griefprevention.poseidon;

import com.griefprevention.messages.MessageKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.*;
import org.bukkit.event.vehicle.VehicleMoveEvent;
import org.bukkit.inventory.DoubleChestInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.function.Predicate;
import java.util.logging.Level;

import static org.bukkit.event.EventPriority.HIGHEST;

/** Public Bukkit events on 1.1-R6 through the pre-profile 1.7 servers. */
@SuppressWarnings("deprecation")
final class ClassicProtection implements Listener
{
    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST};
    private final ClassicRuntime plugin;

    ClassicProtection(ClassicRuntime plugin) { this.plugin = plugin; }

    void registerOptional()
    {
        try
        {
            Class.forName("org.bukkit.event.inventory.InventoryMoveItemEvent", false, getClass().getClassLoader());
            plugin.host.getServer().getPluginManager().registerEvents(new Transfers(), plugin.host);
        }
        catch (ClassNotFoundException beforeHoppers)
        {
            if (org.bukkit.Material.getMaterial(154) != null)
                throw new IllegalStateException("Hoppers require InventoryMoveItemEvent", beforeHoppers);
        }
        try
        {
            Class.forName("org.bukkit.event.inventory.InventoryDragEvent", false, getClass().getClassLoader());
            plugin.host.getServer().getPluginManager().registerEvents(new Drags(), plugin.host);
        }
        catch (ClassNotFoundException beforeDrags)
        {
            // Older servers expose only the click event.
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void join(PlayerJoinEvent event) { if (plugin.ready) plugin.join(event.getPlayer()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void quit(PlayerQuitEvent event) { if (plugin.ready) plugin.quit(event.getPlayer()); }

    @EventHandler(priority = HIGHEST, ignoreCancelled = true)
    public void aliases(PlayerCommandPreprocessEvent event) { plugin.aliases(event); }

    @EventHandler(priority = HIGHEST, ignoreCancelled = true)
    public void drop(PlayerDropItemEvent event) { if (!plugin.allowDrop(event)) event.setCancelled(true); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void slot(PlayerItemHeldEvent event)
    {
        plugin.shovel.switchSlot(event.getPlayer(), event.getPreviousSlot(), event.getNewSlot());
    }

    boolean build(Player player, Block block)
    {
        if (plugin.claims.canBuild(plugin.actor(player), block.getWorld().getName(), block.getX(), block.getY(), block.getZ())) return true;
        if (player != null) plugin.denied(player, block.getLocation(), MessageKey.NO_BUILD_PERMISSION);
        return false;
    }

    private boolean cross(Block from, Block to)
    {
        return from.getWorld() == to.getWorld() && plugin.claims.canCross(from.getWorld().getName(),
                from.getX(), from.getY(), from.getZ(), to.getX(), to.getY(), to.getZ());
    }

    private boolean edit(Player player, Block block)
    {
        if (!build(player, block)) return false;
        int type = block.getTypeId();
        Block otherHalf = plugin.partner(block, type);
        if (otherHalf != null && !build(player, otherHalf)) return false;
        if (type == 54 || type == 146)
            for (BlockFace side : SIDES)
            {
                Block other = block.getRelative(side);
                if (other.getTypeId() == type && !build(player, other)) return false;
            }
        return true;
    }

    @EventHandler(priority = HIGHEST, ignoreCancelled = true)
    public void place(BlockPlaceEvent event) { if (!edit(event.getPlayer(), event.getBlock())) event.setCancelled(true); }

    @EventHandler(priority = HIGHEST, ignoreCancelled = true)
    public void destroy(BlockBreakEvent event) { if (!edit(event.getPlayer(), event.getBlock())) event.setCancelled(true); }

    @EventHandler(priority = HIGHEST, ignoreCancelled = true)
    public void damage(BlockDamageEvent event) { if (!build(event.getPlayer(), event.getBlock())) event.setCancelled(true); }

    @EventHandler(priority = HIGHEST, ignoreCancelled = true)
    public void sign(SignChangeEvent event) { if (!build(event.getPlayer(), event.getBlock())) event.setCancelled(true); }

    @EventHandler(priority = HIGHEST, ignoreCancelled = true)
    public void fill(PlayerBucketFillEvent event) { if (!build(event.getPlayer(), event.getBlockClicked())) event.setCancelled(true); }

    @EventHandler(priority = HIGHEST, ignoreCancelled = true)
    public void empty(PlayerBucketEmptyEvent event)
    {
        if (!build(event.getPlayer(), event.getBlockClicked().getRelative(event.getBlockFace()))) event.setCancelled(true);
    }

    boolean use(Player player, Block block)
    {
        boolean allowed = plugin.claims.canUse(plugin.actor(player), block.getWorld().getName(),
                block.getX(), block.getY(), block.getZ());
        if (!allowed) plugin.denied(player, block.getLocation(), MessageKey.NO_CONTAINERS_PERMISSION);
        return allowed;
    }

    private boolean access(Player player, Block block)
    {
        return plugin.claims.canAccess(plugin.actor(player), block.getWorld().getName(),
                block.getX(), block.getY(), block.getZ());
    }

    @EventHandler(priority = HIGHEST)
    public void interact(PlayerInteractEvent event)
    {
        Player player = event.getPlayer();
        Block block = event.getClickedBlock();
        Action action = event.getAction();
        // Bukkit supplies air-use events in the cancelled state when vanilla predicts no action.
        if (action == Action.RIGHT_CLICK_BLOCK || action == Action.RIGHT_CLICK_AIR)
        {
            ItemStack hand = player.getItemInHand();
            if (plugin.scrollClick(player, true) || hand != null && plugin.useTool(player,
                    block == null ? null : block.getLocation(), hand.getTypeId()))
            {
                event.setCancelled(true);
                return;
            }
        }
        else if (action == Action.LEFT_CLICK_AIR || action == Action.LEFT_CLICK_BLOCK)
        {
            if (plugin.scrollClick(player, false)) event.setCancelled(true);
            if (block != null && block.getRelative(event.getBlockFace()).getTypeId() == 51
                    && !build(player, block.getRelative(event.getBlockFace()))) event.setCancelled(true);
            return;
        }
        if (block == null) return;
        boolean allowed;
        switch (block.getTypeId())
        {
            case 23: case 54: case 61: case 62: case 84: case 117: case 130: case 138:
            case 146: case 154: case 158:
                allowed = use(player, block);
                break;
            case 26: case 64: case 71: case 69: case 70: case 72: case 77: case 96: case 107: case 143: case 147: case 148:
                if (block.getTypeId() == 26 && block.getWorld().getEnvironment() != org.bukkit.World.Environment.NORMAL
                        && plugin.nearClaim(block.getLocation(), 5, 2))
                {
                    event.setCancelled(true);
                    return;
                }
                Block partner = plugin.partner(block, block.getTypeId());
                allowed = access(player, block) && (partner == null || access(player, partner));
                if (!allowed) plugin.denied(player, block.getLocation(), MessageKey.NO_ACCESS_PERMISSION);
                break;
            default:
                allowed = build(player, block);
        }
        if (!allowed) event.setCancelled(true);
    }

    private boolean inventory(Inventory inventory, Predicate<Block> permit)
    {
        if (inventory instanceof DoubleChestInventory)
        {
            DoubleChestInventory chest = (DoubleChestInventory) inventory;
            return inventory(chest.getLeftSide(), permit) && inventory(chest.getRightSide(), permit);
        }
        InventoryHolder holder = inventory.getHolder();
        if (holder instanceof BlockState) return permit.test(((BlockState) holder).getBlock());
        if (holder instanceof Entity && !(holder instanceof Player))
            return permit.test(((Entity) holder).getLocation().getBlock());
        return true;
    }

    @EventHandler(priority = HIGHEST, ignoreCancelled = true)
    public void open(InventoryOpenEvent event)
    {
        if (event.getPlayer() instanceof Player && !inventory(event.getInventory(), b -> use((Player) event.getPlayer(), b)))
            event.setCancelled(true);
    }

    @EventHandler(priority = HIGHEST, ignoreCancelled = true)
    public void click(InventoryClickEvent event)
    {
        if (event.getWhoClicked() instanceof Player && !inventory(event.getView().getTopInventory(),
                b -> use((Player) event.getWhoClicked(), b))) event.setCancelled(true);
    }

    private final class Drags implements Listener
    {
        @EventHandler(priority = HIGHEST, ignoreCancelled = true)
        public void drag(InventoryDragEvent event)
        {
            if (event.getWhoClicked() instanceof Player && !inventory(event.getView().getTopInventory(),
                    b -> use((Player) event.getWhoClicked(), b))) event.setCancelled(true);
        }
    }

    void recheck(Player player)
    {
        if (!inventory(player.getOpenInventory().getTopInventory(), b -> use(player, b))) closeWindow(player);
    }

    void closeWindow(Player player)
    {
        // CraftBukkit 1.1 R6 and early 1.2 throw on setItemOnCursor(null). Their setter
        // also strips enchantments. Keep the native stack and let the normal close
        // handle any overflow, just like the pre-annotation adapter.
        try
        {
            ItemStack cursor = player.getItemOnCursor();
            if (cursor == null || cursor.getAmount() <= 0) return;
            Inventory view = player.getInventory();
            Object inventory = view.getClass().getMethod("getInventory").invoke(view);
            Class<?> type = inventory.getClass();
            Method carried = type.getMethod("getCarried");
            Class<?> item = carried.getReturnType();
            Method clear = type.getMethod("setCarried", item);
            Field count = item.getField("count");
            Object stack = carried.invoke(inventory);
            if (stack == null) return;
            type.getMethod("pickup", item).invoke(inventory, stack);
            if (count.getInt(stack) == 0) clear.invoke(inventory, (Object) null);
        }
        catch (ReflectiveOperationException error)
        {
            plugin.host.getServer().getLogger().log(Level.WARNING,
                    "[GP3D] Could not return the cursor stack. Closing with normal server behavior.", error);
        }
        finally
        {
            player.closeInventory();
        }
        player.updateInventory();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void move(VehicleMoveEvent event)
    {
        if (event.getVehicle() instanceof InventoryHolder && !event.getFrom().getBlock().equals(event.getTo().getBlock()))
            plugin.recheckWindows();
    }

    private final class Transfers implements Listener
    {
        @EventHandler(priority = HIGHEST, ignoreCancelled = true)
        public void transfer(InventoryMoveItemEvent event)
        {
            if (!inventory(event.getSource(), a -> inventory(event.getDestination(), b -> cross(a, b))))
                event.setCancelled(true);
        }
    }

    @EventHandler(priority = HIGHEST, ignoreCancelled = true)
    public void flow(BlockFromToEvent event)
    {
        Block a = event.getBlock(), b = event.getToBlock();
        if (!plugin.claims.canFlow(a.getWorld().getName(), a.getX(), a.getY(), a.getZ(), b.getX(), b.getY(), b.getZ()))
            event.setCancelled(true);
    }

    @EventHandler(priority = HIGHEST, ignoreCancelled = true)
    public void dispense(BlockDispenseEvent event)
    {
        // Use the host's facing convention. BlockFace axes changed during the 1.4 series.
        Block source = event.getBlock();
        BlockFace face = new org.bukkit.material.Dispenser(23, source.getData()).getFacing();
        if (face == null || face == BlockFace.SELF || !cross(source, source.getRelative(face)))
            event.setCancelled(true);
    }

    private boolean claimed(Block block)
    {
        return plugin.claims.claimed(block.getWorld().getName(), block.getX(), block.getY(), block.getZ());
    }

    @EventHandler(priority = HIGHEST, ignoreCancelled = true)
    public void ignite(BlockIgniteEvent event) { if (!build(event.getPlayer(), event.getBlock())) event.setCancelled(true); }

    @EventHandler(priority = HIGHEST, ignoreCancelled = true)
    public void burn(BlockBurnEvent event) { if (claimed(event.getBlock())) event.setCancelled(true); }

    @EventHandler(priority = HIGHEST, ignoreCancelled = true)
    public void spread(BlockSpreadEvent event)
    {
        if (event.getNewState().getTypeId() == 51 && claimed(event.getBlock())) event.setCancelled(true);
    }

    @EventHandler(priority = HIGHEST, ignoreCancelled = true)
    public void prime(ExplosionPrimeEvent event)
    {
        if (event.getFire() && plugin.nearClaim(event.getEntity().getLocation(), event.getRadius(), 0))
            event.setFire(false);
    }

    @EventHandler(priority = HIGHEST, ignoreCancelled = true)
    public void explode(EntityExplodeEvent event)
    {
        for (Block b : event.blockList())
            if (!plugin.claims.canExplode(b.getWorld().getName(), b.getX(), b.getY(), b.getZ()))
            {
                event.setCancelled(true);
                return;
            }
    }

    private boolean piston(BlockPistonEvent event, int count)
    {
        Block block = event.getBlock();
        for (int step = 1; step <= count; step++)
            if (!cross(block, block.getRelative(event.getDirection(), step))) return false;
        return true;
    }

    @EventHandler(priority = HIGHEST, ignoreCancelled = true)
    public void extend(BlockPistonExtendEvent event) { if (!piston(event, event.getLength() + 1)) event.setCancelled(true); }

    @EventHandler(priority = HIGHEST, ignoreCancelled = true)
    public void retract(BlockPistonRetractEvent event) { if (!piston(event, event.isSticky() ? 2 : 1)) event.setCancelled(true); }
}
