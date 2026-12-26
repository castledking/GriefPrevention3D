package gp3d.test;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/** Observe Folia ownership from each player's scheduler without changing game state. */
public final class RegionProbe extends JavaPlugin {
    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof ConsoleCommandSender) || args.length != 1) return false;
        Player owner = Bukkit.getPlayerExact("GpLandOwner");
        Player guest = Bukkit.getPlayerExact("GpGuestTest");
        if (owner == null || guest == null) return false;
        observe(args[0], owner, guest);
        observe(args[0], guest, owner);
        return true;
    }

    private void observe(String sample, Player player, Player other) {
        player.getScheduler().run(this, task -> {
            boolean selfOwned = Bukkit.isOwnedByCurrentRegion(player);
            boolean otherOwned = Bukkit.isOwnedByCurrentRegion(other);
            getLogger().info(sample + " " + player.getName() + " self=" + selfOwned + " other=" + otherOwned);
        }, null);
    }
}
