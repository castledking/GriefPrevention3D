package com.griefprevention.legacy;

import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.claims.ClaimSnapshot;
import com.griefprevention.claims.editor.ClaimEditResult;
import com.griefprevention.claims.editor.ClaimExtension;
import com.griefprevention.geometry.CellRegion;
import com.griefprevention.geometry.OrthogonalEdge2i;
import com.griefprevention.geometry.OrthogonalPoint2i;
import com.griefprevention.geometry.OrthogonalPolygon;
import com.griefprevention.protection.BlockPoint;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/** Inputs from chat must be bounded before constructing or indexing any region. */
final class LegacyGeometry
{
    private static final int MAX_SIDE = 1024;

    private LegacyGeometry() {}

    static void require(boolean condition, String reason)
    {
        if (!condition) throw new IllegalArgumentException(reason);
    }

    static void checkSize(int minX, int minZ, int maxX, int maxZ)
    {
        require(minX >= -30000000 && maxX <= 30000000 && minZ >= -30000000 && maxZ <= 30000000
                && (long) maxX - minX < MAX_SIDE && (long) maxZ - minZ < MAX_SIDE, "size");
    }

    static ClaimBounds rectangle(int x, int y, int z, int radius, int top)
    {
        require(radius >= 0 && radius < MAX_SIDE / 2 && y <= top, "size");
        return ClaimBounds.rectangle(x - radius, y, z - radius, x + radius, top, z + radius);
    }

    static ClaimBounds shape(String[] args, int floor, int top)
    {
        require(args.length >= 5 && args.length <= 65, "shape");
        List<OrthogonalPoint2i> corners = new ArrayList<>();
        int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (int i = 1; i < args.length; i++)
        {
            String[] pair = args[i].split(",", -1);
            require(pair.length == 2, "shape");
            int x = Integer.parseInt(pair[0]), z = Integer.parseInt(pair[1]);
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minZ = Math.min(minZ, z);
            maxZ = Math.max(maxZ, z);
            checkSize(minX, minZ, maxX, maxZ);
            corners.add(new OrthogonalPoint2i(x, z));
        }
        if (!corners.get(0).equals(corners.get(corners.size() - 1))) corners.add(corners.get(0));
        OrthogonalPolygon polygon = OrthogonalPolygon.validatePath(corners).polygon();
        require(polygon != null, "shape");
        return ClaimBounds.shaped(polygon, floor, top);
    }

    static ClaimBounds extend(ClaimSnapshot claim, int x, int z, String side, int amount)
    {
        require(amount != 0 && Math.abs((long) amount) < MAX_SIDE, "size");
        int dx = 0, dy = 0, dz = 0;
        switch (side.toLowerCase(Locale.ROOT))
        {
            case "north": dz = -1; break;
            case "south": dz = 1; break;
            case "west": dx = -1; break;
            case "east": dx = 1; break;
            case "up": dy = 1; break;
            case "down": dy = -1; break;
            default: throw new IllegalArgumentException("usage");
        }
        ClaimBounds bounds = claim.bounds();
        if (!bounds.isShaped())
        {
            ClaimBounds result = ClaimExtension.extendRectangle(bounds, claim.threeDimensional(), dx, dy, dz, amount).bounds();
            require(result != null, "size");
            return result;
        }
        OrthogonalPolygon polygon = bounds.polygon();
        Integer edge = ClaimExtension.facedSegment(polygon, x + 0.5, z + 0.5, dx, dz);
        require(dy == 0 && edge != null, "shape");
        ClaimEditResult result = ClaimExtension.expandSegment(claim.id(), claim.subdivision(), polygon, edge,
                ClaimExtension.expansionDirection(polygon.edges().get(edge), dx, dz), amount);
        require(result.success() && result.preview().polygon() != null, "shape");
        return ClaimBounds.shaped(result.preview().polygon(), bounds.minY(), bounds.maxY());
    }

    private static CellRegion cells(ClaimBounds bounds)
    {
        return bounds.isShaped() ? bounds.polygon().cellRegion()
                : CellRegion.rectangle(bounds.minX(), bounds.minZ(), bounds.maxX(), bounds.maxZ());
    }

    static ClaimBounds merge(ClaimBounds a, ClaimBounds b)
    {
        checkSize(Math.min(a.minX(), b.minX()), Math.min(a.minZ(), b.minZ()),
                Math.max(a.maxX(), b.maxX()), Math.max(a.maxZ(), b.maxZ()));
        CellRegion joined = cells(a).union(cells(b));
        require(joined.isConnected(), "merge");
        OrthogonalPolygon polygon = joined.toPolygon();
        require(polygon.cellRegion().containsAll(joined) && joined.containsAll(polygon.cellRegion()), "merge");
        return ClaimBounds.shaped(polygon, a.minY(), a.maxY());
    }

    static void show(ClaimSnapshot claim, int y, Consumer<BlockPoint> show)
    {
        ClaimBounds b = claim.bounds();
        int low = claim.threeDimensional() ? b.minY() : Math.max(b.minY(), y - 1);
        int high = claim.threeDimensional() ? b.maxY() : low;
        if (!b.isShaped())
        {
            for (int x : new int[]{b.minX(), b.maxX()})
            {
                for (int z : new int[]{b.minZ(), b.maxZ()})
                {
                    show.accept(new BlockPoint(x, low, z));
                    if (high != low) show.accept(new BlockPoint(x, high, z));
                }
            }
            return;
        }
        int count = 0;
        for (OrthogonalEdge2i edge : b.polygon().edges())
        {
            if (++count > 256) break;
            show.accept(new BlockPoint(edge.start().x(), low, edge.start().z()));
        }
    }
}
