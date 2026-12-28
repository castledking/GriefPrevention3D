/*
    GriefPrevention Server Plugin for Minecraft
    Copyright (C) 2011 Ryan Hamshire

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package me.ryanhamshire.GriefPrevention;

import com.griefprevention.claims.editor.ClaimEditIntent;
import com.griefprevention.claims.editor.ClaimEditIntentType;
import com.griefprevention.claims.editor.ClaimEditPreview;
import com.griefprevention.claims.editor.ClaimEditResult;
import com.griefprevention.claims.editor.ClaimEditSource;
import com.griefprevention.claims.editor.ClaimEditTarget;
import com.griefprevention.claims.editor.ClaimEditTargetType;
import com.griefprevention.claims.editor.ClaimEditor;
import com.griefprevention.claims.editor.ClaimEditorMode;
import com.griefprevention.claims.editor.ClaimEditorSession;
import com.griefprevention.claims.editor.ShapedPathDraft;
import com.griefprevention.geometry.OrthogonalEdge2i;
import com.griefprevention.geometry.OrthogonalPoint2i;
import com.griefprevention.geometry.OrthogonalPolygon;
import com.griefprevention.geometry.OrthogonalPolygonValidationResult;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Computes a proposed shovel move. Each interaction path owns its selection, permission and commit checks. */
final class ShapedClaimResize
{
    private ShapedClaimResize()
    {
    }

    static @NotNull OrthogonalPolygonValidationResult resolve(
            @NotNull ClaimEditor editor,
            @NotNull Player player,
            @NotNull Claim claim,
            @NotNull OrthogonalPolygon polygon,
            int cornerIndex,
            @NotNull OrthogonalPoint2i target)
    {
        OrthogonalPoint2i anchor = polygon.corners().get(cornerIndex);
        int deltaX = target.x() - anchor.x();
        int deltaZ = target.z() - anchor.z();

        if (deltaX == 0 && deltaZ == 0)
        {
            return polygon.moveCorner(cornerIndex, anchor);
        }

        // A target on any vertex must go through corner normalization before face selection.
        // Edge selection only matches interior points and can distort a flattened nib.
        for (int i = 0; i < polygon.corners().size(); i++)
        {
            if (i != cornerIndex && polygon.corners().get(i).equals(target))
            {
                return polygon.moveCorner(cornerIndex, target);
            }
        }

        if (deltaX != 0 && deltaZ != 0)
        {
            if (polygon.isRemovableNode(cornerIndex) || isConcaveCorner(polygon, cornerIndex))
            {
                OrthogonalPolygonValidationResult nibResult = resolveShapedNibResizeMove(
                        editor, player, claim, polygon, cornerIndex, target);
                if (isChangedShapedResize(polygon, nibResult))
                {
                    return nibResult;
                }
            }
            return polygon.moveCorner(cornerIndex, target);
        }

        FaceRun faceRun = findStraightFaceRun(polygon, cornerIndex, deltaX != 0);
        if (faceRun == null)
        {
            return polygon.moveCorner(cornerIndex, target);
        }

        Integer selectedEdgeIndex = selectResizeSubsegment(player, polygon, faceRun, target);
        int amount = deltaX != 0 ? deltaX : deltaZ;
        if (selectedEdgeIndex != null)
        {
            return polygon.expandEdge(selectedEdgeIndex, amount);
        }

        if (polygon.isRemovableNode(cornerIndex) || isConcaveCorner(polygon, cornerIndex))
        {
            OrthogonalPolygonValidationResult orthogonalNibResult = resolveOrthogonalShapedNibResizeMove(
                    editor,
                    player,
                    claim,
                    polygon,
                    cornerIndex,
                    target);
            if (orthogonalNibResult != null && isChangedShapedResize(polygon, orthogonalNibResult))
            {
                return orthogonalNibResult;
            }
        }

        return polygon.moveEdgeRun(faceRun.startEdgeIndex(), faceRun.endEdgeIndex(), amount);
    }

