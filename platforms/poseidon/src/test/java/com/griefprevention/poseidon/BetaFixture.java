package com.griefprevention.poseidon;

import net.minecraft.server.EntityPlayer;
import net.minecraft.server.IInventory;
import net.minecraft.server.Packet102WindowClick;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Dispenser;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Boat;
import org.bukkit.entity.Egg;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.entity.StorageMinecart;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.ExplosionPrimeEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerEggThrowEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.vehicle.VehicleDamageEvent;
import org.bukkit.event.vehicle.VehicleMoveEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/** Test-only plugin. Never included in the distributable. */
public final class BetaFixture extends JavaPlugin implements Listener
{
    private Boat boat;
    private PermissionAttachment trustDeny, staffDeny, staffGrant;
    private boolean blockMenus;
    private StorageMinecart cart;
    private enum Route { STRAIGHT, UPHILL, DOWNHILL, NORTH, SOUTH }
    private Route route;
    private boolean railTrusted, midpoint, cancelTeleport;
    private boolean closedBeforeTeleport;
    private Location returnFromNether;
    private int targetX;
    private Boolean boatCancelled, meleeCancelled, arrowCancelled, shooterlessCancelled, dispenseCancelled;
    private Boolean hatched;
    private int eggSpawns;
    private int blockedSpawns;
    private Entity chick;
    private int bedExplosions;

    @Override
    public void onEnable()
    {
        // A plugin at an earlier priority may have its own menu restrictions.
        for (Event.Type type : new Event.Type[]{Event.Type.PLAYER_INTERACT, Event.Type.PLAYER_INTERACT_ENTITY})
            getServer().getPluginManager().registerEvent(type, this, (listener, raw) -> {
                if (blockMenus) ((Cancellable) raw).setCancelled(true);
            }, Event.Priority.High, this);
        getServer().getPluginManager().registerEvent(Event.Type.PLAYER_TELEPORT, this, (listener, raw) -> {
            PlayerTeleportEvent teleport = (PlayerTeleportEvent) raw;
            if (teleport.getTo().getWorld().getEnvironment() == World.Environment.NETHER)
            {
                EntityPlayer viewer = ((CraftPlayer) teleport.getPlayer()).getHandle();
                closedBeforeTeleport = viewer.activeContainer == viewer.defaultContainer;
            }
            if (cancelTeleport) teleport.setCancelled(true);
        }, Event.Priority.High, this);
        getServer().getPluginManager().registerEvent(Event.Type.VEHICLE_MOVE, this,
                (listener, raw) -> cartMoved((VehicleMoveEvent) raw), Event.Priority.Monitor, this);
        // Monitor the real hits so a miss, spawn immunity or a disabled game mechanic cannot pass.
        getServer().getPluginManager().registerEvent(Event.Type.ENTITY_DAMAGE, this, (listener, raw) -> {
            if (!(raw instanceof EntityDamageByEntityEvent)) return;
            EntityDamageByEntityEvent event = (EntityDamageByEntityEvent) raw;
            if (event.getEntity() != getServer().getPlayer("LandOwner")) return;
            Player guest = getServer().getPlayer("GuestTest");
            if (event.getDamager() == guest) meleeCancelled = event.isCancelled();
            if (event.getDamager() instanceof Arrow && ((Arrow) event.getDamager()).getShooter() == guest)
                arrowCancelled = event.isCancelled();
            if (event.getDamager() instanceof Arrow && ((Arrow) event.getDamager()).getShooter() == null)
                shooterlessCancelled = event.isCancelled();
        }, Event.Priority.Monitor, this);
        getServer().getPluginManager().registerEvent(Event.Type.BLOCK_DISPENSE, this, (listener, raw) ->
                dispenseCancelled = ((BlockDispenseEvent) raw).isCancelled(), Event.Priority.Monitor, this);
        // Force the hatch roll to succeed. The real projectile and spawn events still run normally.
        getServer().getPluginManager().registerEvent(Event.Type.PLAYER_EGG_THROW, this, (listener, raw) -> {
            PlayerEggThrowEvent event = (PlayerEggThrowEvent) raw;
            event.setHatching(true);
            event.setNumHatches((byte) 1);
        }, Event.Priority.Lowest, this);
        getServer().getPluginManager().registerEvent(Event.Type.PLAYER_EGG_THROW, this, (listener, raw) ->
                hatched = ((PlayerEggThrowEvent) raw).isHatching(), Event.Priority.Monitor, this);
        // A dispenser bypasses PlayerEggThrowEvent. Seed only the egg's hatch roll at impact.
        getServer().getPluginManager().registerEvent(Event.Type.PROJECTILE_HIT, this, (listener, raw) -> {
            Entity hit = ((ProjectileHitEvent) raw).getEntity();
            if (hit instanceof Egg && ((Egg) hit).getShooter() == null)
            {
                getServer().getLogger().info("[GP3DTestFixture] Dispenser egg hit at " + hit.getLocation());
                seedHatch((CraftEntity) hit);
            }
        }, Event.Priority.Lowest, this);
        getServer().getPluginManager().registerEvent(Event.Type.CREATURE_SPAWN, this, (listener, raw) -> {
            CreatureSpawnEvent event = (CreatureSpawnEvent) raw;
            if (event.getSpawnReason() != CreatureSpawnEvent.SpawnReason.EGG) return;
            chick = event.getEntity();
            if (event.isCancelled()) blockedSpawns++;
            else eggSpawns++;
        }, Event.Priority.Monitor, this);
        getServer().getPluginManager().registerEvent(Event.Type.VEHICLE_DAMAGE, this, (listener, raw) -> {
            VehicleDamageEvent event = (VehicleDamageEvent) raw;
            if (event.getVehicle() == boat && event.getAttacker() == getServer().getPlayer("GuestTest"))
                boatCancelled = event.isCancelled();
        }, Event.Priority.Monitor, this);
        getServer().getPluginManager().registerEvent(Event.Type.ENTITY_EXPLODE, this, (listener, raw) -> {
            EntityExplodeEvent event = (EntityExplodeEvent) raw;
            if (event.getLocation().getWorld().getEnvironment() == World.Environment.NETHER) bedExplosions++;
        }, Event.Priority.Monitor, this);
        // The wilderness blast may kill the guest. Have the owner report the outcome next tick.
        getServer().getPluginManager().registerEvent(Event.Type.PLAYER_INTERACT, this, (listener, raw) -> {
            PlayerInteractEvent event = (PlayerInteractEvent) raw;
            Block foot = event.getClickedBlock();
            if (foot == null || foot.getWorld().getEnvironment() != World.Environment.NETHER) return;
            World world = foot.getWorld();
            int x = foot.getX(), y = foot.getY(), z = foot.getZ();
            if (world.getBlockTypeIdAt(x, y, z) != 26) return;
            boolean cancelled = event.isCancelled();
            getServer().getScheduler().scheduleSyncDelayedTask(this, () -> getServer().getPlayer("LandOwner")
                    .sendMessage("bed=" + x + " cancelled=" + cancelled
                            + " head=" + world.getBlockTypeIdAt(x, y, z + 1) + " explosions=" + bedExplosions), 1);
        }, Event.Priority.Monitor, this);
    }

    @Override
    public void onDisable()
    {
        if (restoreFireOdds != null) restoreFireOdds.run();
        getServer().getLogger().info("[GP3DTestFixture] Online at shutdown: " + getServer().getOnlinePlayers().length);
    }

