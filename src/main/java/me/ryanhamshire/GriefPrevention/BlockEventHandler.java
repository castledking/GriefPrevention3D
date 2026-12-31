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

import com.griefprevention.claims.ClaimBlockCost;
import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.claims.ClaimDimensions;
import com.griefprevention.compat.BlockDataCompat;
import com.griefprevention.compat.MaterialCompat;
import com.griefprevention.compat.MaterialTagCompat;
import com.griefprevention.protection.ClaimBoundaryViolationTracker;
import com.griefprevention.protection.ProtectionHelper;
import com.griefprevention.visualization.BoundaryVisualization;
import com.griefprevention.visualization.VisualizationType;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Supplier;
import me.ryanhamshire.GriefPrevention.compat.CompatUtil;
import me.ryanhamshire.GriefPrevention.util.BoundingBox;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.World.Environment;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Hopper;
import org.bukkit.block.PistonMoveReaction;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Fireball;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.minecart.HopperMinecart;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockIgniteEvent.IgniteCause;
import org.bukkit.event.block.BlockMultiPlaceEvent;
import org.bukkit.event.block.BlockPistonEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.hanging.HangingBreakEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.world.PortalCreateEvent;
import org.bukkit.event.world.StructureGrowEvent;
import org.bukkit.inventory.DoubleChestInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.projectiles.BlockProjectileSource;
import org.bukkit.projectiles.ProjectileSource;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

