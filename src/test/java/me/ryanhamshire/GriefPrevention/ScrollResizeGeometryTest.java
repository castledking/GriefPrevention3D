package me.ryanhamshire.GriefPrevention;

import static com.griefprevention.claims.editor.ScrollResizeGeometry.MAX_X;
import static com.griefprevention.claims.editor.ScrollResizeGeometry.MIN_X;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;

import com.griefprevention.claims.editor.ScrollResizeGeometry;
import com.griefprevention.claims.editor.ScrollResizeGeometry.Face;
import com.griefprevention.geometry.OrthogonalEdge2i;
import com.griefprevention.geometry.OrthogonalPoint2i;
import com.griefprevention.geometry.OrthogonalPolygon;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Location;
import org.junit.jupiter.api.Test;

@SuppressWarnings("null")
class ScrollResizeGeometryTest {

    @Test
    void scrollingUpIsPositiveAndScrollingDownIsNegative() {
        assertEquals(1, ScrollResizeGeometry.scrollStep(3, 2, 3));
        assertEquals(-1, ScrollResizeGeometry.scrollStep(3, 4, 3));
    }

    @Test
    void scrollingWrapsAroundTheHotbar() {
        assertEquals(1, ScrollResizeGeometry.scrollStep(0, 8, 0));
        assertEquals(-1, ScrollResizeGeometry.scrollStep(8, 0, 8));
    }

    @Test
    void fastScrollingCountsFromTheLastSlotTheClientSent() {
        // The server reset the slot to 3, but the client already moved to 4 and scrolled on to 5.
        assertEquals(-1, ScrollResizeGeometry.scrollStep(3, 5, 4));
    }

    @Test
    void numberKeysAreNotScrolling() {
        assertEquals(0, ScrollResizeGeometry.scrollStep(3, 6, 3));
    }

    @Test
    void stepsMoveOneSideAndNeverCollapseTheClaim() {
        int[] bounds = {0, 60, 0, 10, 60, 10};

        assertArrayEquals(new int[] {0, 60, 0, 11, 60, 10}, ScrollResizeGeometry.step(bounds, Face.EAST, 1));
        assertArrayEquals(new int[] {-1, 60, 0, 10, 60, 10}, ScrollResizeGeometry.step(bounds, Face.WEST, 1));
        assertArrayEquals(new int[] {0, 60, 0, 10, 60, 9}, ScrollResizeGeometry.step(bounds, Face.SOUTH, -1));

        int[] thin = {0, 60, 0, 0, 60, 10};
        assertNull(ScrollResizeGeometry.step(thin, Face.EAST, -1));
    }

    @Test
    void shapedSegmentsGrowOutwardAndShrinkInward() {
        GriefPrevention plugin = mock(GriefPrevention.class, CALLS_REAL_METHODS);
        Claim claim = new Claim(
            new Location(null, 0, 60, 0),
            new Location(null, 20, 60, 20),
            UUID.fromString("7d0e4c2a-1b3f-4a5e-9c8d-6f2a1b3c4d5e"),
            Collections.emptyList(),
            Collections.emptyList(),
            Collections.emptyList(),
            Collections.emptyList(),
            1L
        );
        OrthogonalPolygon lShape = OrthogonalPolygon.fromClosedPath(Arrays.asList(
            new OrthogonalPoint2i(0, 0),
            new OrthogonalPoint2i(8, 0),
            new OrthogonalPoint2i(8, 12),
            new OrthogonalPoint2i(20, 12),
            new OrthogonalPoint2i(20, 20),
            new OrthogonalPoint2i(0, 20),
            new OrthogonalPoint2i(0, 0)
        ));
        claim.setShapedCorners(lShape.corners());

        // Players may draw the outline either way round.
        List<OrthogonalPoint2i> reversed = new ArrayList<>(lShape.closedPath());
        Collections.reverse(reversed);
        for (OrthogonalPolygon polygon : Arrays.asList(lShape, OrthogonalPolygon.fromClosedPath(reversed))) {
            assertEquals(6, polygon.edges().size());
            for (int i = 0; i < polygon.edges().size(); i++) {
                OrthogonalEdge2i edge = polygon.edges().get(i);
                int[] outward = ScrollResizeGeometry.outwardNormal(polygon, i);
                for (int amount : new int[] {1, -1}) {
                    OrthogonalPolygon moved = plugin.expandShapedSegment(claim, polygon, i, amount);
                    assertNotNull(moved);
                    Set<OrthogonalPoint2i> expected = new HashSet<>(polygon.corners());
                    for (OrthogonalPoint2i corner : Arrays.asList(edge.start(), edge.end())) {
                        expected.remove(corner);
                        expected.add(new OrthogonalPoint2i(
                                corner.x() + outward[0] * amount, corner.z() + outward[1] * amount));
                    }
                    assertEquals(expected, new HashSet<>(moved.corners()), edge + " by " + amount);
                    assertEquals(amount > 0, moved.cellCount() > polygon.cellCount(), edge + " by " + amount);
                }
            }
        }
    }

