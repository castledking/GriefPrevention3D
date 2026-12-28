package com.griefprevention.claims.editor;

import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.geometry.OrthogonalDirection;
import com.griefprevention.geometry.OrthogonalEdge2i;
import com.griefprevention.geometry.OrthogonalPoint2i;
import com.griefprevention.geometry.OrthogonalPolygon;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Geometry for {@code /scrollresize}: how a hotbar scroll maps to a resize step, which side of a claim the
 * camera picks, and how box bounds change. Bounds are {@code {minX, minY, minZ, maxX, maxY, maxZ}}.
 */
public final class ScrollResizeGeometry
{
    public static final int MIN_X = 0;
    public static final int MIN_Y = 1;
    public static final int MIN_Z = 2;
    public static final int MAX_X = 3;
    public static final int MAX_Y = 4;
    public static final int MAX_Z = 5;

    // Matches /extendclaim: away from the claim, looking further up or down than this means its top or bottom.
    private static final double VERTICAL_LOOK_THRESHOLD = 0.75;
    private static final int AIM_MARGIN = 1;

    public enum Face
    {
        WEST(-1, 0, 0),
        EAST(1, 0, 0),
        DOWN(0, -1, 0),
        UP(0, 1, 0),
        NORTH(0, 0, -1),
        SOUTH(0, 0, 1);

        public final int dx;
        public final int dy;
        public final int dz;

        Face(int dx, int dy, int dz)
        {
            this.dx = dx;
            this.dy = dy;
            this.dz = dz;
        }

        public @NotNull Face opposite()
        {
            switch (this)
            {
                case WEST: return EAST;
                case EAST: return WEST;
                case DOWN: return UP;
                case UP: return DOWN;
                case NORTH: return SOUTH;
                case SOUTH: return NORTH;
                default: throw new AssertionError(this);
            }
        }
    }

    private ScrollResizeGeometry() {}

    /**
     * Interprets a hotbar slot change as a mouse wheel step.
     *
     * <p>Scrolling up selects the previous slot and returns {@code +1} (push the side away); scrolling down selects
     * the next slot and returns {@code -1} (pull it closer). Jumps of more than one slot come from the number keys and
     * return {@code 0}.
     * While scrolling quickly the client reports slots relative to the last slot it sent, before the server's slot
     * reset reaches it, so a step is accepted relative to either slot.
     *
     * <p>Callers must drop a change to the slot already selected before asking: it is the client taking the slot the
     * server sent back, and read against {@code clientSlot} it would look like a step back. Bukkit fires no
     * {@code PlayerItemHeldEvent} for it; a packet hook sees it after every step.
     *
     * @param previousSlot the slot the server has selected
     * @param newSlot the slot the client asked for
     * @param clientSlot the slot the client most recently asked for
     * @return {@code +1} for scroll up, {@code -1} for scroll down, or {@code 0} when this was not a scroll
     */
    public static int scrollStep(int previousSlot, int newSlot, int clientSlot)
    {
        int fromClient = wrapSlotDelta(newSlot - clientSlot);
        if (Math.abs(fromClient) == 1) return -fromClient;

        int fromServer = wrapSlotDelta(newSlot - previousSlot);
        if (Math.abs(fromServer) == 1) return -fromServer;

        return 0;
    }

    private static int wrapSlotDelta(int delta)
    {
        int wrapped = delta % 9;
        if (wrapped > 4) wrapped -= 9;
        if (wrapped < -4) wrapped += 9;
        return wrapped;
    }

