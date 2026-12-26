package com.griefprevention.fabric;

import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.claims.ClaimPlacement;
import com.griefprevention.claims.ClaimSnapshot;
import com.griefprevention.claims.ClaimToolSettings;
import com.griefprevention.claims.editor.ClaimEditIntent;
import com.griefprevention.claims.editor.ClaimEditIntentType;
import com.griefprevention.claims.editor.ClaimEditResult;
import com.griefprevention.claims.editor.ClaimEditSource;
import com.griefprevention.claims.editor.ClaimEditTarget;
import com.griefprevention.claims.editor.ClaimEditTargetType;
import com.griefprevention.claims.editor.ClaimEditor;
import com.griefprevention.claims.editor.ClaimEditorMode;
import com.griefprevention.claims.editor.ClaimEditorSession;
import com.griefprevention.geometry.OrthogonalPoint2i;
import com.griefprevention.messages.MessageKey;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;

/** A new subdivision stays attached to the first click's parent and Y until saved or cancelled. */
final class ShapedSubdivisionDraft
{
    final long parentId;
    final String worldKey;
    final int anchorY;
    final boolean threeDimensional;
    private ClaimEditorSession session;

    ShapedSubdivisionDraft(UUID player, ClaimSnapshot parent, int anchorY, boolean threeDimensional)
    {
        this.parentId = Objects.requireNonNull(parent.id());
        this.worldKey = parent.worldKey();
        this.anchorY = anchorY;
        this.threeDimensional = threeDimensional;
        this.session = ClaimEditorSession.idle(player)
                .withMode(ClaimEditorMode.SHAPED, ClaimEditSource.TOOL)
                .withTarget(new ClaimEditTarget(ClaimEditTargetType.NEW_SUBDIVISION_CLAIM, this.parentId));
    }

    /** Checked on mode entry and again on every click, including the final height selection. */
    static @Nullable MessageKey denial(ClaimToolSettings settings, boolean threeDimensional, Predicate<String> has)
    {
        if (!settings.shaped().allowShapedSubdivisions()) return MessageKey.SHAPED_SUB_CLAIMS_DISABLED;
        if (threeDimensional && !settings.allow3DSubdivisions()) return MessageKey.SUBDIVISIONS_3D_DISABLED;
        if (!has.test(FabricPermissionDefaults.SHAPED_SUBDIVIDE_CLAIMS)
                || threeDimensional && (!has.test(FabricPermissionDefaults.SUBDIVIDE_CLAIMS_3D)
                || !has.test(FabricPermissionDefaults.SHAPED_SUBDIVIDE_CLAIMS_3D)))
        {
            return MessageKey.NO_PERMISSION_FOR_COMMAND;
        }
        return null;
    }

    static @Nullable MessageKey parentProblem(@Nullable ClaimSnapshot parent, boolean threeDimensional)
    {
        if (parent == null || parent.id() == null) return MessageKey.SHAPED_SUBDIVISION_NO_PARENT;
        if (!threeDimensional && parent.threeDimensional()) return MessageKey.SHAPED_SUBDIVISION_ON_3D_CLAIM;
        return null;
    }

    /** A normal boundary click edits a shaped child. Sneaking lets a new child share that edge. */
    static boolean startsReshape(@Nullable ClaimSnapshot claim, boolean volume, int x, int z, boolean sneaking)
    {
        if (sneaking || claim == null || claim.parentId() == null || !claim.bounds().isShaped()
                || claim.threeDimensional() != volume) return false;
        OrthogonalPoint2i point = new OrthogonalPoint2i(x, z);
        return claim.bounds().polygon().corners().contains(point)
                || !claim.bounds().polygon().edgeIndexesContainingInteriorPoint(point).isEmpty();
    }

    boolean closed()
    {
        return this.session.openPath() != null && this.session.openPath().closureReady()
                && this.session.preview().polygon() != null;
    }

    @NotNull List<OrthogonalPoint2i> points()
    {
        return this.session.openPath() == null ? Collections.emptyList() : this.session.openPath().points();
    }

    /** A rejected edge leaves the previous endpoint editable, even when a snapped edge crosses a notch. */
    @Nullable ClaimEditResult addCorner(ClaimEditor editor, ClaimSnapshot parent, int x, int z)
    {
        if (!parent.bounds().containsColumn(x, z)) return null;
        ClaimEditResult result = editor.apply(this.session, new ClaimEditIntent(
                ClaimEditIntentType.ADD_CORNER, ClaimEditSource.TOOL, null, this.parentId,
                new OrthogonalPoint2i(x, z), null, true, Collections.emptyList()));
        if (!result.success()) return result;
        List<OrthogonalPoint2i> points = result.session().openPath().points();
        if (points.size() > 1)
        {
            OrthogonalPoint2i a = points.get(points.size() - 2);
            OrthogonalPoint2i b = points.get(points.size() - 1);
            if (!ClaimPlacement.containsColumns(parent.bounds(),
                    ClaimBounds.rectangle(a.x(), this.anchorY, a.z(), b.x(), this.anchorY, b.z()))) return null;
        }
        this.session = result.session();
        return result;
    }

    /** Horizontal outline clicks never change the height. A final click on the anchor plane is one layer. */
    @Nullable ClaimBounds bounds(ClaimSnapshot parent, int otherY, int worldMin, int worldMax)
    {
        if (!closed() || !this.worldKey.equals(parent.worldKey()) || !Objects.equals(parent.id(), this.parentId)
                || parentProblem(parent, this.threeDimensional) != null) return null;
        ClaimBounds bounds = this.threeDimensional
                ? ClaimBounds.shaped(this.session.preview().polygon(), this.anchorY, otherY)
                : ClaimBounds.shaped(this.session.preview().polygon(), parent.bounds().minY(), worldMax);
        if (this.threeDimensional && (bounds.minY() < worldMin || bounds.maxY() > worldMax)) return null;
        return ClaimPlacement.fitsInParent(parent, bounds, this.threeDimensional) ? bounds : null;
    }
}
