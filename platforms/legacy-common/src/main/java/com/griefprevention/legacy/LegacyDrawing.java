package com.griefprevention.legacy;

import com.griefprevention.claims.ClaimSnapshot;
import com.griefprevention.messages.MessageKey;
import com.griefprevention.protection.BlockPoint;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/** A single held shovel's unfinished selection. Discard on slot, world, session or mode changes. */
public final class LegacyDrawing
{
    public final LegacyShovelMode mode;
    private final List<BlockPoint> corners = new ArrayList<>();
    private ClaimSnapshot parent;
    private boolean choosingHeight;

    public LegacyDrawing(LegacyShovelMode mode)
    {
        this.mode = mode;
    }

    /** Progress calls preview, completion returns a persisted claim, and an invalid click preserves the selection. */
    public ClaimSnapshot click(LegacyClaims claims, LegacyMessages messages, UUID id, boolean admin, String world,
            BlockPoint point, Consumer<String> reply, Consumer<List<BlockPoint>> preview)
    {
        if (choosingHeight)
        {
            // A convenient height reference may lie outside the footprint. Never add it to the polygon.
            return claims.drawSelection(id, admin, world, mode, parent, corners, point.y(), reply);
        }
        if (corners.isEmpty())
        {
            ClaimSnapshot at = claims.at(world, point.x(), point.y(), point.z());
            if (mode.subdivision)
            {
                if (at == null || !claims.canEdit(id, at, admin))
                {
                    reply.accept("§c" + messages.text(MessageKey.NO_PERMISSION_FOR_COMMAND));
                    return null;
                }
                if ((!mode.volume && at.threeDimensional()) || (at.subdivision() && !claims.tools.allowNestedSubClaims))
                {
                    reply.accept("§c" + messages.text(MessageKey.RESIZE_FAIL_OVERLAP_SUBDIVISION));
                    return null;
                }
                parent = at;
            }
            else if (at != null)
            {
                reply.accept("§c" + messages.text(MessageKey.CREATE_CLAIM_FAIL_OVERLAP_SHORT));
                return null;
            }
        }
        else
        {
            BlockPoint first = corners.get(0);
            // The first corner defines the entire plane even when the terrain is uneven.
            if (mode.shaped && mode.volume) point = new BlockPoint(point.x(), first.y(), point.z());
            if (parent != null && !parent.bounds().contains(point.x(), point.y(), point.z(), !parent.threeDimensional()))
            {
                reply.accept("§c" + messages.text(MessageKey.RESIZE_FAIL_SUBDIVISION_EXCEEDS_PARENT));
                return null;
            }
            if (!mode.shaped)
            {
                if (first.equals(point)) return null;
                return claims.drawSelection(id, admin, world, mode, parent, Arrays.asList(first, point), reply);
            }
            if (sameColumn(first, point))
            {
                if (!mode.volume) return claims.drawSelection(id, admin, world, mode, parent, corners, reply);
                if (!claims.closeOutline(id, admin, world, parent, corners, reply)) return null;
                choosingHeight = true;
                preview.accept(Collections.unmodifiableList(corners));
                reply.accept("§e" + messages.text(MessageKey.SHAPED_SUBDIVISION_HEIGHT, first.y()));
                return null;
            }
            BlockPoint last = corners.get(corners.size() - 1);
            if (sameColumn(last, point)) return null;
            if (corners.size() >= 64 || (last.x() != point.x() && last.z() != point.z()))
            {
                reply.accept("§c" + messages.message("ShapedAxis",
                        "Choose a corner on the same X or Z as your previous corner."));
                return null;
            }
        }
        corners.add(point);
        preview.accept(Collections.unmodifiableList(corners));
        reply.accept("§e" + (mode.shaped ? messages.message("ShapedCornerPlaced",
                "Corner set. Click the first corner again to close the outline.")
                : messages.text(mode.subdivision ? MessageKey.SUBDIVISION_START : MessageKey.CLAIM_START)));
        return null;
    }

    private static boolean sameColumn(BlockPoint a, BlockPoint b)
    {
        return a.x() == b.x() && a.z() == b.z();
    }
}
