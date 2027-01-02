package com.griefprevention.fabric;

import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.claims.ClaimSnapshot;
import com.griefprevention.claims.ClaimTrustLevel;
import com.griefprevention.compat.Compat;
import com.griefprevention.fabric.mixin.CompoundContainerAccessor;
import com.griefprevention.fabric.mixin.EntityAccessor;
import com.griefprevention.fabric.mixin.ItemEntityAccessor;
import com.griefprevention.messages.MessageKey;
import com.griefprevention.persistence.ClaimDocument;
import com.griefprevention.protection.BlockPoint;
import com.griefprevention.protection.BlockUseKind;
import com.griefprevention.protection.BoundaryViolationAlerts;
import com.griefprevention.protection.ClaimLookup;
import com.griefprevention.protection.CombatBarrier;
import com.griefprevention.protection.EnderPearlSettings;
import com.griefprevention.protection.FirePolicy;
import com.griefprevention.protection.FluidFlowPolicy;
import com.griefprevention.protection.PistonMode;
import com.griefprevention.protection.PistonMovementPolicy;
import com.griefprevention.protection.PvpProtectionPolicy;
import com.griefprevention.protection.WorldProtectionSettings;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.vehicle.VehicleEntity;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.LecternBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.HitResult;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * What the world-protection mixins ask: may this fluid flow, this piston move, this fire spread,
 * this entity be hurt. Each answer comes from a platform-neutral policy in gp3d-core; this class only
 * translates Minecraft positions and entities into claims.
 *
 * <p>Until the mod initializer installs it, every question is answered with vanilla behavior: these
 * hooks guard ticking worlds, which only exist after initialization.
 */
@ApiStatus.Internal
public final class FabricWorldProtection
{
    private static final Identifier SULFUR_CUBE = Identifier.withDefaultNamespace("sulfur_cube");
    private static final Identifier CUSHION = Identifier.withDefaultNamespace("cushion");

    private static volatile @Nullable FabricWorldProtection active;

    private final @NotNull FabricClaimRepository claims;
    private final @NotNull FabricSettings settings;
    private final @NotNull FabricDenialFeedback feedback;
    private final @NotNull FabricClaimAlerts alerts;
    private final @NotNull FabricWeavingProtection weaving;

    private FabricWorldProtection(
            @NotNull FabricClaimRepository claims,
            @NotNull FabricSettings settings,
            @NotNull FabricDenialFeedback feedback,
            @NotNull FabricClaimAlerts alerts)
    {
        this.claims = claims;
        this.settings = settings;
        this.feedback = feedback;
        this.alerts = alerts;
        this.weaving = new FabricWeavingProtection(claims, settings.world());
    }

    static void install(
            @NotNull FabricClaimRepository claims,
            @NotNull FabricSettings settings,
            @NotNull FabricDenialFeedback feedback,
            @NotNull FabricClaimAlerts alerts)
    {
        active = new FabricWorldProtection(claims, settings, feedback, alerts);
        ModPlatform.current().onPlayerJoin((player, server) -> markFreshSpawn(player));
    }

    public static boolean mayBreakBrittleIce(@NotNull Level level, @NotNull BlockPos pos, @Nullable Entity entity)
    {
        FabricWorldProtection protection = active;
        if (protection == null || !(level instanceof ServerLevel)) return true;
        ServerLevel serverLevel = (ServerLevel) level;
        if (!protection.settings.protectBrittleIce()) return true;
        ClaimSnapshot claim = protection.claims.findClaimAt(serverLevel, pos);
        if (claim == null) return true;
        if (entity instanceof ServerPlayer)
        {
            ServerPlayer player = (ServerPlayer) entity;
            if (protection.claims.isIgnoringClaims(player.getUUID())) return true;
            if (protection.claims.allows(claim, player, ClaimTrustLevel.ACCESS)) return true;
            protection.feedback.denied(player, claim, ClaimTrustLevel.ACCESS);
            return false;
        }
        // Non-player/mob movement or unknown actor: preserve claim by default when protected.
        return false;
    }

    // ---------------------------------------------------------------------------------------------
    // Brittle ice (26.4+): treat stepping/breaking as protected claim access.
    // ---------------------------------------------------------------------------------------------

    // (handled by mayBreakBrittleIce)

    // ---------------------------------------------------------------------------------------------
    // Fluids
    // ---------------------------------------------------------------------------------------------

    /**
     * @param direction the way the fluid flows into {@code to}
     * @param fluid the fluid that would flow there
     */
    public static boolean mayFlow(
            @NotNull LevelAccessor level,
            @NotNull BlockPos to,
            @NotNull Direction direction,
            @NotNull FluidState fluid)
    {
        FabricWorldProtection protection = active;
        // A downward flow can cross another owner's ceiling. Only the destination
        // lookup below can establish that it falls into unclaimed space.
        if (protection == null || !(level instanceof ServerLevel))
        {
            return true;
        }
        ServerLevel serverLevel = (ServerLevel) level;
        if (!protection.applies(serverLevel))
        {
            return true;
        }

        ClaimSnapshot toClaim = protection.claims.findClaimAt(serverLevel, to);
        if (toClaim == null)
        {
            return true;
        }
        ClaimSnapshot fromClaim = protection.claims.findClaimAt(serverLevel, to.relative(direction.getOpposite()));
        boolean allowed = FluidFlowPolicy.mayFlow(
                fromClaim,
                toClaim,
                protection.claims.isRestrictedSubdivision(toClaim),
                protection.claims::claimById);
        // As on Paper, the owner hears about fluids flowing in from the wilderness.
        if (!allowed && fromClaim == null)
        {
            protection.alerts.record(serverLevel, toClaim, to, BoundaryViolationAlerts.Kind.LIQUID,
                    BoundaryViolationAlerts.Direction.EXTERNAL,
                    BoundaryViolationAlerts.liquidRadius(fluid.is(FluidTags.LAVA), serverLevel.dimension() == Level.NETHER));
        }
        return allowed;
    }

    // ---------------------------------------------------------------------------------------------
    // Pistons
    // ---------------------------------------------------------------------------------------------

