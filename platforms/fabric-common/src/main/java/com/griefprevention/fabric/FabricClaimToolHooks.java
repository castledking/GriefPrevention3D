package com.griefprevention.fabric;

import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.claims.ClaimSnapshot;
import com.griefprevention.claims.ClaimTrustLevel;
import com.griefprevention.claims.editor.ClaimEditIntent;
import com.griefprevention.claims.editor.ClaimEditIntentType;
import com.griefprevention.claims.editor.ClaimEditPreview;
import com.griefprevention.claims.editor.ClaimEditResult;
import com.griefprevention.claims.editor.ClaimEditSource;
import com.griefprevention.claims.editor.ClaimEditTarget;
import com.griefprevention.claims.editor.ClaimEditTargetType;
import com.griefprevention.claims.editor.ClaimEditor;
import com.griefprevention.claims.editor.ClaimEditorMode;
import com.griefprevention.claims.editor.ClaimEditorSession;
import com.griefprevention.claims.editor.ClaimEditorSkeleton;
import com.griefprevention.claims.editor.ClaimExtension;
import com.griefprevention.claims.editor.ShapedPathDraft;
import com.griefprevention.geometry.OrthogonalDirection;
import com.griefprevention.geometry.OrthogonalEdge2i;
import com.griefprevention.geometry.OrthogonalPoint2i;
import com.griefprevention.geometry.OrthogonalPolygon;
import com.griefprevention.fabric.FabricDenialFeedback.TextMode;
import com.griefprevention.messages.MessageKey;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The investigation tool (a stick by default) and the modification tool (a golden shovel), as on
 * Paper: right-click a block, or anything up to 100 blocks away, to inspect or edit claims.
 */
final class FabricClaimToolHooks
{
    /** How far away a tool can inspect or edit, as with Paper's {@code getTargetBlock(player, 100)}. */
    private static final double TOOL_REACH = 100.0D;
    /** How far past the view line a claim must reach before its corners can no longer be aimed at. */
    private static final double CORNER_VIEW_MARGIN = 2.0D;
    /** Paper waits this long after a hotbar switch, so scrolling past the shovel stays quiet. */
    private static final long EQUIP_DELAY_TICKS = 15L;
    private static final String VISUALIZE_NEARBY_PERMISSION = "griefprevention.visualizenearbyclaims";
    private static final String SEE_CLAIM_SIZE_PERMISSION = "griefprevention.seeclaimsize";
    private static final String CREATE_CLAIMS_PERMISSION = "griefprevention.createclaims";
    private static final long MILLIS_PER_DAY = 24L * 60L * 60L * 1000L;

    private final FabricClaimRepository claims;
    private final FabricFakeBlockVisualization visualization;
    private final FabricDenialFeedback feedback;
    private final FabricSettings settings;
    private final FabricClaimModes modes;
    private final FabricLastSeenStore lastSeen;
    private final FabricClaimResizer resizer;
    private final FabricRestoreNature restoreNature;
    private final Logger logger;
    private final ClaimEditor editor = new ClaimEditorSkeleton();
    private final Map<UUID, ClaimToolSession> sessions = new HashMap<>();
    private final Map<UUID, ClaimEditorSession> editorSessions = new HashMap<>();
    private final Map<UUID, ShapedSubdivisionDraft> subdivisions = new HashMap<>();
    /** Server tick at which each player last took the modification tool in hand. */
    private final Map<UUID, Long> modificationToolEquippedAt = new HashMap<>();
    private long tick;

    FabricClaimToolHooks(
            @NotNull FabricClaimRepository claims,
            @NotNull FabricFakeBlockVisualization visualization,
            @NotNull FabricDenialFeedback feedback,
            @NotNull FabricSettings settings,
            @NotNull FabricClaimModes modes,
            @NotNull FabricLastSeenStore lastSeen,
            @NotNull FabricClaimResizer resizer,
            @NotNull FabricRestoreNature restoreNature,
            @NotNull Logger logger)
    {
        this.claims = claims;
        this.visualization = visualization;
        this.feedback = feedback;
        this.settings = settings;
        this.modes = modes;
        this.lastSeen = lastSeen;
        this.resizer = resizer;
        this.restoreNature = restoreNature;
        this.logger = logger;
    }

    void register()
    {
        ModPlatform platform = ModPlatform.current();
        platform.onUseBlock((player, level, hand, hitResult) ->
                onUseBlock(player, level, hand, hitResult));
        platform.onUseItem(this::onUseItem);
        platform.onEndServerTick(this::trackModificationTool);
        platform.onPlayerDisconnect((player, server) -> {
            UUID playerId = player.getUUID();
            this.sessions.remove(playerId);
            this.editorSessions.remove(playerId);
            this.subdivisions.remove(playerId);
            this.modificationToolEquippedAt.remove(playerId);
        });
    }

    private @NotNull InteractionResult onUseBlock(
            @NotNull Player player,
            @NotNull Level level,
            @NotNull InteractionHand hand,
            @NotNull BlockHitResult hitResult)
    {
        ClaimTool tool = claimTool(player, hand);
        if (tool == null)
        {
            return InteractionResult.PASS;
        }
        if (!(level instanceof ServerLevel) || !(player instanceof ServerPlayer))
        {
            // Claim the click client-side too, so the golden shovel never predicts a dirt path.
            return InteractionResult.SUCCESS;
        }
        ServerPlayer serverPlayer = (ServerPlayer) player;
        ServerLevel serverLevel = (ServerLevel) level;

        BlockPos clicked = hitResult.getBlockPos();
        if (tool == ClaimTool.MODIFICATION)
        {
            BlockPos corner = snapToClaimCorner(serverPlayer, serverLevel, clicked);
            if (corner != null)
            {
                clicked = corner;
            }
        }

        return useTool(tool, serverPlayer, serverLevel, clicked);
    }

    /**
     * Right-clicking air. A vanilla client also sends this after every right-click on a block it
     * could reach, which the block hook already handled, so only targets beyond reach count here.
     */
    private @NotNull InteractionResult onUseItem(
            @NotNull Player player,
            @NotNull Level level,
            @NotNull InteractionHand hand)
    {
        ClaimTool tool = claimTool(player, hand);
        if (tool == null)
        {
            return InteractionResult.PASS;
        }
        if (!(level instanceof ServerLevel) || !(player instanceof ServerPlayer))
        {
            return InteractionResult.PASS;
        }
        ServerPlayer serverPlayer = (ServerPlayer) player;
        ServerLevel serverLevel = (ServerLevel) level;

        HitResult hit = serverPlayer.pick(TOOL_REACH, 1.0F, false);
        BlockPos target = null;
        if (hit instanceof BlockHitResult && hit.getType() == HitResult.Type.BLOCK)
        {
            BlockHitResult blockHit = (BlockHitResult) hit;
            double reach = serverPlayer.blockInteractionRange() + 1.0D;
            if (blockHit.getLocation().distanceToSqr(serverPlayer.getEyePosition()) <= reach * reach)
            {
                return InteractionResult.PASS;
            }
            target = blockHit.getBlockPos();
        }

        // A corner of a claim is often water or air, so the pick can miss it altogether, or land
        // on the seabed behind it. Looking for the corner the player aims at keeps those clicks on
        // the claim, as on Paper.
        if (tool == ClaimTool.MODIFICATION)
        {
            BlockPos corner = snapToClaimCorner(serverPlayer, serverLevel, target);
            if (corner != null)
            {
                target = corner;
            }
        }

        if (target == null && !(tool == ClaimTool.INVESTIGATION && serverPlayer.isShiftKeyDown()))
        {
            if (tool == ClaimTool.INVESTIGATION)
            {
                this.feedback.sendRateLimitedError(serverPlayer, MessageKey.TOO_FAR_AWAY);
                this.visualization.clear(serverPlayer);
            }
            return InteractionResult.SUCCESS;
        }
        return useTool(tool, serverPlayer, serverLevel, target);
    }

    private @NotNull InteractionResult useTool(
            @NotNull ClaimTool tool,
            @NotNull ServerPlayer player,
            @NotNull ServerLevel level,
            @Nullable BlockPos target)
    {
        if (tool == ClaimTool.INVESTIGATION)
        {
            inspect(player, level, target);
        }
        else if (target != null)
        {
            modify(player, level, target);
        }
        return InteractionResult.SUCCESS;
    }

