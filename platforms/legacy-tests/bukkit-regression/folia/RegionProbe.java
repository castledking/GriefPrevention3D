package gp3d.test;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.plugin.java.JavaPlugin;
import me.ryanhamshire.GriefPrevention.events.TrustChangedEvent;
import me.ryanhamshire.GriefPrevention.events.ClaimResizeEvent;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Observe Folia ownership from each player's scheduler without changing game state. */
public final class RegionProbe extends JavaPlugin implements Listener {
    private volatile Gate gate;

    @Override
    public void onEnable() {
        Bukkit.getPluginManager().registerEvents(this, this);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof ConsoleCommandSender) || args.length < 1 || args.length > 2) return false;
        Player owner = Bukkit.getPlayerExact("GpLandOwner");
        Player guest = Bukkit.getPlayerExact("GpGuestTest");
        if (owner == null || guest == null) return false;
        if (args.length == 2) {
            gate = new Gate(args[0], args[1], owner, guest);
            getLogger().info(args[0] + " armed " + args[1]);
            return true;
        }
        observe(args[0], owner, guest);
        observe(args[0], guest, owner);
        return true;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCommandStart(PlayerCommandPreprocessEvent event) {
        Gate current = gate;
        if (current != null && event.getMessage().split(" ", 2)[0].equals(current.action)) {
            current.arrive(event.getPlayer(), null);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTrust(TrustChangedEvent event) {
        Gate current = gate;
        if (current != null && (current.action.equals(event.isGiven() ? "grant" : "revoke")
                || current.action.equals("revoke-first"))
                && event.getClaims().size() == 1) {
            if (current.arrive(event.getChanger(), event.getClaims().iterator().next().getID())
                    && current.action.equals("revoke-first")) {
                current.finishFirst(!event.isGiven(), event.getChanger(), "revoke returned before grant");
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onResize(ClaimResizeEvent event) {
        Gate current = gate;
        if (current == null || !current.action.equals("resize") || !(event.getModifier() instanceof Player player)) return;
        if (current.arrive(player, event.getFrom().getID())) {
            current.finishFirst(player == current.owner, player, "owner resize returned before staff");
        }
    }

    // Disposable test server only. Never wait on a claim-created event inside the datastore lock.
    private final class Gate {
        final String sample, action;
        final Player owner, guest;
        final CountDownLatch ready = new CountDownLatch(2);
        final CountDownLatch finished = new CountDownLatch(1);
        final Set<Long> threads = ConcurrentHashMap.newKeySet();
        final Set<Long> claims = ConcurrentHashMap.newKeySet();

        Gate(String sample, String action, Player owner, Player guest) {
            this.sample = sample;
            this.action = action;
            this.owner = owner;
            this.guest = guest;
        }

        boolean arrive(Player player, Long claim) {
            if (ready.getCount() == 0 || (player != owner && player != guest)) return false;
            Player other = player == owner ? guest : owner;
            if (!Bukkit.isOwnedByCurrentRegion(player) || Bukkit.isOwnedByCurrentRegion(other)) return false;
            threads.add(Thread.currentThread().threadId());
            if (claim != null) claims.add(claim);
            ready.countDown();
            try {
                if (ready.await(1, TimeUnit.SECONDS) && threads.size() == 2) {
                    getLogger().info(sample + " " + player.getName() + " threads=2 claims=" + claims.size());
                    return true;
                } else {
                    getLogger().warning(sample + " did not meet on separate threads");
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            return false;
        }

        // Wait in one region's pre-change event until the other command returns.
        void finishFirst(boolean first, Player player, String result) {
            if (first) {
                player.getScheduler().run(RegionProbe.this, task -> finished.countDown(), null);
                return;
            }
            try {
                if (finished.await(1, TimeUnit.SECONDS)) getLogger().info(sample + " " + result);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void observe(String sample, Player player, Player other) {
        player.getScheduler().run(this, task -> {
            boolean selfOwned = Bukkit.isOwnedByCurrentRegion(player);
            boolean otherOwned = Bukkit.isOwnedByCurrentRegion(other);
            getLogger().info(sample + " " + player.getName() + " self=" + selfOwned + " other=" + otherOwned);
        }, null);
    }
}
