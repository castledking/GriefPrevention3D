package com.griefprevention.forge.runtime;

import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.claims.ClaimSnapshot;
import com.griefprevention.legacy.LegacyMarker;
import com.griefprevention.legacy.LegacyMessages;
import com.griefprevention.legacy.LegacyScroll;
import com.griefprevention.legacy.LegacySelection;
import com.griefprevention.legacy.LegacyShovelMode;
import com.griefprevention.legacy.LegacyTarget;
import com.griefprevention.messages.MessageKey;
import com.griefprevention.protection.BlockPoint;
import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.server.S09PacketHeldItemChange;
import net.minecraft.world.World;

import java.util.List;
import java.util.UUID;

import static com.griefprevention.forge.runtime.ForgeProtection.key;
import static com.griefprevention.forge.runtime.ForgeProtection.send;
import static com.griefprevention.forge.runtime.ForgeProtection.store;

/** A single real player's tool session. Never trust the stack supplied with a use packet. */
final class ForgeTools
{
    private final ForgeProtection server;
    private final LegacyMessages messages;
    private final EntityPlayerMP player;
    private final UUID id;
    private final World world;
    private final int slot;
    private final Item item;
    private final boolean shovel;
    private LegacySelection selection = new LegacySelection();
    private LegacyScroll scroll;
    private int heldTicks;
    private boolean suppressAir;
    private int lastClick;

    ForgeTools(ForgeProtection server, LegacyMessages messages, EntityPlayerMP player, UUID id, boolean shovel)
    {
        this.server = server;
        this.messages = messages;
        this.player = player;
        this.id = id;
        this.shovel = shovel;
        world = player.field_70170_p;
        slot = player.field_71071_by.field_70461_c;
        item = player.func_71045_bC().func_77973_b();
    }

    boolean equipped()
    {
        // Forge can replace a stack with an equal copy after a cancelled block use.
        ItemStack held = player.func_71045_bC();
        return player.func_70089_S() && player.field_70170_p == world && player.field_71071_by.field_70461_c == slot
                && held != null && held.field_77994_a > 0 && held.func_77973_b() == item;
    }

    private boolean editable()
    {
        return equipped() && !scroll.expired() && store.canEdit(id, scroll.selected, server.isOperator(player));
    }

    private int x() { return (int) Math.floor(player.field_70165_t); }
    private int y() { return (int) Math.floor(player.field_70163_u); }
    private int z() { return (int) Math.floor(player.field_70161_v); }

    void tick()
    {
        if (scroll != null)
        {
            if (!editable()) cancel();
            return;
        }
        if (!shovel || heldTicks >= 15 || ++heldTicks != 15 || selection.pending()) return;
        LegacyShovelMode mode = store.shovelMode(id);
        if (mode != LegacyShovelMode.BASIC && mode != LegacyShovelMode.ADMIN) return;
        send(player, "§b" + (mode == LegacyShovelMode.ADMIN ? messages.text(MessageKey.ADMIN_CLAIMS_MODE)
                : messages.message("ShovelBasicClaimMode", "Shovel returned to basic claims mode.")));
        store.command(id, false, key(world), x(), y(), z(), new String[]{"blocks"},
                line -> send(player, line), ignored -> {});
        ClaimSnapshot here = store.at(key(world), x(), y(), z());
        if (here != null && store.canEdit(id, here, server.isOperator(player))) outline(here, y());
    }

    private double[] ray()
    {
        double yaw = Math.toRadians(player.field_70177_z), pitch = Math.toRadians(player.field_70125_A);
        return new double[]{player.field_70165_t, player.field_70163_u + player.func_70047_e(), player.field_70161_v,
                -Math.sin(yaw) * Math.cos(pitch), -Math.sin(pitch), Math.cos(yaw) * Math.cos(pitch)};
    }

    private int block(int x, int y, int z)
    {
        if (y < 0 || y > 255 || !world.func_72899_e(x, y, z)) return -1;
        return Block.func_149682_b(world.func_147439_a(x, y, z));
    }

    private BlockPoint target(int x, int y, int z, boolean air)
    {
        double[] r = ray();
        if (air) return LegacyTarget.trace(this::block, store.tools.distance, r[0], r[1], r[2], r[3], r[4], r[5]);
        double dx = x + .5 - r[0], dy = y + .5 - r[1], dz = z + .5 - r[2];
        return dx * dx + dy * dy + dz * dz <= 36 && block(x, y, z) > 0 ? new BlockPoint(x, y, z) : null;
    }

