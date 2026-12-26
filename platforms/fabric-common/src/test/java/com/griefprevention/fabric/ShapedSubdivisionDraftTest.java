package com.griefprevention.fabric;

import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.claims.ClaimSnapshot;
import com.griefprevention.claims.ClaimToolSettings;
import com.griefprevention.claims.ShapedClaimSettings;
import com.griefprevention.claims.editor.ClaimEditorSkeleton;
import com.griefprevention.geometry.OrthogonalPoint2i;
import com.griefprevention.geometry.OrthogonalPolygon;
import com.griefprevention.messages.MessageKey;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ShapedSubdivisionDraftTest
{
    private static final UUID OWNER = UUID.randomUUID();
    private static final ClaimEditorSkeleton EDITOR = new ClaimEditorSkeleton();
    private static final ClaimBounds BOX = ClaimBounds.rectangle(0, 40, 0, 40, 90, 40);
    private static final ClaimSnapshot PARENT = parent(BOX, false);

    private static ClaimSnapshot parent(ClaimBounds bounds, boolean volume)
    {
        return new ClaimSnapshot(1L, "world", OWNER, null, bounds, volume, false);
    }

    static ShapedSubdivisionDraft drawL(ClaimSnapshot parent, int anchor, boolean volume)
    {
        ShapedSubdivisionDraft draft = new ShapedSubdivisionDraft(OWNER, parent, anchor, volume);
        for (int[] point : new int[][] {{20,20}, {30,20}, {30,24}, {24,24}, {24,30}, {20,30}})
        {
            assertTrue(draft.addCorner(EDITOR, parent, point[0], point[1]).success());
            assertFalse(draft.closed());
        }
        assertNull(draft.bounds(parent, anchor, -64, 319));
        assertTrue(draft.addCorner(EDITOR, parent, 20, 20).success());
        assertTrue(draft.closed());
        return draft;
    }

    @Test
    void anchorIsInclusiveInEitherDirectionAndMayMakeASingleLayer()
    {
        ShapedSubdivisionDraft draft = drawL(PARENT, 60, true);
        for (int y : new int[] {42, 60, 70, 319})
        {
            ClaimBounds bounds = draft.bounds(PARENT, y, -64, 319);
            assertNotNull(bounds);
            assertEquals(Math.abs(60 - y) + 1, bounds.yHeight());
            assertTrue(bounds.contains(24, y, 24, false));
            assertTrue(bounds.contains(21, 60, 29, false));
            assertFalse(bounds.contains(29, 60, 29, false));
            assertFalse(bounds.contains(24, bounds.minY() - 1, 24, false));
            assertFalse(bounds.contains(24, bounds.maxY() + 1, 24, false));
        }
        assertNull(draft.bounds(PARENT, 39, -64, 319));
        assertNull(draft.bounds(PARENT, 320, -64, 319));
        assertNull(draft.bounds(PARENT, 71, 61, 319));
        assertNull(drawL(PARENT, 39, true).bounds(PARENT, 60, -64, 319));
    }

    @Test
    void ordinarySubdivisionUsesParentFloorAndWorldCeiling()
    {
        ClaimBounds bounds = drawL(PARENT, 60, false).bounds(PARENT, 71, -64, 319);
        assertEquals(40, bounds.minY());
        assertEquals(319, bounds.maxY());
        assertFalse(bounds.containsColumn(29, 29));
    }

    @Test
    void parentAndWorldAreRevalidatedAtCommit()
    {
        ClaimSnapshot volume = parent(BOX, true);
        ShapedSubdivisionDraft draft = drawL(volume, 60, true);
        assertNotNull(draft.bounds(volume, 90, -64, 319));
        assertNull(draft.bounds(volume, 91, -64, 319));
        assertNull(draft.bounds(parent(ClaimBounds.rectangle(0, 40, 0, 23, 90, 40), true), 60, -64, 319));
        assertNull(draft.bounds(new ClaimSnapshot(2L, "world", OWNER, null, BOX, false, false), 80, -64, 319));
        assertNull(draft.bounds(new ClaimSnapshot(1L, "nether", OWNER, null, BOX, false, false), 80, -64, 319));
        assertEquals(MessageKey.SHAPED_SUBDIVISION_ON_3D_CLAIM, ShapedSubdivisionDraft.parentProblem(volume, false));
        assertEquals(MessageKey.SHAPED_SUBDIVISION_NO_PARENT, ShapedSubdivisionDraft.parentProblem(null, true));
        ClaimSnapshot shaped = new ClaimSnapshot(2L, "world", null, 1L,
                drawL(volume, 50, true).bounds(volume, 60, -64, 319), true, true);
        assertTrue(ShapedSubdivisionDraft.startsReshape(shaped, true, 24, 24, false));
        assertTrue(ShapedSubdivisionDraft.startsReshape(shaped, true, 22, 20, false));
        assertFalse(ShapedSubdivisionDraft.startsReshape(shaped, true, 24, 24, true));
        assertFalse(ShapedSubdivisionDraft.startsReshape(shaped, true, 22, 22, false));
        assertFalse(ShapedSubdivisionDraft.startsReshape(shaped, false, 22, 20, false));
    }

    @Test
    void invalidClosureAndEdgesAcrossAParentNotchDoNotAdvanceTheDraft()
    {
        OrthogonalPolygon u = OrthogonalPolygon.validatePath(List.of(
                new OrthogonalPoint2i(0,0), new OrthogonalPoint2i(30,0), new OrthogonalPoint2i(30,30),
                new OrthogonalPoint2i(20,30), new OrthogonalPoint2i(20,10), new OrthogonalPoint2i(10,10),
                new OrthogonalPoint2i(10,30), new OrthogonalPoint2i(0,30), new OrthogonalPoint2i(0,0))).polygon();
        ClaimSnapshot parent = parent(ClaimBounds.shaped(u, 40, 90), true);
        ShapedSubdivisionDraft draft = new ShapedSubdivisionDraft(OWNER, parent, 50, true);
        assertTrue(draft.addCorner(EDITOR, parent, 5, 20).success());
        assertNull(draft.addCorner(EDITOR, parent, 15, 20));
        assertNull(draft.addCorner(EDITOR, parent, 25, 20));
        assertEquals(1, draft.points().size());
        assertTrue(draft.addCorner(EDITOR, parent, 5, 5).success());
        assertFalse(draft.addCorner(EDITOR, parent, 5, 20).success());
        assertFalse(draft.closed());
        assertTrue(draft.addCorner(EDITOR, parent, 25, 5).success());
    }

    @Test
    void shapedSubdivisionsHaveTheirOwnConfigAndRespectEveryPermissionDenial()
    {
        assertEquals(MessageKey.SHAPED_SUB_CLAIMS_DISABLED,
                ShapedSubdivisionDraft.denial(ClaimToolSettings.upstreamDefaults(), true, node -> true));
        ClaimToolSettings flatOnly = settings(false);
        assertNull(ShapedSubdivisionDraft.denial(flatOnly, false, node -> true));
        assertEquals(MessageKey.SUBDIVISIONS_3D_DISABLED,
                ShapedSubdivisionDraft.denial(flatOnly, true, node -> true));
        ClaimToolSettings enabled = settings(true);
        assertNull(ShapedSubdivisionDraft.denial(enabled, true,
                node -> FabricPermissionDefaults.resolve(node, unused -> null, false)));
        for (String denied : List.of("griefprevention.shapedsubdivideclaims",
                "griefprevention.3dsubdivideclaims", "griefprevention.3dshapedsubdivideclaims"))
        {
            assertEquals(MessageKey.NO_PERMISSION_FOR_COMMAND,
                    ShapedSubdivisionDraft.denial(enabled, true, node -> !denied.equals(node)));
        }
    }

    private static ClaimToolSettings settings(boolean threeDimensional)
    {
        return new ClaimToolSettings("STICK", "GOLDEN_SHOVEL", 5, 100, false, Map.of(), threeDimensional,
                new ShapedClaimSettings(false, true, 10, 100));
    }

    @Test
    void innerCornersGetBothFacesAndVerticalNibsWithoutDrawingBoundingBoxCorners()
    {
        OrthogonalPolygon polygon = drawL(PARENT, 60, true).bounds(PARENT, 64, -64, 319).polygon();
        for (int height : new int[]{1, 2, 3, 5})
        {
            int top = 59 + height;
            Map<List<Integer>, Boolean> markers = new HashMap<>();
            ShapedBoundaryMarkers.frame(polygon, 60, top,
                    (x, y, z, corner) -> assertNull(markers.put(List.of(x, y, z), corner)));
            assertEquals(height == 1 ? 18 : 36 + 6 * Math.min(height - 2, 2), markers.size());
            assertTrue(markers.get(List.of(24, top, 24)));
            assertFalse(markers.get(List.of(24, 60, 25)));
            assertFalse(markers.containsKey(List.of(30, 60, 30)));
            if (height > 2) assertFalse(markers.get(List.of(24, top - 1, 24)));
        }
    }
}