    /**
     * Chooses the side a scroll step should move: the one the player aims at, wherever the session started and
     * wherever they have walked or flown since.
     *
     * <p>From outside the claim that is the side the crosshair is on, so looking down at a claim moves its top; from
     * inside it is the side ahead, so aiming at the ground moves the bottom. Aiming up to {@value #AIM_MARGIN} block
     * past an edge still counts, as corners are easy to miss from a distance. When the player looks elsewhere the axis
     * they look along decides, and the side nearer to them wins over the far one.
     */
    public static @NotNull Face targetFace(
            double eyeX,
            double eyeY,
            double eyeZ,
            double lookX,
            double lookY,
            double lookZ,
            int @NotNull [] bounds,
            boolean is3D)
    {
        Face aimed = rayFace(eyeX, eyeY, eyeZ, lookX, lookY, lookZ, bounds, is3D);
        if (aimed != null) return aimed;

        int[] margin = {
                bounds[MIN_X] - AIM_MARGIN, bounds[MIN_Y] - AIM_MARGIN, bounds[MIN_Z] - AIM_MARGIN,
                bounds[MAX_X] + AIM_MARGIN, bounds[MAX_Y] + AIM_MARGIN, bounds[MAX_Z] + AIM_MARGIN
        };
        // From within the margin the ray would leave through the far side, which is not what it just missed.
        if (!contains(margin, eyeX, eyeY, eyeZ, is3D))
        {
            aimed = rayFace(eyeX, eyeY, eyeZ, lookX, lookY, lookZ, margin, is3D);
            if (aimed != null) return aimed;
        }

        if (is3D && Math.abs(lookY) > VERTICAL_LOOK_THRESHOLD)
        {
            return sideOnAxis(eyeY, lookY, bounds[MIN_Y], bounds[MAX_Y] + 1, Face.DOWN, Face.UP);
        }
        return Math.abs(lookX) >= Math.abs(lookZ)
                ? sideOnAxis(eyeX, lookX, bounds[MIN_X], bounds[MAX_X] + 1, Face.WEST, Face.EAST)
                : sideOnAxis(eyeZ, lookZ, bounds[MIN_Z], bounds[MAX_Z] + 1, Face.NORTH, Face.SOUTH);
    }

    private static @NotNull Face sideOnAxis(
            double eye, double look, double min, double max, @NotNull Face minSide, @NotNull Face maxSide)
    {
        if (eye < min) return minSide;
        if (eye > max) return maxSide;
        return look >= 0 ? maxSide : minSide;
    }

    private static boolean contains(int @NotNull [] bounds, double x, double y, double z, boolean is3D)
    {
        return x >= bounds[MIN_X] && x <= bounds[MAX_X] + 1
                && z >= bounds[MIN_Z] && z <= bounds[MAX_Z] + 1
                && (!is3D || (y >= bounds[MIN_Y] && y <= bounds[MAX_Y] + 1));
    }

    /**
     * Moves one side of the bounds outward by {@code amount} (inward when negative).
     *
     * @return the new bounds, or {@code null} if the claim would be less than one block thick
     */
    public static int @Nullable [] step(int @NotNull [] bounds, @NotNull Face face, int amount)
    {
        int[] next = bounds.clone();
        switch (face)
        {
            case WEST: next[MIN_X] -= amount; break;
            case EAST: next[MAX_X] += amount; break;
            case DOWN: next[MIN_Y] -= amount; break;
            case UP: next[MAX_Y] += amount; break;
            case NORTH: next[MIN_Z] -= amount; break;
            default: next[MAX_Z] += amount; break;
        }

        if (next[MIN_X] > next[MAX_X] || next[MIN_Y] > next[MAX_Y] || next[MIN_Z] > next[MAX_Z]) return null;
        return next;
    }

    /**
     * The side of a claim's box the player's line of sight points at. From outside the claim this is the side the ray
     * enters through, which faces the player (the top when looking down on it); from inside it is the side the ray
     * leaves through. 2D claims have no top or bottom, so only their walls count.
     *
     * @return the targeted side, or {@code null} if the ray misses the claim or only runs along its height
     */
    public static @Nullable Face rayFace(
            double eyeX,
            double eyeY,
            double eyeZ,
            double lookX,
            double lookY,
            double lookZ,
            int @NotNull [] bounds,
            boolean is3D)
    {
        RaySlab slab = new RaySlab();
        if (!slab.clip(eyeX, lookX, bounds[MIN_X], bounds[MAX_X] + 1, Face.WEST, Face.EAST)) return null;
        if (!slab.clip(eyeZ, lookZ, bounds[MIN_Z], bounds[MAX_Z] + 1, Face.NORTH, Face.SOUTH)) return null;
        if (is3D && !slab.clip(eyeY, lookY, bounds[MIN_Y], bounds[MAX_Y] + 1, Face.DOWN, Face.UP)) return null;

        if (slab.near > slab.far || slab.far < 0) return null;
        return slab.near >= 0 ? slab.nearFace : slab.farFace;
    }

