package com.griefprevention.poseidon;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.ExplosionPrimeEvent;
import org.bukkit.event.vehicle.VehicleDamageEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Arrays;

/** Test-only plugin. Never included in the distributable. */
public final class BetaFixture extends JavaPlugin
{
    @Override public void onEnable() {}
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
                testEvents(player, world);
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

    private void testEvents(Player guest, World world)
    {
        Block inside = world.getBlockAt(104, 100, 100);
        Block outside = world.getBlockAt(105, 100, 100);
        outside.setTypeIdAndData(29, (byte) 4, false); // sticky piston facing -X
        check(new BlockPistonExtendEvent(outside, 1));
        check(new BlockPistonRetractEvent(outside));
        check(new BlockFromToEvent(outside, outside.getFace(inside)));
        check(new BlockBurnEvent(inside));
        check(new BlockIgniteEvent(inside, BlockIgniteEvent.IgniteCause.SPREAD, null));
        ExplosionPrimeEvent prime = new ExplosionPrimeEvent(guest, 1, true);
        if (cancelled(prime) || prime.getFire()) throw new AssertionError("incendiary blast in claim");
        check(new EntityExplodeEvent(null, outside.getLocation(), Arrays.asList(outside, inside)));
        check(new EntityDamageByEntityEvent(guest, getServer().getPlayer("LandOwner"),
                EntityDamageEvent.DamageCause.ENTITY_ATTACK, 1));
        org.bukkit.entity.Boat boat = world.spawn(new Location(world, 101, 100, 101), org.bukkit.entity.Boat.class);
        try
        {
            check(new VehicleDamageEvent(boat, guest, 1));
        }
        finally
        {
            boat.remove();
        }
        if (cancelled(new BlockBurnEvent(outside))) throw new AssertionError("wilderness fire blocked");
    }

    private void check(Event event)
    {
        if (!cancelled(event)) throw new AssertionError("event was allowed: " + event.getClass().getName());
    }
}