    private static boolean isChangedShapedResize(
            @NotNull OrthogonalPolygon original,
            @NotNull OrthogonalPolygonValidationResult result)
    {
        return result.isValid()
                && result.polygon() != null
                && !result.polygon().corners().equals(original.corners());
    }

    private static @NotNull OrthogonalPolygonValidationResult resolveShapedNibResizeMove(
            @NotNull ClaimEditor editor,
            @NotNull Player player,
            @NotNull Claim claim,
            @NotNull OrthogonalPolygon polygon,
            int cornerIndex,
            @NotNull OrthogonalPoint2i target)
    {
        OrthogonalPoint2i anchor = polygon.corners().get(cornerIndex);
        List<ShapedNibResizeAttempt> attempts = new ArrayList<>(2);
        addShapedNibResizeAttempt(
                attempts,
                polygon,
                tryShapedNibResizeCandidate(
                        editor,
                        player,
                        claim,
                        polygon,
                        anchor,
                        new OrthogonalPoint2i(anchor.x(), target.z()),
                        target,
                        new OrthogonalPoint2i(target.x(), anchor.z()))
        );
        addShapedNibResizeAttempt(
                attempts,
                polygon,
                tryShapedNibResizeCandidate(
                        editor,
                        player,
                        claim,
                        polygon,
                        anchor,
                        new OrthogonalPoint2i(target.x(), anchor.z()),
                        target,
                        new OrthogonalPoint2i(anchor.x(), target.z()))
        );

        ShapedNibResizeAttempt bestAttempt = selectBestShapedNibResizeAttempt(attempts);
        if (bestAttempt != null)
        {
            return bestAttempt.result();
        }

        return polygon.moveCorner(cornerIndex, target);
    }

    private static boolean isConcaveCorner(@NotNull OrthogonalPolygon polygon, int cornerIndex)
    {
        List<OrthogonalPoint2i> corners = polygon.corners();
        if (cornerIndex < 0 || cornerIndex >= corners.size() || corners.size() < 4)
        {
            return false;
        }

        OrthogonalPoint2i previous = corners.get(Math.floorMod(cornerIndex - 1, corners.size()));
        OrthogonalPoint2i current = corners.get(cornerIndex);
        OrthogonalPoint2i next = corners.get((cornerIndex + 1) % corners.size());

        long edgeAX = current.x() - previous.x();
        long edgeAZ = current.z() - previous.z();
        long edgeBX = next.x() - current.x();
        long edgeBZ = next.z() - current.z();
        long cross = edgeAX * edgeBZ - edgeAZ * edgeBX;
        int crossSign = Long.compare(cross, 0L);
        if (crossSign == 0)
        {
            return false;
        }

        int winding = polygonWindingSign(polygon.corners());
        return winding != 0 && crossSign != winding;
    }

    private static int polygonWindingSign(@NotNull List<OrthogonalPoint2i> corners)
    {
        long area2 = 0L;
        for (int i = 0; i < corners.size(); i++)
        {
            OrthogonalPoint2i current = corners.get(i);
            OrthogonalPoint2i next = corners.get((i + 1) % corners.size());
            area2 += (long) current.x() * next.z() - (long) next.x() * current.z();
        }

        return Long.compare(area2, 0L);
    }

