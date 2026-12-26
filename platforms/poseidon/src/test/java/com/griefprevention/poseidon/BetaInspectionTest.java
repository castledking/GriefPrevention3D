package com.griefprevention.poseidon;

import com.griefprevention.protection.BlockPoint;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiPredicate;

import static org.junit.jupiter.api.Assertions.*;

class BetaInspectionTest
{
    private final Map<BlockPoint, Material> blocks = new HashMap<>();
    private final List<BlockPoint> reads = new ArrayList<>();
    private BiPredicate<Integer, Integer> loaded = (x, z) -> true;
    private final World world = (World) Proxy.newProxyInstance(World.class.getClassLoader(),
            new Class<?>[]{World.class}, (proxy, method, args) -> {
                switch (method.getName())
                {
                    case "isChunkLoaded": return loaded.test((int) args[0], (int) args[1]);
                    case "getBlockTypeIdAt":
                        BlockPoint point = new BlockPoint((int) args[0], (int) args[1], (int) args[2]);
                        assertTrue(point.y() >= 0 && point.y() < 128, "Read outside Beta height at " + point);
                        assertTrue(loaded.test(Math.floorDiv(point.x(), 16), Math.floorDiv(point.z(), 16)),
                                "Read inside unloaded chunk at " + point);
                        reads.add(point);
                        return blocks.getOrDefault(point, Material.AIR).getId();
                    default: throw new AssertionError("Unexpected world access: " + method);
                }
            });

    private void assertTarget(BlockPoint expected, Location eye, int distance)
    {
        Location hit = BetaInspection.target(eye, distance);
        assertNotNull(hit);
        assertSame(world, hit.getWorld());
        assertEquals(expected, new BlockPoint(hit.getBlockX(), hit.getBlockY(), hit.getBlockZ()));
    }

    @Test
    void defaultReachIncludesTheFaceAtExactlyOneHundredBlocks(@TempDir Path data) throws IOException
    {
        int reach = BetaSettings.load(data).distance;
        assertEquals(100, reach);
        Location eye = new Location(world, 1.5, 64.5, 0, 0, 0);
        BlockPoint edge = new BlockPoint(1, 64, 100);
        blocks.put(edge, Material.STONE);
        blocks.put(new BlockPoint(1, 64, 101), Material.STONE);
        assertTarget(edge, eye, reach);
        blocks.remove(edge);
        reads.clear();
        assertNull(BetaInspection.target(eye, reach));
        assertEquals(101, reads.size());
        assertEquals(edge, reads.get(100));
    }

    @Test
    void passesThroughToolTransparentMaterialsAndStopsAtFirstObstruction()
    {
        Material[] transparent = {Material.AIR, Material.WATER, Material.STATIONARY_WATER, Material.LAVA,
                Material.STATIONARY_LAVA, Material.LONG_GRASS, Material.DEAD_BUSH, Material.FIRE, Material.SNOW};
        for (int z = 0; z < transparent.length; z++) blocks.put(new BlockPoint(3, 64, z), transparent[z]);
        BlockPoint glass = new BlockPoint(3, 64, transparent.length);
        blocks.put(glass, Material.GLASS);
        blocks.put(new BlockPoint(3, 64, transparent.length + 1), Material.STONE);
        assertTarget(glass, new Location(world, 3.5, 64.5, 0.5, 0, 0), 20);
        assertEquals(transparent.length + 1, reads.size());
        assertEquals(glass, reads.get(reads.size() - 1));
    }

    @Test
    void diagonalReachUsesDistanceAlongTheRayFromTheFractionalEyePosition()
    {
        Location eye = new Location(world, 0.75, 64.5, 0.25, -45, 0);
        blocks.put(new BlockPoint(0, 64, 1), Material.STONE); // The ray crosses x=1 before z=1.
        BlockPoint hit = new BlockPoint(4, 64, 3);
        blocks.put(hit, Material.STONE);
        assertNull(BetaInspection.target(eye, 4));
        assertTarget(hit, eye, 5);
    }

    @Test
    void dueNorthOnAChunkBoundaryStaysInTheStartingColumn()
    {
        Location eye = new Location(world, 16, 64.5, 0.5, 180, 0);
        BlockPoint hit = new BlockPoint(16, 64, -1);
        blocks.put(hit, Material.STONE);
        blocks.put(new BlockPoint(15, 64, -1), Material.STONE);
        assertTarget(hit, eye, 2);
        assertEquals(Arrays.asList(new BlockPoint(16, 64, 0), hit), reads);
    }

    @Test
    void exactDiagonalCrossesBothFacesTogetherWithoutHittingEitherSideBlock()
    {
        Location eye = new Location(world, 0.5, 64.5, 0.5, -45, 0);
        BlockPoint hit = new BlockPoint(1, 64, 1);
        blocks.put(hit, Material.STONE);
        blocks.put(new BlockPoint(0, 64, 1), Material.STONE);
        blocks.put(new BlockPoint(1, 64, 0), Material.STONE);
        assertTarget(hit, eye, 2);
        assertEquals(Arrays.asList(new BlockPoint(0, 64, 0), hit), reads);
    }

    @Test
    void steepPitchTraversesBothVerticalAndHorizontalFaces()
    {
        Location eye = new Location(world, 0.5, 70.75, 0.75, 0, 80);
        blocks.put(new BlockPoint(0, 67, 0), Material.STONE);
        BlockPoint hit = new BlockPoint(0, 65, 1);
        blocks.put(hit, Material.STONE);
        assertTarget(hit, eye, 5);
    }

    @Test
    void negativeCoordinatesAreFlooredBeforeSteppingWest()
    {
        Location eye = new Location(world, -0.25, 60.8, -15.25, 90, 0);
        BlockPoint hit = new BlockPoint(-3, 60, -16);
        blocks.put(hit, Material.STONE);
        assertTarget(hit, eye, 2);
        assertEquals(Arrays.asList(new BlockPoint(-1, 60, -16), new BlockPoint(-2, 60, -16), hit), reads);
    }

    @Test
    void stopsAtBothWorldHeightLimits()
    {
        assertNull(BetaInspection.target(new Location(world, 0.5, 128, 0.5, 0, 90), 10));
        assertNull(BetaInspection.target(new Location(world, 0.5, -0.1, 0.5, 0, -90), 10));
        assertTrue(reads.isEmpty());
        assertNull(BetaInspection.target(new Location(world, 0.5, 127.75, 0.5, 0, -90), 10));
        assertNull(BetaInspection.target(new Location(world, 0.5, 0.25, 0.5, 0, 90), 10));
        assertEquals(Arrays.asList(new BlockPoint(0, 127, 0), new BlockPoint(0, 0, 0)), reads);
    }

    @Test
    void neverReadsOrSkipsAcrossAnUnloadedChunk()
    {
        loaded = (x, z) -> (x == -1 || x == -3) && z == -1;
        blocks.put(new BlockPoint(-33, 64, -1), Material.STONE);
        assertNull(BetaInspection.target(new Location(world, -16.5, 64.5, -0.5, 90, 0), 40));
        assertTrue(reads.isEmpty());
        assertNull(BetaInspection.target(new Location(world, -14.25, 64.5, -0.5, 90, 0), 40));
        assertEquals(Arrays.asList(new BlockPoint(-15, 64, -1), new BlockPoint(-16, 64, -1)), reads);
    }
}