    private boolean junction()
    {
        return route == Route.NORTH || route == Route.SOUTH;
    }

    private void prepareCart(Player player)
    {
        World world = player.getWorld();
        player.getInventory().clear();
        midpoint = false;
        if (junction())
        {
            // Enter a T from the west in wilderness. A torch at the east side switches
            // the exit between the claimed north rail and the unclaimed south rail.
            player.teleport(new Location(world, 102.5, 100, 102.5));
            world.getBlockAt(102, 100, 104).setTypeIdAndData(66, (byte) 1, false);
            for (int z = 103; z <= 105; z++)
                world.getBlockAt(103, 100, z).setTypeIdAndData(66, (byte) 0, false);
            cart = world.spawn(new Location(world, 102.5, 100, 104.5), StorageMinecart.class);
        }
        else
        {
            player.teleport(new Location(world, 104.5, 100, 100.5));
            for (int x = 101; x <= 105; x++)
                world.getBlockAt(x, 100, 102).setTypeIdAndData(66, (byte) 1, false);
            if (route == Route.DOWNHILL)
            {
                world.getBlockAt(104, 100, 102).setTypeIdAndData(1, (byte) 0, false);
                world.getBlockAt(104, 101, 102).setTypeIdAndData(66, (byte) 1, false);
            }
            int y = route == Route.DOWNHILL ? 101 : 100;
            cart = world.spawn(new Location(world, 104.5, y, 102.5), StorageMinecart.class);
        }
        cart.getInventory().setItem(0, new ItemStack(264, 3));
        cart.getInventory().setItem(1, new ItemStack(264, 5));
        cart.getInventory().setItem(2, new ItemStack(264, 7));
        player.sendMessage("cart=" + cart.getEntityId());
    }

    private void launch(World world)
    {
        if (junction())
        {
            Block torch = world.getBlockAt(104, 100, 104);
            torch.setTypeIdAndData(76, (byte) 5, true);
            if (route == Route.SOUTH) torch.setTypeId(0);
            cart.setVelocity(new Vector(0.30, 0, 0));
            return;
        }
        // A powered rail against stone starts the cart from rest on either slope.
        int y = route == Route.DOWNHILL ? 101 : 100;
        if (route == Route.UPHILL)
            for (int x = 101; x <= 102; x++)
            {
                world.getBlockAt(x, 100, 102).setTypeIdAndData(1, (byte) 0, false);
                world.getBlockAt(x, 101, 102).setTypeIdAndData(66, (byte) 1, false);
            }
        else world.getBlockAt(104, 100, 103).setTypeIdAndData(1, (byte) 0, false);
        world.getBlockAt(105, y, 102).setTypeIdAndData(1, (byte) 0, false);
        world.getBlockAt(103, 100, 102).setTypeIdAndData(27, (byte) (route == Route.UPHILL ? 3 : 2), false);
        world.getBlockAt(104, y, 102).setTypeIdAndData(27, (byte) 1, false);
        world.getBlockAt(104, y, 103).setTypeIdAndData(76, (byte) 5, true);
    }

    private void checkMenu(boolean open)
    {
        EntityPlayer viewer = ((CraftPlayer) getServer().getPlayer("GuestTest")).getHandle();
        IInventory contents = (IInventory) ((CraftEntity) cart).getHandle();
        if ((viewer.activeContainer != viewer.defaultContainer) != open
                || open && viewer.activeContainer.b(0).inventory != contents)
            throw new AssertionError("Unexpected cart menu on " + route + " at " + cart.getLocation());
        if (diamonds(contents) != 12 || diamonds(viewer.inventory) != (open ? 0 : 3)
                || diamonds(viewer.inventory.j()) != (open ? 3 : 0))
            throw new AssertionError("Unexpected diamonds on " + route + " at " + cart.getLocation());
    }

    private void cartMoved(VehicleMoveEvent move)
    {
        if (move.getVehicle() != cart) return;
        Location from = move.getFrom(), to = move.getTo();
        if (from.getBlockX() == to.getBlockX() && from.getBlockZ() == to.getBlockZ()) return;
        if (junction())
        {
            if (to.getBlockX() == 103 && to.getBlockZ() == 104)
            {
                checkMenu(true);
                midpoint = true;
                return;
            }
            Block track = cart.getWorld().getBlockAt(103, 100, 104);
            boolean north = route == Route.NORTH;
            if (!midpoint || track.getTypeId() != 66 || track.getData() != (north ? 8 : 7)
                    || to.getBlockX() != 103 || to.getBlockZ() != (north ? 103 : 105))
                throw new AssertionError("Unexpected " + route + " exit " + to + " rail=" + track.getData());
            checkMenu(!north || railTrusted);
        }
        else if (route != Route.STRAIGHT)
        {
            if (to.getBlockX() == 103)
            {
                checkMenu(railTrusted);
                midpoint = true;
                return;
            }
            boolean uphill = route == Route.UPHILL;
            Block rail = cart.getWorld().getBlockAt(104, uphill ? 100 : 101, 102);
            Block slope = cart.getWorld().getBlockAt(103, 100, 102);
            if (!midpoint || rail.getTypeId() != 27 || rail.getData() != 9
                    || slope.getTypeId() != 27 || slope.getData() != (uphill ? 11 : 10)
                    || from.getBlockX() != 103 || to.getBlockX() != 102 || to.getBlockY() != (uphill ? 101 : 100))
                throw new AssertionError("Unexpected " + route + " landing " + to + " rail=" + rail.getData()
                        + " slope=" + slope.getData());
            checkMenu(railTrusted);
        }
        cart.setVelocity(new Vector());
        int start = junction() ? from.getBlockZ() : from.getBlockX();
        int end = junction() ? to.getBlockZ() : to.getBlockX();
        getServer().getPlayer("LandOwner").sendMessage("cart crossed " + start + " to " + end);
    }

    private static IInventory inventory(World world, int x, int z)
    {
        return (IInventory) ((CraftWorld) world).getHandle().getTileEntity(x, 100, z);
    }

    private static int diamonds(IInventory inventory)
    {
        int count = 0;
        for (int slot = 0; slot < inventory.getSize(); slot++) count += diamonds(inventory.getItem(slot));
        return count;
    }

    private static int diamonds(net.minecraft.server.ItemStack item)
    {
        return item != null && item.id == 264 ? item.count : 0;
    }

    private static int droppedDiamonds(World world)
    {
        return droppedItems(world, 264);
    }

    private static int droppedItems(World world, int type)
    {
        int count = 0;
        for (Entity entity : world.getEntities())
        {
            if (!(entity instanceof Item)) continue;
            ItemStack stack = ((Item) entity).getItemStack();
            if (stack.getTypeId() == type) count += stack.getAmount();
        }
        return count;
    }

    static int surface(int x, int z)
    {
        return 97 + (x + z) % 5;
    }

    static int surfaceId(int y)
    {
        return y == 100 ? 35 : y % 2 == 0 ? 4 : 1;
    }

    private static void terrain(World world, boolean prepare)
    {
        for (int x = 96; x <= 104; x++)
        {
            for (int z = 96; z <= 104; z++)
            {
                if (Math.max(Math.abs(x - 100), Math.abs(z - 100)) != 4) continue;
                int top = surface(x, z);
                for (int y = 96; y <= 127; y++)
                {
                    Block block = world.getBlockAt(x, y, z);
                    int id = y > top ? 0 : y < top ? 1 : surfaceId(y);
                    byte data = (byte) (id == 35 ? 11 : 0); // Blue wool tests metadata restoration.
                    if (prepare) block.setTypeIdAndData(id, data, false);
                    else if (block.getTypeId() != id || block.getData() != data)
                        throw new AssertionError("Preview changed world at " + block.getLocation());
                }
            }
        }
    }

