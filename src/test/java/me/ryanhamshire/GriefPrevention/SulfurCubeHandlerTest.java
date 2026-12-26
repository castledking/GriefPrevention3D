package me.ryanhamshire.GriefPrevention;

import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerAnimationType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SulfurCubeHandlerTest
{
    // The test Bukkit API predates sulfur cubes. Even a manually registered listener must
    // skip the 1.7.10 world scan and the projectile hit-entity API missing through 1.8.
    private final SulfurCubeHandler handler = new SulfurCubeHandler(mock(GriefPrevention.class), mock(DataStore.class));

    @Test
    void unsupportedArmSwingDoesNotLookUpThePlayerOrScanTheWorld()
    {
        assertFalse(SulfurCubeHandler.SUPPORTED);
        PlayerAnimationEvent event = mock(PlayerAnimationEvent.class);
        when(event.getAnimationType()).thenReturn(PlayerAnimationType.ARM_SWING);
        handler.onPlayerSwing(event);
        verify(event, never()).getPlayer();
    }

    @Test
    void unsupportedProjectileHitDoesNotReadModernEventFields()
    {
        ProjectileHitEvent event = mock(ProjectileHitEvent.class);
        handler.onProjectileHit(event);
        verifyNoInteractions(event);
    }
}
