package com.griefprevention.claims;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Chunk-aware in-memory index for platform-neutral claim snapshots.
 */
public final class ClaimSnapshotIndex
{
    private Map<Long, ClaimSnapshot> snapshotsById = new HashMap<>();
    private Map<String, ChunkClaimIdTable> chunkClaimIdsByWorld = new HashMap<>();

    public synchronized void clear()
    {
        this.snapshotsById.clear();
        this.chunkClaimIdsByWorld.clear();
    }

    public synchronized void rebuild(@NotNull Collection<ClaimSnapshot> snapshots)
    {
        Map<Long, ClaimSnapshot> previousSnapshots = this.snapshotsById;
        Map<String, ChunkClaimIdTable> previousChunks = this.chunkClaimIdsByWorld;
        this.snapshotsById = new HashMap<>();
        this.chunkClaimIdsByWorld = new HashMap<>();
        try
        {
            for (ClaimSnapshot snapshot : snapshots)
            {
                put(snapshot);
            }
        }
        catch (RuntimeException | Error e)
        {
            // Keep the previous complete index rather than a partially rebuilt one.
            this.snapshotsById = previousSnapshots;
            this.chunkClaimIdsByWorld = previousChunks;
            throw e;
        }
    }

    public synchronized void put(@NotNull ClaimSnapshot snapshot)
    {
        long id = requireId(snapshot);
        remove(id);

        this.snapshotsById.put(id, snapshot);
        ChunkClaimIdTable worldChunks = this.chunkClaimIdsByWorld.get(snapshot.worldKey());
        if (worldChunks == null)
        {
            worldChunks = new ChunkClaimIdTable();
            this.chunkClaimIdsByWorld.put(snapshot.worldKey(), worldChunks);
        }

        ClaimBounds bounds = snapshot.bounds();
        int maxChunkX = bounds.maxX() >> 4;
        int maxChunkZ = bounds.maxZ() >> 4;
        for (int chunkX = bounds.minX() >> 4; chunkX <= maxChunkX; chunkX++)
        {
            for (int chunkZ = bounds.minZ() >> 4; chunkZ <= maxChunkZ; chunkZ++)
            {
                worldChunks.add(ChunkClaimIdTable.key(chunkX, chunkZ), id);
            }
        }
    }

    public synchronized @Nullable ClaimSnapshot remove(long id)
    {
        ClaimSnapshot removed = this.snapshotsById.remove(id);
        if (removed == null)
        {
            return null;
        }

        ChunkClaimIdTable worldChunks = this.chunkClaimIdsByWorld.get(removed.worldKey());
        if (worldChunks == null)
        {
            return removed;
        }

        ClaimBounds bounds = removed.bounds();
        int maxChunkX = bounds.maxX() >> 4;
        int maxChunkZ = bounds.maxZ() >> 4;
        for (int chunkX = bounds.minX() >> 4; chunkX <= maxChunkX; chunkX++)
        {
            for (int chunkZ = bounds.minZ() >> 4; chunkZ <= maxChunkZ; chunkZ++)
            {
                worldChunks.remove(ChunkClaimIdTable.key(chunkX, chunkZ), id);
            }
        }

        if (worldChunks.isEmpty())
        {
            this.chunkClaimIdsByWorld.remove(removed.worldKey());
        }

        return removed;
    }

    public synchronized @Nullable ClaimSnapshot get(long id)
    {
        return this.snapshotsById.get(id);
    }

    public synchronized @NotNull List<ClaimSnapshot> snapshots()
    {
        List<ClaimSnapshot> snapshots = new ArrayList<>(this.snapshotsById.values());
        snapshots.sort(Comparator.comparing(ClaimSnapshot::id, Comparator.nullsLast(Long::compareTo)));
        return Collections.unmodifiableList(snapshots);
    }