    private static void previewBarrier(Player player, boolean checkTerrain)
    {
        if (checkTerrain) terrain(player.getWorld(), false);
        // Packet 53 is queued separately from chat. Resend an unrelated real block
        // on that same queue so the client knows when all preceding changes arrived.
        Block marker = player.getWorld().getBlockAt(100, 0, 100);
        player.sendBlockChange(marker.getLocation(), marker.getTypeId(), marker.getData());
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args)
    {
        if (!(sender instanceof Player))
        {
            // Console only, in the disposable loopback test server.
            if (args.length == 1 && ("staff".equals(args[0]) || "ordinary".equals(args[0])))
            {
                Player subject = getServer().getPlayer("GuestTest");
                boolean operator = "staff".equals(args[0]);
                // The 2011 CraftPlayer.setOp(false) still executes the grant path.
                // Use the host's console commands and assert the resulting permission.
                if (subject.isOp() != operator) throw new AssertionError("Operator status did not change");
                subject.recalculatePermissions();
                if (subject.hasPermission("griefprevention.ignoreclaims") != operator)
                    throw new AssertionError("Operator permission did not change");
                getServer().getPlayer("LandOwner").sendMessage("role=" + args[0]);
                return true;
            }
            if (args.length != 1 || !"disconnect".equals(args[0])) return false;
            for (Player online : getServer().getOnlinePlayers()) online.kickPlayer("Fixture complete");
            return true;
        }
        Player player = (Player) sender;
        World world = player.getWorld();
        switch (args[0])
        {
            case "commands":
                Plugin claims = getServer().getPluginManager().getPlugin("GriefPrevention3D-Beta");
                boolean merged = claims == null;
                if (merged) claims = getServer().getPluginManager().getPlugin("GriefPrevention3D");
                if (claims == null || !claims.isEnabled() || getServer().getPluginCommand("gp3d") != null)
                    throw new AssertionError("Expected GP3D with no /gp3d command");
                for (String alias : new String[]{"claim", "claimkit", "aclaim", "trust", "accesstrust", "containertrust",
                        "managetrust", "untrust", "abandonclaim", "extendclaim", "restrictsubclaim", "claimpvp",
                        "claimslist", "trustlist", "mergeclaims", "create", "ct", "tr", "ut", "at", "mt",
                        "claimlist", "listclaims", "unclaim", "declaim", "removeclaim", "disclaim", "rsc",
                        "expandclaim", "resizeclaim", "mergeclaim", "ignoreclaims", "ic", "adminclaims", "ac",
                        "aclaims", "basicclaims", "bc", "adminclaimslist", "adjustbonusclaimblocks", "acb",
                        "setaccruedclaimblocks", "scb", "deleteclaim", "makeadmin", "makebasic",
                        "transferclaim", "giveclaim", "sc", "subdivideclaim", "subdivideclaims", "3dsc",
                        "3dsubdivideclaim", "3dsubdivideclaims", "sc3d", "subdivide3d", "3dsubdivide",
                        "shapedclaim", "shapedclaims", "shapedsubdivideclaims", "shapedsubdivideclaim", "ssc",
                        "shapedsubdivide", "3dssc", "3dshapedsubdivideclaims", "3dshapedsubdivideclaim",
                        "shapedsubdivide3d", "3dac", "3dadminclaims", "adminclaim3d", "adminclaims3d", "3dadminclaim",
                        "3dbasicclaims", "3dclaims", "3dc", "basicclaims3d",
                        "scrollresize", "sr", "src", "scrollresizeclaim"})
                {
                    // These aliases are dispatched only on old hosts. BetaSmoke uses them in game.
                    if (merged && ("create".equals(alias) || "shapedsubdivide3d".equals(alias)
                            || "3dshapedsubdivideclaim".equals(alias))) continue;
                    PluginCommand mapped = getServer().getPluginCommand(alias);
                    if (mapped == null || mapped.getPlugin() != claims)
                        throw new AssertionError("Missing GP3D command /" + alias);
                }
                break;
            case "denykit":
                trustDeny = player.addAttachment(this, "griefprevention.claimkit", false);
                break;
            case "fillkit":
                player.removeAttachment(trustDeny);
                trustDeny = null;
                for (int slot = 1; slot < 36; slot++) player.getInventory().setItem(slot, new ItemStack(1, 64));
                break;
            case "freekit":
                if (((CraftPlayer) player).getHandle().inventory.items[0] != null) throw new AssertionError("Partial kit");
                player.getInventory().clear();
                break;
            case "kit":
                net.minecraft.server.ItemStack[] slots = ((CraftPlayer) player).getHandle().inventory.items;
                if (slots[0] == null || slots[0].id != 284 || slots[0].count != 1
                        || slots[1] == null || slots[1].id != 280 || slots[1].count != 1 || slots[2] != null)
                    throw new AssertionError("Expected one golden shovel and one stick");
                break;
            case "toolpad":
                // Leave the real claim kit in slots 0 and 1. Only the client changes the held slot.
                for (int x = 77; x <= 85; x++)
                {
                    for (int z = 96; z <= 104; z++)
                    {
                        world.getBlockAt(x, 99, z).setTypeId(2);
                        for (int y = 100; y <= 103; y++) world.getBlockAt(x, y, z).setTypeId(0);
                    }
                }
                if (!player.teleport(new Location(world, 81.5, 100, 100.5)))
                    throw new AssertionError("Unable to reach the shovel test area");
                break;
            case "height":
                world.getBlockAt(83, 102, 102).setTypeId(1);
                break;
            case "mainheight":
                world.getBlockAt(83, 103, 102).setTypeId(1);
                break;
            case "ceiling":
                player.getInventory().setItem(3, new ItemStack(22, 7));
                player.getInventory().setItem(8, new ItemStack(1, 1));
                player.teleport(new Location(world, 80.5, 100, 100.5, 0, -90));
                break;
            case "scrollitems":
                net.minecraft.server.InventoryPlayer inventory = ((CraftPlayer) player).getHandle().inventory;
                int tools = 0, stone = 0, lapis = 0;
                for (net.minecraft.server.ItemStack stack : inventory.items)
                {
                    if (stack == null) continue;
                    if (stack.id == 284) tools += stack.count;
                    if (stack.id == 1) stone += stack.count;
                    if (stack.id == 22) lapis += stack.count;
                }
                if (inventory.j() != null) throw new AssertionError("Unexpected cursor item");
                player.sendMessage("tools=" + tools + " stone=" + stone + " lapis=" + lapis
                        + " dropped=" + droppedItems(world, 22) + " lostTools=" + droppedItems(world, 284));
                return true;
            case "unplaced":
                if (world.getBlockAt(82, 100, 99).getTypeId() != 0 || player.getItemInHand().getTypeId() != 1
                        || player.getItemInHand().getAmount() != 1) throw new AssertionError("Scroll apply placed stone");
                break;
            case "denyvolume":
                trustDeny = player.addAttachment(this, "griefprevention.3dsubdivideclaims", false);
                break;
            case "denymain":
                trustDeny = player.addAttachment(this, "griefprevention.3dclaims", false);
                if (player.hasPermission("griefprevention.3dclaims")) throw new AssertionError("Deny ineffective");
                break;
            case "denyscroll":
                trustDeny = player.addAttachment(this, "griefprevention.scrollresize", false);
                if (player.hasPermission("griefprevention.scrollresize")) throw new AssertionError("Deny ineffective");
                break;
            case "allowscroll":
            case "allowvolume":
            case "allowct":
                player.removeAttachment(trustDeny);
                trustDeny = null;
                break;
            case "held":
                if (player.getInventory().getHeldItemSlot() != Integer.parseInt(args[1])
                        || player.getItemInHand() == null || player.getItemInHand().getTypeId() != Integer.parseInt(args[2]))
                    throw new AssertionError("Unexpected held slot or item");
                break;
            case "cleartools":
                player.getInventory().clear();
                break;
            case "blockmenus":
                blockMenus = Boolean.parseBoolean(args[1]);
                break;
            case "grantignore":
                staffGrant = player.addAttachment(this, "griefprevention.ignoreclaims", true);
                break;
            case "clearignore":
                player.removeAttachment(staffGrant);
                staffGrant = null;
                break;
            case "staffclick":
                // The owner triggers this while the guest's actual protocol window is open.
                // Use the play handler directly so no scheduler tick can split the two steps.
                Player viewer = getServer().getPlayer("GuestTest");
                EntityPlayer handle = ((CraftPlayer) viewer).getHandle();
                if (handle.activeContainer == handle.defaultContainer || handle.activeContainer.windowId != Integer.parseInt(args[1]))
                    throw new AssertionError("Expected the open guest window");
                Packet102WindowClick click = new Packet102WindowClick();
                click.a = handle.activeContainer.windowId;
                click.b = args.length > 3 ? Integer.parseInt(args[3]) : 0;
                click.d = 1001;
                IInventory source = handle.activeContainer.b(0).inventory;
                int count = diamonds(source.getItem(click.b));
                if (count == 0) throw new AssertionError("Missing initial stack");
                click.e = new net.minecraft.server.ItemStack(264, count, 0);
                click.f = true;
                clickAfterChange(viewer, handle, click, source, args[2]);
                player.sendMessage("staffclick=" + diamonds(source)
                        + " player=" + diamonds(handle.inventory) + " cursor=" + diamonds(handle.inventory.j())
                        + " closed=" + (handle.activeContainer == handle.defaultContainer)
                        + ("viewer".equals(args[2]) && source instanceof net.minecraft.server.Entity
                        ? " early=" + (closedBeforeTeleport ? 1 : 0) + " drop=" + droppedDiamonds(world) : ""));
                return true;
            case "denystaff":
                staffDeny = player.addAttachment(this, "griefprevention.deleteclaims", false);
                staffDeny.setPermission("griefprevention.adjustclaimblocks", false);
                break;
            case "allowstaff":
                player.removeAttachment(staffDeny);
                staffDeny = null;
                break;
            case "denyct":
                trustDeny = player.addAttachment(this, "griefprevention.containertrust", false);
                if (player.hasPermission("griefprevention.containertrust")) throw new AssertionError("Deny ineffective");
                break;
            case "distant":
                for (int x = 106; x <= 136; x++)
                    for (int z = 97; z <= 103; z++)
                    {
                        world.getBlockAt(x, 99, z).setTypeId(1);
                        for (int y = 100; y <= 103; y++) world.getBlockAt(x, y, z).setTypeId(0);
                    }
                world.getBlockAt(131, 101, 100).setTypeId(1);
                player.teleport(new Location(world, 132.5, 100, 100.5));
                break;
            case "look":
                // Face east from inside the original claim, then from the gap between claims.
                player.teleport(new Location(world, Double.parseDouble(args[1]), 100, 100.5, -90, 0));
                break;
            case "obstruct":
                world.getBlockAt(118, 101, 100).setTypeId(1);
                break;
            case "sky":
                player.teleport(new Location(world, 100.5, 100, 100.5, 0, -90));
                break;
            case "terrain":
                terrain(world, true);
                getServer().getScheduler().scheduleSyncDelayedTask(this, () -> player.sendMessage("ready=terrain"), 5);
                return true;
            case "preview":
                previewBarrier(player, true);
                return true;
            case "barrier":
                previewBarrier(player, false);
                return true;
            case "expiry":
                getServer().getScheduler().scheduleSyncDelayedTask(this, () -> previewBarrier(player, true), 175);
                getServer().getScheduler().scheduleSyncDelayedTask(this, () -> previewBarrier(player, true), 205);
                return true;
            case "prepare":
                for (int x = 95; x <= 105; x++)
                {
                    for (int z = 95; z <= 105; z++)
                    {
                        world.getBlockAt(x, 99, z).setTypeId(1);
                        for (int y = 100; y <= 103; y++) world.getBlockAt(x, y, z).setTypeId(0);
                    }
                }
                world.getBlockAt(102, 100, 100).setTypeId(54);
                world.getBlockAt(105, 100, 101).setTypeId(1);
                player.teleport(new Location(world, 100.5, 100, 100.5));
                break;
            case "hold":
                int item = Integer.parseInt(args[1]);
                player.setItemInHand(item == 0 ? null : new ItemStack(item, 1));
                break;
            case "block":
                player.sendMessage("block=" + world.getBlockTypeIdAt(100, 100, 102));
                return true;
            case "cart":
                route = args.length == 1 ? Route.STRAIGHT : Route.valueOf(args[1].toUpperCase(java.util.Locale.ROOT));
                prepareCart(player);
                return true;
            case "roll":
                cart.setVelocity(new Vector("west".equals(args[1]) ? -0.35 : 0.35, 0, 0));
                return true;
            case "launch":
                if (!route.name().equalsIgnoreCase(args[1])) throw new AssertionError("Wrong cart route");
                railTrusted = Boolean.parseBoolean(args[2]);
                launch(world);
                return true;
            case "clearcart":
                cart.getInventory().clear();
                cart.remove();
                cart = null;
                if (junction())
                {
                    world.getBlockAt(104, 100, 104).setTypeId(0);
                    world.getBlockAt(102, 100, 104).setTypeId(0);
                    for (int z = 103; z <= 105; z++) world.getBlockAt(103, 100, z).setTypeId(0);
                }
                else
                {
                    world.getBlockAt(104, 101, 103).setTypeId(0);
                    world.getBlockAt(104, 100, 103).setTypeId(0);
                    // Breaking the uphill support first drops the powered rail. In Beta even
                    // a loose item can physically stop the next cart before it reaches the edge.
                    world.getBlockAt(103, 100, 102).setTypeId(0);
                    for (int x = 101; x <= 105; x++)
                        for (int y = 101; y >= 100; y--) world.getBlockAt(x, y, 102).setTypeId(0);
                    if (droppedItems(world, 27) != 0) throw new AssertionError("Dropped powered rail after " + route);
                }
                break;
            case "emptyblock":
                inventory(world, 102, 100).setItem(0, null);
                break;
            case "seedblock":
                player.getInventory().clear();
                // Replacing a container normally spills its contents into the next test.
                inventory(world, 102, 100).setItem(0, null);
                world.getBlockAt(102, 100, 100).setTypeId(Integer.parseInt(args[1]));
                inventory(world, 102, 100).setItem(0, new net.minecraft.server.ItemStack(264, 3, 0));
                break;
            case "seedwindow":
                // Keep both halves of the chest within the shortest host's inventory reach.
                player.teleport(new Location(world, 103.5, 100, 99.5));
                player.getInventory().clear();
                inventory(world, 103, 98).setItem(0, new net.minecraft.server.ItemStack(264, 3, 0));
                inventory(world, 104, 98).setItem(0, new net.minecraft.server.ItemStack(264, 5, 0));
                break;
            case "fillwindow":
                Player guest = getServer().getPlayer("GuestTest");
                for (int slot = 0; slot < 36; slot++)
                    guest.getInventory().setItem(slot, new ItemStack(264, slot == 35 ? Integer.parseInt(args[1]) : 64));
                guest.updateInventory();
                break;
            case "collect":
                // Wait past the 40-tick pickup delay. Some hosts check pickup only on movement.
                getServer().getScheduler().scheduleSyncDelayedTask(this, () -> {
                    for (Entity entity : world.getEntities())
                    {
                        if (entity instanceof Item && ((Item) entity).getItemStack().getTypeId() == 264)
                        {
                            IInventory collector = ((CraftPlayer) player).getHandle().inventory;
                            int before = diamonds(collector);
                            // Collect the observed cursor drop away from the cart. Teleporting the
                            // collector onto its rail could push it across the claim boundary.
                            if (args.length > 1 && !entity.teleport(new Location(world, 100.5, 100, 97.5)))
                                throw new AssertionError("Could not isolate cursor drop");
                            player.teleport(entity.getLocation());
                            if (args.length == 1) player.sendMessage("ready=collect");
                            else getServer().getScheduler().scheduleSyncDelayedTask(this, () ->
                                    player.sendMessage("collected=" + (diamonds(collector) - before)
                                            + " dropped=" + droppedDiamonds(world)), 10);
                            return;
                        }
                    }
                    throw new AssertionError("Missing overflow stack");
                }, 50);
                return true;
            case "window":
            case "overflow":
            case "cartstate":
                net.minecraft.server.InventoryPlayer carried = ((CraftPlayer) getServer().getPlayer("GuestTest")).getHandle().inventory;
                if ("cartstate".equals(args[0]))
                {
                    IInventory contents = (IInventory) ((CraftEntity) cart).getHandle();
                    Location at = cart.getLocation();
                    // Keep the reply short enough for hosts that wrap Beta chat.
                    String position = route == Route.STRAIGHT ? " x=" + at.getBlockX()
                            : " at=" + at.getBlockX() + "," + at.getBlockY() + "," + at.getBlockZ() + " drop=" + droppedDiamonds(world);
                    player.sendMessage("diamonds=" + diamonds(contents) + " player=" + diamonds(carried)
                            + " cursor=" + diamonds(carried.j()) + position);
                    return true;
                }
                String stored = args.length == 2 ? String.valueOf(diamonds(inventory(world, 102, 100)))
                        : diamonds(inventory(world, 103, 98)) + "," + diamonds(inventory(world, 104, 98));
                String extra = "overflow".equals(args[0]) ? " dropped=" + droppedDiamonds(world)
                        + " owner=" + diamonds(((CraftPlayer) getServer().getPlayer("LandOwner")).getHandle().inventory) : "";
                player.sendMessage("diamonds=" + stored + " player=" + diamonds(carried) + " cursor=" + diamonds(carried.j()) + extra);
                return true;
            case "edgechest":
                ItemStack held = player.getItemInHand();
                player.sendMessage("edgechest=" + world.getBlockTypeIdAt(103, 100, 98)
                        + "," + world.getBlockTypeIdAt(104, 100, 98)
                        + " held=" + (held == null || held.getAmount() == 0 ? "empty" : held.getTypeId() + "x" + held.getAmount()));
                return true;
            case "fire":
                player.sendMessage("fire=" + world.getBlockTypeIdAt(104, 100, 101));
                return true;
            case "wildfire":
                unattendedFire(player, world);
                return true;
            case "weather":
                new BetaFixtureWeather(this, player).run();
                return true;
            case "build":
                Block block = world.getBlockAt(Integer.parseInt(args[1]), Integer.parseInt(args[2]), Integer.parseInt(args[3]));
                player.sendMessage("allowed=" + !cancelled(new BlockBreakEvent(block, player)));
                return true;
            case "physics":
                runPhysics(player, world);
                return true;
            case "events":
                testEvents(world);
                break;
            case "spread":
                testFire(world);
                break;
            case "arena":
                prepareCombat(player, Integer.parseInt(args[1]));
                return true;
            case "melee":
                checkMelee(player);
                break;
            case "arrow":
                getServer().getScheduler().scheduleSyncDelayedTask(this, () -> {
                    checkDamage(arrowCancelled, "arrow");
                    player.sendMessage("ready=arrow");
                }, 8);
                return true;
            case "dispense":
                testDispensers(player, world);
                return true;
            case "items":
                prepareItems(player, world, Integer.parseInt(args[1]));
                break;
            case "egg":
                reportEgg(player);
                return true;
            case "dispenseegg":
                dispenseEgg(player, Integer.parseInt(args[1]));
                return true;
            case "bucket":
                int type = world.getBlockTypeIdAt(targetX, 120, 100);
                player.sendMessage("bucket=" + player.getItemInHand().getTypeId() + " block=" + (type == 8 ? 9 : type));
                return true;
            case "water":
                world.getBlockAt(targetX, 120, 100).setTypeIdAndData(9, (byte) 0, false);
                break;
            case "return":
                if (boat != null) boat.remove();
                player.teleport(new Location(world, 100.5, 100, 100.5));
                break;
            case "nether":
                prepareNether(player, Integer.parseInt(args[1]));
                return true; // Client waits for the native position packet.
            case "landed":
                verifyNetherArrival(player, Integer.parseInt(args[1]));
                break;
            case "back":
                if (player.getWorld().getEnvironment() != World.Environment.NETHER
                        || returnFromNether == null || !player.teleport(returnFromNether))
                    throw new AssertionError("Guest did not return from the Nether");
                returnFromNether = null;
                break;
            case "sync":
                break;
            default: throw new AssertionError("Unknown fixture request");
        }
        player.sendMessage("ready=" + args[0]);
        return true;
    }

