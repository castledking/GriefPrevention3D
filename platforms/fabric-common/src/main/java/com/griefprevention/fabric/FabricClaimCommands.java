package com.griefprevention.fabric;

import com.griefprevention.claims.ClaimDimensions;
import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.claims.ClaimFlag;
import com.griefprevention.claims.ClaimKit;
import com.griefprevention.claims.ClaimKitCooldown;
import com.griefprevention.claims.ClaimSnapshot;
import com.griefprevention.claims.ClaimTrustLevel;
import com.griefprevention.fabric.FabricDenialFeedback.TextMode;
import com.griefprevention.messages.MessageKey;
import com.griefprevention.protection.WorldProtectionSettings;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** The player claim commands: creating, listing and abandoning claims, PvP toggles and claim modes. */
final class FabricClaimCommands
{
    /** Keeps a typed radius inside the world border, where claim arithmetic cannot overflow. */
    private static final int MAXIMUM_RADIUS = 30_000_000;

    private final FabricClaimRepository claims;
    private final FabricDenialFeedback feedback;
    private final FabricSettings settings;
    private final FabricClaimModes modes;
    private final FabricClaimToolHooks tools;
    private final FabricFakeBlockVisualization visualization;
    private final FabricRestoreNature restoreNature;
    private final Logger logger;
    /** The PvP change each player was last asked to confirm, as Paper's {@code pendingPvpToggle}. */
    private final Map<UUID, PendingPvpToggle> pendingPvpToggles = new ConcurrentHashMap<>();

    FabricClaimCommands(
            @NotNull FabricClaimRepository claims,
            @NotNull FabricDenialFeedback feedback,
            @NotNull FabricSettings settings,
            @NotNull FabricClaimModes modes,
            @NotNull FabricClaimToolHooks tools,
            @NotNull FabricFakeBlockVisualization visualization,
            @NotNull FabricRestoreNature restoreNature,
            @NotNull Logger logger)
    {
        this.claims = claims;
        this.feedback = feedback;
        this.settings = settings;
        this.modes = modes;
        this.tools = tools;
        this.visualization = visualization;
        this.restoreNature = restoreNature;
        this.logger = logger;
    }

    void register()
    {
        ModPlatform.current().onPlayerDisconnect((player, server) ->
                this.pendingPvpToggles.remove(player.getUUID()));
    }

    /** Both command spellings use the sender's permissions and the recipient's account. */
    boolean kit(@NotNull FabricCommandSender sender, @NotNull String @NotNull [] args)
    {
        if (args.length > 1) return false;
        if (!sender.checkPermission(FabricPermissionDefaults.CLAIM_KIT)) return true;
        if (args.length == 1 && !sender.checkPermission(FabricPermissionDefaults.CLAIM_KIT_OTHERS)) return true;
        ServerPlayer player = args.length == 0 ? sender.requirePlayer()
                : sender.server().getPlayerList().getPlayerByName(args[0]);
        if (player == null)
        {
            if (args.length == 1) sender.sendError(MessageKey.CLAIM_EXPIRY_PLAYER_NOT_FOUND, args[0]);
            return true;
        }
        boolean other = player != sender.player();
        String name = FabricPlayerLookup.nameOf(player);
        ClaimKit kit = this.settings.claimKit();
        if (kit != null && kit.items().isEmpty())
        {
            sender.sendError(MessageKey.CLAIM_KIT_DISABLED);
            return true;
        }
        FabricClaimKit resolved = kit == null ? null : FabricClaimKit.resolve(kit, this.logger);
        if (resolved == null)
        {
            sender.sendError(MessageKey.CLAIM_KIT_INVALID);
            return true;
        }
        try
        {
            long remaining = ClaimKitCooldown.grant(this.claims.dataFolder(), player.getUUID(),
                    sender.hasPermission(FabricPermissionDefaults.CLAIM_KIT_BYPASS) ? 0 : this.settings.claimKitDelay(),
                    () -> resolved.give(player.getInventory()));
            if (remaining > 0)
            {
                String wait = ClaimKitCooldown.format(remaining);
                if (other) sender.sendError(MessageKey.CLAIM_KIT_OTHER_COOLDOWN, name, wait);
                else sender.sendError(MessageKey.CLAIM_KIT_COOLDOWN, wait);
            }
            else if (remaining < 0)
            {
                if (other) sender.sendError(MessageKey.CLAIM_KIT_OTHER_NO_SPACE, name);
                else sender.sendError(MessageKey.CLAIM_KIT_NO_SPACE);
            }
            else
            {
                this.feedback.send(player, TextMode.SUCCESS, MessageKey.CLAIM_KIT_RECEIVED);
                if (other) sender.send(TextMode.SUCCESS, MessageKey.CLAIM_KIT_GIVEN, name);
            }
        }
        catch (IOException exception)
        {
            this.logger.error("Could not update the claim kit cooldown for {}.", player.getUUID(), exception);
            sender.sendError(MessageKey.CLAIM_KIT_INVALID);
        }
        return true;
    }

