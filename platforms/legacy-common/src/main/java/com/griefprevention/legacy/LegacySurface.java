package com.griefprevention.legacy;

/** Read-only terrain lookup for 2D previews. Never load a chunk to answer a query. */
@FunctionalInterface
public interface LegacySurface
{
    /** Whether a marker can replace this block visually, including a fluid surface. */
    boolean solid(int x, int y, int z);
}
