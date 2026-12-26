package com.griefprevention.claims;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.griefprevention.geometry.OrthogonalPolygon;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class ClaimSnapshotIndexTest {

    @Test
    void indexesAndFindsById() {
        ClaimSnapshotIndex index = new ClaimSnapshotIndex();
        ClaimSnapshot claim = claim(1L, "world", null, false, ClaimBounds.rectangle(0, 0, 0, 10, 255, 10));

        index.put(claim);

        assertSame(claim, index.get(1L));
        assertEquals(Collections.singletonList(claim), index.snapshots());
    }

    @Test
    void replacesClaimAndRemovesOldChunkEntries() {
        ClaimSnapshotIndex index = new ClaimSnapshotIndex();
        ClaimSnapshot oldClaim = claim(1L, "world", null, false, ClaimBounds.rectangle(0, 0, 0, 10, 255, 10));
        ClaimSnapshot newClaim = claim(1L, "world", null, false, ClaimBounds.rectangle(100, 0, 100, 110, 255, 110));

        index.put(oldClaim);
        index.put(newClaim);

        assertEquals(Collections.emptyList(), index.candidates("world", ClaimBounds.rectangle(0, 0, 0, 0, 0, 0)));
        assertEquals(
            Collections.singletonList(newClaim),
            index.candidates("world", ClaimBounds.rectangle(100, 0, 100, 100, 0, 100))
        );
    }

    @Test
    void removesClaimFromIndex() {
        ClaimSnapshotIndex index = new ClaimSnapshotIndex();
        ClaimSnapshot claim = claim(1L, "world", null, false, ClaimBounds.rectangle(0, 0, 0, 10, 255, 10));

        index.put(claim);

        assertSame(claim, index.remove(1L));
        assertNull(index.get(1L));
        assertEquals(Collections.emptyList(), index.candidates("world", ClaimBounds.rectangle(0, 0, 0, 0, 0, 0)));
    }

    @Test
    void keepsWorldsSeparate() {
        ClaimSnapshotIndex index = new ClaimSnapshotIndex();
        ClaimSnapshot overworld = claim(1L, "world", null, false, ClaimBounds.rectangle(0, 0, 0, 10, 255, 10));
        ClaimSnapshot nether = claim(2L, "world_nether", null, false, ClaimBounds.rectangle(0, 0, 0, 10, 255, 10));

        index.put(overworld);
        index.put(nether);

        assertEquals(
            Collections.singletonList(overworld),
            index.candidates("world", ClaimBounds.rectangle(0, 0, 0, 0, 0, 0))
        );
        assertEquals(
            Collections.singletonList(nether),
            index.candidates("world_nether", ClaimBounds.rectangle(0, 0, 0, 0, 0, 0))
        );
    }

    @Test
    void findsMostSpecificClaimAtLocation() {
        ClaimSnapshotIndex index = new ClaimSnapshotIndex();
        ClaimSnapshot parent = claim(1L, "world", null, false, ClaimBounds.rectangle(0, -64, 0, 20, 320, 20));
        ClaimSnapshot child2d = claim(2L, "world", 1L, false, ClaimBounds.rectangle(0, 0, 0, 10, 10, 10));
        ClaimSnapshot child3dWide = claim(3L, "world", 1L, true, ClaimBounds.rectangle(0, 0, 0, 10, 30, 10));
        ClaimSnapshot child3dNarrow = claim(4L, "world", 1L, true, ClaimBounds.rectangle(0, 5, 0, 10, 8, 10));

        index.rebuild(Arrays.asList(parent, child2d, child3dWide, child3dNarrow));

        assertSame(child3dNarrow, index.findAt("world", 5, 6, 5, false, false));
        assertSame(child3dWide, index.findAt("world", 5, 20, 5, false, false));
        assertSame(child2d, index.findAt("world", 5, 100, 5, false, false));
    }

    @Test
    void equalShapedVolumesSelectTheDeepestNestedClaimOnlyOnItsOwnFloors() {
        ClaimSnapshotIndex index = new ClaimSnapshotIndex();
        ClaimSnapshot parent = claim(1L, "world", null, false, ClaimBounds.rectangle(0, -64, 0, 20, 320, 20));
        ClaimBounds bounds = ClaimBounds.shaped(OrthogonalPolygon.fromRectangle(2, 2, 8, 8), 2, 6);
        ClaimSnapshot outer = claim(2L, "world", 1L, true, bounds);
        ClaimSnapshot inner = claim(3L, "world", 2L, true, bounds);
        index.rebuild(Arrays.asList(inner, parent, outer));
        assertSame(inner, index.findAt("world", 4, 6, 4, false, false));
        assertSame(inner, index.findAt("world", 4, 2, 4, true, false));
        assertSame(parent, index.findAt("world", 4, 7, 4, true, false));
        assertSame(parent, index.findAt("world", 4, 1, 4, false, false));
    }

    @Test
    void deepestRectangularSubdivisionWinsAtIdenticalBoundsRegardlessOfIdAndOrder() {
        ClaimSnapshotIndex index = new ClaimSnapshotIndex();
        ClaimSnapshot root = claim(1L, "world", null, false, ClaimBounds.rectangle(0, 0, 0, 20, 320, 20));
        ClaimBounds space = ClaimBounds.rectangle(2, 0, 2, 8, 320, 8);
        ClaimSnapshot floor = claim(2L, "world", 1L, false, space);
        ClaimSnapshot suite = claim(4L, "world", 2L, false, space);
        ClaimBounds room = ClaimBounds.rectangle(2, 60, 2, 8, 68, 8);
        ClaimSnapshot volume = claim(3L, "world", 4L, true, room);
        ClaimSnapshot inner = claim(5L, "world", 3L, true, room);
        List<ClaimSnapshot> claims = Arrays.asList(root, floor, suite, volume, inner);
        for (int order = 0; order < 2; order++) {
            Collections.reverse(claims);
            index.rebuild(claims);
            for (boolean ignoreHeight : new boolean[]{false, true}) {
                assertSame(suite, index.findAt("world", 4, 59, 4, ignoreHeight, false));
                assertSame(inner, index.findAt("world", 4, 60, 4, ignoreHeight, false));
                assertSame(inner, index.findAt("world", 4, 68, 4, ignoreHeight, false));
                assertSame(suite, index.findAt("world", 4, 69, 4, ignoreHeight, false));
                assertSame(root, index.findAt("world", 4, 60, 4, ignoreHeight, true));
            }
            index.remove(5L);
            assertSame(volume, index.findAt("world", 4, 60, 4, false, false));
        }
    }

    @Test
    void canIgnoreSubclaims() {
        ClaimSnapshotIndex index = new ClaimSnapshotIndex();
        ClaimSnapshot parent = claim(1L, "world", null, false, ClaimBounds.rectangle(0, -64, 0, 20, 320, 20));
        ClaimSnapshot child = claim(2L, "world", 1L, false, ClaimBounds.rectangle(0, 0, 0, 10, 10, 10));

        index.rebuild(Arrays.asList(parent, child));

        assertSame(child, index.findAt("world", 5, 70, 5, false, false));
        assertSame(parent, index.findAt("world", 5, 70, 5, false, true));
    }

    @Test
    void rejectsIdlessSnapshots() {
        ClaimSnapshotIndex index = new ClaimSnapshotIndex();

        assertThrows(IllegalArgumentException.class, () ->
            index.put(
                new ClaimSnapshot(null, "world", null, null, ClaimBounds.rectangle(0, 0, 0, 1, 1, 1), false, false)
            )
        );
    }

    @Test
    void honoursInclusiveBoundariesAcrossNegativeChunkSeams() {
        ClaimSnapshotIndex index = new ClaimSnapshotIndex();
        ClaimSnapshot claim = claim(7L, "world", null, false, ClaimBounds.rectangle(-16, 0, -16, -1, 255, -1));

        index.put(claim);

        assertSame(claim, index.findAt("world", -16, 64, -16, false, false));
        assertSame(claim, index.findAt("world", -1, 64, -1, false, false));
        assertNull(index.findAt("world", -17, 64, -1, false, false));
        assertNull(index.findAt("world", 0, 64, -1, false, false));
        assertNull(index.findAt("world", -1, 64, 0, false, false));
        assertEquals(Collections.emptyList(), index.candidates("world", ClaimBounds.rectangle(0, 0, 0, 15, 0, 15)));
    }

    @Test
    void removingOneClaimKeepsOthersInSharedChunks() {
        ClaimSnapshotIndex index = new ClaimSnapshotIndex();
        ClaimSnapshot west = claim(1L, "world", null, false, ClaimBounds.rectangle(0, 0, 0, 7, 255, 15));
        ClaimSnapshot east = claim(2L, "world", null, false, ClaimBounds.rectangle(8, 0, 0, 15, 255, 15));

        index.put(west);
        index.put(east);
        index.remove(1L);

        assertNull(index.findAt("world", 3, 64, 3, false, false));
        assertSame(east, index.findAt("world", 12, 64, 3, false, false));
    }

    @Test
    void findAtKeepsIdenticalCoordinatesInDifferentWorldsApart() {
        ClaimSnapshotIndex index = new ClaimSnapshotIndex();
        ClaimSnapshot overworld = claim(1L, "world", null, false, ClaimBounds.rectangle(-5, 0, -5, 5, 255, 5));
        ClaimSnapshot nether = claim(2L, "world_nether", null, false, ClaimBounds.rectangle(-5, 0, -5, 5, 255, 5));

        index.put(overworld);
        index.put(nether);
        index.remove(1L);

        assertNull(index.findAt("world", 0, 64, 0, false, false));
        assertSame(nether, index.findAt("world_nether", 0, 64, 0, false, false));
    }

    @Test
    void failedRebuildKeepsPreviousIndexVisible() {
        ClaimSnapshotIndex index = new ClaimSnapshotIndex();
        ClaimSnapshot existing = claim(1L, "world", null, false, ClaimBounds.rectangle(0, 0, 0, 10, 255, 10));
        index.put(existing);

        assertThrows(IllegalArgumentException.class, () -> index.rebuild(Arrays.asList(
            claim(2L, "world", null, false, ClaimBounds.rectangle(100, 0, 100, 110, 255, 110)),
            new ClaimSnapshot(null, "world", null, null, ClaimBounds.rectangle(0, 0, 0, 1, 1, 1), false, false)
        )));

        assertSame(existing, index.findAt("world", 5, 64, 5, false, false));
        assertNull(index.get(2L));
        assertEquals(Collections.singletonList(existing), index.snapshots());
    }

    @Test
    void concurrentReadersNeverSeeStableClaimDisappearDuringRebuildOrResize() throws Exception {
        ClaimSnapshotIndex index = new ClaimSnapshotIndex();
        ClaimSnapshot stable = claim(1L, "world", null, false, ClaimBounds.rectangle(-40, -64, -40, 40, 320, 40));
        index.put(stable);

        AtomicBoolean running = new AtomicBoolean(true);
        AtomicReference<String> failure = new AtomicReference<>();
        Thread[] readers = new Thread[3];
        for (int r = 0; r < readers.length; r++) {
            int seed = r;
            readers[r] = new Thread(() -> {
                Random random = new Random(seed);
                while (running.get() && failure.get() == null) {
                    int x = random.nextInt(81) - 40;
                    int z = random.nextInt(81) - 40;
                    if (index.findAt("world", x, 64, z, false, true) != stable) {
                        failure.set("stable claim missing at " + x + "," + z);
                    }
                }
            });
            readers[r].start();
        }

        long deadline = System.nanoTime() + 300_000_000L;
        try {
            do {
                writeRound(index, stable, failure);
            } while (System.nanoTime() < deadline && failure.get() == null);
        } finally {
            running.set(false);
            for (Thread reader : readers) {
                reader.join();
            }
        }

        assertNull(failure.get());
    }

    private static void writeRound(ClaimSnapshotIndex index, ClaimSnapshot stable, AtomicReference<String> failure) {
        List<ClaimSnapshot> all = new ArrayList<>();
        all.add(stable);
        index.rebuild(all);
        for (long id = 2; id < 3_000 && failure.get() == null; id++) {
            // Grows the world table through several resizes, with periodic full rebuilds and removals.
            ClaimSnapshot other = claim(id, "world", null, false,
                ClaimBounds.rectangle((int) id * 64, 0, 0, (int) id * 64 + 40, 255, 40));
            index.put(other);
            all.add(other);
            if (id % 500 == 0) {
                index.rebuild(all);
            }
            if (id % 7 == 0) {
                long removedId = id - 3;
                index.remove(removedId);
                all.removeIf(snapshot -> snapshot.id() == removedId);
            }
        }
    }

    private static ClaimSnapshot claim(
        long id,
        String world,
        Long parentId,
        boolean threeDimensional,
        ClaimBounds bounds
    ) {
        return new ClaimSnapshot(id, world, null, parentId, bounds, threeDimensional, parentId != null);
    }
}
