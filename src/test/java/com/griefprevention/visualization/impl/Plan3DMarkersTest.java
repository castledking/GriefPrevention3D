package com.griefprevention.visualization.impl;

import com.griefprevention.util.IntVector;
import me.ryanhamshire.GriefPrevention.util.BoundingBox;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Plan3DMarkersTest
{
    private final Set<IntVector> corners = new LinkedHashSet<>();
    private final Set<IntVector> sides = new LinkedHashSet<>();

    private void plan(int x1, int y1, int z1, int x2, int y2, int z2)
    {
        FakeBlockVisualization.plan3DMarkers(new BoundingBox(x1, y1, z1, x2, y2, z2), -64, 319, corners, sides);
    }

    @Test
    void everyCornerHasAMarkerAlongAllThreeAxes()
    {
        plan(0, 60, 0, 9, 69, 9);

        assertEquals(8, corners.size());
        assertEquals(24, sides.size());
        for (IntVector corner : corners)
        {
            int x = corner.x() == 0 ? 1 : 8;
            int y = corner.y() == 60 ? 61 : 68;
            int z = corner.z() == 0 ? 1 : 8;
            assertTrue(sides.contains(new IntVector(x, corner.y(), corner.z())), "along x at " + corner);
            assertTrue(sides.contains(new IntVector(corner.x(), y, corner.z())), "along y at " + corner);
            assertTrue(sides.contains(new IntVector(corner.x(), corner.y(), z)), "along z at " + corner);
        }
    }

    @Test
    void threeLayersShareOneVerticalMarkerPerCorner()
    {
        plan(0, 60, 0, 9, 62, 9);

        assertEquals(4, sides.stream().filter(side -> side.y() == 61).count());
    }

    @Test
    void twoLayersHaveNoRoomForVerticalMarkers()
    {
        plan(0, 60, 0, 9, 61, 9);

        assertEquals(8, corners.size());
        assertEquals(16, sides.size());
        assertTrue(sides.stream().noneMatch(side -> side.x() % 9 == 0 && side.z() % 9 == 0));
    }

    @Test
    void cornersWinWhereMarkersMeet()
    {
        plan(5, 60, 5, 5, 60, 5);

        assertEquals(Collections.singleton(new IntVector(5, 60, 5)), corners);
        assertTrue(sides.isEmpty());

        corners.clear();
        plan(0, 60, 0, 1, 64, 2);
        Set<IntVector> both = new HashSet<>(sides);
        both.retainAll(corners);
        assertTrue(both.isEmpty());
        assertFalse(sides.isEmpty());
    }
}