    private static @Nullable OrthogonalPolygonValidationResult resolveOrthogonalShapedNibResizeMove(
            @NotNull ClaimEditor editor,
            @NotNull Player player,
            @NotNull Claim claim,
            @NotNull OrthogonalPolygon polygon,
            int cornerIndex,
            @NotNull OrthogonalPoint2i target)
    {
        OrthogonalPoint2i anchor = polygon.corners().get(cornerIndex);
        int deltaX = target.x() - anchor.x();
        int deltaZ = target.z() - anchor.z();
        if ((deltaX == 0) == (deltaZ == 0))
        {
            return null;
        }

        OrthogonalPoint2i secondOutside;
        OrthogonalPoint2i reconnectProbe;
        if (deltaX == 0)
        {
            int playerX = player.getLocation().getBlockX();
            if (playerX == anchor.x())
            {
                return null;
            }

            secondOutside = new OrthogonalPoint2i(playerX, target.z());
            reconnectProbe = new OrthogonalPoint2i(playerX, anchor.z());
        }
        else
        {
            int playerZ = player.getLocation().getBlockZ();
            if (playerZ == anchor.z())
            {
                return null;
            }

            secondOutside = new OrthogonalPoint2i(target.x(), playerZ);
            reconnectProbe = new OrthogonalPoint2i(anchor.x(), playerZ);
        }

        if (secondOutside.equals(anchor) || secondOutside.equals(target) || reconnectProbe.equals(secondOutside))
        {
            return null;
        }

        ClaimEditorSession session = startNib(player, claim, polygon, Collections.singletonList(anchor));
        ClaimEditResult first = addCorner(editor, session, claim, target);
        if (!first.success())
        {
            return null;
        }

        ClaimEditResult second = addCorner(editor, first.session(), claim, secondOutside);
        if (!second.success())
        {
            return null;
        }

        ClaimEditResult merged = addCorner(editor, second.session(), claim, reconnectProbe);
        if (!merged.success() || merged.preview().polygon() == null)
        {
            return null;
        }

        OrthogonalPolygonValidationResult result = OrthogonalPolygon.validatePath(merged.preview().polygon().closedPath());
        if (!result.isValid() || result.polygon() == null || !polygonContainsPolygon(result.polygon(), polygon))
        {
            return null;
        }

        return result;
    }

    private static @Nullable OrthogonalPolygonValidationResult tryShapedNibResizeCandidate(
            @NotNull ClaimEditor editor,
            @NotNull Player player,
            @NotNull Claim claim,
            @NotNull OrthogonalPolygon polygon,
            @NotNull OrthogonalPoint2i anchor,
            @NotNull OrthogonalPoint2i firstStep,
            @NotNull OrthogonalPoint2i target,
            @NotNull OrthogonalPoint2i reconnect)
    {
        if (firstStep.equals(anchor)
                || firstStep.equals(target)
                || reconnect.equals(anchor)
                || reconnect.equals(firstStep)
                || reconnect.equals(target))
        {
            return null;
        }

        ClaimEditorSession session = startNib(player, claim, polygon, Arrays.asList(anchor, firstStep));
        ClaimEditResult second = addCorner(editor, session, claim, target);
        if (!second.success())
        {
            return null;
        }

        ClaimEditResult merged = addCorner(editor, second.session(), claim, reconnect);
        if (!merged.success() || merged.preview().polygon() == null)
        {
            return null;
        }

        return OrthogonalPolygon.validatePath(merged.preview().polygon().closedPath());
    }

    private static @NotNull ClaimEditorSession startNib(
            @NotNull Player player,
            @NotNull Claim claim,
            @NotNull OrthogonalPolygon polygon,
            @NotNull List<OrthogonalPoint2i> points)
    {
        return ClaimEditorSession.idle(player.getUniqueId())
                .withMode(ClaimEditorMode.SHAPED, ClaimEditSource.TOOL)
                .withTarget(new ClaimEditTarget(ClaimEditTargetType.EXISTING_PARENT_CLAIM, claim.getID()))
                .withPreview(new ClaimEditPreview(polygon, null, Collections.emptyList(), null,
                        Collections.emptyList(), Collections.emptyList(), Collections.emptyList()))
                .withOpenPath(new ShapedPathDraft(claim.getID(), points, null, false));
    }

    private static @NotNull ClaimEditResult addCorner(
            @NotNull ClaimEditor editor,
            @NotNull ClaimEditorSession session,
            @NotNull Claim claim,
            @NotNull OrthogonalPoint2i point)
    {
        return editor.apply(session, new ClaimEditIntent(ClaimEditIntentType.ADD_CORNER, ClaimEditSource.TOOL,
                null, claim.getID(), point, null, true, Collections.emptyList()));
    }