    private static final class RaySlab
    {
        private double near = Double.NEGATIVE_INFINITY;
        private double far = Double.POSITIVE_INFINITY;
        private @Nullable Face nearFace;
        private @Nullable Face farFace;

        private boolean clip(double origin, double direction, double min, double max, Face minSide, Face maxSide)
        {
            if (Math.abs(direction) < 1.0E-9) return origin >= min && origin <= max;

            double toMin = (min - origin) / direction;
            double toMax = (max - origin) / direction;
            double enter = direction > 0 ? toMin : toMax;
            double exit = direction > 0 ? toMax : toMin;

            if (enter > this.near)
            {
                this.near = enter;
                this.nearFace = direction > 0 ? minSide : maxSide;
            }
            if (exit < this.far)
            {
                this.far = exit;
                this.farFace = direction > 0 ? maxSide : minSide;
            }
            return true;
        }
    }

    /**
     * Makes scrolling follow the camera: scrolling up pushes the side away from the player and scrolling down pulls it
     * toward them. {@code facing} is how far the side's outward direction points along the camera; when the player
     * looks back at a side the step flips, so scrolling up still moves it away.
     */
    public static int directedStep(int scroll, double facing)
    {
        return facing < 0 ? -scroll : scroll;
    }

    public static double facing(@NotNull Face face, double lookX, double lookY, double lookZ)
    {
        return face.dx * lookX + face.dy * lookY + face.dz * lookZ;
    }

    /**
     * The outward direction of a shaped outline's edge as {@code {dx, dz}}, away from the claim. Z grows southward, so
     * a positive signed area is a clockwise loop on the map.
     */
    public static int @NotNull [] outwardNormal(@NotNull OrthogonalPolygon polygon, int edgeIndex)
    {
        List<OrthogonalPoint2i> corners = polygon.corners();
        long area2 = 0L;
        for (int i = 0; i < corners.size(); i++)
        {
            OrthogonalPoint2i current = corners.get(i);
            OrthogonalPoint2i next = corners.get((i + 1) % corners.size());
            area2 += (long) current.x() * next.z() - (long) next.x() * current.z();
        }

        OrthogonalEdge2i edge = polygon.edges().get(edgeIndex);
        int dx = Integer.compare(edge.end().x(), edge.start().x());
        int dz = Integer.compare(edge.end().z(), edge.start().z());
        return area2 > 0 ? new int[] {dz, -dx} : new int[] {-dz, dx};
    }