    // ---------------------------------------------------------------------------------------------
    // Investigation tool
    // ---------------------------------------------------------------------------------------------

    private void inspect(@NotNull ServerPlayer player, @NotNull ServerLevel level, @Nullable BlockPos target)
    {
        if (!this.settings.tools().claimsEnabled(this.claims.worldKey(level)))
        {
            return;
        }

        if (player.isShiftKeyDown() && this.claims.hasPermission(player, VISUALIZE_NEARBY_PERMISSION, true))
        {
            int found = this.visualization.visualizeNearbyClaims(player, level);
            this.feedback.send(player, TextMode.INFO, MessageKey.SHOW_NEARBY_CLAIMS, String.valueOf(found));
            return;
        }
        if (target == null)
        {
            return;
        }

        // Inspecting abandons a half-finished resize, which also clears a stuck conflict display.
        ClaimToolSession session = this.sessions.get(player.getUUID());
        if (session != null && session.mode == SessionMode.RESIZE)
        {
            this.sessions.remove(player.getUUID());
        }

        ClaimSnapshot claim = this.claims.findClaimAt(level, target);
        if (claim == null)
        {
            this.feedback.send(player, TextMode.INFO, MessageKey.BLOCK_NOT_CLAIMED);
            this.visualization.clear(player);
            return;
        }

        this.feedback.send(player, TextMode.INFO, MessageKey.BLOCK_CLAIMED, this.feedback.ownerName(player, claim));
        this.visualization.visualizeClaim(player, level, claim, target);
        if (this.claims.hasPermission(player, SEE_CLAIM_SIZE_PERMISSION, FabricClaimRepository.isOperator(player)))
        {
            ClaimBounds bounds = claim.bounds();
            this.feedback.sendText(player, TextMode.INFO,
                    "  " + bounds.xLength() + "x" + bounds.zLength() + "=" + bounds.area());
        }
        showOwnerInactivity(player, claim);
    }

