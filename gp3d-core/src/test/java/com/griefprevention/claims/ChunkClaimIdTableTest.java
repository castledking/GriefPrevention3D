package com.griefprevention.claims;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ChunkClaimIdTableTest {

    @Test
    void packsChunkCoordinatesWithoutCollisions() {
        int[] coordinates = {
            Integer.MIN_VALUE >> 4, (Integer.MIN_VALUE >> 4) + 1, -2, -1, 0, 1, (Integer.MAX_VALUE >> 4) - 1, Integer.MAX_VALUE >> 4
        };
        Set<Long> keys = new LinkedHashSet<>();
        for (int x : coordinates) {
            for (int z : coordinates) {
                assertTrue(keys.add(ChunkClaimIdTable.key(x, z)), "duplicate key for " + x + "," + z);
            }
        }
        assertTrue(!keys.contains(Long.MIN_VALUE), "reachable chunk produced the reserved key");
    }

    @Test
    void promotesSharedChunksAndDemotesThemAgain() {
        ChunkClaimIdTable table = new ChunkClaimIdTable();
        long key = ChunkClaimIdTable.key(-1, -1);

        table.add(key, Long.MIN_VALUE);
        table.add(key, Long.MAX_VALUE);
        table.add(key, 0L);
        table.add(key, Long.MAX_VALUE);
        int slot = table.find(key);
        assertEquals(Long.MIN_VALUE, table.firstId(slot));
        assertArrayEquals(new long[] { Long.MAX_VALUE, 0L }, table.extraIds(slot));

        table.remove(key, Long.MIN_VALUE);
        slot = table.find(key);
        assertEquals(Long.MAX_VALUE, table.firstId(slot));
        assertArrayEquals(new long[] { 0L }, table.extraIds(slot));

        table.remove(key, 0L);
        slot = table.find(key);
        assertEquals(Long.MAX_VALUE, table.firstId(slot));
        assertEquals(0, table.extraIds(slot).length);

        table.remove(key, Long.MAX_VALUE);
        assertEquals(-1, table.find(key));
        assertTrue(table.isEmpty());
    }

    @Test
    void matchesSetMultimapUnderRandomChurn() {
        for (long seed = 1; seed <= 8; seed++) {
            Random random = new Random(seed);
            ChunkClaimIdTable table = new ChunkClaimIdTable();
            Map<Long, LinkedHashSet<Long>> model = new HashMap<>();
            // A dense coordinate range forces long probe chains, wrap-around and repeated resizes.
            int range = 4 + random.nextInt(60);

            for (int step = 0; step < 40_000; step++) {
                long key = ChunkClaimIdTable.key(random.nextInt(range) - range / 2, random.nextInt(range) - range / 2);
                long id = random.nextInt(6) - 3;
                if (random.nextInt(100) < 55) {
                    table.add(key, id);
                    model.computeIfAbsent(key, ignored -> new LinkedHashSet<>()).add(id);
                } else {
                    table.remove(key, id);
                    Set<Long> ids = model.get(key);
                    if (ids != null) {
                        ids.remove(id);
                        if (ids.isEmpty()) {
                            model.remove(key);
                        }
                    }
                }

                if (step % 997 == 0) {
                    assertMatches(table, model, range, "seed " + seed + " step " + step);
                }
            }
            assertMatches(table, model, range, "seed " + seed + " end");
        }
    }

    private static void assertMatches(ChunkClaimIdTable table, Map<Long, LinkedHashSet<Long>> model, int range, String context) {
        assertEquals(model.size(), table.size(), context);
        for (int x = -range; x <= range; x++) {
            for (int z = -range; z <= range; z++) {
                long key = ChunkClaimIdTable.key(x, z);
                LinkedHashSet<Long> expected = model.get(key);
                int slot = table.find(key);
                if (expected == null) {
                    assertEquals(-1, slot, context);
                    continue;
                }
                assertTrue(slot >= 0, context);
                List<Long> actual = new ArrayList<>();
                actual.add(table.firstId(slot));
                for (long id : table.extraIds(slot)) {
                    actual.add(id);
                }
                assertEquals(new ArrayList<>(expected), actual, context + " key " + x + "," + z);
            }
        }
    }
}