    private void outline(ClaimSnapshot claim, int height)
    {
        server.clearPreview(player);
        server.outline(player, claim, height);
    }

    /** True only after a saved edit. The caller immediately revalidates open windows. */
    boolean click(int bx, int by, int bz, boolean air, int tick)
    {
        // One right click can send both a block use and a use-in-air packet.
        if (air && suppressAir && tick - lastClick <= 1)
        {
            suppressAir = false;
            return false;
        }
        suppressAir = !air;
        lastClick = tick;
        heldTicks = 15; // A player already using the tool no longer needs the delayed equip hint.
        if (scroll != null) return apply();
        if (!shovel && player.func_70093_af())
        {
            List<ClaimSnapshot> nearby = store.nearby(key(world), x(), y(), z(), store.tools.radius);
            server.clearPreview(player);
            for (ClaimSnapshot claim : nearby)
                if (!server.outline(player, claim, y())) break;
            send(player, "§b" + messages.text(MessageKey.SHOW_NEARBY_CLAIMS, nearby.size()));
            return false;
        }
        BlockPoint point = target(bx, by, bz, air);
        if (point == null)
        {
            send(player, "§c" + messages.text(MessageKey.TOO_FAR_AWAY));
            return false;
        }
        if (!shovel)
        {
            server.inspect(player, point.x(), point.y(), point.z());
            return false;
        }
        return selection.click(store, messages, id, server.isOperator(player), key(world), point,
                line -> send(player, line), corners -> {
                    server.clearPreview(player);
                    for (BlockPoint corner : corners) server.show(player, corner, LegacyMarker.CORNER);
                }, claim -> outline(claim, point.y()));
    }

    void start()
    {
        ClaimSnapshot selected = LegacyScroll.target(store, key(world), new int[]{x(), y(), z()}, ray());
        if (selected == null)
            send(player, "§c" + messages.message("HistoricalScrollTarget",
                    "Stand inside a shaped subdivision or aim at it with your shovel."));
        else if (!store.canEdit(id, selected, server.isOperator(player)))
            send(player, "§c" + messages.text(MessageKey.NO_PERMISSION_FOR_COMMAND));
        else
        {
            selection = new LegacySelection();
            scroll = new LegacyScroll(selected, slot);
            outline(selected, y());
            send(player, "§e" + messages.text(MessageKey.SCROLL_RESIZE_START));
        }
    }

    boolean cancel()
    {
        if (scroll == null) return false;
        server.clearPreview(player);
        send(player, "§e" + messages.text(scroll.expired()
                ? MessageKey.SCROLL_RESIZE_TIMED_OUT : MessageKey.SCROLL_RESIZE_CANCELLED));
        scroll = null;
        return true;
    }

    void discard()
    {
        if (!cancel() && selection.pending()) server.clearPreview(player);
    }

    boolean step(int next)
    {
        if (scroll == null || !editable()) return false;
        int step = scroll.scroll(slot, next);
        if (step == 0) return false;
        player.field_71135_a.func_147359_a(new S09PacketHeldItemChange(slot));
        if (!scroll.move(ray(), step, 0, 255))
        {
            send(player, "§c" + messages.text(MessageKey.SCROLL_RESIZE_LIMIT));
            return true;
        }
        ClaimSnapshot proposed = scroll.preview();
        ClaimBounds bounds = proposed.bounds();
        outline(proposed, y());
        send(player, "§e" + messages.message("ScrollResizeSizeShaped", "{0} blocks", bounds.area())
                + (proposed.threeDimensional() ? " (Y " + bounds.minY() + "–" + bounds.maxY() + ")" : ""));
        return true;
    }

    private boolean apply()
    {
        if (!editable())
        {
            cancel();
            return false;
        }
        ClaimBounds proposed = scroll.preview().bounds();
        if (proposed.equals(scroll.selected.bounds()))
        {
            send(player, "§e" + messages.text(MessageKey.SCROLL_RESIZE_UNCHANGED));
            scroll = null;
            return false;
        }
        ClaimSnapshot saved = store.resizeShapedSubdivision(id, server.isOperator(player), key(world),
                scroll.selected, proposed, line -> send(player, line));
        if (saved == null) return false;
        scroll = null;
        outline(saved, y());
        return true;
    }
}
