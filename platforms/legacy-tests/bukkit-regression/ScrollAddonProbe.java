import com.griefprevention.claims.editor.ScrollResizeGeometry.Face;
import com.griefprevention.geometry.OrthogonalPoint2i;
import com.griefprevention.geometry.OrthogonalPolygon;
import com.griefprevention.messages.MessageKey;
import me.ryanhamshire.GriefPrevention.Messages;

import java.io.IOException;
import java.io.PrintWriter;
import java.util.Arrays;
import java.util.EnumSet;

import static com.griefprevention.claims.editor.ScrollResizeGeometry.*;

/** Compile once against 19.3.6. Compare stdout from the old and current JARs on Java 8. */
public final class ScrollAddonProbe {
    private static final double[] HORIZONTAL = {-1, -.4, 0, .4, 1};
    private static final double[] VERTICAL = {-1, -.76, -.75, 0, .75, .76, 1};
    private static final double[][] EYES = {{1, 1, 1}, {-6, 0, 1}, {1, 10, 1}, {0, -10, 7}, {7, 0, 9}, {10, 10, 10}};

    public static void main(String[] args) throws IOException {
        if (!Messages.ScrollResizeStartCorner.name().equals(MessageKey.SCROLL_RESIZE_START_CORNER.key())) {
            throw new AssertionError("Mismatched scroll message keys");
        }
        PrintWriter out = new PrintWriter(System.out);
        for (Face face : Face.values()) out.println(face.opposite());
        for (boolean volume : new boolean[]{false, true}) {
            out.println(allFaces(volume));
            corners(out, volume);
            targeting(out, volume);
        }
        shape(out, OrthogonalPolygon.fromRectangle(-1, -1, 4, 4));
        shape(out, OrthogonalPolygon.fromClosedPath(Arrays.asList(
                point(0, 0), point(6, 0), point(6, 3), point(3, 3), point(3, 6), point(0, 6), point(0, 0))));
        if (out.checkError()) throw new IOException("Failed to write scroll results");
    }

    private static void corners(PrintWriter out, boolean volume) {
        int[] spans = {0, 2, 10};
        for (int width : spans) for (int depth : spans) for (int height : spans) {
            int[] bounds = {0, -4, 0, width, height - 4, depth};
            for (int x : new int[]{-1, 0, 1, width}) {
                for (int z : new int[]{0, 1, depth, depth + 1}) {
                    for (int y : new int[]{-5, -4, -3, height - 4}) {
                        out.println(cornerFaces(bounds, x, y, z, volume));
                    }
                }
            }
        }
    }

    private static void targeting(PrintWriter out, boolean volume) {
        int[] bounds = {-3, -4, -3, 7, 6, 7};
        Face[] all = Face.values();
        for (int mask = 0; mask < (1 << all.length); mask++) {
            EnumSet<Face> faces = EnumSet.noneOf(Face.class);
            for (Face face : all) {
                if ((mask & (1 << face.ordinal())) != 0) faces.add(face);
            }
            for (double dx : HORIZONTAL) for (double dz : HORIZONTAL) for (double dy : VERTICAL) {
                out.println(pickFace(dx, dy, dz, faces));
                for (double[] eye : EYES) {
                    out.println(targetFace(eye[0], eye[1], eye[2], dx, dy, dz, bounds, volume, faces));
                }
            }
        }
    }

    private static OrthogonalPoint2i point(int x, int z) {
        return new OrthogonalPoint2i(x, z);
    }

    private static void shape(PrintWriter out, OrthogonalPolygon polygon) {
        for (int x = -2; x <= 8; x++) for (int z = -2; z <= 8; z++) {
            OrthogonalPoint2i corner = point(x, z);
            for (int max = -1; max <= 11; max++) out.println(nearestCorner(polygon, corner, max));
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                out.println(cornerEdge(polygon, corner, dx, dz));
            }
        }
    }
}