    public synchronized @NotNull List<ClaimSnapshot> candidates(@NotNull String worldKey, @NotNull ClaimBounds bounds)
    {
        ChunkClaimIdTable worldChunks = this.chunkClaimIdsByWorld.get(worldKey);
        if (worldChunks == null)
        {
            return Collections.emptyList();
        }

        int minChunkX = bounds.minX() >> 4;
        int maxChunkX = bounds.maxX() >> 4;
        int minChunkZ = bounds.minZ() >> 4;
        int maxChunkZ = bounds.maxZ() >> 4;
        // Ids are unique within one chunk, so only multi-chunk queries need de-duplication.
        Set<Long> seenIds = minChunkX == maxChunkX && minChunkZ == maxChunkZ ? null : new HashSet<>();
        List<ClaimSnapshot> candidates = new ArrayList<>();
        for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++)
        {
            for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++)
            {
                int slot = worldChunks.find(ChunkClaimIdTable.key(chunkX, chunkZ));
                if (slot < 0)
                {
                    continue;
                }

                addCandidate(worldChunks.firstId(slot), bounds, seenIds, candidates);
                for (long id : worldChunks.extraIds(slot))
                {
                    addCandidate(id, bounds, seenIds, candidates);
                }
            }
        }

        // compareBySpecificity is a total order over distinct ids, so bucket order cannot leak into results.
        candidates.sort(ClaimSnapshotIndex::compareBySpecificity);
        return Collections.unmodifiableList(candidates);
    }

    private void addCandidate(
            long id,
            @NotNull ClaimBounds bounds,
            @Nullable Set<Long> seenIds,
            @NotNull List<ClaimSnapshot> candidates)
    {
        if (seenIds != null && !seenIds.add(id))
        {
            return;
        }

        ClaimSnapshot snapshot = this.snapshotsById.get(id);
        if (snapshot != null && snapshot.bounds().intersects(bounds, true))
        {
            candidates.add(snapshot);
        }
    }

    public synchronized @Nullable ClaimSnapshot findAt(
            @NotNull String worldKey,
            int x,
            int y,
            int z,
            boolean ignoreHeight,
            boolean ignoreSubclaims)
    {
        ChunkClaimIdTable worldChunks = this.chunkClaimIdsByWorld.get(worldKey);
        if (worldChunks == null)
        {
            return null;
        }

        int slot = worldChunks.find(ChunkClaimIdTable.key(x >> 4, z >> 4));
        if (slot < 0)
        {
            return null;
        }

        ClaimSnapshot best = pickAt(null, worldChunks.firstId(slot), worldKey, x, y, z, ignoreHeight, ignoreSubclaims);
        for (long id : worldChunks.extraIds(slot))
        {
            best = pickAt(best, id, worldKey, x, y, z, ignoreHeight, ignoreSubclaims);
        }
        return best;
    }

    private @Nullable ClaimSnapshot pickAt(
            @Nullable ClaimSnapshot best,
            long id,
            @NotNull String worldKey,
            int x,
            int y,
            int z,
            boolean ignoreHeight,
            boolean ignoreSubclaims)
    {
        ClaimSnapshot snapshot = this.snapshotsById.get(id);
        if (snapshot == null || (ignoreSubclaims && snapshot.subdivision()))
        {
            return best;
        }

        // contains() implies the column intersection candidates() filters on for a single point.
        // A shaped subdivision does not extend through another floor when an inspection
        // ignores the depth of a surface claim.
        boolean ignoreY = ignoreHeight && !(snapshot.subdivision() && snapshot.threeDimensional()
                && snapshot.bounds().isShaped());
        if (!snapshot.contains(worldKey, x, y, z, ignoreY))
        {
            return best;
        }

        return best == null || compareAt(snapshot, best, y) < 0 ? snapshot : best;
    }

    private int compareAt(@NotNull ClaimSnapshot first, @NotNull ClaimSnapshot second, int y)
    {
        boolean firstContainsY3D = first.threeDimensional() && first.bounds().containsY(y);
        boolean secondContainsY3D = second.threeDimensional() && second.bounds().containsY(y);
        if (firstContainsY3D != secondContainsY3D)
        {
            return firstContainsY3D ? -1 : 1;
        }

        if (firstContainsY3D)
        {
            int yCompare = Integer.compare(first.bounds().yHeight(), second.bounds().yHeight());
            if (yCompare != 0)
            {
                return yCompare;
            }
        }

        // A nested shaped volume can exactly match its parent's dimensions. Prefer
        // its own trust list without changing legacy rectangular tie breaking.
        if (firstContainsY3D && first.subdivision() && second.subdivision()
                && (first.bounds().isShaped() || second.bounds().isShaped())
                && first.bounds().area() == second.bounds().area())
        {
            int depthCompare = Integer.compare(depth(second), depth(first));
            if (depthCompare != 0) return depthCompare;
        }
        return compareBySpecificity(first, second);
    }

    private int depth(ClaimSnapshot claim)
    {
        int depth = 0;
        while (claim != null && claim.parentId() != null && depth < snapshotsById.size())
        {
            claim = snapshotsById.get(claim.parentId());
            depth++;
        }
        return depth;
    }

    private static int compareBySpecificity(@NotNull ClaimSnapshot first, @NotNull ClaimSnapshot second)
    {
        int areaCompare = Integer.compare(first.bounds().area(), second.bounds().area());
        if (areaCompare != 0)
        {
            return areaCompare;
        }

        if (first.subdivision() != second.subdivision())
        {
            return first.subdivision() ? -1 : 1;
        }

        Long firstId = first.id();
        Long secondId = second.id();
        if (Objects.equals(firstId, secondId))
        {
            return 0;
        }
        if (firstId == null)
        {
            return 1;
        }
        if (secondId == null)
        {
            return -1;
        }
        return Long.compare(firstId, secondId);
    }

    private static long requireId(@NotNull ClaimSnapshot snapshot)
    {
        Long id = snapshot.id();
        if (id == null)
        {
            throw new IllegalArgumentException("Indexed claim snapshots must have an id.");
        }

        return id;
    }
}
