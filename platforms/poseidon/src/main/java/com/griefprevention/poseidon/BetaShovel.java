package com.griefprevention.poseidon;

import com.griefprevention.claims.ClaimSnapshot;
import com.griefprevention.legacy.LegacyClaims;
import com.griefprevention.legacy.LegacyDrawing;
import com.griefprevention.legacy.LegacyShovel;
import com.griefprevention.legacy.LegacyShovelMode;
import com.griefprevention.messages.MessageKey;
import com.griefprevention.protection.BlockPoint;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;

import static com.griefprevention.poseidon.EarlyBukkit.send;

/** Per-player, main-thread selection. Switching away cancels an unfinished drawing. */
final class BetaShovel
{
    private static final class Held
    {
        final World world;
        int ticks;
        LegacyShovel selection;
        LegacyDrawing drawing;
        BetaScroll scroll;
        int revision;
        boolean showing;

        Held(World world) { this.world = world; }
    }

    private final Map<Player, Held> held = new IdentityHashMap<>();
    private final EarlyBukkit plugin;
    private final LegacyClaims claims;
    private final BetaSettings settings;
    private final BetaInspection inspection;

    BetaShovel(EarlyBukkit plugin, LegacyClaims claims, BetaSettings settings, BetaInspection inspection)
    {
        this.plugin = plugin;
        this.claims = claims;
        this.settings = settings;
        this.inspection = inspection;
    }

    void cancel(Player player)
    {
        Held state = held.remove(player);
        if (state != null && state.showing) inspection.clear(player);
    }

    void resetSelection(Player player)
    {
        Held state = held.get(player);
        if (state == null) return;
        state.selection = null;
        state.drawing = null;
        state.scroll = null;
        state.revision++;
        if (state.showing) inspection.clear(player);
        state.showing = false;
    }

    // Also catch a kit delivered directly into the selected slot, which emits no slot-change event.
    void tick(Player player, UUID id)
    {
        Held active = held.get(player);
        if (active != null && active.scroll != null)
        {
            if (!active.scroll.valid(player, id, claims)) cancelScroll(player);
            return;
        }
        ItemStack hand = player.getItemInHand();
        if (hand == null || hand.getTypeId() != settings.modificationToolId)
        {
            cancel(player);
            return;
        }
        Held state = equipped(player);
        if (state.ticks >= 15 || ++state.ticks != 15 || !player.hasPermission("griefprevention.claims")) return;
        String mode = settings.messages.equipMode(claims.shovelMode(id), claims.tools.allowBasicClaims);
        if (mode == null) return;
        send(player, "§b" + mode);
        Location at = player.getLocation();
        claims.command(id, false, state.world.getName(), at.getBlockX(), at.getBlockY(), at.getBlockZ(),
                new String[]{"blocks"}, line -> send(player, line), ignored -> {});
        if (state.selection != null || state.showing) return;
        ClaimSnapshot here = claim(at);
        if (here != null && claims.canEdit(id, here, player.hasPermission("griefprevention.adminclaims")))
        {
            inspection.preview(player, here, at.getBlockY());
            state.showing = true;
        }
    }

    void startScroll(Player player, UUID id)
    {
        BetaScroll scroll = BetaScroll.start(player, id, claims, settings, plugin);
        if (scroll == null) return;
        cancel(player);
        Held state = equipped(player);
        state.scroll = scroll;
        state.showing = true;
        scroll.show(player, inspection);
        send(player, "§e" + settings.messages.text(MessageKey.SCROLL_RESIZE_START));
    }

    boolean cancelScroll(Player player)
    {
        return cancelScroll(player, player.getInventory().getHeldItemSlot());
    }

    private boolean cancelScroll(Player player, int selected)
    {
        Held state = held.get(player);
        if (state == null || state.scroll == null) return false;
        state.scroll.cancelled(player, settings);
        state.scroll.remind(player, settings, selected);
        cancel(player);
        return true;
    }

    void switchSlot(Player player, int previous, int next)
    {
        if (previous == next) return;
        Held state = held.get(player);
        if (state == null || state.scroll == null) cancel(player);
        // Beta fires the event before the server commits the new slot.
        else if (!state.scroll.valid(player, plugin.actor(player), claims)
                || !state.scroll.step(player, previous, next, settings, inspection)) cancelScroll(player, next);
    }

    boolean applyScroll(Player player)
    {
        Held state = held.get(player);
        if (state == null || state.scroll == null) return false;
        UUID id = plugin.actor(player);
        if (!state.scroll.valid(player, id, claims)) cancelScroll(player);
        else if (state.scroll.apply(player, id, claims, settings))
        {
            held.remove(player);
            state.scroll.remind(player, settings, player.getInventory().getHeldItemSlot());
            state.scroll.show(player, inspection);
            plugin.recheckWindows();
        }
        // The newly selected slot could contain a placeable block. Always consume this click.
        plugin.refreshHand(player);
        return true;
    }

    private Held equipped(Player player)
    {
        Held state = held.get(player);
        if (state != null && state.world == player.getWorld()) return state;
        cancel(player);
        state = new Held(player.getWorld());
        held.put(player, state);
        return state;
    }

    private ClaimSnapshot claim(Location point)
    {
        return claims.at(point.getWorld().getName(), point.getBlockX(), point.getBlockY(), point.getBlockZ());
    }

