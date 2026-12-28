package com.griefprevention.tests;

import com.griefprevention.geometry.OrthogonalPoint2i;
import com.griefprevention.geometry.OrthogonalPolygon;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.DataStore;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import me.ryanhamshire.GriefPrevention.PistonMode;
import me.ryanhamshire.GriefPrevention.PlayerData;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.block.Hopper;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Cow;
import org.bukkit.entity.Item;
import org.bukkit.entity.Minecart;
import org.bukkit.entity.Player;
import org.bukkit.entity.minecart.HopperMinecart;
import org.bukkit.entity.minecart.StorageMinecart;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerAnimationType;
import org.bukkit.event.vehicle.VehicleMoveEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Arrays;

/** Test-only plugin, never part of a distributable. Commands assume a fresh disposable world. */
public final class LegacyProtectionProbe extends JavaPlugin implements Listener {
    private GriefPrevention gp;
    private Player owner;
    private Player guest;
    private org.bukkit.permissions.PermissionAttachment creationPermissions;
    private int blocksBeforeDenial;
    private World world;
    private boolean observeHoppers;
    private Inventory window;
    private Minecart storage;
    private HopperMinecart siegeCart;
    private PlayerData siegeAttacker;
    private boolean cancelledClick;
    private double previousHealth;

    // The full PaperSpigot jar exposes both the old int and the new double getter.
    private static double numericGetter(Object receiver, String method)
    {
        try
        {
            return ((Number) receiver.getClass().getMethod(method).invoke(receiver)).doubleValue();
        }
        catch (ReflectiveOperationException failure)
        {
            throw new AssertionError(failure);
        }
    }
    private boolean awaitingHit;
    private final java.util.Set<Integer> hopperEvents = new java.util.HashSet<>();
    private final java.util.Set<String> pickupEvents = new java.util.HashSet<>();