    private static void seedHatch(CraftEntity egg)
    {
        try
        {
            Field random = net.minecraft.server.Entity.class.getDeclaredField("random");
            random.setAccessible(true);
            // Poseidon V2 shares a generator across entities. Replace only this egg's reference.
            random.set(egg.getHandle(), new Random(4096L)); // nextInt(8) == 0, nextInt(32) != 0
        }
        catch (ReflectiveOperationException ex)
        {
            throw new AssertionError("Cannot seed the host's dispenser egg", ex);
        }
    }

    private void resetEgg()
    {
        eggSpawns = blockedSpawns = 0;
        chick = null;
        hatched = null;
    }

    private void reportEgg(Player player)
    {
        getServer().getScheduler().scheduleSyncDelayedTask(this, () -> {
            boolean present = chick != null && player.getWorld().getEntities().contains(chick);
            player.sendMessage("hatch=" + hatched + " spawns=" + eggSpawns + " denied=" + blockedSpawns
                    + " present=" + present);
        }, 10);
    }

    private void dispenseEgg(Player player, int x)
    {
        resetEgg();
        World world = player.getWorld();
        // The server pauses projectile physics if any chunk within 32 blocks isn't loaded.
        for (int cx = (x - 34) >> 4; cx <= (x + 34) >> 4; cx++)
            for (int cz = 4; cz <= 8; cz++) world.getChunkAt(cx, cz);
        for (int y = 119; y <= 122; y++)
            for (int z = 100; z <= 104; z++) world.getBlockAt(x - 2, y, z).setTypeId(1);
        Dispenser source = loadDispenser(world, x + 2, 120, 102, 344);
        source.dispense();
        if (source.getInventory().contains(344)) throw new AssertionError("egg blocked at source");
        reportEgg(player);
    }