    /**
     * Tells staff how long ago a claim's owner was last online, as Paper does for holders of
     * {@code griefprevention.deleteclaims} or {@code griefprevention.seeinactivity}. Owners who have
     * not been seen since the store began are left out rather than shown as decades away.
     */
    private void showOwnerInactivity(@NotNull ServerPlayer player, @NotNull ClaimSnapshot claim)
    {
        UUID ownerId = this.claims.effectiveOwnerId(claim);
        if (ownerId == null
                || !(this.claims.hasPermission(player, FabricPermissionDefaults.DELETE_CLAIMS)
                || this.claims.hasPermission(player, FabricPermissionDefaults.SEE_INACTIVITY)))
        {
            return;
        }

        long now = System.currentTimeMillis();
        MinecraftServer server = FabricVersionCompat.level(player).getServer();
        Long seen = server != null && server.getPlayerList().getPlayer(ownerId) != null
                ? Long.valueOf(now)
                : this.lastSeen.lastSeen(ownerId);
        if (seen != null)
        {
            long daysElapsed = Math.max(0L, now - seen) / MILLIS_PER_DAY;
            this.feedback.send(player, TextMode.INFO, MessageKey.PLAYER_OFFLINE_TIME, String.valueOf(daysElapsed));
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Modification tool
    // ---------------------------------------------------------------------------------------------

    private void modify(@NotNull ServerPlayer player, @NotNull ServerLevel level, @NotNull BlockPos clicked)
    {
        if (!this.settings.tools().claimsEnabled(this.claims.worldKey(level)))
        {
            clearSelection(player);
            this.feedback.sendError(player, MessageKey.CLAIMS_DISABLED_WORLD);
            return;
        }

        FabricClaimModes.Mode claimMode = this.modes.toolMode(player, this.claims, this.settings.tools());
        if (claimMode.isRestoreNature())
        {
            this.restoreNature.restoreAt(player, level, clicked, claimMode);
            return;
        }

        if (!this.claims.hasPermission(player, CREATE_CLAIMS_PERMISSION, true))
        {
            clearSelection(player);
            this.feedback.sendRateLimitedError(player, MessageKey.NO_CREATE_CLAIM_PERMISSION);
            return;
        }

        if (claimMode == FabricClaimModes.Mode.BASIC_3D
                && !FabricClaimModes.checkPlayerVolume(player, this.claims, this.settings.tools(), this.feedback))
        {
            clearSelection(player);
            return;
        }

        if (claimMode == FabricClaimModes.Mode.SHAPED || claimMode.shapedSubdivision())
        {
            modifyShaped(player, level, clicked);
            return;
        }

        if (claimMode.subdivides())
        {
            boolean volume = claimMode == FabricClaimModes.Mode.SUBDIVIDE_3D;
            if (volume && !this.settings.tools().allow3DSubdivisions())
            {
                clearSelection(player);
                this.feedback.sendError(player, MessageKey.SUBDIVISIONS_3D_DISABLED);
                return;
            }
            if (!this.claims.hasPermission(player, volume ? FabricPermissionDefaults.SUBDIVIDE_CLAIMS_3D
                    : FabricPermissionDefaults.SUBDIVIDE_CLAIMS))
            {
                clearSelection(player);
                this.feedback.sendError(player, MessageKey.NO_PERMISSION_FOR_COMMAND);
                return;
            }
        }

        ClaimToolSession session = this.sessions.get(player.getUUID());
        if (session != null && !session.worldKey.equals(this.claims.worldKey(level)))
        {
            // A corner set in another world cannot pair with this one; start over from here.
            this.sessions.remove(player.getUUID());
            session = null;
        }
        if (session != null)
        {
            switch (session.mode)
            {
                case CREATE:
                    finishCreate(player, level, session, clicked, claimMode);
                    break;
                case SUBDIVIDE:
                    finishSubdivision(player, level, session, clicked);
                    break;
                default:
                    finishResize(player, level, session, clicked);
                    break;
            }
            return;
        }

        ClaimSnapshot claim = this.claims.findClaimAt(level, clicked);
        if (claim == null)
        {
            if (claimMode.subdivides())
            {
                this.feedback.sendError(player, MessageKey.BLOCK_NOT_CLAIMED);
                return;
            }
            startCreate(player, level, clicked, claimMode);
            return;
        }

        // As on Paper, managers may subdivide a claim they cannot reshape.
        boolean subdividing = claimMode.subdivides();
        boolean canEdit = canModify(player, claim);
        if (!canEdit && !(subdividing && this.claims.allows(claim, player, ClaimTrustLevel.MANAGE)))
        {
            this.feedback.sendError(player, MessageKey.CREATE_CLAIM_FAIL_OVERLAP_OTHER_PLAYER,
                    this.feedback.ownerName(player, claim));
            this.visualization.visualizeConflictBounds(player, level, claim.bounds(), clicked, claim.threeDimensional());
            return;
        }

        // Sneaking at a corner in subdivision mode starts a subdivision there instead of a resize.
        CornerSelection corner = canEdit && !(subdividing && player.isShiftKeyDown()) ? cornerSelection(claim, clicked) : null;
        if (corner != null)
        {
            startResize(player, level, claim, corner, clicked);
            return;
        }
        if (subdividing)
        {
            startSubdivision(player, level, claim, clicked);
            return;
        }

        this.feedback.sendError(player, MessageKey.CREATE_CLAIM_FAIL_OVERLAP);
        this.visualization.visualizeConflictBounds(player, level, claim.bounds(), clicked, claim.threeDimensional());
    }

    private void startCreate(
            @NotNull ServerPlayer player,
            @NotNull ServerLevel level,
            @NotNull BlockPos clicked,
            @NotNull FabricClaimModes.Mode claimMode)
    {
        // Administrative claims are free and count toward nobody's limit.
        if (claimMode != FabricClaimModes.Mode.ADMIN && this.claims.hasReachedClaimCountLimit(player))
        {
            this.visualization.clear(player);
            this.feedback.sendError(player, MessageKey.CLAIM_CREATION_FAILED_OVER_CLAIM_COUNT_LIMIT);
            return;
        }

        boolean volume = claimMode == FabricClaimModes.Mode.BASIC_3D;
        this.sessions.put(player.getUUID(), ClaimToolSession.create(this.claims.worldKey(level), clicked, volume));
        this.visualization.visualizeInitializeBounds(player, level, selectionBounds(level, clicked, clicked, volume), clicked, volume);
        this.feedback.send(player, TextMode.INSTRUCTION, volume ? MessageKey.CLAIM_START_3D : MessageKey.CLAIM_START);
    }

    private void finishCreate(
            @NotNull ServerPlayer player,
            @NotNull ServerLevel level,
            @NotNull ClaimToolSession session,
            @NotNull BlockPos clicked,
            @NotNull FabricClaimModes.Mode claimMode)
    {
        boolean volume = session.threeDimensional;
        if (volume != (claimMode == FabricClaimModes.Mode.BASIC_3D))
        {
            clearSelection(player);
            return;
        }
        ClaimBounds bounds = selectionBounds(level, session.firstCorner, clicked, volume);
        if (volume && !FabricClaimResizer.checkVolumeSize(player, level, bounds, this.settings.tools(), this.feedback))
            return;
        boolean adminClaim = claimMode == FabricClaimModes.Mode.ADMIN;
        MessageKey denied = adminClaim ? null : FabricClaimResizer.creationDenial(
                volume, bounds.yHeight(), this.settings.tools());
        if (denied != null)
        {
            this.feedback.sendError(player, denied, String.valueOf(this.settings.tools().maximum3DClaimHeight()));
            return;
        }
        int minimumWidth = this.settings.tools().minimumWidth();
        if (!volume && (bounds.xLength() < minimumWidth || bounds.zLength() < minimumWidth))
        {
            // Paper stays quiet for a 1-wide selection: it is the second event of a double click.
            if (bounds.xLength() != 1 && bounds.zLength() != 1)
            {
                this.feedback.sendError(player, MessageKey.NEW_CLAIM_TOO_NARROW, String.valueOf(minimumWidth));
            }
            return;
        }
        int minimumArea = this.settings.tools().minimumArea();
        if (!volume && bounds.area() < minimumArea)
        {
            this.feedback.sendError(player, MessageKey.RESIZE_CLAIM_INSUFFICIENT_AREA, String.valueOf(minimumArea));
            return;
        }

        try
        {
            FabricClaimRepository.CreateClaimResult result = volume
                    ? this.claims.createPlayerVolume(session.worldKey, bounds, player.getUUID(), player)
                    : this.claims.createClaim(level, session.firstCorner, clicked, adminClaim ? null : player.getUUID(), player);
            if (result.hasReachedClaimCountLimit())
            {
                this.sessions.remove(player.getUUID());
                this.visualization.clear(player);
                this.feedback.sendError(player, MessageKey.CLAIM_CREATION_FAILED_OVER_CLAIM_COUNT_LIMIT);
                return;
            }
            if (result.hasInsufficientClaimBlocks())
            {
                this.visualization.visualizeInitializeBounds(player, level, bounds, clicked, volume);
                this.feedback.sendError(
                        player,
                        MessageKey.CREATE_CLAIM_INSUFFICIENT_BLOCKS,
                        String.valueOf(result.blocksNeeded()));
                return;
            }
            ClaimSnapshot created = result.createdClaim();
            if (created == null)
            {
                ClaimSnapshot overlapping = result.overlappingClaim();
                this.visualization.visualizeConflictBounds(
                        player, level, overlapping == null ? bounds : overlapping.bounds(), clicked,
                        overlapping == null ? volume : overlapping.threeDimensional());
                this.feedback.sendError(player, MessageKey.CREATE_CLAIM_FAIL_OVERLAP_SHORT);
                return;
            }

            this.sessions.remove(player.getUUID());
            this.feedback.send(player, TextMode.SUCCESS, MessageKey.CREATE_CLAIM_SUCCESS);
            this.visualization.visualizeClaim(player, level, created, clicked);
        }
        catch (IOException e)
        {
            player.sendSystemMessage(Component.literal("Could not save claim: " + e.getMessage()), true);
        }
    }

    /**
     * Draws a shaped claim with the shared orthogonal editor. Right-click corners in order, then
     * click the first corner again to close the outline. Clicking an existing 2D claim boundary
     * starts a reshape instead.
     */
    private void modifyShaped(
            @NotNull ServerPlayer player,
            @NotNull ServerLevel level,
            @NotNull BlockPos clicked)
    {
        FabricClaimModes.Mode mode = this.modes.mode(player.getUUID());
        boolean threeDimensional = mode == FabricClaimModes.Mode.SHAPED_SUBDIVIDE_3D;
        if (mode.shapedSubdivision())
        {
            MessageKey denied = ShapedSubdivisionDraft.denial(this.settings.tools(), threeDimensional,
                    permission -> this.claims.hasPermission(player, permission));
            if (denied != null)
            {
                clearSelection(player);
                this.feedback.sendError(player, denied);
                return;
            }
        }
        else if (!this.settings.tools().shaped().allowShapedClaims())
        {
            this.feedback.sendError(player, MessageKey.SHAPED_CLAIMS_DISABLED);
            clearSelection(player);
            return;
        }

        ClaimEditorSession session = this.editorSessions.get(player.getUUID());
        if (session != null && session.openPath() != null)
        {
            Long targetId = session.activeTarget() == null ? null : session.activeTarget().claimId();
            ClaimSnapshot target = targetId == null ? null : this.claims.claimById(targetId);
            if (targetId != null && (target == null || !target.worldKey().equals(this.claims.worldKey(level))))
            {
                this.editorSessions.remove(player.getUUID());
                this.visualization.clear(player);
                this.feedback.sendError(player, MessageKey.SCROLL_RESIZE_CLAIM_GONE);
                return;
            }
            addShapedCorner(player, level, session, target, clicked);
            return;
        }

        ShapedSubdivisionDraft draft = this.subdivisions.get(player.getUUID());
        ClaimSnapshot claim = draft == null ? this.claims.findClaimAt(level, clicked) : this.claims.claimById(draft.parentId);
        // A new outline belongs to the original parent, even if its next column intersects a sibling
        // at another height. Only the first click may instead select an existing outline for editing.
        if (mode.shapedSubdivision() && (draft != null || !ShapedSubdivisionDraft.startsReshape(
                claim, threeDimensional, clicked.getX(), clicked.getZ(), player.isShiftKeyDown())))
        {
            modifyShapedSubdivision(player, level, clicked, claim, draft, threeDimensional);
            return;
        }
        if (claim == null)
        {
            if (!this.settings.tools().allowBasicClaims())
            {
                clearSelection(player);
                this.feedback.sendError(player, MessageKey.BASIC_CLAIMS_DISABLED);
                return;
            }
            if (this.claims.hasReachedClaimCountLimit(player))
            {
                this.visualization.clear(player);
                this.feedback.sendError(player, MessageKey.CLAIM_CREATION_FAILED_OVER_CLAIM_COUNT_LIMIT);
                return;
            }
            session = ClaimEditorSession.idle(player.getUUID())
                    .withMode(ClaimEditorMode.SHAPED, ClaimEditSource.TOOL)
                    .withTarget(new ClaimEditTarget(ClaimEditTargetType.NEW_PARENT_CLAIM, null));
            addShapedCorner(player, level, session, null, clicked);
            return;
        }

        if (!canModify(player, claim))
        {
            this.feedback.sendError(player, MessageKey.NOT_YOUR_CLAIM);
            this.visualization.visualizeConflictBounds(player, level, claim.bounds(), clicked);
            return;
        }
        if (claim.parentId() != null && !this.settings.tools().shaped().allowShapedSubdivisions())
        {
            this.feedback.sendError(player, MessageKey.SHAPED_SUB_CLAIMS_DISABLED);
            this.visualization.visualizeClaim(player, level, claim, clicked);
            return;
        }
        if (claim.threeDimensional() && !threeDimensional)
        {
            this.feedback.sendError(player, MessageKey.SHAPED_CLAIMS_2D_ONLY);
            this.visualization.visualizeClaim(player, level, claim, clicked);
            return;
        }

        ClaimBounds bounds = claim.bounds();
        OrthogonalPolygon polygon = bounds.isShaped()
                ? bounds.polygon()
                : OrthogonalPolygon.fromRectangle(bounds.minX(), bounds.minZ(), bounds.maxX(), bounds.maxZ());
        ClaimEditTargetType targetType = claim.parentId() == null
                ? ClaimEditTargetType.EXISTING_PARENT_CLAIM
                : ClaimEditTargetType.EXISTING_SUBDIVISION_CLAIM;
        session = ClaimEditorSession.idle(player.getUUID())
                .withMode(ClaimEditorMode.SHAPED, ClaimEditSource.TOOL)
                .withTarget(new ClaimEditTarget(targetType, claim.id()))
                .withPreview(new ClaimEditPreview(
                        polygon, null, Collections.emptyList(), null, Collections.emptyList(),
                        Collections.emptyList(), Collections.emptyList()));
        addShapedCorner(player, level, session, claim, clicked);
    }

    private void modifyShapedSubdivision(
            @NotNull ServerPlayer player, @NotNull ServerLevel level, @NotNull BlockPos clicked,
            @Nullable ClaimSnapshot parent, @Nullable ShapedSubdivisionDraft draft, boolean threeDimensional)
    {
        MessageKey problem = ShapedSubdivisionDraft.parentProblem(parent, threeDimensional);
        if (draft != null && (!draft.worldKey.equals(this.claims.worldKey(level)) || parent == null
                || !draft.worldKey.equals(parent.worldKey()) || threeDimensional != draft.threeDimensional))
        {
            problem = MessageKey.SCROLL_RESIZE_CLAIM_GONE;
        }
        if (problem != null)
        {
            clearSelection(player);
            this.feedback.sendError(player, problem);
            return;
        }
        if (rejectNesting(player, this.claims.nestingProblem(parent))) return;
        // Managers may subdivide. A lost grant, transfer or restriction must take effect mid-draft.
        if (!canModify(player, parent) && !this.claims.allows(parent, player, ClaimTrustLevel.MANAGE))
        {
            clearSelection(player);
            this.feedback.sendError(player, MessageKey.NOT_YOUR_CLAIM);
            return;
        }
        if (draft == null)
        {
            draft = new ShapedSubdivisionDraft(player.getUUID(), parent, clicked.getY(), threeDimensional);
            this.subdivisions.put(player.getUUID(), draft);
        }

        if (!draft.closed())
        {
            ClaimEditResult result = draft.addCorner(this.editor, parent, clicked.getX(), clicked.getZ());
            if (result == null)
            {
                this.feedback.sendError(player, MessageKey.SHAPED_SUBDIVISION_OUTSIDE_PARENT);
                return;
            }
            if (!result.success() || !draft.closed())
            {
                for (String message : result.messages())
                {
                    this.feedback.send(player, result.success() ? TextMode.INSTRUCTION : TextMode.ERROR,
                            MessageKey.SHAPED_CLAIM_EDIT_MESSAGE, message);
                }
            }
            if (threeDimensional || !draft.closed())
            {
                this.visualization.visualizeShapedDraft(player, level, draft.parentId, draft.points(),
                        threeDimensional ? draft.anchorY : clicked.getY(), threeDimensional);
                if (draft.closed())
                {
                    this.feedback.send(player, TextMode.INSTRUCTION, MessageKey.SHAPED_SUBDIVISION_HEIGHT,
                            String.valueOf(draft.anchorY));
                }
                return;
            }
        }

        ClaimBounds bounds = draft.bounds(parent, clicked.getY(), level.getMinY(), level.getMaxY());
        if (bounds == null)
        {
            this.feedback.sendError(player, MessageKey.SHAPED_SUBDIVISION_OUTSIDE_PARENT);
            return;
        }
        saveSubdivision(player, level, draft.parentId, bounds, threeDimensional, clicked);
    }

    private void addShapedCorner(
            @NotNull ServerPlayer player,
            @NotNull ServerLevel level,
            @NotNull ClaimEditorSession session,
            @Nullable ClaimSnapshot target,
            @NotNull BlockPos clicked)
    {
        ClaimEditIntent intent = new ClaimEditIntent(
                ClaimEditIntentType.ADD_CORNER,
                ClaimEditSource.TOOL,
                null,
                session.activeTarget() == null ? null : session.activeTarget().claimId(),
                new OrthogonalPoint2i(clicked.getX(), clicked.getZ()),
                null,
                true,
                Collections.emptyList());
        ClaimEditResult result = this.editor.apply(session, intent);
        this.editorSessions.put(player.getUUID(), result.session());

        if (!result.success())
        {
            for (String message : result.messages())
            {
                this.feedback.sendText(player, TextMode.ERROR, message);
            }
            visualizeShapedDraft(player, level, result.session(), target, clicked.getY());
            return;
        }

        ShapedPathDraft path = result.session().openPath();
        if (path == null)
        {
            return;
        }
        if (result.preview().polygon() != null && path.closureReady())
        {
            commitShapedEdit(player, level, result.session(), target, result.preview().polygon(), clicked);
            return;
        }

        for (String message : result.messages())
        {
            this.feedback.send(player, TextMode.INSTRUCTION, MessageKey.SHAPED_CLAIM_EDIT_MESSAGE, message);
        }
        visualizeShapedDraft(player, level, result.session(), target, clicked.getY());
    }

    private void commitShapedEdit(
            @NotNull ServerPlayer player,
            @NotNull ServerLevel level,
            @NotNull ClaimEditorSession session,
            @Nullable ClaimSnapshot target,
            @NotNull OrthogonalPolygon polygon,
            @NotNull BlockPos clicked)
    {
        ClaimEditTarget editTarget = session.activeTarget();
        if (editTarget == null || editTarget.type() == ClaimEditTargetType.NEW_PARENT_CLAIM)
        {
            if (!this.settings.tools().allowBasicClaims())
            {
                clearSelection(player);
                this.feedback.sendError(player, MessageKey.BASIC_CLAIMS_DISABLED);
                return;
            }
            if (this.claims.hasReachedClaimCountLimit(player))
            {
                this.feedback.sendError(player, MessageKey.CLAIM_CREATION_FAILED_OVER_CLAIM_COUNT_LIMIT);
                visualizeShapedDraft(player, level, session, null, clicked.getY());
                return;
            }

            com.griefprevention.claims.ShapedClaimSettings.Shortfall shortfall =
                    this.settings.tools().shaped().creationShortfall(
                            polygon,
                            this.settings.tools().minimumWidth(),
                            this.settings.tools().minimumArea());
            if (shortfall != null)
            {
                sendShapedShortfall(player, shortfall);
                visualizeShapedDraft(player, level, session, null, clicked.getY());
                return;
            }

            try
            {
                FabricClaimRepository.CreateClaimResult created = this.claims.createClaim(
                        this.claims.worldKey(level),
                        ClaimBounds.shaped(polygon, level.getMinY(), level.getMaxY()),
                        player.getUUID(),
                        player);
                if (created.hasReachedClaimCountLimit())
                {
                    this.feedback.sendError(player, MessageKey.CLAIM_CREATION_FAILED_OVER_CLAIM_COUNT_LIMIT);
                    return;
                }
                if (created.hasInsufficientClaimBlocks())
                {
                    this.feedback.sendError(player, MessageKey.CREATE_CLAIM_INSUFFICIENT_BLOCKS,
                            String.valueOf(created.blocksNeeded()));
                    visualizeShapedDraft(player, level, session, null, clicked.getY());
                    return;
                }
                ClaimSnapshot claim = created.createdClaim();
                if (claim == null)
                {
                    ClaimSnapshot overlapping = created.overlappingClaim();
                    this.feedback.sendError(player, MessageKey.CREATE_CLAIM_FAIL_OVERLAP_SHORT);
                    this.visualization.visualizeConflictBounds(
                            player, level, overlapping == null ? ClaimBounds.shaped(polygon, level.getMinY(), level.getMaxY())
                                    : overlapping.bounds(), clicked);
                    return;
                }

                this.feedback.send(player, TextMode.SUCCESS, MessageKey.SHAPED_CLAIM_SUCCESS);
                this.editorSessions.put(player.getUUID(), completedShapedSession(session, claim, polygon));
                this.visualization.visualizeClaim(player, level, claim, clicked);
            }
            catch (IOException exception)
            {
                player.sendSystemMessage(Component.literal("Could not save shaped claim: " + exception.getMessage()), true);
                visualizeShapedDraft(player, level, session, null, clicked.getY());
            }
            return;
        }

        Long claimId = editTarget.claimId();
        ClaimSnapshot existing = claimId == null ? target : this.claims.claimById(claimId);
        if (existing == null)
        {
            this.editorSessions.remove(player.getUUID());
            this.feedback.sendError(player, MessageKey.SCROLL_RESIZE_CLAIM_GONE);
            this.visualization.clear(player);
            return;
        }
        boolean wrongMode = existing.threeDimensional() && (existing.parentId() == null
                || this.modes.mode(player.getUUID()) != FabricClaimModes.Mode.SHAPED_SUBDIVIDE_3D);
        if (!canModify(player, existing) || wrongMode)
        {
            this.feedback.sendError(player, wrongMode
                    ? MessageKey.SHAPED_CLAIMS_2D_ONLY : MessageKey.NOT_YOUR_CLAIM);
            visualizeShapedDraft(player, level, session, existing, clicked.getY());
            return;
        }

        ClaimBounds proposed = ClaimBounds.shaped(polygon, existing.bounds().minY(), existing.bounds().maxY());
        MessageKey denied = FabricClaimResizer.resizeDenial(existing, proposed, this.settings.tools());
        if (denied != null)
        {
            this.feedback.sendError(player, denied, String.valueOf(this.settings.tools().maximum3DClaimHeight()));
            visualizeShapedDraft(player, level, session, existing, clicked.getY());
            return;
        }
        if (existing.parentId() == null
                && !existing.adminClaim()
                && !this.claims.hasPermission(player, FabricPermissionDefaults.ADMIN_CLAIMS))
        {
            com.griefprevention.claims.ShapedClaimSettings.Shortfall shortfall =
                    this.settings.tools().shaped().resizeShortfall(
                            polygon,
                            this.settings.tools().minimumWidth(),
                            this.settings.tools().minimumArea(),
                            existing.bounds().area());
            if (shortfall != null)
            {
                sendShapedShortfall(player, shortfall);
                visualizeShapedDraft(player, level, session, existing, clicked.getY());
                return;
            }
        }

        try
        {
            FabricClaimRepository.UpdateClaimResult updated = this.claims.updateClaimBounds(
                    claimId == null ? existing.id() : claimId, proposed, player);
            if (updated.isMissing())
            {
                this.editorSessions.remove(player.getUUID());
                this.feedback.sendError(player, MessageKey.SCROLL_RESIZE_CLAIM_GONE);
                this.visualization.clear(player);
                return;
            }
            if (updated.hasInsufficientClaimBlocks())
            {
                this.feedback.sendError(player, MessageKey.RESIZE_NEED_MORE_BLOCKS,
                        String.valueOf(updated.blocksNeeded()));
                visualizeShapedDraft(player, level, session, existing, clicked.getY());
                return;
            }
            if (updated.placementProblem() != null)
            {
                MessageKey message = FabricClaimResizer.placementMessage(
                        updated.placementProblem(), MessageKey.CREATE_SUBDIVISION_OVERLAP);
                this.feedback.sendError(player, message);
                ClaimSnapshot conflicting = updated.overlappingClaim();
                this.visualization.visualizeConflictBounds(player, level,
                        conflicting == null ? proposed : conflicting.bounds(), clicked);
                return;
            }
            ClaimSnapshot resized = updated.updatedClaim();
            if (resized == null)
            {
                ClaimSnapshot overlapping = updated.overlappingClaim();
                this.feedback.sendError(player, MessageKey.CREATE_CLAIM_FAIL_OVERLAP_SHORT);
                this.visualization.visualizeConflictBounds(player, level,
                        overlapping == null ? proposed : overlapping.bounds(), clicked);
                return;
            }

            Integer remaining = updated.remainingBlocks();
            if (remaining == null)
            {
                try
                {
                    remaining = this.claims.claimBlockBalance(player.getUUID()).remaining();
                }
                catch (IOException ignored)
                {
                    // The shape was saved; omitting the optional remaining-balance suffix is safe.
                }
            }
            if (remaining == null)
            {
                this.feedback.send(player, TextMode.SUCCESS, MessageKey.SHAPED_CLAIM_RESIZED);
            }
            else
            {
                this.feedback.send(player, TextMode.SUCCESS, MessageKey.CLAIM_RESIZE_SUCCESS,
                        String.valueOf(remaining));
            }
            this.editorSessions.put(player.getUUID(), completedShapedSession(session, resized, polygon));
            this.visualization.visualizeClaim(player, level, resized, clicked);
        }
        catch (IOException exception)
        {
            player.sendSystemMessage(Component.literal("Could not save shaped claim: " + exception.getMessage()), true);
            visualizeShapedDraft(player, level, session, existing, clicked.getY());
        }
    }

    private void sendShapedShortfall(
            @NotNull ServerPlayer player,
            @NotNull com.griefprevention.claims.ShapedClaimSettings.Shortfall shortfall)
    {
        if (shortfall.rule() == com.griefprevention.claims.ShapedClaimSettings.Shortfall.Rule.TOO_NARROW)
        {
            this.feedback.sendError(player, MessageKey.NEW_CLAIM_TOO_NARROW, String.valueOf(shortfall.minimum()));
        }
        else
        {
            this.feedback.sendError(player, MessageKey.RESIZE_CLAIM_INSUFFICIENT_AREA,
                    String.valueOf(shortfall.minimum()));
        }
    }

    private void visualizeShapedDraft(
            @NotNull ServerPlayer player,
            @NotNull ServerLevel level,
            @NotNull ClaimEditorSession session,
            @Nullable ClaimSnapshot target,
            int y)
    {
        List<OrthogonalPoint2i> points = session.openPath() == null
                ? Collections.emptyList()
                : session.openPath().points();
        if (points.isEmpty())
        {
            if (target == null)
            {
                this.visualization.clear(player);
            }
            else
            {
                this.visualization.visualizeClaim(player, level, target, player.blockPosition());
            }
            return;
        }
        Long baseClaimId = session.activeTarget() == null ? null : session.activeTarget().claimId();
        boolean threeDimensional = target != null && target.threeDimensional();
        this.visualization.visualizeShapedDraft(player, level, baseClaimId, points, y, threeDimensional);
    }

    private static @NotNull ClaimEditorSession completedShapedSession(
            @NotNull ClaimEditorSession session,
            @NotNull ClaimSnapshot claim,
            @NotNull OrthogonalPolygon polygon)
    {
        ClaimEditTargetType targetType = claim.parentId() == null
                ? ClaimEditTargetType.EXISTING_PARENT_CLAIM
                : ClaimEditTargetType.EXISTING_SUBDIVISION_CLAIM;
        return session
                .withTarget(new ClaimEditTarget(targetType, claim.id()))
                .withOpenPath(null)
                .withPreview(new ClaimEditPreview(
                        polygon, session.activeSegment(), Collections.emptyList(), null, Collections.emptyList(),
                        Collections.emptyList(), Collections.emptyList()));
    }

    private boolean rejectNesting(@NotNull ServerPlayer player, @Nullable FabricClaimRepository.PlacementProblem problem)
    {
        if (problem == FabricClaimRepository.PlacementProblem.NESTING_DISABLED)
        {
            this.feedback.sendError(player, MessageKey.NESTED_SUBDIVISIONS_DISABLED);
        }
        else if (problem == FabricClaimRepository.PlacementProblem.DEPTH_LIMIT)
        {
            this.feedback.sendError(player, MessageKey.SUBDIVISION_DEPTH_LIMIT,
                    String.valueOf(FabricClaimRepository.MAX_SUBDIVISION_DEPTH));
        }
        else return false;
        clearSelection(player);
        return true;
    }

    private void startSubdivision(
            @NotNull ServerPlayer player,
            @NotNull ServerLevel level,
            @NotNull ClaimSnapshot claim,
            @NotNull BlockPos clicked)
    {
        boolean threeDimensional = this.modes.mode(player.getUUID()) == FabricClaimModes.Mode.SUBDIVIDE_3D;
        if (rejectNesting(player, this.claims.nestingProblem(claim))) return;
        if (claim.id() == null || !threeDimensional && claim.threeDimensional())
        {
            this.feedback.sendError(player, MessageKey.RESIZE_FAIL_SUBDIVISION_EXCEEDS_PARENT);
            this.visualization.visualizeConflictBounds(player, level, claim.bounds(), clicked, claim.threeDimensional());
            return;
        }

        this.sessions.put(player.getUUID(),
                ClaimToolSession.subdivide(this.claims.worldKey(level), claim.id(), clicked, threeDimensional));
        ClaimBounds start = selectionBounds(level, clicked, clicked, threeDimensional);
        this.visualization.visualizeInitializeBounds(player, level, start, clicked, threeDimensional);
        this.feedback.send(player, TextMode.INSTRUCTION, MessageKey.SUBDIVISION_START);
    }

    private void finishSubdivision(
            @NotNull ServerPlayer player,
            @NotNull ServerLevel level,
            @NotNull ClaimToolSession session,
            @NotNull BlockPos clicked)
    {
        ClaimSnapshot parent = this.claims.claimById(session.claimId);
        if (parent == null || !parent.worldKey().equals(session.worldKey))
        {
            this.sessions.remove(player.getUUID());
            this.visualization.clear(player);
            return;
        }
        BlockPos first = session.firstCorner;
        // A 2D subdivision reaches from its parent's floor to the top of the world, as on Paper.
        ClaimBounds bounds = session.threeDimensional
                ? ClaimBounds.rectangle(first.getX(), first.getY(), first.getZ(), clicked.getX(), clicked.getY(), clicked.getZ())
                : ClaimBounds.rectangle(first.getX(), parent.bounds().minY(), first.getZ(),
                        clicked.getX(), level.getMaxY(), clicked.getZ());
        if (!canModify(player, parent) && !this.claims.allows(parent, player, ClaimTrustLevel.MANAGE))
        {
            clearSelection(player);
            this.feedback.sendError(player, MessageKey.NOT_YOUR_CLAIM);
            return;
        }
        saveSubdivision(player, level, session.claimId, bounds, session.threeDimensional, clicked);
    }

    private void saveSubdivision(
            @NotNull ServerPlayer player, @NotNull ServerLevel level, long parentId,
            @NotNull ClaimBounds bounds, boolean threeDimensional, @NotNull BlockPos clicked)
    {
        try
        {
            FabricClaimRepository.SubdivisionResult result =
                    this.claims.createSubdivision(parentId, bounds, threeDimensional, player);
            ClaimSnapshot created = result.createdClaim();
            if (created == null)
            {
                if (rejectNesting(player, result.problem())) return;
                ClaimSnapshot conflicting = result.conflictingClaim();
                if (result.problem() == FabricClaimRepository.PlacementProblem.OVERLAPS_SIBLING && conflicting != null)
                {
                    this.feedback.sendError(player, MessageKey.CREATE_SUBDIVISION_OVERLAP);
                    this.visualization.visualizeConflictBounds(player, level, conflicting.bounds(), clicked,
                            conflicting.threeDimensional());
                    if (bounds.isShaped() && !threeDimensional) this.subdivisions.remove(player.getUUID());
                }
                else
                {
                    this.feedback.sendError(player, MessageKey.RESIZE_FAIL_SUBDIVISION_EXCEEDS_PARENT);
                    this.visualization.visualizeConflictBounds(player, level, bounds, clicked, threeDimensional);
                }
                return;
            }

            clearSelection(player);
            this.feedback.send(player, TextMode.SUCCESS,
                    bounds.isShaped() ? MessageKey.SHAPED_SUBDIVISION_SUCCESS : MessageKey.SUBDIVISION_SUCCESS);
            this.visualization.visualizeClaim(player, level, created, clicked);
        }
        catch (IOException e)
        {
            player.sendSystemMessage(Component.literal("Could not save subdivision: " + e.getMessage()), true);
        }
    }

    private void startResize(
            @NotNull ServerPlayer player,
            @NotNull ServerLevel level,
            @NotNull ClaimSnapshot claim,
            @NotNull CornerSelection corner,
            @NotNull BlockPos clicked)
    {
        Long id = claim.id();
        if (id == null)
        {
            return;
        }

        this.sessions.put(player.getUUID(),
                ClaimToolSession.resize(this.claims.worldKey(level), id, claim.bounds(), corner, clicked));
        this.visualization.visualizeClaim(player, level, claim, clicked);
        this.feedback.send(player, TextMode.INSTRUCTION, MessageKey.RESIZE_START);
    }

    private void finishResize(
            @NotNull ServerPlayer player,
            @NotNull ServerLevel level,
            @NotNull ClaimToolSession session,
            @NotNull BlockPos clicked)
    {
        if (this.resizer.resize(player, level, session.claimId, resizedBounds(session, clicked), clicked))
        {
            this.sessions.remove(player.getUUID());
        }
    }

    /**
     * The claim a player selected for a resize by right-clicking one of its corners, as Paper's
     * {@code claimResizing}.
     */
    @Nullable Long selectedClaimId(@NotNull ServerPlayer player)
    {
        ClaimToolSession session = this.sessions.get(player.getUUID());
        if (session == null || session.mode != SessionMode.RESIZE
                || !session.worldKey.equals(this.claims.worldKey(FabricVersionCompat.level(player))))
        {
            return null;
        }
        return session.claimId;
    }

    /** The nib-selected claim, or the most specific claim at the player's current block. */
    @Nullable ClaimSnapshot selectedOrCurrentClaim(@NotNull ServerPlayer player)
    {
        Long selectedId = selectedClaimId(player);
        if (selectedId != null)
        {
            return this.claims.claimById(selectedId);
        }
        ClaimSnapshot current = this.claims.findClaimAt(FabricVersionCompat.level(player), player.blockPosition());
        if (current != null)
        {
            return current;
        }
        ClaimEditorSession editSession = this.editorSessions.get(player.getUUID());
        Long editClaimId = editSession == null || editSession.openPath() != null
                || editSession.activeTarget() == null ? null : editSession.activeTarget().claimId();
        return editClaimId == null ? null : this.claims.claimById(editClaimId);
    }

    /** Applies the shared {@code /extendclaim} geometry to the nib-selected or current claim. */
    boolean extendClaim(@NotNull ServerPlayer player, int amount)
    {
        ServerLevel level = FabricVersionCompat.level(player);
        if (!this.settings.tools().claimsEnabled(this.claims.worldKey(level)))
        {
            this.feedback.sendError(player, MessageKey.CLAIMS_DISABLED_WORLD);
            return true;
        }
        if (!player.getAbilities().instabuild
                && !this.settings.isModificationTool(player.getMainHandItem())
                && !this.claims.hasPermission(player, FabricPermissionDefaults.EXTEND_CLAIM_TOOLBYPASS))
        {
            this.feedback.sendError(player, MessageKey.MUST_HOLD_MODIFICATION_TOOL_FOR_THAT);
            return true;
        }

        ClaimSnapshot claim = selectedOrCurrentClaim(player);
        if (claim == null || claim.id() == null)
        {
            this.feedback.sendError(player, MessageKey.STAND_IN_CLAIM_TO_RESIZE);
            return true;
        }
        if (!canModify(player, claim))
        {
            this.feedback.sendError(player, MessageKey.NOT_YOUR_CLAIM);
            return true;
        }

        if (claim.bounds().isShaped())
        {
            return extendShapedClaim(player, level, claim, amount);
        }

        Vec3 view = player.getViewVector(1.0F);
        ClaimExtension.RectangleExtension extension = ClaimExtension.extendRectangle(
                claim.bounds(),
                claim.threeDimensional(),
                view.x,
                view.y,
                view.z,
                amount);
        if (extension.outcome() == ClaimExtension.Outcome.ALREADY_REACHES_SKY)
        {
            this.feedback.send(player, TextMode.INFO, MessageKey.CLAIMS_EXTEND_TO_SKY);
            return true;
        }
        if (extension.outcome() == ClaimExtension.Outcome.EXTENDS_DOWNWARD_BY_ITSELF)
        {
            this.feedback.send(player, TextMode.INFO, MessageKey.CLAIMS_AUTO_EXTEND_DOWNWARD);
            return true;
        }
        if (extension.outcome() == ClaimExtension.Outcome.LIMIT_REACHED)
        {
            this.feedback.sendError(player, MessageKey.CLAIMS_EXTEND_LIMIT);
            return true;
        }

        ClaimBounds updated = extension.bounds();
        if (claim.threeDimensional() && claim.parentId() != null)
        {
            ClaimSnapshot parent = this.claims.claimById(claim.parentId());
            if (parent == null || updated.minY() < parent.bounds().minY()
                    || updated.maxY() > parent.bounds().maxY())
            {
                this.feedback.sendError(player, MessageKey.RESIZE_FAIL_OVERLAP_SUBDIVISION);
                return true;
            }
        }

        this.resizer.resize(player, level, claim.id(), updated, player.blockPosition());
        return true;
    }

    private boolean extendShapedClaim(
            @NotNull ServerPlayer player,
            @NotNull ServerLevel level,
            @NotNull ClaimSnapshot claim,
            int amount)
    {
        OrthogonalPolygon polygon = claim.bounds().polygon();
        Vec3 view = player.getViewVector(1.0F);
        Integer edgeIndex = ClaimExtension.facedSegment(
                polygon, player.getX(), player.getZ(), view.x, view.z);
        OrthogonalDirection direction = null;
        if (edgeIndex != null)
        {
            OrthogonalEdge2i edge = polygon.edges().get(edgeIndex);
            direction = ClaimExtension.expansionDirection(edge, view.x, view.z);
        }
        else
        {
            ClaimEditorSession previous = this.editorSessions.get(player.getUUID());
            if (previous != null
                    && previous.activeTarget() != null
                    && claim.id().equals(previous.activeTarget().claimId())
                    && previous.preview().polygon() != null
                    && previous.preview().polygon().corners().equals(polygon.corners())
                    && previous.activeSegment() != null
                    && previous.activeSegment().edgeIndex() >= 0
                    && previous.activeSegment().edgeIndex() < polygon.edges().size())
            {
                edgeIndex = previous.activeSegment().edgeIndex();
                direction = previous.activeSegment().outwardDirection();
            }
        }
        if (edgeIndex == null)
        {
            this.feedback.sendText(player, TextMode.ERROR,
                    "Stand inside the shaped section you want to expand and face its boundary.");
            return true;
        }

        ClaimEditResult result = ClaimExtension.expandSegment(
                player.getUUID(),
                claim.id(),
                claim.parentId() != null,
                polygon,
                edgeIndex,
                direction,
                amount);
        if (!result.success() || result.preview().polygon() == null)
        {
            for (String message : result.messages())
            {
                this.feedback.sendText(player, TextMode.ERROR, message);
            }
            return true;
        }

        ClaimBounds updated = ClaimBounds.shaped(
                result.preview().polygon(), claim.bounds().minY(), claim.bounds().maxY());
        boolean finished = this.resizer.resize(player, level, claim.id(), updated, player.blockPosition());
        if (finished)
        {
            ClaimSnapshot saved = this.claims.claimById(claim.id());
            if (saved != null && saved.bounds().isShaped())
            {
                this.editorSessions.put(player.getUUID(), completedShapedSession(result.session(), saved,
                        saved.bounds().polygon()));
            }
            else
            {
                this.editorSessions.remove(player.getUUID());
            }
        }
        return true;
    }

    /** Drops a half-made claim, subdivision or resize, as starting {@code /scrollresize} does on Paper. */
    void clearSelection(@NotNull ServerPlayer player)
    {
        this.sessions.remove(player.getUUID());
        ClaimEditorSession edit = this.editorSessions.remove(player.getUUID());
        if (this.subdivisions.remove(player.getUUID()) != null || edit != null && edit.openPath() != null)
        {
            this.visualization.clear(player);
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Taking the modification tool in hand
    // ---------------------------------------------------------------------------------------------

    /**
     * Watches every player's main hand. Taking the shovel out tells the player their remaining
     * claim blocks and shows the claim they stand in; putting it away cancels a half-set claim,
     * which is what the claim-start instructions promise.
     */
    private void trackModificationTool(@NotNull MinecraftServer server)
    {
        this.tick++;
        for (ServerPlayer player : server.getPlayerList().getPlayers())
        {
            UUID playerId = player.getUUID();
            Long equippedAt = this.modificationToolEquippedAt.get(playerId);
            ShapedSubdivisionDraft draft = this.subdivisions.get(playerId);
            if (draft != null && (!player.isAlive()
                    || !draft.worldKey.equals(this.claims.worldKey(FabricVersionCompat.level(player)))))
            {
                clearSelection(player);
            }
            if (!this.settings.isModificationTool(player.getMainHandItem()))
            {
                // A complete equip, click and unequip may arrive between two ticks.
                if (equippedAt != null || draft != null)
                {
                    this.modificationToolEquippedAt.remove(playerId);
                    clearSelection(player);
                }
                continue;
            }

            if (equippedAt == null)
            {
                this.modificationToolEquippedAt.put(playerId, this.tick);
            }
            else if (this.tick - equippedAt == EQUIP_DELAY_TICKS)
            {
                onModificationToolEquipped(player);
            }
        }
    }

    private void onModificationToolEquipped(@NotNull ServerPlayer player)
    {
        // The delayed equip message must not erase a draft started during the first 15 ticks.
        ClaimEditorSession edit = this.editorSessions.get(player.getUUID());
        if (this.sessions.containsKey(player.getUUID()) || this.subdivisions.containsKey(player.getUUID())
                || edit != null && edit.openPath() != null) return;
        if (!this.settings.tools().allowBasicClaims()
                && this.modes.toolMode(player, this.claims, this.settings.tools()) == FabricClaimModes.Mode.BASIC_3D
                && this.claims.hasPermission(player, FabricPermissionDefaults.CLAIMS)
                && this.claims.hasPermission(player, FabricPermissionDefaults.CLAIMS_3D))
        {
            this.feedback.send(player, TextMode.INSTRUCTION, MessageKey.BASIC_3D_CLAIMS_REQUIRED);
        }
        try
        {
            int remaining = this.claims.claimBlockBalance(player.getUUID()).remaining();
            this.feedback.send(player, TextMode.INSTRUCTION, MessageKey.REMAINING_BLOCKS, String.valueOf(remaining));
        }
        catch (IOException exception)
        {
            this.logger.warn("Could not read the claim-block balance of {}.", player.getUUID(), exception);
        }

        ServerLevel level = FabricVersionCompat.level(player);
        ClaimSnapshot standingIn = this.claims.findClaimAt(level, player.blockPosition());
        if (standingIn != null && canModify(player, standingIn))
        {
            this.visualization.visualizeClaim(player, level, standingIn, player.blockPosition());
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------------

    /**
     * The extra raytrace Paper plays for the modification tool. A claim's corner is often water,
     * air or a gap, so a click on a faraway corner comes back as no block at all, or as the seabed
     * behind it: the click lands skewed away from the claim and a new claim starts instead of the
     * corner being selected. Looking along the view for the corner the player aims at keeps the
     * click on it, as on Paper. Half-finished selections are left alone, so the second corner of a
     * selection stays where the player clicked.
     *
     * @return the corner block the player aims at, or null when the click stays where it is
     */
    private @Nullable BlockPos snapToClaimCorner(
            @NotNull ServerPlayer player,
            @NotNull ServerLevel level,
            @Nullable BlockPos clicked)
    {
        ClaimEditorSession editorSession = this.editorSessions.get(player.getUUID());
        if (this.sessions.containsKey(player.getUUID()) || this.modes.mode(player.getUUID()).shapedSubdivision()
                || editorSession != null && editorSession.openPath() != null)
        {
            return null;
        }

        Vec3 eye = player.getEyePosition();
        // Block interactions are resolved against a hit shape, while the helper selects block
        // centers, so one extra block keeps normal vanilla targets authoritative at the edge.
        double vanillaReach = player.blockInteractionRange() + 1.0D;
        // A vanilla block click is authoritative at normal reach. Letting the longer helper
        // raycast replace it can select a 3D subdivision corner, then the companion item-use
        // event can treat the same click's ordinary block target as the resize's second corner.
        if (clicked != null)
        {
            Vec3 clickedCenter = Vec3.atCenterOf(clicked);
            if (eye.distanceToSqr(clickedCenter) <= vanillaReach * vanillaReach)
            {
                return null;
            }
        }

        Vec3 view = player.getViewVector(1.0F);
        Vec3 far = eye.add(view.scale(TOOL_REACH));
        String worldKey = this.claims.worldKey(level);
        ClaimBounds nearView = ClaimBounds.rectangle(
                (int) Math.floor(Math.min(eye.x, far.x) - CORNER_VIEW_MARGIN),
                (int) Math.floor(Math.min(eye.y, far.y) - CORNER_VIEW_MARGIN),
                (int) Math.floor(Math.min(eye.z, far.z) - CORNER_VIEW_MARGIN),
                (int) Math.ceil(Math.max(eye.x, far.x) + CORNER_VIEW_MARGIN),
                (int) Math.ceil(Math.max(eye.y, far.y) + CORNER_VIEW_MARGIN),
                (int) Math.ceil(Math.max(eye.z, far.z) + CORNER_VIEW_MARGIN));
        // Only the claims the view line could touch, widened past the aim a corner forgives.
        List<ClaimSnapshot> candidates = new ArrayList<>(this.claims.candidates(worldKey, nearView));

        CornerRaycast.CornerHit corner = CornerRaycast.closestCorner(
                candidates,
                worldKey,
                eye,
                view,
                TOOL_REACH,
                level.getMinY(),
                level.getMaxY());
        // The helper exists for far-away corners only. A corner in vanilla reach can otherwise
        // start a resize on an air click, then the nearby block click arrives as the second corner
        // and applies the resize before the player intends it.
        if (corner == null
                || CornerRaycast.withinVanillaReach(eye, corner, vanillaReach)
                || !CornerRaycast.beatsClickedBlock(eye, view, clicked, corner.distanceAlongView()))
        {
            return null;
        }

        return corner.pos();
    }

    /** Paper only answers the main hand, so a tool in the off hand never double-fires. */
    private @Nullable ClaimTool claimTool(@NotNull Player player, @NotNull InteractionHand hand)
    {
        if (hand != InteractionHand.MAIN_HAND)
        {
            return null;
        }
        ItemStack stack = player.getItemInHand(hand);
        if (this.settings.isInvestigationTool(stack))
        {
            return ClaimTool.INVESTIGATION;
        }
        if (this.settings.isModificationTool(stack))
        {
            return ClaimTool.MODIFICATION;
        }
        return null;
    }

    private static @NotNull ClaimBounds selectionBounds(
            @NotNull ServerLevel level,
            @NotNull BlockPos first,
            @NotNull BlockPos second,
            boolean threeDimensional)
    {
        if (threeDimensional)
            return ClaimBounds.rectangle(first.getX(), first.getY(), first.getZ(), second.getX(), second.getY(), second.getZ());
        return ClaimBounds.rectangle(
                first.getX(),
                level.getMinY(),
                first.getZ(),
                second.getX(),
                level.getMaxY(),
                second.getZ());
    }

    /** A 3D claim's clicked corner moves its height too; any other claim keeps its heights, as on Paper. */
    private static @NotNull ClaimBounds resizedBounds(
            @NotNull ClaimToolSession session,
            @NotNull BlockPos clicked)
    {
        ClaimBounds original = session.originalBounds;
        CornerSelection corner = session.cornerSelection;
        int x1 = corner.minX ? clicked.getX() : original.minX();
        int x2 = corner.minX ? original.maxX() : clicked.getX();
        int z1 = corner.minZ ? clicked.getZ() : original.minZ();
        int z2 = corner.minZ ? original.maxZ() : clicked.getZ();
        int y1;
        int y2;
        if (corner.hasYSelection())
        {
            y1 = corner.minY() ? clicked.getY() : original.minY();
            y2 = corner.minY() ? original.maxY() : clicked.getY();
        }
        else
        {
            y1 = original.minY();
            y2 = original.maxY();
        }

        return ClaimBounds.rectangle(x1, y1, z1, x2, y2, z2);
    }

    /** The owner, or staff with {@code griefprevention.adminclaims} for an administrative claim. */
    private boolean canModify(@NotNull ServerPlayer player, @NotNull ClaimSnapshot claim)
    {
        return this.claims.allows(claim, player, ClaimTrustLevel.EDIT);
    }

    private static @Nullable CornerSelection cornerSelection(
            @NotNull ClaimSnapshot claim,
            @NotNull BlockPos clicked)
    {
        ClaimBounds bounds = claim.bounds();
        // A rectangular resize would silently replace a polygon with its bounding box.
        if (bounds.isShaped()) return null;
        Boolean minX = matchMinMax(clicked.getX(), bounds.minX(), bounds.maxX());
        Boolean minZ = matchMinMax(clicked.getZ(), bounds.minZ(), bounds.maxZ());
        if (minX == null || minZ == null)
        {
            return null;
        }

        if (!claim.threeDimensional())
        {
            return new CornerSelection(minX, minZ, null);
        }

        Boolean minY = matchMinMax(clicked.getY(), bounds.minY(), bounds.maxY());
        return minY == null ? null : new CornerSelection(minX, minZ, minY);
    }

    private static @Nullable Boolean matchMinMax(int value, int min, int max)
    {
        if (value == min)
        {
            return true;
        }
        if (value == max)
        {
            return false;
        }
        return null;
    }

    private enum ClaimTool
    {
        INVESTIGATION,
        MODIFICATION
    }

    private enum SessionMode
    {
        CREATE,
        RESIZE,
        SUBDIVIDE
    }

    private static final class ClaimToolSession
    {
        private final @NotNull SessionMode mode;
        private final @NotNull String worldKey;
        private final @NotNull BlockPos firstCorner;
        private final long claimId;
        private final @NotNull ClaimBounds originalBounds;
        private final @NotNull CornerSelection cornerSelection;
        /** For a subdivision: whether it is height-limited. */
        private final boolean threeDimensional;

        private ClaimToolSession(
                @NotNull SessionMode mode,
                @NotNull String worldKey,
                @NotNull BlockPos firstCorner,
                long claimId,
                @NotNull ClaimBounds originalBounds,
                @NotNull CornerSelection cornerSelection,
                boolean threeDimensional)
        {
            this.mode = mode;
            this.worldKey = worldKey;
            this.firstCorner = firstCorner;
            this.claimId = claimId;
            this.originalBounds = originalBounds;
            this.cornerSelection = cornerSelection;
            this.threeDimensional = threeDimensional;
        }

        /** @param parentId the claim the subdivision goes in */
        private static @NotNull ClaimToolSession subdivide(
                @NotNull String worldKey,
                long parentId,
                @NotNull BlockPos firstCorner,
                boolean threeDimensional)
        {
            return new ClaimToolSession(
                    SessionMode.SUBDIVIDE,
                    worldKey,
                    firstCorner.immutable(),
                    parentId,
                    ClaimBounds.rectangle(0, 0, 0, 0, 0, 0),
                    new CornerSelection(true, true, null),
                    threeDimensional);
        }

        private static @NotNull ClaimToolSession create(
                @NotNull String worldKey,
                @NotNull BlockPos firstCorner,
                boolean threeDimensional)
        {
            return new ClaimToolSession(
                    SessionMode.CREATE,
                    worldKey,
                    firstCorner.immutable(),
                    -1L,
                    ClaimBounds.rectangle(0, 0, 0, 0, 0, 0),
                    new CornerSelection(true, true, null),
                    threeDimensional);
        }

        /** @param selectedCorner the corner block that was clicked to start the resize */
        private static @NotNull ClaimToolSession resize(
                @NotNull String worldKey,
                long claimId,
                @NotNull ClaimBounds originalBounds,
                @NotNull CornerSelection cornerSelection,
                @NotNull BlockPos selectedCorner)
        {
            return new ClaimToolSession(
                    SessionMode.RESIZE,
                    worldKey,
                    selectedCorner.immutable(),
                    claimId,
                    originalBounds,
                    cornerSelection,
                    false);
        }
    }

    private static final class CornerSelection
    {
        private final boolean minX;
        private final boolean minZ;
        private final @Nullable Boolean minY;

        private CornerSelection(boolean minX, boolean minZ, @Nullable Boolean minY)
        {
            this.minX = minX;
            this.minZ = minZ;
            this.minY = minY;
        }

        private boolean hasYSelection()
        {
            return this.minY != null;
        }

        private boolean minY()
        {
            return Boolean.TRUE.equals(this.minY);
        }
    }
}
