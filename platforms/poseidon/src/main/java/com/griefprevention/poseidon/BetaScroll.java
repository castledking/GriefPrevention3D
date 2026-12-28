package com.griefprevention.poseidon;

import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.claims.ClaimSnapshot;
import com.griefprevention.legacy.LegacyClaims;
import com.griefprevention.legacy.LegacyScroll;
import com.griefprevention.messages.MessageKey;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.UUID;
import java.util.function.BooleanSupplier;

import static com.griefprevention.poseidon.EarlyBukkit.send;

/** Beta has no server-to-client slot correction. Keep the original tool in its slot while scrolling. */
final class BetaScroll
{
    private final World world;
    private final int slot;
    private final BooleanSupplier holdsTool;
    private final int maxY;
    private final LegacyScroll edit;

    private BetaScroll(Player player, int slot, BooleanSupplier holdsTool, ClaimSnapshot selected, int maxY)
    {
        this.world = player.getWorld();
        this.slot = slot;
        this.holdsTool = holdsTool;
        this.maxY = maxY;
        this.edit = new LegacyScroll(selected, slot);
    }

    private static double[] ray(Player player)
    {
        Location eye = player.getEyeLocation();
        Vector look = eye.getDirection();
        return new double[]{eye.getX(), eye.getY(), eye.getZ(), look.getX(), look.getY(), look.getZ()};
    }

    static boolean permitted(Player player)
    {
        return player.hasPermission("griefprevention.claims") && player.hasPermission("griefprevention.scrollresize");
    }

    static BetaScroll start(Player player, UUID id, LegacyClaims claims, BetaSettings settings, EarlyBukkit plugin)
    {
        int slot = player.getInventory().getHeldItemSlot();
        BooleanSupplier holdsTool = plugin.shovelInSlot(player, slot);
        if (holdsTool == null)
        {
            send(player, "§c" + settings.messages.text(MessageKey.SCROLL_RESIZE_NEED_TOOL));
            return null;
        }
        Location at = player.getLocation();
        ClaimSnapshot target = LegacyScroll.target(claims, at.getWorld().getName(),
                new int[]{at.getBlockX(), at.getBlockY(), at.getBlockZ()}, ray(player));
        if (target == null)
        {
            send(player, "§c" + settings.message("HistoricalScrollTarget",
                    "Stand inside a shaped subdivision or aim at it with your shovel."));
            return null;
        }
        if (!claims.canEdit(id, target, player.hasPermission("griefprevention.adminclaims")))
        {
            send(player, "§c" + settings.messages.text(MessageKey.NO_PERMISSION_FOR_COMMAND));
            return null;
        }
        return new BetaScroll(player, slot, holdsTool, target, plugin.maxY);
    }

    boolean valid(Player player, UUID id, LegacyClaims claims)
    {
        return id != null && player.getWorld() == world && !player.isDead() && !edit.expired()
                && holdsTool.getAsBoolean() && permitted(player)
                && claims.canEdit(id, edit.selected, player.hasPermission("griefprevention.adminclaims"));
    }

    void cancelled(Player player, BetaSettings settings)
    {
        send(player, "§e" + settings.messages.text(edit.expired()
                ? MessageKey.SCROLL_RESIZE_TIMED_OUT : MessageKey.SCROLL_RESIZE_CANCELLED));
    }

    void remind(Player player, BetaSettings settings, int selected)
    {
        if (selected != slot && holdsTool.getAsBoolean())
            send(player, "§e" + settings.message("BetaScrollReturnSlot",
                    "Select hotbar slot {0} to use your claim tool again.", slot + 1));
    }

    void show(Player player, BetaInspection inspection)
    {
        inspection.preview(player, edit.preview(), player.getLocation().getBlockY());
    }

    boolean step(Player player, int previous, int next, BetaSettings settings, BetaInspection inspection)
    {
        int delta = edit.scroll(previous, next);
        if (delta == 0) return false;
        if (!edit.move(ray(player), delta, 0, maxY))
        {
            send(player, "§c" + settings.messages.text(MessageKey.SCROLL_RESIZE_LIMIT));
            return true;
        }
        ClaimBounds bounds = edit.preview().bounds();
        String size = settings.message("ScrollResizeSizeShaped", "{0} blocks", bounds.area());
        send(player, "§e" + size + (edit.selected.threeDimensional()
                ? " (Y " + bounds.minY() + "-" + bounds.maxY() + ")" : ""));
        show(player, inspection);
        return true;
    }

    boolean apply(Player player, UUID id, LegacyClaims claims, BetaSettings settings)
    {
        ClaimBounds bounds = edit.preview().bounds();
        if (bounds.equals(edit.selected.bounds()))
        {
            send(player, "§e" + settings.messages.text(MessageKey.SCROLL_RESIZE_UNCHANGED));
            return true;
        }
        return claims.resizeShapedSubdivision(id, player.hasPermission("griefprevention.adminclaims"),
                world.getName(), edit.selected, bounds, line -> send(player, line)) != null;
    }
}