    private void prepareItems(Player player, World world, int x)
    {
        resetEgg();
        targetX = x;
        for (int i = x - 3; i <= x + 3; i++)
        {
            world.getBlockAt(i, 118, 100).setTypeId(1);
            for (int y = 119; y <= 122; y++) world.getBlockAt(i, y, 100).setTypeId(i == x - 1 ? 1 : 0);
        }
        // The egg hatches at its last pre-impact position, roughly 1.5 blocks per tick.
        // Start slightly off center so that position doesn't straddle an integer boundary.
        player.teleport(new Location(world, x + 2.2, 119, 100.5, 90, 0));
    }

    private static Dispenser loadDispenser(World world, int x, int y, int z, int item)
    {
        Block block = world.getBlockAt(x, y, z);
        block.setTypeId(23);
        // The host's placement routine picks its own facing based on neighboring blocks.
        block.setData((byte) 4, false);
        Dispenser dispenser = (Dispenser) block.getState();
        dispenser.getInventory().setItem(0, new ItemStack(item, 1));
        return dispenser;
    }

    private void testDispensers(Player guest, World world)
    {
        resetPlayers(guest);
        guest.teleport(new Location(world, targetX + 3.5, 110, 99.5));
        dispenseCancelled = null;
        Dispenser edge = loadDispenser(world, targetX + 1, 110, 99, 262);
        edge.dispense();
        boolean denied = targetX == 104;
        if (dispenseCancelled == null || dispenseCancelled != denied || edge.getInventory().contains(262) != denied)
            throw new AssertionError("dispenser cancelled=" + dispenseCancelled + " at " + targetX);

        // The second dispenser fires from two blocks back. Its muzzle is in wilderness.
        shooterlessCancelled = null;
        Dispenser ranged = loadDispenser(world, targetX + 2, 110, 102, 262);
        ranged.dispense();
        if (ranged.getInventory().contains(262)) throw new AssertionError("ranged shot blocked at source");
        getServer().getScheduler().scheduleSyncDelayedTask(this, () -> {
            checkDamage(shooterlessCancelled, "dispenser");
            guest.sendMessage("ready=dispense");
        }, 8);
    }