    /**
     * @param facing the way the piston faces
     * @param pushDirection the way the resolved blocks move, the opposite of {@code facing} when pulling
     */
    public static boolean mayMovePiston(
            @NotNull Level level,
            @NotNull BlockPos pistonPos,
            @NotNull Direction facing,
            boolean extending,
            @NotNull Direction pushDirection,
            @NotNull List<BlockPos> toPush,
            @NotNull List<BlockPos> toDestroy)
    {
        FabricWorldProtection protection = active;
        if (protection == null || !(level instanceof ServerLevel) || !protection.applies((ServerLevel) level))
        {
            return true;
        }
        ServerLevel serverLevel = (ServerLevel) level;
        PistonMode mode = protection.settings.world().pistonMode();
        if (mode == PistonMode.IGNORED)
        {
            return true;
        }

        List<BlockPoint> affected = new ArrayList<>(toPush.size() * 2 + toDestroy.size());
        for (BlockPos pos : toPush)
        {
            affected.add(point(pos));
            affected.add(point(pos.relative(pushDirection)));
        }
        for (BlockPos pos : toDestroy)
        {
            affected.add(point(pos));
        }
        BlockPoint invaded = affected.isEmpty() && extending ? point(pistonPos.relative(facing)) : null;
        PistonMovementPolicy.Decision decision = PistonMovementPolicy.decide(
                mode,
                protection.claims.worldKey(serverLevel),
                protection.claims.findClaimAt(serverLevel, pistonPos),
                affected,
                invaded,
                protection.lookup(serverLevel));
        ClaimSnapshot violated = decision.violatedClaim();
        if (violated != null && decision.violation() != null)
        {
            // Where Paper points the owner: the piston for a push into their claim, the block in front
            // of it otherwise.
            boolean leaving = decision.violation() == PistonMovementPolicy.Violation.LEFT_CLAIM;
            BlockPos at = decision.violation() == PistonMovementPolicy.Violation.ENTERED_CLAIM
                    ? pistonPos
                    : pistonPos.relative(facing);
            protection.alerts.record(serverLevel, violated, at, BoundaryViolationAlerts.Kind.PISTON,
                    leaving ? BoundaryViolationAlerts.Direction.INTERNAL : BoundaryViolationAlerts.Direction.EXTERNAL,
                    BoundaryViolationAlerts.PISTON_RADIUS);
        }
        return decision.allowed();
    }

    /** Whether pistons only work inside claims in this world, which Paper warns piston placers about. */
    static boolean pistonsNeedClaims(@NotNull ServerLevel level)
    {
        FabricWorldProtection protection = active;
        return protection != null
                && protection.applies(level)
                && protection.settings.world().pistonMode() == PistonMode.CLAIMS_ONLY;
    }

    // ---------------------------------------------------------------------------------------------
    // Fire
    // ---------------------------------------------------------------------------------------------

    /** What a fire block may do to a neighboring block. */
    public enum FireVerdict
    {
        ALLOW,
        DENY,
        /** Deny, and put the fire out so it does not burn on forever beside what it cannot burn. */
        DENY_AND_EXTINGUISH
    }

    /** @param burning the block the fire at {@code fire} would burn away */
    public static @NotNull FireVerdict mayBurn(@NotNull Level level, @NotNull BlockPos burning, @NotNull BlockPos fire)
    {
        FabricWorldProtection protection = active;
        if (protection == null || !(level instanceof ServerLevel) || !protection.applies((ServerLevel) level))
        {
            return FireVerdict.ALLOW;
        }
        ServerLevel serverLevel = (ServerLevel) level;
        boolean allowed = FirePolicy.mayBurn(
                protection.settings.world(),
                protection.claims.findClaimAt(serverLevel, burning),
                protection.claims.findClaimAt(serverLevel, fire),
                protection.claims::claimById);
        return allowed ? FireVerdict.ALLOW : FireVerdict.DENY_AND_EXTINGUISH;
    }

    /** @param target the block the fire at {@code fire} would ignite */
    public static @NotNull FireVerdict maySpreadFire(
            @NotNull ServerLevel level,
            @NotNull BlockPos fire,
            @NotNull BlockPos target)
    {
        FabricWorldProtection protection = active;
        if (protection == null || !protection.applies(level))
        {
            return FireVerdict.ALLOW;
        }
        WorldProtectionSettings settings = protection.settings.world();
        if (!settings.fireSpreads())
        {
            return FireVerdict.DENY_AND_EXTINGUISH;
        }
        boolean allowed = FirePolicy.maySpread(
                settings,
                protection.claims.findClaimAt(level, fire),
                protection.claims.findClaimAt(level, target),
                protection.claims::claimById);
        return allowed ? FireVerdict.ALLOW : FireVerdict.DENY_AND_EXTINGUISH;
    }

    /** Lava only ever ignites what is near it; Paper stops that wherever fire may not spread. */
    public static boolean mayLavaIgnite(@NotNull ServerLevel level)
    {
        FabricWorldProtection protection = active;
        return protection == null || !protection.applies(level) || protection.settings.world().fireSpreads();
    }

    /** Puts out a fire that is not burning on a block that keeps fire alight forever. */
    public static void extinguish(@NotNull ServerLevel level, @NotNull BlockPos fire)
    {
        BlockState state = level.getBlockState(fire);
        if (!(state.getBlock() instanceof BaseFireBlock))
        {
            return;
        }
        BlockState below = level.getBlockState(fire.below());
        if (below.is(BlockTags.INFINIBURN_OVERWORLD)
                || below.is(BlockTags.INFINIBURN_NETHER)
                || below.is(BlockTags.INFINIBURN_END))
        {
            return;
        }
        level.removeBlock(fire, false);
    }

    // ---------------------------------------------------------------------------------------------
    // Dispensers, farmland, endermen
    // ---------------------------------------------------------------------------------------------

    /** Dispensers and droppers may only act within their own claim, or wilderness to wilderness. */
    public static boolean mayDispense(@NotNull ServerLevel level, @NotNull BlockState state, @NotNull BlockPos pos)
    {
        FabricWorldProtection protection = active;
        if (protection == null || !protection.applies(level) || !state.hasProperty(DispenserBlock.FACING))
        {
            return true;
        }
        ClaimSnapshot from = protection.claims.findClaimAt(level, pos);
        ClaimSnapshot to = protection.claims.findClaimAt(level, pos.relative(state.getValue(DispenserBlock.FACING)));
        if (from == null || to == null)
        {
            return from == to;
        }
        return from.id() != null && from.id().equals(to.id());
    }

    /**
     * Crops may only be trampled by a player with build trust. Creatures never trample them where
     * claims apply, and elsewhere only with {@code CreaturesTrampleCrops}, as on Paper.
     */
    public static boolean mayTrample(@Nullable Entity entity, @NotNull Level level, @NotNull BlockPos pos)
    {
        FabricWorldProtection protection = active;
        if (protection == null || entity == null || !(level instanceof ServerLevel))
        {
            return true;
        }
        ServerLevel serverLevel = (ServerLevel) level;
        boolean applies = protection.applies(serverLevel);
        if (entity instanceof Player)
        {
            Player player = (Player) entity;
            if (!applies)
            {
                return true;
            }
            ClaimSnapshot claim = protection.claims.findClaimAt(serverLevel, pos);
            return claim == null || protection.claims.allows(claim, player, ClaimTrustLevel.BUILD);
        }
        if (applies || !protection.settings.world().creaturesTrampleCrops())
        {
            return false;
        }
        return !(entity.getFirstPassenger() instanceof Player);
    }

    /** {@code EndermenMoveBlocks}, which Paper applies in every world. */
    public static boolean mayEndermenMoveBlocks()
    {
        FabricWorldProtection protection = active;
        return protection == null || protection.settings.world().endermenMoveBlocks();
    }

    public static boolean maySilverfishBreakBlocks()
    {
        FabricWorldProtection protection = active;
        return protection == null || protection.settings.world().silverfishBreakBlocks();
    }

    public static boolean mayRabbitsEatCrops()
    {
        FabricWorldProtection protection = active;
        return protection == null || protection.settings.world().rabbitsEatCrops();
    }

