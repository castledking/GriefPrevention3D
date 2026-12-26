/*
    GriefPrevention Server Plugin for Minecraft
    Copyright (C) 2012 Ryan Hamshire

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package me.ryanhamshire.GriefPrevention;

import com.griefprevention.protection.ProtectionHelper;
import me.ryanhamshire.GriefPrevention.compat.CompatUtil;
import me.ryanhamshire.GriefPrevention.events.ProtectDeathDropsEvent;
import org.bukkit.Bukkit;
import org.bukkit.ExplosionResult;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.World.Environment;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Hanging;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Vehicle;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.EntityBlockFormEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason;
import org.bukkit.event.entity.EntityBreakDoorEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityInteractEvent;

import org.bukkit.event.entity.ExpBottleEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.hanging.HangingBreakEvent;
import org.bukkit.event.hanging.HangingBreakEvent.RemoveCause;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.projectiles.BlockProjectileSource;
import org.bukkit.projectiles.ProjectileSource;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

//handles events related to entities
public class EntityEventHandler implements Listener
{
    //convenience reference for the singleton datastore
    private final DataStore dataStore;
    private final GriefPrevention instance;

    public EntityEventHandler(DataStore dataStore, GriefPrevention plugin)
    {
        this.dataStore = dataStore;
        instance = plugin;
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOWEST)
    public void onEntityFormBlock(EntityBlockFormEvent event)
    {
        Entity entity = event.getEntity();
        if (entity instanceof Player
                && ProtectionHelper.checkPermission((Player) entity, event.getBlock().getLocation(), ClaimPermission.Build, event) != null)
        {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOWEST)
    public void onEntityChangeBLock(EntityChangeBlockEvent event)
    {
        if (CompatUtil.isMaterial(event.getTo(), "COBWEB") && event.getEntity() instanceof LivingEntity)
        {
            handleWeavingChangeBlock(event);
            return;
        }

        if (!GriefPrevention.instance.config_endermenMoveBlocks && event.getEntityType() == EntityType.ENDERMAN)
        {
            event.setCancelled(true);
        }
        else if (!GriefPrevention.instance.config_silverfishBreakBlocks && event.getEntityType() == EntityType.SILVERFISH)
        {
            event.setCancelled(true);
        }
        else if (!GriefPrevention.instance.config_rabbitsEatCrops && CompatUtil.isEntityType(event.getEntityType(), "RABBIT"))
        {
            event.setCancelled(true);
        }
        else if (!GriefPrevention.instance.config_claims_ravagersBreakBlocks && CompatUtil.isEntityType(event.getEntityType(), "RAVAGER"))
        {
            event.setCancelled(true);
        }
        //sand cannon fix - when the falling block doesn't fall straight down, take additional anti-grief steps
        else if (event.getEntity() instanceof FallingBlock)
        {
            handleFallingBlockChangeBlock(event, (FallingBlock) event.getEntity());
        }
        // All other handling depends on claims being enabled.
        else if (GriefPrevention.instance.config_claims_worldModes.get(event.getBlock().getWorld()) == ClaimsMode.Disabled)
        {
            return;
        }

        // Handle projectiles changing blocks: TNT ignition, tridents knocking down pointed dripstone, etc.
        if (event.getEntity() instanceof Projectile)
        {
            handleProjectileChangeBlock(event, (Projectile) event.getEntity());
        }

        else if (event.getEntityType() == EntityType.WITHER)
        {
            Claim claim = this.dataStore.getClaimAt(event.getBlock().getLocation(), false, null);
            if (claim != null
                    && GriefPrevention.instance.config_blockClaimExplosions
                    && !claim.areWitherExplosionsAllowed)
            {
                event.setCancelled(true);
            }
        }

        //don't allow crops to be trampled, except by a player with build permission
        else if (event.getTo() == Material.DIRT && isFarmland(event.getBlock().getType()))
        {
            if (!(event.getEntity() instanceof Player))
            {
                event.setCancelled(true);
            }
            else
            {
                Player player = (Player) event.getEntity();
                Block block = event.getBlock();
                if (ProtectionHelper.checkPermission(player, block.getLocation(), ClaimPermission.Build, event) != null)
                {
                    event.setCancelled(true);
                }
            }
        }

        // Prevent melting powdered snow.
        else if (CompatUtil.isMaterial(event.getBlock().getType(), "POWDER_SNOW") && event.getTo() == Material.AIR)
        {
            handleEntityMeltPowderedSnow(event);
        }
        // 26.4 brittle ice breaks from movement; require access trust inside claims when configured.
        else if (GriefPrevention.instance.config_claims_protectBrittleIce
                && CompatUtil.isMaterial(event.getBlock().getType(), "BRITTLE_ICE"))
        {
            Player player = null;
            if (event.getEntity() instanceof Player)
            {
                player = (Player) event.getEntity();
            }
            else if (event.getEntity() instanceof Projectile)
            {
                Projectile projectile = (Projectile) event.getEntity();
                if (projectile.getShooter() instanceof Player)
                {
                    player = (Player) projectile.getShooter();
                }
            }
            if (player != null)
            {
                Supplier<String> noAccess = ProtectionHelper.checkPermission(player, event.getBlock().getLocation(), ClaimPermission.Access, event);
                if (noAccess != null)
                {
                    event.setCancelled(true);
                    GriefPrevention.sendRateLimitedErrorMessage(player, noAccess.get());
                }
            }
            else
            {
                // Non-player movement/break: preserve claimed brittle ice.
                Claim claim = this.dataStore.getClaimAt(event.getBlock().getLocation(), false, null);
                if (claim != null)
                {
                    event.setCancelled(true);
                }
            }
        }

        // Prevent breaking lily pads via collision with a boat.
        else if (event.getEntity() instanceof Vehicle && !CompatUtil.getPassengers(event.getEntity()).isEmpty())
        {
            Entity driver = CompatUtil.getPassengers(event.getEntity()).get(0);
            if (driver instanceof Player)
            {
                Player player = (Player) driver;
                Block block = event.getBlock();
                if (ProtectionHelper.checkPermission(player, block.getLocation(), ClaimPermission.Build, event) != null)
                {
                    event.setCancelled(true);
                }
            }
        }
    }

    private void handleWeavingChangeBlock(@NotNull EntityChangeBlockEvent event)
    {
        Block block = event.getBlock();
        if (!instance.claimsEnabledForWorld(block.getWorld())) return;

        // Check each prospective web, including ones across a claim or subdivision boundary.
        if (event.getEntity() instanceof Player)
        {
            if (ProtectionHelper.checkPermission((Player) event.getEntity(), block.getLocation(), ClaimPermission.Build, event) != null)
            {
                event.setCancelled(true);
            }
        }
        else if (dataStore.getClaimAt(block.getLocation(), false, null) != null)
        {
            // A mob's death does not identify who applied weaving. Do not let it build in claims.
            event.setCancelled(true);
        }
    }

    private void handleFallingBlockChangeBlock(EntityChangeBlockEvent event, FallingBlock fallingBlock)
    {
        Block block = event.getBlock();
        Location blockLocation = block.getLocation();

        //if changing a block TO air, this is when the falling block formed.  note its original location
        if (event.getTo() == Material.AIR)
        {
            fallingBlock.setMetadata("GP_FALLINGBLOCK", new FixedMetadataValue(GriefPrevention.instance, blockLocation));
            return;
        }

        // Otherwise, the falling block is forming a block.

        ClaimsMode claimsMode = GriefPrevention.instance.config_claims_worldModes.get(block.getWorld());
        // If claims are disabled, the block is always allowed to form.
        if (claimsMode == ClaimsMode.Disabled) return;

        List<MetadataValue> values = fallingBlock.getMetadata("GP_FALLINGBLOCK");
        //if we're not sure where this entity came from (maybe another plugin didn't follow the standard?), allow the block to form
        if (values.isEmpty() || !(values.get(0).value() instanceof Location)) return;
        Location originalLocation = (Location) values.get(0).value();

        // If it fell straight down, allow.
        if (Objects.equals(originalLocation.getWorld(), block.getWorld())
                && originalLocation.getBlockX() == blockLocation.getBlockX()
                && originalLocation.getBlockZ() == blockLocation.getBlockZ())
        {
            return;
        }

        //in creative mode worlds, never form the block
        if (claimsMode == ClaimsMode.Creative)
        {
            event.setCancelled(true);
            fallingBlock.remove();
            return;
        }

        //in other worlds, if landing in land claim, only allow if source was also in the land claim
        Claim claim = this.dataStore.getClaimAt(blockLocation, false, null);

        // If landing in a claim...
        if (claim != null)
        {
            // If the claim contains the formation point, allow block to form.
            if (claim.contains(originalLocation, false, false)) return;

            // If the claim is an unrestricted subclaim and the block is from
            // within the parent (but not another subclaim!) block may form.
            if (claim.parent != null && !claim.getSubclaimRestrictions() && claim.parent.contains(originalLocation, false, true))
            {
                return;
            }
        }
        // If not landing in a claim and claims are not required, allow block to form.
        else if (claimsMode == ClaimsMode.Survival) return;

        //when not allowed, drop as item instead of forming a block
        event.setCancelled(true);

        // Just in case, skip already dead entities.
        if (fallingBlock.isDead())
        {
            return;
        }

        // Remove entity so it doesn't continuously spawn drops.
        fallingBlock.remove();

        Material fallingMaterial = CompatUtil.getFallingBlockMaterial(fallingBlock);
        if (fallingMaterial == null) return;

        ItemStack itemStack = new ItemStack(fallingMaterial, 1);
        block.getWorld().dropItemNaturally(fallingBlock.getLocation(), itemStack);
    }

    private void handleProjectileChangeBlock(EntityChangeBlockEvent event, Projectile projectile)
    {
        Block block = event.getBlock();
        Claim claim = this.dataStore.getClaimAt(block.getLocation(), false, null);

        // Wilderness rules
        if (claim == null)
        {
            // No modification in the wilderness in creative mode.
            if (instance.creativeRulesApply(block.getLocation()) || instance.config_claims_worldModes.get(block.getWorld()) == ClaimsMode.SurvivalRequiringClaims)
            {
                event.setCancelled(true);
                return;
            }

            // Unclaimed area is fair game.
            return;
        }

        ProjectileSource shooter = projectile.getShooter();

        if (shooter instanceof Player)
        {
            Supplier<String> denial = claim.checkPermission((Player) shooter, ClaimPermission.Build, event);

            // If the player cannot place the material being broken, disallow.
            if (denial != null)
            {
                // A cancelled hit leaves the projectile in flight, so it can collide repeatedly.
                GriefPrevention.sendRateLimitedErrorMessage((Player) shooter, denial.get());
                event.setCancelled(true);
            }

            return;
        }

        // Prevent change unless a same-claim dispenser or an allowed mob shot the projectile.
        if (!nonPlayerProjectileMayChangeBlock(shooter, claim))
            event.setCancelled(true);
    }

    /**
     * Whether a projectile that was not shot by a player may change a block in a claim.
     *
     * @param shooter the projectile's shooter
     * @param claim the claim containing the block
     * @return true if the change is allowed
     */
    static boolean nonPlayerProjectileMayChangeBlock(@Nullable ProjectileSource shooter, @NotNull Claim claim)
    {
        // Allow change if projectile was shot by a dispenser in the same claim.
        if (isBlockSourceInClaim(shooter, claim))
            return true;

        // Allow change if the config value is set, to enable things like TNT music disc farms on claims.
        return GriefPrevention.instance.config_mobProjectilesChangeBlocks && CompatUtil.isMob(shooter);
    }

    private void handleEntityMeltPowderedSnow(@NotNull EntityChangeBlockEvent event)
    {
        // Note: this does not handle flaming arrows; they are handled earlier by #handleProjectileChangeBlock
        Player player = null;
        if (event.getEntity() instanceof Player)
        {
            player = (Player) event.getEntity();
        }
        else if (event.getEntity() instanceof Mob)
        {
            Mob mob = (Mob) event.getEntity();
            // Handle players leading packs of zombies.
            if (mob.getTarget() instanceof Player)
                player = (Player) mob.getTarget();
            // Handle players leading burning leashed entities.
            else if (mob.isLeashed() && mob.getLeashHolder() instanceof Player)
                player = (Player) mob.getLeashHolder();
        }

        if (player != null)
        {
            Block block = event.getBlock();
            if (ProtectionHelper.checkPermission(player, block.getLocation(), ClaimPermission.Build, event) != null)
            {
                event.setCancelled(true);
            }
        }
        else
        {
            // Unhandled case, i.e. skeletons on fire due to sunlight lose target to search for cover.
            // Possible to handle by tagging entities during combustion, but likely not worth it.
            event.setCancelled(true);
        }
    }

    static boolean isBlockSourceInClaim(@Nullable ProjectileSource projectileSource, @Nullable Claim claim)
    {
        return projectileSource instanceof BlockProjectileSource &&
                GriefPrevention.instance.dataStore.getClaimAt(((BlockProjectileSource) projectileSource).getBlock().getLocation(), false, claim) == claim;
    }

    //don't allow zombies to break down doors
    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOWEST)
    public void onZombieBreakDoor(EntityBreakDoorEvent event)
    {
        if (!GriefPrevention.instance.config_zombiesBreakDoors) event.setCancelled(true);
    }

    //don't allow entities to trample crops
    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOWEST)
    public void onEntityInteract(EntityInteractEvent event)
    {
        Material material = event.getBlock().getType();
        if (isFarmland(material))
        {
            if (!GriefPrevention.instance.config_creaturesTrampleCrops)
            {
                event.setCancelled(true);
            }
            else
            {
                @SuppressWarnings("deprecation")
                Entity rider = event.getEntity().getPassenger();
                if (rider != null && rider.getType() == EntityType.PLAYER)
                {
                    event.setCancelled(true);
                }
            }
        }
    }

    private static boolean isFarmland(Material material) {
        return CompatUtil.isMaterial(material, "FARMLAND") || CompatUtil.isMaterial(material, "SOIL");
    }

    //when an entity explodes...
    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOWEST)
    public void onEntityExplode(EntityExplodeEvent explodeEvent)
    {
        // If there aren't any affected blocks, there's nothing to do. Vanilla mob griefing rule causes this.
        if (explodeEvent.blockList().isEmpty()) return;

        // Explosion causes interactable blocks (levers, buttons, etc.) to change state.
        Object explosionResult = CompatUtil.getExplosionResult(explodeEvent);
        if (CompatUtil.isTriggerBlockExplosion(explosionResult))
        {
            handleExplodeInteract(explodeEvent.getLocation(), explodeEvent.getEntity(), explodeEvent.blockList(), explodeEvent);
        }
        // Explosion damages world.
        else
        {
            handleExplosion(explodeEvent.getLocation(), explodeEvent.getEntity(), explodeEvent.blockList());
        }
    }

    // BlockExplodeEvent handler moved to separate class for 1.8.8 compatibility
    // BlockExplodeEvent doesn't exist in 1.8.8 Spigot, registered conditionally

    void handleExplodeInteract(@NotNull Location location, @Nullable Entity entity, @NotNull List<Block> blocks, @NotNull Event event)
    {
        World world = location.getWorld();

        if (world == null || !GriefPrevention.instance.claimsEnabledForWorld(world)) return;

        Player player = null;
        PlayerData playerData = null;
        ProjectileSource source = null;
        if (entity instanceof Projectile)
        {
            Projectile projectile = (Projectile) entity;
            source = projectile.getShooter();
            if (source instanceof Player)
            {
                player = (Player) source;
                playerData = dataStore.getPlayerData(player.getUniqueId());
            }
        }

        List<Block> removed = new ArrayList<>();
        Claim cachedClaim = playerData != null ? playerData.lastClaim : null;

        for (Block block : blocks)
        {
            // Always ignore air blocks.
            if (CompatUtil.isAir(block.getType())) continue;

            Claim claim = this.dataStore.getClaimAt(block.getLocation(), false, cachedClaim);

            // Is it in a land claim?
            if (claim == null) continue;

            cachedClaim = claim;

            if (player == null)
            {
                // If the source is not part of the claim, prevent interaction.
                if (!isBlockSourceInClaim(source, claim))
                    removed.add(block);
                continue;
            }

            // If the player is not allowed to interact with blocks, prevent interaction.
            if (claim.checkPermission(player, ClaimPermission.Access, event) != null)
                removed.add(block);
        }

        if (playerData != null && cachedClaim != null)
            playerData.lastClaim = cachedClaim;

        blocks.removeAll(removed);
    }

    void handleExplosion(@NotNull Location location, @Nullable Entity entity, @NotNull List<Block> blocks)
    {
        //only applies to claims-enabled worlds
        World world = location.getWorld();

        if (world == null || !GriefPrevention.instance.claimsEnabledForWorld(world)) return;

        //FEATURE: explosions don't destroy surface blocks by default
        boolean isCreeper = (entity != null && entity.getType() == EntityType.CREEPER);
        boolean isWitherExplosion = isWitherExplosion(entity);

        boolean applySurfaceRules = world.getEnvironment() == Environment.NORMAL && ((isCreeper && GriefPrevention.instance.config_blockSurfaceCreeperExplosions) || (!isCreeper && GriefPrevention.instance.config_blockSurfaceOtherExplosions));

        //special rule for creative worlds: explosions don't destroy anything
        if (GriefPrevention.instance.creativeRulesApply(location))
        {
            for (int i = 0; i < blocks.size(); i++)
            {
                blocks.remove(i--);
            }

            return;
        }

        //make a list of blocks which were allowed to explode
        List<Block> explodedBlocks = new ArrayList<>();
        Claim cachedClaim = null;
        for (Block block : blocks)
        {
            //always ignore air blocks
            if (CompatUtil.isAir(block.getType())) continue;

            //is it in a land claim?
            Claim claim = this.dataStore.getClaimAt(block.getLocation(), false, cachedClaim);
            if (claim != null)
            {
                cachedClaim = claim;
            }

            //if yes, apply claim exemptions if they should apply
            if (claim != null)
            {
                // Check if this explosion should be allowed in the claim
                boolean allowed = false;

                // If config doesn't block claim explosions, allow by default
                if (!GriefPrevention.instance.config_blockClaimExplosions)
                {
                    allowed = true;
                }
                // Otherwise, check claim-specific permissions
                else if (isWitherExplosion && claim.areWitherExplosionsAllowed)
                {
                    // Wither explosions require explicit wither permission
                    allowed = true;
                }
                else if (!isWitherExplosion && claim.areExplosivesAllowed)
                {
                    // Other explosions require general explosives permission
                    allowed = true;
                }

                if (allowed)
                {
                    explodedBlocks.add(block);
                }
                continue;
            }

            //if no, then also consider surface rules
            if (claim == null)
            {
                if (!applySurfaceRules || block.getLocation().getBlockY() < GriefPrevention.instance.getSeaLevel(world) - 7)
                {
                    explodedBlocks.add(block);
                }
            }
        }

        //clear original damage list and replace with allowed damage list
        blocks.clear();
        blocks.addAll(explodedBlocks);
    }

    private boolean isWitherExplosion(@Nullable Entity entity)
    {
        if (entity == null)
        {
            return false;
        }

        return entity.getType() == EntityType.WITHER || entity.getType() == EntityType.WITHER_SKULL;
    }

    //when an item spawns...
    @EventHandler(priority = EventPriority.LOWEST)
    public void onItemSpawn(ItemSpawnEvent event)
    {
        //if in a creative world, cancel the event (don't drop items on the ground)
        if (GriefPrevention.instance.creativeRulesApply(event.getLocation()))
        {
            event.setCancelled(true);
        }

        //if item is on watch list, apply protection
        ArrayList<PendingItemProtection> watchList = GriefPrevention.instance.pendingItemWatchList;
        Item newItem = event.getEntity();
        Long now = null;
        for (int i = 0; i < watchList.size(); i++)
        {
            PendingItemProtection pendingProtection = watchList.get(i);
            //ignore and remove any expired pending protections
            if (now == null) now = System.currentTimeMillis();
            if (pendingProtection.expirationTimestamp < now)
            {
                watchList.remove(i--);
                continue;
            }
            //skip if item stack doesn't match
            if (pendingProtection.itemStack.getAmount() != newItem.getItemStack().getAmount() ||
                    pendingProtection.itemStack.getType() != newItem.getItemStack().getType())
            {
                continue;
            }

            //skip if new item location isn't near the expected spawn area
            Location spawn = event.getLocation();
            Location expected = pendingProtection.location;
            if (!spawn.getWorld().equals(expected.getWorld()) ||
                    spawn.getX() < expected.getX() - 5 ||
                    spawn.getX() > expected.getX() + 5 ||
                    spawn.getZ() < expected.getZ() - 5 ||
                    spawn.getZ() > expected.getZ() + 5 ||
                    spawn.getY() < expected.getY() - 15 ||
                    spawn.getY() > expected.getY() + 3)
            {
                continue;
            }

            //otherwise, mark item with protection information
            newItem.setMetadata("GP_ITEMOWNER", new FixedMetadataValue(GriefPrevention.instance, pendingProtection.owner));

            //and remove pending protection data
            watchList.remove(i);
            break;
        }
    }

    //when an experience bottle explodes...
    @EventHandler(priority = EventPriority.LOWEST)
    public void onExpBottle(ExpBottleEvent event)
    {
        //if in a creative world, cancel the event (don't drop exp on the ground)
        if (GriefPrevention.instance.creativeRulesApply(event.getEntity().getLocation()))
        {
            event.setExperience(0);
        }
    }

    //when a creature spawns...
    @EventHandler(priority = EventPriority.LOWEST)
    public void onEntitySpawn(CreatureSpawnEvent event)
    {
        //these rules apply only to creative worlds
        if (!GriefPrevention.instance.creativeRulesApply(event.getLocation())) return;

        //chicken eggs and breeding could potentially make a mess in the wilderness, once griefers get involved
        SpawnReason reason = event.getSpawnReason();
        if (reason != SpawnReason.SPAWNER_EGG && reason != SpawnReason.BUILD_IRONGOLEM && reason != SpawnReason.BUILD_SNOWMAN && !CompatUtil.isEntityType(event.getEntityType(), "ARMOR_STAND"))
        {
            event.setCancelled(true);
            return;
        }

        //otherwise, no spawning in the wilderness!
        Claim claim = this.dataStore.getClaimAt(event.getLocation(), false, null);
        if (claim == null || claim.allowMoreEntities(true) != null)
        {
            event.setCancelled(true);
            return;
        }
    }

    //when an entity dies...
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityDeath(EntityDeathEvent event)
    {
        LivingEntity entity = event.getEntity();

        //don't do the rest in worlds where claims are not enabled
        if (!GriefPrevention.instance.claimsEnabledForWorld(entity.getWorld())) return;

        //special rule for creative worlds: killed entities don't drop items or experience orbs
        if (GriefPrevention.instance.creativeRulesApply(entity.getLocation()))
        {
            event.setDroppedExp(0);
            event.getDrops().clear();
        }

        //FEATURE: lock dropped items to player who dropped them
        if (!(entity instanceof Player))
        {
            return;
        }
        Player player = (Player) entity;

        PlayerData playerData = this.dataStore.getPlayerData(player.getUniqueId());
        if (playerData.siegeData != null)
        {
            this.dataStore.endSiege(playerData.siegeData, null, player.getName(), event.getDrops());
        }
        World world = entity.getWorld();

        //decide whether or not to apply this feature to this situation (depends on the world where it happens)
        boolean isPvPWorld = GriefPrevention.instance.pvpRulesApply(world);
        if ((isPvPWorld && GriefPrevention.instance.config_lockDeathDropsInPvpWorlds) ||
                (!isPvPWorld && GriefPrevention.instance.config_lockDeathDropsInNonPvpWorlds))
        {
            Claim claim = this.dataStore.getClaimAt(player.getLocation(), false, playerData.lastClaim);
            ProtectDeathDropsEvent protectionEvent = new ProtectDeathDropsEvent(claim);
            Bukkit.getPluginManager().callEvent(protectionEvent);
            if (!protectionEvent.isCancelled())
            {
                //remember information about these drops so that they can be marked when they spawn as items
                long expirationTime = System.currentTimeMillis() + 3000;  //now + 3 seconds
                Location deathLocation = player.getLocation();
                UUID playerID = player.getUniqueId();
                List<ItemStack> drops = event.getDrops();
                for (ItemStack stack : drops)
                {
                    GriefPrevention.instance.pendingItemWatchList.add(
                            new PendingItemProtection(deathLocation, playerID, expirationTime, stack));
                }

                //allow the player to receive a message about how to unlock any drops
                playerData.dropsAreUnlocked = false;
                playerData.receivedDropUnlockAdvertisement = false;
            }
        }
    }

    // ItemMergeEvent handler moved to separate class for 1.8.8 compatibility
    // ItemMergeEvent doesn't exist in 1.8.8 Spigot, registered conditionally

    //when an entity picks up an item
    @EventHandler(priority = EventPriority.LOWEST)
    public void onEntityPickup(EntityChangeBlockEvent event)
    {
        // Weaving is handled by onEntityChangeBLock, rather than enderman block theft rules.
        if (CompatUtil.isMaterial(event.getTo(), "COBWEB") && event.getEntity() instanceof LivingEntity)
        {
            return;
        }

        //FEATURE: endermen don't steal claimed blocks

        //if its an enderman
        if (event.getEntity().getType() == EntityType.ENDERMAN)
        {
            //and the block is claimed
            if (this.dataStore.getClaimAt(event.getBlock().getLocation(), false, null) != null)
            {
                //he doesn't get to steal it
                event.setCancelled(true);
            }
        }
    }

    //when a painting is broken
    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOWEST)
    public void onHangingBreak(HangingBreakEvent event)
    {
        //don't track in worlds where claims are not enabled
        if (!GriefPrevention.instance.claimsEnabledForWorld(event.getEntity().getWorld())) return;

        if (event.getCause() == RemoveCause.PHYSICS)
        {
            if (event.getEntity() instanceof Hanging)
            {
                Hanging hanging = (Hanging) event.getEntity();
                Block attachedBlock = hanging.getLocation().getBlock().getRelative(hanging.getAttachedFace());
                if (!CompatUtil.isAir(attachedBlock.getType()))
                {
                    event.setCancelled(true);
                }
            }
            return;
        }

        //FEATURE: claimed paintings are protected from breakage

        //explosions don't destroy hangings
        if (event.getCause() == RemoveCause.EXPLOSION)
        {
            event.setCancelled(true);
            return;
        }

        //only allow players to break paintings, not anything else (like water and explosions)
        if (!(event instanceof HangingBreakByEntityEvent))
        {
            event.setCancelled(true);
            return;
        }
        HangingBreakByEntityEvent entityEvent = (HangingBreakByEntityEvent) event;

        //who is removing it?
        Entity remover = entityEvent.getRemover();

        //again, making sure the breaker is a player
        if (!(remover instanceof Player))
        {
            event.setCancelled(true);
            return;
        }
        Player playerRemover = (Player) remover;

        //if the player doesn't have build permission, don't allow the breakage
        Supplier<String> noBuildReason = ProtectionHelper.checkPermission(playerRemover, event.getEntity().getLocation(), ClaimPermission.Build, event);
        if (noBuildReason != null)
        {
            event.setCancelled(true);
            GriefPrevention.sendRateLimitedErrorMessage(playerRemover, noBuildReason.get());
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGHEST)
    public void onHangingEntityDamage(EntityDamageByEntityEvent event)
    {
        if (!(event.getEntity() instanceof Hanging))
        {
            return;
        }

        if (!GriefPrevention.instance.claimsEnabledForWorld(event.getEntity().getWorld()))
        {
            return;
        }

        Player player = null;
        if (event.getDamager() instanceof Player)
        {
            player = (Player) event.getDamager();
        }
        else if (event.getDamager() instanceof Projectile && ((Projectile) event.getDamager()).getShooter() instanceof Player)
        {
            player = (Player) ((Projectile) event.getDamager()).getShooter();
        }

        if (player == null)
        {
            event.setCancelled(true);
            return;
        }

        Supplier<String> noBuildReason = ProtectionHelper.checkPermission(player, event.getEntity().getLocation(), ClaimPermission.Build, event);
        if (noBuildReason != null)
        {
            event.setCancelled(true);
            if (!(event.getDamager() instanceof Projectile))
            {
                GriefPrevention.sendRateLimitedErrorMessage(player, noBuildReason.get());
            }
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGHEST)
    public void onHangingExplosionDamage(EntityDamageEvent event)
    {
        if (!(event.getEntity() instanceof Hanging))
        {
            return;
        }

        if (!GriefPrevention.instance.claimsEnabledForWorld(event.getEntity().getWorld()))
        {
            return;
        }

        if (event.getCause() == EntityDamageEvent.DamageCause.ENTITY_EXPLOSION
                || event.getCause() == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION)
        {
            event.setCancelled(true);
        }
    }

    //when a painting is placed...
    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOWEST)
    public void onPaintingPlace(HangingPlaceEvent event)
    {
        //don't track in worlds where claims are not enabled
        if (!GriefPrevention.instance.claimsEnabledForWorld(event.getBlock().getWorld())) return;
        if (event.getPlayer() == null) return;

        //FEATURE: similar to above, placing a painting requires build permission in the claim

        //if the player doesn't have permission, don't allow the placement
        Supplier<String> noBuildReason = ProtectionHelper.checkPermission(event.getPlayer(), event.getEntity().getLocation(), ClaimPermission.Build, event);
        if (noBuildReason != null)
        {
            event.setCancelled(true);
            GriefPrevention.sendRateLimitedErrorMessage(event.getPlayer(), noBuildReason.get());
            return;
        }

        if (GriefPrevention.instance.creativeRulesApply(event.getEntity().getLocation())) {
            Claim claim = this.dataStore.getClaimAt(event.getEntity().getLocation(), false, null);
            if (claim != null) {
                String reason = claim.allowMoreEntities(false);
                if (reason != null) {
                    event.setCancelled(true);
                    GriefPrevention.sendRateLimitedErrorMessage(event.getPlayer(), reason);
                }
            }
        }
    }
}
