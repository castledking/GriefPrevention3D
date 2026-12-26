package com.griefprevention.poseidon;

import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.claims.ClaimSnapshot;
import com.griefprevention.legacy.LegacyClaims;
import com.griefprevention.messages.MessageKey;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;

import static com.griefprevention.poseidon.PoseidonPlugin.send;

/** Per-player, main-thread selection. Switching away cancels an unfinished rectangle. */
final class BetaShovel
{
    private static final class Held
    {
        final World world;
        int ticks;
        Location first;
        ClaimSnapshot resizing;
        boolean administrative, showing;

        Held(World world) { this.world = world; }
    }

    private final Map<Player, Held> held = new IdentityHashMap<>();
    private final PoseidonPlugin plugin;
    private final LegacyClaims claims;
    private final BetaSettings settings;
    private final BetaInspection inspection;

    BetaShovel(PoseidonPlugin plugin, LegacyClaims claims, BetaSettings settings, BetaInspection inspection)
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
        state.first = null;
        state.resizing = null;
        if (state.showing) inspection.clear(player);
        state.showing = false;
    }

    // Also catch a kit delivered directly into the selected slot, which emits no slot-change event.
    void tick(Player player, UUID id)
    {
        ItemStack hand = player.getItemInHand();
        if (hand == null || hand.getTypeId() != settings.modificationToolId)
        {
            cancel(player);
            return;
        }
        Held state = equipped(player);
        if (state.ticks >= 15 || ++state.ticks != 15 || !player.hasPermission("griefprevention.claims")) return;
        if (claims.adminMode(id)) send(player, "§b" + settings.messages.text(MessageKey.ADMIN_CLAIMS_MODE));
        else send(player, "§b" + settings.message("ShovelBasicClaimMode", "Shovel returned to basic claims mode."));
        Location at = player.getLocation();
        claims.command(id, false, state.world.getName(), at.getBlockX(), at.getBlockY(), at.getBlockZ(),
                new String[]{"blocks"}, line -> send(player, line), ignored -> {});
        if (state.first != null || state.showing) return;
        ClaimSnapshot here = claim(at);
        if (here != null && claims.canEdit(id, here, player.hasPermission("griefprevention.adminclaims")))
        {
            inspection.preview(player, here, at.getBlockY());
            state.showing = true;
        }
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
        if (point == null) point = BetaInspection.target(player.getEyeLocation(), settings.distance);
        if (point == null || point.getWorld() != player.getWorld())
        {
            send(player, "§c" + settings.messages.text(MessageKey.TOO_FAR_AWAY));
            return false;
        }
        Held state = equipped(player);
        boolean admin = player.hasPermission("griefprevention.adminclaims");
        boolean administrative = claims.adminMode(id);
        if (state.first != null && state.administrative != administrative) resetSelection(player);
        if (state.first == null)
        {
            ClaimSnapshot at = claim(point);
            if (at != null)
            {
                if (!claims.canEdit(id, at, admin))
                {
                    inspection.denied(player, point, MessageKey.CREATE_CLAIM_FAIL_OVERLAP_OTHER_PLAYER);
                    return false;
                }
                ClaimBounds b = at.bounds();
                if (at.threeDimensional() || at.subdivision() || b.isShaped()
                        || (point.getBlockX() != b.minX() && point.getBlockX() != b.maxX())
                        || (point.getBlockZ() != b.minZ() && point.getBlockZ() != b.maxZ()))
                {
                    inspection.preview(player, at, point.getBlockY());
                    state.showing = true;
                    send(player, "§c" + settings.messages.text(MessageKey.CREATE_CLAIM_FAIL_OVERLAP));
                    return false;
                }
            }
            if (!allowed(player, at)) return false;
            state.first = point;
            state.resizing = at;
            state.administrative = administrative;
            send(player, "§e" + settings.messages.text(at == null ? MessageKey.CLAIM_START : MessageKey.RESIZE_START));
            // CraftBukkit sends a real block refresh after a cancelled click. Draw on the next tick.
            preview(player, state, point, at);
            return false;
        }
        if (!allowed(player, state.resizing))
        {
            cancel(player);
            return false;
        }
        int x = state.first.getBlockX(), z = state.first.getBlockZ();
        if (x == point.getBlockX() && z == point.getBlockZ()) return false;
        if (state.resizing != null)
        {
            ClaimBounds old = state.resizing.bounds();
            x = x == old.minX() ? old.maxX() : old.minX();
            z = z == old.minZ() ? old.maxZ() : old.minZ();
        }
        ClaimSnapshot result = claims.drawRectangle(id, admin, state.world.getName(), x, z,
                point.getBlockX(), point.getBlockZ(), state.resizing, line -> send(player, line));
        if (result == null) return false;
        state.first = null;
        state.resizing = null;
        preview(player, state, point, result);
        return true;
    }

    private boolean allowed(Player player, ClaimSnapshot resizing)
    {
        if (player.hasPermission(resizing == null ? "griefprevention.createclaims" : "griefprevention.extendclaim"))
            return true;
        send(player, "§c" + settings.messages.text(MessageKey.NO_PERMISSION_FOR_COMMAND));
        return false;
    }

    private void preview(Player player, Held state, Location at, ClaimSnapshot selected)
    {
        Location expected = state.first;
        plugin.getServer().getScheduler().scheduleSyncDelayedTask(plugin, () -> {
            if (held.get(player) != state || state.first != expected || player.getWorld() != state.world) return;
            if (selected == null) inspection.corner(player, at);
            else inspection.preview(player, selected, at.getBlockY());
            state.showing = true;
        }, 1L);
    }
}