    @Test
    void scrollingUpPushesTheSideAwayFromTheCamera() {
        // Facing north at the north side: scrolling up grows it.
        assertEquals(1, ScrollResizeGeometry.directedStep(1, ScrollResizeGeometry.facing(Face.NORTH, 0, 0, -1)));
        // Facing south at the north side: scrolling up pushes it south, into the claim, and down pulls it out.
        assertEquals(-1, ScrollResizeGeometry.directedStep(1, ScrollResizeGeometry.facing(Face.NORTH, 0, 0, 1)));
        assertEquals(1, ScrollResizeGeometry.directedStep(-1, ScrollResizeGeometry.facing(Face.NORTH, 0, 0, 1)));
        // Looking down at the top of a 3D claim: scrolling up pushes the top down.
        assertEquals(-1, ScrollResizeGeometry.directedStep(1, ScrollResizeGeometry.facing(Face.UP, 0, -0.9, 0.1)));
    }

    @Test
    void shapedEdgesPointOutwardFromTheClaim() {
        OrthogonalPolygon polygon = OrthogonalPolygon.fromRectangle(0, 0, 10, 10);
        for (int i = 0; i < polygon.edges().size(); i++) {
            OrthogonalEdge2i edge = polygon.edges().get(i);
            int[] outward = ScrollResizeGeometry.outwardNormal(polygon, i);
            if (edge.isVertical() && edge.start().x() == 10) assertArrayEquals(new int[] {1, 0}, outward);
            if (edge.isVertical() && edge.start().x() == 0) assertArrayEquals(new int[] {-1, 0}, outward);
            if (edge.isHorizontal() && edge.start().z() == 0) assertArrayEquals(new int[] {0, -1}, outward);
            if (edge.isHorizontal() && edge.start().z() == 10) assertArrayEquals(new int[] {0, 1}, outward);
        }
    }

    /** The side targeted by a player at (x, y, z) whose crosshair is on (atX, atY, atZ). */
    private static Face aim(int[] bounds, boolean is3D, double x, double y, double z, double atX, double atY, double atZ) {
        double dx = atX - x, dy = atY - y, dz = atZ - z;
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        return ScrollResizeGeometry.targetFace(x, y, z, dx / length, dy / length, dz / length, bounds, is3D);
    }

    @Test
    void walkingAroundASubdivisionReachesEverySideFromOutside() {
        int[] bounds = {0, 60, 0, 9, 69, 9};
        assertEquals(Face.WEST, aim(bounds, true, -6, 65, 5, 0, 65, 5));
        assertEquals(Face.EAST, aim(bounds, true, 16, 65, 5, 10, 65, 5));
        assertEquals(Face.NORTH, aim(bounds, true, 5, 65, -6, 5, 65, 0));
        assertEquals(Face.SOUTH, aim(bounds, true, 5, 65, 16, 5, 65, 10));
        assertEquals(Face.UP, aim(bounds, true, 5, 80, 5, 5, 70, 5.5));
        assertEquals(Face.DOWN, aim(bounds, true, 5, 50, 5, 5, 60, 5.5));
    }

    @Test
    void flyingAboveASubdivisionASteepAimAtASideStillMovesThatSide() {
        int[] bounds = {0, 60, 0, 9, 69, 9};
        // Hovering east of it and looking about 65 degrees down at the middle of its east side.
        assertEquals(Face.EAST, aim(bounds, true, 13, 71, 5, 10, 64.5, 5));
        assertEquals(Face.NORTH, aim(bounds, true, 5, 71, -3, 5, 64.5, 0));
        // And from below, looking steeply up at the west side.
        assertEquals(Face.WEST, aim(bounds, true, -3, 58, 5, 0, 65, 5));
    }

    @Test
    void aimingAtACornerMovesASideOfThatCorner() {
        int[] bounds = {0, 60, 0, 9, 69, 9};
        // The south-east corner post, seen from the east and from the south.
        assertEquals(Face.EAST, aim(bounds, true, 18, 65, 8, 10, 65, 9.5));
        assertEquals(Face.SOUTH, aim(bounds, true, 8, 65, 18, 9.5, 65, 10));
        // The north-west one, on the far side of where that session may have started.
        assertEquals(Face.WEST, aim(bounds, true, -8, 65, 1, 0, 65, 0.5));
        assertEquals(Face.NORTH, aim(bounds, true, 1, 65, -8, 0.5, 65, 0));
    }

