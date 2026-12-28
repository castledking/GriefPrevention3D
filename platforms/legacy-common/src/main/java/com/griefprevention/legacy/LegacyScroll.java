package com.griefprevention.legacy;

import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.claims.ClaimSnapshot;
import com.griefprevention.claims.editor.ScrollResizeGeometry;
import com.griefprevention.protection.BlockPoint;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** A private preview. Only an explicit apply may replace the original subdivision. */
public final class LegacyScroll {
    public static final List<String> LABELS = Collections.unmodifiableList(Arrays.asList("scrollresize", "sr", "src", "scrollresizeclaim"));
    private static final List<String> ACTIONS = Arrays.asList("sr", "scrollresize");

    public static int commandLength(String[] parts)
    {
        String label = parts[0].toLowerCase(Locale.ROOT);
        if (label.startsWith("/")) label = label.substring(1);
        if (LABELS.contains(label)) return 1;
        return label.equals("claim") && parts.length > 1 && ACTIONS.contains(parts[1].toLowerCase(Locale.ROOT)) ? 2 : 0;
    }

    public static List<String> suggest(String[] parts, List<String> base)
    {
        List<String> extra;
        if (parts.length == 1) extra = LABELS;
        else if (parts.length == 2 && parts[0].equalsIgnoreCase("claim")) extra = ACTIONS;
        else if ((parts.length == 2 && LABELS.contains(parts[0].toLowerCase(Locale.ROOT)))
                || (parts.length == 3 && parts[0].equalsIgnoreCase("claim")
                && ACTIONS.contains(parts[1].toLowerCase(Locale.ROOT)))) extra = Arrays.asList("cancel");
        else return base;
        List<String> result = new ArrayList<>(base);
        String prefix = parts[parts.length - 1].toLowerCase(Locale.ROOT);
        for (String value : extra) if (value.startsWith(prefix) && !result.contains(value)) result.add(value);
        return result;
    }

    public final ClaimSnapshot selected;
    private ClaimBounds bounds;
    private int clientSlot;
    private long lastStep = System.nanoTime();

    public LegacyScroll(ClaimSnapshot selected, int slot) {
        this.selected = selected;
        this.bounds = selected.bounds();
        this.clientSlot = slot;
    }

    /** Prefer the subdivision at the player, otherwise trace the view ray (eye XYZ, direction XYZ). */
    public static ClaimSnapshot target(LegacyClaims claims, String world, int[] point, double[] ray) {
        ClaimSnapshot here = claims.at(world, point[0], point[1], point[2]);
        if (shaped(here)) return here;
        // Trace the virtual outline without loading terrain or modifying a single block.
        BlockPoint hit = LegacyTarget.trace((x, y, z) -> shaped(claims.at(world, x, y, z)) ? 1 : 0,
                Math.min(100, claims.tools.distance), ray[0], ray[1], ray[2], ray[3], ray[4], ray[5]);
        return hit == null ? null : claims.at(world, hit.x(), hit.y(), hit.z());
    }

    private static boolean shaped(ClaimSnapshot claim) {
        return claim != null && claim.subdivision() && claim.bounds().isShaped();
    }

    public boolean expired() { return System.nanoTime() - lastStep > 60_000_000_000L; }

    public int scroll(int previous, int next) {
        long now = System.nanoTime();
        if (now - lastStep > 250_000_000L) clientSlot = previous;
        int delta = ScrollResizeGeometry.scrollStep(previous, next, clientSlot);
        clientSlot = next;
        lastStep = now;
        return delta;
    }

    public boolean move(double[] ray, int step, int minY, int maxY) {
        ClaimBounds proposed = ScrollResizeGeometry.shapedStep(bounds, selected.threeDimensional(),
                ray[0], ray[1], ray[2], ray[3], ray[4], ray[5], step);
        if (proposed == null || proposed.minY() < minY || proposed.maxY() > maxY) return false;
        bounds = proposed;
        return true;
    }

    public ClaimSnapshot preview() {
        return new ClaimSnapshot(selected.id(), selected.worldKey(), selected.ownerId(), selected.parentId(),
                bounds, selected.threeDimensional(), true);
    }
}