//event handlers related to blocks
public class BlockEventHandler implements Listener {

    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOWEST)
    public void onInventoryMoveItem(InventoryMoveItemEvent event) {
        if (!GriefPrevention.instance.config_claims_hoppersRequireBuildTrust) return;

        Inventory initiator = event.getInitiator();
        InventoryHolder holder = initiator.getHolder();
        if (!(holder instanceof Hopper) && !(holder instanceof HopperMinecart)) return;

        Location hopperLocation = transferLocation(initiator);
        if (hopperLocation == null) return;

        Claim hopperClaim = this.dataStore.getClaimAt(hopperLocation, false, null);

        if (crossesHopperBoundary(event.getSource(), hopperClaim) || crossesHopperBoundary(event.getDestination(), hopperClaim)) {
            event.setCancelled(true);
        }
    }

    private boolean crossesHopperBoundary(Inventory inventory, @Nullable Claim hopperClaim) {
        // A double chest's midpoint can be inside the hopper's claim while one
        // half is in a separate subdivision. The event can transfer from either half.
        if (inventory instanceof DoubleChestInventory) {
            DoubleChestInventory chest = (DoubleChestInventory) inventory;
            return crossesHopperBoundary(chest.getLeftSide(), hopperClaim)
                || crossesHopperBoundary(chest.getRightSide(), hopperClaim);
        }
        Location location = transferLocation(inventory);
        return location != null && this.dataStore.getClaimAt(location, false, hopperClaim) != hopperClaim;
    }

    private static @Nullable Location transferLocation(Inventory inventory) {
        Location location = CompatUtil.getInventoryLocation(inventory);
        return location == null ? null : occupiedBlock(location);
    }

    private static @NotNull Location occupiedBlock(Location location) {
        if (location.getY() == location.getBlockY()) return location;
        // Carts and drops at 5.1 occupy block 5, below a subdivision floor at 6.
        return new Location(location.getWorld(), location.getBlockX(), location.getBlockY(), location.getBlockZ());
    }

    private static final Set<Material> FIRE_BLOCKS = MaterialCompat.availableSet("FIRE", "SOUL_FIRE");
    private static final Set<Material> SAPLING_BLOCKS = MaterialCompat.availableSet(
        "SAPLING",
        "OAK_SAPLING",
        "SPRUCE_SAPLING",
        "BIRCH_SAPLING",
        "JUNGLE_SAPLING",
        "ACACIA_SAPLING",
        "DARK_OAK_SAPLING",
        "CHERRY_SAPLING",
        "MANGROVE_PROPAGULE"
    );
    private static final Set<Material> INFINIBURN_FALLBACK_BLOCKS = MaterialCompat.availableSet(
        "NETHERRACK",
        "MAGMA_BLOCK",
        "BEDROCK"
    );
    protected static final Set<Material> TRASH_BLOCKS;

    static {
        //create the list of blocks which will not trigger a warning when they're placed outside of land claims
        TRASH_BLOCKS = new HashSet<>();
        TRASH_BLOCKS.addAll(
            MaterialCompat.availableSet(
                "COBBLESTONE",
                "TORCH",
                "DIRT",
                "GRAVEL",
                "SAND",
                "SANDSTONE",
                "TNT",
                "CRAFTING_TABLE",
                "WORKBENCH",
                "TUFF",
                "COBBLED_DEEPSLATE"
            )
        );
        TRASH_BLOCKS.addAll(SAPLING_BLOCKS);
        TRASH_BLOCKS.addAll(MaterialTagCompat.values("SAPLINGS"));
    }

    //convenience reference to singleton datastore
    private final DataStore dataStore;

    //constructor
    public BlockEventHandler(DataStore dataStore) {
        this.dataStore = dataStore;
    }

    private static boolean isFire(@NotNull Material material) {
        return FIRE_BLOCKS.contains(material) || MaterialTagCompat.isTagged("FIRE", material);
    }

    static boolean isActiveBlock(Block block) {
        return isActiveBlock(block.getType());
    }

    static boolean isActiveBlock(BlockState state) {
        return isActiveBlock(state.getType());
    }

    static boolean isActiveBlock(Material type) {
        return type == Material.HOPPER || type == Material.BEACON || CompatUtil.isMaterial(type, "SPAWNER");
    }

    static boolean isSapling(@NotNull Material material) {
        return SAPLING_BLOCKS.contains(material) || MaterialTagCompat.isTagged("SAPLINGS", material);
    }

    //when a player breaks a block...
    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOWEST)
    public void onBlockBreak(BlockBreakEvent breakEvent) {
        Player player = breakEvent.getPlayer();
        Block block = breakEvent.getBlock();

        //make sure the player is allowed to break at the location
        Supplier<String> noBuildReason = ProtectionHelper.checkPermission(
            player,
            block.getLocation(),
            ClaimPermission.Build,
            breakEvent
        );
        if (noBuildReason != null) {
            GriefPrevention.sendRateLimitedErrorMessage(player, noBuildReason.get());
            breakEvent.setCancelled(true);
            return;
        }

        // If a boundary visualization is active for this player, let it react to the break
        // so it can remove only the element(s) at this location for better UX.
        PlayerData playerData = this.dataStore.getPlayerData(player.getUniqueId());
        com.griefprevention.visualization.BoundaryVisualization active = playerData.getVisibleBoundaries();
        if (active != null) {
            active.handleBlockBreak(player, block);
        }
    }

    /** Keep the chest inside a bounded claim, even at the roof or floor of the world. */
    void createAutomatic3DClaim(Player player, PlayerData data, Block chest, int radius) {
        GriefPrevention plugin = GriefPrevention.instance;
        if (!GriefPrevention.check3DClaims(player)) return;
        int height = plugin.config_claims_minimum3DClaimSize;
        long side = 2L * radius + 1;
        if (!GriefPrevention.check3DClaimSize(player, side, side, height)) return;
        World world = chest.getWorld();
        int floor = GriefPrevention.playerClaimFloor(world);
        int bottom;
        try {
            bottom = ClaimDimensions.implicitBottom(chest.getY(), height, floor, GriefPrevention.getWorldMaxY(world) - 1, true);
        } catch (IllegalArgumentException e) {
            GriefPrevention.sendMessage(player, TextMode.Err, Messages.ClaimDimensionsOutOfBounds);
            return;
        }

        int minRadius = Math.max(height / 2, plugin.config_claims_automaticClaimsForNewPlayersRadiusMin);
        int available = data.getRemainingClaimBlocks();
        int perColumn = plugin.config_claims_use2DClaimBlockCostFor3DClaims ? 1 : height;
        int affordableSide = (int) Math.sqrt(Math.max(0, available) / perColumn);
        radius = Math.min(radius, (affordableSide - 1) / 2);
        CreateClaimResult result = null;
        for (; radius >= minRadius; radius--) {
            ClaimBounds bounds = ClaimBounds.rectangle(chest.getX() - radius, bottom, chest.getZ() - radius,
                    chest.getX() + radius, bottom + height - 1, chest.getZ() + radius);
            if (ClaimBlockCost.of(bounds, true, plugin.config_claims_use2DClaimBlockCostFor3DClaims) > available) break;
            result = dataStore.createClaim(world, bounds.minX(), bounds.maxX(), bounds.minY(), bounds.maxY(),
                    bounds.minZ(), bounds.maxZ(), player.getUniqueId(), null, null, player, true);
            if (result.succeeded || result.denialMessage != null) break;
        }
        if (result == null) {
            GriefPrevention.sendRateLimitedMessage(player, TextMode.Warn, Messages.NoEnoughBlocksForChestClaim);
        } else if (result.succeeded && result.claim != null) {
            GriefPrevention.sendMessage(player, TextMode.Success, Messages.AutomaticClaimNotification);
            BoundaryVisualization.visualizeClaim(player, result.claim, VisualizationType.forClaim(result.claim), chest);
        } else if (result.denialMessage != null) {
            GriefPrevention.sendMessage(player, TextMode.Err, result.denialMessage.get());
        } else {
            GriefPrevention.sendRateLimitedErrorMessage(player, Messages.AutomaticClaimOtherClaimTooClose);
            if (result.claim != null)
                BoundaryVisualization.visualizeClaim(player, result.claim, VisualizationType.CONFLICT_ZONE_3D, chest);
        }
    }

    //when a player changes the text of a sign...
    @EventHandler(ignoreCancelled = true)
    public void onSignChanged(SignChangeEvent event) {
        Player player = event.getPlayer();
        Block sign = event.getBlock();

        if (player == null || sign == null) return;

        Supplier<String> noBuildReason = ProtectionHelper.checkPermission(
            player,
            sign.getLocation(),
            GriefPrevention.instance.config_claims_signsRequireBuildTrust ? ClaimPermission.Build : ClaimPermission.Container,
            event
        );
        if (noBuildReason != null) {
            GriefPrevention.sendRateLimitedErrorMessage(player, noBuildReason.get());
            event.setCancelled(true);
            return;
        }

        //send sign content to online administrators
        if (!GriefPrevention.instance.config_signNotifications) return;

        StringBuilder lines = new StringBuilder(
            " placed a sign @ " + GriefPrevention.getfriendlyLocationString(event.getBlock().getLocation())
        );
        boolean notEmpty = false;
        for (int i = 0; i < event.getLines().length; i++) {
            String withoutSpaces = event.getLine(i).replace(" ", "");
            if (!withoutSpaces.isEmpty()) {
                notEmpty = true;
                lines.append("\n  ").append(event.getLine(i));
            }
        }

        String signMessage = lines.toString();

        //prevent signs with blocked IP addresses
        if (!player.hasPermission("griefprevention.spam") && GriefPrevention.instance.containsBlockedIP(signMessage)) {
            event.setCancelled(true);
            return;
        }

        // Check for and censor banned words in sign text
        if (!player.hasPermission("griefprevention.spam")) {
            PlayerEventHandler playerEventHandler = GriefPrevention.instance.playerEventHandler;
            WordFinder wordFinder = playerEventHandler.getBannedWordFinder();
            boolean modified = false;

            // Check each line for banned words
            for (int i = 0; i < event.getLines().length; i++) {
                String originalLine = event.getLine(i);
                if (originalLine == null || originalLine.isEmpty()) continue;

                String censoredLine = wordFinder.censor(originalLine);
                if (!originalLine.equals(censoredLine)) {
                    event.setLine(i, censoredLine);
                    modified = true;
                }
            }

            // Notify staff if sign was modified
            if (modified && GriefPrevention.instance.config_signNotifications) {
                String notifyMessage =
                    ChatColor.GRAY +
                    player.getName() +
                    " placed a sign with censored content at " +
                    GriefPrevention.getfriendlyLocationString(event.getBlock().getLocation());

                //noinspection null
                for (Player onlinePlayer : GriefPrevention.instance.getServer().getOnlinePlayers()) {
                    if (
                        onlinePlayer != null &&
                        onlinePlayer.hasPermission("griefprevention.eavesdrop.signs") &&
                        !onlinePlayer.equals(player)
                    ) {
                        onlinePlayer.sendMessage(notifyMessage);
                    }
                }

                // Log to console
                GriefPrevention.AddLogEntry(
                    player.getName() +
                        " placed a sign with censored content at " +
                        event.getBlock().getLocation().toString(),
                    CustomLogEntryTypes.AdminActivity,
                    false
                );
            }
        }

        //if not empty and wasn't the same as the last sign, log it and remember it for later
        //This has been temporarily removed since `signMessage` includes location, not just the message. Waste of memory IMO
        //if(notEmpty && (playerData.lastSignMessage == null || !playerData.lastSignMessage.equals(signMessage)))
        if (notEmpty) {
            GriefPrevention.AddLogEntry(player.getName() + lines.toString().replace("\n  ", ";"), null);
            PlayerEventHandler.makeSocialLogEntry(player.getName(), signMessage);
            //playerData.lastSignMessage = signMessage;

            if (!player.hasPermission("griefprevention.eavesdrop.signs")) {
                @SuppressWarnings("unchecked")
                Collection<Player> players = (Collection<Player>) GriefPrevention.instance
                    .getServer()
                    .getOnlinePlayers();
                for (Player otherPlayer : players) {
                    if (otherPlayer.hasPermission("griefprevention.eavesdrop.signs")) {
                        otherPlayer.sendMessage(ChatColor.GRAY + player.getName() + signMessage);
                    }
                }
            }
        }
    }

    //when a player places multiple blocks...
    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOWEST)
    public void onBlocksPlace(BlockMultiPlaceEvent placeEvent) {
        Player player = placeEvent.getPlayer();

        //don't track in worlds where claims are not enabled
        if (!GriefPrevention.instance.claimsEnabledForWorld(placeEvent.getBlock().getWorld())) return;

        //make sure the player is allowed to build at the location
        for (BlockState block : placeEvent.getReplacedBlockStates()) {
            Supplier<String> noBuildReason = ProtectionHelper.checkPermission(
                player,
                block.getLocation(),
                ClaimPermission.Build,
                placeEvent
            );
            if (noBuildReason != null) {
                GriefPrevention.sendRateLimitedErrorMessage(player, noBuildReason.get());
                placeEvent.setCancelled(true);
                return;
            }
        }
    }

    private boolean doesAllowFireProximityInWorld(World world) {
        if (GriefPrevention.instance.pvpRulesApply(world)) {
            return GriefPrevention.instance.config_pvp_allowFireNearPlayers;
        } else {
            return GriefPrevention.instance.config_pvp_allowFireNearPlayers_NonPvp;
        }
    }

    //when a player places a block...
    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOWEST)
    public void onBlockPlace(BlockPlaceEvent placeEvent) {
        Player player = placeEvent.getPlayer();
        Block block = placeEvent.getBlock();

        //FEATURE: limit fire placement, to prevent PvP-by-fire

        //if placed block is fire and pvp is off, apply rules for proximity to other players
        if (isFire(block.getType()) && !doesAllowFireProximityInWorld(block.getWorld())) {
            List<Player> players = block.getWorld().getPlayers();
            for (Player otherPlayer : players) {
                // Ignore players in creative or spectator mode to avoid users from checking if someone is spectating near them
                if (otherPlayer.getGameMode() == GameMode.CREATIVE || CompatUtil.isSpectator(otherPlayer)) {
                    continue;
                }

                Location location = otherPlayer.getLocation();
                if (
                    !otherPlayer.equals(player) &&
                    location.distanceSquared(block.getLocation()) < 9 &&
                    player.canSee(otherPlayer)
                ) {
                    GriefPrevention.sendRateLimitedErrorMessage(player, Messages.PlayerTooCloseForFire2);
                    placeEvent.setCancelled(true);
                    return;
                }
            }
        }

        //FEATURE: limit lava placement near claims when minimum distance is set
        if (block.getType() == Material.LAVA &&
            GriefPrevention.instance.config_claims_preventLavaPlaceNearClaims &&
            GriefPrevention.instance.config_claims_minimumDistance > 0) {
            Location loc = block.getLocation();
            int minDistance = GriefPrevention.instance.config_claims_minimumDistance;
            
            for (Claim claim : this.dataStore.claims) {
                if (!claim.inDataStore) continue;
                if (claim.parent != null) continue;
                if (!claim.getLesserBoundaryCorner().getWorld().equals(loc.getWorld())) continue;
                
                if (claim.isNear(loc, minDistance)) {
                    // Check if player has neighbor trust with this claim
                    UUID playerId = player.getUniqueId();
                    if (claim.getOwnerID() != null && claim.getOwnerID().equals(playerId)) {
                        continue; // Owner can place lava near their own claim
                    }
                    
                    if (!claim.hasNeighborTrust(playerId.toString())) {
                        GriefPrevention.sendRateLimitedErrorMessage(player, Messages.NoLavaNearClaim);
                        placeEvent.setCancelled(true);
                        return;
                    }
                }
            }
        }

        //don't track in worlds where claims are not enabled
        if (!GriefPrevention.instance.claimsEnabledForWorld(placeEvent.getBlock().getWorld())) return;

        //make sure the player is allowed to build at the location
        Supplier<String> noBuildReason = ProtectionHelper.checkPermission(
            player,
            block.getLocation(),
            ClaimPermission.Build,
            placeEvent
        );
        if (noBuildReason != null) {
            // Allow players with container trust to place books in lecterns
            PlayerData playerData = this.dataStore.getPlayerData(player.getUniqueId());
            Claim claim = this.dataStore.getClaimAt(block.getLocation(), true, playerData.lastClaim);
            if (
                CompatUtil.isMaterial(block.getType(), "LECTERN") &&
                CompatUtil.isMaterial(placeEvent.getBlockReplacedState().getType(), "LECTERN")
            ) {
                if (claim != null) {
                    playerData.lastClaim = claim;
                    Supplier<String> noContainerReason = claim.checkPermission(
                        player,
                        ClaimPermission.Container,
                        placeEvent
                    );
                    if (noContainerReason == null) return;

                    placeEvent.setCancelled(true);
                    GriefPrevention.sendRateLimitedErrorMessage(player, noContainerReason.get());
                    return;
                }
            }
            GriefPrevention.sendRateLimitedErrorMessage(player, noBuildReason.get());
            placeEvent.setCancelled(true);
            return;
        }

        //if the block is being placed within or under an existing claim
        PlayerData playerData = this.dataStore.getPlayerData(player.getUniqueId());
        Claim claim = this.dataStore.getClaimAt(block.getLocation(), true, playerData.lastClaim);

        // Before 1.13 adjacent chests always join. The only way to prevent a cross-claim
        // double chest is to reject the placement, since there is no SINGLE block state.
        Block otherHalf = LEGACY_CHESTS ? connectedChestNeighbor(block) : null;
        if (otherHalf != null && !sameClaimOwner(claim, dataStore.getClaimAt(otherHalf.getLocation(), true, claim))) {
            placeEvent.setCancelled(true);
            return;
        }
        denyConnectingDoubleChestsAcrossClaimBoundary(claim, block, player);

        if (claim != null) {
            playerData.lastClaim = claim;

            //warn about TNT not destroying claimed blocks (10 minute cooldown)

            Long now = null;
            if (
                block.getType() == Material.TNT &&
                !claim.areExplosivesAllowed &&
                (playerData.explosivesWarningTimestamp == null ||
                    (now = System.currentTimeMillis()) - playerData.explosivesWarningTimestamp > 600000)
            ) {
                if (now == null) now = System.currentTimeMillis();
                playerData.explosivesWarningTimestamp = now;

                GriefPrevention.sendMessage(player, TextMode.Warn, Messages.NoTNTDamageClaims);
                GriefPrevention.sendMessage(player, TextMode.Instr, Messages.ClaimExplosivesAdvertisement);
            }

            //if the player has permission for the claim and he's placing UNDER the claim
            if (
                block.getY() <= claim.lesserBoundaryCorner.getBlockY() &&
                claim.checkPermission(player, ClaimPermission.Build, placeEvent) == null
            ) {
                //extend the claim downward
                this.dataStore.extendClaim(
                    claim,
                    block.getY() - GriefPrevention.instance.config_claims_claimsExtendIntoGroundDistance
                );
            }

            //allow for a build warning in the future
            playerData.warnedAboutBuildingOutsideClaims = false;

            if (!player.hasPermission("griefprevention.adminclaims")
                    && GriefPrevention.instance.creativeRulesApply(block.getLocation())
                    && isActiveBlock(block)) {
                String reason = claim.allowMoreActiveBlocks();
                if (reason != null) {
                    GriefPrevention.sendRateLimitedErrorMessage(player, reason);
                    placeEvent.setCancelled(true);
                    return;
                }
            }
        }
        //FEATURE: automatically create a claim when a player who has no claims places a chest
        //otherwise if there's no claim, the player is placing a chest, and new player automatic claims are enabled
        else if (
            GriefPrevention.instance.config_claims_automaticClaimsForNewPlayersRadius > -1 &&
            player.hasPermission("griefprevention.createclaims") &&
            block.getType() == Material.CHEST
        ) {
            //if the chest is too deep underground, don't create the claim and explain why
            if (
                GriefPrevention.instance.config_claims_preventTheft &&
                block.getY() < GriefPrevention.instance.getMaxDepthForWorld(block.getWorld())
            ) {
                GriefPrevention.sendRateLimitedMessage(player, TextMode.Warn, Messages.TooDeepToClaim);
                return;
            }

            int radius = GriefPrevention.instance.config_claims_automaticClaimsForNewPlayersRadius;

            //if the player doesn't have any claims yet, automatically create a claim centered at the chest
            if (playerData.getClaims().isEmpty() && player.getGameMode() == GameMode.SURVIVAL) {
                if (GriefPrevention.instance.config_claims_require3DClaims) {
                    createAutomatic3DClaim(player, playerData, block, radius);
                }
                //radius == 0 means protect ONLY the chest
                else if (GriefPrevention.instance.config_claims_automaticClaimsForNewPlayersRadius == 0) {
                    this.dataStore.createClaim(
                        block.getWorld(),
                        block.getX(),
                        block.getX(),
                        block.getY(),
                        block.getY(),
                        block.getZ(),
                        block.getZ(),
                        player.getUniqueId(),
                        null,
                        null,
                        player
                    );
                    GriefPrevention.sendMessage(player, TextMode.Success, Messages.ChestClaimConfirmation);
                }
                //otherwise, create a claim in the area around the chest
                else {
                    //if failure due to insufficient claim blocks available
                    if (
                        playerData.getRemainingClaimBlocks() <
                        Math.pow(
                            1 + 2 * GriefPrevention.instance.config_claims_automaticClaimsForNewPlayersRadiusMin,
                            2
                        )
                    ) {
                        GriefPrevention.sendRateLimitedMessage(
                            player,
                            TextMode.Warn,
                            Messages.NoEnoughBlocksForChestClaim
                        );
                        return;
                    }

                    //as long as the automatic claim overlaps another existing claim, shrink it
                    //note that since the player had permission to place the chest, at the very least, the automatic claim will include the chest
                    CreateClaimResult result = null;
                    while (radius >= GriefPrevention.instance.config_claims_automaticClaimsForNewPlayersRadiusMin) {
                        int area = (radius * 2 + 1) * (radius * 2 + 1);
                        if (playerData.getRemainingClaimBlocks() >= area) {
                            result = this.dataStore.createClaim(
                                block.getWorld(),
                                block.getX() - radius,
                                block.getX() + radius,
                                block.getY() - GriefPrevention.instance.config_claims_claimsExtendIntoGroundDistance,
                                block.getY(),
                                block.getZ() - radius,
                                block.getZ() + radius,
                                player.getUniqueId(),
                                null,
                                null,
                                player
                            );

                            if (result.succeeded) break;
                        }

                        radius--;
                    }

                    if (result != null && result.claim != null) {
                        if (result.succeeded) {
                            //notify and explain to player
                            GriefPrevention.sendMessage(player, TextMode.Success, Messages.AutomaticClaimNotification);

                            //show the player the protected area
                            BoundaryVisualization.visualizeClaim(player, result.claim, VisualizationType.CLAIM, block);
                        } else {
                            //notify and explain to player
                            GriefPrevention.sendRateLimitedErrorMessage(
                                player,
                                Messages.AutomaticClaimOtherClaimTooClose
                            );

                            //show the player the protected area
                            BoundaryVisualization.visualizeClaim(
                                player,
                                result.claim,
                                VisualizationType.CONFLICT_ZONE,
                                block
                            );
                        }
                    }
                }

                GriefPrevention.sendMessage(
                    player,
                    TextMode.Instr,
                    Messages.SurvivalBasicsVideo2,
                    GriefPrevention.instance.dataStore.getMessage(player, Messages.SurvivalVideoURL)
                );
            }

            //check to see if this chest is in a claim, and warn when it isn't
            if (
                GriefPrevention.instance.config_claims_preventTheft &&
                this.dataStore.getClaimAt(block.getLocation(), false, playerData.lastClaim) == null
            ) {
                long now = System.currentTimeMillis();
                int cooldownMs = GriefPrevention.instance.config_claims_unprotectedChestWarningCooldownSeconds * 1000;
                int distance = GriefPrevention.instance.config_claims_unprotectedChestWarningDistance;
                Location lastLoc = playerData.lastUnprotectedChestWarningLocation;
                boolean shouldWarn = lastLoc == null
                        || now - playerData.lastUnprotectedChestWarningTime >= cooldownMs
                        || !lastLoc.getWorld().equals(block.getWorld())
                        || lastLoc.distanceSquared(block.getLocation()) >= distance * distance;
                if (shouldWarn) {
                    GriefPrevention.sendMessage(player, TextMode.Warn, Messages.UnprotectedChestWarning);
                    playerData.lastUnprotectedChestWarningTime = now;
                    playerData.lastUnprotectedChestWarningLocation = block.getLocation().clone();
                }
            }
        }
        //FEATURE: limit wilderness tree planting to grass, or dirt with more blocks beneath it
        else if (
            isSapling(block.getType()) &&
            GriefPrevention.instance.config_blockSkyTrees &&
            GriefPrevention.instance.claimsEnabledForWorld(player.getWorld())
        ) {
            Block earthBlock = placeEvent.getBlockAgainst();
            // The sapling is placed against ground, so this is the grass *block* (GRASS pre-1.13,
            // GRASS_BLOCK after). SHORT_GRASS is the plant and also doesn't exist before 1.20.3.
            if (!CompatUtil.isGrassBlock(earthBlock.getType())) {
                if (
                    earthBlock.getRelative(BlockFace.DOWN).getType() == Material.AIR ||
                    earthBlock.getRelative(BlockFace.DOWN).getRelative(BlockFace.DOWN).getType() == Material.AIR
                ) {
                    placeEvent.setCancelled(true);
                }
            }
        }
        //FEATURE: warn players when they're placing non-trash blocks outside of their claimed areas
        else if (
            !TRASH_BLOCKS.contains(block.getType()) &&
            GriefPrevention.instance.claimsEnabledForWorld(block.getWorld()) &&
            !playerData.warnedAboutBuildingOutsideClaims &&
            !player.hasPermission("griefprevention.adminclaims") &&
            player.hasPermission("griefprevention.createclaims")
        ) {
            Claim nearbyClaim = playerData.lastClaim;
            if (nearbyClaim != null && (!nearbyClaim.inDataStore || !nearbyClaim.isNear(player.getLocation(), 15))) {
                nearbyClaim = null;
            }
            if (nearbyClaim != null || playerData.getClaims().isEmpty()) {
                Long now = null;
                if (
                    playerData.buildWarningTimestamp == null ||
                    (now = System.currentTimeMillis()) - playerData.buildWarningTimestamp > 600000 //10 minute cooldown
                ) {
                    GriefPrevention.sendMessage(player, TextMode.Warn, Messages.BuildingOutsideClaims);
                    playerData.warnedAboutBuildingOutsideClaims = true;

                    if (now == null) now = System.currentTimeMillis();
                    playerData.buildWarningTimestamp = now;

                    if (playerData.getClaims().size() < 2) {
                        GriefPrevention.sendMessage(
                            player,
                            TextMode.Instr,
                            Messages.SurvivalBasicsVideo2,
                            GriefPrevention.instance.dataStore.getMessage(player, Messages.SurvivalVideoURL)
                        );
                    }

                    if (nearbyClaim != null) {
                        BoundaryVisualization.visualizeClaim(player, nearbyClaim, VisualizationType.CLAIM, block);
                    }
                }
            }
        }

        //warn players when they place TNT above sea level, since it doesn't destroy blocks there
        //rate-limited to once per 10 seconds per player to avoid chat spam during map-art / large
        //TNT placement sessions. See upstream GriefPrevention/GriefPrevention#2586.
        if (
            GriefPrevention.instance.config_blockSurfaceOtherExplosions &&
            block.getType() == Material.TNT &&
            block.getWorld().getEnvironment() != Environment.NETHER &&
            block.getY() > GriefPrevention.instance.getSeaLevel(block.getWorld()) - 5 &&
            claim == null
        ) {
            long now = System.currentTimeMillis();
            if (
                playerData.tntAboveSeaLevelWarningTimestamp == null ||
                now - playerData.tntAboveSeaLevelWarningTimestamp > 10_000L
            ) {
                playerData.tntAboveSeaLevelWarningTimestamp = now;
                GriefPrevention.sendMessage(player, TextMode.Warn, Messages.NoTNTDamageAboveSeaLevel);
            }
        }

        //warn players about disabled pistons outside of land claims
        if (
            GriefPrevention.instance.config_pistonMovement == PistonMode.CLAIMS_ONLY &&
            (block.getType() == MaterialCompat.PISTON() || block.getType() == MaterialCompat.STICKY_PISTON()) &&
            claim == null
        ) {
            GriefPrevention.sendRateLimitedMessage(player, TextMode.Warn, Messages.NoPistonsOutsideClaims);
        }
    }

    private static final BlockFace[] HORIZONTAL_DIRECTIONS = new BlockFace[] {
        BlockFace.NORTH,
        BlockFace.EAST,
        BlockFace.SOUTH,
        BlockFace.WEST,
    };

    private static final boolean LEGACY_CHESTS = !CompatUtil.classExists("org.bukkit.block.data.BlockData");

    static @Nullable Block connectedChestNeighbor(Block block) {
        Material type = block.getType();
        if (type != Material.CHEST && type != Material.TRAPPED_CHEST) return null;
        if (!LEGACY_CHESTS) {
            // Adjacent modern chests can be separate. Follow only the connected side.
            String side = BlockDataCompat.getChestTypeName(block);
            if (side == null || "SINGLE".equals(side)) return null;
            BlockFace face = getConnectedFace(side, BlockDataCompat.getChestFacing(block));
            if (face == null) return null;
            Block adjacent = block.getRelative(face);
            return adjacent.getType() == type ? adjacent : null;
        }
        for (BlockFace face : HORIZONTAL_DIRECTIONS) {
            Block adjacent = block.getRelative(face);
            if (adjacent.getType() == type) return adjacent;
        }
        return null;
    }

    private void denyConnectingDoubleChestsAcrossClaimBoundary(Claim claim, Block block, Player player) {
        if (!BlockDataCompat.isModernChest(block)) return;

        String connectedType = BlockDataCompat.getChestTypeName(block);
        if (connectedType == null) return;

        BlockFace connectedFace = getConnectedFace(connectedType, BlockDataCompat.getChestFacing(block));
        boolean connectedToDeniedSide = false;

        if (connectedFace != null) {
            Block connectedBlock = block.getRelative(connectedFace);
            if (BlockDataCompat.isModernChest(connectedBlock) && block.getType() == connectedBlock.getType()) {
                Claim connectedClaim = this.dataStore.getClaimAt(connectedBlock.getLocation(), true, claim);
                if (sameClaimOwner(claim, connectedClaim)) return;
                connectedToDeniedSide = true;
            }
        }

        BlockFace allowedFace = findSingleChestConnectionFace(claim, block, connectedFace, true);
        BlockFace deniedFace = findSingleChestConnectionFace(claim, block, connectedFace, false);

        if (!connectedToDeniedSide && deniedFace == null) return;

        if (allowedFace != null) {
            if (connectedToDeniedSide) {
                Block oldConnectedBlock = block.getRelative(connectedFace);
                if (BlockDataCompat.isModernChest(oldConnectedBlock) && block.getType() == oldConnectedBlock.getType()) {
                    BlockDataCompat.setChestType(oldConnectedBlock, "SINGLE");
                    player.sendBlockChange(oldConnectedBlock.getLocation(), oldConnectedBlock.getBlockData());
                }
            }

            BlockDataCompat.setChestType(block, "SINGLE");

            Block allowedBlock = block.getRelative(allowedFace);
            if (BlockDataCompat.isModernChest(allowedBlock) &&
                block.getType() == allowedBlock.getType() &&
                canNaturallyConnectChests(block, allowedBlock, allowedFace)) {
                connectDoubleChest(block, allowedBlock, allowedFace, player);
            }
            return;
        }

        if (connectedToDeniedSide) {
            Block connectedBlock = block.getRelative(connectedFace);
            if (!BlockDataCompat.isModernChest(connectedBlock) || block.getType() != connectedBlock.getType()) return;

            BlockDataCompat.setChestType(block, "SINGLE");
            BlockDataCompat.setChestType(connectedBlock, "SINGLE");
            player.sendBlockChange(connectedBlock.getLocation(), connectedBlock.getBlockData());
        }
    }

    private @Nullable BlockFace findSingleChestConnectionFace(Claim claim, Block block,
                                                              @Nullable BlockFace ignoredFace, boolean allowed) {
        for (BlockFace face : HORIZONTAL_DIRECTIONS) {
            if (face == ignoredFace) continue;
            if (!isValidChestConnectionFace(block, face)) continue;

            Block relative = block.getRelative(face);
            if (!BlockDataCompat.isModernChest(relative)) continue;
            if (block.getType() != relative.getType()) continue;
            if (!BlockDataCompat.isChestTypeSingle(relative)) continue;
            if (!canNaturallyConnectChests(block, relative, face)) continue;

            Claim relativeClaim = this.dataStore.getClaimAt(relative.getLocation(), true, claim);
            boolean sameOwner = sameClaimOwner(claim, relativeClaim);

            if (sameOwner == allowed) return face;
        }
        return null;
    }

    private boolean isValidChestConnectionFace(Block block, BlockFace face) {
        BlockFace facing = BlockDataCompat.getChestFacing(block);
        if (facing == null) return false;
        return face == rotateClockwise(facing) || face == rotateCounterClockwise(facing);
    }

    private boolean canNaturallyConnectChests(Block placedBlock, Block relativeBlock, BlockFace relativeFace) {
        BlockFace placedFacing = BlockDataCompat.getChestFacing(placedBlock);
        BlockFace relativeFacing = BlockDataCompat.getChestFacing(relativeBlock);
        if (placedFacing == null || relativeFacing == null) return false;
        if (placedFacing != relativeFacing) return false;
        return isValidChestConnectionFace(placedBlock, relativeFace) &&
               isValidChestConnectionFace(relativeBlock, relativeFace.getOppositeFace());
    }

    private void connectDoubleChest(Block placedBlock, Block relativeBlock, BlockFace relativeFace, Player player) {
        BlockFace facing = BlockDataCompat.getChestFacing(placedBlock);
        BlockFace relativeFacing = BlockDataCompat.getChestFacing(relativeBlock);
        if (facing == null || relativeFacing == null) return;

        if (facing != relativeFacing) return;
        if (!canNaturallyConnectChests(placedBlock, relativeBlock, relativeFace)) return;

        String placedType = getChestTypeForConnection(facing, relativeFace);
        String relativeType = getChestTypeForConnection(facing, relativeFace.getOppositeFace());

        if ("SINGLE".equals(placedType) || "SINGLE".equals(relativeType)) return;

        BlockDataCompat.setChestType(placedBlock, placedType);
        BlockDataCompat.setChestType(relativeBlock, relativeType);

        player.sendBlockChange(relativeBlock.getLocation(), relativeBlock.getBlockData());
    }

    private static @Nullable BlockFace getConnectedFace(String type, @Nullable BlockFace facing) {
        if (facing == null) return null;
        if ("LEFT".equals(type)) return rotateClockwise(facing);
        if ("RIGHT".equals(type)) return rotateCounterClockwise(facing);
        return null;
    }

    private String getChestTypeForConnection(BlockFace facing, BlockFace connectedFace) {
        if (connectedFace == rotateClockwise(facing)) return "LEFT";
        if (connectedFace == rotateCounterClockwise(facing)) return "RIGHT";
        return "SINGLE";
    }

    private static BlockFace rotateClockwise(BlockFace face) {
        if (face == BlockFace.NORTH) return BlockFace.EAST;
        if (face == BlockFace.EAST) return BlockFace.SOUTH;
        if (face == BlockFace.SOUTH) return BlockFace.WEST;
        if (face == BlockFace.WEST) return BlockFace.NORTH;
        return face;
    }

    private static BlockFace rotateCounterClockwise(BlockFace face) {
        if (face == BlockFace.NORTH) return BlockFace.WEST;
        if (face == BlockFace.WEST) return BlockFace.SOUTH;
        if (face == BlockFace.SOUTH) return BlockFace.EAST;
        if (face == BlockFace.EAST) return BlockFace.NORTH;
        return face;
    }

    private boolean sameClaimOwner(Claim first, Claim second) {
        if (first == null || second == null) return first == second;
        return Objects.equals(first.getOwnerID(), second.getOwnerID());
    }

    // Prevent pistons pushing blocks into or out of claims.
    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOWEST)
    public void onBlockPistonExtend(BlockPistonExtendEvent event) {
        onPistonEvent(event, event.getBlocks(), event.getDirection(), false);
    }

    // Prevent pistons pulling blocks into or out of claims.
    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOWEST)
    public void onBlockPistonRetract(BlockPistonRetractEvent event) {
        List<Block> blocks;
        BlockFace direction = event.getDirection();
        try {
            blocks = event.getBlocks();
        } catch (NoSuchMethodError e) {
            // Before slime blocks, only the single block two spaces in front could be pulled.
            // 1.7 reports the piston's facing, not the direction this block travels.
            Block source = event.getBlock().getRelative(direction, 2);
            blocks = event.isSticky() && !source.isEmpty() ? Collections.singletonList(source) : Collections.emptyList();
            direction = direction.getOppositeFace();
        }
        onPistonEvent(event, blocks, direction, true);
    }

    // Handle piston push and pulls.
    private void onPistonEvent(BlockPistonEvent event, List<Block> blocks, BlockFace direction, boolean isRetract) {
        PistonMode pistonMode = GriefPrevention.instance.config_pistonMovement;
        // Return if piston movements are ignored.
        if (pistonMode == PistonMode.IGNORED) return;

        // Don't check in worlds where claims are not enabled.
        if (!GriefPrevention.instance.claimsEnabledForWorld(event.getBlock().getWorld())) return;

        Block pistonBlock = event.getBlock();
        Claim pistonClaim = this.dataStore.getClaimAt(
            pistonBlock.getLocation(),
            false,
            // IMPORTANT: Always resolve the most specific claim (include subclaims) so piston in a subclaim
            // uses that subclaim as its initiatingClaim. This avoids false conflicts in 2D subclaims.
            false,
            null
        );

        // A claim is required, but the piston is not inside a claim.
        if (pistonClaim == null && pistonMode == PistonMode.CLAIMS_ONLY) {
            event.setCancelled(true);
            return;
        }

        // If no blocks are moving, quickly check if another claim's boundaries are violated.
        if (blocks.isEmpty()) {
            // No block and retraction is always safe.
            if (isRetract) return;

            Block invadedBlock = pistonBlock.getRelative(direction);
            // IMPORTANT: Do not ignore subdivisions here; we need the most specific claim (including 2D/3D subclaims).
            Claim invadedClaim = this.dataStore.getClaimAt(invadedBlock.getLocation(), false, false, pistonClaim);

            // For EVERYWHERE/EVERYWHERE_SIMPLE, cancel only when entering a different claim tree (different root).
            // Allow within same parent/subclaim tree and into wilderness.
            Claim rootPiston = rootOf(pistonClaim);
            Claim rootInvaded = rootOf(invadedClaim);
            if (
                invadedClaim != null && (rootPiston == null || !Objects.equals(rootPiston.getID(), rootInvaded.getID()))
            ) {
                event.setCancelled(true);
                // Notify the invaded claim's owner (external - piston trying to enter their claim)
                ClaimBoundaryViolationTracker.getInstance().trackPistonViolation(
                    invadedClaim.getOwnerID(),
                    invadedBlock.getLocation(),
                    ClaimBoundaryViolationTracker.ViolationDirection.EXTERNAL
                );
            }

            return;
        }

        // Create bounding box for moved blocks.
        BoundingBox movedBlocks = BoundingBox.ofBlocks(blocks);
        // Expand to include invaded zone.
        movedBlocks.resize(direction, 1);
        Set<Block> affectedBlocks = getAffectedPistonBlocks(blocks, direction);

        if (pistonClaim != null) {
            // If blocks are all inside the same claim as the piston, allow.
            if (claimContainsAllBlocks(pistonClaim, affectedBlocks)) return;

            /*
             * In claims-only mode, all moved blocks must be inside of the owning claim.
             * From BigScary:
             *  - Could push into another land claim, don't want to spend CPU checking for that
             *  - Push ice out, place torch, get water outside the claim
             */
            if (pistonMode == PistonMode.CLAIMS_ONLY) {
                event.setCancelled(true);
                // Notify the claim owner that their piston tried to push blocks outside their claim (internal)
                ClaimBoundaryViolationTracker.getInstance().trackPistonViolation(
                    pistonClaim.getOwnerID(),
                    pistonBlock.getRelative(direction).getLocation(),
                    ClaimBoundaryViolationTracker.ViolationDirection.INTERNAL
                );
                return;
            }
        }

        // A downward push or upward pull can cross the ceiling of a stacked claim.
        BiPredicate<Claim, BoundingBox> intersectionHandler;
        if (pistonMode == PistonMode.EVERYWHERE_SIMPLE) {
            // Fast mode: Bounding box intersection always causes a conflict, even if blocks do not conflict.
            intersectionHandler = denyOtherOwnerIntersection(pistonClaim, affectedBlocks);

            // Check conflicts and notify invaded claim owners (external - into their claim)
            if (
                boxConflictsWithClaims(pistonBlock.getWorld(), movedBlocks, pistonClaim, intersectionHandler, claim ->
                    ClaimBoundaryViolationTracker.getInstance().trackPistonViolation(
                        claim.getOwnerID(),
                        pistonBlock.getLocation(),
                        ClaimBoundaryViolationTracker.ViolationDirection.EXTERNAL
                    )
                )
            ) {
                event.setCancelled(true);
            }
        } else {
            // Precise mode: Bounding box intersection may not yield a conflict. Individual blocks must be considered.
            intersectionHandler = precisePistonIntersection(pistonBlock, pistonClaim, affectedBlocks, event);

            if (boxConflictsWithClaims(pistonBlock.getWorld(), movedBlocks, pistonClaim, intersectionHandler)) {
                event.setCancelled(true);
            }
        }
    }

    /**
     * Check if claims conflict with a given BoundingBox.
     *
     * @param world the world
     * @param boundingBox the area that may intersect a claim
     * @param initiatingClaim the claim from which the action was initiated
     * @param precisePredicate a more accurate measure determining if a conflict actually occurs
     * @return true if a claim is determined to be intersecting with the bounding box
     */
    private boolean boxConflictsWithClaims(
        @NotNull World world,
        @NotNull BoundingBox boundingBox,
        @Nullable Claim initiatingClaim,
        @NotNull BiPredicate<@NotNull Claim, @NotNull BoundingBox> precisePredicate
    ) {
        return boxConflictsWithClaims(world, boundingBox, initiatingClaim, precisePredicate, null);
    }

    /**
     * Check if claims conflict with a given BoundingBox, with optional notification.
     *
     * @param world the world
     * @param boundingBox the area that may intersect a claim
     * @param initiatingClaim the claim from which the action was initiated
     * @param precisePredicate a more accurate measure determining if a conflict actually occurs
     * @param violationNotifier a consumer to notify when a conflict is detected (may be null)
     * @return true if a claim is determined to be intersecting with the bounding box
     */
    private boolean boxConflictsWithClaims(
        @NotNull World world,
        @NotNull BoundingBox boundingBox,
        @Nullable Claim initiatingClaim,
        @NotNull BiPredicate<@NotNull Claim, @NotNull BoundingBox> precisePredicate,
        @Nullable java.util.function.Consumer<Claim> violationNotifier
    ) {
        // Check potentially intersecting claims from chunks interacted with.
        Set<Claim> chunkClaims = dataStore.getChunkClaims(world, boundingBox);
        if (initiatingClaim != null) {
            chunkClaims.remove(initiatingClaim);
        }

        for (Claim claim : chunkClaims) {
            BoundingBox claimBoundingBox = new BoundingBox(claim);

            // Ensure claim intersects with block bounding box.
            if (!claimBoundingBox.intersects(boundingBox)) continue;

            // Check child subdivisions FIRST (they take precedence over the parent).
            // This ensures players trusted in subdivisions can act there even if not trusted in the parent.
            boolean coveredByGrantingChild = false;
            if (!claim.children.isEmpty()) {
                for (Claim child : claim.children) {
                    if (!child.inDataStore) continue;
                    // Skip the initiating child claim to avoid redundant self-conflict checks.
                    if (initiatingClaim != null && Objects.equals(child.getID(), initiatingClaim.getID())) continue;
                    BoundingBox childBox = new BoundingBox(child);
                    if (!childBox.intersects(boundingBox)) continue;

                    // Child intersects - check permission
                    if (precisePredicate.test(child, childBox)) {
                        // Child denies permission - this is a conflict
                        if (violationNotifier != null) violationNotifier.accept(child);
                        return true;
                    } else {
                        // Child grants permission - this area is covered by the subdivision
                        coveredByGrantingChild = true;
                    }
                }
            }

            // If any child granted permission for the affected area, skip the parent check.
            // The subdivision's permission takes precedence over the parent claim.
            if (coveredByGrantingChild) continue;

            // No intersecting children granted permission - check the parent claim.
            if (precisePredicate.test(claim, claimBoundingBox)) {
                if (violationNotifier != null) violationNotifier.accept(claim);
                return true;
            }
        }

        return false;
    }

    /**
     * Any conflict with another user's claim is a conflict.
     *
     * @param initiatingClaim the claim from which the move was initiated
     * @return a {@link BiPredicate} accepting a {@link Claim} and {@link BoundingBox}
     */
    private @NotNull BiPredicate<@NotNull Claim, @NotNull BoundingBox> denyOtherOwnerIntersection(
        @Nullable Claim initiatingClaim,
        @NotNull Collection<@NotNull Block> affectedBlocks
    ) {
        return (claim, claimBoundingBox) -> {
            if (containsNone(claim, affectedBlocks)) return false;

            // Deny when the root claim (parent tree) differs.
            Claim rootInit = rootOf(initiatingClaim);
            Claim rootOther = rootOf(claim);
            return rootInit == null || rootOther == null || !Objects.equals(rootInit.getID(), rootOther.getID());
        };
    }

    private @NotNull BiPredicate<@NotNull Claim, @NotNull BoundingBox> denyOtherOwnerIntersection(
        @Nullable Claim initiatingClaim
    ) {
        return (claim, claimBoundingBox) -> {
            Claim rootInit = rootOf(initiatingClaim);
            Claim rootOther = rootOf(claim);
            return rootInit == null || rootOther == null || !Objects.equals(rootInit.getID(), rootOther.getID());
        };
    }

    /**
     * Precise mode: Individual blocks are considered when determining if a conflict occurs.
     *
     * @param pistonBlock the piston block
     * @param pistonClaim the claim that the piston is in
     * @param blocks the affected blocks
     * @param event the event
     * @return a {@link BiPredicate} accepting a {@link Claim} and {@link BoundingBox}
     */
    private @NotNull BiPredicate<@NotNull Claim, @NotNull BoundingBox> precisePistonIntersection(
        @NotNull Block pistonBlock,
        @Nullable Claim pistonClaim,
        @NotNull Collection<@NotNull Block> checkBlocks,
        @NotNull BlockPistonEvent event
    ) {
        return (claim, claimBoundingBox) -> {
            // Ensure that the claim contains an affected block.
            if (containsNone(claim, checkBlocks)) return false;

            // If pushing this block will cross into a different claim tree, "explode" the piston for performance reasons.
            Claim rootPiston = rootOf(pistonClaim);
            Claim rootOther = rootOf(claim);
            if (rootPiston == null || rootOther == null || !Objects.equals(rootPiston.getID(), rootOther.getID())) {
                // Notify the invaded claim's owner (external - piston trying to enter their claim)
                ClaimBoundaryViolationTracker.getInstance().trackPistonViolation(
                    claim.getOwnerID(),
                    pistonBlock.getLocation(),
                    ClaimBoundaryViolationTracker.ViolationDirection.EXTERNAL
                );

                if (GriefPrevention.instance.config_pistonExplosionSound) {
                    CompatUtil.createExplosion(
                        pistonBlock.getWorld(),
                        pistonBlock.getLocation(),
                        0,
                        false,
                        false
                    );
                }

                // Notify the nearest nearby player with build permission in the piston's claim,
                // and visualize the blocking claim boundary so they know what stopped it.
                Location pistonCenter = pistonBlock.getLocation().add(0.5, 0.5, 0.5);
                final Claim blockingClaim = claim;
                @SuppressWarnings("null")
                Optional<? extends Player> nearestPlayer = Bukkit.getOnlinePlayers()
                    .stream()
                    .filter(p -> p.getWorld() == pistonBlock.getWorld())
                    .filter(p ->
                        pistonClaim == null
                            ? p.getLocation().distanceSquared(pistonCenter) < 32 * 32
                            : pistonClaim.checkPermission(p, ClaimPermission.Build, null) == null
                    )
                    .min(java.util.Comparator.comparingDouble(p -> p.getLocation().distanceSquared(pistonCenter)));
                nearestPlayer.ifPresent(p -> {
                    GriefPrevention.sendMessage(
                        p,
                        TextMode.Warn,
                        Messages.PistonExploded,
                        String.format("%d, %d, %d", pistonBlock.getX(), pistonBlock.getY(), pistonBlock.getZ()),
                        GriefPrevention.getfriendlyLocationString(blockingClaim.getLesserBoundaryCorner())
                    );
                    BoundaryVisualization.visualizeClaim(p, blockingClaim, VisualizationType.CONFLICT_ZONE);
                });

                pistonBlock
                    .getWorld()
                    .dropItem(
                        pistonBlock.getLocation(),
                        new ItemStack(event.isSticky() ? MaterialCompat.STICKY_PISTON() : MaterialCompat.PISTON())
                    );
                pistonBlock.setType(Material.AIR);
                return true;
            }

            // Otherwise, proceed to next claim.
            return false;
        };
    }

    private @NotNull Set<Block> getAffectedPistonBlocks(
        @NotNull Collection<@NotNull Block> blocks,
        @NotNull BlockFace direction
    ) {
        HashSet<Block> affectedBlocks = new HashSet<>(blocks);
        for (Block block : blocks) {
            if (block.getPistonMoveReaction() != PistonMoveReaction.BREAK) {
                affectedBlocks.add(block.getRelative(direction));
            }
        }

        return affectedBlocks;
    }

    private boolean claimContainsAllBlocks(@NotNull Claim claim, @NotNull Collection<@NotNull Block> blocks) {
        for (Block block : blocks) {
            if (!claim.contains(block.getLocation(), false, false)) {
                return false;
            }
        }

        return true;
    }

    private boolean containsNone(@NotNull Claim claim, @NotNull Collection<@NotNull Block> blocks) {
        for (Block block : blocks) {
            if (claim.contains(block.getLocation(), false, false)) {
                return false;
            }
        }

        return true;
    }

    @SuppressWarnings("unused")
    private boolean containsNone(@NotNull BoundingBox boundingBox, @NotNull Collection<@NotNull Block> blocks) {
        for (Block block : blocks) {
            if (boundingBox.contains(block)) {
                return false;
            }
        }

        return true;
    }

    private static @Nullable Claim rootOf(@Nullable Claim claim) {
        if (claim == null) return null;
        Claim c = claim;
        while (c.parent != null) c = c.parent;
        return c;
    }

    //blocks are ignited ONLY by flint and steel (not by being near lava, open flames, etc), unless configured otherwise
    @EventHandler(priority = EventPriority.LOWEST)
    public void onBlockIgnite(BlockIgniteEvent igniteEvent) {
        //don't track in worlds where claims are not enabled
        if (!GriefPrevention.instance.claimsEnabledForWorld(igniteEvent.getBlock().getWorld())) return;

        // Stationary lava can set fire directly, without a subsequent BlockSpreadEvent.
        if (igniteEvent.getCause() == IgniteCause.LAVA) {
            if (!canSpread(igniteEvent.getIgnitingBlock(), igniteEvent.getBlock(), true)) {
                igniteEvent.setCancelled(true);
            }
            return;
        }

        if (
            igniteEvent.getCause() == IgniteCause.LIGHTNING &&
            GriefPrevention.instance.dataStore.getClaimAt(igniteEvent.getIgnitingEntity().getLocation(), false, null) !=
                null
        ) {
            igniteEvent.setCancelled(true); //BlockIgniteEvent is called before LightningStrikeEvent. See #532. However, see #1125 for further discussion on detecting trident-caused lightning.
        }

        // If a fire is started by a fireball from a dispenser, allow it if the dispenser is in the same claim.
        if (igniteEvent.getCause() == IgniteCause.FIREBALL && igniteEvent.getIgnitingEntity() instanceof Fireball) {
            ProjectileSource shooter = ((Fireball) igniteEvent.getIgnitingEntity()).getShooter();
            if (shooter instanceof BlockProjectileSource) {
                Claim claim = GriefPrevention.instance.dataStore.getClaimAt(
                    igniteEvent.getBlock().getLocation(),
                    false,
                    null
                );
                if (
                    claim != null &&
                    GriefPrevention.instance.dataStore.getClaimAt(
                        ((BlockProjectileSource) shooter).getBlock().getLocation(),
                        false,
                        claim
                    ) == claim
                ) {
                    return;
                }
            }
        }

        // Arrow ignition.
        boolean isArrowCause = CompatUtil.isArrowIgniteCause(igniteEvent.getCause());
        if (isArrowCause && igniteEvent.getIgnitingEntity() != null) {
            // Arrows shot by players may return the shooter, not the arrow.
            if (igniteEvent.getIgnitingEntity() instanceof Player) {
                Player player = (Player) igniteEvent.getIgnitingEntity();
                BlockBreakEvent breakEvent = new BlockBreakEvent(igniteEvent.getBlock(), player);
                onBlockBreak(breakEvent);
                if (breakEvent.isCancelled()) {
                    igniteEvent.setCancelled(true);
                }
                return;
            }
            // Flammable lightable blocks do not fire EntityChangeBlockEvent when igniting.
            EntityChangeBlockEvent changeBlockEvent = BlockDataCompat.createLitChangeBlockEvent(
                igniteEvent.getIgnitingEntity(),
                igniteEvent.getBlock()
            );
            if (changeBlockEvent != null) {
                // Call event.
                GriefPrevention.instance.entityEventHandler.onEntityChangeBLock(changeBlockEvent);

                // Respect event result.
                if (changeBlockEvent.isCancelled()) {
                    igniteEvent.setCancelled(true);
                }
            }
            return;
        }

        if (
            !GriefPrevention.instance.config_fireSpreads &&
            igniteEvent.getCause() != IgniteCause.FLINT_AND_STEEL &&
            igniteEvent.getCause() != IgniteCause.LIGHTNING &&
            igniteEvent.getCause() != IgniteCause.FIREBALL
        ) {
            igniteEvent.setCancelled(true);
        }
    }

    @SuppressWarnings("null")
    <T extends Event & Cancellable> void onMultiBlockGrow(
        @Nullable Player player,
        @NotNull Block source,
        @NotNull Collection<BlockState> states,
        @NotNull T event,
        @NotNull Consumer<Claim> cancelSourceConsumer
    ) {
        Claim sourceClaim = null;
        BoundingBox box = BoundingBox.ofStates(states);
        BiPredicate<@NotNull Claim, @NotNull BoundingBox> conflictCheck;
        if (player != null) {
            // If a player is present, check their permission in affected claims.
            conflictCheck = (claim, boundingBox) -> {
                Supplier<String> supplier = claim.checkPermission(player, ClaimPermission.Build, event);
                if (supplier != null) {
                    // Warn when denied access to a claim.
                    GriefPrevention.sendRateLimitedErrorMessage(player, supplier.get());
                    return true;
                }
                return false;
            };
        } else {
            // If no player is present (dispenser, natural growth, etc.), use owner comparison.
            sourceClaim = this.dataStore.getClaimAt(source.getLocation(), false, false, null);
            conflictCheck = denyOtherOwnerIntersection(sourceClaim);
        }

        if (boxConflictsWithClaims(source.getWorld(), box, sourceClaim, conflictCheck)) {
            event.setCancelled(true);
            cancelSourceConsumer.accept(sourceClaim);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onTreeGrow(@NotNull StructureGrowEvent event) {
        // Only take these potentially expensive steps if configured to do so.
        if (!GriefPrevention.instance.config_limitTreeGrowth) return;

        // Don't track in worlds where claims are not enabled.
        if (!GriefPrevention.instance.claimsEnabledForWorld(event.getWorld())) return;

        Block source = event.getLocation().getBlock();
        onMultiBlockGrow(
            event.getPlayer(),
            source,
            event.getBlocks(),
            event,
            // Break the initiator to prevent repeat checks. As these are saplings, chorus flowers, etc. no special
            // tool should be required to return the sapling in the event that this is unintentional grief.
            sourceClaim -> source.breakNaturally()
        );
    }

    private Claim lastBlockSpreadClaim = null;

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBlockSpread(@NotNull BlockSpreadEvent spreadEvent) {
        // Don't track in worlds where claims are not enabled.
        if (!GriefPrevention.instance.claimsEnabledForWorld(spreadEvent.getBlock().getWorld())) return;

        Material newType = spreadEvent.getNewState().getType();
        // Ignore grass growth. Grass is inoffensive and causes the majority of normal spread events.
        boolean isGrassBlock = false;
        try {
            Material grassBlock = Material.valueOf("GRASS_BLOCK");
            isGrassBlock = newType == grassBlock;
        } catch (IllegalArgumentException e) {
            // 1.8.8: GRASS_BLOCK doesn't exist, check for GRASS instead
            try {
                Material grass = Material.valueOf("GRASS");
                isGrassBlock = newType == grass;
            } catch (IllegalArgumentException e2) {
                // Neither exists, not a grass block
            }
        }
        if (isGrassBlock) return;

        // Check for fire against new state so that we catch more edge cases with unexpected world modifications.
        // Note that soul fire does not spread.
        boolean isFire = newType == Material.FIRE;

        if (!isFire && !CompatUtil.isMaterial(newType, "SCULK_VEIN") && !CompatUtil.isMaterial(newType, "MOSS_BLOCK")) {
            return;
        }
        if (!canSpread(spreadEvent.getSource(), spreadEvent.getBlock(), isFire)) {
            if (isFire) extinguishFiniteFire(spreadEvent.getSource());
            spreadEvent.setCancelled(true);
        }
    }

    private boolean canSpread(@Nullable Block source, @NotNull Block target, boolean fire) {
        if (fire && !GriefPrevention.instance.config_fireSpreads) return false;

        Claim spreadTo = this.dataStore.getClaimAt(target.getLocation(), false, true, lastBlockSpreadClaim);
        if (spreadTo == null) return true;
        lastBlockSpreadClaim = spreadTo;

        if (source == null || (fire && !GriefPrevention.instance.config_claims_firespreads)) return false;
        Claim spreadFrom = this.dataStore.getClaimAt(source.getLocation(), false, true, spreadTo);
        return spreadFrom != null && Objects.equals(spreadTo.getOwnerID(), spreadFrom.getOwnerID());
    }

    private void extinguishFiniteFire(@NotNull Block fire) {
        if (fire.getType() != Material.FIRE) return;

        Block underBlock = fire.getRelative(BlockFace.DOWN);
        String infiniburnTag;
        switch (fire.getWorld().getEnvironment()) {
            case NETHER:
                infiniburnTag = "INFINIBURN_NETHER";
                break;
            case THE_END:
                infiniburnTag = "INFINIBURN_END";
                break;
            default:
                infiniburnTag = "INFINIBURN_OVERWORLD";
                break;
        }

        if (
            !MaterialTagCompat.isTagged(infiniburnTag, underBlock.getType()) &&
            !INFINIBURN_FALLBACK_BLOCKS.contains(underBlock.getType())
        ) {
            fire.setType(Material.AIR);
        }
    }

    //blocks are not destroyed by fire, unless configured to do so
    @EventHandler(priority = EventPriority.LOWEST)
    public void onBlockBurn(@NotNull BlockBurnEvent burnEvent) {
        // Don't track in worlds where claims are not enabled.
        if (!GriefPrevention.instance.claimsEnabledForWorld(burnEvent.getBlock().getWorld())) return;

        // Obey global fire rules.
        if (!GriefPrevention.instance.config_fireDestroys) {
            burnEvent.setCancelled(true);
            Block block = burnEvent.getBlock();
            Block[] adjacentBlocks = new Block[] {
                block.getRelative(BlockFace.UP),
                block.getRelative(BlockFace.DOWN),
                block.getRelative(BlockFace.NORTH),
                block.getRelative(BlockFace.SOUTH),
                block.getRelative(BlockFace.EAST),
                block.getRelative(BlockFace.WEST),
            };

            // Proactively put out any fires adjacent to the burning block now to reduce future processing.
            for (Block adjacentBlock : adjacentBlocks) {
                extinguishFiniteFire(adjacentBlock);
            }
            return;
        }

        Claim burnClaim = this.dataStore.getClaimAt(burnEvent.getBlock().getLocation(), false, null);
        if (burnClaim != null) {
            // Only burn claimed blocks if configured to do so.
            if (!GriefPrevention.instance.config_claims_firedamages) {
                burnEvent.setCancelled(true);
                return;
            }

            // In the event of spontaneous combustion, allow burning.
            // Pre-1.13 has no igniting block at all, which is treated the same way.
            Block ignitingBlock = CompatUtil.getIgnitingBlock(burnEvent);
            if (ignitingBlock == null) return;

            // If source is external, i.e. wall on the claim border lit on fire from outside, do not allow.
            Claim burningClaim = this.dataStore.getClaimAt(
                ignitingBlock.getLocation(),
                false,
                burnClaim
            );
            if (burningClaim == null || !Objects.equals(burnClaim.getOwnerID(), burningClaim.getOwnerID())) {
                burnEvent.setCancelled(true);
            }
        }
    }

    //ensures fluids don't flow into land claims from outside
    private Claim lastSpreadFromClaim = null;
    private Claim lastSpreadToClaim = null;

    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOWEST)
    public void onBlockFromTo(BlockFromToEvent spreadEvent) {
        //don't track in worlds where claims are not enabled
        if (!GriefPrevention.instance.claimsEnabledForWorld(spreadEvent.getBlock().getWorld())) return;

        //where from and where to?
        Location fromLocation = spreadEvent.getBlock().getLocation();
        Location toLocation = spreadEvent.getToBlock().getLocation();
        Claim toClaim = this.dataStore.getClaimAt(toLocation, false, lastSpreadToClaim);
        // Preserve unrestricted falls into wilderness, but check entry through claim ceilings.
        if (toClaim == null && spreadEvent.getFace() == BlockFace.DOWN) return;
        boolean isInCreativeRulesWorld = GriefPrevention.instance.creativeRulesApply(toLocation);
        Claim fromClaim = this.dataStore.getClaimAt(fromLocation, false, lastSpreadFromClaim);

        //due to the nature of what causes this event (fluid flow/spread),
        //we'll probably run similar checks for the same pair of claims again,
        //so we cache them to use in claim lookup later
        this.lastSpreadFromClaim = fromClaim;
        this.lastSpreadToClaim = toClaim;

        if (!isFluidFlowAllowed(fromClaim, toClaim, isInCreativeRulesWorld)) {
            spreadEvent.setCancelled(true);

            // Notify the claim owner when liquid tries to enter their claim from outside (external)
            if (toClaim != null && fromClaim == null) {
                Material liquidType = spreadEvent.getBlock().getType();
                boolean isLava = liquidType == Material.LAVA;
                ClaimBoundaryViolationTracker.getInstance().trackLiquidViolation(
                    toClaim.getOwnerID(),
                    toLocation,
                    isLava,
                    spreadEvent.getBlock().getWorld(),
                    ClaimBoundaryViolationTracker.ViolationDirection.EXTERNAL
                );
            }
        }
    }

    /**
     * Determines whether fluid flow is allowed between two claims.
     *
     * @param from The claim at the source location of the fluid flow, or null if it's wilderness.
     * @param to The claim at the destination location of the fluid flow, or null if it's wilderness.
     * @param creativeRulesApply Whether creative rules apply to the world where claims are located.
     * @return `true` if fluid flow is allowed, `false` otherwise.
     */
    static boolean isFluidFlowAllowed(Claim from, Claim to, boolean creativeRulesApply) {
        // Special case: if in a world with creative rules,
        // don't allow fluids to flow into wilderness.
        if (to == null) return !creativeRulesApply;

        // The fluid flow should be allowed or denied based on the specific combination
        // of source and destination claim types. The following matrix outlines these
        // combinations and indicates whether fluid flow should be permitted:
        //
        //   +--------------+------+----------+----------+----------+--------------+----------+---------+
        //   | From \ To    | Wild | Claim A1 | Sub A1_1 | Sub A1_2 | Sub A1_3 (R) | Claim A2 | Claim B |
        //   +--------------+------+----------+----------+----------+--------------+----------+---------+
        //   | Wild         | Yes  | -        | -        | -        | -            | -        | -       |
        //   +--------------+------+----------+----------+----------+--------------+----------+---------+
        //   | Claim A1     | Yes  | Yes      | Yes      | Yes      | -            | Yes      | -       |
        //   +--------------+------+----------+----------+----------+--------------+----------+---------+
        //   | Sub A1_1     | Yes  | -        | Yes      | -        | -            | -        | -       |
        //   +--------------+------+----------+----------+----------+--------------+----------+---------+
        //   | Sub A1_2     | Yes  | -        | -        | Yes      | -            | -        | -       |
        //   +--------------+------+----------+----------+----------+--------------+----------+---------+
        //   | Sub A1_3 (R) | Yes  | -        | -        | -        | Yes          | -        | -       |
        //   +--------------+------+----------+----------+----------+--------------+----------+---------+
        //   | Claim A2     | Yes  | Yes      | -        | -        | -            | Yes      | -       |
        //   +--------------+------+----------+----------+----------+--------------+----------+---------+
        //   | Claim B      | Yes  | -        | -        | -        | -            | -        | Yes     |
        //   +--------------+------+----------+----------+----------+--------------+----------+---------+
        //
        //   Legend:
        //     Wild = wilderness
        //     Claim A* = claim owned by player A
        //     Sub A*_* = subdivision of Claim A*
        //     (R) = Restricted subdivision
        //     Claim B = claim owned by player B
        //     Yes = fluid flow allowed
        //     - = fluid flow not allowed

        if (from == null) return false;
        if (from == to || (from.getID() != null && from.getID().equals(to.getID()))) return true;
        if (from.parent != null) return false;
        if (to.parent != null) {
            Claim root = rootOf(to);
            return !to.getSubclaimRestrictions() &&
                (from == root || (from.getID() != null && from.getID().equals(root.getID())));
        }
        return Objects.equals(from.getOwnerID(), to.getOwnerID());
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOWEST)
    public void onForm(BlockFormEvent event) {
        Block block = event.getBlock();
        Location location = block.getLocation();

        if (GriefPrevention.instance.creativeRulesApply(location)) {
            Material type = block.getType();
            if (
                type == Material.COBBLESTONE ||
                type == Material.OBSIDIAN ||
                type == Material.LAVA ||
                type == Material.WATER
            ) {
                Claim claim = GriefPrevention.instance.dataStore.getClaimAt(location, false, null);
                if (claim == null) {
                    event.setCancelled(true);
                }
            }
        }
    }

    //Stop projectiles from destroying blocks that don't fire a proper event
    @EventHandler(ignoreCancelled = true)
    void chorusFlower(ProjectileHitEvent event) {
        //don't track in worlds where claims are not enabled
        if (!GriefPrevention.instance.claimsEnabledForWorld(event.getEntity().getWorld())) return;

        Block block = CompatUtil.getHitBlock(event);

        // Ensure projectile affects block.
        if (
            block == null ||
            (!CompatUtil.isMaterial(block.getType(), "CHORUS_FLOWER") &&
                !CompatUtil.isMaterial(block.getType(), "DECORATED_POT"))
        ) return;

        Claim claim = dataStore.getClaimAt(block.getLocation(), false, null);
        if (claim == null) return;

        Player shooter = null;
        Projectile projectile = event.getEntity();

        if (projectile.getShooter() instanceof Player) shooter = (Player) projectile.getShooter();

        if (shooter == null) {
            // Same rule as EntityChangeBlockEvent, which never fires if this hit is cancelled.
            if (EntityEventHandler.nonPlayerProjectileMayChangeBlock(projectile.getShooter(), claim)) return;

            // ProjectileHitEvent only became cancellable in 1.20.2.
            CompatUtil.cancelIfPossible(event);
            return;
        }

        Supplier<String> allowContainer = claim.checkPermission(shooter, ClaimPermission.Container, event);

        if (allowContainer != null) {
            CompatUtil.cancelIfPossible(event);
            GriefPrevention.sendRateLimitedErrorMessage(shooter, allowContainer.get());
            return;
        }
    }

    //ensures dispensers can't be used to dispense a block(like water or lava) or item across a claim boundary
    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOWEST)
    public void onDispense(BlockDispenseEvent dispenseEvent) {
        //don't track in worlds where claims are not enabled
        if (!GriefPrevention.instance.claimsEnabledForWorld(dispenseEvent.getBlock().getWorld())) return;

        //from where?
        Block fromBlock = dispenseEvent.getBlock();
        BlockFace facing = BlockDataCompat.getDispenserFacing(fromBlock);
        if (facing == null) return;

        //to where?
        Block toBlock = fromBlock.getRelative(facing);
        Claim fromClaim = this.dataStore.getClaimAt(fromBlock.getLocation(), false, null);
        Claim toClaim = this.dataStore.getClaimAt(toBlock.getLocation(), false, fromClaim);

        //into wilderness is NOT OK in creative mode worlds
        Material materialDispensed = dispenseEvent.getItem().getType();
        if (
            (materialDispensed == Material.WATER_BUCKET || materialDispensed == Material.LAVA_BUCKET) &&
            GriefPrevention.instance.creativeRulesApply(dispenseEvent.getBlock().getLocation()) &&
            toClaim == null
        ) {
            dispenseEvent.setCancelled(true);
            return;
        }

        //wilderness to wilderness is OK
        if (fromClaim == null && toClaim == null) return;

        //within claim is OK
        if (fromClaim == toClaim) return;

        //everything else is NOT OK
        dispenseEvent.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onInventoryPickupItem(InventoryPickupItemEvent event) {
        InventoryHolder holder = event.getInventory().getHolder();
        if (!(holder instanceof Hopper) && !(holder instanceof HopperMinecart)) {
            return;
        }

        // Loose items do not fire InventoryMoveItemEvent, even when drawn through
        // a 3D floor by the same hopper that would be denied a container transfer.
        if (GriefPrevention.instance.config_claims_hoppersRequireBuildTrust) {
            Location hopper = transferLocation(event.getInventory());
            if (hopper != null) {
                Claim hopperClaim = this.dataStore.getClaimAt(hopper, false, null);
                Location drop = occupiedBlock(event.getItem().getLocation());
                if (this.dataStore.getClaimAt(drop, false, hopperClaim) != hopperClaim) {
                    event.setCancelled(true);
                    return;
                }
            }
        }

        // Death-drop locks also apply when cross-claim checks are disabled.
        List<MetadataValue> meta = event.getItem().getMetadata("GP_ITEMOWNER");
        // We only care about an item if it has been flagged as belonging to a player.
        if (meta.isEmpty()) {
            return;
        }

        UUID itemOwnerId = (UUID) meta.get(0).value();
        // Determine if the owner has unlocked their dropped items.
        // This first requires that the player is logged in.
        if (Bukkit.getServer().getPlayer(itemOwnerId) != null) {
            PlayerData itemOwner = dataStore.getPlayerData(itemOwnerId);
            // If locked, don't allow pickup
            if (!itemOwner.dropsAreUnlocked) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onItemFrameBrokenByBoat(final HangingBreakEvent event) {
        // Checks if the event is caused by physics - 90% of cases caused by a boat (other 10% would be block,
        // however since it's in a claim, unless you use a TNT block we don't need to worry about it).
        if (event.getCause() != HangingBreakEvent.RemoveCause.PHYSICS) {
            return;
        }

        // Cancels the event if in a claim, as we can not efficiently retrieve the person/entity who broke the Item Frame/Hangable Item.
        if (this.dataStore.getClaimAt(event.getEntity().getLocation(), false, null) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onNetherPortalCreate(final @NotNull PortalCreateEvent event) {
        // NETHER_PAIR is 1.14+; older versions report the generated destination portal as
        // OBC_DESTINATION. Matched by name so neither constant is linked directly.
        String reason = event.getReason().name();
        if (!reason.equals("NETHER_PAIR") && !reason.equals("OBC_DESTINATION")) {
            return;
        }

        // Don't track in worlds where claims are not enabled.
        if (!GriefPrevention.instance.claimsEnabledForWorld(event.getWorld())) return;

        // Ignore this event if preventNonPlayerCreatedPortals config option is disabled, and we don't know the entity.
        // Pre-1.14 never reports the creating entity, so it is always treated as unknown.
        Entity entity = CompatUtil.getPortalCreateEntity(event);
        if (!(entity instanceof Player) && !GriefPrevention.instance.config_claims_preventNonPlayerCreatedPortals) {
            return;
        }

        BiPredicate<Claim, BoundingBox> predicate;
        if (entity == null) {
            // No entity always means denial.
            predicate = (claim, claimBoundingBox) -> true;
        } else if (entity instanceof Player) {
            Player player = (Player) entity;
            predicate = (claim, claimBoundingBox) -> {
                Supplier<String> noPortalReason = claim.checkPermission(player, ClaimPermission.Build, event);

                if (noPortalReason != null) {
                    GriefPrevention.sendRateLimitedErrorMessage(player, noPortalReason.get());
                    CompatUtil.setPortalCooldown(player, 40);
                    return true;
                }

                return false;
            };
        } else {
            predicate = (claim, claimBoundingBox) -> {
                // Non-player entities are denied and set on portal cooldown to prevent repeated attempts.
                if (entity instanceof Player) {
                    CompatUtil.setPortalCooldown((Player) entity, 100);
                }
                return true;
            };
        }

        BoundingBox box = BoundingBox.ofBlocks(CompatUtil.getPortalCreateBlocks(event));
        if (boxConflictsWithClaims(event.getWorld(), box, null, predicate)) {
            event.setCancelled(true);
        }
    }
}