    public static boolean mayRavagersBreakBlocks()
    {
        FabricWorldProtection protection = active;
        return protection == null || protection.settings.world().ravagersBreakBlocks();
    }

    /** Wither block breaking follows the claim explosion flags and global block-explosion setting. */
    public static boolean mayWitherGrief(@NotNull Level level, @NotNull BlockPos pos)
    {
        FabricWorldProtection protection = active;
        if (protection == null || !(level instanceof ServerLevel) || !protection.applies((ServerLevel) level))
        {
            return true;
        }
        ServerLevel serverLevel = (ServerLevel) level;
        return FabricExplosionProtection.mayWitherBreak(serverLevel, pos);
    }

    /** Silverfish entering blocks, rabbit crop eating, ravager path-breaking in claims. */
    public static boolean mayMobChangeClaimedBlock(@NotNull Level level, @NotNull BlockPos pos)
    {
        FabricWorldProtection protection = active;
        if (protection == null || !(level instanceof ServerLevel) || !protection.applies((ServerLevel) level))
        {
            return true;
        }
        ServerLevel serverLevel = (ServerLevel) level;
        return protection.claims.findClaimAt(serverLevel, pos) == null;
    }

    /**
     * LimitTreeGrowth/structure growth: every changed block that lands in a different owner's claim
     * (or in a claim when source is wilderness) is denied. The placement hook skips those blocks.
     */
    public static boolean mayGrowIntoClaims(@NotNull ServerLevel level, @NotNull BlockPos source, @NotNull java.util.List<BlockPos> changed)
    {
        FabricWorldProtection protection = active;
        if (protection == null || !protection.settings.world().limitTreeGrowth() || !protection.applies(level))
        {
            return true;
        }
        ClaimSnapshot sourceClaim = protection.claims.findClaimAt(level, source);

        for (BlockPos pos : changed)
        {
            ClaimSnapshot claim = protection.claims.findClaimAt(level, pos);
            if (claim == null) continue;
            if (sourceClaim == null || !protection.sameOwnerTree(sourceClaim, claim))
            {
                return false;
            }
        }
        return true;
    }

    /** Nether portal frame placement over claims requires build trust in every affected claim. */
    public static boolean mayCreatePortal(@NotNull ServerLevel level, @NotNull java.util.List<BlockPos> blocks, @Nullable Entity creator)
    {
        FabricWorldProtection protection = active;
        if (protection == null || !protection.applies(level)) return true;
        for (BlockPos pos : blocks)
        {
            ClaimSnapshot claim = protection.claims.findClaimAt(level, pos);
            if (claim == null) continue;
            if (creator instanceof ServerPlayer)
            {
                ServerPlayer player = (ServerPlayer) creator;
                if (!protection.claims.allows(claim, player, ClaimTrustLevel.BUILD))
                {
                    protection.feedback.denied(player, claim, ClaimTrustLevel.BUILD);
                    return false;
                }
            }
            else
            {
                return false;
            }
        }
        return true;
    }

    // ---------------------------------------------------------------------------------------------
    // Entity damage
    // ---------------------------------------------------------------------------------------------

    /**
     * Paper's entity protection: monsters are never protected; players follow the PvP safe-zone
     * rules; frames, stands, crystals, paintings and villagers in a claim need build trust;
     * vehicles and mounts can require build trust independently of other creatures.
     */
    public static boolean mayDamage(@NotNull Entity target, @NotNull Level targetLevel, @NotNull DamageSource source)
    {
        Player attacker = source.getEntity() instanceof Player ? (Player) source.getEntity() : null;
        return mayDamage(target, targetLevel, attacker, source.getDirectEntity(), source);
    }

    /** The same rules for a player's melee attack, checked before the attack runs. */
    public static boolean mayAttack(@NotNull Entity target, @NotNull Level targetLevel, @NotNull Player attacker)
    {
        return mayDamage(target, targetLevel, attacker, attacker, null);
    }

    /**
     * @param targetLevel the target's level, passed in: {@code Entity.level()} moved to an interface
     *                    in 1.21.9, so no one call reaches it on every release this adapter serves
     */
    private static boolean mayDamage(
            @NotNull Entity target,
            @NotNull Level targetLevel,
            @Nullable Player attacker,
            @Nullable Entity direct,
            @Nullable DamageSource damageSource)
    {
        FabricWorldProtection protection = active;
        if (protection == null || !(targetLevel instanceof ServerLevel) || target instanceof Enemy)
        {
            return true;
        }
        ServerLevel level = (ServerLevel) targetLevel;

        if (target instanceof Player)
        {
            Player defender = (Player) target;
            return attacker == null || attacker == defender || protection.mayFight(level, attacker, defender);
        }
        if (!protection.applies(level))
        {
            return true;
        }

        if (target instanceof Villager)
        {
            // Zombies and raiders may still attack villagers, so admins can build villages players defend.
            if (attacker == null || !protection.settings.world().protectCreatures())
            {
                return true;
            }
            return protection.requireTrust(level, target, attacker, ClaimTrustLevel.BUILD, false);
        }
        if (target instanceof VehicleEntity)
        {
            if (attacker != null)
            {
                ClaimTrustLevel requiredTrust = protection.settings.vehiclesRequireBuildTrust()
                        ? ClaimTrustLevel.BUILD
                        : ClaimTrustLevel.CONTAINER;
                return protection.requireTrust(level, target, attacker, requiredTrust, true);
            }
            // Environmental damage such as lava cauldrons should still destroy vehicles.
            if (damageSource != null && direct == null && damageSource.getEntity() == null
                    && !FabricDamageKinds.isExplosion(damageSource) && !FabricDamageKinds.isProjectile(damageSource))
            {
                return true;
            }
            return protection.claims.findClaimAt(level, target.blockPosition()) == null;
        }
        if (isBuildProtected(target))
        {
            if (attacker != null)
            {
                return protection.requireTrust(level, target, attacker, ClaimTrustLevel.BUILD, false);
            }
            ClaimSnapshot claim = protection.claims.findClaimAt(level, target.blockPosition());
            if (claim == null)
            {
                return true;
            }
            // Paper: a dispenser inside the claim may shoot its own claim's armor stand apart;
            // a dispenser outside it (or any other non-player source) may not.
            if (target instanceof ArmorStand && direct instanceof Projectile
                    && protection.dispenserInSameClaim(level, claim, direct))
            {
                return true;
            }
            return false;
        }
        if (target instanceof Mob && protection.settings.world().protectCreatures())
        {
            if (attacker != null)
            {
                if (protection.requiresMountBuildTrust(target))
                    return protection.requireTrust(level, target, attacker, ClaimTrustLevel.BUILD, true);
                if (target instanceof TamableAnimal && ((TamableAnimal) target).isOwnedBy(attacker))
                {
                    return true;
                }
                return protection.requireTrust(level, target, attacker, ClaimTrustLevel.CONTAINER, true);
            }
            // Mobs fighting mobs is left alone; arrows from skeletons and dispensers are not.
            if (direct instanceof Projectile)
            {
                return protection.claims.findClaimAt(level, target.blockPosition()) == null;
            }
            // Protect tamed pets in claims from environmental/easy damage sources.
            if (target instanceof TamableAnimal && ((TamableAnimal) target).isTame()
                    && protection.claims.findClaimAt(level, target.blockPosition()) != null
                    && damageSource != null && protection.isEasyPetDamage(damageSource))
            {
                return false;
            }
        }
        return true;
    }