    /** Exact dimensions always create a player-owned claim. Admin mode applies only to radius claims. */
    boolean create(@NotNull FabricCommandSender sender, @NotNull String @NotNull [] args)
    {
        ServerPlayer player = sender.requirePlayer();
        if (player == null || !sender.checkPermission(FabricPermissionDefaults.CREATE_CLAIMS))
        {
            return true;
        }
        if (args.length > 3)
        {
            sender.sendError(MessageKey.CLAIM_DIMENSIONS_USAGE);
            return true;
        }

        ServerLevel level = FabricVersionCompat.level(player);
        if (!this.settings.tools().claimsEnabled(this.claims.worldKey(level)))
        {
            sender.sendError(MessageKey.CLAIMS_DISABLED_WORLD);
            return true;
        }

        boolean sized = args.length >= 2;
        boolean adminClaim = !sized && this.modes.createsAdminClaims(player, this.claims);
        boolean volume = args.length == 3 || (!adminClaim && !this.settings.tools().allowBasicClaims());
        if (volume && !FabricClaimModes.checkPlayerVolume(player, this.claims, this.settings.tools(), this.feedback))
            return true;
        if (sized && !sender.hasPermission(FabricPermissionDefaults.CREATE_CLAIMS_TOOLBYPASS)
                && !player.getAbilities().instabuild && !this.settings.isModificationTool(player.getMainHandItem())
                && this.claims.topLevelClaimsOwnedBy(player.getUUID()).size() < 2)
        {
            sender.sendError(MessageKey.MUST_HOLD_MODIFICATION_TOOL_FOR_THAT);
            return true;
        }
        if (!adminClaim && this.claims.hasReachedClaimCountLimit(player))
        {
            sender.sendError(MessageKey.CLAIM_CREATION_FAILED_OVER_CLAIM_COUNT_LIMIT);
            return true;
        }

        int minimumRadius = (int) Math.ceil(Math.sqrt(this.settings.tools().minimumArea()) / 2);
        int radius = minimumRadius;
        if (args.length == 1)
        {
            if (volume) minimumRadius = this.settings.tools().minimum3DClaimSize() / 2;
            try
            {
                radius = Integer.parseInt(args[0]);
            }
            catch (NumberFormatException notANumber)
            {
                return false;
            }
            if (radius < minimumRadius)
            {
                sender.sendError(MessageKey.MINIMUM_RADIUS, String.valueOf(minimumRadius));
                return true;
            }
            if (radius > MAXIMUM_RADIUS)
            {
                return false;
            }
        }

        try
        {
            FabricClaimRepository.CreateClaimResult result;
            if (sized || volume)
            {
                ClaimBounds bounds = dimensions(sender, player, level, args, radius, volume);
                if (bounds == null) return true;
                String world = this.claims.worldKey(level);
                result = volume ? this.claims.createPlayerVolume(world, bounds, player.getUUID(), player)
                        : this.claims.createClaim(world, bounds, player.getUUID(), player);
            }
            else
            {
                result = this.claims.createClaim(level, player.blockPosition(),
                        adminClaim ? null : player.getUUID(), radius, player);
            }
            if (result.hasReachedClaimCountLimit())
            {
                sender.sendError(MessageKey.CLAIM_CREATION_FAILED_OVER_CLAIM_COUNT_LIMIT);
                return true;
            }
            if (result.hasInsufficientClaimBlocks())
            {
                sender.sendError(MessageKey.CREATE_CLAIM_INSUFFICIENT_BLOCKS, String.valueOf(result.blocksNeeded()));
                return true;
            }
            ClaimSnapshot created = result.createdClaim();
            if (created == null)
            {
                sender.sendError(MessageKey.CREATE_CLAIM_FAIL_OVERLAP_SHORT);
                return true;
            }
            sender.send(TextMode.SUCCESS, MessageKey.CREATE_CLAIM_SUCCESS);
            this.visualization.visualizeClaim(player, level, created, player.blockPosition());
        }
        catch (IOException exception)
        {
            this.logger.error("Could not save the claim {} created.", sender.name(), exception);
            sender.sendText(TextMode.ERROR, "Could not save the claim: " + exception.getMessage());
        }
        return true;
    }

    private @Nullable ClaimBounds dimensions(FabricCommandSender sender, ServerPlayer player, ServerLevel level,
                                               String[] args, int radius, boolean volume)
    {
        try
        {
            int span = 2 * radius + 1;
            if (args.length == 0) span = Math.max(span, this.settings.tools().minimum3DClaimSize());
            int width = args.length >= 2 ? Integer.parseInt(args[0]) : span;
            int length = args.length >= 2 ? Integer.parseInt(args[1]) : span;
            int bottom = level.getMinY();
            int top = level.getMaxY();
            if (volume)
            {
                int minimum = this.settings.tools().minimum3DClaimSize();
                int height = args.length == 3 ? Integer.parseInt(args[2]) : minimum;
                if (!ClaimDimensions.meetsMinimum(width, length, height, minimum))
                {
                    sender.sendError(MessageKey.MINIMUM_3D_CLAIM_SIZE, String.valueOf(minimum));
                    return null;
                }
                MessageKey denied = FabricClaimResizer.creationDenial(true, height, this.settings.tools());
                if (denied != null)
                {
                    sender.sendError(denied, String.valueOf(this.settings.tools().maximum3DClaimHeight()));
                    return null;
                }
                int feet = player.blockPosition().getY();
                bottom = args.length == 3 ? feet : ClaimDimensions.implicitBottom(feet, height, bottom, top, false);
                top = Math.addExact(bottom, height - 1);
            }
            else
            {
                int minimum = Math.max(1, this.settings.tools().minimumWidth());
                if (width < minimum || length < minimum)
                {
                    sender.sendError(MessageKey.NEW_CLAIM_TOO_NARROW, String.valueOf(minimum));
                    return null;
                }
                if ((long) width * length < this.settings.tools().minimumArea())
                {
                    sender.sendError(MessageKey.RESIZE_CLAIM_INSUFFICIENT_AREA,
                            String.valueOf(this.settings.tools().minimumArea()));
                    return null;
                }
            }
            ClaimBounds bounds = ClaimDimensions.centered(player.getX(), player.getZ(), width, length, bottom, top);
            if (bottom >= level.getMinY() && top <= level.getMaxY()
                    && bounds.minX() >= -MAXIMUM_RADIUS && bounds.maxX() < MAXIMUM_RADIUS
                    && bounds.minZ() >= -MAXIMUM_RADIUS && bounds.maxZ() < MAXIMUM_RADIUS
                    && (long) width * length <= Integer.MAX_VALUE)
                return bounds;
        }
        catch (NumberFormatException invalid)
        {
            sender.sendError(MessageKey.CLAIM_DIMENSIONS_USAGE);
            return null;
        }
        catch (ArithmeticException | IllegalArgumentException outOfBounds)
        {
            // Coordinates must fit in an integer as well as the world's build limits.
        }
        sender.sendError(MessageKey.CLAIM_DIMENSIONS_OUT_OF_BOUNDS);
        return null;
    }

