package com.griefprevention.claims;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * Drives {@link ClaimSnapshotIndex} and the pre-change {@link LegacyClaimSnapshotIndex} through identical
 * randomized mutations and asserts every lookup agrees.
 */
class ClaimSnapshotIndexDifferentialTest {

    private static final String[] WORLDS = { "world", "world_nether", "world_the_end" };
    private static final long[] EDGE_IDS = { Long.MIN_VALUE, -1L, 0L, 1L, 127L, 128L, Long.MAX_VALUE };
    /** Anchors spanning negative chunks, chunk seams and the extremes of the block coordinate range. */
    private static final int[] ANCHORS = {
        Integer.MIN_VALUE, -30_000_000, -4_097, -17, -16, -1, 0, 15, 16, 4_096, 30_000_000, Integer.MAX_VALUE - 40
    };

    @Test
    void agreesWithLegacyIndexAcrossRandomizedLifecycle() {
        for (long seed = 1; seed <= 12; seed++) {
            runScenario(seed, 1_500);
        }
    }

    private static void runScenario(long seed, int steps) {
        Random random = new Random(seed);
        ClaimSnapshotIndex index = new ClaimSnapshotIndex();
        LegacyClaimSnapshotIndex legacy = new LegacyClaimSnapshotIndex();
        Map<Long, ClaimSnapshot> live = new HashMap<>();
        List<Long> idPool = new ArrayList<>();
        for (long id : EDGE_IDS) {
            idPool.add(id);
        }

        for (int step = 0; step < steps; step++) {
            String context = "seed " + seed + " step " + step;
            int roll = random.nextInt(100);
            if (roll < 30 || live.isEmpty()) {
                long id = random.nextInt(4) == 0 ? idPool.get(random.nextInt(idPool.size())) : random.nextLong();
                idPool.add(id);
                apply(index, legacy, live, randomClaim(random, id, null));
            } else if (roll < 45) {
                ClaimSnapshot parent = pick(random, live);
                createStackedSubdivisions(random, index, legacy, live, parent);
            } else if (roll < 60) {
                ClaimSnapshot existing = pick(random, live);
                apply(index, legacy, live, resize(random, existing));
            } else if (roll < 70) {
                ClaimSnapshot existing = pick(random, live);
                apply(index, legacy, live, moveToWorld(existing, WORLDS[random.nextInt(WORLDS.length)]));
            } else if (roll < 88) {
                long id = random.nextInt(5) == 0 ? random.nextLong() : pick(random, live).id();
                assertSame(legacy.remove(id), index.remove(id), context);
                live.remove(id);
            } else if (roll < 97) {
                List<ClaimSnapshot> source = new ArrayList<>(live.values());
                Collections.shuffle(source, random);
                if (!source.isEmpty() && random.nextBoolean()) {
                    // Duplicate ids in a rebuild: the last occurrence wins for both implementations.
                    source.add(source.get(random.nextInt(source.size())));
                }
                index.rebuild(source);
                legacy.rebuild(source);
            } else {
                index.clear();
                legacy.clear();
                live.clear();
            }

            if (step % 10 == 0 || step == steps - 1) {
                assertAgree(random, index, legacy, live, context);
            }
        }
    }

    private static void apply(
        ClaimSnapshotIndex index,
        LegacyClaimSnapshotIndex legacy,
        Map<Long, ClaimSnapshot> live,
        ClaimSnapshot snapshot
    ) {
        index.put(snapshot);
        legacy.put(snapshot);
        live.put(snapshot.id(), snapshot);
    }

    private static void createStackedSubdivisions(
        Random random,
        ClaimSnapshotIndex index,
        LegacyClaimSnapshotIndex legacy,
        Map<Long, ClaimSnapshot> live,
        ClaimSnapshot parent
    ) {
        ClaimBounds outer = parent.bounds();
        int count = 1 + random.nextInt(5);
        int minX = outer.minX() + random.nextInt(Math.max(1, Math.min(outer.xLength(), 64)));
        int minZ = outer.minZ() + random.nextInt(Math.max(1, Math.min(outer.zLength(), 64)));
        int maxX = (int) Math.min(outer.maxX(), (long) minX + random.nextInt(40));
        int maxZ = (int) Math.min(outer.maxZ(), (long) minZ + random.nextInt(40));
        for (int i = 0; i < count; i++) {
            // Same X/Z footprint at overlapping or nested heights, plus the occasional 2D subdivision.
            int minY = -64 + random.nextInt(200);
            int maxY = minY + random.nextInt(i == 0 ? 300 : 30);
            boolean threeDimensional = random.nextInt(4) != 0;
            ClaimSnapshot child = new ClaimSnapshot(
                random.nextLong(), parent.worldKey(), parent.ownerId(), parent.id(),
                ClaimBounds.rectangle(minX, minY, minZ, maxX, maxY, maxZ), threeDimensional, true);
            apply(index, legacy, live, child);
        }
    }

