package com.griefprevention.historical;

import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.claims.ClaimSnapshot;
import com.griefprevention.legacy.LegacyClaims;
import com.griefprevention.legacy.LegacyMessages;
import com.griefprevention.legacy.LegacyOutline;
import com.griefprevention.legacy.LegacyScroll;
import com.griefprevention.messages.MessageKey;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.server.entity.living.player.ServerPlayerEntity;
import net.minecraft.world.World;

import java.util.UUID;

import static com.griefprevention.historical.HistoricalServer.world;

/** A private, connection-bound preview. The server's original shovel must stay in its hotbar slot. */
final class HistoricalScroll
{
    private final LegacyScroll edit;
    private final World level;
    private final int toolSlot;
    private final ItemStack shovel;
    private HistoricalServer.Preview preview;

    private HistoricalScroll(ServerPlayerEntity player, ClaimSnapshot selected)
    {
        level = player.world;
        toolSlot = player.inventory.selectedSlot;
        shovel = player.getItemInHand();
        edit = new LegacyScroll(selected, toolSlot);
    }

    static HistoricalScroll start(ServerPlayerEntity player, UUID id, Item tool, LegacyClaims claims, LegacyMessages messages)
    {
        ItemStack held = player.getItemInHand();
        if (!player.isAlive() || held == null || held.getItem() != tool)
        {
            Game.message(player, "§c" + messages.text(MessageKey.SCROLL_RESIZE_NEED_TOOL));
            return null;
        }
        int[] point = {(int) Math.floor(player.x), (int) Math.floor(player.y), (int) Math.floor(player.z)};
        ClaimSnapshot selected = LegacyScroll.target(claims, world(player.world), point, HistoricalTools.eyeRay(player));
        if (selected == null)
        {
            Game.message(player, "§c" + messages.message("HistoricalScrollTarget",
                    "Stand inside a shaped subdivision or aim at it with your shovel."));
            return null;
        }
        if (!claims.canEdit(id, selected, Game.admin(player)))
        {
            Game.message(player, "§c" + messages.text(MessageKey.NO_PERMISSION_FOR_COMMAND));
            return null;
        }
        HistoricalScroll active = new HistoricalScroll(player, selected);
        Game.message(player, "§e" + messages.text(MessageKey.SCROLL_RESIZE_START));
        active.show(player, id, selected);
        return active;
    }

    private void show(ServerPlayerEntity player, UUID id, ClaimSnapshot claim)
    {
        preview = HistoricalServer.preview(player, id);
        LegacyOutline.show(claim, (int) Math.floor(player.y), (point, marker) -> preview.show(player, point, marker), preview);
    }

    boolean valid(ServerPlayerEntity player, UUID id, LegacyClaims claims, Item tool)
    {
        return player.world == level && player.isAlive() && player.inventory.items[toolSlot] == shovel
                && shovel.size > 0 && shovel.getItem() == tool && !edit.expired()
                && claims.canEdit(id, edit.selected, Game.admin(player));
    }

    void cancel(ServerPlayerEntity player, UUID id, LegacyMessages messages)
    {
        HistoricalServer.clearPreview(player, id, preview);
        Game.message(player, "§e" + messages.text(edit.expired()
                ? MessageKey.SCROLL_RESIZE_TIMED_OUT : MessageKey.SCROLL_RESIZE_CANCELLED));
    }

    boolean step(ServerPlayerEntity player, UUID id, int next, LegacyMessages messages)
    {
        int delta = edit.scroll(player.inventory.selectedSlot, next);
        if (delta == 0) return false;
        if (!edit.move(HistoricalTools.eyeRay(player), delta, 0, Game.MAX_Y))
        {
            Game.message(player, "§c" + messages.text(MessageKey.SCROLL_RESIZE_LIMIT));
            return true;
        }
        ClaimSnapshot proposed = edit.preview();
        ClaimBounds bounds = proposed.bounds();
        String size = messages.message("ScrollResizeSizeShaped", "{0} blocks", bounds.area());
        Game.message(player, "§e" + size + (proposed.threeDimensional()
                ? " (Y " + bounds.minY() + "–" + bounds.maxY() + ")" : ""));
        show(player, id, proposed);
        return true;
    }

    boolean apply(ServerPlayerEntity player, UUID id, LegacyClaims claims, LegacyMessages messages)
    {
        ClaimBounds proposed = edit.preview().bounds();
        if (proposed.equals(edit.selected.bounds()))
        {
            Game.message(player, "§e" + messages.text(MessageKey.SCROLL_RESIZE_UNCHANGED));
            show(player, id, edit.selected);
            return true;
        }
        ClaimSnapshot saved = claims.resizeShapedSubdivision(id, Game.admin(player), world(level), edit.selected,
                proposed, line -> Game.message(player, line));
        if (saved == null) return false;
        show(player, id, saved);
        return true;
    }
}
