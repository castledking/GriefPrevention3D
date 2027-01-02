package com.griefprevention.protection;

import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.claims.ClaimSnapshot;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

/** Per-viewer, client-only faces of nearby PvP-safe claims. Entry checks are independent. */
public final class CombatBarrier {
    public static final int UPDATE_TICKS = 3;

    @FunctionalInterface
    public interface Zone {
        boolean safe(int x, int y, int z);
    }

    public interface View {
        boolean isAir(BlockPoint point);
        void show(BlockPoint point);
        void restore(BlockPoint point);
    }

    private Set<BlockPoint> shown = new HashSet<>();

    public static ClaimBounds area(int x, int y, int z, int radius) {
        int r = CombatBorderSettings.clampRadius(radius);
        return ClaimBounds.rectangle(x - r, y - r, z - r, x + r, y + r, z + r);
    }

    public boolean isEmpty() {
        return shown.isEmpty();
    }

    /** The client has already discarded the old world. */
    public void forget() {
        shown.clear();
    }

    public void clear(View view) {
        for (BlockPoint point : shown) view.restore(point);
        forget();
    }

    public void update(ClaimBounds area, Collection<ClaimSnapshot> nearby, Zone zone, View view) {
        int radius = (area.maxX() - area.minX()) / 2;
        int size = 2 * radius + 1;
        if (nearby.isEmpty() || zone.safe(area.minX() + radius, area.minY() + radius, area.minZ() + radius)) {
            clear(view);
            return;
        }

        // Membership can only change at a claim floor or one block above its ceiling.
        // A normal vertical wall needs just one plane of authoritative claim lookups.
        boolean[] changes = new boolean[size];
        for (ClaimSnapshot claim : nearby) {
            ClaimBounds bounds = claim.bounds();
            if (bounds.minY() > area.minY() && bounds.minY() <= area.maxY()) changes[bounds.minY() - area.minY()] = true;
            if (bounds.maxY() >= area.minY() && bounds.maxY() < area.maxY()) changes[bounds.maxY() - area.minY() + 1] = true;
        }
        boolean[][] layers = new boolean[size][];
        for (int y = 0; y < size; y++) {
            if (y > 0 && !changes[y]) {
                layers[y] = layers[y - 1];
                continue;
            }
            boolean[] layer = layers[y] = new boolean[size * size];
            for (int z = 0; z < size; z++) {
                for (int x = 0; x < size; x++) {
                    layer[z * size + x] = zone.safe(area.minX() + x, area.minY() + y, area.minZ() + z);
                }
            }
        }

        Set<BlockPoint> next = new HashSet<>();
        for (int y = 0; y < size; y++) {
            boolean[] layer = layers[y];
            boolean[] towardY = layers[y + Integer.compare(radius, y)];
            for (int z = 0; z < size; z++) {
                int towardZ = Integer.compare(radius, z) * size;
                for (int x = 0; x < size; x++) {
                    int i = z * size + x;
                    // Draw only protected cells with an exposed face towards the player.
                    if (!layer[i] || (layer[i + Integer.compare(radius, x)] && layer[i + towardZ] && towardY[i])) continue;
                    BlockPoint point = new BlockPoint(area.minX() + x, area.minY() + y, area.minZ() + z);
                    if (view.isAir(point)) next.add(point);
                }
            }
        }
        for (BlockPoint point : shown) if (!next.contains(point)) view.restore(point);
        for (BlockPoint point : next) if (!shown.contains(point)) view.show(point);
        shown = next;
    }
}
