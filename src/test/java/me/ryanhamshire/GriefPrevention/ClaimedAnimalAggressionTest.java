package me.ryanhamshire.GriefPrevention;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.griefprevention.platform.knockback.SpigotKnockbackProtectionHandler;
import com.griefprevention.test.ServerMocks;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Cow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Horse;
import org.bukkit.entity.Player;
import org.bukkit.entity.PolarBear;
import org.bukkit.entity.Wolf;
import org.bukkit.event.entity.EntityCombustByEntityEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityKnockbackByEntityEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.plugin.PluginManager;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Animals in a claim may not be used to get around its protection: a pet needs its owner's trust to
 * attack claimed animals (GriefPrevention#2642), and a polar bear guarding cubs may not attack a
 * player who is not allowed to hit it back.
 */
@SuppressWarnings("null")
class ClaimedAnimalAggressionTest {

    private static final UUID OWNER_ID = UUID.fromString("b7c2e4a1-5d3f-4b8e-a6c9-1e2d3f4a5b6c");

    private static Server server;

    @BeforeAll
    static void beforeAll() {
        server = ServerMocks.newServer();
        doReturn(mock(PluginManager.class)).when(server).getPluginManager();
        Bukkit.setServer(server);
    }

    @AfterAll
    static void afterAll() {
        GriefPrevention.instance = null;
        ServerMocks.unsetBukkitServer();
    }

    @ParameterizedTest
    @CsvSource({
            "false, Container, true",
            "false, PVE, false",
            "true, Container, false",
            "true, PVE, true"
    })
    void creatureCombatUsesTheConfiguredTrust(boolean pveEnabled, ClaimPermission grant, boolean allowed) {
        Fixture f = new Fixture(false);
        f.handler.instance.config_claims_allowPvETrust = pveEnabled;
        f.handler.instance.config_claims_vehiclesRequireBuildTrust = true;
        f.grant(grant);

        EntityDamageByEntityEvent melee = damage(f.owner, f.cow);
        f.handler.onEntityDamage(melee);
        verify(melee, allowed ? never() : times(1)).setCancelled(true);

        Arrow arrow = mock(Arrow.class);
        when(arrow.getShooter()).thenReturn(f.owner);
        when(arrow.getType()).thenReturn(EntityType.ARROW);
        EntityDamageByEntityEvent ranged = damage(arrow, f.cow);
        f.handler.onEntityDamage(ranged);
        verify(ranged, allowed ? never() : times(1)).setCancelled(true);

        EntityDamageByEntityEvent wolf = damage(f.wolf, f.cow);
        f.handler.onEntityDamage(wolf);
        verify(wolf, allowed ? never() : times(1)).setCancelled(true);

        EntityTargetLivingEntityEvent bear = new EntityTargetLivingEntityEvent(
                f.bear, f.owner, EntityTargetEvent.TargetReason.CLOSEST_PLAYER);
        f.handler.onEntityTargetLivingEntity(bear);
        assertEquals(!allowed, bear.isCancelled());
    }

    @ParameterizedTest
    @CsvSource({
            // Require build, require PvE, grant build, grant PvE, allow damage
            "false, false, false, false, true",
            "true,  false, false, false, false",
            "true,  false, true,  false, true",
            "true,  true,  false, true,  false",
            "true,  true,  true,  false, false",
            "true,  true,  true,  true,  true"
    })
    void claimedMountsCheckDirectAndIndirectAttacks(boolean requireBuild, boolean requirePve,
            boolean grantBuild, boolean grantPve, boolean allowed) {
        Fixture f = new Fixture(true);
        f.handler.instance.config_claims_preventTheft = true;
        f.handler.instance.config_claims_vehiclesRequireBuildTrust = requireBuild;
        f.handler.instance.config_claims_allowPvETrust = requirePve;
        if (grantBuild) f.grant(ClaimPermission.Build);
        if (grantPve) f.grant(ClaimPermission.PVE);
        Arrow arrow = mock(Arrow.class);
        when(arrow.getShooter()).thenReturn(f.owner);
        when(arrow.getType()).thenReturn(EntityType.ARROW);

        for (Entity attacker : new Entity[]{f.owner, arrow, f.wolf}) {
            EntityDamageByEntityEvent event = damage(attacker, f.horse);
            f.handler.onEntityDamage(event);
            verify(event, allowed ? never() : times(1)).setCancelled(true);
        }
        EntityTargetLivingEntityEvent target = new EntityTargetLivingEntityEvent(
                f.wolf, f.horse, EntityTargetEvent.TargetReason.OWNER_ATTACKED_TARGET);
        f.handler.onEntityTargetLivingEntity(target);
        assertEquals(!allowed, target.isCancelled());

        EntityCombustByEntityEvent fire = mock(EntityCombustByEntityEvent.class);
        when(fire.getCombuster()).thenReturn(arrow);
        when(fire.getEntity()).thenReturn(f.horse);
        f.handler.onEntityCombustByEntity(fire);
        verify(fire, allowed ? never() : times(1)).setCancelled(true);

        EntityKnockbackByEntityEvent knockback = mock(EntityKnockbackByEntityEvent.class);
        when(knockback.getEntity()).thenReturn(f.horse);
        when(knockback.getSourceEntity()).thenReturn(arrow);
        new SpigotKnockbackProtectionHandler(f.handler.instance.dataStore, f.handler.instance)
                .onEntityKnockbackByEntity(knockback);
        verify(knockback, allowed ? never() : times(1)).setCancelled(true);
    }

    @Test
    void offlinePetOwnerStillNeedsBuildTrustForMounts() {
        Fixture f = new Fixture(true);
        f.handler.instance.config_claims_vehiclesRequireBuildTrust = true;
        when(server.getPlayer(OWNER_ID)).thenReturn(null);
        when(f.claim.checkPermission(eq(OWNER_ID), eq(ClaimPermission.Build), isNull()))
                .thenReturn(() -> "no build trust");
        EntityDamageByEntityEvent event = damage(f.wolf, f.horse);
        f.handler.onEntityDamage(event);
        verify(event).setCancelled(true);
    }

    @Test
    void mountProtectionRespectsHorseOptOutAndWilderness() {
        Fixture f = new Fixture(true);
        f.handler.instance.config_claims_vehiclesRequireBuildTrust = true;
        f.handler.instance.config_claims_protectHorses = false;
        EntityDamageByEntityEvent disabled = damage(f.owner, f.horse);
        f.handler.onEntityDamage(disabled);
        verify(disabled, never()).setCancelled(true);

        f.handler.instance.config_claims_protectHorses = true;
        Location wilderness = new Location(f.horse.getWorld(), 100, 64, 100);
        when(f.horse.getLocation()).thenReturn(wilderness);
        EntityDamageByEntityEvent outside = damage(f.owner, f.horse);
        f.handler.onEntityDamage(outside);
        verify(outside, never()).setCancelled(true);
    }

    @Test
    void sulfurCubeExplosionChecksTheAnimalRatherThanTheCubeLocation() {
        Fixture fixture = new Fixture(false);
        Entity cube = mock(Entity.class);
        EntityType type = mock(EntityType.class); // The test API predates 26.2.
        when(type.name()).thenReturn("SULFUR_CUBE");
        when(cube.getType()).thenReturn(type);
        EntityDamageByEntityEvent event = damage(cube, fixture.cow);
        when(event.getCause()).thenReturn(EntityDamageEvent.DamageCause.ENTITY_EXPLOSION);
        fixture.handler.onEntityDamage(event);
        verify(event).setCancelled(true);

        Location wilderness = new Location(fixture.cow.getWorld(), 100, 64, 100);
        when(fixture.cow.getLocation()).thenReturn(wilderness);
        EntityDamageByEntityEvent outside = damage(cube, fixture.cow);
        when(outside.getCause()).thenReturn(EntityDamageEvent.DamageCause.ENTITY_EXPLOSION);
        fixture.handler.onEntityDamage(outside);
        verify(outside, never()).setCancelled(true);
    }

    @Test
    void anUntrustedOwnersWolfCannotTargetAClaimedCow() {
        Fixture fixture = new Fixture(false);
        EntityTargetLivingEntityEvent event = new EntityTargetLivingEntityEvent(
                fixture.wolf, fixture.cow, EntityTargetEvent.TargetReason.OWNER_ATTACKED_TARGET);

        fixture.handler.onEntityTargetLivingEntity(event);

        assertTrue(event.isCancelled());
    }

    @Test
    void anUntrustedOwnersWolfCannotHurtAClaimedCow() {
        Fixture fixture = new Fixture(false);
        EntityDamageByEntityEvent event = damage(fixture.wolf, fixture.cow);

        fixture.handler.onEntityDamage(event);

        verify(event).setCancelled(true);
        verify(fixture.wolf).setTarget(null);
    }

    @Test
    void aTrustedOwnersWolfMayHuntInTheClaim() {
        Fixture fixture = new Fixture(true);
        EntityTargetLivingEntityEvent target = new EntityTargetLivingEntityEvent(
                fixture.wolf, fixture.cow, EntityTargetEvent.TargetReason.OWNER_ATTACKED_TARGET);
        EntityDamageByEntityEvent damage = damage(fixture.wolf, fixture.cow);

        fixture.handler.onEntityTargetLivingEntity(target);
        fixture.handler.onEntityDamage(damage);

        assertFalse(target.isCancelled());
        verify(damage, never()).setCancelled(true);
    }

    @Test
    void aPolarBearGuardingCubsCannotTurnOnAnUntrustedPlayer() {
        Fixture fixture = new Fixture(false);
        EntityTargetLivingEntityEvent event = new EntityTargetLivingEntityEvent(
                fixture.bear, fixture.owner, EntityTargetEvent.TargetReason.CLOSEST_PLAYER);

        fixture.handler.onEntityTargetLivingEntity(event);

        assertTrue(event.isCancelled());
    }

    @Test
    void aPolarBearCannotMaulAnUntrustedPlayer() {
        Fixture fixture = new Fixture(false);
        EntityDamageByEntityEvent event = damage(fixture.bear, fixture.owner);

        fixture.handler.onEntityDamage(event);

        verify(event).setCancelled(true);
        verify(fixture.bear).setTarget(null);
    }

    @Test
    void aPolarBearStillDefendsItselfAgainstTrustedPlayers() {
        Fixture fixture = new Fixture(true);
        EntityTargetLivingEntityEvent cubs = new EntityTargetLivingEntityEvent(
                fixture.bear, fixture.owner, EntityTargetEvent.TargetReason.CLOSEST_PLAYER);

        fixture.handler.onEntityTargetLivingEntity(cubs);

        assertFalse(cubs.isCancelled());
    }

    @Test
    void aPolarBearMayRetaliate() {
        Fixture fixture = new Fixture(false);
        EntityTargetLivingEntityEvent retaliation = new EntityTargetLivingEntityEvent(
                fixture.bear, fixture.owner, EntityTargetEvent.TargetReason.TARGET_ATTACKED_ENTITY);

        fixture.handler.onEntityTargetLivingEntity(retaliation);

        assertFalse(retaliation.isCancelled());
    }

    private static EntityDamageByEntityEvent damage(org.bukkit.entity.Entity damager, org.bukkit.entity.Entity damaged) {
        EntityDamageByEntityEvent event = mock(EntityDamageByEntityEvent.class);
        when(event.getEntity()).thenReturn(damaged);
        when(event.getDamager()).thenReturn(damager);
        when(event.getCause()).thenReturn(EntityDamageEvent.DamageCause.ENTITY_ATTACK);
        return event;
    }

    /** A cow and a polar bear stand in a claim; the wolf belongs to the online player. */
    private static final class Fixture {
        private final Player owner = mock(Player.class);
        private final Wolf wolf = mock(Wolf.class);
        private final Cow cow = mock(Cow.class);
        private final Horse horse = mock(Horse.class);
        private final PolarBear bear = mock(PolarBear.class);
        private final Claim claim = mock(Claim.class);
        private final EntityDamageHandler handler;

        private Fixture(boolean ownerTrusted) {
            GriefPrevention plugin = mock(GriefPrevention.class);
            plugin.config_claims_protectCreatures = true;
            plugin.config_claims_protectHorses = true;
            plugin.config_claims_protectDonkeys = true;
            plugin.config_claims_protectLlamas = true;
            GriefPrevention.instance = plugin;

            World world = mock(World.class);
            when(plugin.claimsEnabledForWorld(world)).thenReturn(true);
            Location claimed = new Location(world, 5, 64, 5);

            when(this.owner.getUniqueId()).thenReturn(OWNER_ID);
            when(this.owner.getType()).thenReturn(EntityType.PLAYER);
            when(this.owner.getWorld()).thenReturn(world);
            when(this.owner.getLocation()).thenReturn(claimed);
            when(server.getPlayer(OWNER_ID)).thenReturn(this.owner);

            when(this.wolf.isTamed()).thenReturn(true);
            when(this.wolf.getOwner()).thenReturn(this.owner);
            when(this.wolf.getType()).thenReturn(EntityType.WOLF);
            when(this.wolf.getWorld()).thenReturn(world);
            when(this.wolf.getLocation()).thenReturn(claimed);

            when(this.cow.getType()).thenReturn(EntityType.COW);
            when(this.cow.getWorld()).thenReturn(world);
            when(this.cow.getLocation()).thenReturn(claimed);

            when(this.horse.getType()).thenReturn(EntityType.HORSE);
            when(this.horse.getWorld()).thenReturn(world);
            when(this.horse.getLocation()).thenReturn(claimed);

            when(this.bear.getType()).thenReturn(EntityType.POLAR_BEAR);
            when(this.bear.getWorld()).thenReturn(world);
            when(this.bear.getLocation()).thenReturn(claimed);

            when(claim.getOwnerName()).thenReturn("someone");
            when(claim.checkPermission(any(Player.class), any(ClaimPermission.class), any()))
                    .thenReturn(() -> "no trust here");
            when(claim.checkPermission(any(Player.class), any(ClaimPermission.class), any(), any()))
                    .thenReturn(() -> "no trust here");
            if (ownerTrusted) {
                grant(ClaimPermission.Container);
            }

            DataStore dataStore = mock(DataStore.class);
            when(dataStore.getPlayerData(OWNER_ID)).thenReturn(new PlayerData());
            when(dataStore.getClaimAt(eq(claimed), eq(false), any())).thenReturn(claim);

            plugin.dataStore = dataStore;
            this.handler = new EntityDamageHandler(dataStore, plugin);
        }

        private void grant(ClaimPermission permission) {
            when(claim.checkPermission(eq(owner), eq(permission), any())).thenReturn(null);
            when(claim.checkPermission(eq(owner), eq(permission), any(), any())).thenReturn(null);
        }
    }
}
