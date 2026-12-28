package com.griefprevention.tests;

import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import me.ryanhamshire.GriefPrevention.PistonMode;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;

import java.util.HashMap;
import java.util.Map;

/** Drive actual redstone and fluid ticks at the floor and ceiling of a saved 3D claim. */
final class LegacyVerticalProbe implements Listener {
    private final LegacyProtectionProbe probe;
    private final GriefPrevention gp;
    private final World world;
    private final PistonMode previous;
    private final Map<Block, Boolean> pushes = new HashMap<>();
    private final Map<Block, Boolean> pulls = new HashMap<>();
    private final Map<Block, Boolean> flows = new HashMap<>();
    private final Map<Block, BlockFace> pistons = new HashMap<>();
    private final Map<Block, Material> liquids = new HashMap<>();
    private int failures;

    LegacyVerticalProbe(LegacyProtectionProbe probe, GriefPrevention gp, World world) {
        this.probe = probe;
        this.gp = gp;
        this.world = world;
        previous = gp.config_pistonMovement;
    }

    void start() {
        // From each side test a move wholly inside, across the boundary and wholly outside.
        for (int x : new int[]{5, 8}) {
            for (int y : new int[]{84, 88, 92}) pistons.put(world.getBlockAt(x, y, 20), BlockFace.DOWN);
            for (int y : new int[]{82, 78, 74}) pistons.put(world.getBlockAt(x, y, 23), BlockFace.UP);
            pistons.put(world.getBlockAt(x, 88, 32), BlockFace.DOWN);
        }
        for (int y : new int[]{80, 83, 87, 91}) {
            liquids.put(world.getBlockAt(5, y, 27), Material.WATER);
            liquids.put(world.getBlockAt(10, y, 27), Material.LAVA);
        }

        // A second player owns the space immediately above the southern half of the ceiling.
        liquids.put(world.getBlockAt(5, 87, 36), Material.WATER);
        liquids.put(world.getBlockAt(10, 87, 36), Material.LAVA);
        Claim claim = gp.dataStore.getClaimAt(world.getBlockAt(5, 80, 20).getLocation(), false, null);
        Claim stacked = gp.dataStore.getClaimAt(world.getBlockAt(5, 87, 32).getLocation(), false, null);
        if (claim == null || !claim.is3D() || claim.parent != null) throw new AssertionError("Missing bounded claim");
        if (stacked == null || !stacked.is3D() || stacked.parent != null || stacked.getOwnerID().equals(claim.getOwnerID()))
            throw new AssertionError("Missing separately owned upper claim");
        for (Block piston : pistons.keySet()) {
            for (int i = 0; i <= 2; i++) verifyClaim(piston.getRelative(pistons.get(piston), i), claim, stacked);
        }
        for (Block source : liquids.keySet()) {
            verifyClaim(source, claim, stacked);
            verifyClaim(source.getRelative(BlockFace.DOWN), claim, stacked);
        }

        probe.getServer().getPluginManager().registerEvents(this, probe);
        gp.config_pistonMovement = PistonMode.EVERYWHERE_SIMPLE;
        for (Block piston : pistons.keySet()) {
            BlockFace face = pistons.get(piston);
            // X 5 pushes a stone. X 8 extends into air before a stone is placed for the pull.
            if (piston.getX() == 5) piston.getRelative(face).setType(Material.STONE);
            piston.setTypeIdAndData(Material.PISTON_STICKY_BASE.getId(), (byte) (face == BlockFace.UP ? 1 : 0), false);
            piston.getRelative(face.getOppositeFace()).setType(Material.REDSTONE_BLOCK);
        }
        for (Block source : liquids.keySet()) {
            // A two-block shaft keeps the wilderness and same-claim controls contained.
            for (BlockFace side : new BlockFace[]{BlockFace.NORTH, BlockFace.SOUTH, BlockFace.WEST, BlockFace.EAST}) {
                source.getRelative(side).setType(Material.STONE);
                source.getRelative(side).getRelative(BlockFace.DOWN).setType(Material.STONE);
            }
            source.getRelative(BlockFace.DOWN, 2).setType(Material.STONE);
            source.setType(liquids.get(source));
        }
        probe.getServer().getScheduler().scheduleSyncDelayedTask(probe, this::retract, 10L);
    }

