package com.griefprevention.messages;

import org.jetbrains.annotations.NotNull;

/**
 * Message keys shared with the Paper plugin's {@code Messages} enum.
 *
 * <p>The key name and default value must match the Paper entry exactly so a single {@code messages.yml}
 * serves both platforms.
 */
public enum MessageKey
{
    NO_BUILD_PERMISSION("NoBuildPermission", "You don't have {0}'s permission to build here."),
    NO_ACCESS_PERMISSION("NoAccessPermission", "You don't have {0}'s permission to use that."),
    NO_CONTAINERS_PERMISSION("NoContainersPermission", "You don't have {0}'s permission to use that."),
    NO_MANAGE_TRUST("NoManageTrust", "You don't have {0}'s permission to manage permissions here."),
    ONLY_OWNERS_MODIFY_CLAIMS("OnlyOwnersModifyClaims", "Only {0} can modify this claim."),
    OWNER_NAME_FOR_ADMIN_CLAIMS("OwnerNameForAdminClaims", "an administrator"),
    NOT_YOUR_CLAIM("NotYourClaim", "This isn't your claim."),
    CLAIM_CREATION_FAILED_OVER_CLAIM_COUNT_LIMIT(
            "ClaimCreationFailedOverClaimCountLimit",
            "You've reached your limit on land claims.  Use /abandonclaim to remove one before creating another."),
    NEW_CLAIM_TOO_NARROW(
            "NewClaimTooNarrow",
            "This claim would be too small.  Any claim must be at least {0} blocks wide."),
    CREATE_CLAIM_INSUFFICIENT_BLOCKS(
            "CreateClaimInsufficientBlocks",
            "You don't have enough blocks to claim that entire area.  You need {0} more blocks."),
    CREATE_CLAIM_FAIL_OVERLAP_SHORT(
            "CreateClaimFailOverlapShort",
            "Your selected area overlaps an existing claim."),
    RESIZE_CLAIM_TOO_NARROW(
            "ResizeClaimTooNarrow",
            "This new size would be too small.  Claims must be at least {0} blocks wide."),
    RESIZE_NEED_MORE_BLOCKS(
            "ResizeNeedMoreBlocks",
            "You don't have enough blocks for this size.  You need {0} more."),
    RESIZE_FAIL_OVERLAP(
            "ResizeFailOverlap",
            "Can't resize here because it would overlap another nearby claim."),
    PVP_TOGGLE_NOT_ENABLED(
            "PvpToggleNotEnabled",
            "PvP toggle commands are not enabled."),
    PVP_TOGGLE_NOT_ENABLED_FOR_CLAIM_TYPE(
            "PvpToggleNotEnabledForClaimType",
            "PvP cannot be toggled in this type of claim."),
    PVP_TOGGLE_USAGE(
            "PvpToggleUsage",
            "Usage: /claim pvp [true|false|on|off] [confirm]"),
    PVP_TOGGLE_ALREADY_ENABLED(
            "PvpToggleAlreadyEnabled",
            "PvP is already enabled in this {0}."),
    PVP_TOGGLE_ALREADY_DISABLED(
            "PvpToggleAlreadyDisabled",
            "PvP is already disabled in this {0}."),
    CONFIRM_PVP_TOGGLE_ENABLED_NO_FEE(
            "ConfirmPvpToggleEnabledNoFee",
            "Do you want to enable PvP in this {0}?"),
    CONFIRM_PVP_TOGGLE_DISABLED_NO_FEE(
            "ConfirmPvpToggleDisabledNoFee",
            "Do you want to disable PvP in this {0}?"),
    CONFIRM_PVP_TOGGLE_ENABLED_WITH_FEE(
            "ConfirmPvpToggleEnabledWithFee",
            "Do you want to pay {0} to enable PvP in this {1}?"),
    CONFIRM_PVP_TOGGLE_DISABLED_WITH_FEE(
            "ConfirmPvpToggleDisabledWithFee",
            "Do you want to pay {0} to disable PvP in this {1}?"),
    CONFIRM_PVP_TOGGLE_INSTRUCTION(
            "ConfirmPvpToggleInstruction",
            "Type /claim pvp {0} confirm or /claimpvpconfirm to confirm."),
    NO_PENDING_PVP_TOGGLE(
            "NoPendingPvpToggle",
            "No pending PvP toggle to confirm."),
    PENDING_PVP_TOGGLE_EXPIRED(
            "PendingPvpToggleExpired",
            "Your pending PvP toggle has expired. Please try again."),
    PVP_TOGGLE_ENABLED_WITH_FEE(
            "PvPToggleEnabledWithFee",
            "PvP enabled in this {0} for {1}."),
    PVP_TOGGLE_DISABLED_WITH_FEE(
            "PvPToggleDisabledWithFee",
            "PvP disabled in this {0} for {1}."),
    PVP_TOGGLE_ENABLED(
            "PvPToggleEnabled",
            "PvP enabled in this {0}."),
    PVP_TOGGLE_DISABLED(
            "PvPToggleDisabled",
            "PvP disabled in this {0}."),
    CLAIM_LABEL(
            "ClaimLabel",
            "claim"),
    SUBDIVISION_LABEL(
            "SubdivisionLabel",
            "subdivision"),
    NO_PERMISSION_FOR_COMMAND(
            "NoPermissionForCommand",
            "You don't have permission to do that."),
    COMMAND_REQUIRES_PLAYER("CommandRequiresPlayer", "This command can only be used by players."),
    COMMAND_NOT_FOUND("CommandNotFound", "Unknown subcommand: {0}"),
    PLAYER_NOT_FOUND_2("PlayerNotFound2", "No player by that name has logged in recently."),
    INVALID_PERMISSION_ID("InvalidPermissionID", "Please specify a player name, or a permission in [brackets]."),
    GRANT_PERMISSION_CONFIRMATION("GrantPermissionConfirmation", "Granted {0} permission to {1} {2}."),
    COLLECTIVE_PUBLIC("CollectivePublic", "the public"),
    BUILD_PERMISSION("BuildPermission", "build"),
    CONTAINERS_PERMISSION("ContainersPermission", "access containers and animals"),
    ACCESS_PERMISSION("AccessPermission", "use buttons and levers"),
    MANAGE_PERMISSION("ManagePermission", "manage permissions"),
    LOCATION_CURRENT_CLAIM("LocationCurrentClaim", "in this claim"),
    LOCATION_ALL_CLAIMS("LocationAllClaims", "in all your claims"),
    UNTRUST_INDIVIDUAL_ALL_CLAIMS(
            "UntrustIndividualAllClaims",
            "Revoked {0}'s access to ALL your claims.  To set permissions for a single claim, stand inside it."),
    UNTRUST_EVERYONE_ALL_CLAIMS(
            "UntrustEveryoneAllClaims",
            "Cleared permissions in ALL your claims.  To set permissions for a single claim, stand inside it."),
    CLEAR_PERMS_OWNER_ONLY("ClearPermsOwnerOnly", "Only the claim owner can clear all permissions."),
    UNTRUST_ALL_OWNER_ONLY("UntrustAllOwnerOnly", "Only the claim owner can clear all its permissions."),
    CLEAR_PERMISSIONS_ONE_CLAIM(
            "ClearPermissionsOneClaim",
            "Cleared permissions in this claim.  To set permission for ALL your claims, stand outside them."),
    MANAGERS_DONT_UNTRUST_MANAGERS("ManagersDontUntrustManagers", "Only the claim owner can demote a manager."),
    UNTRUST_INDIVIDUAL_SINGLE_CLAIM(
            "UntrustIndividualSingleClaim",
            "Revoked {0}'s access to this claim.  To set permissions for a ALL your claims, stand outside them."),
    TRUST_LIST_NO_CLAIM("TrustListNoClaim", "Stand inside the claim you're curious about."),
    TRUST_LIST_HEADER("TrustListHeader", "Explicit permissions here:"),
    MANAGE("Manage", "Manage"),
    BUILD("Build", "Build"),
    CONTAINERS("Containers", "Containers"),
    ACCESS("Access", "Access"),
    NEIGHBOR("Neighbor", "Neighbor"),
    HAS_SUBCLAIM_RESTRICTION("HasSubclaimRestriction", "This subclaim does not inherit permissions from the parent"),
    START_BLOCK_MATH("StartBlockMath", "{0} blocks from play + {1} bonus = {2} total."),
    CLAIMS_LIST_HEADER("ClaimsListHeader", "Claims:"),
    CONTINUE_BLOCK_MATH("ContinueBlockMath", " (-{0} blocks)"),
    END_BLOCK_MATH("EndBlockMath", " = {0} blocks left to spend"),
    CLAIMS_LIST_NO_PERMISSION(
            "ClaimsListNoPermission",
            "You don't have permission to get information about another player's land claims."),
    SUCCESSFUL_ABANDON("SuccessfulAbandon", "Claims abandoned.  You now have {0} available claim blocks."),
    UNCLAIM_CLEANUP_WARNING("UnclaimCleanupWarning", "The land you've unclaimed may be changed by other players or cleaned up by administrators.  If you've built something there you want to keep, you should reclaim it."),
    DELETE_TOP_LEVEL_CLAIM(
            "DeleteTopLevelClaim",
            "To delete a subdivision, stand inside it.  Otherwise, use /abandontoplevelclaim to delete this claim and all subdivisions."),
    CONFIRM_ABANDON_ALL_CLAIMS(
            "ConfirmAbandonAllClaims",
            "Are you sure you want to abandon ALL of your claims?  Please confirm with /abandonallclaims confirm"),
    YOU_HAVE_NO_CLAIMS("YouHaveNoClaims", "You don't have any land claims."),
    ADJUST_BLOCKS_SUCCESS(
            "AdjustBlocksSuccess",
            "Adjusted {0}'s bonus claim blocks by {1}.  New total bonus blocks: {2}."),
    ADJUST_BLOCKS_ALL_SUCCESS("AdjustBlocksAllSuccess", "Adjusted all online players' bonus claim blocks by {0}."),
    ADJUST_GROUP_BLOCKS_SUCCESS(
            "AdjustGroupBlocksSuccess",
            "Adjusted bonus claim blocks for players with the {0} permission by {1}.  New total: {2}."),
    SET_CLAIM_BLOCKS_SUCCESS("SetClaimBlocksSuccess", "Updated accrued claim blocks."),
    ADMIN_CLAIMS_MODE(
            "AdminClaimsMode",
            "Administrative claims mode active.  Any claims created will be free and editable by other administrators."),
    BASIC_3D_CLAIMS_MODE("Basic3DClaimsMode", "3D basic claims mode active. Use your shovel to mark two opposite corners at different heights. Use /basicclaims to exit."),
    BASIC_3D_CLAIMS_REQUIRED("Basic3DClaimsRequired", "3D basic claims mode active. Use your shovel to mark two opposite corners at different heights."),
    BASIC_CLAIMS_DISABLED("BasicClaimsDisabled", "Only 3D main claims are enabled. Use /3dc to create one."),
    MAXIMUM_3D_CLAIM_HEIGHT("Maximum3DClaimHeight", "3D claims can be at most {0} blocks tall."),
    CLAIM_START_3D("ClaimStart3D", "3D claim corner set. Use your shovel again at the opposite corner, including the height."),
    CLAIMS_3D_DISABLED("Claims3DDisabled", "3D player claims are disabled on this server."),
    MINIMUM_3D_CLAIM_SIZE("Minimum3DClaimSize", "3D claims must be at least {0} blocks wide, {0} blocks long, and {0} blocks tall."),
    CLAIM_DIMENSIONS_USAGE("ClaimDimensionsUsage", "Use /claim create [radius] or /claim create <width> <length> [height] with positive whole numbers."),
    CLAIM_DIMENSIONS_OUT_OF_BOUNDS("ClaimDimensionsOutOfBounds", "Those dimensions would put the claim outside the allowed world bounds."),
    BASIC_CLAIMS_MODE("BasicClaimsMode", "Returned to basic claim creation mode."),
    PLAYER_OFFLINE_TIME("PlayerOfflineTime", "  Last login: {0} days ago."),
    MINIMUM_RADIUS("MinimumRadius", "Minimum radius is {0}."),
    BLOCK_NOT_CLAIMED("BlockNotClaimed", "No one has claimed this block."),
    BLOCK_CLAIMED("BlockClaimed", "That block has been claimed by {0}."),
    SHOW_NEARBY_CLAIMS("ShowNearbyClaims", "Found {0} land claims."),
    TOO_FAR_AWAY("TooFarAway", "That's too far away."),
    CLAIMS_DISABLED_WORLD("ClaimsDisabledWorld", "Land claims are disabled in this world."),
    NO_CREATE_CLAIM_PERMISSION("NoCreateClaimPermission", "You don't have permission to claim land."),
    CLAIM_START(
            "ClaimStart",
            "Claim corner set!  Use the shovel again at the opposite corner to claim a rectangle of land.  To cancel, put your shovel away."),
    CLAIM_KIT_RECEIVED("ClaimKitReceived", "You received your claim kit."),
    CLAIM_KIT_GIVEN("ClaimKitGiven", "Gave a claim kit to {0}."),
    CLAIM_KIT_OTHER_COOLDOWN("ClaimKitOtherCooldown", "{0} can receive another kit in {1}."),
    CLAIM_KIT_OTHER_NO_SPACE("ClaimKitOtherNoSpace", "{0} needs more inventory space for the kit."),
    CLAIM_KIT_COOLDOWN("ClaimKitCooldown", "You can claim another kit in {0}."),
    CLAIM_KIT_NO_SPACE("ClaimKitNoSpace", "Make room in your inventory for the full claim kit."),
    CLAIM_KIT_INVALID("ClaimKitInvalid", "The claim kit is configured incorrectly. Contact an administrator."),
    CLAIM_KIT_DISABLED("ClaimKitDisabled", "Claim kits are disabled on this server."),
    CREATE_CLAIM_SUCCESS("CreateClaimSuccess", "Claim created!  Use /trust to share it with friends."),
    CREATE_CLAIM_FAIL_OVERLAP(
            "CreateClaimFailOverlap",
            "You can't create a claim here because it would overlap your other claim.  Use /abandonclaim to delete it, or use your shovel at a corner to resize it."),
    CREATE_CLAIM_FAIL_OVERLAP_OTHER_PLAYER(
            "CreateClaimFailOverlapOtherPlayer",
            "You can't create a claim here because it would overlap {0}'s claim."),
    RESIZE_START("ResizeStart", "Resizing claim.  Use your shovel again at the new location for this corner."),
    CLAIM_RESIZE_SUCCESS("ClaimResizeSuccess", "Claim resized.  {0} available claim blocks remaining."),
    RESIZE_CLAIM_INSUFFICIENT_AREA(
            "ResizeClaimInsufficientArea",
            "This claim would be too small.  Any claim must use at least {0} total claim blocks."),
    REMAINING_BLOCKS("RemainingBlocks", "You may claim up to {0} more blocks."),
    ABANDON_SUCCESS("AbandonSuccess", "Claim abandoned.  You now have {0} available claim blocks."),
    NO_DAMAGE_CLAIMED_ENTITY("NoDamageClaimedEntity", "That belongs to {0}."),
    CANT_FIGHT_WHILE_IMMUNE("CantFightWhileImmune", "You can't fight someone while you're protected from PvP."),
    PLAYER_IN_PVP_SAFE_ZONE("PlayerInPvPSafeZone", "That player is in a PvP safe zone."),
    NO_PISTONS_OUTSIDE_CLAIMS("NoPistonsOutsideClaims", "Warning: Pistons won't move blocks outside land claims."),
    IGNORING_CLAIMS("IgnoringClaims", "Now ignoring claims."),
    RESPECTING_CLAIMS("RespectingClaims", "Now respecting claims."),
    DELETE_CLAIM_MISSING("DeleteClaimMissing", "There's no claim here."),
    DELETION_SUBDIVISION_WARNING(
            "DeletionSubdivisionWarning",
            "This claim includes subdivisions.  If you're sure you want to delete it, use /deleteclaim again."),
    DELETE_SUCCESS("DeleteSuccess", "Claim deleted."),
    CANT_DELETE_ADMIN_CLAIM("CantDeleteAdminClaim", "You don't have permission to delete administrative claims."),
    DELETE_ALL_SUCCESS("DeleteAllSuccess", "Deleted all of {0}'s claims."),
    ALL_ADMIN_DELETED("AllAdminDeleted", "Deleted all administrative claims."),
    WORLD_NOT_FOUND("WorldNotFound", "World not found."),
    CONVERT_CLAIM_MISSING("ConvertClaimMissing", "There's no claim here.  Stand in the claim you want to convert."),
    CONVERT_CLAIM_ALREADY_ADMIN("ConvertClaimAlreadyAdmin", "This claim is already an administrative claim."),
    CONVERT_CLAIM_ALREADY_BASIC("ConvertClaimAlreadyBasic", "This claim is already a basic claim."),
    CONVERT_CLAIM_ADMIN_SUCCESS("ConvertClaimAdminSuccess", "Claim converted to an administrative claim."),
    CONVERT_CLAIM_BASIC_SUCCESS("ConvertClaimBasicSuccess", "Administrative claim converted to a basic claim you own."),
    TRANSFER_TOP_LEVEL(
            "TransferTopLevel",
            "Only top level claims (not subdivisions) may be transferred.  Stand outside of the subdivision and try again."),
    TRANSFER_CLAIM_MISSING(
            "TransferClaimMissing",
            "There's no claim here.  Stand in the administrative claim you want to transfer."),
    TRANSFER_SUCCESS("TransferSuccess", "Claim transferred."),
    TRANSFER_CLAIM_PERMISSION("TransferClaimPermission", "That command requires the administrative claims permission."),
    TRANSFER_CLAIM_NOT_ENABLED(
            "TransferClaimNotEnabled",
            "Giving claims to other players is not enabled on this server."),
    TRANSFER_CLAIM_NO_CLAIM(
            "TransferClaimNoClaim",
            "There's no claim here.  Stand in the claim you want to give away."),
    TRANSFER_CLAIM_SELF("TransferClaimSelf", "You already own this claim."),
    TRANSFER_CLAIM_RECIPIENT_NEEDS_BLOCKS(
            "TransferClaimRecipientNeedsBlocks",
            "{0} doesn't have enough claim blocks for this claim.  They need {1} more."),
    TRANSFER_CLAIM_RECIPIENT_AT_LIMIT(
            "TransferClaimRecipientAtLimit",
            "{0} already has as many claims as they are allowed."),
    CONFIRM_TRANSFER_CLAIM_NO_FEE("ConfirmTransferClaimNoFee", "Do you want to give this claim to {0}?"),
    CONFIRM_TRANSFER_CLAIM_INSTRUCTION(
            "ConfirmTransferClaimInstruction",
            "Type /transferclaim {0} confirm to confirm."),
    TRANSFER_CLAIM_SUCCESS("TransferClaimSuccess", "Gave this claim to {0}."),
    TRANSFER_CLAIM_RECEIVED("TransferClaimReceived", "{0} gave you their claim at {1}."),
    ECONOMY_DISABLED("EconomyDisabled", "Economy features are disabled on this server."),
    ECONOMY_NO_VAULT("EconomyNoVault", "Economy support requires Vault plugin to be installed."),
    ECONOMY_BUY_BLOCKS_CONFIRMATION("EconomyBuyBlocksConfirmation", "Purchased {0} claim blocks for {1}. You now have {2} claim blocks."),
    ECONOMY_SELL_BLOCKS_CONFIRMATION("EconomySellBlocksConfirmation", "Sold {0} claim blocks for {1}. You now have {2} claim blocks."),
    ECONOMY_NOT_ENOUGH_MONEY("EconomyNotEnoughMoney", "You don't have enough money. Cost: {0}, Your balance: {1}"),
    ECONOMY_NOT_ENOUGH_BLOCKS("EconomyNotEnoughBlocks", "You don't have enough claim blocks to sell. Requested: {0}, Available: {1}"),
    ECONOMY_BUY_BLOCKS_USAGE("EconomyBuyBlocksUsage", "Usage: /buyclaimblocks <amount>"),
    ECONOMY_SELL_BLOCKS_USAGE("EconomySellBlocksUsage", "Usage: /sellclaimblocks <amount>"),
    ECONOMY_INVALID_AMOUNT("EconomyInvalidAmount", "Please specify a valid positive number of blocks."),
    ECONOMY_PURCHASE_CANCELLED("EconomyPurchaseCancelled", "Purchase cancelled."),
    MAX_BONUS_REACHED("MaxBonusReached", "Can't purchase {0} more claim blocks. The server has a limit of {1} bonus claim blocks."),
    EXPLOSIVES_DISABLED(
            "ExplosivesDisabled",
            "This claim is now protected from explosions.  Use /claimexplosions again to disable."),
    EXPLOSIVES_ENABLED(
            "ExplosivesEnabled",
            "This claim is now vulnerable to explosions.  Use /claimexplosions again to re-enable protections."),
    WITHER_EXPLOSIONS_ENABLED(
            "WitherExplosionsEnabled",
            "This claim is now vulnerable to wither explosions.  Use /witherexplosions again to re-enable protections."),
    WITHER_EXPLOSIONS_DISABLED(
            "WitherExplosionsDisabled",
            "This claim is now protected from wither explosions.  Use /witherexplosions again to disable protections."),
    SUBDIVISION_MODE(
            "SubdivisionMode",
            "Subdivision mode.  Use your shovel to create subdivisions in your existing claims.  Use /basicclaims to exit."),
    SUBDIVISION_MODE_3D(
            "SubdivisionMode3D",
            "3D Subdivision mode.  Use your shovel to create 3D subdivisions in your existing claims.  Use /basicclaims to exit."),
    SURVIVAL_VIDEO_URL("SurvivalVideoURL", "&3&nbit.ly/mcgpuser&r"),
    CREATIVE_VIDEO_URL("CreativeVideoURL", "&3&nbit.ly/mcgpcrea&r"),
    SUBDIVISION_VIDEO_URL("SubdivisionVideoURL", "&3&nbit.ly/mcgpsub&r"),
    SUBDIVISION_VIDEO_2("SubdivisionVideo2", "Click for Subdivision Help: {0}"),
    SUBDIVISION_START(
            "SubdivisionStart",
            "Subdivision corner set!  Use your shovel at the location for the opposite corner of this new subdivision."),
    SUBDIVISION_SUCCESS("SubdivisionSuccess", "Subdivision created!  Use /trust to share it with friends."),
    CREATE_SUBDIVISION_OVERLAP("CreateSubdivisionOverlap", "Your selected area overlaps another subdivision."),
    CREATE_CLAIM_FAIL_OVERLAP_REGION(
            "CreateClaimFailOverlapRegion",
            "You can't claim all of this because you're not allowed to build here."),
    RESIZE_FAIL_OVERLAP_SUBDIVISION(
            "ResizeFailOverlapSubdivision",
            "You can't create a subdivision here because it would overlap another subdivision.  Consider /abandonclaim to delete it, or use your shovel at a corner to resize it."),
    RESIZE_FAIL_SUBDIVISION_EXCEEDS_PARENT(
            "ResizeFailSubdivisionExceedsParent",
            "Could not resize: Subdivision was not kept within the parent's confines on all sides causing a conflict zone appearance on the main claim."),
    RESIZE_FAIL_SUBDIVISION(
            "ResizeFailSubdivision",
            "Cannot resize claim: The new boundaries would exclude an existing subdivision. Please remove or move the subdivision first."),
    NESTED_SUBDIVISIONS_DISABLED("NestedSubdivisionsDisabled", "Nested subdivisions are disabled on this server."),
    SUBDIVISION_DEPTH_LIMIT("SubdivisionDepthLimit", "You can nest subdivisions up to {0} levels deep."),
    SUBDIVISIONS_3D_DISABLED("Subdivisions3DDisabled", "3D subdivisions are disabled on this server."),
    SUBCLAIM_RESTRICTED(
            "SubclaimRestricted",
            "This subclaim's permissions will no longer inherit from the parent claim"),
    SUBCLAIM_UNRESTRICTED("SubclaimUnrestricted", "This subclaim's permissions will now inherit from the parent claim"),
    STAND_IN_SUBCLAIM("StandInSubclaim", "You need to be standing in a subclaim to restrict it"),
    MAIN_CLAIM_SUBDIVISION_INHERIT_ENABLED(
            "MainClaimSubdivisionInheritEnabled",
            "All subdivisions in this claim will inherit permissions."),
    MAIN_CLAIM_SUBDIVISION_INHERIT_DISABLED(
            "MainClaimSubdivisionInheritDisabled",
            "All subdivisions in this claim will NOT inherit permissions."),
    ABANDON_BLOCKED_ADMIN_SUBDIVISION(
            "AbandonBlockedAdminSubdivision",
            "You can't abandon this claim: it contains an administrator's subdivision.  Talk to staff."),
    ADMIN_SUBDIVISION_RESTRICTED(
            "AdminSubdivisionRestricted",
            "That subdivision is administered by staff.  Talk to staff if you need it changed."),
    NOT_TRAPPED_HERE("NotTrappedHere", "You can build here.  Save yourself."),
    RESCUE_PENDING("RescuePending", "If you stay put for 10 seconds, you'll be teleported out.  Please wait."),
    RESCUE_ABORTED_MOVED("RescueAbortedMoved", "You moved!  Rescue cancelled."),
    TRAPPED_WONT_WORK_HERE(
            "TrappedWontWorkHere",
            "Sorry, unable to find a safe location to teleport you to.  Contact an admin."),
    CLAIM_ALERTS_ENABLED("ClaimAlertsEnabled", "Alerts enabled for this claim."),
    CLAIM_ALERTS_DISABLED("ClaimAlertsDisabled", "Alerts disabled for this claim."),
    CLAIM_ALERTS_ENABLED_GLOBAL("ClaimAlertsEnabledGlobal", "Alerts enabled for all claims."),
    CLAIM_ALERTS_DISABLED_GLOBAL("ClaimAlertsDisabledGlobal", "Alerts disabled for all claims."),
    CLAIM_ALERTS_USAGE(
            "ClaimAlertsUsage",
            "Use /claimtogglealerts on|off to toggle alerts for ALL claims, or stand in a specific claim and try again."),
    EXTERNAL_PISTON_BOUNDARY_VIOLATION(
            "ExternalPistonBoundaryViolation",
            "&6Warning: A piston tried to push a block into your claim @ x:{0} y:{1} z:{2}!"),
    INTERNAL_PISTON_BOUNDARY_VIOLATION(
            "InternalPistonBoundaryViolation",
            "&6Warning: A piston tried to push a block outside your claim @ x:{0} y:{1} z:{2}!"),
    EXTERNAL_LIQUID_BOUNDARY_VIOLATION(
            "ExternalLiquidBoundaryViolation",
            "&6Warning: Liquid tried to flow into your claim @ x:{0} y:{1} z:{2}!"),
    INTERNAL_LIQUID_BOUNDARY_VIOLATION(
            "InternalLiquidBoundaryViolation",
            "&6Warning: Liquid tried to flow out of your claim @ x:{0} y:{1} z:{2}!"),
    BOUNDARY_VIOLATION_BURST_SUMMARY(
            "BoundaryViolationBurstSummary",
            "&6Warning: {0} {1} violations near your claim @ x:{2} y:{3} z:{4}!"),
    SCROLL_RESIZE_START(
            "ScrollResizeStart",
            "Scroll resize: look at a side, then scroll up to push it away from you or down to pull it toward you. Right-click to apply; left-click or drop (Q) to cancel."),
    SCROLL_RESIZE_NEED_TOOL("ScrollResizeNeedTool", "Hold your claim tool to use scroll resize."),
    SCROLL_RESIZE_NO_CLAIM(
            "ScrollResizeNoClaim",
            "Stand in a claim, or right-click one of its corners with your claim tool, then run /scrollresize."),
    SCROLL_RESIZE_SIZE("ScrollResizeSize", "{0} x {1}"),
    SCROLL_RESIZE_SIZE_3D("ScrollResizeSize3D", "{0} x {1} x {2}"),
    SCROLL_RESIZE_BLOCKS_LEFT("ScrollResizeBlocksLeft", "{0} ({1} claim blocks left)"),
    SCROLL_RESIZE_CONFLICT(
            "ScrollResizeConflict",
            "That outline overlaps another claim or doesn't fit its parent or subdivisions. Scroll back or left-click to cancel."),
    SCROLL_RESIZE_NOT_ENOUGH_BLOCKS(
            "ScrollResizeNotEnoughBlocks",
            "You need {0} more claim blocks for that. Scroll back or left-click to cancel."),
    SCROLL_RESIZE_LIMIT("ScrollResizeLimit", "That side can't move any further."),
    SCROLL_RESIZE_CANCELLED("ScrollResizeCancelled", "Scroll resize cancelled."),
    SCROLL_RESIZE_TIMED_OUT("ScrollResizeTimedOut", "Scroll resize cancelled after a minute without scrolling."),
    SCROLL_RESIZE_UNCHANGED("ScrollResizeUnchanged", "Scroll resize closed without changes."),
    SCROLL_RESIZE_CLAIM_GONE("ScrollResizeClaimGone", "That claim no longer exists."),
    SHAPED_CLAIMS_DISABLED("ShapedClaimsDisabled", "Shaped claims are disabled on this server."),
    SHAPED_CLAIMS_MODE(
            "ShapedClaimsMode",
            "Shaped claim mode. Right-click to place corners in unclaimed land or to start and extend shaped edits from claim boundaries. Boundary clicks create segment markers as needed. Use /basicclaims to exit."),
    SHAPED_CLAIM_EDIT_MESSAGE("ShapedClaimEditMessage", "{0}"),
    SHAPED_CLAIM_SUCCESS("ShapedClaimSuccess", "Shaped claim created! Use /trust to share it with friends."),
    SHAPED_CLAIM_RESIZED("ShapedClaimResized", "Shaped claim resized."),
    SHAPED_CLAIMS_2D_ONLY("ShapedClaims2DOnly", "Shaped outlines can only be used on 2D claims."),
    SHAPED_SUB_CLAIMS_DISABLED("ShapedSubClaimsDisabled", "Shaped subdivisions are disabled on this server."),
    SHAPED_SUBDIVISION_MODE("ShapedSubdivisionMode", "Shaped subdivision mode. Right-click inside one of your claims to place corners, then click your first corner again to close the subdivision. Click an existing shaped subdivision's boundary to reshape it. Use /basicclaims to exit."),
    SHAPED_SUBDIVISION_MODE_3D("ShapedSubdivisionMode3D", "3D shaped subdivision mode. Place corners with the shovel. Click the first corner again to close the outline, then choose the height. Use /basicclaims to exit."),
    SHAPED_SUBDIVISION_HEIGHT("ShapedSubdivisionHeight", "Outline closed at Y={0}. Click a block above or below that level to set the other face. Both levels are included."),
    SHAPED_SUBDIVISION_NO_PARENT("ShapedSubdivisionNoParent", "Right-click inside a claim you can edit to start a shaped subdivision."),
    SHAPED_SUBDIVISION_OUTSIDE_PARENT("ShapedSubdivisionOutsideParent", "Shaped subdivisions have to stay inside the claim you're subdividing."),
    SHAPED_SUBDIVISION_ON_3D_CLAIM("ShapedSubdivisionOn3DClaim", "Shaped subdivisions only work inside top-level 2D claims."),
    SHAPED_SUBDIVISION_SUCCESS("ShapedSubdivisionSuccess", "Shaped subdivision created."),
    MUST_HOLD_MODIFICATION_TOOL_FOR_THAT("MustHoldModificationToolForThat", "You must be holding a golden shovel to do that."),
    STAND_IN_CLAIM_TO_RESIZE("StandInClaimToResize", "Stand inside the land claim you want to resize."),
    CLAIMS_EXTEND_TO_SKY("ClaimsExtendToSky", "Land claims always extend to max build height."),
    CLAIMS_EXTEND_LIMIT("ClaimsExtendLimit", "That side cannot move any further."),
    CLAIMS_AUTO_EXTEND_DOWNWARD("ClaimsAutoExtendDownward", "Land claims auto-extend deeper into the ground when you place blocks under them."),
    SURVIVAL_BASICS_VIDEO_2("SurvivalBasicsVideo2", "Click for Land Claim Help: {0}"),
    CLAIM_EXPIRY_PLAYER_HEADING("ClaimExpiryPlayerHeading", "Claim expiration for {0}:"),
    CLAIM_EXPIRY_OWNER_STATUS("ClaimExpiryOwnerStatus", "Owner: {0} ({1})"),
    CLAIM_EXPIRY_OWNER_ONLINE("ClaimExpiryOwnerOnline", "online"),
    CLAIM_EXPIRY_OWNER_OFFLINE("ClaimExpiryOwnerOffline", "offline"),
    CLAIM_EXPIRY_LAST_ACTIVE("ClaimExpiryLastActive", "Last seen: {0} ago"),
    CLAIM_EXPIRY_LAST_ACTIVE_UNKNOWN("ClaimExpiryLastActiveUnknown", "Last seen: unknown"),
    CLAIM_EXPIRY_EXPIRES_IN("ClaimExpiryExpiresIn", "Expires in: {0}"),
    CLAIM_EXPIRY_EXPIRED("ClaimExpiryExpired", "Expired {0} ago"),
    CLAIM_EXPIRY_EXEMPT("ClaimExpiryExempt", "This claim is exempt from expiration: {0}"),
    CLAIM_EXPIRY_NEVER_EXPIRES("ClaimExpiryNeverExpires", "This claim will never expire."),
    CLAIM_EXPIRY_NO_CLAIM("ClaimExpiryNoClaim", "You are not standing in a claim."),
    CLAIM_EXPIRY_PLAYER_NO_CLAIMS("ClaimExpiryPlayerNoClaims", "{0} has no claims."),
    CLAIM_EXPIRY_PLAYER_NOT_FOUND("ClaimExpiryPlayerNotFound", "Could not find player {0}."),
    TRAPPED_CHAT_KEYWORD("TrappedChatKeyword", "trapped;stuck"),
    TOO_MANY_ACTIVE_BLOCKS_IN_CLAIM("TooManyActiveBlocksInClaim", "This claim is at its limit for active block types (hoppers, spawners, beacons...).  Either make it bigger, or remove other active blocks first."),
    TRAPPED_INSTRUCTIONS("TrappedInstructions", "Are you trapped in someone's land claim?  Try the /trapped command."),
    HOW_TO_CLAIM_REGEX("HowToClaimRegex", "(^|.*\\W)how\\W.*\\W(claim|protect|lock)(\\W.*|$)"),
    CREATIVE_BASICS_VIDEO_2("CreativeBasicsVideo2", "Click for Land Claim Help: {0}"),
    RESTORE_NATURE_ACTIVATE(
            "RestoreNatureActivate",
            "Ready to restore nature!  Right-click on a block to restore an area.  Use /basicclaims to exit."),
    RESTORE_NATURE_AGGRESSIVE_ACTIVATE(
            "RestoreNatureAggressiveActivate",
            "Aggressive restore nature mode activated.  Right-click on a block to restore an area.  Use /basicclaims to exit."),
    FILL_MODE_ACTIVE(
            "FillModeActive",
            "Fill mode activated with radius {0}.  Right-click on a block to fill in an area.  Use /basicclaims to exit.");

    /** @deprecated Binary alias for 19.3.6 addons. Use {@link #SCROLL_RESIZE_START}. */
    @Deprecated
    public static final MessageKey SCROLL_RESIZE_START_CORNER = SCROLL_RESIZE_START;

    private final String key;
    private final String defaultValue;

    MessageKey(@NotNull String key, @NotNull String defaultValue)
    {
        this.key = key;
        this.defaultValue = defaultValue;
    }

    /**
     * @return the key under the {@code Messages} root of {@code messages.yml}
     */
    public @NotNull String key()
    {
        return this.key;
    }

    /**
     * @return the Paper default used when the key is absent from {@code messages.yml}
     */
    public @NotNull String defaultValue()
    {
        return this.defaultValue;
    }
}
