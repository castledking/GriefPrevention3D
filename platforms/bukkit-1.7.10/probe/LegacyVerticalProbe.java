package com.griefprevention.tests;

import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import me.ryanhamshire.GriefPrevention.PistonMode;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.inventory.ItemStack;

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
    private final Map<Block, Material> drops = new HashMap<>();
    private Claim lower, upper;
    private String phase;
    private PistonMode mode;
    private int failures;

    LegacyVerticalProbe(LegacyProtectionProbe probe, GriefPrevention gp, World world) {
        this.probe = probe;
        this.gp = gp;
        this.world = world;
        previous = gp.config_pistonMovement;
    }

    void start(String phase) {
        this.phase = phase;
        if (previous != PistonMode.CLAIMS_ONLY || !gp.config_pistonExplosionSound)
            throw new AssertionError("Expected default piston settings");
        mode = "vertical".equals(phase) ? PistonMode.EVERYWHERE_SIMPLE
                : "precise".equals(phase) ? PistonMode.EVERYWHERE : previous;

        // From each side test a move wholly inside, across the boundary and wholly outside.
        for (int x : new int[]{5, 8}) {
            for (int y : new int[]{84, 88, 92}) pistons.put(world.getBlockAt(x, y, 20), BlockFace.DOWN);
            for (int y : new int[]{82, 78, 74}) pistons.put(world.getBlockAt(x, y, 23), BlockFace.UP);
            pistons.put(world.getBlockAt(x, 88, 32), BlockFace.DOWN);
            if (mode != PistonMode.EVERYWHERE_SIMPLE) {
                // The lower claim borders wilderness at Z 25 and the upper claim at Z 39.
                pistons.put(world.getBlockAt(x, 85, 25), BlockFace.UP);
                pistons.put(world.getBlockAt(x, 85, 39), BlockFace.UP);
            }
        }
        if (mode != PistonMode.EVERYWHERE_SIMPLE) {
            // Empty heads at the shared face must stop without destroying the base.
            // Compare against empty extensions wholly inside and wholly outside.
            pistons.put(world.getBlockAt(12, 86, 39), BlockFace.UP);
            pistons.put(world.getBlockAt(12, 87, 32), BlockFace.DOWN);
            pistons.put(world.getBlockAt(12, 84, 20), BlockFace.DOWN);
            pistons.put(world.getBlockAt(12, 74, 23), BlockFace.UP);
        } else {
            // Fluids are independent of piston mode. Run their slower ticks only once per boot.
            for (int y : new int[]{80, 83, 87, 91}) {
                liquids.put(world.getBlockAt(5, y, 27), Material.WATER);
                liquids.put(world.getBlockAt(10, y, 27), Material.LAVA);
            }
            liquids.put(world.getBlockAt(5, 87, 36), Material.WATER);
            liquids.put(world.getBlockAt(10, 87, 36), Material.LAVA);
        }

        lower = gp.dataStore.getClaimAt(world.getBlockAt(5, 80, 20).getLocation(), false, null);
        upper = gp.dataStore.getClaimAt(world.getBlockAt(5, 87, 32).getLocation(), false, null);
        if (lower == null || !lower.is3D() || lower.parent != null) throw new AssertionError("Missing bounded claim");
        if (upper == null || !upper.is3D() || upper.parent != null || upper.getOwnerID().equals(lower.getOwnerID()))
            throw new AssertionError("Missing separately owned upper claim");
        for (Block piston : pistons.keySet()) {
            for (int i = 0; i <= 2; i++) verifyClaim(piston.getRelative(pistons.get(piston), i));
        }
        for (Block source : liquids.keySet()) {
            verifyClaim(source);
            verifyClaim(source.getRelative(BlockFace.DOWN));
        }

        probe.getServer().getPluginManager().registerEvents(this, probe);
        gp.config_pistonMovement = mode;
        for (Block piston : pistons.keySet()) {
            BlockFace face = pistons.get(piston);
            // X 5 pushes a stone. X 8 extends into air before a stone is placed for the pull.
            if (piston.getX() == 5) piston.getRelative(face).setType(Material.STONE);
            piston.setTypeIdAndData(baseType(piston).getId(), (byte) (face == BlockFace.UP ? 1 : 0), false);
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

    private Claim expectedClaim(Block block) {
        int y = block.getY();
        if (y >= 80 && y <= 86) return lower;
        return block.getZ() >= 30 && y >= 87 && y <= 95 ? upper : null;
    }

    private void verifyClaim(Block block) {
        if (gp.dataStore.getClaimAt(block.getLocation(), false, null) != expectedClaim(block))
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

    private Material baseType(Block piston) {
        return piston.getX() != 8 && mode != PistonMode.EVERYWHERE_SIMPLE
                ? Material.PISTON_BASE : Material.PISTON_STICKY_BASE;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void drop(ItemSpawnEvent event) {
        Block base = event.getLocation().getBlock();
        if (!pistons.containsKey(base)) return;
        ItemStack item = event.getEntity().getItemStack();
        if (item.getType() != Material.PISTON_BASE && item.getType() != Material.PISTON_STICKY_BASE) return;
        if (event.isCancelled() || item.getAmount() != 1 || drops.put(base, item.getType()) != null) failures++;
    }

    private boolean attemptsPull(Block piston) {
        // Default mode disallows even an empty extension from wilderness.
        // Never count a piston that could not extend as a tested retraction.
        return piston.getX() == 8 && !(mode == PistonMode.CLAIMS_ONLY && expectedClaim(piston) == null);
    }

    private void retract() {
        for (Block piston : pistons.keySet()) {
            BlockFace face = pistons.get(piston);
            if (!attemptsPull(piston)) {
                verifyPiston(piston, face);
                continue;
            }
            if (!Boolean.FALSE.equals(pushes.get(piston)) || piston.getRelative(face).getType() != Material.PISTON_EXTENSION)
                throw new AssertionError("Empty extension failed at " + piston);
            piston.getRelative(face, 2).setType(Material.STONE);
            piston.getRelative(face.getOppositeFace()).setType(Material.AIR);
        }
        // Lava schedules its first tick later than water.
        probe.getServer().getScheduler().scheduleSyncDelayedTask(probe, this::finish, liquids.isEmpty() ? 10L : 34L);
    }

    private void verifyPiston(Block piston, BlockFace face) {
        boolean pulling = attemptsPull(piston);
        boolean empty = !pulling && piston.getX() != 5;
        // Every stone lane keeps the head in the same region as the base.
        // Only the far stone (or the head in an empty lane) can cross a boundary.
        Claim base = expectedClaim(piston);
        Claim end = expectedClaim(piston.getRelative(face, empty ? 1 : 2));
        boolean blocked = mode == PistonMode.CLAIMS_ONLY ? base == null || end != base : end != null && end != base;
        boolean removed = blocked && !empty && mode == PistonMode.EVERYWHERE;
        Boolean cancelled = (pulling ? pulls : pushes).get(piston);
        Material near = piston.getRelative(face).getType();
        Material far = piston.getRelative(face, 2).getType();
        boolean stoneAtEnd = !empty && (pulling == blocked);
        Material expectedNear = stoneAtEnd ? Material.PISTON_EXTENSION : Material.STONE;
        if (removed && pulling) expectedNear = Material.AIR;
        if (empty) expectedNear = blocked ? Material.AIR : Material.PISTON_EXTENSION;
        String label = mode == PistonMode.EVERYWHERE_SIMPLE ? "GP3D_VERTICAL " : "GP3D_PISTON " + mode + " ";
        probe.getLogger().info(label + (empty ? "empty" : pulling ? "pull" : "push")
                + " y=" + piston.getY() + " z=" + piston.getZ() + " cancelled=" + cancelled
                + " near=" + near + " far=" + far + (mode == PistonMode.EVERYWHERE_SIMPLE ? ""
                : " x=" + piston.getX() + " base=" + piston.getType() + " drop=" + drops.get(piston)));
        if (!Boolean.valueOf(blocked).equals(cancelled) || near != expectedNear
                || far != (stoneAtEnd ? Material.STONE : Material.AIR)
                || piston.getType() != (removed ? Material.AIR : baseType(piston))
                || drops.get(piston) != (removed ? baseType(piston) : null)) failures++;
    }

    private void verifyDrops() {
        // Dropped items can merge. Count the final stacks as well as each spawn.
        int regular = 0, sticky = 0;
        for (Entity entity : world.getEntities()) {
            if (!(entity instanceof Item)) continue;
            ItemStack item = ((Item) entity).getItemStack();
            if (item.getType() == Material.PISTON_BASE) regular += item.getAmount();
            else if (item.getType() == Material.PISTON_STICKY_BASE) sticky += item.getAmount();
            else continue;
            entity.remove();
        }
        int expected = mode == PistonMode.EVERYWHERE ? 4 : 0;
        probe.getLogger().info("GP3D_DROPS " + mode + " regular=" + regular + " sticky=" + sticky);
        if (regular != expected || sticky != expected || drops.size() != 2 * expected) failures++;
    }

    private void finish() {
        HandlerList.unregisterAll(this);
        gp.config_pistonMovement = previous;
        for (Block piston : pistons.keySet()) {
            BlockFace face = pistons.get(piston);
            if (attemptsPull(piston)) verifyPiston(piston, face);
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
        verifyDrops();
        if (failures != 0) throw new AssertionError("Unexpected vertical movement results: " + failures);
        probe.getLogger().info("GP3D_PROBE_OK " + phase);
    }
}