    private boolean requiresMountBuildTrust(Entity target)
    {
        if (!this.settings.vehiclesRequireBuildTrust() || !(target instanceof Animal)) return false;
        // Registry names are stable across the horse and mount class moves in 26.x.
        switch (FabricRegistries.typeId(target).getPath())
        {
            case "horse": case "skeleton_horse": case "zombie_horse":
            case "donkey": case "mule": case "llama": case "trader_llama":
            case "camel": case "camel_husk": case "pig": case "strider":
            case "happy_ghast": case "nautilus": case "zombie_nautilus":
                return true;
            default:
                return false;
        }
    }

    /**
     * Explosions never hurt what a claim protects: its creatures, frames, stands and vehicles.
     * Players and monsters take explosion damage as usual.
     */
    public static boolean mayExplosionDamage(@NotNull ServerLevel level, @NotNull Entity target)
    {
        FabricWorldProtection protection = active;
        if (protection == null || target instanceof Player || target instanceof Enemy || !protection.applies(level))
        {
            return true;
        }
        boolean protectedKind = isBuildProtected(target) || target instanceof VehicleEntity || target instanceof Villager
                || (target instanceof Mob && protection.settings.world().protectCreatures());
        return !protectedKind || protection.claims.findClaimAt(level, target.blockPosition()) == null;
    }

    private boolean mayFight(@NotNull ServerLevel level, @NotNull Player attacker, @NotNull Player defender)
    {
        // Leave combat to vanilla where PvP is off anyway, and where claims do not apply.
        if (!FabricVersionCompat.isPvpAllowed(level) || !applies(level))
        {
            return true;
        }
        if (freshImmune(attacker) || freshImmune(defender)) {
            rateLimitedError(attacker, MessageKey.CANT_FIGHT_WHILE_IMMUNE);
            return false;
        }
        if (isSafeZone(this.claims.findClaimAt(level, attacker.blockPosition())))
        {
            rateLimitedError(attacker, MessageKey.CANT_FIGHT_WHILE_IMMUNE);
            return false;
        }
        if (isSafeZone(this.claims.findClaimAt(level, defender.blockPosition())))
        {
            rateLimitedError(attacker, MessageKey.PLAYER_IN_PVP_SAFE_ZONE);
            return false;
        }
        return true;
    }

    private static final java.util.Set<Player> FRESH = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
    public static void markFreshSpawn(ServerPlayer player) {
        FabricWorldProtection protection = active;
        if (protection != null && protection.settings.protectFreshSpawns() && !player.getAbilities().instabuild
                && !protection.claims.hasPermission(player, "griefprevention.nopvpimmunity", false)
                && player.getInventory().isEmpty()) FRESH.add(player);
    }
    public static boolean freshImmune(Player player) {
        FabricWorldProtection protection = active;
        if (protection == null || !protection.settings.protectFreshSpawns() || !player.getInventory().isEmpty()
                || player.getAbilities().instabuild || player instanceof ServerPlayer && protection.claims.hasPermission((ServerPlayer) player, "griefprevention.nopvpimmunity", false)) {
            FRESH.remove(player);
            return false;
        }
        return FRESH.contains(player);
    }
    private static final java.util.Map<Entity, String> SPAWN_REASONS = new java.util.WeakHashMap<>();
    public static void rememberSpawnReason(Mob mob, String reason) { SPAWN_REASONS.put(mob, reason); }
    public static boolean maySpawn(ServerLevel level, Entity entity) {
        FabricWorldProtection protection = active;
        if (protection == null || !protection.applies(level)) return true;
        if (protection.settings.world().creativeRulesApply(protection.claims.worldKey(level))) {
            if (entity instanceof net.minecraft.world.entity.item.ItemEntity || entity instanceof net.minecraft.world.entity.ExperienceOrb) return false;
            if (entity instanceof Mob || entity instanceof ArmorStand) {
                ClaimSnapshot claim = protection.claims.findClaimAt(level, entity.blockPosition());
                if (claim == null) return false;
                String reason = SPAWN_REASONS.remove(entity);
                String type = FabricRegistries.typeId(entity).getPath();
                if (!(entity instanceof ArmorStand) && !type.equals("iron_golem") && !type.equals("snow_golem")
                        && !"SPAWN_ITEM_USE".equals(reason) && !"DISPENSER".equals(reason)) return false;
                while (claim.parentId() != null) {
                    ClaimSnapshot parent = protection.claims.claimById(claim.parentId());
                    if (parent == null) break;
                    claim = parent;
                }
                if (claim.ownerId() != null && claim.bounds().area() <= 10000) {
                    ClaimBounds b = claim.bounds();
                    final ClaimSnapshot root = claim;
                    int count = level.getEntities(entity, new net.minecraft.world.phys.AABB(b.minX(), b.minY(), b.minZ(), b.maxX()+1.0, b.maxY()+1.0, b.maxZ()+1.0),
                            other -> !(other instanceof Player) && root.bounds().contains(other.blockPosition().getX(), other.blockPosition().getY(), other.blockPosition().getZ(), !root.threeDimensional())).size();
                    if (count >= b.area() / 50) return false;
                }
            }
        }
        FabricMutationContext.Context context = FabricMutationContext.current();
        if (context != null && context.death() && context.actor() instanceof ServerPlayer
                && entity instanceof net.minecraft.world.entity.item.ItemEntity
                && protection.settings.lockDeathDrops(FabricVersionCompat.isPvpAllowed(level))) ((net.minecraft.world.entity.item.ItemEntity) entity).setTarget(((ServerPlayer) context.actor()).getUUID());
        return true;
    }
    private ClaimSnapshot rootClaim(ClaimSnapshot claim) {
        while (claim.parentId() != null) {
            ClaimSnapshot parent = this.claims.claimById(claim.parentId());
            if (parent == null) break;
            claim = parent;
        }
        return claim;
    }

    private boolean sameOwnerTree(ClaimSnapshot first, ClaimSnapshot second) {
        ClaimSnapshot a = rootClaim(first);
        ClaimSnapshot b = rootClaim(second);
        return java.util.Objects.equals(a.id(), b.id())
                || a.ownerId() != null && a.ownerId().equals(b.ownerId());
    }

    static boolean combatSafe(ServerLevel level, BlockPos pos) {
        FabricWorldProtection protection = active;
        return protection != null && FabricVersionCompat.isPvpAllowed(level) && protection.applies(level)
                && protection.isSafeZone(protection.claims.findClaimAt(level, pos));
    }

