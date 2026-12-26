package com.griefprevention.tests;

import me.ryanhamshire.GriefPrevention.GriefPrevention;
import org.bukkit.Difficulty;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockIgniteEvent;

import java.util.HashSet;
import java.util.Set;

/** Exercise lightning fire independently of the pig conversion fixture. */
final class LegacyIgnitionProbe implements Listener {
    private final LegacyProtectionProbe probe;
    private final World world;
    private final String fireTick;
    private final Difficulty difficulty;
    private final Block claimed, wilderness;
    private final Set<Block> denied = new HashSet<>();
    private final Set<Block> allowed = new HashSet<>();

    LegacyIgnitionProbe(LegacyProtectionProbe probe, GriefPrevention gp, World world) {
        this.probe = probe;
        this.world = world;
        fireTick = world.getGameRuleValue("doFireTick");
        difficulty = world.getDifficulty();
        claimed = world.getBlockAt(3, 24, 10);
        wilderness = world.getBlockAt(2, 40, 10);
        if (gp.dataStore.getClaimAt(claimed.getLocation(), false, null) == null
                || gp.dataStore.getClaimAt(wilderness.getLocation(), false, null) != null
                || gp.dataStore.getClaimAt(wilderness.getRelative(1, 0, 0).getLocation(), false, null) == null)
            throw new AssertionError("Expected claim edge at x=3");
    }

    void start() {
        probe.getServer().getPluginManager().registerEvents(this, probe);
        try {
            world.setGameRuleValue("doFireTick", "true");
            world.setDifficulty(Difficulty.NORMAL);
            claimed.getRelative(0, -1, 0).setType(Material.NETHERRACK);
            wilderness.getRelative(0, -1, 0).setType(Material.NETHERRACK);
            world.strikeLightning(center(claimed));
            world.strikeLightning(center(wilderness));
            verifyCenters("initial");
            // A second fire at this spot must be from a later flash.
            wilderness.setType(Material.AIR);
            allowed.clear();
            denied.clear();
            probe.getServer().getScheduler().scheduleSyncDelayedTask(probe, this::later, 40L);
        } catch (RuntimeException | AssertionError failure) {
            cleanup();
            throw failure;
        }
    }

    private Location center(Block block) {
        return block.getLocation().add(0.5, 0, 0.5);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onIgnite(BlockIgniteEvent event) {
        if (event.getCause() != BlockIgniteEvent.IgniteCause.LIGHTNING) return;
        Block block = event.getBlock();
        if (block.getWorld() != world || (block.getY() != 24 && block.getY() != 40)) return;
        Block source = event.getIgnitingEntity().getLocation().getBlock();
        if (!source.equals(block.getY() == 24 ? claimed : wilderness)) return;
        (event.isCancelled() ? denied : allowed).add(block);
    }

    private void verifyCenters(String phase) {
        probe.getLogger().info("GP3D_LIGHTNING_FIRE " + phase + " claimed=" + claimed.getType()
                + " wilderness=" + wilderness.getType() + " cancelled=" + denied.contains(claimed)
                + " allowed=" + allowed.contains(wilderness));
        if (!denied.contains(claimed) || allowed.contains(claimed) || claimed.getType() != Material.AIR
                || !allowed.contains(wilderness) || denied.contains(wilderness) || wilderness.getType() != Material.FIRE)
            throw new AssertionError(phase + " lightning fire");
    }

    private void later() {
        try {
            verifyCenters("later");
            verifyOffset();
        } finally {
            cleanup();
        }
        probe.getLogger().info("GP3D_PROBE_OK ignition");
    }

    private void verifyOffset() {
        // Each bolt tries four random offsets during construction. Supply three
        // possible netherrack targets on the claimed side and require a real event.
        for (int z = -1; z <= 1; z++) wilderness.getRelative(1, -1, z).setType(Material.NETHERRACK);
        denied.clear();
        allowed.clear();
        for (int attempt = 1; attempt <= 64; attempt++) {
            world.strikeLightning(center(wilderness)).remove();
            boolean checked = false;
            for (int z = -1; z <= 1; z++) {
                Block target = wilderness.getRelative(1, 0, z);
                if (!denied.contains(target) && !allowed.contains(target)) continue;
                probe.getLogger().info("GP3D_LIGHTNING_FIRE offset attempts=" + attempt + " claimed=" + target.getType()
                        + " cancelled=" + denied.contains(target) + " allowed=" + allowed.contains(target));
                if (!denied.contains(target) || allowed.contains(target) || target.getType() != Material.AIR)
                    throw new AssertionError("Wilderness bolt ignited neighboring claim");
                checked = true;
            }
            if (checked) return;
        }
        throw new AssertionError("No adjacent lightning ignition attempt");
    }

    private void cleanup() {
        HandlerList.unregisterAll(this);
        world.setDifficulty(difficulty);
        world.setGameRuleValue("doFireTick", fireTick);
        for (int y = -1; y <= 0; y++) {
            claimed.getRelative(0, y, 0).setType(Material.AIR);
            wilderness.getRelative(0, y, 0).setType(Material.AIR);
            for (int z = -1; z <= 1; z++) wilderness.getRelative(1, y, z).setType(Material.AIR);
        }
    }
}
