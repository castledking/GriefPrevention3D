package com.griefprevention.historical;

import com.griefprevention.claims.ClaimSnapshot;
import com.griefprevention.legacy.LegacyClaims;
import com.griefprevention.legacy.LegacyDrawing;
import com.griefprevention.legacy.LegacyMarker;
import com.griefprevention.legacy.LegacyMessages;
import com.griefprevention.legacy.LegacyOutline;
import com.griefprevention.legacy.LegacyShovel;
import com.griefprevention.legacy.LegacyShovelMode;
import com.griefprevention.legacy.LegacyTarget;
import com.griefprevention.messages.MessageKey;
import com.griefprevention.protection.BlockPoint;
import net.minecraft.server.entity.living.player.ServerPlayerEntity;
import net.minecraft.world.World;

import java.util.List;
import java.util.UUID;

import static com.griefprevention.historical.HistoricalServer.Preview;
import static com.griefprevention.historical.HistoricalServer.world;

/** State belongs to one real client and one held tool. The packet's stack is never authoritative. */
final class HistoricalTools
{
    private final ServerPlayerEntity player;
    private final World level;
    private final int slot;
    private final boolean shovel;
    private int heldTicks;
    private int blockClick;
    private boolean suppressAir;
    private LegacyShovel selection;
    private Preview preview;
    private LegacyDrawing drawing;

    HistoricalTools(ServerPlayerEntity player, boolean shovel)
    {
        this.player = player;
        this.level = player.world;
        this.slot = player.inventory.selectedSlot;
        this.shovel = shovel;
    }

    boolean equipped(ServerPlayerEntity current, boolean holdingShovel)
    {
        return current == player && current.world == level && slot == current.inventory.selectedSlot
                && shovel == holdingShovel;
    }

    void cancel(UUID id)
    {
        if (selection != null || drawing != null) HistoricalServer.clearPreview(player, id, preview);
    }

    void tick(LegacyClaims claims, LegacyMessages messages, UUID id)
    {
        if (!shovel || heldTicks >= 15 || ++heldTicks != 15) return;
        LegacyShovelMode mode = claims.shovelMode(id);
        if (mode != LegacyShovelMode.BASIC && mode != LegacyShovelMode.ADMIN) return;
        Game.message(player, "§b" + (claims.adminMode(id) ? messages.text(MessageKey.ADMIN_CLAIMS_MODE)
                : messages.message("ShovelBasicClaimMode", "Shovel returned to basic claims mode.")));
        int x = (int) Math.floor(player.x), y = (int) Math.floor(player.y), z = (int) Math.floor(player.z);
        claims.command(id, false, world(level), x, y, z, new String[]{"blocks"},
                line -> Game.message(player, line), ignored -> {});
        if (selection != null || preview != null) return;
        ClaimSnapshot here = claims.at(world(level), x, y, z);
        if (here != null && claims.canEdit(id, here, Game.admin(player))) show(id, here, y);
    }

    private void show(UUID id, ClaimSnapshot claim, int y)
    {
        preview = HistoricalServer.preview(player, id);
        outline(claim, y);
    }

    private void outline(ClaimSnapshot claim, int y)
    {
        LegacyOutline.show(claim, y, (point, marker) -> preview.show(player, point, marker), preview);
    }

    static double[] eyeRay(ServerPlayerEntity player)
    {
        double yaw = Math.toRadians(player.yaw), pitch = Math.toRadians(player.pitch);
        return new double[]{player.x, player.y + player.getEyeHeight(), player.z,
                -Math.sin(yaw) * Math.cos(pitch), -Math.sin(pitch), Math.cos(yaw) * Math.cos(pitch)};
    }

    private BlockPoint target(int x, int y, int z, int face, int distance)
    {
        double eye = player.y + player.getEyeHeight();
        if (face == 255)
        {
            double[] ray = eyeRay(player);
            return LegacyTarget.trace((bx, by, bz) -> by < 0 || by > Game.MAX_Y
                            || !level.isChunkLoaded(bx, by, bz) ? -1 : Game.blockId(level, bx, by, bz),
                    distance, ray[0], ray[1], ray[2], ray[3], ray[4], ray[5]);
        }
        double dx = x + 0.5 - player.x, dy = y + 0.5 - eye, dz = z + 0.5 - player.z;
        if (face < 0 || face > 5 || y < 0 || y > Game.MAX_Y || dx * dx + dy * dy + dz * dz > 36
                || !level.isChunkLoaded(x, y, z) || Game.blockId(level, x, y, z) == 0) return null;
        return new BlockPoint(x, y, z);
    }

