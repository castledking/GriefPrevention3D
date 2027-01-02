package com.griefprevention.protection;

import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.claims.ClaimSnapshot;
import com.griefprevention.claims.ClaimSnapshotIndex;
import com.griefprevention.geometry.OrthogonalPoint2i;
import com.griefprevention.geometry.OrthogonalPolygon;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CombatBarrierTest implements CombatBarrier.View {
    private final ClaimSnapshotIndex claims = new ClaimSnapshotIndex();
    private final CombatBarrier barrier = new CombatBarrier();
    private final Set<BlockPoint> visible = new HashSet<>();
    private final Set<BlockPoint> occupied = new HashSet<>();
    private int additions;
    private int removals;
    private int probes;

    @Override public boolean isAir(BlockPoint point) { return !occupied.contains(point); }

    @Override public void show(BlockPoint point) {
        assertTrue(visible.add(point), "Resent glass at " + point);
        additions++;
    }

    @Override public void restore(BlockPoint point) {
        assertTrue(visible.remove(point), "Restored a block that was never shown at " + point);
        removals++;
    }

    private void update(int x, int y, int z) {
        ClaimBounds area = CombatBarrier.area(x, y, z, 4);
        barrier.update(area, claims.candidates("world", area), (px, py, pz) -> {
            probes++;
            ClaimSnapshot claim = claims.findAt("world", px, py, pz, false, false);
            return claim != null && claim.id() == 1L;
        }, this);
    }

    @Test void remainsSteadyFromFourBlocksAndOnlySendsChangedEdges() {
        claims.put(new ClaimSnapshot(1L, "world", null, null,
                ClaimBounds.rectangle(0, -64, -10, 20, 319, 10), false, false));
        update(-5, 64, 0);
        assertTrue(visible.isEmpty());
        assertEquals(0, probes);
        update(-4, 64, 0);
        assertEquals(81, visible.size());
        assertTrue(probes <= 82, "A full-height claim only needs one layer of lookups");
        for (int i = -4; i <= -1; i++) update(i, 64, 0);
        for (int i = 0; i < 10; i++) update(-1, 64, 0);
        assertEquals(81, additions);
        assertEquals(0, removals);

        update(-1, 64, 1);
        assertEquals(90, additions);
        assertEquals(9, removals);
        assertFalse(visible.contains(new BlockPoint(0, 64, -4)));
        assertTrue(visible.contains(new BlockPoint(0, 64, 5)));
        update(-5, 64, 1);
        assertTrue(visible.isEmpty());
        assertEquals(additions, removals);
    }

    @Test void onlyDrawsTheFacingSideOfEachThreeDimensionalBoundary() {
        claims.put(new ClaimSnapshot(1L, "world", null, null,
                ClaimBounds.rectangle(-1, 62, -1, 1, 64, 1), true, false));
        update(0, 68, 0);
        assertEquals(9, visible.size());
        assertTrue(visible.stream().allMatch(p -> p.y() == 64));
        update(0, 61, 0);
        assertEquals(9, visible.size());
        assertTrue(visible.stream().allMatch(p -> p.y() == 62));
        update(-2, 63, -2);
        assertEquals(15, visible.size());
        assertTrue(visible.stream().allMatch(p -> p.x() == -1 || p.z() == -1));
        update(0, 63, 0);
        assertTrue(visible.isEmpty(), "Players already inside must be free to leave");
    }

    @Test void ignoresSolidBlocksAndTracksChangesInClaimAndBlockState() {
        claims.put(new ClaimSnapshot(1L, "world", null, null,
                ClaimBounds.rectangle(-4, 61, -2, -3, 67, 2), true, false));
        BlockPoint solid = new BlockPoint(-3, 64, 0);
        occupied.add(solid);
        update(0, 64, 0);
        assertFalse(visible.contains(solid));
        assertEquals(34, visible.size());
        occupied.clear();
        update(0, 64, 0);
        assertTrue(visible.contains(solid));
        occupied.add(solid);
        update(0, 64, 0);
        assertEquals(1, removals);
        claims.remove(1L);
        update(0, 64, 0);
        assertTrue(visible.isEmpty());
        assertEquals(additions, removals);
    }

    @Test void followsShapedSubdivisionsAtTheRightHeight() {
        claims.put(new ClaimSnapshot(2L, "world", null, null,
                ClaimBounds.rectangle(-8, -64, -8, 8, 319, 8), false, false));
        OrthogonalPolygon shape = OrthogonalPolygon.fromClosedPath(Arrays.asList(
                new OrthogonalPoint2i(0, 0), new OrthogonalPoint2i(4, 0), new OrthogonalPoint2i(4, 1),
                new OrthogonalPoint2i(1, 1), new OrthogonalPoint2i(1, 4), new OrthogonalPoint2i(0, 4),
                new OrthogonalPoint2i(0, 0)));
        claims.put(new ClaimSnapshot(1L, "world", null, 2L, ClaimBounds.shaped(shape, 64, 65), true, true));
        update(3, 64, 3);
        assertTrue(visible.contains(new BlockPoint(1, 64, 3)));
        assertTrue(visible.contains(new BlockPoint(3, 65, 1)));
        assertFalse(visible.contains(new BlockPoint(2, 64, 2)));
        assertTrue(visible.stream().allMatch(p -> p.y() == 64 || p.y() == 65));
        barrier.forget();
        barrier.clear(this);
        assertEquals(0, removals, "Old dimension must not be restored into the new world");
    }
}
