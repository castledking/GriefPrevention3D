package com.griefprevention.legacy;

import com.griefprevention.claims.ClaimSnapshot;
import com.griefprevention.messages.MessageKey;
import com.griefprevention.protection.BlockPoint;

import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/** One player's unfinished shovel edit. The adapter owns the held slot and the preview's lifetime. */
public final class LegacySelection
{
    private LegacyShovel rectangle;
    private LegacyDrawing drawing;

    public boolean pending()
    {
        return rectangle != null || drawing != null;
    }

    public boolean click(LegacyClaims claims, LegacyMessages messages, UUID id, boolean admin, String world,
            BlockPoint point, Consumer<String> reply, Consumer<List<BlockPoint>> corners, Consumer<ClaimSnapshot> outline)
    {
        LegacyShovelMode mode = claims.shovelMode(id);
        boolean administrative = mode == LegacyShovelMode.ADMIN;
        if (drawing != null && drawing.mode != mode || rectangle != null &&
                (rectangle.administrative != administrative || (!administrative && mode != LegacyShovelMode.BASIC)))
        {
            rectangle = null;
            drawing = null;
            corners.accept(Collections.emptyList());
            return false;
        }
        ClaimSnapshot result;
        if (mode != LegacyShovelMode.BASIC && !administrative)
        {
            if (drawing == null) drawing = new LegacyDrawing(mode);
            result = drawing.click(claims, messages, id, admin, world, point, reply, corners);
        }
        else if (rectangle == null)
        {
            ClaimSnapshot at = claims.at(world, point.x(), point.y(), point.z());
            if (at != null && !claims.canEdit(id, at, admin))
            {
                reply.accept("§c" + messages.text(MessageKey.CREATE_CLAIM_FAIL_OVERLAP_OTHER_PLAYER, claims.ownerName(at)));
                return false;
            }
            if (at != null && !LegacyShovel.isResizeCorner(at, point.x(), point.z()))
            {
                outline.accept(at);
                reply.accept("§c" + messages.text(MessageKey.CREATE_CLAIM_FAIL_OVERLAP));
                return false;
            }
            rectangle = new LegacyShovel(point, at, administrative);
            reply.accept("§e" + messages.text(at == null ? MessageKey.CLAIM_START : MessageKey.RESIZE_START));
            if (at == null) corners.accept(Collections.singletonList(point));
            else outline.accept(at);
            return false;
        }
        else result = rectangle.finish(claims, id, admin, world, point.x(), point.z(), reply);

        if (result == null) return false;
        drawing = null;
        rectangle = null;
        outline.accept(result);
        return true;
    }
}
