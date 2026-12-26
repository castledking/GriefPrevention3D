package com.griefprevention.legacy;

import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.claims.ClaimSnapshot;
import com.griefprevention.geometry.OrthogonalEdge2i;
import com.griefprevention.geometry.OrthogonalPoint2i;
import com.griefprevention.protection.BlockPoint;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** Client-only outlines on the inclusive block coordinates used by the claim index. */
final class LegacyOutline
{
    private static final int MAX_MARKERS = 512;
    private static final int SEARCH_HEIGHT = 16;

    private LegacyOutline() {}

    static void show(ClaimSnapshot claim, int y, Consumer<BlockPoint> show, LegacySurface surface)
    {
        ClaimBounds b = claim.bounds();
        List<OrthogonalEdge2i> edges = b.isShaped() ? b.polygon().edges() : rectangle(b);
        int low = claim.threeDimensional() ? b.minY() : Math.max(b.minY(), y - 1);
        int high = claim.threeDimensional() ? b.maxY() : low;
        int rims = high == low ? 1 : 2;
        int corners = Math.min(edges.size(), MAX_MARKERS / rims);

        // Reserve the corners before spacing out intermediate markers. Truncating
        // the path after 512 blocks could remove three entire sides of a claim.
        int available = MAX_MARKERS - corners * rims;
        long intermediate = corners * Math.max(0L, (long) high - low - 1);
        for (OrthogonalEdge2i edge : edges) intermediate += (long) rims * Math.max(0, edge.length() - 1);
        long step = available == 0 ? Long.MAX_VALUE : Math.max(1, (intermediate + available - 1) / available);

        // Narrow rectangles can traverse the same block twice.
        Set<BlockPoint> points = new LinkedHashSet<>();
        for (int i = 0; i < corners; i++)
        {
            OrthogonalEdge2i edge = edges.get((int) ((long) i * edges.size() / corners));
            OrthogonalPoint2i a = edge.start();
            int dx = Integer.compare(edge.end().x(), a.x()), dz = Integer.compare(edge.end().z(), a.z());
            int length = edge.length();
            int parts = 1 + (int) (Math.max(0, length - 1) / step);
            for (int j = 0; j < parts; j++)
            {
                int distance = (int) ((long) j * length / parts);
                int x = a.x() + dx * distance, z = a.z() + dz * distance;
                points.add(new BlockPoint(x, low, z));
                if (high != low) points.add(new BlockPoint(x, high, z));
            }
            int vertical = 1 + (int) (Math.max(0L, (long) high - low - 1) / step);
            for (int j = 1; j < vertical; j++)
                points.add(new BlockPoint(a.x(), low + (int) (j * ((long) high - low) / vertical), a.z()));
        }
        for (BlockPoint point : points)
        {
            if (claim.threeDimensional() || surface == null) show.accept(point);
            else project(point, b, surface, show);
        }
    }

    private static List<OrthogonalEdge2i> rectangle(ClaimBounds b)
    {
        OrthogonalPoint2i nw = new OrthogonalPoint2i(b.minX(), b.minZ());
        OrthogonalPoint2i ne = new OrthogonalPoint2i(b.maxX(), b.minZ());
        OrthogonalPoint2i se = new OrthogonalPoint2i(b.maxX(), b.maxZ());
        OrthogonalPoint2i sw = new OrthogonalPoint2i(b.minX(), b.maxZ());
        return Arrays.asList(new OrthogonalEdge2i(nw, ne), new OrthogonalEdge2i(ne, se),
                new OrthogonalEdge2i(se, sw), new OrthogonalEdge2i(sw, nw));
    }

    private static void project(BlockPoint point, ClaimBounds b, LegacySurface surface, Consumer<BlockPoint> show)
    {
        // Find the local floor rather than projecting straight onto a roof above the viewer.
        int x = point.x(), y = point.y(), z = point.z();
        if (surface.solid(x, y, z))
        {
            while (y < b.maxY() && y - point.y() < SEARCH_HEIGHT && surface.solid(x, y + 1, z)) y++;
        }
        else
        {
            do
            {
                if (y <= b.minY() || point.y() - y >= SEARCH_HEIGHT) return;
                y--;
            }
            while (!surface.solid(x, y, z));
        }
        show.accept(new BlockPoint(x, y, z));
    }
}