    static void updateCombatBarrier(ServerLevel level, ClaimBounds area, CombatBarrier barrier, CombatBarrier.View view) {
        FabricWorldProtection protection = active;
        if (protection == null || !FabricVersionCompat.isPvpAllowed(level) || !protection.applies(level)) {
            barrier.clear(view);
            return;
        }
        FabricClaimRepository claims = protection.claims;
        String world = claims.worldKey(level);
        barrier.update(area, claims.candidates(world, area),
                (x, y, z) -> protection.isSafeZone(claims.findClaimAt(world, x, y, z, false, false).orElse(null)), view);
    }

    private boolean isSafeZone(@Nullable ClaimSnapshot claim)
    {
        if (claim == null || claim.id() == null)
        {
            return false;
        }
        ClaimDocument document = this.claims.documentFor(claim.id());
        boolean pvpEnabled = document == null || document.pvpEnabled();
        boolean pvpToggled = document != null && document.pvpToggled();
        return PvpProtectionPolicy.isSafeZone(
                this.settings.world(), claim, pvpEnabled, pvpToggled, this.claims::claimById);
    }

    private boolean isEasyPetDamage(@NotNull DamageSource source)
    {
        try
        {
            if (FabricDamageKinds.isEnvironmental(source))
            {
                return true;
            }
        }
        catch (Throwable ignored) {}
        String msg = "";
        try { msg = String.valueOf(source.getMsgId()); } catch (Throwable ignored) {}
        return "cactus".equals(msg) || "sweetBerryBush".equals(msg) || "inWall".equals(msg) || "cramming".equals(msg)
                || "lava".equals(msg) || "hotFloor".equals(msg) || "drown".equals(msg) || "fall".equals(msg);
    }

    private boolean requireTrust(
            @NotNull ServerLevel level,
            @NotNull Entity target,
            @NotNull Player attacker,
            @NotNull ClaimTrustLevel required,
            boolean creature)
    {
        ClaimSnapshot claim = this.claims.findClaimAt(level, target.blockPosition());
        if (claim == null || this.claims.allows(claim, attacker, required))
        {
            return true;
        }
        if (creature && attacker instanceof ServerPlayer)
        {
            ServerPlayer player = (ServerPlayer) attacker;
            // Paper names the owner of the creature rather than the missing trust level.
            this.feedback.sendRateLimitedError(player, MessageKey.NO_DAMAGE_CLAIMED_ENTITY,
                    this.feedback.ownerName(player, claim));
        }
        else
        {
            this.feedback.denied(attacker, claim, required);
        }
        return false;
    }

    /**
     * Whether the dispenser that fired {@code projectile} (remembered by
     * {@link #rememberDispensedProjectile}) stands in the same claim as the target, in this world.
     * Player-shot and skeleton-shot projectiles were never dispensed, so they have no origin here.
     */
    private boolean dispenserInSameClaim(
            @NotNull ServerLevel level, @NotNull ClaimSnapshot claim, @NotNull Entity projectile)
    {
        FabricPotionSources.Origin origin = FabricPotionSources.origin(projectile);
        if (origin == null || !this.claims.worldKey(level).equals(origin.world()))
        {
            return false;
        }
        BlockPoint at = origin.position();
        ClaimSnapshot source = this.claims.findClaimAt(level, new BlockPos(at.x(), at.y(), at.z()));
        return source != null && claim.id() != null && claim.id().equals(source.id());
    }

    private void rateLimitedError(@NotNull Player player, @NotNull MessageKey key)
    {
        if (player instanceof ServerPlayer)
        {
            ServerPlayer serverPlayer = (ServerPlayer) player;
            this.feedback.sendRateLimitedError(serverPlayer, key);
        }
    }

    /**
     * Sulfur cubes (26.2+) are creatures but not animals. They are recognized by id: the 1.21.11 and
     * 26.1 adapters are compiled before the class existed.
     */
    private static boolean isSulfurCube(@NotNull Entity entity)
    {
        return SULFUR_CUBE.equals(FabricRegistries.typeId(entity));
    }

    /**
     * Cushions (26.3+) are placed and broken like decorations, so breaking one needs build trust.
     * Recognized by id for the same reason as the sulfur cube: no adapter predates the class.
     */
    public static boolean isCushion(@NotNull Entity entity)
    {
        return CUSHION.equals(FabricRegistries.typeId(entity));
    }

    private static boolean isBuildProtected(@NotNull Entity target)
    {
        return target instanceof HangingEntity
                || target instanceof ArmorStand
                || target instanceof EndCrystal
                || isCushion(target);
    }

    // ---------------------------------------------------------------------------------------------
    // Ender pearls, chorus fruit, lightning, fishing rods and falling blocks
    // ---------------------------------------------------------------------------------------------

    /**
     * Paper's {@code EnderPearlsRequireAccessTrust}: a pearl may not carry its thrower into a claim
     * they have no access trust in. A refused pearl is given back with {@code RefundDeniedEnderPearls},
     * unless the thrower is in creative mode and never spent it.
     */
    public static boolean mayPearlLand(@NotNull Projectile pearl, @NotNull HitResult hit)
    {
        FabricWorldProtection protection = active;
        if (protection == null || !(pearl.getOwner() instanceof ServerPlayer))
        {
            return true;
        }
        ServerPlayer player = (ServerPlayer) pearl.getOwner();
        EnderPearlSettings pearls = protection.settings.enderPearls();
        if (!pearls.requireAccessTrust()
                || !(((EntityAccessor) pearl).griefPrevention$getLevel() instanceof ServerLevel)
                || !protection.applies(((ServerLevel) ((EntityAccessor) pearl).griefPrevention$getLevel())))
        {
            return true;
        }
        ServerLevel level = (ServerLevel) ((EntityAccessor) pearl).griefPrevention$getLevel();

        ClaimSnapshot claim = protection.claims.findClaimAt(level, BlockPos.containing(hit.getLocation()));
        if (claim == null || protection.claims.allows(claim, player, ClaimTrustLevel.ACCESS))
        {
            return true;
        }
        protection.feedback.denied(player, claim, ClaimTrustLevel.ACCESS);
        if (pearls.refundDenied() && !player.getAbilities().instabuild)
        {
            player.getInventory().add(new ItemStack(
                    FabricRegistries.item("ender_pearl")));
        }
        return false;
    }

    /**
     * Chorus fruit falls under the same rule: a jump that landed in a claim the eater has no access
     * trust in is undone, so vanilla tries another spot.
     *
     * @return false when the jump was undone
     */
    public static boolean mayChorusLand(@NotNull LivingEntity entity, double fromX, double fromY, double fromZ)
    {
        FabricWorldProtection protection = active;
        if (protection == null || !(entity instanceof ServerPlayer)
                || !protection.settings.enderPearls().requireAccessTrust())
        {
            return true;
        }
        ServerPlayer player = (ServerPlayer) entity;
        ServerLevel level = FabricVersionCompat.level(player);
        if (!protection.applies(level))
        {
            return true;
        }

        ClaimSnapshot claim = protection.claims.findClaimAt(level, player.blockPosition());
        if (claim == null || protection.claims.allows(claim, player, ClaimTrustLevel.ACCESS))
        {
            return true;
        }
        protection.feedback.denied(player, claim, ClaimTrustLevel.ACCESS);
        player.teleportTo(fromX, fromY, fromZ);
        return false;
    }

