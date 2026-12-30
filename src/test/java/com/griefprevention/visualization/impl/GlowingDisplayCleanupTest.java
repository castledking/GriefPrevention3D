package com.griefprevention.visualization.impl;

import org.bukkit.Chunk;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;
import java.util.HashSet;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GlowingDisplayCleanupTest
{
    private static final String VIEWER = "gp_vis_d4e44ea0-32d2-4dbc-9281-4753fae4b83b";

    @Test
    void removesBothSavedMarkerKindsWithoutRemovingLiveMarkersOrOtherEntities()
    {
        Entity outline = display("gp_vis", VIEWER, "gp_vis_outline");
        Entity subdivision = display("gp_vis", VIEWER, "gp_vis_subdiv");
        Entity live = display("gp_vis", VIEWER, "gp_vis_outline");
        when(live.isPersistent()).thenReturn(false);
        Entity other = mock(Entity.class);
        when(other.isPersistent()).thenReturn(true);
        when(other.getScoreboardTags()).thenReturn(new HashSet<>(Arrays.asList("gp_vis", VIEWER, "gp_vis_outline")));

        load(other, outline, live, subdivision);

        verify(outline).remove();
        verify(subdivision).remove();
        verify(live, never()).remove();
        verify(other, never()).remove();
    }

    @Test
    void leavesDisplaysWithoutTheFullMarkerSignatureAlone()
    {
        Entity[] unrelated = {
                display(),
                display(VIEWER, "gp_vis_outline"),
                display("gp_vis", "gp_vis_subdiv"),
                display("gp_vis", VIEWER),
                display("gp_vis", VIEWER, "gp_vis_outline_custom")
        };

        load(unrelated);

        for (Entity display : unrelated) verify(display, never()).remove();
    }

    @ParameterizedTest
    @ValueSource(strings = {"gp_vis_1-2-3-4-5", "gp_vis_z4e44ea0-32d2-4dbc-9281-4753fae4b83b", VIEWER + "_copy"})
    void requiresACanonicalViewerUuid(String viewer)
    {
        Entity malformed = display("gp_vis", viewer, "gp_vis_outline");
        load(malformed);
        verify(malformed, never()).remove();
    }

    private static BlockDisplay display(String... tags)
    {
        BlockDisplay display = mock(BlockDisplay.class);
        when(display.isPersistent()).thenReturn(true);
        when(display.getScoreboardTags()).thenReturn(new HashSet<>(Arrays.asList(tags)));
        return display;
    }

    private static void load(Entity... entities)
    {
        new GlowingDisplayCleanup().onEntitiesLoad(new EntitiesLoadEvent(mock(Chunk.class), Arrays.asList(entities)));
    }
}