    /**
     * Move one side of a shaped preview. Aim at a corner from the front of the intended
     * wall to choose between its two edges. A steep look at a filled column can instead
     * move the floor or ceiling of a volume. The parent and siblings are checked on commit.
     */
    public static @Nullable ClaimBounds shapedStep(
            @NotNull ClaimBounds bounds, boolean volume, double eyeX, double eyeY, double eyeZ,
            double lookX, double lookY, double lookZ, int scroll)
    {
        OrthogonalPolygon polygon = bounds.polygon();
        if (polygon == null || (scroll != -1 && scroll != 1)) return null;
        if (volume && Math.abs(lookY) > VERTICAL_LOOK_THRESHOLD)
        {
            Face face = sideOnAxis(eyeY, lookY, bounds.minY(), bounds.maxY() + 1.0, Face.DOWN, Face.UP);
            double plane = face == Face.UP ? bounds.maxY() + 1.0 : bounds.minY();
            double distance = (plane - eyeY) / lookY;
            if (distance >= 0 && bounds.containsColumn((int) Math.floor(eyeX + distance * lookX),
                    (int) Math.floor(eyeZ + distance * lookZ)))
            {
                int amount = directedStep(scroll, face.dy * lookY);
                int min = bounds.minY() - (face == Face.DOWN ? amount : 0);
                int max = bounds.maxY() + (face == Face.UP ? amount : 0);
                if (min > max) return null;
                return ClaimBounds.shaped(polygon, min, max);
            }
        }
        if (Math.abs(lookX) + Math.abs(lookZ) < 1.0E-9) return null;
        Integer edge = rayEdge(polygon, eyeX, eyeZ, lookX, lookZ);
        if (edge == null) edge = ClaimExtension.facedSegment(polygon, eyeX, eyeZ, lookX, lookZ);
        if (edge == null) return null;
        int[] normal = outwardNormal(polygon, edge);
        OrthogonalDirection direction = normal[0] != 0
                ? (normal[0] > 0 ? OrthogonalDirection.EAST : OrthogonalDirection.WEST)
                : (normal[1] > 0 ? OrthogonalDirection.SOUTH : OrthogonalDirection.NORTH);
        int amount = directedStep(scroll, normal[0] * lookX + normal[1] * lookZ);
        // Editing a temporary polygon requires no persisted claim or player identity.
        ClaimEditResult result = ClaimExtension.expandSegment(0L, true, polygon, edge, direction, amount);
        OrthogonalPolygon next = result.success() ? result.preview().polygon() : null;
        return next == null ? null : ClaimBounds.shaped(next, bounds.minY(), bounds.maxY());
    }

    /**
     * The edge of a shaped outline the player's line of sight reaches first, seen from above. The outline runs through
     * the claim's border blocks, so each edge is a strip one block wide; where two meet, the side of the corner block
     * the ray enters through decides.
     *
     * @return the edge's index in {@link OrthogonalPolygon#edges()}, or {@code null} if the ray reaches none
     */
    public static @Nullable Integer rayEdge(
            @NotNull OrthogonalPolygon polygon,
            double eyeX,
            double eyeZ,
            double lookX,
            double lookZ)
    {
        Integer best = null;
        double bestDistance = Double.POSITIVE_INFINITY;
        boolean bestFacesRay = false;
        List<OrthogonalEdge2i> edges = polygon.edges();
        for (int i = 0; i < edges.size(); i++)
        {
            OrthogonalEdge2i edge = edges.get(i);
            RaySlab slab = new RaySlab();
            if (!slab.clip(eyeX, lookX, edge.minX(), edge.maxX() + 1, Face.WEST, Face.EAST)) continue;
            if (!slab.clip(eyeZ, lookZ, edge.minZ(), edge.maxZ() + 1, Face.NORTH, Face.SOUTH)) continue;
            // An edge the player stands on is not ahead of them.
            if (slab.near > slab.far || slab.near < 0 || slab.nearFace == null) continue;

            boolean facesRay = edge.isVertical() == (slab.nearFace.dx != 0);
            if (slab.near < bestDistance || (slab.near == bestDistance && facesRay && !bestFacesRay))
            {
                best = i;
                bestDistance = slab.near;
                bestFacesRay = facesRay;
            }
        }
        return best;
    }

    // The 19.3.6 addon API restricted scrolling to the sides of a selected corner.
    // Keep these overloads separate from the current free-aim targeting above.

    /** @deprecated Current scroll sessions use the unrestricted targetFace overload. */
    @Deprecated
    public static @NotNull EnumSet<Face> allFaces(boolean is3D)
    {
        return is3D ? EnumSet.allOf(Face.class) : EnumSet.of(Face.WEST, Face.EAST, Face.NORTH, Face.SOUTH);
    }

    /** @deprecated Only needed by addons that lock the session to a corner. */
    @Deprecated
    public static @NotNull EnumSet<Face> cornerFaces(int @NotNull [] bounds, int x, int y, int z, boolean is3D)
    {
        if ((x != bounds[MIN_X] && x != bounds[MAX_X]) || (z != bounds[MIN_Z] && z != bounds[MAX_Z])
                || (is3D && y != bounds[MIN_Y] && y != bounds[MAX_Y])) return allFaces(is3D);

        // A one-block axis exposes both sides. Either height remains selectable at a 3D corner.
        EnumSet<Face> faces = is3D ? EnumSet.of(Face.UP, Face.DOWN) : EnumSet.noneOf(Face.class);
        if (x == bounds[MIN_X]) faces.add(Face.WEST);
        if (x == bounds[MAX_X]) faces.add(Face.EAST);
        if (z == bounds[MIN_Z]) faces.add(Face.NORTH);
        if (z == bounds[MAX_Z]) faces.add(Face.SOUTH);
        return faces;
    }