    @Override public void onEnable() {
        Bukkit.getPluginManager().registerEvents(this, this);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSwing(PlayerAnimationEvent event) {
        if (event.getPlayer() == owner && event.getAnimationType() == PlayerAnimationType.ARM_SWING) {
            getLogger().info("GP3D_ARM_SWING " + owner.getEntityId());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (!awaitingHit || event.getDamager() != owner || event.getEntity() != guest) return;
        awaitingHit = false;
        check(event.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK && numericGetter(event, "getDamage") > 0,
                "expected melee damage");
        getLogger().info("GP3D_MELEE cancelled=" + event.isCancelled());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWindowClick(InventoryClickEvent event) {
        if (window == null || (event.getWhoClicked() != guest && siegeCart == null)) return;
        check(event.isShiftClick(), "expected a shift click");
        if (siegeCart != null) {
            check(event.getWhoClicked() == owner
                    ? event.getInventory().getHolder() == siegeCart
                    : event.getWhoClicked() == guest && event.getInventory().getHolder() instanceof Chest,
                    "shift click during siege");
        } else if (storage == null) {
            check(event.getInventory().getSize() == 54, "shift click double chest");
        } else {
            check(event.getInventory().getHolder() == storage, "shift click storage cart");
        }
        cancelledClick = event.isCancelled();
        getLogger().info("GP3D_WINDOW_CLICK slot=" + event.getRawSlot() + " cancelled=" + cancelledClick);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onCartMove(VehicleMoveEvent event) {
        if (event.getVehicle() != storage || event.getFrom().getBlockX() == event.getTo().getBlockX()) return;
        storage.setVelocity(new Vector());
        getLogger().info("GP3D_STORAGE_CROSS " + event.getFrom().getBlockX() + " -> " + event.getTo().getBlockX());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPickup(InventoryPickupItemEvent event) {
        if (!observeHoppers) return;
        int x = event.getItem().getLocation().getBlockX();
        boolean cart = event.getInventory().getHolder() instanceof HopperMinecart;
        check(event.isCancelled() == (x == 3 || x == 21), "unexpected drop pickup at " + x);
        pickupEvents.add(x + ":" + cart);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onMove(InventoryMoveItemEvent event) {
        if (!observeHoppers) return;
        if (event.getDestination().getHolder() instanceof HopperMinecart) {
            HopperMinecart cart = (HopperMinecart) event.getDestination().getHolder();
            int x = cart.getLocation().getBlockX();
            getLogger().info("GP3D_CART_EVENT x=" + x + " y=" + cart.getLocation().getY()
                    + " cancelled=" + event.isCancelled());
            if (event.isCancelled() == (x == 21)) hopperEvents.add(x);
            return;
        }
        if (!(event.getSource().getHolder() instanceof Hopper)) return;
        Hopper source = (Hopper) event.getSource().getHolder();
        int x = source.getX();
        getLogger().info("GP3D_HOPPER_EVENT x=" + x + " cancelled=" + event.isCancelled());
        check(source.getY() == 24 && source.getZ() == 8 && event.getDestination().getHolder() instanceof Chest,
                "unexpected hopper transfer");
        Chest chest = (Chest) event.getDestination().getHolder();
        check(chest.getX() == x + 1 && chest.getY() == 24 && chest.getZ() == 8, "wrong hopper destination");
        check(event.isCancelled() == (x == 2) && hopperEvents.add(x), "unexpected hopper event at " + x);
    }

    private void hopperReadback() {
        for (int x : new int[]{2, 5, 15}) {
            Hopper hopper = (Hopper) world.getBlockAt(x, 24, 8).getState();
            Chest chest = (Chest) world.getBlockAt(x + 1, 24, 8).getState();
            ItemStack source = hopper.getInventory().getItem(0);
            ItemStack destination = chest.getBlockInventory().getItem(0);
            ItemStack stone = x == 2 ? source : destination;
            check((x == 2 ? destination : source) == null && stone != null
                    && stone.getType() == Material.STONE && stone.getAmount() == 1, "hopper contents at " + x);
        }
    }

    private static void check(boolean ok, String operation) {
        if (!ok) throw new AssertionError(operation);
    }

    private static <T extends Event & Cancellable> void expect(T event, boolean cancelled) {
        Bukkit.getPluginManager().callEvent(event);
        check(event.isCancelled() == cancelled, event.getEventName() + " expected cancelled=" + cancelled);
    }

    private Claim at(int x, int y, int z) {
        return gp.dataStore.getClaimAt(new Location(world, x, y, z), false, null);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof ConsoleCommandSender) || args.length != 1) return false;
        if ("ready".equals(args[0])) {
            // The hybrid logs Done before FML finishes installing its network handlers.
            Bukkit.getScheduler().scheduleSyncDelayedTask(this, () -> {
                check(GriefPrevention.instance.isEnabled(), "plugin enabled after startup");
                getLogger().info("GP3D_PROBE_OK ready");
            }, 20L);
            return true;
        }
        gp = GriefPrevention.instance;
        owner = Bukkit.getPlayerExact("ClaimOwner");
        guest = Bukkit.getPlayerExact("GuestTester");
        world = owner.getWorld();
        check(!owner.isOp() && (guest == null || !guest.isOp()), "non-operator players required");
        if (guest == null) check(siegeAttacker != null && siegeAttacker.siegeData == null, "unexpected logout");
        switch (args[0]) {
            case "swing":
                getLogger().info("GP3D_SWING_PLAYER " + owner.getEntityId());
                break;
            case "hoppers-on":
            case "hoppers-off":
                check(gp.config_claims_hoppersRequireBuildTrust == args[0].equals("hoppers-on"), "hopper configuration");
                break;
            case "setup":
                owner.teleport(new Location(world, 8.5, 4, 8.5, 0, 0));
                guest.teleport(new Location(world, 9.5, 4, 8.5));
                owner.setItemInHand(new ItemStack(Material.GOLD_SPADE));
                world.getBlockAt(8, 4, 9).setType(Material.CHEST);
                break;
            case "kit":
                check(owner.getInventory().contains(Material.GOLD_SPADE, 1), "legacy shovel in kit");
                check(owner.getInventory().contains(Material.STICK, 1), "stick in kit");
                owner.getInventory().clear();
                break;
            case "deny-create":
                check(at(8, 4, 8) == null, "unclaimed before creation");
                blocksBeforeDenial = gp.dataStore.getPlayerData(owner.getUniqueId()).getRemainingClaimBlocks();
                creationPermissions = owner.addAttachment(this);
                creationPermissions.setPermission("griefprevention.claims", true);
                creationPermissions.setPermission("griefprevention.createclaims", false);
                check(owner.hasPermission("griefprevention.claims") && !owner.hasPermission("griefprevention.createclaims"),
                        "negated creation node with root access");
                break;
            case "restore-create":
                check(at(8, 4, 8) == null, "denied commands left land unclaimed");
                check(gp.dataStore.getPlayerData(owner.getUniqueId()).getRemainingClaimBlocks() == blocksBeforeDenial,
                        "denied commands kept claim blocks");
                owner.removeAttachment(creationPermissions);
                creationPermissions = null;
                check(owner.hasPermission("griefprevention.createclaims"), "default creation permission restored");
                break;
            case "untrusted":
                check(at(8, 4, 8).getArea() == 121, "11 by 11 claim");
                interactions(true);
                mechanics();
                break;
            case "lava":
                new LegacyLavaProbe(this, gp, world).run();
                break;
            case "vertical":
            case "claims-only":
            case "precise":
                new LegacyVerticalProbe(this, gp, world).start(args[0]);
                return true;
            case "lightning":
                new LegacyLightningProbe(this, gp, world).start();
                return true;
            case "ignition":
                new LegacyIgnitionProbe(this, gp, world).start();
                return true;
            case "trusted":
                interactions(false);
                break;
            case "hybrid":
                try {
                    hybrid();
                } catch (ReflectiveOperationException error) {
                    throw new AssertionError("Forge probe failed", error);
                }
                break;
            case "machine":
                try {
                    machine();
                } catch (ReflectiveOperationException error) {
                    throw new AssertionError("Machine setup failed", error);
                }
                break;
            case "rails":
            case "reloadRails":
                check(at(21, 6, 5).parent == at(21, 5, 5), "moving cart under 3D floor");
                check(at(22, 6, 9).is3D() && at(22, 7, 9) == at(22, 6, 9), "moving cart inside child");
                check(at(16, 5, 9) == null && at(16, 6, 9) == null, "moving cart in wilderness");
                check(at(3, 80, 8) != null && at(2, 80, 8) == null, "rail crossing");
                check(at(9, 84, 8) != null && at(9, 84, 8) == at(8, 84, 8), "rail same claim");
                check(at(18, 88, 8) == null && at(17, 88, 8) == null, "rail wilderness");
                try {
                    runFixture(args[0]);
                } catch (ReflectiveOperationException error) {
                    throw new AssertionError("Rail test failed", error);
                }
                break;
            case "carts":
                check(at(17, 5, 7) == null && at(17, 6, 7) == null, "wilderness cart");
                check(at(24, 6, 7).is3D() && at(24, 6, 7) == at(24, 7, 7), "same-claim cart");
                check(at(21, 6, 7).parent == at(21, 5, 7), "cart under 3D floor");
                try {
                    runFixture("carts");
                } catch (ReflectiveOperationException error) {
                    throw new AssertionError("Cart transfer failed", error);
                }
                check(hopperEvents.containsAll(Arrays.asList(17, 24, 21)), "missing cart events");
                for (int x : new int[]{2, 3, 17, 21, 24}) {
                    check(pickupEvents.contains(x + ":true") && pickupEvents.contains(x + ":false"),
                            "missing hopper or cart pickup at " + x);
                }
                break;
            case "hoppers":
                hopperReadback();
                break;
            case "queueLive":
            case "queueSaved":
            case "pendingLive":
            case "pendingSaved":
            case "completedLive":
            case "completedSaved":
                queued(args[0]);
                break;
            case "randomTicks":
            case "randomResult":
            case "randomPersisted":
            case "delayed":
                try {
                    runFixture(args[0]);
                } catch (ReflectiveOperationException error) {
                    throw new AssertionError("Machine probe " + args[0] + " failed", error);
                }
                break;
            case "readback":
                hopperReadback();
                check(world.getBlockAt(1, 4, 10).getType() == Material.GOLD_BLOCK, "wilderness control write");
                check(world.getBlockAt(3, 4, 10).getType() == Material.STONE, "protected write");
                for (int x : new int[]{1, 3}) {
                    org.bukkit.inventory.Inventory inventory = ((Chest) world.getBlockAt(x, 4, 12).getState()).getBlockInventory();
                    ItemStack diamonds = inventory.getItem(0);
                    check(x == 1 ? diamonds == null : diamonds != null && diamonds.getType() == Material.DIAMOND
                            && diamonds.getAmount() == 3, "cached extraction at " + x);
                    check(inventory.getItem(1) == null, "cached insertion at " + x);
                }
                getLogger().info("GP3D_MACHINE_READBACK protected=" + world.getBlockAt(3, 4, 10).getType());
                break;
            case "geometry":
                check(at(8, 4, 8).getArea() == 143, "extended claim");
                createGeometry();
                geometry();
                break;
            case "restart":
                check(at(8, 4, 8).getArea() == 143, "persisted resize");
                interactions(false);
                geometry();
                break;
            case "window":
                check(at(2, 4, 9) == null && at(3, 4, 9) != null, "chest spans claim");
                guest.teleport(new Location(world, 2.5, 4, 8.5));
                owner.teleport(new Location(world, 1.5, 4, 8.5, -90, 0));
                world.getBlockAt(3, 4, 9).setType(Material.CHEST);
                world.getBlockAt(2, 4, 9).setType(Material.CHEST);
                window = ((Chest) world.getBlockAt(2, 4, 9).getState()).getInventory();
                check(window.getSize() == 54 && !guest.getInventory().contains(Material.DIAMOND), "empty window control");
                window.setItem(0, new ItemStack(Material.DIAMOND, 3));
                window.setItem(1, new ItemStack(Material.DIAMOND, 5));
                break;
            case "window-combat":
                checkCombat(true);
                check(cancelledClick && diamonds(window) == 8 && diamonds(guest.getInventory()) == 0,
                        "combat double chest, remaining=" + diamonds(window) + " guest=" + diamonds(guest.getInventory()));
                return finishCombat(args[0]);
            case "transferred":
            case "retained":
                int diamonds = 0;
                for (ItemStack item : guest.getInventory().getContents()) {
                    if (item != null && item.getType() == Material.DIAMOND) diamonds += item.getAmount();
                }
                ItemStack remaining = window.getItem(1);
                check(diamonds == 3 && window.getItem(0) == null && remaining != null
                        && remaining.getType() == Material.DIAMOND && remaining.getAmount() == 5,
                        "open chest transfer, guest diamonds=" + diamonds);
                check(cancelledClick == args[0].equals("retained"), "open chest permission after trust change");
                break;
            case "cart-window":
            case "hopper-window":
                check(at(2, 4, 6) == null && at(3, 4, 6) != null, "storage rail spans claim");
                guest.teleport(new Location(world, 2.5, 4, 7.5));
                guest.getInventory().remove(Material.DIAMOND);
                // A second push after VehicleMoveEvent can roll the open cart past X=3.
                // Keep the real crossing and brake at the first claimed block.
                for (int x = 1; x <= 3; x++) {
                    world.getBlockAt(x, 3, 6).setType(Material.STONE);
                    world.getBlockAt(x, 4, 6).setTypeIdAndData(x == 3 ? 27 : 66, (byte) 1, false);
                }
                world.getBlockAt(4, 4, 6).setType(Material.STONE);
                Location start = new Location(world, 2.5, 4.1, 6.5);
                storage = args[0].equals("hopper-window")
                        ? world.spawn(start, HopperMinecart.class) : world.spawn(start, StorageMinecart.class);
                window = ((InventoryHolder) storage).getInventory();
                check(window.getSize() == (args[0].equals("hopper-window") ? 5 : 27), "storage cart type");
                window.setItem(0, new ItemStack(Material.DIAMOND, 3));
                window.setItem(1, new ItemStack(Material.DIAMOND, 5));
                window.setItem(2, new ItemStack(Material.DIAMOND, 7));
                getLogger().info("GP3D_STORAGE_ID " + storage.getEntityId());
                break;
            case "cart-enter":
                storageState(2, 3, false);
                storage.setVelocity(new Vector(0.35, 0, 0));
                break;
            case "cart-denied":
                storageState(3, 3, true);
                break;
            case "cart-trusted":
                storageState(3, 8, false);
                break;
            case "cart-revoked":
                storageState(3, 8, true);
                check(gp.config_claims_preventTheft && !gp.config_pvp_allowContainerAccess, "default container policy");
                gp.config_claims_preventTheft = false;
                owner.teleport(new Location(world, 1.5, 4, 7.5, -90, 0));
                check(at(1, 4, 7) == null && at(2, 4, 7) == null, "wilderness combat");
                break;
            case "melee-claimed":
            case "melee":
                boolean claimed = args[0].equals("melee-claimed");
                check((gp.dataStore.getClaimAt(guest.getLocation(), false, null) != null) == claimed, "melee location");
                owner.setItemInHand(null);
                // Wait out vanilla login protection on the first hit. Spigot can restore
                // ticksLived from disk, so it cannot tell us how long this login has lasted.
                Bukkit.getScheduler().scheduleSyncDelayedTask(this, () -> {
                    checkCombat(false);
                    previousHealth = numericGetter(guest, "getHealth");
                    awaitingHit = true;
                    getLogger().info("GP3D_MELEE_TARGET " + guest.getEntityId());
                }, claimed ? 70L : 1L);
                return true;
            case "hit-claimed":
                check(!awaitingHit && numericGetter(guest, "getHealth") == previousHealth, "claim failed to prevent damage");
                checkCombat(false);
                break;
            case "hit":
                check(!awaitingHit && numericGetter(guest, "getHealth") < previousHealth, "melee did not damage the guest");
                checkCombat(true);
                getLogger().info("GP3D_COMBAT health=" + previousHealth + " -> " + numericGetter(guest, "getHealth"));
                break;
            case "cart-combat":
                checkCombat(true);
                storageState(3, 8, true);
                gp.config_pvp_allowContainerAccess = true;
                break;
            case "cart-unprotected":
                storageState(3, 15, false);
                checkCombat(true);
                gp.config_pvp_allowContainerAccess = false;
                gp.config_claims_preventTheft = true;
                break;
            case "cart-finished":
                storage.remove();
                storage = null;
                window = null;
                return finishCombat(args[0]);
            case "siege-window":
                checkCombat(false);
                owner.teleport(new Location(world, 3.5, 4, 7.5));
                guest.teleport(new Location(world, 2.5, 4, 7.5));
                owner.getInventory().remove(Material.DIAMOND);
                guest.getInventory().remove(Material.DIAMOND);
                check(at(2, 4, 6) == null && at(1, 4, 7) == null, "wilderness siege containers");
                world.getBlockAt(1, 4, 7).setType(Material.CHEST);
                window = ((Chest) world.getBlockAt(1, 4, 7).getState()).getInventory();
                check(window.getSize() == 27, "single chest");
                window.setItem(0, new ItemStack(Material.DIAMOND, 3));
                siegeCart = world.spawn(new Location(world, 2.5, 4.1, 6.5), HopperMinecart.class);
                siegeCart.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 5));
                getLogger().info("GP3D_SIEGE_ID " + siegeCart.getEntityId());
                break;
            case "siege-active":
                checkCombat(false);
                siegeAttacker = gp.dataStore.getPlayerData(guest.getUniqueId());
                check(siegeAttacker.siegeData != null && siegeAttacker.siegeData.attacker == guest
                        && siegeAttacker.siegeData.defender == owner
                        && siegeAttacker.siegeData == at(8, 4, 8).siegeData
                        && siegeAttacker.siegeData == gp.dataStore.getPlayerData(owner.getUniqueId()).siegeData,
                        "siege participants and claim");
                break;
            case "siege-cart":
                check(cancelledClick && diamonds(siegeCart.getInventory()) == 5 && diamonds(owner.getInventory()) == 0,
                        "defender used the hopper cart during siege");
                break;
            case "siege-chest":
                check(cancelledClick && diamonds(window) == 3 && diamonds(guest.getInventory()) == 0,
                        "siege chest, remaining=" + diamonds(window) + " guest=" + diamonds(guest.getInventory()));
                break;
            case "siege-ended":
                check(guest == null && siegeAttacker.siegeData == null && at(8, 4, 8).siegeData == null
                        && gp.dataStore.getPlayerData(owner.getUniqueId()).siegeData == null, "siege ended on logout");
                check(!cancelledClick && diamonds(siegeCart.getInventory()) == 0 && diamonds(owner.getInventory()) == 5
                        && diamonds(window) == 3, "defender regained access after siege");
                siegeCart.remove();
                siegeCart = null;
                window = null;
                break;
            case "deleted":
                check(at(8, 4, 8) == null, "claim deletion");
                break;
            default:
                throw new IllegalArgumentException(args[0]);
        }
        getLogger().info("GP3D_PROBE_OK " + args[0]);
        return true;
    }

    private boolean finishCombat(String phase) {
        // Let both players leave combat through the normal timeout.
        Bukkit.getScheduler().scheduleSyncDelayedTask(this, () -> {
            checkCombat(false);
            owner.teleport(new Location(world, 8.5, 4, 8.5));
            getLogger().info("GP3D_PROBE_OK " + phase);
        }, 20L * gp.config_pvp_combatTimeoutSeconds + 5);
        return true;
    }

    private void checkCombat(boolean expected) {
        PlayerData attacker = gp.dataStore.getPlayerData(owner.getUniqueId());
        PlayerData defender = gp.dataStore.getPlayerData(guest.getUniqueId());
        check(attacker.inPvpCombat() == expected && defender.inPvpCombat() == expected, "combat tags=" + expected);
        if (expected) check(owner.getName().equals(defender.lastPvpPlayer)
                && guest.getName().equals(attacker.lastPvpPlayer), "attributed combat");
    }

    private void storageState(int x, int transferred, boolean denied) {
        check(storage.getLocation().getBlockX() == x && guest.getOpenInventory().getTopInventory().getHolder() == storage,
                "same cart remains open at " + x);
        int playerCount = diamonds(guest.getInventory());
        int cartCount = diamonds(window);
        check(guest.getItemOnCursor() == null || guest.getItemOnCursor().getType() == Material.AIR, "empty cart cursor");
        check(playerCount == transferred && cartCount == 15 - transferred,
                "storage cart transfer, guest=" + playerCount + " cart=" + cartCount);
        check(cancelledClick == denied, "storage cart click, denied=" + denied);
        // Exercise opening and dragging independently of the wire shift-click.
        expect(new PlayerInteractEntityEvent(guest, storage), denied);
        ItemStack stack = new ItemStack(Material.DIAMOND);
        expect(new InventoryDragEvent(guest.getOpenInventory(), null, stack, false,
                java.util.Collections.singletonMap(0, stack)), denied);
        getLogger().info("GP3D_STORAGE_COUNTS x=" + x + " guest=" + playerCount + " cart=" + cartCount + " denied=" + denied);
    }

    private static int diamonds(Inventory inventory) {
        int count = 0;
        for (ItemStack stack : inventory.getContents()) {
            if (stack != null && stack.getType() == Material.DIAMOND) count += stack.getAmount();
        }
        return count;
    }

    private void machine() throws ReflectiveOperationException {
        check(at(2, 4, 10) == null, "machine must be outside claim");
        Claim claim = at(8, 4, 8);
        for (int x : new int[]{1, 3}) {
            Claim expected = x == 3 ? claim : null;
            check(at(x, 4, 10) == expected && at(x, 4, 12) == expected, "machine target claim");
            world.getBlockAt(x, 4, 10).setType(Material.STONE);
            Block chest = world.getBlockAt(x, 4, 12);
            chest.setType(Material.CHEST);
            ((Chest) chest.getState()).getBlockInventory().setItem(0, new ItemStack(Material.DIAMOND, x));
        }
        check(gp.config_claims_hoppersRequireBuildTrust, "hopper checks enabled");
        check(at(2, 24, 8) == null && at(3, 24, 8) == claim, "cross-claim hopper");
        check(at(5, 24, 8) == claim && at(6, 24, 8) == claim, "same-claim hopper");
        check(at(15, 24, 8) == null && at(16, 24, 8) == null, "wilderness hopper");
        runFixture("install");
        check(hopperEvents.size() == 3 && hopperEvents.containsAll(Arrays.asList(2, 5, 15)), "missing hopper events");
        hopperReadback();
    }

    private void queued(String phase) {
        if (phase.equals("queueLive")) {
            check(gp.dataStore.createClaim(world, 26, 36, 0, 255, 29, 39, owner.getUniqueId(), null, null, owner)
                    .succeeded, "create machine claim");
        }
        Claim claim = at(34, 50, 34);
        check(claim != null && at(38, 50, 34) == null, "queued machine sources");
        if (phase.startsWith("pending")) {
            boolean expand = phase.equals("pendingSaved");
            check(gp.dataStore.resizeClaim(claim, 26, expand ? 36 : 35, 0, 255, 29, 39, owner).succeeded,
                    "resize machine claim");
            claim = at(34, 50, 34);
            if (expand) gp.dataStore.changeClaimOwner(claim, guest.getUniqueId());
        }
        // The live result is checked again after the claim has expanded and changed owner.
        if (!phase.equals("completedLive")) {
            boolean transferred = phase.equals("pendingSaved") || phase.equals("completedSaved");
            check(at(36, 50, 34) == (phase.equals("queueLive") || transferred ? claim : null), "queued machine target");
            Player expected = transferred ? guest : owner;
            check(expected.getUniqueId().equals(claim.getOwnerID()), "queued machine ownership");
        }
        try {
            runFixture(phase);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError("Queued machine " + phase + " failed", error);
        }
    }

    private void runFixture(String method) throws ReflectiveOperationException {
        Object handle = world.getClass().getMethod("getHandle").invoke(world);
        ClassLoader loader = handle.getClass().getClassLoader();
        hopperEvents.clear();
        pickupEvents.clear();
        observeHoppers = true;
        try {
            loader.loadClass("com.griefprevention.fixture.CrucibleMachine")
                    .getMethod(method, loader.loadClass("net.minecraft.world.World")).invoke(null, handle);
        } finally {
            observeHoppers = false;
        }
    }

    // Exercise the actual Forge -> Bukkit bridge on hybrids without linking a Forge jar into
    // this plugin. An event posted by a FakePlayer does not simulate a machine writing directly.
    private void hybrid() throws ReflectiveOperationException {
        Object handle = world.getClass().getMethod("getHandle").invoke(world);
        ClassLoader loader = handle.getClass().getClassLoader();
        Class<?> snapshots = loader.loadClass("net.minecraftforge.common.util.BlockSnapshot");
        Class<?> breaks = loader.loadClass("net.minecraftforge.event.world.BlockEvent$BreakEvent");
        Class<?> places = loader.loadClass("net.minecraftforge.event.world.BlockEvent$PlaceEvent");
        Class<?> worlds = snapshots.getMethod("getWorld").getReturnType();
        Class<?> blocks = snapshots.getMethod("getCurrentBlock").getReturnType();
        Class<?> players = breaks.getMethod("getPlayer").getReturnType();
        Class<?> worldServer = loader.loadClass("net.minecraft.world.WorldServer");
        Object fake = loader.loadClass("net.minecraftforge.common.util.FakePlayerFactory")
                .getMethod("getMinecraft", worldServer).invoke(null, handle);
        Object bus = loader.loadClass("net.minecraftforge.common.MinecraftForge").getField("EVENT_BUS").get(null);
        java.lang.reflect.Method post = bus.getClass().getMethod("post", loader.loadClass("cpw.mods.fml.common.eventhandler.Event"));
        for (int x : new int[]{1, 6}) {
            boolean claimed = x == 6;
            Block block = world.getBlockAt(x, 4, 6);
            block.setType(Material.STONE);
            Object snapshot = snapshots.getMethod("getBlockSnapshot", worlds, int.class, int.class, int.class)
                    .invoke(null, handle, x, 4, 6);
            Object stone = snapshots.getMethod("getCurrentBlock").invoke(snapshot);
            Object destroy = breaks.getConstructor(int.class, int.class, int.class, worlds, blocks, int.class, players)
                    .newInstance(x, 4, 6, handle, stone, 0, fake);
            check(post.invoke(bus, destroy).equals(claimed), "Forge FakePlayer break cancelled=" + claimed);
            Object place = places.getConstructor(snapshots, blocks, players).newInstance(snapshot, stone, fake);
            check(post.invoke(bus, place).equals(claimed), "Forge FakePlayer place cancelled=" + claimed);
            block.setType(Material.AIR);
        }
    }

    private void interactions(boolean denied) {
        Block block = world.getBlockAt(6, 4, 6);
        BlockState before = block.getState();
        block.setType(Material.STONE);
        expect(new BlockPlaceEvent(block, before, block.getRelative(BlockFace.DOWN),
                new ItemStack(Material.STONE), guest, true), denied);
        expect(new BlockBreakEvent(block, guest), denied);
        block.setType(Material.AIR);
        Cow cow = world.spawn(new Location(world, 7, 4, 7), Cow.class);
        try {
            expect(new EntityDamageByEntityEvent(guest, cow, EntityDamageEvent.DamageCause.ENTITY_ATTACK, 1.0), denied);
        } finally {
            cow.remove();
        }
    }

    private void mechanics() {
        expect(new EntityDamageByEntityEvent(guest, owner, EntityDamageEvent.DamageCause.ENTITY_ATTACK, 1.0), true);
        Block outside = world.getBlockAt(2, 4, 7);
        Block inside = world.getBlockAt(3, 4, 7);
        Block piston = world.getBlockAt(1, 4, 7);
        outside.setType(Material.STONE);
        inside.setType(Material.STONE);
        EntityExplodeEvent explosion = new EntityExplodeEvent(null, outside.getLocation(),
                new ArrayList<>(Arrays.asList(outside, inside)), 1.0f);
        Bukkit.getPluginManager().callEvent(explosion);
        check(explosion.blockList().equals(Arrays.asList(outside)), "explosion filtering");

        // Use EVERYWHERE_SIMPLE so a wilderness piston isn't denied just for being in wilderness.
        PistonMode previousPistonMode = gp.config_pistonMovement;
        try {
            gp.config_pistonMovement = PistonMode.EVERYWHERE_SIMPLE;
            piston.setType(Material.PISTON_STICKY_BASE);
            expect(new BlockPistonExtendEvent(piston, 1, BlockFace.EAST), true);
            outside.setType(Material.AIR);
            expect(new BlockPistonRetractEvent(piston, BlockFace.EAST), true);
            expect(new BlockPistonRetractEvent(piston, BlockFace.WEST), false);
        } finally {
            gp.config_pistonMovement = previousPistonMode;
        }
        expect(new BlockFromToEvent(outside, BlockFace.EAST), true);
        expect(new BlockFromToEvent(outside, BlockFace.WEST), false);

        gp.config_fireSpreads = true;
        gp.config_fireDestroys = true;
        BlockState fire = inside.getState();
        fire.setType(Material.FIRE);
        expect(new BlockSpreadEvent(inside, outside, fire), true);
        expect(new BlockBurnEvent(inside), true);
        expect(new BlockBurnEvent(piston), false);

        // Legacy chests automatically join. An old half cannot be switched to SINGLE.
        inside.setType(Material.CHEST);
        BlockState replaced = outside.getState();
        outside.setType(Material.CHEST);
        expect(new BlockPlaceEvent(outside, replaced, outside.getRelative(BlockFace.DOWN),
                new ItemStack(Material.CHEST), guest, true), true);
        // Simulate a resize leaving a pre-existing double chest across the new boundary.
        expect(new PlayerInteractEvent(guest, Action.RIGHT_CLICK_BLOCK, null, outside, BlockFace.UP), true);
        boolean previous = gp.config_claims_hoppersRequireBuildTrust;
        gp.config_claims_hoppersRequireBuildTrust = true;
        Block below = outside.getRelative(BlockFace.DOWN);
        below.setType(Material.HOPPER);
        Inventory hopper = ((Hopper) below.getState()).getInventory();
        Inventory doubleChest = ((Chest) outside.getState()).getInventory();
        check(doubleChest.getSize() == 54, "double chest setup");
        expect(new InventoryMoveItemEvent(doubleChest, new ItemStack(Material.STONE), hopper, false), true);
        expect(new InventoryMoveItemEvent(hopper, new ItemStack(Material.STONE), doubleChest, true), true);
        inside.setType(Material.AIR);
        Inventory singleChest = ((Chest) outside.getState()).getInventory();
        expect(new InventoryMoveItemEvent(singleChest, new ItemStack(Material.STONE), hopper, false), false);
        outside.setType(Material.AIR);
        Item claimed = world.dropItem(new Location(world, 3.05, 4.1, 7.5), new ItemStack(Material.STONE));
        Item local = world.dropItem(new Location(world, 2.5, 4.1, 7.5), new ItemStack(Material.GOLD_BLOCK));
        try {
            expect(new InventoryPickupItemEvent(hopper, claimed), true);
            expect(new InventoryPickupItemEvent(hopper, local), false);
            gp.config_claims_hoppersRequireBuildTrust = false;
            expect(new InventoryPickupItemEvent(hopper, claimed), false);
        } finally {
            gp.config_claims_hoppersRequireBuildTrust = previous;
            claimed.remove();
            local.remove();
            below.setType(Material.GRASS);
        }
    }

    private void createGeometry() {
        DataStore store = gp.dataStore;
        Claim parent = store.createClaim(world, 20, 34, 0, 255, 4, 18,
                owner.getUniqueId(), null, null, owner).claim;
        check(parent != null, "parent claim");
        check(store.createClaim(world, 21, 26, 6, 10, 5, 10, owner.getUniqueId(),
                parent, null, owner, true).succeeded, "3D subdivision");
        check(store.createClaim(world, 20, 23, 0, 255, 13, 16, owner.getUniqueId(),
                parent, null, owner).succeeded, "flat subdivision touching west edge");
        OrthogonalPolygon subShape = OrthogonalPolygon.fromClosedPath(Arrays.asList(
                new OrthogonalPoint2i(27, 11), new OrthogonalPoint2i(33, 11),
                new OrthogonalPoint2i(33, 13), new OrthogonalPoint2i(29, 13),
                new OrthogonalPoint2i(29, 16), new OrthogonalPoint2i(27, 16),
                new OrthogonalPoint2i(27, 11)));
        Claim sub = store.createShapedSubdivision(world, subShape, parent, owner).claim;
        check(sub != null && sub.parent == parent && sub.isShaped(), "shaped subdivision");
        check(store.createClaim(world, 30, 32, 0, 255, 11, 12, owner.getUniqueId(),
                sub, null, owner).succeeded, "nested subdivision");
        OrthogonalPolygon shape = OrthogonalPolygon.fromClosedPath(Arrays.asList(
                new OrthogonalPoint2i(40, 4), new OrthogonalPoint2i(52, 4),
                new OrthogonalPoint2i(52, 9), new OrthogonalPoint2i(45, 9),
                new OrthogonalPoint2i(45, 16), new OrthogonalPoint2i(40, 16),
                new OrthogonalPoint2i(40, 4)));
        check(store.createShapedClaim(world, shape, 0, owner.getUniqueId(), owner).succeeded, "shaped claim");
        check(store.createClaim(world, 4, 14, 80, 86, 19, 40, owner.getUniqueId(),
                null, null, owner, true).succeeded, "bounded top-level claim");
        check(store.createClaim(world, 4, 14, 87, 95, 30, 40, guest.getUniqueId(),
                null, null, guest, true).succeeded, "stacked top-level claim");
    }

    private void geometry() {
        Claim parent = at(20, 4, 4);
        Claim child = at(21, 6, 5);
        check(parent != null && child != null && child.is3D() && child.parent == parent, "3D floor");
        check(at(26, 10, 10) == child && at(26, 11, 10) == parent && at(21, 5, 5) == parent,
                "3D ceiling and neighboring Y levels");
        Claim sub = at(28, 4, 15);
        check(sub.isShaped() && sub.parent == parent && at(31, 4, 15) == parent, "shaped subdivision notch");
        check(at(31, 4, 11).parent == sub && at(31, 4, 13) == sub, "nested subdivision boundary");
        DataStore store = gp.dataStore;
        Claim nested = at(31, 4, 11);
        for (Claim cache : new Claim[]{null, parent, child, sub, nested}) {
            Location point = new Location(world, 31, 4, 11);
            check(store.getClaimAt(point, false, cache) == nested, "nested selection with a cached ancestor");
            check(store.getClaimAt(point, false, true, cache) == parent, "environmental lookup inside nested room");
            check(store.getClaimAt(new Location(world, 21, 10.75, 5), false, cache) == child, "fractional ceiling");
            check(store.getClaimAt(new Location(world, 21, 5.75, 5), false, cache) == parent, "below floor");
            check(store.getClaimAt(new Location(world, 21, 11, 5), true, cache) == parent, "above ceiling");
        }
        check(at(20, 4, 14).parent == parent, "west edge of flat room");
        Block edge = world.getBlockAt(20, 4, 14);
        BlockState fire = edge.getState();
        fire.setType(Material.FIRE);
        boolean global = gp.config_fireSpreads;
        boolean local = gp.config_claims_firespreads;
        try {
            gp.config_fireSpreads = true;
            gp.config_claims_firespreads = true;
            expect(new BlockSpreadEvent(edge, edge.getRelative(BlockFace.WEST), fire), true);
            expect(new BlockSpreadEvent(edge, edge.getRelative(BlockFace.EAST), fire), false);
            gp.config_claims_firespreads = false;
            expect(new BlockSpreadEvent(edge, edge.getRelative(BlockFace.EAST), fire), true);
        } finally {
            gp.config_fireSpreads = global;
            gp.config_claims_firespreads = local;
        }
        getLogger().info("GP3D_SUBDIVISION_BOUNDARY cached=5 fire=deny,allow,deny");
        Claim shape = at(42, 4, 14);
        check(shape != null && shape.isShaped() && at(50, 4, 6) == shape && at(50, 4, 14) == null,
                "L shape arms and notch");
    }
}
