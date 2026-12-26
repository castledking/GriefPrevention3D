package com.griefprevention.poseidon;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Boat;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.ExplosionPrimeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.vehicle.VehicleDamageEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Arrays;
import java.util.Random;

/** Test-only plugin. Never included in the distributable. */
public final class BetaFixture extends JavaPlugin implements Listener
{
    private Boat boat;
    private int targetX;
    private Boolean boatCancelled, meleeCancelled, arrowCancelled;
    private int bedExplosions;

    @Override
    public void onEnable()
    {
        // Monitor the real hits so a miss, spawn immunity or a disabled game mechanic cannot pass.
        getServer().getPluginManager().registerEvent(Event.Type.ENTITY_DAMAGE, this, (listener, raw) -> {
            if (!(raw instanceof EntityDamageByEntityEvent)) return;
            EntityDamageByEntityEvent event = (EntityDamageByEntityEvent) raw;
            if (event.getEntity() != getServer().getPlayer("LandOwner")) return;
            Player guest = getServer().getPlayer("GuestTest");
            if (event.getDamager() == guest) meleeCancelled = event.isCancelled();
            if (event.getDamager() instanceof Arrow && ((Arrow) event.getDamager()).getShooter() == guest)
                arrowCancelled = event.isCancelled();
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
            if (foot == null || foot.getTypeId() != 26 || foot.getWorld().getEnvironment() != World.Environment.NETHER) return;
            boolean cancelled = event.isCancelled();
            getServer().getScheduler().scheduleSyncDelayedTask(this, () -> getServer().getPlayer("LandOwner")
                    .sendMessage("bed=" + foot.getX() + " cancelled=" + cancelled
                            + " head=" + foot.getRelative(0, 0, 1).getTypeId() + " explosions=" + bedExplosions), 1);
        }, Event.Priority.Monitor, this);
    }

    @Override public void onDisable() {}

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args)
    {
        Player player = (Player) sender;
        World world = player.getWorld();
        switch (args[0])
        {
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
            case "fire":
                player.sendMessage("fire=" + world.getBlockTypeIdAt(104, 100, 101));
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
            case "return":
                if (boat != null) boat.remove();
                player.teleport(new Location(world, 100.5, 100, 100.5));
                break;
            case "nether":
                prepareNether(player, Integer.parseInt(args[1]));
                break;
            case "sync":
                break;
            default: throw new AssertionError("Unknown fixture request");
        }
        player.sendMessage("ready=" + args[0]);
        return true;
    }

    // Compare a cross-boundary action with an otherwise identical action in wilderness.
    private void runPhysics(Player player, World world)
    {
        // Startup world generation can delay scheduled water ticks. Wait for both real attempts
        // before checking the resulting blocks, including the unprotected positive control.
        java.util.Set<Integer> pending = new java.util.HashSet<>(Arrays.asList(105, 111));
        getServer().getPluginManager().registerEvent(Event.Type.BLOCK_FROMTO, new org.bukkit.event.Listener() {},
                (listener, event) -> {
                    BlockFromToEvent flow = (BlockFromToEvent) event;
                    Block b = flow.getBlock();
                    if (b.getY() != 100 || b.getZ() != 103 || flow.getToBlock().getX() != b.getX() - 1) return;
                    if (pending.remove(b.getX()) && pending.isEmpty())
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

            world.getBlockAt(x - 1, 99, 103).setTypeId(1);
            world.getBlockAt(x - 1, 100, 103).setTypeId(0);
            world.getBlockAt(x, 99, 103).setTypeId(1);
            world.getBlockAt(x, 100, 102).setTypeId(1);
            world.getBlockAt(x, 100, 104).setTypeId(1);
            world.getBlockAt(x + 1, 100, 103).setTypeId(1);
            world.getBlockAt(x, 100, 103).setTypeId(9);
            world.getBlockAt(x, 101, 103).setTypeId(1);
        }
    }

    private void checkPhysics(Player player, World world)
    {
        for (int x : new int[]{105, 111})
        {
            int piston = world.getBlockTypeIdAt(x - 2, 100, 100);
            int water = world.getBlockTypeIdAt(x - 1, 100, 103);
            if (x == 105 ? piston != 0 || water != 0 : piston != 1 || (water != 8 && water != 9))
                throw new AssertionError("physics at " + x + ": piston=" + piston + " water=" + water);
        }
        player.sendMessage("ready=physics");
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

    private void prepareNether(Player player, int x)
    {
        for (World world : getServer().getWorlds())
        {
            if (world.getEnvironment() != World.Environment.NETHER) continue;
            for (int i = x - 3; i <= x + 1; i++)
            {
                for (int z = 99; z <= 103; z++)
                {
                    world.getBlockAt(i, 89, z).setTypeId(49);
                    for (int y = 90; y <= 93; y++) world.getBlockAt(i, y, z).setTypeId(0);
                }
            }
            if (x != 100)
            {
                world.getBlockAt(x, 90, 100).setTypeIdAndData(26, (byte) 0, false);
                world.getBlockAt(x, 90, 101).setTypeIdAndData(26, (byte) 8, false);
            }
            bedExplosions = 0;
            player.teleport(new Location(world, x == 100 ? 100.5 : x - 2.5, 90, 100.5));
            return;
        }
        throw new AssertionError("Missing Nether");
    }

    private void check(Event event)
    {
        if (!cancelled(event)) throw new AssertionError("event was allowed: " + event.getClass().getName());
    }
}