    @Test
    void narrowlyMissingTheClaimStillMovesTheNearSide() {
        int[] bounds = {0, 60, 0, 9, 69, 9};
        // Half a block past the south-east corner, then half a block over the top edge: never the far side.
        assertEquals(Face.EAST, aim(bounds, true, 18, 65, 9, 10, 65, 10.5));
        assertEquals(Face.EAST, aim(bounds, true, 18, 70.4, 5, 10, 70.4, 5));
        assertEquals(Face.EAST, aim(bounds, false, 18, 65, 9, 10, 65, 10.5));
    }

    @Test
    void lookingPastTheClaimMovesTheSideNearestThePlayer() {
        int[] bounds = {0, 60, 0, 9, 69, 9};
        // West of the claim, whichever way along X the camera points.
        assertEquals(Face.WEST, ScrollResizeGeometry.targetFace(-10, 65, 20, 1, 0, 0, bounds, true));
        assertEquals(Face.WEST, ScrollResizeGeometry.targetFace(-10, 65, 20, -1, 0, 0, bounds, true));
        // Beside it, between its two ends: the end ahead.
        assertEquals(Face.EAST, ScrollResizeGeometry.targetFace(5, 65, 20, 1, 0, 0, bounds, true));
        assertEquals(Face.WEST, ScrollResizeGeometry.targetFace(5, 65, 20, -1, 0, 0, bounds, true));
        // Standing next to it and looking at the ground outside it.
        assertEquals(Face.DOWN, ScrollResizeGeometry.targetFace(5, 62, 12, 0, -1, 0, bounds, true));
        assertEquals(Face.SOUTH, ScrollResizeGeometry.targetFace(5, 62, 12, 0, -0.95, 0.31, bounds, false),
                "2D claims have no bottom");
    }

    @Test
    void insideAClaimAimingAtTheGroundMovesTheBottom() {
        int[] bounds = {5, 60, 5, 10, 69, 10};
        Face face = aim(bounds, true, 7.5, 61.6, 7.5, 7.6, 60, 7.6);
        assertEquals(Face.DOWN, face);

        double facing = ScrollResizeGeometry.facing(face, 0.05, -0.99, 0.05);
        int[] pushedAway = ScrollResizeGeometry.step(bounds, face, ScrollResizeGeometry.directedStep(1, facing));
        int[] pulledToward = ScrollResizeGeometry.step(bounds, face, ScrollResizeGeometry.directedStep(-1, facing));
        assertArrayEquals(new int[] {5, 59, 5, 10, 69, 10}, pushedAway);
        assertArrayEquals(new int[] {5, 61, 5, 10, 69, 10}, pulledToward);
    }

    @Test
    void lookingDownOnAClaimFromAboveMovesItsTop() {
        assertEquals(Face.UP, aim(new int[] {5, 70, 5, 5, 70, 5}, true, 5.5, 72.6, 5.5, 5.6, 71, 5.6));
        assertEquals(Face.UP, aim(new int[] {5, 60, 5, 10, 69, 10}, true, 7.5, 72.6, 7.5, 7.6, 70, 7.6));
    }

    @Test
    void theCameraReachesEverySegmentOfAShapedOutline() {
        // An L: the north part is x 0..8, the south part x 0..20 from z 12.
        OrthogonalPolygon lShape = OrthogonalPolygon.fromClosedPath(Arrays.asList(
            new OrthogonalPoint2i(0, 0),
            new OrthogonalPoint2i(8, 0),
            new OrthogonalPoint2i(8, 12),
            new OrthogonalPoint2i(20, 12),
            new OrthogonalPoint2i(20, 20),
            new OrthogonalPoint2i(0, 20),
            new OrthogonalPoint2i(0, 0)
        ));
        assertEdge(lShape, true, 0, -10, 5, 0, 6);
        assertEdge(lShape, true, 8, 25, 2, 9, 4);
        assertEdge(lShape, false, 12, 25, 2, 15, 12);
        assertEdge(lShape, true, 20, 30, 10, 21, 15);
        assertEdge(lShape, false, 20, 30, 30, 15, 21);
        assertEdge(lShape, false, 0, -10, -10, 4, 0);
        // The two sides of the south-east corner block belong to the two segments that meet there.
        assertEdge(lShape, true, 20, 30, 18, 21, 20.5);
        assertEdge(lShape, false, 20, 18, 30, 20.5, 21);
        // From inside, the segment ahead; looking away from the claim, none.
        assertEdge(lShape, true, 0, 4, 5, 0, 6);
        assertNull(ScrollResizeGeometry.rayEdge(lShape, 30, 10, 1, 0));
    }

