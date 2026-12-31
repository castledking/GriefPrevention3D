package com.griefprevention.commands;

import com.griefprevention.claims.ClaimBlockCost;
import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.claims.ClaimDimensions;
import com.griefprevention.visualization.BoundaryVisualization;
import com.griefprevention.visualization.VisualizationType;
import me.ryanhamshire.GriefPrevention.AutoExtendClaimTask;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.CreateClaimResult;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import me.ryanhamshire.GriefPrevention.Messages;
import me.ryanhamshire.GriefPrevention.PlayerData;
import me.ryanhamshire.GriefPrevention.ShovelMode;
import me.ryanhamshire.GriefPrevention.TextMode;
import me.ryanhamshire.GriefPrevention.compat.CompatUtil;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

final class ClaimCreateCommandAction implements TabExecutor
{
    private static final String CREATE_PERMISSION = "griefprevention.createclaims";
    private final GriefPrevention plugin;

    ClaimCreateCommandAction(@NotNull GriefPrevention plugin)
    {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(
            @NotNull CommandSender sender,
            @NotNull Command command,
            @NotNull String label,
            @NotNull String[] args)
    {
        return execute(sender, args);
    }

    boolean execute(@NotNull CommandSender sender, @NotNull String[] args)
    {
        if (!(sender instanceof Player))
            return false;
        // Bare /claim and the legacy ClaimCommand executor also enter here.
        if (!GriefPrevention.checkCommandPermission(sender, CREATE_PERMISSION))
            return true;
        Player player = (Player) sender;

        World world = player.getWorld();
        if (!plugin.claimsEnabledForWorld(world))
        {
            GriefPrevention.sendMessage(player, TextMode.Err, Messages.ClaimsDisabledWorld);
            return true;
        }

        PlayerData playerData = plugin.dataStore.getPlayerData(player.getUniqueId());

        if (plugin.isAtClaimCountLimit(player, playerData))
        {
            GriefPrevention.sendMessage(player, TextMode.Err, Messages.ClaimCreationFailedOverClaimCountLimit);
            return true;
        }

        if (args.length > 3)
        {
            GriefPrevention.sendMessage(player, TextMode.Err, Messages.ClaimDimensionsUsage);
            return true;
        }

        boolean sized = args.length >= 2;
        boolean administrative = !sized && (playerData.shovelMode == ShovelMode.Admin || playerData.shovelMode == ShovelMode.Admin3D);
        boolean implicitVolume = args.length != 3 && plugin.config_claims_require3DClaims && !administrative;
        boolean threeDimensional = args.length == 3 || implicitVolume;
        if (threeDimensional && !GriefPrevention.check3DClaims(player)) return true;
        if ((sized || threeDimensional) && playerData.inPvpCombat())
        {
            GriefPrevention.sendMessage(player, TextMode.Err, Messages.NoClaimDuringPvP);
            return true;
        }

        boolean automatic = args.length == 0 && playerData.getClaims().isEmpty()
                && plugin.config_claims_automaticClaimsForNewPlayersRadius >= 0;
        if (!automatic && needsShovel(playerData, player))
        {
            GriefPrevention.sendMessage(player, TextMode.Err, args.length == 1
                    ? Messages.RadiusRequiresGoldenShovel : Messages.MustHoldModificationToolForThat);
            return true;
        }

        Location playerLoc = player.getLocation();
        ClaimCreateLayout.Bounds bounds;
        double bottomY = playerLoc.getY();
        int topY = GriefPrevention.getWorldMaxY(world);
        try
        {
            int width;
            int length;
            if (sized)
            {
                width = Integer.parseInt(args[0]);
                length = Integer.parseInt(args[1]);
            }
            else if (args.length == 1)
            {
                int radius = Integer.parseInt(args[0]);
                int minRadius = threeDimensional ? plugin.config_claims_minimum3DClaimSize / 2 : getClaimMinRadius();
                if (radius < minRadius)
                {
                    GriefPrevention.sendMessage(player, TextMode.Err, Messages.MinimumRadius, String.valueOf(minRadius));
                    return true;
                }
                width = length = Math.addExact(Math.multiplyExact(radius, 2), 1);
            }
            else
            {
                int side = ClaimCreateLayout.resolveDefaultSideLength(plugin, playerData);
                width = length = threeDimensional ? Math.max(side, plugin.config_claims_minimum3DClaimSize) : side;
            }

            if (threeDimensional)
            {
                int height = implicitVolume ? plugin.config_claims_minimum3DClaimSize : Integer.parseInt(args[2]);
                if (!GriefPrevention.check3DClaimSize(player, width, length, height)) return true;
                // Only an inferred height may shift down to fit under the build ceiling.
                int bottom = implicitVolume ? ClaimDimensions.implicitBottom(playerLoc.getBlockY(), height,
                        GriefPrevention.playerClaimFloor(world), topY - 1, false) : playerLoc.getBlockY();
                long lastY = (long) bottom + height - 1;
                if (bottom < GriefPrevention.getWorldMinY(world) || lastY >= topY)
                {
                    GriefPrevention.sendMessage(player, TextMode.Err, Messages.ClaimDimensionsOutOfBounds);
                    return true;
                }
                bottomY = bottom;
                topY = (int) lastY;
            }
            else if (sized)
            {
                int minimum = Math.max(1, plugin.config_claims_minWidth);
                if (width < minimum || length < minimum)
                {
                    GriefPrevention.sendMessage(player, TextMode.Err, Messages.NewClaimTooNarrow, String.valueOf(minimum));
                    return true;
                }
                if ((long) width * length < plugin.config_claims_minArea)
                {
                    GriefPrevention.sendMessage(player, TextMode.Err, Messages.ResizeClaimInsufficientArea,
                            String.valueOf(plugin.config_claims_minArea));
                    return true;
                }
            }
            bounds = sized ? ClaimCreateLayout.fromDimensions(playerLoc, width, length)
                    : ClaimCreateLayout.fromExactSideLength(playerLoc, width);
        }
        catch (NumberFormatException e)
        {
            if (!sized) return false;
            GriefPrevention.sendMessage(player, TextMode.Err, Messages.ClaimDimensionsUsage);
            return true;
        }
        catch (IllegalArgumentException e)
        {
            GriefPrevention.sendMessage(player, TextMode.Err, Messages.ClaimDimensionsOutOfBounds);
            return true;
        }
        catch (ArithmeticException e)
        {
            GriefPrevention.sendMessage(player, TextMode.Err, Messages.CreateClaimInsufficientBlocks, String.valueOf(Integer.MAX_VALUE));
            return true;
        }

        Location lesser = new Location(world, bounds.lesserX(), bottomY, bounds.lesserZ());
        Location greater = new Location(world, bounds.greaterX(), topY, bounds.greaterZ());

        UUID ownerId;
        // Only the legacy radius/default syntax follows an active administrative shovel mode.
        if (administrative)
        {
            ownerId = null;
        }
        else
        {
            ClaimBounds proposed = ClaimBounds.rectangle(bounds.lesserX(), lesser.getBlockY(), bounds.lesserZ(),
                    bounds.greaterX(), topY, bounds.greaterZ());
            long cost = ClaimBlockCost.of(proposed, threeDimensional, plugin.config_claims_use2DClaimBlockCostFor3DClaims);
            long missing = ClaimBlockCost.missing(cost, playerData.getRemainingClaimBlocks());
            if (missing > 0)
            {
                GriefPrevention.sendMessage(player, TextMode.Err, Messages.CreateClaimInsufficientBlocks, String.valueOf(missing));
                plugin.dataStore.tryAdvertiseAdminAlternatives(player);
                return true;
            }
            ownerId = player.getUniqueId();
        }

        createClaim(player, playerData, lesser, greater, ownerId, threeDimensional);
        return true;
    }

    private void createClaim(
            @NotNull Player player,
            @NotNull PlayerData playerData,
            @NotNull Location lesser,
            @NotNull Location greater,
            @Nullable UUID ownerId,
            boolean threeDimensional)
    {
        World world = player.getWorld();
        CreateClaimResult result;
        if (threeDimensional)
        {
            // The selected Y range must not inherit a neighboring claim's depth or terrain height.
            result = plugin.dataStore.createClaim(world,
                    lesser.getBlockX(), greater.getBlockX(), lesser.getBlockY(), greater.getBlockY(),
                    lesser.getBlockZ(), greater.getBlockZ(), ownerId, null, null, player, true);
        }
        else
        {
            result = create2DClaim(player, world, lesser, greater, ownerId);
        }
        if (!result.succeeded || result.claim == null)
        {
            if (result.denialMessage != null)
            {
                GriefPrevention.sendMessage(player, TextMode.Err, result.denialMessage.get());
            }
            else
            {
                GriefPrevention.sendMessage(player, TextMode.Err, result.claim == null
                        ? Messages.CreateClaimFailOverlapRegion : Messages.CreateClaimFailOverlapShort);
            }
            if (result.claim != null)
            {
                BoundaryVisualization.visualizeClaim(player, result.claim,
                        result.claim.is3D() ? VisualizationType.CONFLICT_ZONE_3D : VisualizationType.CONFLICT_ZONE);
            }
        }
        else
        {
            handleCreatedClaim(player, playerData, world, result);
        }
    }

    private @NotNull CreateClaimResult create2DClaim(
            @NotNull Player player, @NotNull World world,
            @NotNull Location lesser, @NotNull Location greater, @Nullable UUID ownerId)
    {
        int minY;
        int maxY;
        Claim parentClaim = plugin.dataStore.getClaimAt(lesser, true, null);
        if (parentClaim != null)
        {
            if (lesser.getBlockY() == greater.getBlockY())
            {
                minY = parentClaim.getLesserBoundaryCorner().getBlockY();
                maxY = parentClaim.getGreaterBoundaryCorner().getBlockY();
            }
            else
            {
                minY = Math.min(lesser.getBlockY(), greater.getBlockY());
                maxY = Math.max(lesser.getBlockY(), greater.getBlockY());
            }
        }
        else
        {
            minY = lesser.getBlockY() - plugin.config_claims_claimsExtendIntoGroundDistance - 1;
            // Folia can place the far corner outside the command's region. Sample the
            // local surface in that case, keeping the player's own depth as a lower bound.
            Location surface = CompatUtil.ownsChunk(world, greater.getBlockX() >> 4, greater.getBlockZ() >> 4)
                    ? greater : player.getLocation();
            maxY = world.getHighestBlockYAt(surface) - plugin.config_claims_claimsExtendIntoGroundDistance - 1;
        }
        return plugin.dataStore.createClaim(world,
                lesser.getBlockX(), greater.getBlockX(),
                minY, maxY,
                lesser.getBlockZ(), greater.getBlockZ(),
                ownerId, null, null, player);
    }

    private void handleCreatedClaim(
            @NotNull Player player,
            @NotNull PlayerData playerData,
            @NotNull World world,
            @NotNull CreateClaimResult result)
    {
        GriefPrevention.sendMessage(player, TextMode.Success, Messages.CreateClaimSuccess);

        if (plugin.creativeRulesApply(player.getLocation()))
        {
            GriefPrevention.sendMessage(player, TextMode.Instr, Messages.CreativeBasicsVideo2, GriefPrevention.instance.dataStore.getMessage(player, Messages.CreativeVideoURL));
        }
        else if (plugin.claimsEnabledForWorld(world))
        {
            GriefPrevention.sendMessage(player, TextMode.Instr, Messages.SurvivalBasicsVideo2, GriefPrevention.instance.dataStore.getMessage(player, Messages.SurvivalVideoURL));
        }
        BoundaryVisualization.visualizeClaim(player, result.claim, VisualizationType.forClaim(result.claim));
        playerData.claimResizing = null;
        playerData.lastShovelLocation = null;

        if (!result.claim.is3D()) AutoExtendClaimTask.scheduleAsync(result.claim);
    }

    private boolean needsShovel(@NotNull PlayerData playerData, @NotNull Player player)
    {
        if (player.hasPermission("griefprevention.createclaims.toolbypass"))
        {
            return false;
        }
        return playerData.getClaims().size() < 2
                && player.getGameMode() != GameMode.CREATIVE
                && CompatUtil.getItemInMainHand(player).getType() != plugin.config_claims_modificationTool;
    }

    private int getClaimMinRadius()
    {
        return (int) Math.ceil(Math.sqrt(plugin.config_claims_minArea) / 2);
    }

    static boolean canSuggest3D(GriefPrevention plugin, CommandSender sender)
    {
        return (plugin.config_claims_allow3DClaims || plugin.config_claims_require3DClaims) && sender.hasPermission("griefprevention.claims")
                && sender.hasPermission("griefprevention.3dclaims");
    }

    @Override
    public @Nullable List<String> onTabComplete(
            @NotNull CommandSender sender,
            @NotNull Command command,
            @NotNull String alias,
            @NotNull String[] args)
    {
        if (args.length < 1 || args.length > 3 || (sender instanceof Player && !sender.hasPermission(CREATE_PERMISSION)))
            return Collections.emptyList();
        if (args.length == 3 && !canSuggest3D(plugin, sender)) return Collections.emptyList();
        return TabCompletions.integer(args, 3, false);
    }
}