    /** Paper cancels the fire a lightning strike would start in a claim. */
    public static boolean mayLightningStartFire(@NotNull Level level, @NotNull Entity bolt)
    {
        FabricWorldProtection protection = active;
        if (protection == null || !(level instanceof ServerLevel) || !protection.applies((ServerLevel) level))
        {
            return true;
        }
        ServerLevel serverLevel = (ServerLevel) level;
        return protection.claims.findClaimAt(serverLevel, bolt.blockPosition()) == null;
    }

    /**
     * Paper's PlayerFishEvent rule: reeling a claimed animal, armor stand, sulfur cube or cushion in
     * takes container trust.
     */
    public static boolean mayReelIn(@Nullable Player angler, @NotNull Entity hooked)
    {
        FabricWorldProtection protection = active;
        if (protection == null || !(angler instanceof ServerPlayer)
                || !(hooked instanceof ArmorStand || hooked instanceof Animal || isSulfurCube(hooked)
                        || isCushion(hooked)))
        {
            return true;
        }
        ServerPlayer player = (ServerPlayer) angler;
        ServerLevel level = FabricVersionCompat.level(player);
        if (!protection.applies(level))
        {
            return true;
        }

        ClaimSnapshot claim = protection.claims.findClaimAt(level, hooked.blockPosition());
        if (claim == null || protection.claims.allows(claim, player, ClaimTrustLevel.CONTAINER))
        {
            return true;
        }
        protection.feedback.sendRateLimitedError(player, MessageKey.NO_DAMAGE_CLAIMED_ENTITY,
                protection.feedback.ownerName(player, claim));
        return false;
    }

    /**
     * Paper's rule against sand cannons. A block that fell straight down always lands. One that
     * drifted sideways may land in the wilderness, or in a claim that holds where it fell from, or in
     * an unrestricted subdivision when it fell from the parent claim around it; anywhere else, and
     * anywhere at all in a creative-rules world, it drops as an item.
     *
     * @param start where the block fell from
     */
    public static boolean mayFallingBlockLand(@NotNull Level level, @NotNull BlockPos start, @NotNull BlockPos landing)
    {
        FabricWorldProtection protection = active;
        if (protection == null || !(level instanceof ServerLevel) || !protection.applies((ServerLevel) level))
        {
            return true;
        }
        ServerLevel serverLevel = (ServerLevel) level;
        // A falling block that was summoned rather than dropped has no origin; Paper lets those land.
        if (start.equals(BlockPos.ZERO) || (start.getX() == landing.getX() && start.getZ() == landing.getZ()))
        {
            return true;
        }
        String worldKey = protection.claims.worldKey(serverLevel);
        if (protection.settings.world().creativeRulesApply(worldKey))
        {
            return false;
        }

        ClaimSnapshot claim = protection.claims.findClaimAt(serverLevel, landing);
        if (claim == null || claim.contains(worldKey, start.getX(), start.getY(), start.getZ(), false))
        {
            return true;
        }
        Long parentId = claim.parentId();
        if (parentId == null || protection.claims.isRestrictedSubdivision(claim))
        {
            return false;
        }
        ClaimSnapshot origin = protection.claims.findClaimAt(serverLevel, start);
        return origin != null && parentId.equals(origin.id());
    }

    /** Each weaving web is checked at its destination, independently of where the entity died. */
    public static boolean mayPlaceWeavingWeb(
            @NotNull ServerLevel level,
            @NotNull BlockPos pos,
            @Nullable LivingEntity source)
    {
        FabricWorldProtection protection = active;
        if (protection == null) return true;

        boolean ignoring = source instanceof ServerPlayer
                && protection.claims.isIgnoringClaims(((ServerPlayer) source).getUUID())
                && protection.claims.hasPermission((ServerPlayer) source, FabricPermissionDefaults.IGNORE_CLAIMS);
        return protection.weaving.mayPlaceWeb(protection.claims.worldKey(level), point(pos),
                source instanceof Player
                        ? (claim, trust) -> protection.claims.allows(claim, (Player) source, trust)
                        : null,
                ignoring);
    }

    /** Splash and lingering weaving use container trust for claimed animals and villagers. */
    public static boolean mayApplyWeaving(
            @NotNull LivingEntity target,
            @NotNull Level targetLevel,
            @Nullable Entity source)
    {
        FabricWorldProtection protection = active;
        if (protection == null || !(targetLevel instanceof ServerLevel) || !protection.applies((ServerLevel) targetLevel))
        {
            return true;
        }
        ServerLevel level = (ServerLevel) targetLevel;

        Entity actor = source instanceof AreaEffectCloud ? ((AreaEffectCloud) source).getOwner() : source;
        if (actor instanceof Projectile && ((Projectile) actor).getOwner() != null) actor = ((Projectile) actor).getOwner();
        if (actor == target) return true;
        if (target instanceof Player)
        {
            Player defender = (Player) target;
            return !(actor instanceof Player) || protection.mayFight(level, (Player) actor, defender);
        }
        if (!(target instanceof Animal || target instanceof Villager)) return true;

        Entity responsible = actor;
        boolean allowed = protection.weaving.mayApplyToCreature(
                protection.claims.worldKey(level), point(target.blockPosition()),
                responsible instanceof Player
                        ? (claim, trust) -> protection.claims.allows(claim, (Player) responsible, trust)
                        : null,
                source == null ? null : FabricPotionSources.origin(source));
        if (!allowed && responsible instanceof Player)
        {
            Player player = (Player) responsible;
            protection.requireTrust(level, target, player, ClaimTrustLevel.CONTAINER, true);
        }
        return allowed;
    }

    /** Non-weaving splash/lingering effects: protect claimed creatures and PvP-safe players. */
    public static boolean mayApplyPotionEffect(
            @NotNull LivingEntity target,
            @NotNull Level targetLevel,
            @Nullable Entity source,
            @NotNull net.minecraft.world.effect.MobEffectInstance effect)
    {
        return active == null || FabricEffects.isWeaving(effect)
                || mayApplyPotion(target, targetLevel, source, isNegativePotion(effect), FabricEffects.isJumpBoost(effect));
    }

    /** Instant damage, or instant health on the undead, which never becomes an effect on its target. */
    public static boolean mayApplyInstantHarm(
            @NotNull LivingEntity target,
            @NotNull Level targetLevel,
            @Nullable Entity source)
    {
        return mayApplyPotion(target, targetLevel, source, true, false);
    }