    /** {@code /claimslist [player]}: a player's claim-block math and their claims. */
    boolean claimsList(@NotNull FabricCommandSender sender, @NotNull String @NotNull [] args)
    {
        ServerPlayer player = sender.player();
        if (player != null && !sender.checkPermission(FabricPermissionDefaults.CLAIMS_LIST))
        {
            return true;
        }
        if (args.length > 1)
        {
            return false;
        }

        FabricPlayerLookup.KnownPlayer target;
        if (args.length == 1 && (player == null || sender.hasPermission(FabricPermissionDefaults.CLAIMS_LIST_OTHER)))
        {
            target = FabricPlayerLookup.find(sender.server(), args[0]);
            if (target == null)
            {
                sender.sendError(MessageKey.PLAYER_NOT_FOUND_2);
                return true;
            }
        }
        else if (player != null)
        {
            // As on Paper, a player without the claimslistother permission always sees their own.
            target = FabricPlayerLookup.of(player);
        }
        else
        {
            return false;
        }

        try
        {
            FabricClaimBlockService.Entitlement entitlement =
                    this.claims.claimBlockService().entitlement(target.id());
            int bonus = entitlement.bonus() + entitlement.groupBonus();
            sender.send(TextMode.INSTRUCTION, MessageKey.START_BLOCK_MATH,
                    String.valueOf(entitlement.accrued()),
                    String.valueOf(bonus),
                    String.valueOf(entitlement.accrued() + bonus));

            List<ClaimSnapshot> owned = this.claims.topLevelClaimsOwnedBy(target.id());
            if (!owned.isEmpty())
            {
                sender.send(TextMode.INSTRUCTION, MessageKey.CLAIMS_LIST_HEADER);
                for (ClaimSnapshot claim : owned)
                {
                    sender.sendText(TextMode.INSTRUCTION, friendlyLocation(claim)
                            + sender.format(MessageKey.CONTINUE_BLOCK_MATH,
                                    String.valueOf(this.claims.claimBlockService().cost(claim))));
                }
                sender.send(TextMode.INSTRUCTION, MessageKey.END_BLOCK_MATH,
                        String.valueOf(this.claims.claimBlockBalance(target.id()).remaining()));
            }
        }
        catch (IOException exception)
        {
            sender.sendText(TextMode.ERROR, "Could not read the claim-block balance: " + exception.getMessage());
        }
        return true;
    }

    /** {@code /claim abandon [all|toplevel]}. */
    boolean abandon(@NotNull FabricCommandSender sender, @NotNull String @NotNull [] args)
    {
        if (args.length > 1)
        {
            return false;
        }
        if (args.length == 1 && "all".equalsIgnoreCase(args[0]))
        {
            return !sender.checkPermission(FabricPermissionDefaults.ABANDON_ALL_CLAIMS) || abandonAll(sender);
        }
        if (args.length == 1 && "toplevel".equalsIgnoreCase(args[0]))
        {
            return abandonTopLevelClaim(sender, new String[0]);
        }
        if (args.length == 1)
        {
            return false;
        }
        return abandonClaim(sender, args);
    }

    /** {@code /abandonclaim}: the claim the player stands in, unless it has subdivisions. */
    boolean abandonClaim(@NotNull FabricCommandSender sender, @NotNull String @NotNull [] args)
    {
        if (args.length > 0)
        {
            return false;
        }
        return !sender.checkPermission(FabricPermissionDefaults.ABANDON_CLAIM) || abandonHere(sender, false);
    }

    /** {@code /abandontoplevelclaim}: the claim the player stands in, subdivisions and all. */
    boolean abandonTopLevelClaim(@NotNull FabricCommandSender sender, @NotNull String @NotNull [] args)
    {
        if (args.length > 0)
        {
            return false;
        }
        return !sender.checkPermission(FabricPermissionDefaults.ABANDON_TOP_LEVEL_CLAIM) || abandonHere(sender, true);
    }

    /** {@code /abandonallclaims confirm}. */
    boolean abandonAllClaims(@NotNull FabricCommandSender sender, @NotNull String @NotNull [] args)
    {
        if (!sender.checkPermission(FabricPermissionDefaults.ABANDON_ALL_CLAIMS))
        {
            return true;
        }
        if (args.length > 1)
        {
            return false;
        }
        if (args.length != 1 || !"confirm".equalsIgnoreCase(args[0]))
        {
            sender.sendError(MessageKey.CONFIRM_ABANDON_ALL_CLAIMS);
            return true;
        }
        return abandonAll(sender);
    }

    private boolean abandonHere(@NotNull FabricCommandSender sender, boolean includingSubdivisions)
    {
        ServerPlayer player = sender.requirePlayer();
        if (player == null)
        {
            return true;
        }

        ClaimSnapshot claim = this.claims.findClaimAt(FabricVersionCompat.level(player), player.blockPosition());
        if (claim == null || claim.id() == null)
        {
            sender.sendError(MessageKey.BLOCK_NOT_CLAIMED);
            return true;
        }
        if (!this.claims.allows(claim, player, ClaimTrustLevel.EDIT))
        {
            sender.sendError(MessageKey.NOT_YOUR_CLAIM);
            return true;
        }
        if (!sender.hasPermission(FabricPermissionDefaults.ADMIN_CLAIMS)
                && this.claims.containsAdminSubdivision(claim.id()))
        {
            sender.sendError(MessageKey.ABANDON_BLOCKED_ADMIN_SUBDIVISION);
            return true;
        }
        if (!includingSubdivisions && this.claims.hasSubdivisions(claim))
        {
            sender.send(TextMode.INSTRUCTION, MessageKey.DELETE_TOP_LEVEL_CLAIM);
            return true;
        }

        try
        {
            this.claims.deleteClaim(claim.id(), player);
            if (shouldAutoRestoreOnAbandon(claim, FabricVersionCompat.level(player)))
            {
                sender.send(TextMode.WARNING, MessageKey.UNCLAIM_CLEANUP_WARNING);
                this.restoreNature.restoreClaim(FabricVersionCompat.level(player), claim, 20L * 60L * 2L);
            }
            int remaining = this.claims.claimBlockBalance(player.getUUID()).remaining();
            sender.send(TextMode.SUCCESS, MessageKey.ABANDON_SUCCESS, String.valueOf(remaining));
        }
        catch (IOException exception)
        {
            this.logger.error("Could not save claims after {} abandoned claim {}.", sender.name(), claim.id(), exception);
            sender.sendText(TextMode.ERROR, "Could not save claims after abandoning: " + exception.getMessage());
        }
        return true;
    }

