import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

import java.util.HashSet;
import java.util.Set;

/** Exercises native block updates, with no direct GP3D calls or synthetic Bukkit events. */
@SuppressWarnings("deprecation")
public final class MidFixture extends JavaPlugin implements Listener
{
    private static final int Z = 1024;
    private static final int LAVA = 72, STICKY = 76, PISTON = 80, DISPENSER = 84, FLOW = 88, FIRE = 96, TNT = 112;
    private static final int[] TARGETS = {1019, 1024, 1029, 1041};
    private World world;
    private int burnRetries;
    private final Set<String> seen = new HashSet<>();

    @Override public void onEnable()
    {
        getServer().getPluginManager().registerEvents(this, this);
    }

    private Block at(int x, int y) { return world.getBlockAt(x, y, Z); }

    private void log(String message) { getServer().getLogger().info("MID " + message); }

    private void observe(String name, int x, boolean cancelled)
    {
        String result = name + " " + x + " " + (cancelled ? "blocked" : "allowed");
        if (seen.add(result)) log(result);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void piston(BlockPistonExtendEvent event)
    {
        if (event.getBlock().getY() == PISTON)
            observe("piston", event.getBlock().getX() + 2, event.isCancelled());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void retract(BlockPistonRetractEvent event)
    {
        if (event.getBlock().getY() == STICKY)
            observe("sticky", event.getBlock().getX() + 2, event.isCancelled());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void dispense(BlockDispenseEvent event)
    {
        if (event.getBlock().getY() == DISPENSER)
            observe("dispenser", event.getBlock().getX() + 1, event.isCancelled());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void flow(BlockFromToEvent event)
    {
        int y = event.getBlock().getY();
        if ((y == FLOW || y == LAVA) && event.getToBlock().getX() == event.getBlock().getX() + 1)
            observe(y == FLOW ? "water" : "lava", event.getToBlock().getX(), event.isCancelled());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void fire(BlockBurnEvent event)
    {
        if (event.getBlock().getY() == FIRE)
            observe("burn", event.getBlock().getX(), event.isCancelled());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void explosion(EntityExplodeEvent event)
    {
        if (event.getLocation().getBlockY() == TNT)
            observe("TNT", event.getLocation().getBlockX() + 1, event.isCancelled());
    }

    private void stand()
    {
        for (int x = 1022; x <= 1035; x++)
            for (int z = Z - 1; z <= Z + 1; z++)
            {
                world.getBlockAt(x, 63, z).setTypeId(1);
                for (int y = 64; y <= 68; y++) world.getBlockAt(x, y, z).setTypeId(0);
            }

        move("ClaimOwner", 1023);
        move("GuestTester", 1033);
        world.setStorm(false);
        world.setThundering(false);
    }

    private void move(String name, int x)
    {
        Player player = getServer().getPlayerExact(name);
        if (!player.teleport(new Location(world, x + .5, 64, Z + .5, -90, 0)))
            throw new AssertionError("Teleport failed");
    }

    private void power(int x, int y)
    {
        at(x, y - 1).setTypeId(1);
        at(x, y).setTypeIdAndData(76, (byte) 5, true);
    }

    private void channel(int target, int y)
    {
        for (int x = target - 1; x <= target; x++)
        {
            at(x, y - 1).setTypeId(1);
            world.getBlockAt(x, y, Z - 1).setTypeId(1);
            world.getBlockAt(x, y, Z + 1).setTypeId(1);
        }
        at(target + 1, y).setTypeId(1);
    }

    private Inventory inventory(Block block) { return ((InventoryHolder) block.getState()).getInventory(); }

    private void lane(int x)
    {
        // The lane runs east (+X). The piston pushes a diamond block into x.
        at(x - 2, PISTON).setTypeIdAndData(33, (byte) 5, true);
        at(x - 1, PISTON).setTypeId(57);
        power(x - 3, PISTON);

        // Extend inside the source claim, then try to pull a block back over its edge.
        at(x - 2, STICKY).setTypeIdAndData(29, (byte) 5, true);
        power(x - 3, STICKY);

        channel(x, DISPENSER);
        Block source = at(x - 1, DISPENSER);
        // Placement chooses a facing. Set metadata afterwards so the bucket points at x.
        source.setTypeId(23);
        source.setData((byte) 5, true);
        inventory(source).setItem(0, new ItemStack(326, 1));
        power(x - 2, DISPENSER);

        for (int y : new int[] {FLOW, LAVA})
        {
            channel(x, y);
            at(x - 2, y).setTypeId(1);
            at(x - 1, y).setTypeId(y == FLOW ? 8 : 10);
        }
    }

    private void unpower()
    {
        for (int x : TARGETS)
        {
            if (at(x - 1, STICKY).getTypeId() != 34) throw new AssertionError("Sticky piston failed to extend");
            at(x, STICKY).setTypeId(57);
            at(x - 3, STICKY).setTypeId(0);
        }
    }

    private void hazards(int x)
    {
        // Vanilla chooses burn targets at random. Require at least one real attempt in
        // each lane and check that every piece of protected wool survived.
        for (int z = Z - 4; z <= Z + 5; z++)
        {
            world.getBlockAt(x, FIRE, z).setTypeId(35);
            world.getBlockAt(x - 1, FIRE - 1, z).setTypeId(87);
            world.getBlockAt(x - 1, FIRE, z).setTypeId(51);
        }
        // The primed entity must start clear of the floor to land on it.
        at(x, TNT).setTypeId(35);
        at(x - 1, TNT - 1).setTypeId(49);
        TNTPrimed charge = world.spawn(new Location(world, x - .5, TNT + 1.1, Z + .5), TNTPrimed.class);
        charge.setVelocity(new Vector());
        charge.setFuseTicks(20);
    }

    private void inspect()
    {
        // Avoid a flaky failure on a slow burn. A missing attempt still fails after 400 ticks.
        if ((!seen.contains("burn 1019 blocked") || !seen.contains("burn 1041 allowed")) && burnRetries++ < 2)
        {
            getServer().getScheduler().scheduleSyncDelayedTask(this, this::inspect, 100);
            return;
        }
        for (int x : TARGETS)
        {
            ItemStack stack = inventory(at(x - 1, DISPENSER)).getItem(0);
            log("lane " + x + " piston=" + at(x - 1, PISTON).getTypeId() + "/" + at(x, PISTON).getTypeId()
                    + " bucket=" + (stack == null ? 0 : stack.getTypeId()) + "/" + at(x, DISPENSER).getTypeId()
                    + " water=" + at(x, FLOW).getTypeId() + " lava=" + at(x, LAVA).getTypeId()
                    + " sticky=" + at(x - 1, STICKY).getTypeId() + "/" + at(x, STICKY).getTypeId());
        }
        for (int x : new int[] {1019, 1041})
        {
            int wool = 0;
            for (int z = Z - 4; z <= Z + 5; z++) if (world.getBlockAt(x, FIRE, z).getTypeId() == 35) wool++;
            log("hazard " + x + " wool=" + wool + " blast=" + at(x, TNT).getTypeId());
        }
        log("DONE");
    }

    @Override public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args)
    {
        if (sender instanceof Player) return false;
        world = getServer().getWorlds().get(0);
        if (args.length == 0)
        {
            stand();
            log("READY");
        }
        else
        {
            // Default /claim makes [1019..1028] and [1029..1038] for our two owners.
            // Wilderness -> claim, same claim, different owners, wilderness -> wilderness.
            for (int x : TARGETS) lane(x);
            getServer().getScheduler().scheduleSyncDelayedTask(this, this::unpower, 12);
            hazards(1019);
            hazards(1041);
            getServer().getScheduler().scheduleSyncDelayedTask(this, this::inspect, 200);
        }
        return true;
    }
}