    // Compare a cross-boundary action with an otherwise identical action in wilderness.
    private void runPhysics(Player player, World world)
    {
        // Startup world generation can delay liquid ticks. Wait for both sources of each liquid.
        Set<Location> pending = new HashSet<>();
        getServer().getPluginManager().registerEvent(Event.Type.BLOCK_FROMTO, new org.bukkit.event.Listener() {},
                (listener, event) -> {
                    BlockFromToEvent flow = (BlockFromToEvent) event;
                    Block b = flow.getBlock();
                    if (flow.getToBlock().getX() != b.getX() - 1) return;
                    if (pending.remove(b.getLocation()) && pending.isEmpty())
                        getServer().getScheduler().scheduleSyncDelayedTask(this, () -> checkPhysics(player, world), 6);
                }, Event.Priority.Monitor, this);
        // Beta will not schedule a fluid tick unless the entire 8-block neighborhood is loaded.
        for (int cx = 5; cx <= 7; cx++)
            for (int cz = 5; cz <= 7; cz++) world.getChunkAt(cx, cz);
        for (int x : new int[]{105, 111})
        {
            world.getBlockAt(x - 1, 100, 96).setTypeId(35);
            boolean exploded = world.createExplosion(x + 0.1, 100.5, 96.5, 2.0f);
            if (exploded != (x == 111) || (world.getBlockTypeIdAt(x - 1, 100, 96) == 35) != (x == 105))
                throw new AssertionError("explosion at " + x);

            world.getBlockAt(x + 1, 99, 100).setTypeId(1);
            world.getBlockAt(x, 100, 100).setTypeIdAndData(29, (byte) 4, false);
            world.getBlockAt(x - 1, 100, 100).setTypeId(1);
            world.getBlockAt(x + 1, 100, 100).setTypeId(76);

            // Only the head space is in wilderness. The sticky piston may extend, but must
            // not steal the stone two blocks away when power is subsequently removed.
            world.getBlockAt(x + 2, 104, 100).setTypeId(1);
            world.getBlockAt(x + 1, 105, 100).setTypeIdAndData(29, (byte) 4, false);
            world.getBlockAt(x - 1, 105, 100).setTypeId(1);
            world.getBlockAt(x + 2, 105, 100).setTypeId(76);

            for (int z : new int[]{98, 103})
            {
                world.getBlockAt(x - 1, 99, z).setTypeId(1);
                world.getBlockAt(x - 1, 100, z).setTypeId(0);
                world.getBlockAt(x, 99, z).setTypeId(1);
                world.getBlockAt(x, 100, z - 1).setTypeId(1);
                world.getBlockAt(x, 100, z + 1).setTypeId(1);
                world.getBlockAt(x + 1, 100, z).setTypeId(1);
                Block source = world.getBlockAt(x, 100, z);
                pending.add(source.getLocation());
                source.setTypeId(z == 98 ? 11 : 9);
                world.getBlockAt(x, 101, z).setTypeId(1);
            }
        }
    }

    private void checkPhysics(Player player, World world)
    {
        Map<Integer, Boolean> retracts = new HashMap<>();
        getServer().getPluginManager().registerEvent(Event.Type.BLOCK_PISTON_RETRACT, this, (listener, raw) -> {
            BlockPistonRetractEvent event = (BlockPistonRetractEvent) raw;
            if (event.getBlock().getY() == 105) retracts.put(event.getBlock().getX(), event.isCancelled());
        }, Event.Priority.Monitor, this);
        for (int x : new int[]{105, 111})
        {
            int piston = world.getBlockTypeIdAt(x - 2, 100, 100);
            int water = world.getBlockTypeIdAt(x - 1, 100, 103);
            int lava = world.getBlockTypeIdAt(x - 1, 100, 98);
            if (x == 105 ? piston != 0 || water != 0 || lava != 0
                    : piston != 1 || (water != 8 && water != 9) || (lava != 10 && lava != 11))
                throw new AssertionError("physics at " + x + ": piston=" + piston + " water=" + water + " lava=" + lava);
            if (world.getBlockTypeIdAt(x, 105, 100) != 34) throw new AssertionError("sticky head at " + x);
            world.getBlockAt(x + 2, 105, 100).setTypeId(0);
        }
        getServer().getScheduler().scheduleSyncDelayedTask(this, () -> {
            for (int x : new int[]{105, 111})
            {
                int head = world.getBlockTypeIdAt(x, 105, 100);
                int stone = world.getBlockTypeIdAt(x - 1, 105, 100);
                if (!Boolean.valueOf(x == 105).equals(retracts.get(x + 1))
                        || (x == 105 ? head != 34 || stone != 1 : head != 1 || stone != 0))
                    throw new AssertionError("sticky at " + x + " head=" + head + " stone=" + stone + " " + retracts);
            }
            player.sendMessage("ready=physics");
        }, 8);
    }