    private boolean abandonAll(@NotNull FabricCommandSender sender)
    {
        ServerPlayer player = sender.requirePlayer();
        if (player == null)
        {
            return true;
        }

        List<ClaimSnapshot> owned = this.claims.topLevelClaimsOwnedBy(player.getUUID());
        if (owned.isEmpty())
        {
            sender.sendError(MessageKey.YOU_HAVE_NO_CLAIMS);
            return true;
        }

        // Check the whole batch before deleting anything, including deeply nested staff space.
        if (!sender.hasPermission(FabricPermissionDefaults.ADMIN_CLAIMS))
        {
            for (ClaimSnapshot claim : owned)
            {
                if (claim.id() != null && this.claims.containsAdminSubdivision(claim.id()))
                {
                    sender.sendError(MessageKey.ABANDON_BLOCKED_ADMIN_SUBDIVISION);
                    return true;
                }
            }
        }
        boolean warned = false;
        try
        {
            for (ClaimSnapshot claim : owned)
            {
                if (claim.id() == null)
                {
                    continue;
                }
                this.claims.deleteClaim(claim.id(), player);
                ServerLevel claimLevel = levelForClaim(sender.server(), claim);
                if (claimLevel != null && shouldAutoRestoreOnAbandon(claim, claimLevel))
                {
                    if (!warned)
                    {
                        sender.send(TextMode.WARNING, MessageKey.UNCLAIM_CLEANUP_WARNING);
                        warned = true;
                    }
                    this.restoreNature.restoreClaim(claimLevel, claim, 20L * 60L * 2L);
                }
            }
            int remaining = this.claims.claimBlockBalance(player.getUUID()).remaining();
            sender.send(TextMode.SUCCESS, MessageKey.SUCCESSFUL_ABANDON, String.valueOf(remaining));
        }
        catch (IOException exception)
        {
            this.logger.error("Could not save claims after {} abandoned all claims.", sender.name(), exception);
            sender.sendText(TextMode.ERROR, "Could not save claims after abandoning: " + exception.getMessage());
        }
        return true;
    }

    private boolean shouldAutoRestoreOnAbandon(@NotNull ClaimSnapshot claim, @NotNull ServerLevel level)
    {
        if (claim.adminClaim() || claim.parentId() != null)
        {
            return false;
        }
        String worldKey = this.claims.worldKey(level);
        return this.settings.world().creativeRulesApply(worldKey)
                || this.settings.expiration().automaticNatureRestorationSurvivalWorlds();
    }

    private @Nullable ServerLevel levelForClaim(@NotNull net.minecraft.server.MinecraftServer server, @NotNull ClaimSnapshot claim)
    {
        String worldKey = claim.worldKey();
        for (ServerLevel level : server.getAllLevels())
        {
            if (this.claims.worldKey(level).equals(worldKey))
            {
                return level;
            }
        }
        return null;
    }

    /** {@code /claimpvp [true|false|on|off] [confirm]}. */
    boolean claimPvp(@NotNull FabricCommandSender sender, @NotNull String @NotNull [] args)
    {
        ServerPlayer player = sender.requirePlayer();
        if (player == null || !sender.checkPermission(FabricPermissionDefaults.CLAIM_PVP))
        {
            return true;
        }
        if (args.length > 2)
        {
            return false;
        }
        String stateArg = args.length > 0 ? args[0] : null;
        String confirmArg = args.length > 1 ? args[1] : null;

        // As on Paper, /claimpvp is off until a server enables it for claims or subdivisions; the
        // protection rules only read a claim's own PvP setting when it is.
        WorldProtectionSettings rules = this.settings.world();
        if (!rules.pvpToggleForClaims() && !rules.pvpToggleForSubdivisions())
        {
            sender.sendError(MessageKey.PVP_TOGGLE_NOT_ENABLED);
            return true;
        }

        ClaimSnapshot claim = this.claims.findClaimAt(FabricVersionCompat.level(player), player.blockPosition());
        if (claim == null || claim.id() == null)
        {
            sender.sendError(MessageKey.NOT_YOUR_CLAIM);
            return true;
        }
        if (claim.parentId() == null ? !rules.pvpToggleForClaims() : !rules.pvpToggleForSubdivisions())
        {
            sender.sendError(MessageKey.PVP_TOGGLE_NOT_ENABLED_FOR_CLAIM_TYPE);
            return true;
        }
        if (!this.claims.allows(claim, player, ClaimTrustLevel.MANAGE))
        {
            sender.sendError(MessageKey.ONLY_OWNERS_MODIFY_CLAIMS, this.feedback.ownerName(player, claim));
            return true;
        }

        Boolean currentPvpState = this.claims.flag(claim.id(), ClaimFlag.PVP);
        if (currentPvpState == null)
        {
            sender.sendError(MessageKey.NOT_YOUR_CLAIM);
            return true;
        }

        boolean toggleTo;
        if (stateArg == null)
        {
            toggleTo = !currentPvpState;
        }
        else
        {
            switch (stateArg.trim().toLowerCase(Locale.ROOT))
            {
                case "true":
                case "on":
                case "enable":
                    toggleTo = true;
                    break;
                case "false":
                case "off":
                case "disable":
                    toggleTo = false;
                    break;
                default:
                    sender.sendError(MessageKey.PVP_TOGGLE_USAGE);
                    return true;
            }
        }

        String claimType = sender.format(claim.subdivision() ? MessageKey.SUBDIVISION_LABEL : MessageKey.CLAIM_LABEL);
        if (currentPvpState == toggleTo)
        {
            sender.sendError(
                    toggleTo ? MessageKey.PVP_TOGGLE_ALREADY_ENABLED : MessageKey.PVP_TOGGLE_ALREADY_DISABLED,
                    claimType);
            return true;
        }

        if (!"confirm".equalsIgnoreCase(confirmArg))
        {
            this.pendingPvpToggles.put(player.getUUID(), new PendingPvpToggle(claim.id(), toggleTo));
            sender.send(TextMode.INSTRUCTION,
                    toggleTo ? MessageKey.CONFIRM_PVP_TOGGLE_ENABLED_NO_FEE : MessageKey.CONFIRM_PVP_TOGGLE_DISABLED_NO_FEE,
                    claimType);
            sender.send(TextMode.INSTRUCTION, MessageKey.CONFIRM_PVP_TOGGLE_INSTRUCTION, toggleTo ? "true" : "false");
            return true;
        }

        this.pendingPvpToggles.remove(player.getUUID());
        try
        {
            this.claims.setPvpToggle(claim.id(), toggleTo);
            sender.send(TextMode.SUCCESS, toggleTo ? MessageKey.PVP_TOGGLE_ENABLED : MessageKey.PVP_TOGGLE_DISABLED,
                    claimType);
        }
        catch (IOException exception)
        {
            sender.sendText(TextMode.ERROR, "Could not save the PvP toggle: " + exception.getMessage());
        }
        return true;
    }