    boolean click(Player player, UUID id, Location point)
    {
        if (point == null) point = BetaInspection.target(player.getEyeLocation(), settings.distance, plugin.maxY);
        if (point == null || point.getWorld() != player.getWorld())
        {
            send(player, "§c" + settings.messages.text(MessageKey.TOO_FAR_AWAY));
            return false;
        }
        Held state = equipped(player);
        boolean admin = player.hasPermission("griefprevention.adminclaims");
        LegacyShovelMode mode = claims.shovelMode(id);
        if (state.drawing != null && state.drawing.mode != mode)
        {
            // Administrative authority can disappear between corners, even without a mode command.
            resetSelection(player);
            send(player, "§c" + settings.messages.text(MessageKey.NO_PERMISSION_FOR_COMMAND));
            return false;
        }
        BlockPoint corner = new BlockPoint(point.getBlockX(), point.getBlockY(), point.getBlockZ());
        if (mode != LegacyShovelMode.BASIC && mode != LegacyShovelMode.ADMIN)
        {
            if (!canDraw(player, mode) || (state.drawing != null && state.drawing.resizing()
                    && !player.hasPermission("griefprevention.extendclaim")))
            {
                resetSelection(player);
                send(player, "§c" + settings.messages.text(MessageKey.NO_PERMISSION_FOR_COMMAND));
                return false;
            }
            if (state.drawing == null) state.drawing = new LegacyDrawing(mode);
            ClaimSnapshot result = state.drawing.click(claims, settings.messages, id, admin, state.world.getName(),
                    corner, line -> send(player, line),
                    corners -> preview(player, state, () -> inspection.corners(player, corners)));
            if (result == null) return false;
            state.drawing = null;
            preview(player, state, () -> inspection.preview(player, result, corner.y()));
            return true;
        }
        boolean administrative = mode == LegacyShovelMode.ADMIN;
        if (state.selection != null && state.selection.administrative != administrative) resetSelection(player);
        if (state.selection == null)
        {
            ClaimSnapshot at = claim(point);
            if (at != null)
            {
                if (!claims.canEdit(id, at, admin))
                {
                    inspection.denied(player, point, MessageKey.CREATE_CLAIM_FAIL_OVERLAP_OTHER_PLAYER);
                    return false;
                }
                if (!LegacyShovel.isResizeCorner(at, point.getBlockX(), point.getBlockZ()))
                {
                    inspection.preview(player, at, point.getBlockY());
                    state.showing = true;
                    send(player, "§c" + settings.messages.text(MessageKey.CREATE_CLAIM_FAIL_OVERLAP));
                    return false;
                }
            }
            if (!allowed(player, at)) return false;
            state.selection = new LegacyShovel(corner, at, administrative);
            send(player, "§e" + settings.messages.text(at == null ? MessageKey.CLAIM_START : MessageKey.RESIZE_START));
            if (at == null) preview(player, state, () -> inspection.corners(player, Collections.singletonList(corner)));
            else preview(player, state, () -> inspection.preview(player, at, corner.y()));
            return false;
        }
        if (!allowed(player, state.selection.resizing))
        {
            cancel(player);
            return false;
        }
        ClaimSnapshot result = state.selection.finish(claims, id, admin, state.world.getName(),
                point.getBlockX(), point.getBlockZ(), line -> send(player, line));
        if (result == null) return false;
        state.selection = null;
        preview(player, state, () -> inspection.preview(player, result, corner.y()));
        return true;
    }

    // Check the same nodes on mode entry and every click, including the height confirmation.
    static boolean canDraw(Player player, LegacyShovelMode mode)
    {
        if (mode == null) return false;
        switch (mode)
        {
            case BASIC_3D:
                return player.hasPermission("griefprevention.3dclaims")
                        && player.hasPermission("griefprevention.createclaims");
            case SUBDIVIDE: return player.hasPermission("griefprevention.subdivideclaims");
            case SUBDIVIDE_3D: return player.hasPermission("griefprevention.3dsubdivideclaims");
            case SHAPED: return player.hasPermission("griefprevention.shapedclaims");
            case SHAPED_SUBDIVIDE: return player.hasPermission("griefprevention.shapedsubdivideclaims");
            case SHAPED_SUBDIVIDE_3D:
                return player.hasPermission("griefprevention.3dshapedsubdivideclaims")
                        && player.hasPermission("griefprevention.shapedsubdivideclaims")
                        && player.hasPermission("griefprevention.3dsubdivideclaims");
            case ADMIN_3D:
                return player.hasPermission("griefprevention.3dadminclaims")
                        && player.hasPermission("griefprevention.adminclaims");
            default: return false;
        }
    }

    private boolean allowed(Player player, ClaimSnapshot resizing)
    {
        if (player.hasPermission(resizing == null ? "griefprevention.createclaims" : "griefprevention.extendclaim"))
            return true;
        send(player, "§c" + settings.messages.text(MessageKey.NO_PERMISSION_FOR_COMMAND));
        return false;
    }

    // CraftBukkit refreshes the real block after a cancelled click. Draw only the newest
    // selection on the next tick, even if several clicks or a mode change came in together.
    private void preview(Player player, Held state, Runnable show)
    {
        int revision = ++state.revision;
        plugin.host.getServer().getScheduler().scheduleSyncDelayedTask(plugin.host, () -> {
            if (held.get(player) != state || state.revision != revision || player.getWorld() != state.world) return;
            show.run();
            state.showing = true;
        }, 1L);
    }
}
