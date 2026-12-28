package com.griefprevention.claims.editor;

import com.griefprevention.claims.editor.ScrollResizeGeometry.Face;
import com.griefprevention.geometry.OrthogonalPoint2i;
import com.griefprevention.geometry.OrthogonalPolygon;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;

import static com.griefprevention.claims.editor.ScrollResizeGeometry.*;
import static org.junit.jupiter.api.Assertions.*;

@SuppressWarnings("deprecation")
class ScrollResizeAddonCompatibilityTest {
    private final int[] bounds = {0, 60, 0, 10, 69, 10};

    @Test void cornerSelectionKeepsBothSidesOfThinAxesAndBothHeights() {
        assertEquals(EnumSet.of(Face.WEST, Face.SOUTH), cornerFaces(bounds, 0, 80, 10, false));
        assertEquals(allFaces(true), cornerFaces(bounds, 0, 61, 10, true));
        assertEquals(EnumSet.of(Face.EAST, Face.NORTH, Face.UP, Face.DOWN),
                cornerFaces(bounds, 10, 60, 0, true));
        assertEquals(EnumSet.allOf(Face.class), cornerFaces(new int[]{0, 0, 0, 0, 0, 0}, 0, 0, 0, true));
    }

    @Test void restrictedSelectionUsesTheOppositeSideOrAnAvailableAxis() {
        for (Face side : Face.values()) {
            assertSame(side, side.opposite().opposite());
            assertEquals(-1, facing(side.opposite(), side.dx, side.dy, side.dz));
        }
        EnumSet<Face> faces = cornerFaces(bounds, 0, 60, 10, false);
        assertSame(Face.WEST, pickFace(1, 0, 0, faces));
        assertSame(Face.SOUTH, pickFace(0, 0, -1, faces));
        assertSame(Face.SOUTH, targetFace(5, 65, 5, 1, 0, 0, bounds, false, EnumSet.of(Face.SOUTH)));
        assertNull(targetFace(5, 65, 5, 1, 0, 0, bounds, true, EnumSet.noneOf(Face.class)));
    }

    @Test void steepAimUsesTheOldRuleOnlyWhenTheAddonSuppliesAnAllowedSet() {
        assertSame(Face.DOWN, targetFace(5, 75, 5, 0, -1, 0, bounds, true, allFaces(true)));
        assertSame(Face.UP, targetFace(5, 75, 5, 0, -1, 0, bounds, true));
    }

    @Test void shapedCornerSelectionAndDistanceUseTheOriginalEdgeAndTieOrder() {
        OrthogonalPolygon polygon = OrthogonalPolygon.fromRectangle(0, 0, 10, 10);
        OrthogonalPoint2i start = new OrthogonalPoint2i(0, 0);
        OrthogonalPoint2i midpoint = new OrthogonalPoint2i(5, 0);
        assertTrue(polygon.edges().get(cornerEdge(polygon, start, 1, 1)).isVertical());
        assertTrue(polygon.edges().get(cornerEdge(polygon, start, 0, 1)).isHorizontal());
        assertNull(cornerEdge(polygon, midpoint, 1, 0));
        assertEquals(start, nearestCorner(polygon, midpoint, 5));
        assertNull(nearestCorner(polygon, new OrthogonalPoint2i(2, 2), 3));
    }
}