    /** {@code /claimpvpconfirm}: applies the change {@code /claimpvp} last asked to confirm. */
    boolean claimPvpConfirm(@NotNull FabricCommandSender sender, @NotNull String @NotNull [] args)
    {
        ServerPlayer player = sender.requirePlayer();
        if (player == null || !sender.checkPermission(FabricPermissionDefaults.CLAIM_PVP))
        {
            return true;
        }
        if (args.length > 0)
        {
            return false;
        }

        PendingPvpToggle pending = this.pendingPvpToggles.remove(player.getUUID());
        if (pending == null)
        {
            sender.sendError(MessageKey.NO_PENDING_PVP_TOGGLE);
            return true;
        }
        // The confirmation only counts in the claim it was asked for, as on Paper.
        ClaimSnapshot claim = this.claims.findClaimAt(FabricVersionCompat.level(player), player.blockPosition());
        if (claim == null || claim.id() == null || claim.id() != pending.claimId)
        {
            sender.sendError(MessageKey.PENDING_PVP_TOGGLE_EXPIRED);
            return true;
        }
        return claimPvp(sender, new String[] {pending.enable ? "true" : "false", "confirm"});
    }

    /** {@code /claim mode [basic]} and {@code /basicclaims}. */
    boolean claimMode(@NotNull FabricCommandSender sender, @NotNull String @NotNull [] args)
    {
        ServerPlayer player = sender.requirePlayer();
        if (player == null)
        {
            return true;
        }
        if (args.length > 1)
        {
            return false;
        }
        boolean basic = args.length == 0 || "basic".equalsIgnoreCase(args[0]);
        if (basic && this.settings.tools().allowBasicClaims())
        {
            if (sender.checkPermission(FabricPermissionDefaults.BASIC_CLAIMS))
            {
                this.tools.clearSelection(player);
                this.modes.set(player.getUUID(), FabricClaimModes.Mode.BASIC);
                sender.send(TextMode.SUCCESS, MessageKey.BASIC_CLAIMS_MODE);
            }
            return true;
        }
        if (basic || "basic3d".equalsIgnoreCase(args[0]))
        {
            if (FabricClaimModes.checkPlayerVolume(player, this.claims, this.settings.tools(), this.feedback))
            {
                this.tools.clearSelection(player);
                this.modes.set(player.getUUID(), FabricClaimModes.Mode.BASIC_3D);
                sender.send(TextMode.SUCCESS, this.settings.tools().allowBasicClaims()
                        ? MessageKey.BASIC_3D_CLAIMS_MODE : MessageKey.BASIC_3D_CLAIMS_REQUIRED);
            }
            return true;
        }
        if ("2d".equalsIgnoreCase(args[0]) || "subdivide".equalsIgnoreCase(args[0]))
        {
            return subdivideMode(sender, new String[0]);
        }
        if ("3d".equalsIgnoreCase(args[0]))
        {
            return subdivide3DMode(sender, new String[0]);
        }
        if ("shapedsubdivide".equalsIgnoreCase(args[0]) || "shapedsub".equalsIgnoreCase(args[0]))
        {
            return shapedSubdivisionMode(sender, new String[0], false);
        }
        if ("3dshaped".equalsIgnoreCase(args[0]))
        {
            return shapedSubdivisionMode(sender, new String[0], true);
        }
        if ("shaped".equalsIgnoreCase(args[0]))
        {
            return shapedClaimsMode(sender, new String[0]);
        }
        FabricCommandRegistrar.sendUnavailable(sender);
        return true;
    }

    /** {@code /subdivideclaims} and {@code /claim mode 2d}: the shovel draws subdivisions. */
    boolean subdivideMode(@NotNull FabricCommandSender sender, @NotNull String @NotNull [] args)
    {
        ServerPlayer player = sender.requirePlayer();
        if (player == null || !sender.checkPermission(FabricPermissionDefaults.SUBDIVIDE_CLAIMS))
        {
            return true;
        }
        this.tools.clearSelection(player);
        this.modes.set(player.getUUID(), FabricClaimModes.Mode.SUBDIVIDE);
        sender.send(TextMode.INSTRUCTION, MessageKey.SUBDIVISION_MODE);
        sender.send(TextMode.INSTRUCTION, MessageKey.SUBDIVISION_VIDEO_2, sender.format(MessageKey.SUBDIVISION_VIDEO_URL));
        return true;
    }