    private static boolean mayApplyPotion(
            @NotNull LivingEntity target,
            @NotNull Level targetLevel,
            @Nullable Entity source,
            boolean harmful,
            boolean jumpBoost)
    {
        FabricWorldProtection protection = active;
        if (protection == null || !(targetLevel instanceof ServerLevel) || !protection.applies((ServerLevel) targetLevel))
        {
            return true;
        }
        ServerLevel level = (ServerLevel) targetLevel;

        Entity actor = source instanceof AreaEffectCloud ? ((AreaEffectCloud) source).getOwner() : source;
        if (actor instanceof Projectile && ((Projectile) actor).getOwner() != null) actor = ((Projectile) actor).getOwner();
        if (actor == target) return true;

        if (target instanceof Player)
        {
            Player defender = (Player) target;
            if (!harmful) return true;
            return !(actor instanceof Player) || protection.mayFight(level, (Player) actor, defender);
        }
        if (!(target instanceof Animal || target instanceof Villager)) return true;
        if (!harmful && !jumpBoost) return true;
        if (harmful && actor instanceof Player && protection.settings.world().protectCreatures()
                && protection.requiresMountBuildTrust(target))
            return protection.requireTrust(level, target, (Player) actor, ClaimTrustLevel.BUILD, true);

        Entity responsible = actor;
        boolean allowed = protection.weaving.mayApplyToCreature(
                protection.claims.worldKey(level), point(target.blockPosition()),
                responsible instanceof Player
                        ? (claim, trust) -> protection.claims.allows(claim, (Player) responsible, trust)
                        : null,
                source == null ? null : FabricPotionSources.origin(source));
        if (!allowed && responsible instanceof Player)
        {
            Player player = (Player) responsible;
            protection.requireTrust(level, target, player, ClaimTrustLevel.CONTAINER, true);
        }
        return allowed;
    }

    private static boolean isNegativePotion(@NotNull net.minecraft.world.effect.MobEffectInstance effect)
    {
        try
        {
            return FabricEffects.isHarmful(effect);
        }
        catch (Throwable ignored)
        {
            return true;
        }
    }

    public static void rememberDispensedProjectile(
            @NotNull Entity projectile,
            @NotNull ServerLevel level,
            @NotNull BlockPos dispenser)
    {
        FabricWorldProtection protection = active;
        if (protection != null)
        {
            FabricPotionSources.remember(projectile,
                    new FabricPotionSources.Origin(protection.claims.worldKey(level), point(dispenser)));
        }
    }

    /** Paper limits hoppers, beacons and spawners to one per 100 claim blocks in creative worlds. */
    public static boolean mayPlaceCreativeActive(Level level, BlockPos pos, BlockState state) {
        FabricWorldProtection protection = active;
        FabricMutationContext.Context context = FabricMutationContext.current();
        if (protection == null || !(level instanceof ServerLevel) || context == null || context.portal()
                || !(context.actor() instanceof ServerPlayer)
                || protection.claims.hasPermission((ServerPlayer) context.actor(), FabricPermissionDefaults.ADMIN_CLAIMS)
                || !protection.settings.world().creativeRulesApply(protection.claims.worldKey((ServerLevel) level))
                || !isCreativeActive(state) || isCreativeActive(level.getBlockState(pos))) return true;
        ServerPlayer player = (ServerPlayer) context.actor();
        ServerLevel server = (ServerLevel) level;
        ClaimSnapshot claim = protection.claims.findClaimAt(server, pos);
        if (claim == null) return false;
        while (claim.parentId() != null) {
            ClaimSnapshot parent = protection.claims.claimById(claim.parentId());
            if (parent == null) break;
            claim = parent;
        }
        ClaimBounds b = claim.bounds();
        int count = 0;
        for (int x = b.minX() >> 4; x <= b.maxX() >> 4; x++) {
            for (int z = b.minZ() >> 4; z <= b.maxZ() >> 4; z++) {
                net.minecraft.world.level.chunk.LevelChunk chunk = server.getChunkSource().getChunkNow(x, z);
                if (chunk == null) continue;
                for (net.minecraft.world.level.block.entity.BlockEntity block : chunk.getBlockEntities().values()) {
                    BlockPos at = block.getBlockPos();
                    if (b.contains(at.getX(), at.getY(), at.getZ(), !claim.threeDimensional()) && isCreativeActive(block.getBlockState())) count++;
                }
            }
        }
        if (count < b.area() / 100) return true;
        protection.rateLimitedError(player, MessageKey.TOO_MANY_ACTIVE_BLOCKS_IN_CLAIM);
        return false;
    }
    private static boolean isCreativeActive(BlockState state) {
        return state.is(net.minecraft.world.level.block.Blocks.HOPPER)
                || state.is(net.minecraft.world.level.block.Blocks.BEACON)
                || state.is(net.minecraft.world.level.block.Blocks.SPAWNER);
    }

    public static boolean mayScopedChange(Level level, BlockPos pos) {
        FabricMutationContext.Context context = FabricMutationContext.current();
        if (context == null) return true;
        if (context.silverfish() && !maySilverfishBreakBlocks()) return false;
        if (context.rabbit() && !mayRabbitsEatCrops()) return false;
        if (context.growthOrigin() != null && level instanceof ServerLevel)
            return mayGrowIntoClaims((ServerLevel) level, context.growthOrigin(), Compat.listOf(pos));
        if (context.portal() && level instanceof ServerLevel)
            return mayCreatePortal((ServerLevel) level, Compat.listOf(pos), context.actor());
        return true;
    }

    public static boolean mayMobDestroy(Level level, BlockPos pos, Entity actor) {
        if (!mayScopedChange(level, pos)) return false;
        if (actor == null) return true;
        String id = FabricRegistries.typeId(actor).getPath();
        if (id.equals("silverfish")) return maySilverfishBreakBlocks();
        if (id.equals("rabbit")) return mayRabbitsEatCrops();
        if (id.equals("ravager")) return mayRavagersBreakBlocks();
        if (id.equals("wither")) return mayWitherGrief(level, pos);
        return true;
    }

    private static final class ContainerLocation
    {
        private final ServerLevel level;
        private final BlockPos pos;

        private ContainerLocation(ServerLevel level, BlockPos pos)
        {
            this.level = level;
            this.pos = pos;
        }
    }

    private static @Nullable ContainerLocation containerLocation(Object inventory)
    {
        if (inventory instanceof BlockEntity)
        {
            BlockEntity tile = (BlockEntity) inventory;
            Level level = tile.getLevel();
            if (level instanceof ServerLevel) return new ContainerLocation((ServerLevel) level, tile.getBlockPos());
        }
        else if (inventory instanceof Entity)
        {
            Level level = ((EntityAccessor) inventory).griefPrevention$getLevel();
            if (level instanceof ServerLevel) return new ContainerLocation((ServerLevel) level, ((Entity) inventory).blockPosition());
        }
        return null;
    }

    /** A claim can be created or trust revoked while the player still has the menu open. */
    public static boolean mayUseOpenMenu(@NotNull ServerPlayer player)
    {
        FabricWorldProtection protection = active;
        AbstractContainerMenu menu = player.containerMenu;
        if (protection == null || menu == player.inventoryMenu) return true;
        ClaimTrustLevel trust = protection.settings.blockUse().requiredTrust(BlockUseKind.CONTAINER);

        // A shift-click or drag can affect a different inventory from the clicked
        // slot. Resolve each contiguous group at its current location.
        Container last = null;
        for (Slot slot : FabricInventories.slots(menu))
        {
            if (slot.container == last) continue;
            last = slot.container;
            if (!protection.mayUseMenuInventory(player, last, trust)) return false;
        }
        return true;
    }

