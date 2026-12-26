package com.griefprevention.fabric;

import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.claims.ClaimSnapshot;
import com.griefprevention.compat.Compat;
import com.griefprevention.geometry.OrthogonalEdge2i;
import com.griefprevention.geometry.OrthogonalPoint2i;
import com.griefprevention.geometry.OrthogonalPolygon;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import com.griefprevention.util.ClientProtocolLookup;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Shows claim boundaries to a single player with client-side fake blocks and, when
 * {@code VisualizationGlow} is on, glowing outlines around them.
 *
 * <p>Each player has at most one visualization. It remembers what it showed (one claim tree, the
 * claims near a point, or raw bounds) so that when a claim it includes is resized, created nearby or
 * abandoned, it is redrawn from the current claims instead of leaving stale markers behind.
 */
final class FabricFakeBlockVisualization
{
    /** Horizontal reach of the sneak-and-stick overview, matching Paper's nearby-claims search. */
    static final int NEARBY_RADIUS = 150;
    /** 3D claims are only shown in the overview when they come this close to the player's height. */
    private static final int NEARBY_VERTICAL_RANGE = 16;
    private static final int STEP = 10;
    private static final int DISPLAY_ZONE_RADIUS = 75;
    private static final long VISUALIZATION_TICKS = 20L * 60L;

    private final FabricClaimRepository claims;
    private final FabricSettings settings;
    private final Map<UUID, ActiveVisualization> activeVisualizations = new HashMap<>();
    private @Nullable MinecraftServer server;
    private long tick;

    FabricFakeBlockVisualization(@NotNull FabricClaimRepository claims, @NotNull FabricSettings settings)
    {
        this.claims = claims;
        this.settings = settings;
    }