    /** {@code /3dsubdivideclaims} and {@code /claim mode 3d}: the shovel draws height-limited subdivisions. */
    boolean subdivide3DMode(@NotNull FabricCommandSender sender, @NotNull String @NotNull [] args)
    {
        ServerPlayer player = sender.requirePlayer();
        if (player == null)
        {
            return true;
        }
        if (!this.settings.tools().allow3DSubdivisions())
        {
            sender.sendError(MessageKey.SUBDIVISIONS_3D_DISABLED);
            return true;
        }
        if (!sender.checkPermission(FabricPermissionDefaults.SUBDIVIDE_CLAIMS_3D))
        {
            return true;
        }
        this.tools.clearSelection(player);
        this.modes.set(player.getUUID(), FabricClaimModes.Mode.SUBDIVIDE_3D);
        sender.send(TextMode.INSTRUCTION, MessageKey.SUBDIVISION_MODE_3D);
        sender.send(TextMode.INSTRUCTION, MessageKey.SUBDIVISION_VIDEO_2, sender.format(MessageKey.SUBDIVISION_VIDEO_URL));
        return true;
    }

    boolean shapedSubdivisionMode(
            @NotNull FabricCommandSender sender, @NotNull String @NotNull [] args, boolean threeDimensional)
    {
        if (args.length != 0) return false;
        ServerPlayer player = sender.requirePlayer();
        if (player == null) return true;
        MessageKey denied = ShapedSubdivisionDraft.denial(this.settings.tools(), threeDimensional, sender::hasPermission);
        if (denied != null)
        {
            sender.sendError(denied);
            return true;
        }
        this.tools.clearSelection(player);
        this.modes.set(player.getUUID(), threeDimensional
                ? FabricClaimModes.Mode.SHAPED_SUBDIVIDE_3D : FabricClaimModes.Mode.SHAPED_SUBDIVIDE);
        sender.send(TextMode.INSTRUCTION, threeDimensional
                ? MessageKey.SHAPED_SUBDIVISION_MODE_3D : MessageKey.SHAPED_SUBDIVISION_MODE);
        this.visualization.visualizeNearbyClaims(player, FabricVersionCompat.level(player));
        return true;
    }

    /** {@code /shapedclaims} and {@code /claim mode shaped}. */
    boolean shapedClaimsMode(@NotNull FabricCommandSender sender, @NotNull String @NotNull [] args)
    {
        ServerPlayer player = sender.requirePlayer();
        if (player == null || !sender.checkPermission(FabricPermissionDefaults.SHAPED_CLAIMS))
        {
            return true;
        }
        if (args.length != 0)
        {
            return false;
        }
        if (!this.settings.tools().shaped().allowShapedClaims())
        {
            sender.sendError(MessageKey.SHAPED_CLAIMS_DISABLED);
            return true;
        }

        this.tools.clearSelection(player);
        this.modes.set(player.getUUID(), FabricClaimModes.Mode.SHAPED);
        sender.send(TextMode.INSTRUCTION, MessageKey.SHAPED_CLAIMS_MODE);
        int found = this.visualization.visualizeNearbyClaims(player, FabricVersionCompat.level(player));
        if (found > 0)
        {
            sender.send(TextMode.INFO, MessageKey.SHOW_NEARBY_CLAIMS, String.valueOf(found));
        }
        return true;
    }

    /** {@code /extendclaim <blocks>}, including the {@code /expandclaim} and {@code /resizeclaim} aliases. */
    boolean extendClaim(@NotNull FabricCommandSender sender, @NotNull String @NotNull [] args)
    {
        ServerPlayer player = sender.requirePlayer();
        if (player == null || !sender.checkPermission(FabricPermissionDefaults.EXTEND_CLAIM))
        {
            return true;
        }
        if (args.length != 1)
        {
            return false;
        }

        final int amount;
        try
        {
            amount = Integer.parseInt(args[0]);
        }
        catch (NumberFormatException invalidAmount)
        {
            return false;
        }
        return this.tools.extendClaim(player, amount);
    }

    /**
     * {@code /restrictsubclaim}: in a subdivision, stops it inheriting its parent's trust or lets it
     * again; in a claim, does that for all of its subdivisions, now and to come. It takes manage
     * trust in the claim, or the administrative claims permission in staff space.
     */
    boolean restrictSubclaim(@NotNull FabricCommandSender sender, @NotNull String @NotNull [] args)
    {
        ServerPlayer player = sender.requirePlayer();
        if (player == null || !sender.checkPermission(FabricPermissionDefaults.RESTRICT_SUBCLAIM))
        {
            return true;
        }
        if (args.length > 0)
        {
            return false;
        }

        ClaimSnapshot claim = this.claims.findClaimAt(FabricVersionCompat.level(player), player.blockPosition());
        if (claim == null || claim.id() == null)
        {
            sender.sendError(MessageKey.STAND_IN_SUBCLAIM);
            return true;
        }
        if (this.claims.isAdminSubdivision(claim) && !sender.hasPermission(FabricPermissionDefaults.ADMIN_CLAIMS))
        {
            sender.sendError(MessageKey.ADMIN_SUBDIVISION_RESTRICTED);
            return true;
        }
        ClaimSnapshot decides = claim.parentId() == null ? claim : this.claims.claimById(claim.parentId());
        if (decides == null || !this.claims.allows(decides, player, ClaimTrustLevel.MANAGE))
        {
            sender.sendError(MessageKey.ONLY_OWNERS_MODIFY_CLAIMS,
                    this.feedback.ownerName(player, decides == null ? claim : decides));
            return true;
        }

        if (this.claims.isNested(claim))
        {
            sender.sendError(MessageKey.HAS_SUBCLAIM_RESTRICTION);
            return true;
        }
        try
        {
            if (claim.parentId() == null)
            {
                Boolean restricted = this.claims.toggleNewSubdivisionRestriction(claim.id());
                if (restricted != null)
                {
                    sender.send(TextMode.SUCCESS, restricted
                            ? MessageKey.MAIN_CLAIM_SUBDIVISION_INHERIT_DISABLED
                            : MessageKey.MAIN_CLAIM_SUBDIVISION_INHERIT_ENABLED);
                }
            }
            else
            {
                Boolean restricted = this.claims.toggleSubdivisionRestriction(claim.id());
                if (restricted != null)
                {
                    sender.send(TextMode.SUCCESS,
                            restricted ? MessageKey.SUBCLAIM_RESTRICTED : MessageKey.SUBCLAIM_UNRESTRICTED);
                }
            }
        }
        catch (IOException exception)
        {
            this.logger.error("Could not save claim {} after {} changed its subdivision restriction.",
                    claim.id(), sender.name(), exception);
            sender.sendText(TextMode.ERROR, "Could not save the claim: " + exception.getMessage());
        }
        return true;
    }