    private boolean cancelled(Event event)
    {
        getServer().getPluginManager().callEvent(event);
        return ((Cancellable) event).isCancelled();
    }

    private void testEvents(World world)
    {
        Block inside = world.getBlockAt(104, 100, 100);
        Block outside = world.getBlockAt(105, 100, 100);
        outside.setTypeIdAndData(29, (byte) 4, false); // sticky piston facing -X
        check(new BlockPistonExtendEvent(outside, 1));
        check(new BlockPistonRetractEvent(outside));
        check(new BlockFromToEvent(outside, outside.getFace(inside)));
        check(new BlockBurnEvent(inside));
        check(new BlockIgniteEvent(inside, BlockIgniteEvent.IgniteCause.SPREAD, null));
        ExplosionPrimeEvent prime = new ExplosionPrimeEvent(getServer().getPlayer("GuestTest"), 1, true);
        if (cancelled(prime) || prime.getFire()) throw new AssertionError("incendiary blast in claim");
        check(new EntityExplodeEvent(null, outside.getLocation(), Arrays.asList(outside, inside)));
        if (cancelled(new BlockBurnEvent(outside))) throw new AssertionError("wilderness fire blocked");
    }

    // Exercise the server's real fire tick with controlled random choices instead of waiting
    // for an eventual spread. No server internals are used by the distributable plugin.
    private void testFire(World world)
    {
        world.setStorm(false);
        Random spread = new Random() {
            @Override public int nextInt(int bound) { return 0; }
        };
        for (int x : new int[]{104, 114})
        {
            for (int z : new int[]{98, 102})
            {
                // A source one block beyond the boundary burns adjacent wool. A second source
                // spreads into the air gap before a wool block one block deeper.
                world.getBlockAt(x, 115, z).setTypeId(0);
                world.getBlockAt(x, 114, z).setTypeId(1);
                world.getBlockAt(x + 1, 114, z).setTypeId(87);
                world.getBlockAt(z == 98 ? x : x - 1, 115, z).setTypeId(35);
                world.getBlockAt(x + 1, 115, z).setTypeId(51);
                net.minecraft.server.Block.FIRE.a(((CraftWorld) world).getHandle(), x + 1, 115, z, spread);
                int id = world.getBlockTypeIdAt(x, 115, z);
                if (id != (x == 104 ? (z == 98 ? 35 : 0) : 51))
                    throw new AssertionError("fire at " + x + "," + z + " became " + id);
            }
        }
    }

    private Runnable restoreFireOdds;

    private static int[] fireOdds(String name)
    {
        try
        {
            Field table = net.minecraft.server.BlockFire.class.getDeclaredField(name);
            table.setAccessible(true);
            return (int[]) table.get(net.minecraft.server.Block.FIRE);
        }
        catch (ReflectiveOperationException failure)
        {
            throw new AssertionError("Missing fire table " + name, failure);
        }
    }

    private void unattendedFire(Player player, World world)
    {
        // The host must schedule and execute the fire ticks itself. In the disposable
        // server, force only bookshelf ignition and burn rolls, leaving world RNG alone.
        if (restoreFireOdds != null) throw new AssertionError("Fire test already active");
        int[] spread = fireOdds("a"), burn = fireOdds("b");
        int oldSpread = spread[47], oldBurn = burn[47];
        Set<String> events = new HashSet<>();
        getServer().getPluginManager().registerEvent(Event.Type.BLOCK_BURN, this, (listener, raw) -> {
            BlockBurnEvent event = (BlockBurnEvent) raw;
            Block b = event.getBlock();
            if (restoreFireOdds != null && b.getY() == 78 && b.getZ() == 97 && b.getTypeId() == 47)
                events.add("burn" + b.getX() + "=" + event.isCancelled());
        }, Event.Priority.Monitor, this);
        getServer().getPluginManager().registerEvent(Event.Type.BLOCK_IGNITE, this, (listener, raw) -> {
            BlockIgniteEvent event = (BlockIgniteEvent) raw;
            Block b = event.getBlock();
            if (restoreFireOdds != null && b.getY() == 78 && b.getZ() == 103 && event.getPlayer() == null
                    && event.getCause() == BlockIgniteEvent.IgniteCause.SPREAD)
                events.add("ignite" + b.getX() + "=" + event.isCancelled());
        }, Event.Priority.Monitor, this);
        getServer().getPluginManager().registerEvent(Event.Type.BLOCK_SPREAD, this, (listener, raw) -> {
            BlockSpreadEvent event = (BlockSpreadEvent) raw;
            Block b = event.getBlock();
            if (restoreFireOdds != null && b.getY() == 78 && b.getZ() == 103 && event.getNewState().getTypeId() == 51
                    && event.getSource().getX() == b.getX() + 1)
                events.add("spread" + b.getX() + "=" + event.isCancelled());
        }, Event.Priority.Monitor, this);

        world.setStorm(false);
        restoreFireOdds = () -> {
            spread[47] = oldSpread;
            burn[47] = oldBurn;
        };
        // Same-level fire rolls nextInt(100) <= (encouragement + 40) / (age + 30).
        // Against a directly adjacent block it rolls nextInt(300) < burn chance.
        spread[47] = 5000;
        burn[47] = 300;
        for (int x : new int[]{104, 114})
            for (int z : new int[]{97, 103})
            {
                // Seal each lane in stone. The source is always in wilderness.
                for (int i = x - 2; i <= x + 2; i++)
                    for (int j = 77; j <= 79; j++)
                        for (int k = z - 1; k <= z + 1; k++)
                            world.getBlockAt(i, j, k).setTypeIdAndData(1, (byte) 0, false);
                world.getBlockAt(x, 77, z).setTypeId(87);
                world.getBlockAt(x + 1, 77, z).setTypeId(87);
                world.getBlockAt(x, 78, z).setTypeId(0);
                world.getBlockAt(z == 97 ? x : x - 1, 78, z).setTypeId(47);
                world.getBlockAt(x + 1, 78, z).setTypeId(51);
            }
        getServer().getScheduler().scheduleSyncDelayedTask(this, () -> {
            restoreFireOdds.run();
            restoreFireOdds = null;
            int consumed = world.getBlockTypeIdAt(114, 78, 97);
            if (!events.equals(new HashSet<>(Arrays.asList("burn104=true", "burn114=false", "ignite104=true",
                    "ignite114=false", "spread114=false"))) || world.getBlockTypeIdAt(104, 78, 97) != 47
                    || world.getBlockTypeIdAt(104, 78, 103) != 0 || (consumed != 0 && consumed != 51)
                    || world.getBlockTypeIdAt(114, 78, 103) != 51)
                throw new AssertionError("Unattended fire outcome: " + events + ", burn control=" + consumed);
            getServer().getLogger().info("[GP3DTestFixture] Unattended fire " + events);
            player.sendMessage("wildfire=protected shelf/air, wilderness consumed/fire");
        }, 45);
    }