    private static void addShapedNibResizeAttempt(
            @NotNull List<ShapedNibResizeAttempt> attempts,
            @NotNull OrthogonalPolygon originalPolygon,
            @Nullable OrthogonalPolygonValidationResult result)
    {
        if (result == null || !isChangedShapedResize(originalPolygon, result))
        {
            return;
        }

        attempts.add(new ShapedNibResizeAttempt(
                result,
                polygonContainsPolygon(result.polygon(), originalPolygon),
                polygonArea(result.polygon()),
                polygonOverlapArea(originalPolygon, result.polygon())
        ));
    }

    private static @Nullable ShapedNibResizeAttempt selectBestShapedNibResizeAttempt(
            @NotNull List<ShapedNibResizeAttempt> attempts)
    {
        ShapedNibResizeAttempt best = null;
        for (ShapedNibResizeAttempt attempt : attempts)
        {
            if (!attempt.containsOriginal())
            {
                continue;
            }

            if (best == null || compareShapedNibResizeAttempts(attempt, best) < 0)
            {
                best = attempt;
            }
        }

        return best;
    }

    private static int compareShapedNibResizeAttempts(
            @NotNull ShapedNibResizeAttempt first,
            @NotNull ShapedNibResizeAttempt second)
    {
        if (first.area() != second.area())
        {
            return Integer.compare(second.area(), first.area());
        }

        if (first.overlap() != second.overlap())
        {
            return Integer.compare(second.overlap(), first.overlap());
        }

        return 0;
    }

    private static int polygonArea(@NotNull OrthogonalPolygon polygon)
    {
        return polygon.cellCount();
    }

    private static boolean polygonContainsPolygon(@NotNull OrthogonalPolygon container, @NotNull OrthogonalPolygon contents)
    {
        return container.cellRegion().containsAll(contents.cellRegion());
    }

    private static int polygonOverlapArea(@NotNull OrthogonalPolygon first, @NotNull OrthogonalPolygon second)
    {
        return (int) Math.min(Integer.MAX_VALUE, first.cellRegion().intersect(second.cellRegion()).cellCount());
    }

    private static final class ShapedNibResizeAttempt
    {
        private final @NotNull OrthogonalPolygonValidationResult result;
        private final boolean containsOriginal;
        private final int area;
        private final int overlap;

        private ShapedNibResizeAttempt(
                @NotNull OrthogonalPolygonValidationResult result,
                boolean containsOriginal,
                int area,
                int overlap)
        {
            this.result = result;
            this.containsOriginal = containsOriginal;
            this.area = area;
            this.overlap = overlap;
        }

        @NotNull OrthogonalPolygonValidationResult result()
        {
            return result;
        }

        boolean containsOriginal()
        {
            return containsOriginal;
        }

        int area()
        {
            return area;
        }

        int overlap()
        {
            return overlap;
        }
    }