    boolean click(LegacyClaims claims, LegacyMessages messages, UUID id, int ticks, int x, int y, int z, int face)
    {
        // Vanilla can follow a block click with a use-in-air packet for the very same right click.
        if (face == 255 && suppressAir && ticks - blockClick <= 1)
        {
            suppressAir = false;
            return false;
        }
        suppressAir = face != 255;
        blockClick = ticks;
        if (!shovel && player.isSneaking())
        {
            List<ClaimSnapshot> nearby = claims.nearby(world(level), (int) Math.floor(player.x),
                    (int) Math.floor(player.y), (int) Math.floor(player.z), claims.tools.radius);
            preview = HistoricalServer.preview(player, id);
            for (ClaimSnapshot claim : nearby)
            {
                if (preview.points.size() >= LegacyOutline.MAX_MARKERS) break;
                outline(claim, (int) Math.floor(player.y + player.getEyeHeight()));
            }
            Game.message(player, "§b" + messages.text(MessageKey.SHOW_NEARBY_CLAIMS, nearby.size()));
            return false;
        }
        BlockPoint point = target(x, y, z, face, claims.tools.distance);
        if (point == null)
        {
            Game.message(player, "§c" + messages.text(MessageKey.TOO_FAR_AWAY));
            return false;
        }
        ClaimSnapshot at = claims.at(world(level), point.x(), point.y(), point.z());
        if (!shovel)
        {
            preview = HistoricalServer.preview(player, id);
            if (at != null) outline(at, point.y());
            Game.message(player, "§b" + (at == null ? messages.text(MessageKey.BLOCK_NOT_CLAIMED)
                    : messages.text(MessageKey.BLOCK_CLAIMED, claims.ownerName(at))));
            return false;
        }
        boolean admin = Game.admin(player);
        LegacyShovelMode mode = claims.shovelMode(id);
        if (drawing != null && drawing.mode != mode)
        {
            cancel(id);
            drawing = null;
            return false;
        }
        if (mode != LegacyShovelMode.BASIC && mode != LegacyShovelMode.ADMIN)
            return draw(claims, messages, id, admin, mode, point);
        boolean administrative = mode == LegacyShovelMode.ADMIN;
        if (selection != null && selection.administrative != administrative)
        {
            cancel(id);
            selection = null;
        }
        if (selection == null)
        {
            if (at != null && !claims.canEdit(id, at, admin))
            {
                Game.message(player, "§c" + messages.text(MessageKey.CREATE_CLAIM_FAIL_OVERLAP_OTHER_PLAYER,
                        claims.ownerName(at)));
                return false;
            }
            if (at != null && !LegacyShovel.isResizeCorner(at, point.x(), point.z()))
            {
                show(id, at, point.y());
                Game.message(player, "§c" + messages.text(MessageKey.CREATE_CLAIM_FAIL_OVERLAP));
                return false;
            }
            selection = new LegacyShovel(point, at, administrative);
            Game.message(player, "§e" + messages.text(at == null ? MessageKey.CLAIM_START : MessageKey.RESIZE_START));
            if (at == null)
            {
                preview = HistoricalServer.preview(player, id);
                preview.show(player, point, LegacyMarker.CORNER);
            }
            else show(id, at, point.y());
            return false;
        }
        ClaimSnapshot result = selection.finish(claims, id, admin, world(level), point.x(), point.z(),
                line -> Game.message(player, line));
        if (result == null) return false;
        selection = null;
        show(id, result, point.y());
        return true;
    }

    private boolean draw(LegacyClaims claims, LegacyMessages messages, UUID id, boolean admin,
                         LegacyShovelMode mode, BlockPoint point)
    {
        if (drawing == null) drawing = new LegacyDrawing(mode);
        ClaimSnapshot result = drawing.click(claims, messages, id, admin, world(level), point,
                line -> Game.message(player, line), corners -> {
                    preview = HistoricalServer.preview(player, id);
                    for (BlockPoint corner : corners) preview.show(player, corner, LegacyMarker.CORNER);
                });
        if (result == null) return false;
        drawing = null;
        show(id, result, point.y());
        return true;
    }
}