    private void verifyClaim(Block block, Claim claim, Claim stacked) {
        Claim expected = block.getY() >= 80 && block.getY() <= 86 ? claim : null;
        if (block.getZ() >= 30 && block.getY() >= 87) expected = stacked;
        if (gp.dataStore.getClaimAt(block.getLocation(), false, null) != expected)
            throw new AssertionError("Wrong claim at " + block);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void extend(BlockPistonExtendEvent event) {
        if (pistons.containsKey(event.getBlock())) pushes.put(event.getBlock(), event.isCancelled());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void retract(BlockPistonRetractEvent event) {
        if (pistons.containsKey(event.getBlock())) pulls.put(event.getBlock(), event.isCancelled());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void flow(BlockFromToEvent event) {
        if (event.getFace() == BlockFace.DOWN && liquids.containsKey(event.getBlock()))
            flows.put(event.getBlock(), event.isCancelled());
    }

    private void retract() {
        for (Block piston : pistons.keySet()) {
            BlockFace face = pistons.get(piston);
            if (piston.getX() == 5) {
                verifyPiston(piston, face, false);
                continue;
            }
            if (!Boolean.FALSE.equals(pushes.get(piston)) || piston.getRelative(face).getType() != Material.PISTON_EXTENSION)
                throw new AssertionError("Empty extension failed at " + piston);
            piston.getRelative(face, 2).setType(Material.STONE);
            piston.getRelative(face.getOppositeFace()).setType(Material.AIR);
        }
        // Lava schedules its first tick later than water.
        probe.getServer().getScheduler().scheduleSyncDelayedTask(probe, this::finish, 34L);
    }

    private void verifyPiston(Block piston, BlockFace face, boolean pulling) {
        boolean blocked = piston.getY() == 88 || piston.getY() == 78;
        Boolean cancelled = (pulling ? pulls : pushes).get(piston);
        Material near = piston.getRelative(face).getType();
        Material far = piston.getRelative(face, 2).getType();
        boolean stoneAtEnd = pulling ? blocked : !blocked;
        probe.getLogger().info("GP3D_VERTICAL " + (pulling ? "pull" : "push") + " y=" + piston.getY() + " z=" + piston.getZ()
                + " cancelled=" + cancelled + " near=" + near + " far=" + far);
        if (!Boolean.valueOf(blocked).equals(cancelled) || near != (stoneAtEnd ? Material.PISTON_EXTENSION : Material.STONE)
                || far != (stoneAtEnd ? Material.STONE : Material.AIR)) failures++;
    }

    private void finish() {
        HandlerList.unregisterAll(this);
        gp.config_pistonMovement = previous;
        for (Block piston : pistons.keySet()) {
            BlockFace face = pistons.get(piston);
            if (piston.getX() == 8) verifyPiston(piston, face, true);
            for (int i = -1; i <= 2; i++) piston.getRelative(face, i).setTypeId(Material.AIR.getId(), false);
        }
        for (Block source : liquids.keySet()) {
            boolean blocked = source.getY() == 87;
            Block target = source.getRelative(BlockFace.DOWN);
            Material liquid = liquids.get(source);
            Material still = liquid == Material.WATER ? Material.STATIONARY_WATER : Material.STATIONARY_LAVA;
            probe.getLogger().info("GP3D_VERTICAL " + liquid + " y=" + source.getY() + " z=" + source.getZ()
                    + " cancelled=" + flows.get(source) + " target=" + target.getType());
            if (!Boolean.valueOf(blocked).equals(flows.get(source))
                    || (blocked ? !target.isEmpty() : target.getType() != liquid && target.getType() != still)) failures++;
            source.setTypeId(Material.AIR.getId(), false);
            target.setTypeId(Material.AIR.getId(), false);
        }
        if (failures != 0) throw new AssertionError("Unexpected vertical movement results: " + failures);
        probe.getLogger().info("GP3D_PROBE_OK vertical");
    }
}