    /** @deprecated Only needed for a restricted set of corner faces. */
    @Deprecated
    public static @Nullable Face pickFace(double lookX, double lookY, double lookZ, @NotNull Set<Face> allowed)
    {
        if (Math.abs(lookY) > VERTICAL_LOOK_THRESHOLD)
        {
            Face vertical = pickOnAxis(allowed, lookY > 0 ? Face.UP : Face.DOWN);
            if (vertical != null) return vertical;
        }
        boolean alongX = Math.abs(lookX) >= Math.abs(lookZ);
        Face x = lookX >= 0 ? Face.EAST : Face.WEST;
        Face z = lookZ >= 0 ? Face.SOUTH : Face.NORTH;
        Face face = pickOnAxis(allowed, alongX ? x : z);
        if (face == null) face = pickOnAxis(allowed, alongX ? z : x);
        if (face != null) return face;
        return allowed.isEmpty() ? null : allowed.iterator().next();
    }

    private static @Nullable Face pickOnAxis(@NotNull Set<Face> allowed, @NotNull Face preferred)
    {
        if (allowed.contains(preferred)) return preferred;
        Face opposite = preferred.opposite();
        return allowed.contains(opposite) ? opposite : null;
    }

    /** @deprecated Omit the allowed set for current crosshair-based targeting. */
    @Deprecated
    public static @Nullable Face targetFace(
            double eyeX, double eyeY, double eyeZ, double lookX, double lookY, double lookZ,
            int @NotNull [] bounds, boolean is3D, @NotNull Set<Face> allowed)
    {
        // Older sessions give a steep look priority even when the ray enters through the other side.
        if (is3D && Math.abs(lookY) > VERTICAL_LOOK_THRESHOLD)
        {
            Face vertical = lookY > 0 ? Face.UP : Face.DOWN;
            if (allowed.contains(vertical)) return vertical;
        }
        Face hit = rayFace(eyeX, eyeY, eyeZ, lookX, lookY, lookZ, bounds, is3D);
        return hit != null && allowed.contains(hit) ? hit : pickFace(lookX, lookY, lookZ, allowed);
    }

    /** @deprecated Use {@link #rayEdge} for targeting independent of the starting corner. */
    @Deprecated
    public static @Nullable Integer cornerEdge(
            @NotNull OrthogonalPolygon polygon, @NotNull OrthogonalPoint2i corner, double lookX, double lookZ)
    {
        boolean alongX = Math.abs(lookX) >= Math.abs(lookZ);
        Integer preferred = null;
        Integer fallback = null;
        List<OrthogonalEdge2i> edges = polygon.edges();
        for (int i = 0; i < edges.size(); i++)
        {
            OrthogonalEdge2i edge = edges.get(i);
            if (!edge.start().equals(corner) && !edge.end().equals(corner)) continue;
            if (edge.isVertical() == alongX) preferred = i;
            else fallback = i;
        }
        return preferred != null ? preferred : fallback;
    }

    /** @deprecated Only needed to follow a selected corner after an edge moves. */
    @Deprecated
    public static @Nullable OrthogonalPoint2i nearestCorner(
            @NotNull OrthogonalPolygon polygon, @NotNull OrthogonalPoint2i previous, int maxDistance)
    {
        OrthogonalPoint2i best = null;
        long bestDistance = Long.MAX_VALUE;
        for (OrthogonalPoint2i corner : polygon.corners())
        {
            long distance = Math.abs((long) corner.x() - previous.x()) + Math.abs((long) corner.z() - previous.z());
            if (distance <= maxDistance && distance < bestDistance)
            {
                best = corner;
                bestDistance = distance;
            }
        }
        return best;
    }
}