    private static @Nullable FaceRun findStraightFaceRun(
            @NotNull OrthogonalPolygon polygon,
            int cornerIndex,
            boolean movingVerticalFace)
    {
        int edgeCount = polygon.edges().size();
        int previousEdgeIndex = Math.floorMod(cornerIndex - 1, edgeCount);
        int nextEdgeIndex = cornerIndex % edgeCount;
        Integer anchorEdgeIndex = null;

        OrthogonalEdge2i previousEdge = polygon.edges().get(previousEdgeIndex);
        if ((movingVerticalFace && previousEdge.isVertical()) || (!movingVerticalFace && previousEdge.isHorizontal()))
        {
            anchorEdgeIndex = previousEdgeIndex;
        }

        OrthogonalEdge2i nextEdge = polygon.edges().get(nextEdgeIndex);
        if ((movingVerticalFace && nextEdge.isVertical()) || (!movingVerticalFace && nextEdge.isHorizontal()))
        {
            anchorEdgeIndex = nextEdgeIndex;
        }

        if (anchorEdgeIndex == null)
        {
            return null;
        }

        OrthogonalEdge2i referenceEdge = polygon.edges().get(anchorEdgeIndex);
        boolean horizontal = referenceEdge.isHorizontal();
        int coordinate = horizontal ? referenceEdge.start().z() : referenceEdge.start().x();

        int startEdgeIndex = anchorEdgeIndex;
        while (true)
        {
            int previousIndex = Math.floorMod(startEdgeIndex - 1, edgeCount);
            if (previousIndex == anchorEdgeIndex)
            {
                break;
            }

            OrthogonalEdge2i edge = polygon.edges().get(previousIndex);
            if (!isSameStraightFace(edge, horizontal, coordinate))
            {
                break;
            }

            startEdgeIndex = previousIndex;
        }

        int endEdgeIndex = anchorEdgeIndex;
        while (true)
        {
            int nextIndex = (endEdgeIndex + 1) % edgeCount;
            if (nextIndex == startEdgeIndex)
            {
                break;
            }

            OrthogonalEdge2i edge = polygon.edges().get(nextIndex);
            if (!isSameStraightFace(edge, horizontal, coordinate))
            {
                break;
            }

            endEdgeIndex = nextIndex;
        }

        return new FaceRun(startEdgeIndex, endEdgeIndex, horizontal);
    }

    private static boolean isSameStraightFace(@NotNull OrthogonalEdge2i edge, boolean horizontal, int coordinate)
    {
        if (horizontal)
        {
            return edge.isHorizontal() && edge.start().z() == coordinate;
        }

        return edge.isVertical() && edge.start().x() == coordinate;
    }

    private static @Nullable Integer selectResizeSubsegment(
            @NotNull Player player,
            @NotNull OrthogonalPolygon polygon,
            @NotNull FaceRun faceRun,
            @NotNull OrthogonalPoint2i target)
    {
        int targetCoordinate = faceRun.horizontal() ? target.x() : target.z();
        Integer targetEdgeIndex = locateResizeSubsegment(polygon, faceRun, targetCoordinate);
        if (targetEdgeIndex != null)
        {
            return targetEdgeIndex;
        }

        int playerCoordinate = faceRun.horizontal()
                ? player.getLocation().getBlockX()
                : player.getLocation().getBlockZ();
        return locateResizeSubsegment(polygon, faceRun, playerCoordinate);
    }

    private static @Nullable Integer locateResizeSubsegment(
            @NotNull OrthogonalPolygon polygon,
            @NotNull FaceRun faceRun,
            int tangentCoordinate)
    {
        int edgeIndex = faceRun.startEdgeIndex();
        while (true)
        {
            OrthogonalEdge2i edge = polygon.edges().get(edgeIndex);
            int min = faceRun.horizontal() ? edge.minX() : edge.minZ();
            int max = faceRun.horizontal() ? edge.maxX() : edge.maxZ();
            if (tangentCoordinate > min && tangentCoordinate < max)
            {
                return edgeIndex;
            }

            if (edgeIndex == faceRun.endEdgeIndex())
            {
                break;
            }

            edgeIndex = (edgeIndex + 1) % polygon.edges().size();
        }

        return null;
    }

    private static final class FaceRun
    {
        private final int startEdgeIndex;
        private final int endEdgeIndex;
        private final boolean horizontal;

        private FaceRun(int startEdgeIndex, int endEdgeIndex, boolean horizontal)
        {
            this.startEdgeIndex = startEdgeIndex;
            this.endEdgeIndex = endEdgeIndex;
            this.horizontal = horizontal;
        }

        int startEdgeIndex()
        {
            return startEdgeIndex;
        }

        int endEdgeIndex()
        {
            return endEdgeIndex;
        }

        boolean horizontal()
        {
            return horizontal;
        }
    }
}
