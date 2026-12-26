package com.griefprevention.tests;

import me.ryanhamshire.GriefPrevention.GriefPrevention;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockIgniteEvent;

import java.lang.reflect.Method;
import java.util.Random;

/** Stationary lava writes fire directly. Exercise both native tick branches on real blocks. */
final class LegacyLavaProbe implements Listener {
    private final LegacyProtectionProbe probe;
    private final GriefPrevention gp;
    private final World world;
    private Block source, target;
    private int denied, allowed, failures;

    LegacyLavaProbe(LegacyProtectionProbe probe, GriefPrevention gp, World world) {
        this.probe = probe;
        this.gp = gp;
        this.world = world;
    }

    void run() {
        boolean spread = gp.config_fireSpreads;
        boolean inClaims = gp.config_claims_firespreads;
        String rule = world.getGameRuleValue("doFireTick");
        probe.getServer().getPluginManager().registerEvents(this, probe);
        try {
            world.setGameRuleValue("doFireTick", "true");
            for (int steps = 0; steps <= 1; steps++) {
                gp.config_fireSpreads = false;
                gp.config_claims_firespreads = true;
                check(steps, 1, false);
                gp.config_fireSpreads = true;
                gp.config_claims_firespreads = false;
                check(steps, 1, true);
                check(steps, 2, false);
                check(steps, 5, false);
                gp.config_claims_firespreads = true;
                check(steps, 5, true);
                check(steps, 2, false);
            }
            if (failures > 0) throw new AssertionError("Unexpected stationary lava results: " + failures);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("Stationary lava tick", failure);
        } finally {
            HandlerList.unregisterAll(this);
            gp.config_fireSpreads = spread;
            gp.config_claims_firespreads = inClaims;
            world.setGameRuleValue("doFireTick", rule);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onIgnite(BlockIgniteEvent event) {
        if (event.getCause() != BlockIgniteEvent.IgniteCause.LAVA || !event.getBlock().equals(target)
                || !source.equals(event.getIgnitingBlock())) return;
        if (event.isCancelled()) denied++;
        else allowed++;
    }

    private void check(int steps, int x, boolean burns) throws ReflectiveOperationException {
        source = world.getBlockAt(x, 68, 9);
        target = source.getRelative(1, 1, 0);
        Block fuel = target.getRelative(0, -1, 0);
        if ((gp.dataStore.getClaimAt(source.getLocation(), false, null) != null) != (x >= 3)
                || (gp.dataStore.getClaimAt(target.getLocation(), false, null) != null) != (x + 1 >= 3))
            throw new AssertionError("Expected claim edge at x=3");
        try {
            fuel.setType(Material.WOOD);
            source.setType(Material.STATIONARY_LAVA);
            denied = allowed = 0;
            tick(steps);
            probe.getLogger().info("GP3D_LAVA steps=" + steps + " x=" + x + " global=" + gp.config_fireSpreads
                    + " claims=" + gp.config_claims_firespreads + " denied=" + denied + " allowed=" + allowed
                    + " target=" + target.getType() + " expectedFire=" + burns);
            if (burns ? allowed == 0 || denied != 0 || target.getType() != Material.FIRE
                    : denied == 0 || allowed != 0 || target.getType() != Material.AIR)
                failures++;
        } finally {
            source.setType(Material.AIR);
            target.setType(Material.AIR);
            fuel.setType(Material.AIR);
        }
    }

    private void tick(int steps) throws ReflectiveOperationException {
        // CraftBukkit uses its own method names, hybrids use Forge's SRG names.
        Object handle = world.getClass().getMethod("getHandle").invoke(world);
        Class<?> type = handle.getClass();
        boolean forge = type.getName().startsWith("net.minecraft.world.");
        Class<?> level = type.getClassLoader().loadClass(
                forge ? "net.minecraft.world.World" : "net.minecraft.server.v1_7_R4.World");
        int x = source.getX(), y = source.getY(), z = source.getZ();
        Object lava = level.getMethod(forge ? "func_147439_a" : "getType", int.class, int.class, int.class)
                .invoke(handle, x, y, z);
        Method update = lava.getClass().getMethod(forge ? "func_149674_a" : "a",
                level, int.class, int.class, int.class, Random.class);
        // nextInt(3) rolls 0,2,1,2,1,2,1 for three flat attempts, or 1,2,1 for a single
        // upward step. Each (2,1) offset points east. Thermos cannot remap a capturing subclass.
        update.invoke(lava, handle, x, y, z, new Random(steps == 0 ? 1261L : 39L));
    }
}