    /** {@code /aclaim mode admin} and {@code /adminclaims}. */
    boolean adminMode(@NotNull FabricCommandSender sender, @NotNull String @NotNull [] args)
    {
        ServerPlayer player = sender.requirePlayer();
        if (player == null)
        {
            return true;
        }
        if (args.length > 1)
        {
            return false;
        }
        if (args.length == 0 || "admin".equalsIgnoreCase(args[0]))
        {
            if (sender.checkPermission(FabricPermissionDefaults.ADMIN_CLAIMS))
            {
                this.tools.clearSelection(player);
                this.modes.set(player.getUUID(), FabricClaimModes.Mode.ADMIN);
                sender.send(TextMode.SUCCESS, MessageKey.ADMIN_CLAIMS_MODE);
            }
            return true;
        }
        if ("admin3d".equalsIgnoreCase(args[0]))
        {
            FabricCommandRegistrar.sendUnavailable(sender);
            return true;
        }
        return false;
    }

    private static final class PendingPvpToggle
    {
        private final long claimId;
        private final boolean enable;

        private PendingPvpToggle(long claimId, boolean enable)
        {
            this.claimId = claimId;
            this.enable = enable;
        }
    }

    /** {@code /claimexplosions [on|off]}: whether explosions may damage the claim. */
    boolean claimExplosions(@NotNull FabricCommandSender sender, @NotNull String @NotNull [] args)
    {
        return toggleExplosions(sender, args, ClaimFlag.EXPLOSIONS);
    }

    /** {@code /witherexplosions [on|off]}: whether wither explosions may damage the claim. */
    boolean witherExplosions(@NotNull FabricCommandSender sender, @NotNull String @NotNull [] args)
    {
        return toggleExplosions(sender, args, ClaimFlag.WITHER_EXPLOSIONS);
    }

    /** {@code /claimglow [on|off]}: toggle glowing claim borders for this player. */
    boolean claimGlow(@NotNull FabricCommandSender sender, @NotNull String @NotNull [] args)
    {
        ServerPlayer player = sender.requirePlayer();
        if (player == null || !sender.checkPermission(FabricPermissionDefaults.GLOW))
        {
            return true;
        }

        boolean newValue;
        if (args.length == 0)
        {
            try
            {
                newValue = !this.claims.claimBlockService().glowEnabled(player.getUUID());
            }
            catch (IOException exception)
            {
                sender.sendText(TextMode.ERROR, "Something went wrong.");
                return true;
            }
        }
        else if (args.length == 1 && "on".equalsIgnoreCase(args[0]))
        {
            newValue = true;
        }
        else if (args.length == 1 && "off".equalsIgnoreCase(args[0]))
        {
            newValue = false;
        }
        else if (args.length == 1 && "toggle".equalsIgnoreCase(args[0]))
        {
            try
            {
                newValue = !this.claims.claimBlockService().glowEnabled(player.getUUID());
            }
            catch (IOException exception)
            {
                sender.sendText(TextMode.ERROR, "Something went wrong.");
                return true;
            }
        }
        else
        {
            return false;
        }

        try
        {
            this.claims.claimBlockService().setGlowEnabled(player.getUUID(), newValue);
            this.visualization.refreshGlow(player);
            sender.sendText(TextMode.SUCCESS, "Glow " + (newValue ? "enabled" : "disabled") + ".");
        }
        catch (IOException exception)
        {
            sender.sendText(TextMode.ERROR, "Something went wrong.");
        }
        return true;
    }

    /** {@code /gpglow [on|off|toggle]}: toggle the global visualization glow setting. */
    boolean gpGlow(@NotNull FabricCommandSender sender, @NotNull String @NotNull [] args)
    {
        ServerPlayer player = sender.requirePlayer();
        if (player == null || !sender.checkPermission(FabricPermissionDefaults.DEBUG))
        {
            return true;
        }

        Boolean newState;
        if (args.length == 0 || (args.length == 1 && "toggle".equalsIgnoreCase(args[0])))
        {
            newState = !this.settings.tools().visualizationGlow();
        }
        else if (args.length == 1 && "on".equalsIgnoreCase(args[0]))
        {
            newState = true;
        }
        else if (args.length == 1 && "off".equalsIgnoreCase(args[0]))
        {
            newState = false;
        }
        else
        {
            return false;
        }

        if (this.settings.setVisualizationGlow(newState))
        {
            this.visualization.refreshGlow(sender.server());
            sender.sendText(TextMode.SUCCESS, "Visualization glow " + (newState ? "enabled" : "disabled") + " globally.");
        }
        else
        {
            sender.sendText(TextMode.ERROR, "Unable to save configuration file.");
        }
        return true;
    }

