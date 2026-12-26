package com.griefprevention.claims.editor;

import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.geometry.OrthogonalPoint2i;
import com.griefprevention.geometry.OrthogonalPolygon;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class ShapedScrollTest {
    private final OrthogonalPolygon outline = OrthogonalPolygon.fromClosedPath(Arrays.asList(
            new OrthogonalPoint2i(0, 0), new OrthogonalPoint2i(6, 0), new OrthogonalPoint2i(6, 3),
            new OrthogonalPoint2i(3, 3), new OrthogonalPoint2i(3, 6), new OrthogonalPoint2i(0, 6),
            new OrthogonalPoint2i(0, 0)));
    private final ClaimBounds b = ClaimBounds.shaped(outline, -3, 4);

    @Test void lookingAtTheSameCornerFromDifferentSidesMovesOnlyTheFacingSide() {
        ClaimBounds west = ScrollResizeGeometry.shapedStep(b, true, -5, 1, .5, 1, 0, 0, 1);
        ClaimBounds north = ScrollResizeGeometry.shapedStep(b, true, .5, 1, -5, 0, 0, 1, 1);
        assertNotNull(west);
        assertNotNull(north);
        assertEquals(1, west.minX());
        assertEquals(0, west.minZ());
        assertEquals(0, north.minX());
        assertEquals(1, north.minZ());
        assertEquals(-3, west.minY());
        assertEquals(4, north.maxY());
        assertFalse(north.containsColumn(6, 6));
        assertFalse(west.containsColumn(6, 6));
        assertEquals(0, b.minX());
    }

    @Test void verticalScrollPreservesTheOutlineAndNeverSelectsTheAirOverANotch() {
        assertEquals(ClaimBounds.shaped(outline, -3, 5),
                ScrollResizeGeometry.shapedStep(b, true, 1, 0, 1, 0, 1, 0, 1));
        assertEquals(ClaimBounds.shaped(outline, -4, 4),
                ScrollResizeGeometry.shapedStep(b, true, 1, 0, 1, 0, -1, 0, 1));
        assertEquals(ClaimBounds.shaped(outline, -3, 3),
                ScrollResizeGeometry.shapedStep(b, true, 1, 8, 1, 0, -1, 0, 1));
        assertNull(ScrollResizeGeometry.shapedStep(b, true, 5, 8, 5, 0, -1, 0, 1));
        assertNull(ScrollResizeGeometry.shapedStep(ClaimBounds.shaped(outline, 4, 4), true,
                1, 8, 1, 0, -1, 0, 1));
        assertNull(ScrollResizeGeometry.shapedStep(b, false, 1, 0, 1, 0, 1, 0, 1));
    }
}
