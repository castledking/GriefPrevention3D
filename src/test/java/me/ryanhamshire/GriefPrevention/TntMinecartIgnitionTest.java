package me.ryanhamshire.GriefPrevention;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.minecart.ExplosiveMinecart;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.projectiles.BlockProjectileSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.function.Supplier;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Issue #17: a TNT minecart explodes as soon as a burning projectile hits it, before any vehicle
 * damage event, so an untrusted player's flaming arrow blew it up inside a claim.
 */
class TntMinecartIgnitionTest {
    private static final UUID PLAYER_UUID = UUID.fromString("0b3c4f1e-7a43-4f3e-9a52-2f2d7c1e9a11");

    @AfterEach
    void clearPlugin() {
        GriefPrevention.instance = null;
    }

    @Test
    void anUntrustedPlayersBurningArrowIsPutOutBeforeItLightsTheMinecart() {
        Fixture fixture = new Fixture(false);

        fixture.handler.onProjectileHitExplosiveMinecart(fixture.hit(fixture.minecart));

        verify(fixture.arrow).setFireTicks(0);
    }

    @Test
    void containerTrustLetsAPlayerSetOffTheMinecartWhenBuildIsNotRequired() {
        Fixture fixture = new Fixture(false);
        fixture.trust(ClaimPermission.Container);

        fixture.handler.onProjectileHitExplosiveMinecart(fixture.hit(fixture.minecart));

        verify(fixture.arrow, never()).setFireTicks(anyInt());
    }

    @Test
    void whenVehiclesRequireBuildTrust_containerTrustIsNotEnough() {
        Fixture fixture = new Fixture(true);
        fixture.trust(ClaimPermission.Container);

        fixture.handler.onProjectileHitExplosiveMinecart(fixture.hit(fixture.minecart));

        verify(fixture.arrow).setFireTicks(0);
    }

    @Test
    void aDispenserOutsideTheClaimCannotSetOffTheMinecart() {
        Fixture fixture = new Fixture(false);
        BlockProjectileSource dispenser = mock(BlockProjectileSource.class);
        when(dispenser.getBlock()).thenReturn(mock(org.bukkit.block.Block.class));
        when(fixture.arrow.getShooter()).thenReturn(dispenser);

        fixture.handler.onProjectileHitExplosiveMinecart(fixture.hit(fixture.minecart));

        verify(fixture.arrow).setFireTicks(0);
    }

    @Test
    void anArrowThatIsNotBurningIsLeftToTheVehicleRule() {
        Fixture fixture = new Fixture(false);
        when(fixture.arrow.getFireTicks()).thenReturn(0);

        fixture.handler.onProjectileHitExplosiveMinecart(fixture.hit(fixture.minecart));

        verify(fixture.arrow, never()).setFireTicks(anyInt());
    }

    @Test
    void otherEntitiesAndUnclaimedLandAreLeftAlone() {
        Fixture fixture = new Fixture(false);
        fixture.handler.onProjectileHitExplosiveMinecart(fixture.hit(mock(Entity.class)));

        when(fixture.dataStore.getClaimAt(fixture.minecartLocation, false, null)).thenReturn(null);
        fixture.handler.onProjectileHitExplosiveMinecart(fixture.hit(fixture.minecart));

        verify(fixture.arrow, never()).setFireTicks(anyInt());
    }

    private static final class Fixture {
        private final Claim claim = mock(Claim.class);
        private final Player player = mock(Player.class);
        private final Arrow arrow = mock(Arrow.class);
        private final ExplosiveMinecart minecart = mock(ExplosiveMinecart.class);
        private final Location minecartLocation = mock(Location.class);
        private final DataStore dataStore = mock(DataStore.class);
        private final EntityDamageHandler handler;

        private Fixture(boolean vehiclesRequireBuildTrust) {
            GriefPrevention plugin = mock(GriefPrevention.class);
            plugin.config_claims_vehiclesRequireBuildTrust = vehiclesRequireBuildTrust;
            plugin.dataStore = dataStore;
            GriefPrevention.instance = plugin;

            World world = mock(World.class);
            when(plugin.claimsEnabledForWorld(world)).thenReturn(true);
            when(minecart.getWorld()).thenReturn(world);
            when(minecart.getLocation()).thenReturn(minecartLocation);
            when(dataStore.getClaimAt(minecartLocation, false, null)).thenReturn(claim);

            when(player.getUniqueId()).thenReturn(PLAYER_UUID);
            when(arrow.getShooter()).thenReturn(player);
            when(arrow.getFireTicks()).thenReturn(100);

            // Unstubbed permission checks deny, matching a player with no trust at all.
            Supplier<String> denied = () -> "no trust here";
            when(claim.checkPermission(any(Player.class), any(ClaimPermission.class), any())).thenReturn(denied);

            handler = new EntityDamageHandler(dataStore, plugin);
        }

        private void trust(ClaimPermission permission) {
            when(claim.checkPermission(eq(player), eq(permission), any())).thenReturn(null);
        }

        private ProjectileHitEvent hit(Entity target) {
            return new ProjectileHitEvent(arrow, target);
        }
    }
}