    private boolean mayUseMenuInventory(ServerPlayer player, Container inventory, @Nullable ClaimTrustLevel trust)
    {
        if (inventory instanceof CompoundContainer)
        {
            CompoundContainerAccessor halves = (CompoundContainerAccessor) inventory;
            return mayUseMenuInventory(player, halves.griefPrevention$first(), trust)
                    && mayUseMenuInventory(player, halves.griefPrevention$second(), trust);
        }
        // Match handleEntityUse even when block container protection is disabled.
        // A storage cart can cross a claim edge without the player closing its menu.
        if (inventory instanceof Entity) trust = ClaimTrustLevel.CONTAINER;
        if (trust == null) return true;
        ContainerLocation at = containerLocation(inventory);
        if (at == null || !applies(at.level)) return true;
        ClaimSnapshot claim = claims.findClaimAt(at.level, at.pos);
        if (claim == null || claims.allows(claim, player, trust)) return true;
        feedback.denied(player, claim, trust);
        return false;
    }

    public static boolean mayTransferItems(Container source, Container destination)
    {
        FabricWorldProtection protection = active;
        if (protection == null || source == null || !protection.settings.hoppersRequireBuildTrust()) return true;
        if (source instanceof CompoundContainer)
        {
            CompoundContainerAccessor halves = (CompoundContainerAccessor) source;
            return mayTransferItems(halves.griefPrevention$first(), destination)
                    && mayTransferItems(halves.griefPrevention$second(), destination);
        }
        if (destination instanceof CompoundContainer)
        {
            CompoundContainerAccessor halves = (CompoundContainerAccessor) destination;
            return mayTransferItems(source, halves.griefPrevention$first())
                    && mayTransferItems(source, halves.griefPrevention$second());
        }
        return protection.sameInventoryClaim(containerLocation(source), containerLocation(destination));
    }

    private boolean sameInventoryClaim(@Nullable ContainerLocation from, @Nullable ContainerLocation to)
    {
        if (from == null || to == null || !applies(from.level)) return true;
        if (from.level != to.level) return false;
        ClaimSnapshot a = claims.findClaimAt(from.level, from.pos);
        ClaimSnapshot b = claims.findClaimAt(to.level, to.pos);
        return a == null ? b == null : b != null && java.util.Objects.equals(a.id(), b.id());
    }

    public static boolean mayHopperPickup(Container hopper, ItemEntity item)
    {
        if (((ItemEntityAccessor) item).griefPrevention$getTarget() != null) return false;
        FabricWorldProtection protection = active;
        // Loose items have no source Container. Check the block containing the
        // item before vanilla attempts to split its stack or consume the entity.
        return protection == null || !protection.settings.hoppersRequireBuildTrust()
                || protection.sameInventoryClaim(containerLocation(item), containerLocation(hopper));
    }

    // ---------------------------------------------------------------------------------------------
    // Lecterns
    // ---------------------------------------------------------------------------------------------

    /** The lectern behind each open lectern menu: the menu itself only holds the book. */
    private static final Map<AbstractContainerMenu, LecternBlockEntity> LECTERN_MENUS = new WeakHashMap<>();

    public static void lecternMenuOpened(@NotNull AbstractContainerMenu menu, @NotNull LecternBlockEntity lectern)
    {
        LECTERN_MENUS.put(menu, lectern);
    }

    /**
     * Paper's PlayerTakeLecternBookEvent rule: reading may only take access trust, but taking the
     * book off the lectern takes container trust.
     */
    public static boolean mayTakeLecternBook(@NotNull AbstractContainerMenu menu, @NotNull Player player)
    {
        FabricWorldProtection protection = active;
        LecternBlockEntity lectern = LECTERN_MENUS.get(menu);
        if (protection == null || lectern == null || !(lectern.getLevel() instanceof ServerLevel))
        {
            return true;
        }
        ServerLevel level = (ServerLevel) lectern.getLevel();

        ClaimSnapshot claim = protection.claims.findClaimAt(level, lectern.getBlockPos());
        if (claim == null || protection.claims.allows(claim, player, ClaimTrustLevel.CONTAINER))
        {
            return true;
        }
        protection.feedback.denied(player, claim, ClaimTrustLevel.CONTAINER);
        if (player instanceof ServerPlayer)
        {
            ServerPlayer serverPlayer = (ServerPlayer) player;
            serverPlayer.closeContainer();
        }
        return false;
    }

    // ---------------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------------

    /** Check both opening and saving an editor, including after a player's trust changes. */
    public static boolean mayEditSign(Player player, Level level, BlockPos pos)
    {
        FabricWorldProtection protection = active;
        if (protection == null || !(player instanceof ServerPlayer)
                || !(level instanceof ServerLevel) || !protection.applies((ServerLevel) level))
        {
            return true;
        }
        ServerLevel serverLevel = (ServerLevel) level;
        ServerPlayer serverPlayer = (ServerPlayer) player;
        ClaimSnapshot claim = protection.claims.findClaimAt(serverLevel, pos);
        if (claim == null)
        {
            if (protection.settings.world().creativeRulesApply(protection.claims.worldKey(serverLevel))
                    && !protection.claims.isIgnoringClaims(player.getUUID()))
            {
                protection.rateLimitedError(serverPlayer, MessageKey.NO_BUILD_PERMISSION);
                return false;
            }
            return true;
        }
        ClaimTrustLevel trust = protection.settings.signsRequireBuildTrust()
                ? ClaimTrustLevel.BUILD : ClaimTrustLevel.CONTAINER;
        if (protection.claims.allows(claim, player, trust)) return true;
        protection.feedback.denied(player, claim, trust);
        return false;
    }

    private boolean applies(@NotNull ServerLevel level)
    {
        return this.settings.world().appliesTo(this.claims.worldKey(level));
    }

    /**
     * Paper's {@code RaidTriggerEvent} rule: build trust is required in the raid's village claim;
     * when no claim covers the raid center, the player must have build trust where they stand.
     */
    public static boolean mayTriggerRaid(@NotNull ServerPlayer player, @NotNull BlockPos raidCenter)
    {
        FabricWorldProtection protection = active;
        if (protection == null || !protection.settings.raidTriggersRequireBuildTrust())
        {
            return true;
        }

        ServerLevel level = FabricVersionCompat.level(player);
        if (!protection.applies(level))
        {
            return true;
        }

        ClaimSnapshot claim = protection.claims.findClaimAt(level, raidCenter);
        if (claim == null)
        {
            claim = protection.claims.findClaimAt(level, player.blockPosition());
        }
        return claim == null || protection.claims.allows(claim, player, ClaimTrustLevel.BUILD);
    }

    private @NotNull ClaimLookup lookup(@NotNull ServerLevel level)
    {
        FabricClaimRepository repository = this.claims;
        return new ClaimLookup()
        {
            @Override
            public @Nullable ClaimSnapshot claimAt(int x, int y, int z)
            {
                return repository.findClaimAt(level, new BlockPos(x, y, z));
            }

            @Override
            public @Nullable ClaimSnapshot claimById(long id)
            {
                return repository.claimById(id);
            }
        };
    }

    private static @NotNull BlockPoint point(@NotNull BlockPos pos)
    {
        return new BlockPoint(pos.getX(), pos.getY(), pos.getZ());
    }

}