    private void prepareCombat(Player guest, int x)
    {
        if (boat != null) boat.remove();
        World world = guest.getWorld();
        world.setPVP(true);
        for (int i = x - 1; i <= x + 4; i++)
            for (int z = 99; z <= 103; z++) world.getBlockAt(i, 109, z).setTypeId(1);
        targetX = x;
        resetPlayers(guest);
        guest.setItemInHand(new ItemStack(276, 1)); // diamond sword breaks a boat in one hit
        boat = world.spawn(new Location(world, x + 0.5, 110, 100.5), Boat.class);
        boatCancelled = meleeCancelled = arrowCancelled = null;
        // The first 60 ticks after login suppress damage on these servers.
        getServer().getScheduler().scheduleSyncDelayedTask(this, () -> guest.sendMessage("targets="
                + boat.getEntityId() + " " + getServer().getPlayer("LandOwner").getEntityId()), x == 104 ? 65 : 1);
    }

    private void resetPlayers(Player guest)
    {
        Player owner = getServer().getPlayer("LandOwner");
        owner.teleport(new Location(guest.getWorld(), targetX + 0.5, 110, 102.5));
        owner.setHealth(20);
        owner.setNoDamageTicks(0);
        guest.teleport(new Location(guest.getWorld(), targetX + 3.5, 110, 102.5, 90, 0));
    }

    private void checkMelee(Player guest)
    {
        boolean protectedTarget = targetX == 104;
        if (boatCancelled == null || boatCancelled != protectedTarget || boat.isDead() == protectedTarget)
            throw new AssertionError("boat cancelled=" + boatCancelled + " dead=" + boat.isDead());
        checkDamage(meleeCancelled, "sword");
        resetPlayers(guest);
        guest.getInventory().setItem(9, new ItemStack(262, 1));
        guest.setItemInHand(new ItemStack(261, 1));
    }

    private void checkDamage(Boolean cancelled, String weapon)
    {
        int health = getServer().getPlayer("LandOwner").getHealth();
        boolean protectedTarget = targetX == 104;
        if (cancelled == null || cancelled != protectedTarget || (health == 20) != protectedTarget)
            throw new AssertionError(weapon + " cancelled=" + cancelled + " health=" + health);
    }

    private void clickAfterChange(Player viewer, EntityPlayer handle, Packet102WindowClick click,
                                  IInventory source, String change)
    {
        Entity moving = cart;
        Location target;
        World origin = viewer.getWorld();
        switch (change)
        {
            case "viewer":
            case "cancel":
            case "local":
                moving = viewer;
                Location at = viewer.getLocation();
                target = "local".equals(change) ? new Location(origin, 103.5, 100, 100.5)
                        : new Location(nether(), at.getX(), at.getY(), at.getZ());
                break;
            case "warp": target = new Location(origin, 103.5, 100.1, 102.5); break;
            case "near": target = new Location(origin, 105.5, 100.1, 102.5); break;
            case "far": target = new Location(origin, 116.5, 100.1, 102.5); break;
            case "nether": target = new Location(nether(), 104.5, 100.1, 102.5); break;
            case "remove":
                if (source != ((CraftEntity) cart).getHandle()) throw new AssertionError("Expected an open cart");
                cart.remove();
                if (!cart.isDead()) throw new AssertionError("Cart still live");
                handle.netServerHandler.a(click);
                return;
            default:
                if (!"allow".equals(change))
                {
                    String node = "griefprevention." + change;
                    if (!viewer.hasPermission(node)) throw new AssertionError("Missing starting permission");
                    staffDeny = viewer.addAttachment(this, node, false);
                    if (viewer.hasPermission(node)) throw new AssertionError("Permission still granted");
                }
                handle.netServerHandler.a(click);
                return;
        }
        if (moving == cart && (source != ((CraftEntity) cart).getHandle() || cart.getLocation().getBlockX() != 104))
            throw new AssertionError("Expected the open cart in wilderness");
        Location restore = moving.getLocation();
        cancelTeleport = "cancel".equals(change);
        try
        {
            boolean moved = moving.teleport(target);
            Location expected = cancelTeleport ? restore : target;
            if (moved == cancelTeleport || moving.getWorld() != expected.getWorld()
                    || moving.getLocation().getBlockX() != expected.getBlockX())
                throw new AssertionError("Unexpected teleport result for " + change);
            handle.netServerHandler.a(click);
        }
        finally
        {
            cancelTeleport = false;
            // CraftEntity changes worlds without updating the chunk's entity list.
            // Restore before the next physics tick. Keep the local warp for the rail test.
            if ("viewer".equals(change)) returnFromNether = restore;
            else if (!"warp".equals(change) && !"cancel".equals(change) && !moving.teleport(restore))
                throw new AssertionError("Did not return from " + change);
        }
    }

    private World nether()
    {
        for (World world : getServer().getWorlds())
            if (world.getEnvironment() == World.Environment.NETHER) return world;
        throw new AssertionError("Missing Nether");
    }

    private void prepareNether(Player player, int x)
    {
        World world = nether();
        if (x == 100 && getServer().getVersion().startsWith("26bd45c2"))
        {
            // Reproduce the original CraftBukkit chunk cache mismatch before either
            // player arrives. Prime the world lookup, unload safely and rebind the
            // Bukkit wrapper before the world lookup moves to a different chunk.
            Block before = world.getBlockAt(105, 90, 100);
            world.getBlockTypeIdAt(105, 90, 100);
            if (!world.unloadChunk(6, 6, true, true)) throw new AssertionError("Nether test chunk still in use");
            Block after = world.getBlockAt(105, 90, 100);
            if (after != before) throw new AssertionError("Expected preserved CraftBukkit block");
            after.getTypeId();
            world.getBlockTypeIdAt(88, 90, 100);
        }
        for (int i = x - 3; i <= x + 1; i++)
        {
            for (int z = 99; z <= 103; z++)
            {
                world.getBlockAt(i, 89, z).setTypeId(49);
                for (int y = 90; y <= 93; y++) world.getBlockAt(i, y, z).setTypeId(0);
            }
        }
        Location destination = new Location(world, x == 100 ? 100.5 : x - 2.5, 90, 100.5);
        if (!player.teleport(destination)) throw new AssertionError("Nether teleport failed");
    }

    private void verifyNetherArrival(Player player, int x)
    {
        World world = nether();
        Location here = player.getLocation();
        if (here.getWorld() != world || here.getBlockX() != (x == 100 ? x : x - 3)
                || here.getBlockY() != 90 || here.getBlockZ() != 100 || player.isDead())
            throw new AssertionError("Invalid Nether arrival for X=" + x + " at " + here);
        if (x == 100) return; // Claim owner
        bedExplosions = 0;
        world.getBlockAt(x, 90, 100).setTypeIdAndData(26, (byte) 0, false);
        world.getBlockAt(x, 90, 101).setTypeIdAndData(26, (byte) 8, false);
        if (world.getBlockTypeIdAt(x, 90, 100) != 26 || world.getBlockTypeIdAt(x, 90, 101) != 26)
            throw new AssertionError("Missing bed at X=" + x);
        if (x == 105)
        {
            int cached = world.getBlockAt(x, 90, 100).getTypeId();
            if (getServer().getVersion().startsWith("26bd45c2") && cached == 26)
                throw new AssertionError("Expected a stale bed wrapper on original CraftBukkit");
            getServer().getLogger().info("[GP3DTestFixture] Nether bed wrapper=" + cached + " world=26");
            // Only the western half belongs to the claim ending at X=102.
            world.getBlockAt(102, 90, 102).setTypeId(54);
            world.getBlockAt(103, 90, 102).setTypeId(54);
        }
    }

    private void check(Event event)
    {
        if (!cancelled(event)) throw new AssertionError("event was allowed: " + event.getClass().getName());
    }
}
