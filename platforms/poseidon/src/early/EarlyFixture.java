import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/** Compiled only into a disposable loopback server. No dependencies on GP3D internals. */
public final class EarlyFixture extends JavaPlugin
{
    @Override public void onEnable() {}
    @Override public void onDisable() {}

    private static int count(Inventory inventory)
    {
        int result = 0;
        for (ItemStack item : inventory.getContents())
            if (item != null && item.getTypeId() == 264) result += item.getAmount();
        return result;
    }

    private void physics(Player player, World world)
    {
        // Beta only ticks fluids if the surrounding eight blocks are loaded.
        for (int x = 5; x <= 7; x++)
            for (int z = 5; z <= 7; z++) world.getChunkAt(x, z);
        // The claim ends at X=105. Give each device an identical wilderness control.
        for (int x : new int[]{106, 111})
        {
            world.getBlockAt(x + 1, 108, 100).setTypeId(1);
            world.getBlockAt(x - 2, 109, 100).setTypeId(0);
            world.getBlockAt(x, 109, 100).setTypeIdAndData(29, (byte) 4, false);
            world.getBlockAt(x - 1, 109, 100).setTypeId(1);
            world.getBlockAt(x + 1, 109, 100).setTypeId(76);

            world.getBlockAt(x - 1, 99, 103).setTypeId(1);
            world.getBlockAt(x - 1, 100, 103).setTypeId(0);
            world.getBlockAt(x, 99, 103).setTypeId(1);
            world.getBlockAt(x, 100, 102).setTypeId(1);
            world.getBlockAt(x, 100, 104).setTypeId(1);
            world.getBlockAt(x + 1, 100, 103).setTypeId(1);
            world.getBlockAt(x, 100, 103).setTypeId(9);
            world.getBlockAt(x, 101, 103).setTypeId(1);
        }
        getServer().getScheduler().scheduleSyncDelayedTask(this, () -> {
            int water = world.getBlockTypeIdAt(110, 100, 103);
            player.sendMessage("protected=" + world.getBlockTypeIdAt(104, 109, 100) + ","
                    + world.getBlockTypeIdAt(105, 109, 100) + "," + world.getBlockTypeIdAt(105, 100, 103)
                    + " control=" + world.getBlockTypeIdAt(109, 109, 100) + ","
                    + world.getBlockTypeIdAt(110, 109, 100) + "," + (water == 8 ? 9 : water));
        }, 80L);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args)
    {
        Player player = (Player) sender;
        World world = player.getWorld();
        switch (args[0])
        {
            case "setup":
                for (int x = 96; x <= 105; x++)
                    for (int z = 96; z <= 105; z++)
                    {
                        // A one-block-thick floor catches visualizations that start below the clicked block.
                        world.getBlockAt(x, 98, z).setTypeId(0);
                        world.getBlockAt(x, 99, z).setTypeId(1);
                        for (int y = 100; y <= 103; y++) world.getBlockAt(x, y, z).setTypeId(0);
                    }
                world.getBlockAt(102, 100, 100).setTypeId(54);
                world.getBlockAt(100, 100, 98).setTypeId(50);
                Inventory chest = ((Chest) world.getBlockAt(102, 100, 100).getState()).getInventory();
                chest.setItem(0, new ItemStack(264, 3));
                chest.setItem(1, new ItemStack(264, 5));
                break;
            case "home":
                if (!player.teleport(new Location(world, 100.5, 100, 100.5))) throw new AssertionError("Teleport");
                break;
            case "corner":
                if (player.getItemInHand() == null || player.getItemInHand().getTypeId() != 284)
                    throw new AssertionError("Missing claim kit shovel after restart");
                double position = "first".equals(args[1]) ? 97.5 : 104.5;
                if (!player.teleport(new Location(world, position, 100, position))) throw new AssertionError("Teleport");
                break;
            case "hand":
                int item = Integer.parseInt(args[1]);
                player.setItemInHand(item == 0 ? null : new ItemStack(item, 1));
                break;
            case "build":
                ItemStack hand = player.getItemInHand();
                sender.sendMessage("north=" + world.getBlockAt(100, 100, 98).getTypeId()
                        + " south=" + world.getBlockAt(100, 100, 102).getTypeId()
                        + " held=" + (hand == null || hand.getAmount() == 0 ? 0 : hand.getTypeId()));
                return true;
            case "boundary":
                for (int x = 96; x <= 105; x++)
                    for (int z = 96; z <= 105; z++)
                        if (world.getBlockAt(x, 99, z).getTypeId() != 1 || world.getBlockAt(x, 98, z).getTypeId() != 0)
                            throw new AssertionError("Preview changed terrain at " + x + ",99," + z);
                // Use the same queue as the visualization packets. Chat can arrive first.
                Block barrier = world.getBlockAt(100, 0, 100);
                player.sendBlockChange(barrier.getLocation(), barrier.getTypeId(), barrier.getData());
                return true;
            case "stock":
                sender.sendMessage("player=" + count(player.getInventory()) + " chest="
                        + count(((Chest) world.getBlockAt(102, 100, 100).getState()).getInventory()));
                return true;
            case "physics":
                physics(player, world);
                return true;
            case "quit":
                player.kickPlayer("Probe complete");
                return true;
            default:
                throw new AssertionError("Unknown action " + args[0]);
        }
        sender.sendMessage("verified " + args[0]);
        return true;
    }
}
