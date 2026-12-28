package me.ryanhamshire.GriefPrevention;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.griefprevention.claims.editor.ClaimEditorSkeleton;
import com.griefprevention.geometry.OrthogonalPoint2i;
import com.griefprevention.geometry.OrthogonalPolygon;
import com.griefprevention.geometry.OrthogonalPolygonValidationIssueType;
import com.griefprevention.geometry.OrthogonalPolygonValidationResult;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@SuppressWarnings("null")
class ShapedClaimResizeTest {

    @ParameterizedTest
    @ValueSource(classes = {ClaimToolDispatcher.class, PlayerEventHandler.class})
    void concaveNibDragsDoNotAcceptValidButUnchangedCandidates(Class<?> route) throws Exception {
        OrthogonalPolygon polygon = reportedSteppedNib();
        Claim claim = claim(polygon);
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(UUID.fromString("710f96df-8b04-4c91-8828-b2b5afc45cd3"));
        when(player.getLocation()).thenReturn(new Location(null, -111, 70, 211));

        OrthogonalPolygonValidationResult attachmentMove = resolve(
            route, player, claim, polygon, 4, new OrthogonalPoint2i(-105, 222));

        assertTrue(attachmentMove.isValid());
        assertNotEquals(polygon.corners(), attachmentMove.polygon().corners());
        assertTrue(attachmentMove.polygon().corners().contains(new OrthogonalPoint2i(-105, 222)));
    }

    @ParameterizedTest
    @ValueSource(classes = {ClaimToolDispatcher.class, PlayerEventHandler.class})
    void eitherEndOfInnerNibFaceProducesTheSameCardinalResize(Class<?> route) throws Exception {
        OrthogonalPolygon polygon = reportedSteppedNib();
        Claim claim = claim(polygon);
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(UUID.fromString("710f96df-8b04-4c91-8828-b2b5afc45cd3"));
        when(player.getLocation()).thenReturn(new Location(null, -96, 70, 228));

        OrthogonalPoint2i target = new OrthogonalPoint2i(-104, 220);
        OrthogonalPolygonValidationResult fromTop = resolve(route, player, claim, polygon, 5,
            new OrthogonalPoint2i(-104, 222));
        OrthogonalPolygonValidationResult fromBottom = resolve(route, player, claim, polygon, 6, target);

        assertTrue(fromTop.isValid());
        assertTrue(fromBottom.isValid());
        assertEquals(fromTop.polygon().corners(), fromBottom.polygon().corners());
    }

    @Test
    void draggingOntoExistingCornerFlattensTheNib() {
        OrthogonalPolygon polygon = splitFace();
        OrthogonalPolygonValidationResult result = ShapedClaimResize.resolve(
            new ClaimEditorSkeleton(), mock(Player.class), claim(polygon), polygon, 2, polygon.corners().get(3));

        assertTrue(result.isValid());
        assertEquals(Arrays.asList(
            new OrthogonalPoint2i(0, 0), new OrthogonalPoint2i(0, 8),
            new OrthogonalPoint2i(17, 8), new OrthogonalPoint2i(17, 0)), result.polygon().corners());
    }

    @Test
    void dragAtSplitMovesOnlyTheSegmentUnderThePlayer() {
        OrthogonalPolygon polygon = splitFace();
        Claim claim = claim(polygon);
        Player player = mock(Player.class);
        when(player.getLocation()).thenReturn(new Location(null, 7, 70, 4));
        OrthogonalPolygonValidationResult result = ShapedClaimResize.resolve(
            new ClaimEditorSkeleton(), player, claim, polygon, 6, new OrthogonalPoint2i(9, -2));

        assertTrue(result.isValid());
        assertTrue(result.polygon().corners().contains(new OrthogonalPoint2i(0, -2)));
        assertTrue(result.polygon().corners().contains(new OrthogonalPoint2i(17, 0)));
        assertEquals(polygon.corners(), claim.getBoundaryPolygon().corners());
    }

    @Test
    void crossingAnotherFacePreservesTheValidationIssue() {
        OrthogonalPolygon polygon = splitFace();
        Player player = mock(Player.class);
        when(player.getLocation()).thenReturn(new Location(null, 7, 70, 4));
        OrthogonalPolygonValidationResult result = ShapedClaimResize.resolve(
            new ClaimEditorSkeleton(), player, claim(polygon), polygon, 0, new OrthogonalPoint2i(0, 11));

        assertFalse(result.isValid());
        assertEquals(OrthogonalPolygonValidationIssueType.SELF_INTERSECTION, result.issues().get(0).type());
        assertEquals(new OrthogonalPoint2i(8, 11), result.issues().get(0).point());
    }

    private static OrthogonalPolygon splitFace() {
        // The closing face at z=0 contains a collinear node at x=9.
        return OrthogonalPolygon.fromClosedPath(Arrays.asList(
            new OrthogonalPoint2i(0, 0), new OrthogonalPoint2i(0, 16),
            new OrthogonalPoint2i(8, 16), new OrthogonalPoint2i(8, 8),
            new OrthogonalPoint2i(17, 8), new OrthogonalPoint2i(17, 0),
            new OrthogonalPoint2i(9, 0), new OrthogonalPoint2i(0, 0)));
    }

    private static Claim claim(OrthogonalPolygon polygon) {
        Claim claim = new Claim(
            new Location(null, polygon.minX(), 0, polygon.minZ()),
            new Location(null, polygon.maxX(), 256, polygon.maxZ()),
            UUID.fromString("710f96df-8b04-4c91-8828-b2b5afc45cd3"),
            Collections.emptyList(),
            Collections.emptyList(),
            Collections.emptyList(),
            Collections.emptyList(),
            1L
        );
        claim.setShapedCorners(polygon.corners());
        return claim;
    }

    private static OrthogonalPolygonValidationResult resolve(
        Class<?> route,
        Player player,
        Claim claim,
        OrthogonalPolygon polygon,
        int cornerIndex,
        OrthogonalPoint2i target
    ) throws Exception {
        Object handler = mock(route, CALLS_REAL_METHODS);
        Method method = route.getDeclaredMethod(
            "resolveShapedResizeMove",
            Player.class,
            Claim.class,
            OrthogonalPolygon.class,
            int.class,
            OrthogonalPoint2i.class
        );
        method.setAccessible(true);
        return (OrthogonalPolygonValidationResult) method.invoke(
            handler,
            player,
            claim,
            polygon,
            cornerIndex,
            target
        );
    }

    private static OrthogonalPolygon reportedSteppedNib() {
        return OrthogonalPolygon.fromClosedPath(
            Arrays.asList(
                new OrthogonalPoint2i(-102, 214),
                new OrthogonalPoint2i(-88, 214),
                new OrthogonalPoint2i(-88, 233),
                new OrthogonalPoint2i(-102, 233),
                new OrthogonalPoint2i(-102, 222),
                new OrthogonalPoint2i(-106, 222),
                new OrthogonalPoint2i(-106, 220),
                new OrthogonalPoint2i(-108, 220),
                new OrthogonalPoint2i(-108, 216),
                new OrthogonalPoint2i(-102, 216),
                new OrthogonalPoint2i(-102, 214)
            )
        );
    }
}