    private boolean toggleExplosions(
            @NotNull FabricCommandSender sender,
            @NotNull String @NotNull [] args,
            @NotNull ClaimFlag flag)
    {
        boolean wither = flag == ClaimFlag.WITHER_EXPLOSIONS;
        ServerPlayer player = sender.requirePlayer();
        if (player == null || !sender.checkPermission(
                wither ? FabricPermissionDefaults.WITHER_EXPLOSIONS : FabricPermissionDefaults.CLAIM_EXPLOSIONS))
        {
            return true;
        }

        ClaimSnapshot claim = this.claims.findClaimAt(FabricVersionCompat.level(player), player.blockPosition());
        if (claim == null || claim.id() == null)
        {
            sender.sendError(MessageKey.DELETE_CLAIM_MISSING);
            return true;
        }
        // As on Paper, anyone who may build in the claim may decide what explosions do to it.
        if (!this.claims.allows(claim, player, ClaimTrustLevel.BUILD))
        {
            sender.sendError(MessageKey.NO_BUILD_PERMISSION, this.feedback.ownerName(player, claim));
            return true;
        }
        if (args.length > 1)
        {
            return false;
        }

        boolean allowed;
        if (args.length == 1 && "on".equalsIgnoreCase(args[0]))
        {
            allowed = true;
        }
        else if (args.length == 1 && "off".equalsIgnoreCase(args[0]))
        {
            allowed = false;
        }
        else if (args.length == 1)
        {
            return false;
        }
        else
        {
            allowed = !Boolean.TRUE.equals(this.claims.flag(claim.id(), flag));
        }

        try
        {
            this.claims.setFlag(claim.id(), flag, allowed);
        }
        catch (IOException exception)
        {
            this.logger.error("Could not save claim {} after {} changed its explosion setting.",
                    claim.id(), sender.name(), exception);
            sender.sendText(TextMode.ERROR, "Could not save the claim: " + exception.getMessage());
            return true;
        }
        MessageKey result = wither
                ? allowed ? MessageKey.WITHER_EXPLOSIONS_ENABLED : MessageKey.WITHER_EXPLOSIONS_DISABLED
                : allowed ? MessageKey.EXPLOSIVES_ENABLED : MessageKey.EXPLOSIVES_DISABLED;
        sender.send(TextMode.SUCCESS, result);
        return true;
    }

    /**
     * {@code /claim alerts [on|off]}: whether the owner hears about pistons and fluids stopped at the
     * border of the claim the player stands in. Paper lets anyone standing in a claim mute its alerts;
     * here it takes someone who may edit the claim.
     */
    boolean claimAlerts(@NotNull FabricCommandSender sender, @NotNull String @NotNull [] args)
    {
        ServerPlayer player = sender.requirePlayer();
        if (player == null || !sender.checkPermission(FabricPermissionDefaults.CLAIM_ALERTS))
        {
            return true;
        }

        ClaimSnapshot claim = this.claims.findClaimAt(FabricVersionCompat.level(player), player.blockPosition());
        Boolean requested = alertsSwitch(args);
        if (claim == null || claim.id() == null || (args.length > 0 && requested == null))
        {
            sender.sendError(MessageKey.CLAIM_ALERTS_USAGE);
            return true;
        }
        if (!this.claims.allows(claim, player, ClaimTrustLevel.EDIT))
        {
            sender.sendError(MessageKey.NOT_YOUR_CLAIM);
            return true;
        }

        boolean enable = requested != null ? requested : !Boolean.TRUE.equals(this.claims.flag(claim.id(), ClaimFlag.ALERTS));
        try
        {
            this.claims.setFlag(claim.id(), ClaimFlag.ALERTS, enable);
        }
        catch (IOException exception)
        {
            this.logger.error("Could not save claim {} after {} changed its alerts.", claim.id(), sender.name(), exception);
            sender.sendText(TextMode.ERROR, "Could not save the claim: " + exception.getMessage());
            return true;
        }
        sender.send(enable ? TextMode.SUCCESS : TextMode.WARNING,
                enable ? MessageKey.CLAIM_ALERTS_ENABLED : MessageKey.CLAIM_ALERTS_DISABLED);
        return true;
    }

    /**
     * {@code /claimtogglealerts [on|off]}: alerts for every claim the player owns, subdivisions
     * included. Without an argument it flips the claim the player stands in, and turns alerts off
     * when they stand in none, as on Paper.
     */
    boolean toggleAllClaimAlerts(@NotNull FabricCommandSender sender, @NotNull String @NotNull [] args)
    {
        ServerPlayer player = sender.requirePlayer();
        if (player == null || !sender.checkPermission(FabricPermissionDefaults.TOGGLE_CLAIM_ALERTS))
        {
            return true;
        }

        Boolean requested = alertsSwitch(args);
        if (args.length > 0 && requested == null)
        {
            sender.sendError(MessageKey.CLAIM_ALERTS_USAGE);
            return true;
        }
        boolean enable;
        if (requested != null)
        {
            enable = requested;
        }
        else
        {
            ClaimSnapshot current = this.claims.findClaimAt(FabricVersionCompat.level(player), player.blockPosition());
            enable = current != null && current.id() != null
                    && !Boolean.TRUE.equals(this.claims.flag(current.id(), ClaimFlag.ALERTS));
        }

        Set<Long> claimIds = this.claims.descendantIds(this.claims.topLevelClaimsOwnedBy(player.getUUID()));
        try
        {
            this.claims.setFlag(claimIds, ClaimFlag.ALERTS, enable);
        }
        catch (IOException exception)
        {
            this.logger.error("Could not save the claims of {} after they changed their alerts.", sender.name(), exception);
            sender.sendText(TextMode.ERROR, "Could not save your claims: " + exception.getMessage());
            return true;
        }
        sender.send(enable ? TextMode.SUCCESS : TextMode.WARNING,
                enable ? MessageKey.CLAIM_ALERTS_ENABLED_GLOBAL : MessageKey.CLAIM_ALERTS_DISABLED_GLOBAL);
        return true;
    }

    /** @return the on or off the player typed, or null for no argument or one Paper does not know */
    private static @Nullable Boolean alertsSwitch(@NotNull String @NotNull [] args)
    {
        if (args.length == 0)
        {
            return null;
        }
        switch (args[0].toLowerCase(Locale.ROOT))
        {
            case "on":
            case "enable":
            case "true":
                return Boolean.TRUE;
            case "off":
            case "disable":
            case "false":
                return Boolean.FALSE;
            default:
                return null;
        }
    }

    /** Paper's {@code getfriendlyLocationString} for a claim's lesser corner. */
    static @NotNull String friendlyLocation(@NotNull ClaimSnapshot claim)
    {
        ClaimBounds bounds = claim.bounds();
        return claim.worldKey() + ": x" + bounds.minX() + ", z" + bounds.minZ();
    }
}
