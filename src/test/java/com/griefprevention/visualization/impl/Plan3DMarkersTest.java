package com.griefprevention.visualization.impl;

import com.griefprevention.geometry.OrthogonalPoint2i;
import com.griefprevention.geometry.OrthogonalPolygon;
import com.griefprevention.util.IntVector;
import me.ryanhamshire.GriefPrevention.util.BoundingBox;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.Arrays;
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
    void bothShapedFacesFollowTheConcaveOutlineAndItsVerticalEdges()
    {
        OrthogonalPolygon polygon = OrthogonalPolygon.fromClosedPath(Arrays.asList(
                new OrthogonalPoint2i(0, 0), new OrthogonalPoint2i(4, 0), new OrthogonalPoint2i(4, 4),
                new OrthogonalPoint2i(10, 4), new OrthogonalPoint2i(10, 10), new OrthogonalPoint2i(0, 10),
                new OrthogonalPoint2i(0, 0)));
        FakeBlockVisualization.planShaped3DMarkers(new BoundingBox(0, -5, 0, 10, 2, 10), polygon, corners, sides);
        assertEquals(12, corners.size());
        assertEquals(36, sides.size());
        for (int y : new int[] {-5, 2})
        {
            assertTrue(corners.contains(new IntVector(4, y, 4)));
            assertTrue(sides.contains(new IntVector(4, y, 3)));
            assertTrue(sides.contains(new IntVector(5, y, 4)));
            assertTrue(sides.contains(new IntVector(4, y == -5 ? -4 : 1, 4)));
            assertFalse(corners.contains(new IntVector(10, y, 0)));
        }
        assertTrue(sides.stream().allMatch(side -> polygon.containsCell(side.x(), side.z())));

        corners.clear();
        sides.clear();
        FakeBlockVisualization.planShaped3DMarkers(new BoundingBox(0, 8, 0, 10, 8, 10), polygon, corners, sides);
        assertEquals(6, corners.size());
        assertEquals(12, sides.size());
        assertTrue(sides.stream().allMatch(side -> side.y() == 8));
        assertTrue(Collections.disjoint(sides, corners));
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
