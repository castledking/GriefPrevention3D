package com.griefprevention.claims;

import java.util.Arrays;

/**
 * Open-addressing map from a packed chunk key to the ids of the claims touching that chunk.
 *
 * <p>Most chunks belong to a single claim, so the first id is stored inline in a primitive array and
 * an extra id array is only allocated once a second claim shares the chunk. Not thread-safe; every
 * access is guarded by the owning {@link ClaimSnapshotIndex}.</p>
 */
final class ChunkClaimIdTable
{
    /**
     * Chunk coordinates are block coordinates shifted right by four, so chunk X never reaches
     * {@link Integer#MIN_VALUE} and this packed key can never be produced by {@link #key(int, int)}.
     */
    private static final long EMPTY_KEY = Long.MIN_VALUE;
    private static final long[] NO_IDS = new long[0];
    private static final int MIN_CAPACITY = 16;
    private static final float LOAD_FACTOR = 0.75f;

    private long[] keys;
    private long[] firstIds;
    /** Ids beyond the first per slot; {@code null} while the chunk has a single claim. */
    private long[][] extraIds;
    private int mask;
    private int size;
    private int resizeThreshold;

    ChunkClaimIdTable()
    {
        allocate(MIN_CAPACITY);
    }

    static long key(int chunkX, int chunkZ)
    {
        return ((long) chunkX << 32) | (chunkZ & 0xFFFFFFFFL);
    }

    int size()
    {
        return this.size;
    }

    boolean isEmpty()
    {
        return this.size == 0;
    }

    int capacity()
    {
        return this.keys.length;
    }

    /**
     * @return the slot holding {@code key}, or {@code -1} if no claim touches that chunk
     */
    int find(long key)
    {
        int pos = mix(key) & this.mask;
        long current;
        while ((current = this.keys[pos]) != EMPTY_KEY)
        {
            if (current == key)
            {
                return pos;
            }
            pos = (pos + 1) & this.mask;
        }
        return -1;
    }

    long firstId(int slot)
    {
        return this.firstIds[slot];
    }

    /**
     * @return the ids sharing the slot beyond {@link #firstId(int)}; never {@code null}
     */
    long[] extraIds(int slot)
    {
        long[] extra = this.extraIds[slot];
        return extra == null ? NO_IDS : extra;
    }

    void add(long key, long id)
    {
        if (key == EMPTY_KEY)
        {
            throw new IllegalArgumentException("Chunk key is reserved.");
        }

        int pos = mix(key) & this.mask;
        long current;
        while ((current = this.keys[pos]) != EMPTY_KEY)
        {
            if (current == key)
            {
                addToSlot(pos, id);
                return;
            }
            pos = (pos + 1) & this.mask;
        }

        this.keys[pos] = key;
        this.firstIds[pos] = id;
        if (++this.size >= this.resizeThreshold)
        {
            rehash(this.keys.length * 2);
        }
    }

    void remove(long key, long id)
    {
        int slot = find(key);
        if (slot < 0)
        {
            return;
        }

        long[] extra = this.extraIds[slot];
        if (this.firstIds[slot] == id)
        {
            if (extra == null)
            {
                removeSlot(slot);
                return;
            }
            this.firstIds[slot] = extra[0];
            this.extraIds[slot] = without(extra, 0);
            return;
        }

        if (extra == null)
        {
            return;
        }
        for (int i = 0; i < extra.length; i++)
        {
            if (extra[i] == id)
            {
                this.extraIds[slot] = without(extra, i);
                return;
            }
        }
    }

    private void addToSlot(int slot, long id)
    {
        if (this.firstIds[slot] == id)
        {
            return;
        }

        long[] extra = this.extraIds[slot];
        if (extra == null)
        {
            this.extraIds[slot] = new long[] { id };
            return;
        }
        for (long existing : extra)
        {
            if (existing == id)
            {
                return;
            }
        }
        long[] grown = Arrays.copyOf(extra, extra.length + 1);
        grown[extra.length] = id;
        this.extraIds[slot] = grown;
    }

    /** @return {@code ids} without {@code index}, or {@code null} once no ids remain */
    private static long[] without(long[] ids, int index)
    {
        if (ids.length == 1)
        {
            return null;
        }
        long[] shrunk = new long[ids.length - 1];
        System.arraycopy(ids, 0, shrunk, 0, index);
        System.arraycopy(ids, index + 1, shrunk, index, ids.length - index - 1);
        return shrunk;
    }

    /**
     * Backward-shift deletion: keeps every probe chain contiguous without tombstones.
     */
    private void removeSlot(int slot)
    {
        this.size--;
        int last = slot;
        int pos = slot;
        while (true)
        {
            pos = (pos + 1) & this.mask;
            long current = this.keys[pos];
            if (current == EMPTY_KEY)
            {
                break;
            }

            int home = mix(current) & this.mask;
            boolean canMove = last <= pos ? (home <= last || home > pos) : (home <= last && home > pos);
            if (!canMove)
            {
                continue;
            }

            this.keys[last] = current;
            this.firstIds[last] = this.firstIds[pos];
            this.extraIds[last] = this.extraIds[pos];
            last = pos;
        }

        this.keys[last] = EMPTY_KEY;
        this.firstIds[last] = 0L;
        this.extraIds[last] = null;
    }

    private void rehash(int newCapacity)
    {
        long[] oldKeys = this.keys;
        long[] oldFirstIds = this.firstIds;
        long[][] oldExtraIds = this.extraIds;
        allocate(newCapacity);

        for (int i = 0; i < oldKeys.length; i++)
        {
            long key = oldKeys[i];
            if (key == EMPTY_KEY)
            {
                continue;
            }
            int pos = mix(key) & this.mask;
            while (this.keys[pos] != EMPTY_KEY)
            {
                pos = (pos + 1) & this.mask;
            }
            this.keys[pos] = key;
            this.firstIds[pos] = oldFirstIds[i];
            this.extraIds[pos] = oldExtraIds[i];
        }
    }

    private void allocate(int capacity)
    {
        if (capacity <= 0 || capacity > (1 << 30))
        {
            throw new IllegalStateException("Chunk claim index cannot grow beyond 2^30 chunks per world.");
        }
        this.keys = new long[capacity];
        Arrays.fill(this.keys, EMPTY_KEY);
        this.firstIds = new long[capacity];
        this.extraIds = new long[capacity][];
        this.mask = capacity - 1;
        this.resizeThreshold = Math.min(capacity - 1, (int) Math.ceil(capacity * LOAD_FACTOR));
    }

    private static int mix(long key)
    {
        long h = key * 0x9E3779B97F4A7C15L;
        h ^= h >>> 32;
        return (int) (h ^ (h >>> 16));
    }
}
