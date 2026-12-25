package com.griefprevention.fabric.legacy;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** What today's vanilla tags hold of the blocks and items of releases that did not have the tag yet. */
public final class MissingTags
{
    private static final Map<String, Set<String>> TAGS = new HashMap<>();

    static
    {
        tag("dirt", "dirt", "grass_block", "podzol", "coarse_dirt", "mycelium");
        tag("snow", "snow", "snow_block");
        tag("base_stone_overworld", "stone", "granite", "diorite", "andesite");
        tag("base_stone_nether", "netherrack", "basalt", "blackstone");
        tag("climbable", "ladder", "vine", "scaffolding");
        tag("infiniburn_overworld", "netherrack", "magma_block");
        tag("infiniburn_nether", "netherrack", "magma_block");
        tag("infiniburn_end", "netherrack", "magma_block", "bedrock");
        tag("fence_gates", "oak_fence_gate", "spruce_fence_gate", "birch_fence_gate", "jungle_fence_gate",
                "acacia_fence_gate", "dark_oak_fence_gate");
        tag("pressure_plates", "oak_pressure_plate", "spruce_pressure_plate", "birch_pressure_plate",
                "jungle_pressure_plate", "acacia_pressure_plate", "dark_oak_pressure_plate", "stone_pressure_plate",
                "light_weighted_pressure_plate", "heavy_weighted_pressure_plate");
        tag("lectern_books", "written_book", "writable_book");
    }

    private MissingTags()
    {
    }

    private static void tag(String tag, String... ids)
    {
        TAGS.put(tag, new HashSet<>(Arrays.asList(ids)));
    }

    public static boolean contains(String tag, String namespace, String path)
    {
        return "minecraft".equals(namespace) && TAGS.getOrDefault(tag, Collections.emptySet()).contains(path);
    }
}