    private static ClaimSnapshot randomClaim(Random random, long id, Long parentId) {
        String world = WORLDS[random.nextInt(WORLDS.length)];
        int x = anchor(random);
        int z = anchor(random);
        int size = random.nextInt(10) == 0 ? 200 + random.nextInt(1_200) : random.nextInt(80);
        int minY = -64 + random.nextInt(64);
        return new ClaimSnapshot(id, world, null, parentId,
            ClaimBounds.rectangle(x, minY, z, clamp((long) x + random.nextInt(size + 1)), 319, clamp((long) z + random.nextInt(size + 1))),
            false, false);
    }

    private static ClaimSnapshot resize(Random random, ClaimSnapshot existing) {
        ClaimBounds bounds = existing.bounds();
        int dx = random.nextInt(65) - 32;
        int dz = random.nextInt(65) - 32;
        long minX = (long) bounds.minX() + (random.nextBoolean() ? dx : 0);
        long minZ = (long) bounds.minZ() + (random.nextBoolean() ? dz : 0);
        long maxX = (long) bounds.maxX() + random.nextInt(33) - 16;
        long maxZ = (long) bounds.maxZ() + random.nextInt(33) - 16;
        return new ClaimSnapshot(existing.id(), existing.worldKey(), existing.ownerId(), existing.parentId(),
            ClaimBounds.rectangle(clamp(minX), bounds.minY(), clamp(minZ), clamp(maxX), bounds.maxY(), clamp(maxZ)),
            existing.threeDimensional(), existing.subdivision());
    }

    private static ClaimSnapshot moveToWorld(ClaimSnapshot existing, String world) {
        return new ClaimSnapshot(existing.id(), world, existing.ownerId(), existing.parentId(), existing.bounds(),
            existing.threeDimensional(), existing.subdivision());
    }

    private static void assertAgree(
        Random random,
        ClaimSnapshotIndex index,
        LegacyClaimSnapshotIndex legacy,
        Map<Long, ClaimSnapshot> live,
        String context
    ) {
        assertEquals(legacy.snapshots(), index.snapshots(), context);
        for (Long id : live.keySet()) {
            assertSame(legacy.get(id), index.get(id), context);
        }

        List<ClaimSnapshot> claims = new ArrayList<>(live.values());
        for (int probe = 0; probe < 40; probe++) {
            String world = WORLDS[random.nextInt(WORLDS.length)];
            int x;
            int y = -80 + random.nextInt(420);
            int z;
            if (!claims.isEmpty() && random.nextInt(5) != 0) {
                ClaimBounds bounds = claims.get(random.nextInt(claims.size())).bounds();
                x = edgeBiased(random, bounds.minX(), bounds.maxX());
                z = edgeBiased(random, bounds.minZ(), bounds.maxZ());
                if (random.nextBoolean()) {
                    y = edgeBiased(random, bounds.minY(), bounds.maxY());
                }
            } else {
                x = anchor(random) + random.nextInt(64) - 32;
                z = anchor(random) + random.nextInt(64) - 32;
            }

            for (int flags = 0; flags < 4; flags++) {
                boolean ignoreHeight = (flags & 1) != 0;
                boolean ignoreSubclaims = (flags & 2) != 0;
                assertSame(
                    legacy.findAt(world, x, y, z, ignoreHeight, ignoreSubclaims),
                    index.findAt(world, x, y, z, ignoreHeight, ignoreSubclaims),
                    context + " findAt " + world + " " + x + "," + y + "," + z + " flags " + flags);
            }

            ClaimBounds query = ClaimBounds.rectangle(x, y, z,
                clamp((long) x + random.nextInt(random.nextInt(4) == 0 ? 400 : 20) - 10), y,
                clamp((long) z + random.nextInt(random.nextInt(4) == 0 ? 400 : 20) - 10));
            assertEquals(legacy.candidates(world, query), index.candidates(world, query),
                context + " candidates " + world + " " + query);
        }
    }

    private static int edgeBiased(Random random, int min, int max) {
        switch (random.nextInt(6)) {
            case 0: return min;
            case 1: return max;
            case 2: return clamp((long) min - 1);
            case 3: return clamp((long) max + 1);
            default: return clamp(min + (long) (random.nextDouble() * ((long) max - min + 1)));
        }
    }

    private static int anchor(Random random) {
        return clamp((long) ANCHORS[random.nextInt(ANCHORS.length)] + random.nextInt(33) - 16);
    }

    private static int clamp(long value) {
        return (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, value));
    }

    private static ClaimSnapshot pick(Random random, Map<Long, ClaimSnapshot> live) {
        int target = random.nextInt(live.size());
        for (ClaimSnapshot snapshot : live.values()) {
            if (target-- == 0) {
                return snapshot;
            }
        }
        throw new IllegalStateException();
    }
}