    private static void assertEdge(
            OrthogonalPolygon polygon, boolean runsAlongZ, int coordinate, double x, double z, double atX, double atZ) {
        Integer index = ScrollResizeGeometry.rayEdge(polygon, x, z, atX - x, atZ - z);
        assertNotNull(index);
        OrthogonalEdge2i edge = polygon.edges().get(index);
        assertEquals(runsAlongZ, edge.isVertical());
        assertEquals(coordinate, runsAlongZ ? edge.start().x() : edge.start().z());
    }

    @Test
    void scrollingTowardYouRaisesTheTopAndAwayLowersIt() {
        int[] single = {5, 70, 5, 5, 70, 5};
        double facing = ScrollResizeGeometry.facing(Face.UP, 0.05, -0.99, 0.05);

        // Scroll down pulls the top toward the camera, so the subdivision grows upward.
        int[] taller = ScrollResizeGeometry.step(single, Face.UP, ScrollResizeGeometry.directedStep(-1, facing));
        assertArrayEquals(new int[] {5, 70, 5, 5, 71, 5}, taller);

        // Scroll up pushes it back down to a single layer, and no further.
        int[] back = ScrollResizeGeometry.step(taller, Face.UP, ScrollResizeGeometry.directedStep(1, facing));
        assertArrayEquals(single, back);
        assertNull(ScrollResizeGeometry.step(back, Face.UP, ScrollResizeGeometry.directedStep(1, facing)));
    }

    @Test
    void insideAClaimTheRayTargetsTheSideAhead() {
        int[] bounds = {0, 60, 0, 10, 70, 10};
        assertEquals(Face.NORTH, ScrollResizeGeometry.rayFace(5.5, 65.6, 5.5, 0, 0, -1, bounds, true));
        assertEquals(Face.UP, ScrollResizeGeometry.rayFace(5.5, 65.6, 5.5, 0.1, 0.99, 0, bounds, true));
    }

    @Test
    void theRayIgnoresTheHeightOf2DClaimsAndMissesOutsideClaims() {
        int[] bounds = {0, 60, 0, 10, 60, 10};
        // Straight down inside a 2D claim runs along its height: no wall is targeted.
        assertNull(ScrollResizeGeometry.rayFace(5.5, 65.6, 5.5, 0, -1, 0, bounds, false));
        // Looking away from the claim misses it.
        assertNull(ScrollResizeGeometry.rayFace(20.5, 65.6, 5.5, 1, 0, 0, bounds, false));
        // Looking at its east wall from outside targets that wall.
        assertEquals(Face.EAST, ScrollResizeGeometry.rayFace(20.5, 65.6, 5.5, -1, 0, 0, bounds, false));
    }

    @Test
    void oneBlockWideSubdivisionsFitInsideTheirParent() {
        Claim parent = rectangle(20L, 0, 60, 0, 20, 60, 20);

        // A 1x1 footprint and a 1x2 footprint aren't valid outline polygons; checking them must not throw.
        Claim single = rectangle(21L, 5, 70, 5, 5, 70, 5);
        Claim oneByTwo = rectangle(22L, 5, 70, 5, 5, 71, 6);

        assertEquals(4, ScrollResizeHandler.footprintCorners(single).size());
        org.junit.jupiter.api.Assertions.assertTrue(ScrollResizeHandler.containsFootprint(parent, single));
        org.junit.jupiter.api.Assertions.assertTrue(ScrollResizeHandler.containsFootprint(parent, oneByTwo));

        Claim outside = rectangle(23L, 25, 70, 5, 25, 70, 5);
        org.junit.jupiter.api.Assertions.assertFalse(ScrollResizeHandler.containsFootprint(parent, outside));
    }

    private static Claim rectangle(long id, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        return new Claim(
            new Location(null, minX, minY, minZ),
            new Location(null, maxX, maxY, maxZ),
            UUID.fromString("3f1a2b4c-5d6e-4f70-8a91-b2c3d4e5f607"),
            Collections.emptyList(),
            Collections.emptyList(),
            Collections.emptyList(),
            Collections.emptyList(),
            id
        );
    }

    @Test
    void boundsIndexesAreOrderedMinThenMax() {
        assertEquals(0, MIN_X);
        assertEquals(3, MAX_X);
    }
}