    void register()
    {
        ModPlatform platform = ModPlatform.current();
        platform.onServerStarted(started -> this.server = started);
        platform.onServerStopped(stopped -> {
            this.server = null;
            this.activeVisualizations.clear();
        });
        platform.onEndServerTick(this::expireVisualizations);
        platform.onPlayerDisconnect((player, disconnected) ->
                this.activeVisualizations.remove(player.getUUID()));
        platform.onAttackBlock((player, level, hand, pos, direction) -> {
            if (player instanceof ServerPlayer && handleBlockAttack((ServerPlayer) player, pos))
            {
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.PASS;
        });
        platform.onBlockBreakAfter((world, player, pos, state, blockEntity) -> {
            if (player instanceof ServerPlayer)
            {
                handleBlockBreak((ServerPlayer) player, pos);
            }
        });
        platform.onBlockBreakCanceled((world, player, pos, state, blockEntity) -> {
            if (player instanceof ServerPlayer)
            {
                resendBrokenVisual((ServerPlayer) player, pos);
            }
        });

        platform.onClaimCreated((claim, player) -> refreshWhere(active -> overviewCovers(active, claim)));
        platform.onClaimModified((previous, updated, player) -> refreshWhere(active ->
                active.claimIds.contains(updated.id()) || overviewCovers(active, updated)));
        platform.onClaimDeleted((claim, player) -> refreshWhere(active ->
                active.claimIds.contains(claim.id())));
    }

    /**
     * Shows a claim and every subdivision inside it. A 2D subdivision is shown with its whole parent
     * claim; a 3D claim is shown on its own, so layered 3D claims stay readable.
     */
    void visualizeClaim(
            @NotNull ServerPlayer player,
            @NotNull ServerLevel level,
            @NotNull ClaimSnapshot claim,
            @NotNull BlockPos clicked)
    {
        Long id = claim.id();
        Request request = id == null
                ? new BoundsRequest(Compat.listOf(new VisualizationTarget(claim.bounds(), styleFor(claim), null)))
                : new ClaimRequest(id);
        render(player, level, request, player.blockPosition(), clicked.getY());
    }

    /**
     * Shows every top-level claim within {@link #NEARBY_RADIUS} blocks.
     *
     * @return how many claims were found
     */
    int visualizeNearbyClaims(@NotNull ServerPlayer player, @NotNull ServerLevel level)
    {
        BlockPos center = player.blockPosition();
        NearbyRequest request = new NearbyRequest(this.claims.worldKey(level), center);
        int found = request.claims(this.claims).size();
        render(player, level, request, center, player.getBlockY() + 1);
        return found;
    }

    void visualizeInitializeBounds(
            @NotNull ServerPlayer player,
            @NotNull ServerLevel level,
            @NotNull ClaimBounds bounds,
            @NotNull BlockPos clicked)
    {
        visualizeInitializeBounds(player, level, bounds, clicked, false);
    }

    /** @param threeDimensional shows the corner at its own height, as for a 3D subdivision's first corner */
    void visualizeInitializeBounds(
            @NotNull ServerPlayer player,
            @NotNull ServerLevel level,
            @NotNull ClaimBounds bounds,
            @NotNull BlockPos clicked,
            boolean threeDimensional)
    {
        VisualizationStyle style = threeDimensional ? VisualizationStyle.INITIALIZE_3D : VisualizationStyle.INITIALIZE;
        render(player, level, new BoundsRequest(Compat.listOf(
                new VisualizationTarget(bounds, style, null))), player.blockPosition(), clicked.getY());
    }

    /** Shows the stored outline and an in-progress shaped path. */
    void visualizeShapedDraft(
            @NotNull ServerPlayer player,
            @NotNull ServerLevel level,
            @Nullable Long baseClaimId,
            @NotNull List<OrthogonalPoint2i> points,
            int y, boolean threeDimensional)
    {
        render(player, level, new ShapedDraftRequest(baseClaimId, points, threeDimensional), player.blockPosition(), y);
    }

    void visualizeConflictBounds(
            @NotNull ServerPlayer player,
            @NotNull ServerLevel level,
            @NotNull ClaimBounds bounds,
            @NotNull BlockPos clicked)
    {
        visualizeConflictBounds(player, level, bounds, clicked, false);
    }

    void visualizeConflictBounds(
            @NotNull ServerPlayer player, @NotNull ServerLevel level, @NotNull ClaimBounds bounds,
            @NotNull BlockPos clicked, boolean threeDimensional)
    {
        VisualizationStyle style = threeDimensional ? VisualizationStyle.CONFLICT_3D : VisualizationStyle.CONFLICT;
        render(player, level, new BoundsRequest(Compat.listOf(
                new VisualizationTarget(bounds, style, null))), player.blockPosition(), clicked.getY());
    }

    void visualizeRestoreArea(
            @NotNull ServerPlayer player,
            @NotNull ServerLevel level,
            @NotNull ClaimBounds bounds,
            @NotNull BlockPos clicked)
    {
        render(player, level, new BoundsRequest(Compat.listOf(
                new VisualizationTarget(bounds, VisualizationStyle.RESTORE_NATURE, null))),
                player.blockPosition(), clicked.getY(), 100L);
    }

    /**
     * The outline a {@code /scrollresize} session would give a claim, drawn with the claims around it
     * so the player can see what it would run into: the claim's parent and siblings, its own
     * subdivisions, and other top-level claims nearby.
     *
     * @param resizing the claim as it is stored
     * @param conflict whether the outline breaks a placement rule, which draws it as a conflict
     */
    void visualizeResizePreview(
            @NotNull ServerPlayer player,
            @NotNull ServerLevel level,
            @NotNull ClaimSnapshot resizing,
            @NotNull ClaimBounds preview,
            boolean conflict,
            @NotNull Collection<ClaimSnapshot> around)
    {
        List<VisualizationTarget> targets = new ArrayList<>();
        VisualizationStyle previewStyle = conflict
                ? resizing.threeDimensional() ? VisualizationStyle.CONFLICT_3D : VisualizationStyle.CONFLICT
                : styleFor(resizing);
        targets.add(new VisualizationTarget(preview, previewStyle, null));
        for (ClaimSnapshot claim : around)
        {
            if (Objects.equals(claim.id(), resizing.id()))
            {
                continue;
            }
            VisualizationStyle style = claim.parentId() == null && resizing.parentId() == null
                    ? nearbyStyleFor(claim)
                    : styleFor(claim);
            targets.add(new VisualizationTarget(claim.bounds(), style, null));
        }
        render(player, level, new BoundsRequest(targets), player.blockPosition(), (int) Math.floor(player.getEyeY()));
    }

    void clear(@NotNull ServerPlayer player)
    {
        ActiveVisualization active = this.activeVisualizations.remove(player.getUUID());
        if (active != null)
        {
            restore(player, active);
        }
    }

    void clearAll()
    {
        MinecraftServer current = this.server;
        if (current == null)
        {
            this.activeVisualizations.clear();
            return;
        }
        for (UUID playerId : new ArrayList<>(this.activeVisualizations.keySet()))
        {
            ServerPlayer player = current.getPlayerList().getPlayer(playerId);
            if (player != null)
            {
                clear(player);
            }
            else
            {
                this.activeVisualizations.remove(playerId);
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Refreshing after claim changes
    // ---------------------------------------------------------------------------------------------

    private static boolean overviewCovers(@NotNull ActiveVisualization active, @NotNull ClaimSnapshot claim)
    {
        return active.request instanceof NearbyRequest && ((NearbyRequest) active.request).covers(claim);
    }

    /** Redraws, from the current claims, every visualization a claim change made stale. */
    private void refreshWhere(@NotNull java.util.function.Predicate<ActiveVisualization> affected)
    {
        MinecraftServer current = this.server;
        if (current == null)
        {
            return;
        }
        for (Map.Entry<UUID, ActiveVisualization> entry : new ArrayList<>(this.activeVisualizations.entrySet()))
        {
            ActiveVisualization active = entry.getValue();
            if (!affected.test(active))
            {
                continue;
            }
            ServerPlayer player = current.getPlayerList().getPlayer(entry.getKey());
            if (player == null || FabricVersionCompat.level(player) != active.level)
            {
                this.activeVisualizations.remove(entry.getKey());
                continue;
            }
            render(player, active.level, active.request, active.visualizeFrom, active.height);
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Rendering
    // ---------------------------------------------------------------------------------------------

    private void render(
            @NotNull ServerPlayer player,
            @NotNull ServerLevel level,
            @NotNull Request request,
            @NotNull BlockPos visualizeFrom,
            int requestedHeight)
    {
        render(player, level, request, visualizeFrom, requestedHeight, VISUALIZATION_TICKS);
    }

    private void render(
            @NotNull ServerPlayer player,
            @NotNull ServerLevel level,
            @NotNull Request request,
            @NotNull BlockPos visualizeFrom,
            int requestedHeight,
            long durationTicks)
    {
        clear(player);

        List<VisualizationTarget> targets = request.targets(this.claims);
        boolean shapedDraft = request instanceof ShapedDraftRequest;
        if (targets.isEmpty() && !shapedDraft)
        {
            return;
        }

        int height = clamp(requestedHeight, level.getMinY(), level.getMaxY());
        boolean waterTransparent = level.getBlockState(visualizeFrom).liquid();
        LinkedHashMap<BlockPos, FakeBlock> fakeBlocks = new LinkedHashMap<>();
        Set<Long> claimIds = new LinkedHashSet<>();
        boolean preGlazedTerracotta = ClientProtocolLookup.isPreGlazedTerracotta(player.getUUID());
        for (VisualizationTarget target : targets)
        {
            if (target.claimId != null)
            {
                claimIds.add(target.claimId);
            }
            collectFakeBlocks(level, visualizeFrom, height, waterTransparent, target, preGlazedTerracotta, fakeBlocks);
        }
        if (request instanceof ShapedDraftRequest)
        {
            ShapedDraftRequest draft = (ShapedDraftRequest) request;
            drawShapedDraft(level, visualizeFrom, height, draft, fakeBlocks);
        }
        if (fakeBlocks.isEmpty())
        {
            return;
        }

        Map<BlockPos, Integer> glowIds = new HashMap<>();
        for (Map.Entry<BlockPos, FakeBlock> entry : fakeBlocks.entrySet())
        {
            sendBlock(player, entry.getKey(), entry.getValue().state);
        }
        updateGlow(player, level, fakeBlocks, glowIds);

        this.activeVisualizations.put(
                player.getUUID(),
                new ActiveVisualization(
                        level,
                        request,
                        visualizeFrom.immutable(),
                        height,
                        claimIds,
                        fakeBlocks,
                        glowIds,
                        this.tick + durationTicks,
                        this.tick + 1L));
    }

    private boolean handleBlockAttack(@NotNull ServerPlayer player, @NotNull BlockPos pos)
    {
        ActiveVisualization active = this.activeVisualizations.get(player.getUUID());
        if (active == null || FabricVersionCompat.level(player) != active.level)
        {
            return false;
        }

        BlockPos immutablePos = pos.immutable();
        if (active.fakeBlocks.remove(immutablePos) == null)
        {
            return false;
        }

        sendBlock(player, immutablePos, active.level.getBlockState(immutablePos));
        Integer glowId = active.glowIds.remove(immutablePos);
        if (glowId != null)
        {
            FabricGlowingDisplays.remove(player, glowId);
        }
        if (active.fakeBlocks.isEmpty())
        {
            this.activeVisualizations.remove(player.getUUID());
        }
        return true;
    }

    private void handleBlockBreak(@NotNull ServerPlayer player, @NotNull BlockPos pos)
    {
        ActiveVisualization active = this.activeVisualizations.get(player.getUUID());
        if (active == null || FabricVersionCompat.level(player) != active.level)
        {
            return;
        }

        BlockPos immutablePos = pos.immutable();
        if (active.fakeBlocks.remove(immutablePos) == null)
        {
            return;
        }

        sendBlock(player, immutablePos, active.level.getBlockState(immutablePos));
        Integer glowId = active.glowIds.remove(immutablePos);
        if (glowId != null)
        {
            FabricGlowingDisplays.remove(player, glowId);
        }
        if (active.fakeBlocks.isEmpty())
        {
            this.activeVisualizations.remove(player.getUUID());
        }
    }

    private void resendBrokenVisual(@NotNull ServerPlayer player, @NotNull BlockPos pos)
    {
        ActiveVisualization active = this.activeVisualizations.get(player.getUUID());
        if (active == null || FabricVersionCompat.level(player) != active.level)
        {
            return;
        }

        FakeBlock fake = active.fakeBlocks.get(pos.immutable());
        if (fake != null)
        {
            sendBlock(player, pos, fake.state);
        }
    }

    private void expireVisualizations(@NotNull MinecraftServer server)
    {
        this.tick++;
        Iterator<Map.Entry<UUID, ActiveVisualization>> iterator = this.activeVisualizations.entrySet().iterator();
        while (iterator.hasNext())
        {
            Map.Entry<UUID, ActiveVisualization> entry = iterator.next();
            ActiveVisualization active = entry.getValue();
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            if (active.expiresAt <= this.tick)
            {
                if (player != null)
                {
                    restore(player, active);
                }
                iterator.remove();
                continue;
            }

            // The client overwrites the clicked block with the real one right after the tool use
            // that started this visualization, so every fake block is sent once more a tick later.
            if (active.resendAt > 0L && active.resendAt <= this.tick)
            {
                if (player != null)
                {
                    resend(player, active);
                }
                active.resendAt = -1L;
            }
        }
    }

    /** Change only the display overlay. Preserve fake blocks, edited points and the original expiry. */
    void refreshGlow(@NotNull ServerPlayer player)
    {
        ActiveVisualization active = this.activeVisualizations.get(player.getUUID());
        if (active == null || FabricVersionCompat.level(player) != active.level) return;
        updateGlow(player, active.level, active.fakeBlocks, active.glowIds);
    }

    void refreshGlow(@NotNull MinecraftServer server)
    {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) refreshGlow(player);
    }

    private void updateGlow(ServerPlayer player, ServerLevel level, Map<BlockPos, FakeBlock> blocks,
                            Map<BlockPos, Integer> ids)
    {
        boolean glow = FabricGlowingDisplays.supported()
                && this.settings.tools().visualizationGlow()
                && ClientProtocolLookup.supportsBlockDisplay(player.getUUID());
        try
        {
            glow = glow && this.claims.claimBlockService().glowEnabled(player.getUUID());
        }
        catch (IOException ignored)
        {
            // Keep the default enabled when a preference cannot be read.
        }
        if (!glow)
        {
            removeGlow(player, ids);
        }
        else if (ids.isEmpty())
        {
            blocks.forEach((pos, block) -> ids.put(pos,
                    FabricGlowingDisplays.spawn(player, level, pos, block.state, block.glowColor)));
        }
    }

    private static void removeGlow(ServerPlayer player, Map<BlockPos, Integer> ids)
    {
        if (ids.isEmpty()) return;
        FabricGlowingDisplays.remove(player, ids.values().stream().mapToInt(Integer::intValue).toArray());
        ids.clear();
    }

    private static void restore(@NotNull ServerPlayer player, @NotNull ActiveVisualization active)
    {
        removeGlow(player, active.glowIds);
        if (FabricVersionCompat.level(player) != active.level)
        {
            return;
        }

        for (BlockPos pos : active.fakeBlocks.keySet())
        {
            if (active.level.isLoaded(pos))
            {
                sendBlock(player, pos, active.level.getBlockState(pos));
            }
        }
    }

    private static void resend(@NotNull ServerPlayer player, @NotNull ActiveVisualization active)
    {
        if (FabricVersionCompat.level(player) != active.level)
        {
            return;
        }

        for (Map.Entry<BlockPos, FakeBlock> entry : active.fakeBlocks.entrySet())
        {
            sendBlock(player, entry.getKey(), entry.getValue().state);
        }
    }

    private static void collectFakeBlocks(
            @NotNull ServerLevel level,
            @NotNull BlockPos visualizeFrom,
            int height,
            boolean waterTransparent,
            @NotNull VisualizationTarget target,
            boolean preGlazedTerracotta,
            @NotNull LinkedHashMap<BlockPos, FakeBlock> fakeBlocks)
    {
        ClaimBounds bounds = target.bounds;
        DisplayZone displayZone = target.style.exactPlacement
                ? DisplayZone.for3D(visualizeFrom, bounds, level)
                : DisplayZone.for2D(visualizeFrom, level);

        if (target.style.exactPlacement)
        {
            draw3D(level, bounds, displayZone, target.style, fakeBlocks);
            return;
        }

        draw2D(level, bounds, displayZone, height, waterTransparent, target.style, preGlazedTerracotta, fakeBlocks);
    }

    private static void draw2D(
            @NotNull ServerLevel level,
            @NotNull ClaimBounds bounds,
            @NotNull DisplayZone displayZone,
            int height,
            boolean waterTransparent,
            @NotNull VisualizationStyle style,
            boolean preGlazedTerracotta,
            @NotNull LinkedHashMap<BlockPos, FakeBlock> fakeBlocks)
    {
        if (bounds.isShaped())
        {
            OrthogonalPolygon polygon = bounds.polygon();
            for (OrthogonalEdge2i edge : polygon.edges())
            {
                if (edge.isHorizontal())
                {
                    addHorizontal2D(level, displayZone, edge.minX(), edge.maxX(), height,
                            edge.start().z(), true, waterTransparent, style.side(), fakeBlocks);
                }
                else
                {
                    addHorizontal2D(level, displayZone, edge.minZ(), edge.maxZ(), height,
                            edge.start().x(), false, waterTransparent, style.side(), fakeBlocks);
                }
            }
            for (OrthogonalPoint2i nib : ShapedBoundaryMarkers.cornerNibs(polygon))
            {
                add2D(level, displayZone, new BlockPos(nib.x(), height, nib.z()),
                        waterTransparent, style.side(), fakeBlocks);
            }
            for (OrthogonalPoint2i corner : polygon.corners())
            {
                add2D(level, displayZone, new BlockPos(corner.x(), height, corner.z()),
                        waterTransparent, style.corner(), fakeBlocks);
            }
            return;
        }

        FakeBlock side = style.side();
        FakeBlock corner = style.corner();
        addHorizontal2D(level, displayZone, bounds.minX(), bounds.maxX(), height, bounds.maxZ(), true,
                waterTransparent, side, fakeBlocks);
        addHorizontal2D(level, displayZone, bounds.minX(), bounds.maxX(), height, bounds.minZ(), true,
                waterTransparent, side, fakeBlocks);
        addHorizontal2D(level, displayZone, bounds.minZ(), bounds.maxZ(), height, bounds.minX(), false,
                waterTransparent, side, fakeBlocks);
        addHorizontal2D(level, displayZone, bounds.minZ(), bounds.maxZ(), height, bounds.maxX(), false,
                waterTransparent, side, fakeBlocks);

        if (bounds.xLength() > 2)
        {
            add2D(level, displayZone, new BlockPos(bounds.minX() + 1, height, bounds.maxZ()),
                    waterTransparent, side, fakeBlocks);
            add2D(level, displayZone, new BlockPos(bounds.minX() + 1, height, bounds.minZ()),
                    waterTransparent, side, fakeBlocks);
            add2D(level, displayZone, new BlockPos(bounds.maxX() - 1, height, bounds.maxZ()),
                    waterTransparent, side, fakeBlocks);
            add2D(level, displayZone, new BlockPos(bounds.maxX() - 1, height, bounds.minZ()),
                    waterTransparent, side, fakeBlocks);
        }

        if (bounds.zLength() > 2)
        {
            add2D(level, displayZone, new BlockPos(bounds.minX(), height, bounds.minZ() + 1),
                    waterTransparent, side, fakeBlocks);
            add2D(level, displayZone, new BlockPos(bounds.maxX(), height, bounds.minZ() + 1),
                    waterTransparent, side, fakeBlocks);
            add2D(level, displayZone, new BlockPos(bounds.minX(), height, bounds.maxZ() - 1),
                    waterTransparent, side, fakeBlocks);
            add2D(level, displayZone, new BlockPos(bounds.maxX(), height, bounds.maxZ() - 1),
                    waterTransparent, side, fakeBlocks);
        }

        addCorner2D(level, displayZone, new BlockPos(bounds.minX(), height, bounds.maxZ()),
                waterTransparent, corner, Direction.WEST, fakeBlocks);
        addCorner2D(level, displayZone, new BlockPos(bounds.maxX(), height, bounds.maxZ()),
                waterTransparent, corner, Direction.SOUTH, fakeBlocks);
        addCorner2D(level, displayZone, new BlockPos(bounds.minX(), height, bounds.minZ()),
                waterTransparent, corner, Direction.NORTH, fakeBlocks);
        addCorner2D(level, displayZone, new BlockPos(bounds.maxX(), height, bounds.minZ()),
                waterTransparent, corner, Direction.EAST, fakeBlocks);
    }

    private static void drawShapedDraft(
            @NotNull ServerLevel level,
            @NotNull BlockPos visualizeFrom,
            int height,
            @NotNull ShapedDraftRequest draft,
            @NotNull LinkedHashMap<BlockPos, FakeBlock> fakeBlocks)
    {
        List<OrthogonalPoint2i> points = draft.points;
        if (points.isEmpty())
        {
            return;
        }
        if (draft.threeDimensional)
        {
            // The entire path is on the first click's plane even over sloping terrain.
            DisplayZone zone = DisplayZone.for2D(visualizeFrom, level);
            VisualizationStyle style = VisualizationStyle.INITIALIZE_3D;
            for (OrthogonalPoint2i nib : ShapedBoundaryMarkers.cornerNibs(points))
            {
                add3D(level, zone, new BlockPos(nib.x(), height, nib.z()), style.side(), fakeBlocks);
            }
            for (OrthogonalPoint2i point : points)
            {
                add3D(level, zone, new BlockPos(point.x(), height, point.z()), style.corner(), fakeBlocks);
            }
            return;
        }
        DisplayZone displayZone = DisplayZone.for2D(visualizeFrom, level);
        VisualizationStyle style = VisualizationStyle.INITIALIZE;
        boolean waterTransparent = level.getBlockState(visualizeFrom).liquid();
        for (int i = 0; i < points.size(); i++)
        {
            OrthogonalPoint2i point = points.get(i);
            add2D(level, displayZone, new BlockPos(point.x(), height, point.z()),
                    waterTransparent, style.corner(), fakeBlocks);
            if (i == 0)
            {
                continue;
            }
            OrthogonalPoint2i previous = points.get(i - 1);
            if (previous.x() == point.x())
            {
                addHorizontal2D(level, displayZone, Math.min(previous.z(), point.z()),
                        Math.max(previous.z(), point.z()), height, point.x(), false,
                        waterTransparent, style.side(), fakeBlocks);
            }
            else if (previous.z() == point.z())
            {
                addHorizontal2D(level, displayZone, Math.min(previous.x(), point.x()),
                        Math.max(previous.x(), point.x()), height, point.z(), true,
                        waterTransparent, style.side(), fakeBlocks);
            }
        }
        for (OrthogonalPoint2i nib : ShapedBoundaryMarkers.cornerNibs(points))
        {
            add2D(level, displayZone, new BlockPos(nib.x(), height, nib.z()),
                    waterTransparent, style.side(), fakeBlocks);
        }
    }

    private static void addHorizontal2D(
            @NotNull ServerLevel level,
            @NotNull DisplayZone displayZone,
            int start,
            int end,
            int height,
            int fixed,
            boolean xAxis,
            boolean waterTransparent,
            @NotNull FakeBlock block,
            @NotNull LinkedHashMap<BlockPos, FakeBlock> fakeBlocks)
    {
        int min = Math.max(start + STEP, xAxis ? displayZone.minX : displayZone.minZ);
        int max = Math.min(end - STEP / 2, xAxis ? displayZone.maxX : displayZone.maxZ);
        for (int value = min; value < max; value += STEP)
        {
            BlockPos pos = xAxis ? new BlockPos(value, height, fixed) : new BlockPos(fixed, height, value);
            add2D(level, displayZone, pos, waterTransparent, block, fakeBlocks);
        }
    }

    private static void draw3D(
            @NotNull ServerLevel level,
            @NotNull ClaimBounds bounds,
            @NotNull DisplayZone displayZone,
            @NotNull VisualizationStyle style,
            @NotNull LinkedHashMap<BlockPos, FakeBlock> fakeBlocks)
    {
        int bottomY = clamp(bounds.minY(), level.getMinY(), level.getMaxY());
        int topY = clamp(bounds.maxY(), level.getMinY(), level.getMaxY());
        if (bounds.isShaped())
        {
            ShapedBoundaryMarkers.frame(bounds.polygon(), bottomY, topY,
                    (x, y, z, corner) -> add3D(level, displayZone, new BlockPos(x, y, z),
                            corner ? style.corner() : style.side(), fakeBlocks));
            return;
        }
        draw3DLevel(level, bounds, displayZone, style, fakeBlocks, bottomY, true);
        if (topY != bottomY)
        {
            draw3DLevel(level, bounds, displayZone, style, fakeBlocks, topY, false);
        }
    }

    private static void draw3DLevel(
            @NotNull ServerLevel level,
            @NotNull ClaimBounds bounds,
            @NotNull DisplayZone displayZone,
            @NotNull VisualizationStyle style,
            @NotNull LinkedHashMap<BlockPos, FakeBlock> fakeBlocks,
            int y,
            boolean bottom)
    {
        FakeBlock side = style.side();
        FakeBlock corner = style.corner();
        add3D(level, displayZone, new BlockPos(bounds.minX(), y, bounds.maxZ()), corner, fakeBlocks);
        add3D(level, displayZone, new BlockPos(bounds.maxX(), y, bounds.maxZ()), corner, fakeBlocks);
        add3D(level, displayZone, new BlockPos(bounds.minX(), y, bounds.minZ()), corner, fakeBlocks);
        add3D(level, displayZone, new BlockPos(bounds.maxX(), y, bounds.minZ()), corner, fakeBlocks);

        if (bounds.xLength() > 2)
        {
            add3D(level, displayZone, new BlockPos(bounds.minX() + 1, y, bounds.maxZ()), side, fakeBlocks);
            add3D(level, displayZone, new BlockPos(bounds.minX() + 1, y, bounds.minZ()), side, fakeBlocks);
            add3D(level, displayZone, new BlockPos(bounds.maxX() - 1, y, bounds.maxZ()), side, fakeBlocks);
            add3D(level, displayZone, new BlockPos(bounds.maxX() - 1, y, bounds.minZ()), side, fakeBlocks);
        }

        if (bounds.zLength() > 2)
        {
            add3D(level, displayZone, new BlockPos(bounds.minX(), y, bounds.minZ() + 1), side, fakeBlocks);
            add3D(level, displayZone, new BlockPos(bounds.maxX(), y, bounds.minZ() + 1), side, fakeBlocks);
            add3D(level, displayZone, new BlockPos(bounds.minX(), y, bounds.maxZ() - 1), side, fakeBlocks);
            add3D(level, displayZone, new BlockPos(bounds.maxX(), y, bounds.maxZ() - 1), side, fakeBlocks);
        }

        if (bounds.yHeight() > 2)
        {
            int verticalY = bottom ? y + 1 : y - 1;
            if (verticalY >= level.getMinY() && verticalY <= level.getMaxY())
            {
                add3D(level, displayZone, new BlockPos(bounds.minX(), verticalY, bounds.maxZ()), side, fakeBlocks);
                add3D(level, displayZone, new BlockPos(bounds.maxX(), verticalY, bounds.maxZ()), side, fakeBlocks);
                add3D(level, displayZone, new BlockPos(bounds.minX(), verticalY, bounds.minZ()), side, fakeBlocks);
                add3D(level, displayZone, new BlockPos(bounds.maxX(), verticalY, bounds.minZ()), side, fakeBlocks);
            }
        }
    }

    private static void addCorner2D(
            @NotNull ServerLevel level,
            @NotNull DisplayZone displayZone,
            @NotNull BlockPos requested,
            boolean waterTransparent,
            @NotNull FakeBlock fake,
            @Nullable Direction facing,
            @NotNull LinkedHashMap<BlockPos, FakeBlock> fakeBlocks)
    {
        if (!displayZone.contains2D(requested) || !level.isLoaded(requested))
        {
            return;
        }

        BlockPos visiblePos = getVisibleLocation(level, requested, waterTransparent);
        if (displayZone.contains(visiblePos) && level.isLoaded(visiblePos))
        {
            BlockState state = fake.state;
            if (facing != null && state.hasProperty(BlockStateProperties.HORIZONTAL_FACING))
            {
                state = state.setValue(BlockStateProperties.HORIZONTAL_FACING, facing);
            }
            fakeBlocks.put(visiblePos.immutable(), new FakeBlock(state, fake.glowColor));
        }
    }

    private static void add2D(
            @NotNull ServerLevel level,
            @NotNull DisplayZone displayZone,
            @NotNull BlockPos requested,
            boolean waterTransparent,
            @NotNull FakeBlock block,
            @NotNull LinkedHashMap<BlockPos, FakeBlock> fakeBlocks)
    {
        if (!displayZone.contains2D(requested) || !level.isLoaded(requested))
        {
            return;
        }

        BlockPos visiblePos = getVisibleLocation(level, requested, waterTransparent);
        if (displayZone.contains(visiblePos) && level.isLoaded(visiblePos))
        {
            fakeBlocks.put(visiblePos.immutable(), block);
        }
    }

    private static void add3D(
            @NotNull ServerLevel level,
            @NotNull DisplayZone displayZone,
            @NotNull BlockPos pos,
            @NotNull FakeBlock block,
            @NotNull LinkedHashMap<BlockPos, FakeBlock> fakeBlocks)
    {
        if (displayZone.contains(pos) && level.isLoaded(pos))
        {
            fakeBlocks.put(pos.immutable(), block);
        }
    }

    private static @NotNull BlockPos getVisibleLocation(
            @NotNull ServerLevel level,
            @NotNull BlockPos requested,
            boolean waterTransparent)
    {
        BlockPos block = requested;
        Direction direction = isTransparent(level, block, waterTransparent) ? Direction.DOWN : Direction.UP;

        while (block.getY() >= level.getMinY()
                && block.getY() < level.getMaxY() - 1
                && (!isTransparent(level, block.above(), waterTransparent)
                || isTransparent(level, block, waterTransparent)))
        {
            block = block.relative(direction);
        }

        return block;
    }

    private static boolean isTransparent(
            @NotNull ServerLevel level,
            @NotNull BlockPos pos,
            boolean waterTransparent)
    {
        BlockState state = level.getBlockState(pos);
        if (state.is(Blocks.DIRT_PATH))
        {
            return false;
        }
        if (state.liquid())
        {
            return waterTransparent;
        }
        if (state.isAir())
        {
            return true;
        }

        return state.getCollisionShape(level, pos).isEmpty() || !state.isCollisionShapeFullBlock(level, pos);
    }

    // ---------------------------------------------------------------------------------------------
    // What to show
    // ---------------------------------------------------------------------------------------------

    private static @NotNull List<VisualizationTarget> claimTree(
            @NotNull ClaimSnapshot selectedClaim,
            @NotNull FabricClaimRepository claims)
    {
        Collection<ClaimSnapshot> loadedClaims = claims.snapshots();
        ClaimSnapshot root = findVisualizationRoot(selectedClaim, loadedClaims);
        List<VisualizationTarget> targets = new ArrayList<>();
        addTargetWithDescendants(root, loadedClaims, styleFor(root), targets, new HashSet<>());
        return targets;
    }

    private static @NotNull ClaimSnapshot findVisualizationRoot(
            @NotNull ClaimSnapshot selectedClaim,
            @NotNull Collection<ClaimSnapshot> loadedClaims)
    {
        ClaimSnapshot root = selectedClaim;
        while (!root.threeDimensional() && root.parentId() != null)
        {
            ClaimSnapshot parent = findById(loadedClaims, root.parentId());
            if (parent == null || parent.threeDimensional())
            {
                break;
            }
            root = parent;
        }
        return root;
    }

    private static void addTargetWithDescendants(
            @NotNull ClaimSnapshot claim,
            @NotNull Collection<ClaimSnapshot> loadedClaims,
            @NotNull VisualizationStyle style,
            @NotNull List<VisualizationTarget> targets,
            @NotNull Set<Long> seenIds)
    {
        Long id = claim.id();
        if (id != null && !seenIds.add(id))
        {
            return;
        }

        targets.add(new VisualizationTarget(claim.bounds(), style, id));
        if (id == null)
        {
            return;
        }

        for (ClaimSnapshot child : loadedClaims)
        {
            if (Objects.equals(id, child.parentId()))
            {
                addTargetWithDescendants(child, loadedClaims, styleFor(child), targets, seenIds);
            }
        }
    }

    private static @Nullable ClaimSnapshot findById(
            @NotNull Collection<ClaimSnapshot> claims,
            @NotNull Long id)
    {
        for (ClaimSnapshot claim : claims)
        {
            if (id.equals(claim.id()))
            {
                return claim;
            }
        }
        return null;
    }

    private static @NotNull VisualizationStyle styleFor(@NotNull ClaimSnapshot claim)
    {
        if (claim.threeDimensional())
        {
            return claim.adminClaim() && !claim.subdivision()
                    ? VisualizationStyle.ADMIN_3D
                    : VisualizationStyle.SUBDIVISION_3D;
        }
        if (claim.subdivision())
        {
            return VisualizationStyle.SUBDIVISION;
        }
        return claim.adminClaim() ? VisualizationStyle.ADMIN : VisualizationStyle.CLAIM;
    }

    /** How a nearby-claims overview draws a top-level claim, as Paper's does. */
    private static @NotNull VisualizationStyle nearbyStyleFor(@NotNull ClaimSnapshot claim)
    {
        if (claim.adminClaim())
        {
            return claim.threeDimensional() ? VisualizationStyle.ADMIN_3D : VisualizationStyle.ADMIN;
        }
        return claim.threeDimensional() ? VisualizationStyle.SUBDIVISION_3D : VisualizationStyle.CLAIM;
    }

    private static void sendBlock(
            @NotNull ServerPlayer player,
            @NotNull BlockPos pos,
            @NotNull BlockState state)
    {
        player.connection.send(new ClientboundBlockUpdatePacket(pos, state));
    }

    /**
     * Looks blocks up by id rather than through {@link Blocks} fields: the 26.x adapter is one binary
     * for several releases, and 26.2 replaced fields such as {@code WHITE_WOOL} with color collections.
     */
    private static @NotNull BlockState block(@NotNull String id)
    {
        return FabricRegistries.block(id).defaultBlockState();
    }

    private static int clamp(int value, int min, int max)
    {
        return Math.max(min, Math.min(max, value));
    }

    // ---------------------------------------------------------------------------------------------
    // Types
    // ---------------------------------------------------------------------------------------------

    private interface Request
    {
        @NotNull List<VisualizationTarget> targets(@NotNull FabricClaimRepository claims);
    }

    /** One claim and its subdivisions, re-read from the repository whenever it is redrawn. */
    private static final class ClaimRequest implements Request
    {
        private final long claimId;

        private ClaimRequest(long claimId)
        {
            this.claimId = claimId;
        }

        @Override
        public @NotNull List<VisualizationTarget> targets(@NotNull FabricClaimRepository claims)
        {
            ClaimSnapshot claim = claims.claimById(this.claimId);
            return claim == null ? Collections.emptyList() : claimTree(claim, claims);
        }
    }

    /** A temporary path that can be redrawn while the player edits an existing claim. */
    private static final class ShapedDraftRequest implements Request
    {
        private final @Nullable Long baseClaimId;
        private final @NotNull List<OrthogonalPoint2i> points;
        private final boolean threeDimensional;

        private ShapedDraftRequest(
                @Nullable Long baseClaimId, @NotNull List<OrthogonalPoint2i> points, boolean threeDimensional)
        {
            this.threeDimensional = threeDimensional;
            this.baseClaimId = baseClaimId;
            this.points = Compat.listCopyOf(points);
        }

        @Override
        public @NotNull List<VisualizationTarget> targets(@NotNull FabricClaimRepository claims)
        {
            if (this.baseClaimId == null)
            {
                return Collections.emptyList();
            }
            ClaimSnapshot claim = claims.claimById(this.baseClaimId);
            return claim == null ? Collections.emptyList() : claimTree(claim, claims);
        }
    }

    /** Every top-level claim around a point. */
    private static final class NearbyRequest implements Request
    {
        private final @NotNull String worldKey;
        private final @NotNull BlockPos center;

        private NearbyRequest(@NotNull String worldKey, @NotNull BlockPos center)
        {
            this.worldKey = worldKey;
            this.center = center;
        }

        @NotNull List<ClaimSnapshot> claims(@NotNull FabricClaimRepository repository)
        {
            List<ClaimSnapshot> result = new ArrayList<>();
            for (ClaimSnapshot claim : repository.candidates(this.worldKey, area()))
            {
                if (claim.parentId() != null)
                {
                    continue;
                }
                if (claim.threeDimensional()
                        && (claim.bounds().minY() > this.center.getY() + NEARBY_VERTICAL_RANGE
                        || claim.bounds().maxY() < this.center.getY() - NEARBY_VERTICAL_RANGE))
                {
                    continue;
                }
                result.add(claim);
            }
            return result;
        }

        @Override
        public @NotNull List<VisualizationTarget> targets(@NotNull FabricClaimRepository repository)
        {
            List<VisualizationTarget> targets = new ArrayList<>();
            for (ClaimSnapshot claim : claims(repository))
            {
                targets.add(new VisualizationTarget(claim.bounds(), nearbyStyleFor(claim), claim.id()));
            }
            return targets;
        }

        boolean covers(@NotNull ClaimSnapshot claim)
        {
            return this.worldKey.equals(claim.worldKey()) && claim.bounds().intersects(area(), true);
        }

        private @NotNull ClaimBounds area()
        {
            return ClaimBounds.rectangle(
                    this.center.getX() - NEARBY_RADIUS, this.center.getY(), this.center.getZ() - NEARBY_RADIUS,
                    this.center.getX() + NEARBY_RADIUS, this.center.getY(), this.center.getZ() + NEARBY_RADIUS);
        }
    }

    /** Fixed bounds that belong to no stored claim, such as a selection or a conflict. */
    private static final class BoundsRequest implements Request
    {
        private final @NotNull List<VisualizationTarget> targets;

        private BoundsRequest(@NotNull List<VisualizationTarget> targets)
        {
            this.targets = targets;
        }

        @Override
        public @NotNull List<VisualizationTarget> targets(@NotNull FabricClaimRepository claims)
        {
            return this.targets;
        }
    }

    private static final class FakeBlock
    {
        private final @NotNull BlockState state;
        private final int glowColor;

        private FakeBlock(@NotNull BlockState state, int glowColor)
        {
            this.state = state;
            this.glowColor = glowColor;
        }
    }

    private enum VisualizationStyle
    {
        CLAIM("glowstone", GlowColor.YELLOW, "gold_block", GlowColor.YELLOW, false),
        ADMIN("glowstone", GlowColor.ORANGE, "pumpkin", GlowColor.ORANGE, false),
        ADMIN_3D("glowstone", GlowColor.ORANGE, "pumpkin", GlowColor.ORANGE, true),
        SUBDIVISION("iron_block", GlowColor.WHITE, "white_wool", GlowColor.WHITE, false),
        SUBDIVISION_3D("iron_block", GlowColor.WHITE, "white_wool", GlowColor.WHITE, true),
        INITIALIZE("diamond_block", GlowColor.AQUA, "diamond_block", GlowColor.AQUA, false),
        INITIALIZE_3D("diamond_block", GlowColor.AQUA, "diamond_block", GlowColor.AQUA, true),
        CONFLICT("redstone_ore", GlowColor.RED, "netherrack", GlowColor.RED, false),
        CONFLICT_3D("redstone_ore", GlowColor.RED, "netherrack", GlowColor.RED, true),
        RESTORE_NATURE("lime_glazed_terracotta", GlowColor.GREEN, "emerald_block", GlowColor.GREEN, false);

        private final @NotNull String cornerBlock;
        private final int cornerGlow;
        private final @NotNull String sideBlock;
        private final int sideGlow;
        private final boolean exactPlacement;
        private @Nullable FakeBlock corner;
        private @Nullable FakeBlock cornerFallback;
        private @Nullable FakeBlock side;

        VisualizationStyle(
                @NotNull String cornerBlock,
                int cornerGlow,
                @NotNull String sideBlock,
                int sideGlow,
                boolean exactPlacement)
        {
            this.cornerBlock = cornerBlock;
            this.cornerGlow = cornerGlow;
            this.sideBlock = sideBlock;
            this.sideGlow = sideGlow;
            this.exactPlacement = exactPlacement;
        }

        // Resolved on first draw, once registries are certain to be populated.
        @NotNull FakeBlock corner()
        {
            return corner(false);
        }

        @NotNull FakeBlock corner(boolean preGlazedTerracotta)
        {
            if (preGlazedTerracotta && this == RESTORE_NATURE)
            {
                if (this.cornerFallback == null)
                {
                    this.cornerFallback = new FakeBlock(block("lime_wool"), this.cornerGlow);
                }
                return this.cornerFallback;
            }
            if (this.corner == null)
            {
                this.corner = new FakeBlock(block(this.cornerBlock), this.cornerGlow);
            }
            return this.corner;
        }

        @NotNull FakeBlock side()
        {
            if (this.side == null)
            {
                this.side = new FakeBlock(block(this.sideBlock), this.sideGlow);
            }
            return this.side;
        }
    }

    /** Outline colors Paper's glowing visualization uses for each boundary type. */
    private static final class GlowColor
    {
        private static final int YELLOW = 0xFFFF00;
        private static final int ORANGE = 0xFFA500;
        private static final int WHITE = 0xFFFFFF;
        private static final int AQUA = 0x00FFFF;
        private static final int RED = 0xFF0000;
        private static final int GREEN = 0x55FF55;

        private GlowColor()
        {
        }
    }

    private static final class VisualizationTarget
    {
        private final @NotNull ClaimBounds bounds;
        private final @NotNull VisualizationStyle style;
        private final @Nullable Long claimId;

        private VisualizationTarget(
                @NotNull ClaimBounds bounds,
                @NotNull VisualizationStyle style,
                @Nullable Long claimId)
        {
            this.bounds = bounds;
            this.style = style;
            this.claimId = claimId;
        }
    }

    private static final class ActiveVisualization
    {
        private final @NotNull ServerLevel level;
        private final @NotNull Request request;
        private final @NotNull BlockPos visualizeFrom;
        private final int height;
        private final @NotNull Set<Long> claimIds;
        private final @NotNull LinkedHashMap<BlockPos, FakeBlock> fakeBlocks;
        private final @NotNull Map<BlockPos, Integer> glowIds;
        private final long expiresAt;
        private long resendAt;

        private ActiveVisualization(
                @NotNull ServerLevel level,
                @NotNull Request request,
                @NotNull BlockPos visualizeFrom,
                int height,
                @NotNull Set<Long> claimIds,
                @NotNull LinkedHashMap<BlockPos, FakeBlock> fakeBlocks,
                @NotNull Map<BlockPos, Integer> glowIds,
                long expiresAt,
                long resendAt)
        {
            this.level = level;
            this.request = request;
            this.visualizeFrom = visualizeFrom;
            this.height = height;
            this.claimIds = claimIds;
            this.fakeBlocks = fakeBlocks;
            this.glowIds = glowIds;
            this.expiresAt = expiresAt;
            this.resendAt = resendAt;
        }
    }

    private static final class DisplayZone
    {
        private final int minX;
        private final int minY;
        private final int minZ;
        private final int maxX;
        private final int maxY;
        private final int maxZ;

        private DisplayZone(int minX, int minY, int minZ, int maxX, int maxY, int maxZ)
        {
            this.minX = minX;
            this.minY = minY;
            this.minZ = minZ;
            this.maxX = maxX;
            this.maxY = maxY;
            this.maxZ = maxZ;
        }

        private static @NotNull DisplayZone for2D(@NotNull BlockPos center, @NotNull ServerLevel level)
        {
            return new DisplayZone(
                    center.getX() - DISPLAY_ZONE_RADIUS,
                    Math.max(level.getMinY(), center.getY() - DISPLAY_ZONE_RADIUS),
                    center.getZ() - DISPLAY_ZONE_RADIUS,
                    center.getX() + DISPLAY_ZONE_RADIUS,
                    Math.min(level.getMaxY(), center.getY() + DISPLAY_ZONE_RADIUS),
                    center.getZ() + DISPLAY_ZONE_RADIUS);
        }

        private static @NotNull DisplayZone for3D(
                @NotNull BlockPos center,
                @NotNull ClaimBounds bounds,
                @NotNull ServerLevel level)
        {
            return new DisplayZone(
                    center.getX() - DISPLAY_ZONE_RADIUS,
                    Math.max(level.getMinY(), bounds.minY() - 1),
                    center.getZ() - DISPLAY_ZONE_RADIUS,
                    center.getX() + DISPLAY_ZONE_RADIUS,
                    Math.min(level.getMaxY(), bounds.maxY() + 1),
                    center.getZ() + DISPLAY_ZONE_RADIUS);
        }

        private boolean contains(@NotNull BlockPos pos)
        {
            return contains2D(pos) && pos.getY() >= this.minY && pos.getY() <= this.maxY;
        }

        private boolean contains2D(@NotNull BlockPos pos)
        {
            return pos.getX() >= this.minX
                    && pos.getX() <= this.maxX
                    && pos.getZ() >= this.minZ
                    && pos.getZ() <= this.maxZ;
        }
    }
}
