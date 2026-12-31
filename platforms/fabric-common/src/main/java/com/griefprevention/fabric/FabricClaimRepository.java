package com.griefprevention.fabric;

import com.griefprevention.claims.ClaimAccessSubject;
import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.claims.ClaimBlockBalance;
import com.griefprevention.claims.ClaimBlockCost;
import com.griefprevention.claims.ClaimFlag;
import com.griefprevention.claims.ClaimOwnership;
import com.griefprevention.claims.ClaimPlacement;
import com.griefprevention.claims.ClaimRepository;
import com.griefprevention.claims.ClaimSnapshot;
import com.griefprevention.claims.ClaimSnapshotIndex;
import com.griefprevention.claims.ClaimTrustLevel;
import com.griefprevention.claims.ClaimTrustSnapshot;
import com.griefprevention.persistence.ClaimDocument;
import com.griefprevention.persistence.ClaimFileStore;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

public final class FabricClaimRepository implements ClaimRepository
{
    /** A top-level claim is depth zero. Limit new nesting without discarding imported claims. */
    static final int MAX_SUBDIVISION_DEPTH = 16;
    private static final String OVERRIDE_CLAIM_COUNT_PERMISSION =
            "griefprevention.overrideclaimcountlimit";
    /** The field Paper writes on a subdivision staff administer. */
    private static final String ADMIN_SUBDIVISION_FIELD = "Admin Subdivision";
    private final ClaimSnapshotIndex claimIndex = new ClaimSnapshotIndex();
    private final Map<Long, ClaimDocument> documentsByClaimId = new LinkedHashMap<>();
    private final Path dataFolder;
    private final Logger logger;
    private final FabricPermissionResolver permissions;
    private final FabricClaimBlockService claimBlocks;
    /** Players in {@code /ignoreclaims} mode; like Paper's, it lasts until they log out. */
    private final Set<UUID> ignoringClaims = ConcurrentHashMap.newKeySet();
    /** Session-only auto-ignore mode granted on join by {@code griefprevention.autoignoreclaims}. */
    private final Set<UUID> autoIgnoreClaims = ConcurrentHashMap.newKeySet();
    private volatile boolean requireIgnoreClaimsInAdminClaims;
    private volatile boolean autoIgnoreClaimsEnabled;
    private volatile boolean allowNestedSubdivisions;
    private long nextClaimId;

    FabricClaimRepository(@NotNull Path dataFolder, @NotNull Logger logger)
    {
        this(dataFolder, logger, FabricPermissions.detect(logger));
    }

    FabricClaimRepository(
            @NotNull Path dataFolder,
            @NotNull Logger logger,
            @NotNull FabricPermissionResolver permissions)
    {
        this.dataFolder = dataFolder;
        this.logger = logger;
        this.permissions = permissions;
        this.claimBlocks = new FabricClaimBlockService(dataFolder, logger, permissions);
        reload();
    }

    synchronized int reload()
    {
        this.claimBlocks.reload();
        ClaimFileStore.LoadedClaims loaded = ClaimFileStore.load(this.dataFolder, logger::info);
        this.claimIndex.rebuild(loaded.snapshots());
        this.documentsByClaimId.clear();
        for (ClaimDocument document : loaded.documents())
        {
            this.documentsByClaimId.put(document.snapshot().id(), document);
        }
        this.nextClaimId = loaded.nextClaimId();
        logger.info("Loaded {} native {} claims from {}.", loaded.snapshots().size(), ModPlatform.currentLoaderName(), this.dataFolder);
        return loaded.snapshots().size();
    }

    void applyRuntimeSettings(@NotNull FabricSettings settings)
    {
        this.requireIgnoreClaimsInAdminClaims = settings.requireIgnoreClaimsInAdminClaims();
        this.autoIgnoreClaimsEnabled = settings.autoIgnoreClaimsEnabled();
        this.allowNestedSubdivisions = settings.tools().allowNestedSubdivisions();
    }

    /** Applies session-only auto-ignore mode on join (Paper: GriefPrevention.AutoIgnoreClaims). */
    void applyAutoIgnoreClaims(@NotNull ServerPlayer player)
    {
        if (!this.autoIgnoreClaimsEnabled) return;
        if (!hasPermission(player, FabricPermissionDefaults.AUTO_IGNORE_CLAIMS)) return;
        this.autoIgnoreClaims.add(player.getUUID());
    }

    boolean isAutoIgnoringClaims(@NotNull UUID playerId)
    {
        return this.autoIgnoreClaims.contains(playerId);
    }

    void stopAutoIgnoringClaims(@NotNull UUID playerId)
    {
        this.autoIgnoreClaims.remove(playerId);
    }


    synchronized int claimCount()
    {
        return this.claimIndex.snapshots().size();
    }

    synchronized @NotNull List<ClaimSnapshot> snapshots()
    {
        return this.claimIndex.snapshots();
    }

    @NotNull Path dataFolder()
    {
        return this.dataFolder;
    }

    @NotNull FabricClaimBlockService claimBlockService()
    {
        return this.claimBlocks;
    }

    /**
     * @param ownerId the new claim's owner, or null for an administrative claim
     */
    synchronized @NotNull CreateClaimResult createClaim(
            @NotNull ServerLevel level,
            @NotNull BlockPos center,
            @Nullable UUID ownerId,
            int radius,
            @Nullable ServerPlayer player)
            throws IOException
    {
        return createClaim(
                level,
                new BlockPos(center.getX() - radius, center.getY(), center.getZ() - radius),
                new BlockPos(center.getX() + radius, center.getY(), center.getZ() + radius),
                ownerId,
                player);
    }

    /**
     * @param ownerId the new claim's owner, or null for an administrative claim
     */
    synchronized @NotNull CreateClaimResult createClaim(
            @NotNull ServerLevel level,
            @NotNull BlockPos firstCorner,
            @NotNull BlockPos secondCorner,
            @Nullable UUID ownerId,
            @Nullable ServerPlayer player)
            throws IOException
    {
        ClaimBounds bounds = ClaimBounds.rectangle(
                firstCorner.getX(),
                level.getMinY(),
                firstCorner.getZ(),
                secondCorner.getX(),
                level.getMaxY(),
                secondCorner.getZ()
        );
        return createClaim(
                worldKey(level),
                bounds,
                ownerId,
                player,
                ownerId == null || bypassesClaimCountLimit(ownerId, player)
        );
    }

    synchronized @NotNull CreateClaimResult createClaim(
            @NotNull String worldKey,
            @NotNull ClaimBounds bounds,
            @NotNull UUID ownerId,
            @Nullable ServerPlayer player)
            throws IOException
    {
        return createClaim(worldKey, bounds, ownerId, player, bypassesClaimCountLimit(ownerId, player));
    }

    /**
     * Creates a top-level claim. An administrative claim ({@code ownerId} null) is free and counts
     * toward nobody's claim limit, as on Paper.
     */
    synchronized @NotNull CreateClaimResult createClaim(
            @NotNull String worldKey,
            @NotNull ClaimBounds bounds,
            @Nullable UUID ownerId,
            @Nullable ServerPlayer player,
            boolean bypassClaimCountLimit)
            throws IOException
    {
        return createRoot(worldKey, bounds, ownerId, player, bypassClaimCountLimit, false);
    }

    synchronized @NotNull CreateClaimResult createPlayerVolume(
            @NotNull String worldKey, @NotNull ClaimBounds bounds, @NotNull UUID ownerId,
            @Nullable ServerPlayer player) throws IOException
    {
        return createRoot(worldKey, bounds, ownerId, player, bypassesClaimCountLimit(ownerId, player), true);
    }

    private @NotNull CreateClaimResult createRoot(
            String worldKey, ClaimBounds bounds, @Nullable UUID ownerId, @Nullable ServerPlayer player,
            boolean bypassClaimCountLimit, boolean threeDimensional) throws IOException
    {
        if (ownerId != null && !bypassClaimCountLimit && hasReachedClaimCountLimit(ownerId))
        {
            return CreateClaimResult.claimCountLimitReached();
        }

        ClaimSnapshot snapshot = new ClaimSnapshot(
                this.nextClaimId,
                worldKey,
                ownerId,
                null,
                bounds,
                threeDimensional,
                false
        );

        Integer remainingAfter = null;
        if (ownerId != null)
        {
            ClaimBlockBalance balance = this.claimBlocks.balance(ownerId, this.claimIndex.snapshots());
            long cost = this.claimBlocks.cost(snapshot);
            if (cost > balance.remaining())
            {
                return CreateClaimResult.insufficientClaimBlocks(
                        (int) Math.min(Integer.MAX_VALUE, ClaimBlockCost.missing(cost, balance.remaining())),
                        balance.remaining()
                );
            }
            remainingAfter = balance.remaining() - (int) cost;
        }

        for (ClaimSnapshot candidate : this.claimIndex.candidates(snapshot.worldKey(), snapshot.bounds()))
        {
            if (snapshot.overlaps(candidate))
            {
                return CreateClaimResult.overlap(candidate);
            }
        }

        List<ClaimDocument> documents = mutableDocuments();
        documents.add(ClaimDocument.create(snapshot, System.currentTimeMillis()));
        long previousNextClaimId = this.nextClaimId;
        this.nextClaimId = Math.max(this.nextClaimId + 1L, snapshot.id() + 1L);
        try
        {
            replaceAndSave(documents);
        }
        catch (IOException e)
        {
            this.nextClaimId = previousNextClaimId;
            throw e;
        }
        ModPlatform.fireClaimCreatedIfInstalled(snapshot, player);
        return CreateClaimResult.created(snapshot, remainingAfter);
    }

    /**
     * Whether a player may not take on another top-level claim, online or not. Paper's
     * {@code overrideclaimcountlimit} permission is only read while the player is online.
     */
    synchronized boolean isAtClaimCountLimit(@NotNull UUID playerId, @Nullable ServerPlayer online)
    {
        return !bypassesClaimCountLimit(playerId, online) && hasReachedClaimCountLimit(playerId);
    }

    synchronized boolean hasReachedClaimCountLimit(@NotNull ServerPlayer player)
    {
        UUID playerId = player.getUUID();
        return !bypassesClaimCountLimit(playerId, player)
                && hasReachedClaimCountLimit(playerId);
    }

    synchronized @NotNull UpdateClaimResult updateClaimBounds(
            long claimId,
            @NotNull ClaimBounds bounds,
            @Nullable ServerPlayer player)
            throws IOException
    {
        ClaimSnapshot existing = this.claimIndex.get(claimId);
        if (existing == null)
        {
            return UpdateClaimResult.missingResult();
        }

        ClaimSnapshot updated = reshaped(existing, bounds);
        UpdateClaimResult refused = placementRefusal(existing, updated);
        if (refused != null)
        {
            return refused;
        }

        ClaimDocument existingDocument = this.documentsByClaimId.get(claimId);
        if (existingDocument == null)
        {
            return UpdateClaimResult.missingResult();
        }

        Integer remainingAfter = null;
        if (existing.ownerId() != null
                && existing.parentId() == null
                && !existing.subdivision())
        {
            ResizeBudget budget = resizeBudget(existing);
            int missing = budget.missing(bounds);
            if (missing > 0)
            {
                return UpdateClaimResult.insufficientClaimBlocks(missing, budget.remaining(existing.bounds()));
            }
            remainingAfter = budget.remaining(bounds);
        }

        List<ClaimDocument> documents = mutableDocuments();
        replaceDocument(
                documents,
                existingDocument.withSnapshot(updated, System.currentTimeMillis())
        );
        replaceAndSave(documents);
        ModPlatform.fireClaimModifiedIfInstalled(existing, updated, player);
        return UpdateClaimResult.updated(updated, remainingAfter);
    }

    /**
     * The placement checks of {@link #updateClaimBounds} without the claim-block check or saving, for
     * previewing a resize as it is drawn.
     *
     * @return why the claim may not take these bounds, or null when it may
     */
    synchronized @Nullable UpdateClaimResult checkPlacement(long claimId, @NotNull ClaimBounds bounds)
    {
        ClaimSnapshot existing = this.claimIndex.get(claimId);
        if (existing == null)
        {
            return UpdateClaimResult.missingResult();
        }
        return placementRefusal(existing, reshaped(existing, bounds));
    }

    private static @NotNull ClaimSnapshot reshaped(@NotNull ClaimSnapshot existing, @NotNull ClaimBounds bounds)
    {
        return new ClaimSnapshot(
                existing.id(),
                existing.worldKey(),
                existing.ownerId(),
                existing.parentId(),
                bounds,
                existing.threeDimensional(),
                existing.subdivision()
        );
    }

    private @Nullable UpdateClaimResult placementRefusal(
            @NotNull ClaimSnapshot existing,
            @NotNull ClaimSnapshot updated)
    {
        long claimId = Objects.requireNonNull(existing.id());
        // A claim keeps its own subdivisions inside, as Paper requires.
        ClaimSnapshot leftOutside = ClaimPlacement.subdivisionLeftOutside(updated, subdivisionsOf(claimId));
        if (leftOutside != null)
        {
            return UpdateClaimResult.placement(PlacementProblem.EXCLUDES_SUBDIVISION, leftOutside);
        }
        ClaimSnapshot parent = existing.parentId() == null ? null : this.claimIndex.get(existing.parentId());
        if (parent != null)
        {
            // A subdivision stays in its parent and clear of its siblings; other claims cannot reach it there.
            if (!ClaimPlacement.fitsInParent(parent, updated.bounds(), existing.threeDimensional()))
            {
                return UpdateClaimResult.placement(PlacementProblem.OUTSIDE_PARENT, parent);
            }
            ClaimSnapshot sibling = ClaimPlacement.overlappingSibling(updated, subdivisionsOf(parent.id()));
            if (sibling != null)
            {
                return UpdateClaimResult.placement(PlacementProblem.OVERLAPS_SIBLING, sibling);
            }
            return null;
        }

        Set<Long> family = descendantIds(claimId, this.documentsByClaimId.values());
        for (ClaimSnapshot candidate : this.claimIndex.candidates(updated.worldKey(), updated.bounds()))
        {
            if (!family.contains(candidate.id()) && updated.overlaps(candidate))
            {
                return UpdateClaimResult.overlap(candidate);
            }
        }
        return null;
    }

    synchronized @Nullable ClaimSnapshot deleteClaim(long claimId, @Nullable ServerPlayer player)
            throws IOException
    {
        return deleteClaimAs(claimId, player == null ? null : player.getUUID(), player);
    }

    synchronized @Nullable ClaimSnapshot deleteClaimAs(
            long claimId,
            @Nullable UUID actorId,
            @Nullable ServerPlayer player)
            throws IOException
    {
        ClaimSnapshot claim = this.claimIndex.get(claimId);
        if (claim == null)
        {
            return null;
        }

        FabricClaimBlockService.PlayerDataUpdate playerDataUpdate = null;
        if (actorId != null
                && actorId.equals(claim.ownerId())
                && claim.parentId() == null
                && !claim.subdivision())
        {
            playerDataUpdate = this.claimBlocks.prepareAbandonment(
                    actorId,
                    this.claimBlocks.cost(claim)
            );
        }

        List<ClaimDocument> originalDocuments = mutableDocuments();
        List<ClaimDocument> updatedDocuments = new ArrayList<>(originalDocuments);
        Set<Long> deletedIds = descendantIds(claimId, updatedDocuments);
        updatedDocuments.removeIf(document -> deletedIds.contains(document.snapshot().id()));
        replaceAndSave(updatedDocuments);
        if (playerDataUpdate != null)
        {
            try
            {
                this.claimBlocks.apply(playerDataUpdate);
            }
            catch (IOException playerDataFailure)
            {
                try
                {
                    replaceAndSave(originalDocuments);
                }
                catch (IOException rollbackFailure)
                {
                    playerDataFailure.addSuppressed(rollbackFailure);
                }
                throw playerDataFailure;
            }
        }
        ModPlatform.fireClaimDeletedIfInstalled(claim, player);
        return claim;
    }

    /**
     * Gives a top-level claim a new owner, keeping its trust, flags and shape, as Paper's
     * {@code changeClaimOwner}. Subdivisions that recorded the old owner follow the claim.
     *
     * @param newOwnerId the new owner, or null to make the claim administrative
     * @return the claim under its new owner, or null when the claim is unknown
     * @throws IllegalArgumentException for a subdivision, which only changes hands with its claim
     */
    synchronized @Nullable ClaimSnapshot changeOwner(
            long claimId,
            @Nullable UUID newOwnerId,
            @Nullable ServerPlayer actor)
            throws IOException
    {
        ClaimDocument document = this.documentsByClaimId.get(claimId);
        if (document == null)
        {
            return null;
        }
        if (document.snapshot().parentId() != null)
        {
            throw new IllegalArgumentException("Only top-level claims change owner.");
        }

        UUID previousOwnerId = document.snapshot().ownerId();
        long now = System.currentTimeMillis();
        List<ClaimDocument> documents = mutableDocuments();
        for (Long id : descendantIds(claimId, documents))
        {
            ClaimDocument member = this.documentsByClaimId.get(id);
            if (id == claimId || (previousOwnerId != null && previousOwnerId.equals(member.snapshot().ownerId())))
            {
                replaceDocument(documents, member.withOwner(newOwnerId, now));
            }
        }
        replaceAndSave(documents);
        ClaimSnapshot updated = this.claimIndex.get(claimId);
        ModPlatform.fireClaimTransferredIfInstalled(updated, newOwnerId, actor);
        return updated;
    }

    /** @return the administrative claims, not counting subdivisions */
    synchronized @NotNull List<ClaimSnapshot> topLevelAdminClaims()
    {
        List<ClaimSnapshot> result = new ArrayList<>();
        for (ClaimSnapshot claim : this.claimIndex.snapshots())
        {
            if (claim.parentId() == null && claim.ownerId() == null)
            {
                result.add(claim);
            }
        }
        return result;
    }

    /**
     * Grants trust in each claim and in the subdivisions that inherit from it, as Paper's trust
     * commands do, saving once.
     */
    synchronized void grantTrust(
            @NotNull Collection<ClaimSnapshot> targets,
            @NotNull String identifier,
            @NotNull ClaimTrustLevel level)
            throws IOException
    {
        if (level == ClaimTrustLevel.EDIT)
        {
            throw new IllegalArgumentException("Edit trust is owner-only.");
        }
        String normalized = requireIdentifier(identifier);
        updateTrust(inheritingClaimIds(targets), document -> document.trust().grant(normalized, level));
    }

    /**
     * Revokes every kind of trust an identifier holds in each claim and all its subdivisions, as
     * Paper's {@code dropPermission} does. Deny entries stay, so a subdivision keeps refusing trust
     * its parent might grant again.
     */
    synchronized void revokeTrust(
            @NotNull Collection<ClaimSnapshot> targets,
            @NotNull String identifier)
            throws IOException
    {
        revokeTrust(targets, identifier, true);
    }

    /** Returns false if a manager would demote a peer anywhere in the affected claims. */
    synchronized boolean revokeTrust(
            @NotNull Collection<ClaimSnapshot> targets,
            @NotNull String identifier,
            boolean mayDemoteManagers)
            throws IOException
    {
        String normalized = requireIdentifier(identifier);
        Set<Long> affected = descendantIds(targets);
        Set<Long> deny = new LinkedHashSet<>();
        for (Long id : affected)
        {
            ClaimDocument document = this.documentsByClaimId.get(id);
            if (document == null) continue;
            ClaimSnapshot parent = trustParent(document.snapshot());
            // A parent being revoked in the same operation cannot restore its old grant.
            ClaimTrustSnapshot inherited = parent == null || affected.contains(parent.id()) ? null : trustFor(parent);
            if (!mayDemoteManagers && (grants(document.trust(), normalized, ClaimTrustLevel.MANAGE)
                    || inherited != null && grants(inherited, normalized, ClaimTrustLevel.MANAGE)))
            {
                return false;
            }
            // A remaining public grant or a parent's grant would immediately restore access.
            // NEIGHBOR is the lowest level and includes standalone neighbor grants.
            if ((!ClaimTrustSnapshot.PUBLIC_IDENTIFIER.equals(normalized)
                    && document.trust().hasPublicPermission(ClaimTrustLevel.NEIGHBOR))
                    || inherited != null && grants(inherited, normalized, ClaimTrustLevel.NEIGHBOR))
            {
                deny.add(id);
            }
        }
        updateTrust(affected, document -> {
            ClaimTrustSnapshot revoked = document.trust().revoke(normalized);
            if (!deny.contains(document.snapshot().id())) return revoked;
            Set<String> denied = new LinkedHashSet<>(revoked.deniedIdentifiers());
            denied.add(normalized);
            return new ClaimTrustSnapshot(revoked.ownerId(), revoked.permissionsByIdentifier(),
                    revoked.managerIdentifiers(), revoked.neighborIdentifiers(), denied,
                    revoked.pvpTrustedIdentifiers(), revoked.pveTrustedIdentifiers());
        });
        return true;
    }

    private boolean grants(
            @NotNull ClaimTrustSnapshot trust,
            @NotNull String identifier,
            @NotNull ClaimTrustLevel level)
    {
        // A stored manager must be protected even if currently denied. A player
        // can also hold a grant through an active provider-backed permission.
        if (trust.hasExplicitIdentifierPermission(identifier, level) || trust.hasPublicPermission(level)) return true;
        if (identifier.startsWith("[") || ClaimTrustSnapshot.PUBLIC_IDENTIFIER.equals(identifier)) return false;
        UUID playerId;
        try
        {
            playerId = UUID.fromString(identifier);
        }
        catch (IllegalArgumentException notAPlayer)
        {
            return false;
        }
        return !trust.isOwner(playerId) && FabricClaimTrustEvaluator.allows(playerId, trust, level, this.permissions);
    }

    /** Clears all trust, including deny entries, in each claim and all its subdivisions. */
    synchronized void clearTrust(@NotNull Collection<ClaimSnapshot> targets) throws IOException
    {
        updateTrust(descendantIds(targets), document -> ClaimTrustSnapshot.empty(document.trust().ownerId()));
    }

    private void updateTrust(
            @NotNull Set<Long> claimIds,
            @NotNull java.util.function.Function<ClaimDocument, ClaimTrustSnapshot> change)
            throws IOException
    {
        List<ClaimDocument> documents = mutableDocuments();
        boolean changed = false;
        for (Long claimId : claimIds)
        {
            ClaimDocument document = this.documentsByClaimId.get(claimId);
            if (document == null)
            {
                continue;
            }
            ClaimTrustSnapshot updated = change.apply(document);
            if (!updated.equals(document.trust()))
            {
                replaceDocument(documents, document.withTrust(updated));
                changed = true;
            }
        }
        if (changed)
        {
            replaceAndSave(documents);
        }
    }

    /**
     * @return the claims plus the subdivisions below them that inherit their trust: not restricted,
     *         and not staff-administered, as Paper's {@code propagateTrustToChildren} walks them
     */
    private @NotNull Set<Long> inheritingClaimIds(@NotNull Collection<ClaimSnapshot> targets)
    {
        Set<Long> result = new LinkedHashSet<>();
        for (ClaimSnapshot target : targets)
        {
            if (target.id() != null)
            {
                result.add(target.id());
            }
        }
        boolean changed;
        do
        {
            changed = false;
            for (ClaimDocument document : this.documentsByClaimId.values())
            {
                Long parentId = document.snapshot().parentId();
                if (parentId != null
                        && result.contains(parentId)
                        && !document.inheritNothing()
                        && !isNested(document.snapshot())
                        && !isAdminSubdivision(document)
                        && result.add(document.snapshot().id()))
                {
                    changed = true;
                }
            }
        }
        while (changed);
        return result;
    }

    synchronized @NotNull Set<Long> descendantIds(@NotNull Collection<ClaimSnapshot> targets)
    {
        Set<Long> result = new LinkedHashSet<>();
        for (ClaimSnapshot target : targets)
        {
            if (target.id() != null)
            {
                result.addAll(descendantIds(target.id(), this.documentsByClaimId.values()));
            }
        }
        return result;
    }

    private static boolean isAdminSubdivision(@NotNull ClaimDocument document)
    {
        return Boolean.TRUE.equals(document.extraFields().get(ADMIN_SUBDIVISION_FIELD));
    }

    /** @return whether a subdivision is staff space inside a player's claim, as Paper marks it */
    synchronized boolean isAdminSubdivision(@NotNull ClaimSnapshot claim)
    {
        // A child inside staff-managed space must not restore the root owner's edit rights.
        int remaining = this.documentsByClaimId.size();
        for (ClaimSnapshot cursor = claim; cursor != null && cursor.parentId() != null && remaining-- > 0; )
        {
            ClaimDocument document = this.documentsByClaimId.get(cursor.id());
            if (document != null && isAdminSubdivision(document)) return true;
            cursor = this.claimIndex.get(cursor.parentId());
        }
        return false;
    }

    /** An administrative descendant pins the branch against player abandonment. */
    synchronized boolean containsAdminSubdivision(long claimId)
    {
        for (Long id : descendantIds(claimId, this.documentsByClaimId.values()))
        {
            ClaimDocument document = this.documentsByClaimId.get(id);
            if (document != null && isAdminSubdivision(document)) return true;
        }
        return false;
    }

    synchronized boolean isNested(@NotNull ClaimSnapshot claim)
    {
        if (claim.parentId() == null) return false;
        ClaimSnapshot parent = this.claimIndex.get(claim.parentId());
        return parent != null && parent.parentId() != null;
    }

    synchronized int depth(@Nullable ClaimSnapshot claim)
    {
        if (claim == null) return -1;
        int depth = 0;
        while (claim.parentId() != null && depth < MAX_SUBDIVISION_DEPTH)
        {
            claim = this.claimIndex.get(claim.parentId());
            if (claim == null) return MAX_SUBDIVISION_DEPTH;
            depth++;
        }
        return depth;
    }

    /** Rechecked at commit because the server may reload its configuration mid-draft. */
    synchronized @Nullable PlacementProblem nestingProblem(@NotNull ClaimSnapshot parent)
    {
        if (parent.parentId() == null) return null;
        if (!this.allowNestedSubdivisions) return PlacementProblem.NESTING_DISABLED;
        return depth(parent) >= MAX_SUBDIVISION_DEPTH ? PlacementProblem.DEPTH_LIMIT : null;
    }

    /** @return a claim's own subdivisions, one level down */
    synchronized @NotNull List<ClaimSnapshot> subdivisionsOf(long claimId)
    {
        List<ClaimSnapshot> result = new ArrayList<>();
        for (ClaimSnapshot snapshot : this.claimIndex.snapshots())
        {
            if (Long.valueOf(claimId).equals(snapshot.parentId()))
            {
                result.add(snapshot);
            }
        }
        return result;
    }

    /**
     * Creates a subdivision in a claim, as Paper's {@code createClaim} does with a parent: inside the
     * parent's columns, clear of its other subdivisions and free of claim blocks. It inherits the
     * parent's trust only on the first level and only if the parent permits inheritance.
     *
     * @param bounds a 2D subdivision spans from the parent's floor to the top of the world
     */
    synchronized @NotNull SubdivisionResult createSubdivision(
            long parentId,
            @NotNull ClaimBounds bounds,
            boolean threeDimensional,
            @Nullable ServerPlayer player)
            throws IOException
    {
        ClaimSnapshot parent = this.claimIndex.get(parentId);
        ClaimDocument parentDocument = this.documentsByClaimId.get(parentId);
        if (parent == null || parentDocument == null)
        {
            return SubdivisionResult.failed(PlacementProblem.OUTSIDE_PARENT, parent);
        }
        PlacementProblem nesting = nestingProblem(parent);
        if (nesting != null) return SubdivisionResult.failed(nesting, parent);
        // Paper reserves a floor and ceiling block for a rectangular volume inside a 3D parent.
        // Shaped children may use the parent's faces. Neither kind requires a horizontal inset.
        if (!ClaimPlacement.fitsInParent(parent, bounds, threeDimensional)
                || parent.threeDimensional() && !bounds.isShaped()
                && (bounds.minY() <= parent.bounds().minY() || bounds.maxY() >= parent.bounds().maxY()))
        {
            return SubdivisionResult.failed(PlacementProblem.OUTSIDE_PARENT, parent);
        }

        ClaimSnapshot snapshot = new ClaimSnapshot(
                this.nextClaimId, parent.worldKey(), null, parentId, bounds, threeDimensional, true);
        ClaimSnapshot sibling = ClaimPlacement.overlappingSibling(snapshot, subdivisionsOf(parentId));
        if (sibling != null)
        {
            return SubdivisionResult.failed(PlacementProblem.OVERLAPS_SIBLING, sibling);
        }

        ClaimDocument document = ClaimDocument.create(snapshot, System.currentTimeMillis());
        if (parent.parentId() != null || parentDocument.inheritNothingForNewSubdivisions())
        {
            document = document.withInheritNothing(true);
        }
        List<ClaimDocument> documents = mutableDocuments();
        documents.add(document);
        long previousNextClaimId = this.nextClaimId;
        this.nextClaimId = Math.max(this.nextClaimId + 1L, snapshot.id() + 1L);
        try
        {
            replaceAndSave(documents);
        }
        catch (IOException e)
        {
            this.nextClaimId = previousNextClaimId;
            throw e;
        }
        ModPlatform.fireClaimCreatedIfInstalled(snapshot, player);
        return SubdivisionResult.created(snapshot);
    }

    /**
     * {@code /restrictsubclaim} in a subdivision: it stops, or starts again, inheriting its parent's
     * trust. Restricting also drops the copies of the parent's grants that the trust commands placed
     * in it, as Paper does.
     *
     * @return whether the subdivision is now restricted, or null when it is not a subdivision
     */
    synchronized @Nullable Boolean toggleSubdivisionRestriction(long subdivisionId) throws IOException
    {
        ClaimDocument document = this.documentsByClaimId.get(subdivisionId);
        Long parentId = document == null ? null : document.snapshot().parentId();
        ClaimDocument parent = parentId == null ? null : this.documentsByClaimId.get(parentId);
        if (document == null || parent == null || parent.snapshot().parentId() != null)
        {
            return null;
        }
        boolean restricted = !document.inheritNothing();
        List<ClaimDocument> documents = mutableDocuments();
        replaceDocument(documents, restricted(document, parent, restricted));
        replaceAndSave(documents);
        return restricted;
    }

    /**
     * {@code /restrictsubclaim} in a top-level claim: whether its subdivisions inherit its trust, now
     * and when they are made from here on.
     *
     * @return whether its subdivisions are now restricted, or null for an unknown claim
     */
    synchronized @Nullable Boolean toggleNewSubdivisionRestriction(long claimId) throws IOException
    {
        ClaimDocument document = this.documentsByClaimId.get(claimId);
        if (document == null || document.snapshot().parentId() != null)
        {
            return null;
        }
        boolean restricted = !document.inheritNothingForNewSubdivisions();
        List<ClaimDocument> documents = mutableDocuments();
        replaceDocument(documents, document.withInheritNothingForNewSubdivisions(restricted));
        for (ClaimSnapshot child : subdivisionsOf(claimId))
        {
            ClaimDocument childDocument = this.documentsByClaimId.get(child.id());
            if (childDocument != null)
            {
                replaceDocument(documents, restricted(childDocument, document, restricted));
            }
        }
        replaceAndSave(documents);
        return restricted;
    }

    private static @NotNull ClaimDocument restricted(
            @NotNull ClaimDocument subdivision,
            @NotNull ClaimDocument parent,
            boolean restricted)
    {
        if (!restricted)
        {
            return subdivision.withInheritNothing(false);
        }
        ClaimDocument updated = subdivision.withInheritNothing(true);
        return subdivision.inheritNothing() ? updated : updated.withTrust(withoutInheritedTrust(subdivision.trust(), parent.trust()));
    }

    /** The subdivision's trust less the grants it holds at the same level as its parent: the inherited copies. */
    static @NotNull ClaimTrustSnapshot withoutInheritedTrust(
            @NotNull ClaimTrustSnapshot subdivision,
            @NotNull ClaimTrustSnapshot parent)
    {
        Map<String, ClaimTrustLevel> permissions = new LinkedHashMap<>(subdivision.permissionsByIdentifier());
        for (Map.Entry<String, ClaimTrustLevel> grant : parent.permissionsByIdentifier().entrySet())
        {
            if (grant.getValue() == permissions.get(grant.getKey()))
            {
                permissions.remove(grant.getKey());
            }
        }
        Set<String> managers = new LinkedHashSet<>(subdivision.managerIdentifiers());
        managers.removeAll(parent.managerIdentifiers());
        return new ClaimTrustSnapshot(
                subdivision.ownerId(),
                permissions,
                managers,
                subdivision.neighborIdentifiers(),
                subdivision.deniedIdentifiers(),
                subdivision.pvpTrustedIdentifiers(),
                subdivision.pveTrustedIdentifiers());
    }

    /** @return the top-level claims a player owns, which Paper's all-claims commands act on */
    synchronized @NotNull List<ClaimSnapshot> topLevelClaimsOwnedBy(@NotNull UUID ownerId)
    {
        List<ClaimSnapshot> result = new ArrayList<>();
        for (ClaimSnapshot snapshot : this.claimIndex.snapshots())
        {
            if (ownerId.equals(snapshot.ownerId()) && snapshot.parentId() == null && !snapshot.subdivision())
            {
                result.add(snapshot);
            }
        }
        return result;
    }

    synchronized boolean hasSubdivisions(@NotNull ClaimSnapshot claim)
    {
        Long id = claim.id();
        if (id == null)
        {
            return false;
        }
        for (ClaimSnapshot snapshot : this.claimIndex.snapshots())
        {
            if (id.equals(snapshot.parentId()))
            {
                return true;
            }
        }
        return false;
    }

    synchronized @Nullable ClaimSnapshot findClaimAt(@NotNull ServerLevel level, @NotNull BlockPos pos)
    {
        return this.claimIndex.findAt(worldKey(level), pos.getX(), pos.getY(), pos.getZ(), false, false);
    }

    synchronized @Nullable ClaimSnapshot claimById(long claimId)
    {
        return this.claimIndex.get(claimId);
    }

    /**
     * @return the flag's current value, or null when the claim is unknown
     */
    synchronized @Nullable Boolean flag(long claimId, @NotNull ClaimFlag flag)
    {
        ClaimDocument document = this.documentsByClaimId.get(claimId);
        return document == null ? null : document.flag(flag);
    }

    /**
     * Writes one policy flag and persists the claim.
     *
     * @return the stored value, or null when the claim is unknown
     */
    synchronized @Nullable Boolean setFlag(long claimId, @NotNull ClaimFlag flag, boolean value)
            throws IOException
    {
        ClaimDocument document = this.documentsByClaimId.get(claimId);
        if (document == null)
        {
            return null;
        }
        if (document.flag(flag) == value)
        {
            // Nothing to write; avoid rewriting the file for a no-op toggle.
            return value;
        }

        List<ClaimDocument> documents = mutableDocuments();
        replaceDocument(documents, document.withFlag(flag, value));
        replaceAndSave(documents);
        return value;
    }

    /**
     * Writes one policy flag on several claims and persists them together.
     *
     * @return how many of the claims are known
     */
    synchronized int setFlag(@NotNull Collection<Long> claimIds, @NotNull ClaimFlag flag, boolean value)
            throws IOException
    {
        List<ClaimDocument> documents = mutableDocuments();
        int found = 0;
        boolean changed = false;
        for (Long claimId : claimIds)
        {
            ClaimDocument document = this.documentsByClaimId.get(claimId);
            if (document == null)
            {
                continue;
            }
            found++;
            if (document.flag(flag) != value)
            {
                replaceDocument(documents, document.withFlag(flag, value));
                changed = true;
            }
        }
        if (changed)
        {
            replaceAndSave(documents);
        }
        return found;
    }

    /**
     * Records an explicit /claimpvp toggle, including the marker Paper reads to know the claim's own
     * setting decides.
     *
     * @return false when the claim is unknown
     */
    synchronized boolean setPvpToggle(long claimId, boolean enabled) throws IOException
    {
        ClaimDocument document = this.documentsByClaimId.get(claimId);
        if (document == null)
        {
            return false;
        }
        List<ClaimDocument> documents = mutableDocuments();
        replaceDocument(documents, document.withPvpToggle(enabled));
        replaceAndSave(documents);
        return true;
    }

    /**
     * @return whether the claim is a subdivision that inherits nothing from its parent
     */
    synchronized boolean isRestrictedSubdivision(@NotNull ClaimSnapshot claim)
    {
        Long id = claim.id();
        ClaimDocument document = id == null ? null : this.documentsByClaimId.get(id);
        return claim.parentId() != null && (isNested(claim) || document != null && document.inheritNothing());
    }

    synchronized @Nullable ClaimTrustSnapshot trustFor(@NotNull ClaimSnapshot claim)
    {
        Long id = claim.id();
        ClaimDocument document = id == null ? null : this.documentsByClaimId.get(id);
        return document == null ? null : document.trust();
    }

    /**
     * Trust as Paper's {@code Claim.checkPermission} decides it, staff overrides aside. The owner, of
     * the claim or of the claim a subdivision belongs to, may do anything. Otherwise trust granted in
     * the claim itself or to the public counts, and a first-level subdivision that is not restricted
     * also honours its parent's trust, unless the player is denied in the subdivision. Nobody but
     * staff reshapes an administrative subdivision or hands out trust in it.
     */
    synchronized boolean allows(
            @NotNull ClaimSnapshot claim,
            @NotNull UUID playerId,
            @NotNull ClaimTrustLevel required)
    {
        if (isAdminSubdivision(claim) && (required == ClaimTrustLevel.EDIT || required == ClaimTrustLevel.MANAGE))
        {
            return false;
        }
        if (playerId.equals(effectiveOwnerId(claim)))
        {
            return true;
        }

        ClaimTrustSnapshot trust = trustForOrEmpty(claim);
        if (FabricClaimTrustEvaluator.allows(playerId, trust, required, this.permissions))
        {
            return true;
        }

        ClaimSnapshot parent = trustParent(claim);
        if (parent == null)
        {
            return false;
        }
        ClaimAccessSubject subject = FabricClaimTrustEvaluator.subject(playerId, trust, this.permissions);
        if (trust.isPermissionDenied(subject, required)) return false;
        if (trust.isPermissionDenied(ClaimTrustSnapshot.PUBLIC_IDENTIFIER, required))
        {
            // /untrust public suppresses only the parent's public fallback.
            ClaimTrustSnapshot inherited = trustForOrEmpty(parent);
            return inherited.hasExplicitPermission(
                    FabricClaimTrustEvaluator.subject(playerId, inherited, this.permissions), required);
        }
        return allows(parent, playerId, required);
    }

    /** Only first-level, unrestricted subdivisions consult a parent for missing trust. */
    private @Nullable ClaimSnapshot trustParent(@NotNull ClaimSnapshot claim)
    {
        Long parentId = claim.parentId();
        ClaimSnapshot parent = parentId == null ? null : this.claimIndex.get(parentId);
        return parent == null || parent.parentId() != null || isRestrictedSubdivision(claim) ? null : parent;
    }

    /**
     * Checks trust the way Paper's {@code Claim.checkPermission} does for a player: staff with
     * {@code griefprevention.adminclaims} hold every permission in administrative claims, and
     * everyone else needs to own the claim or be trusted in it.
     */
    boolean allows(
            @NotNull ClaimSnapshot claim,
            @NotNull Player player,
            @NotNull ClaimTrustLevel required)
    {
        if (player instanceof ServerPlayer)
        {
            ServerPlayer serverPlayer = (ServerPlayer) player;
            // Staff run an administrative subdivision as they run an administrative claim.
            if (isAdminSubdivision(claim))
            {
                if (hasPermission(serverPlayer, FabricPermissionDefaults.ADMIN_CLAIMS))
                {
                    return true;
                }
                if (required == ClaimTrustLevel.EDIT || required == ClaimTrustLevel.MANAGE)
                {
                    return false;
                }
            }
            if (isAdminClaim(claim) && hasPermission(serverPlayer, FabricPermissionDefaults.ADMIN_CLAIMS))
            {
                // Paper's RequireIgnoreClaimsInAdminClaims: staff must /ignoreclaims before admin-claim
                // build/container bypass applies (matches Claim.staffMustIgnoreClaims on Bukkit).
                boolean requireIgnore = this.requireIgnoreClaimsInAdminClaims
                        && (required == ClaimTrustLevel.BUILD || required == ClaimTrustLevel.CONTAINER);
                if (!requireIgnore || isIgnoringClaims(serverPlayer.getUUID()))
                {
                    return true;
                }
                // fall through to normal trust/ignore checks
            }
            // Staff in /ignoreclaims mode pass whatever their bypass permission covers; editing
            // another player's claim takes deleteclaims, and only while ignoring claims.
            if (isIgnoringClaims(serverPlayer.getUUID()) && hasPermission(serverPlayer,
                    required == ClaimTrustLevel.EDIT ? FabricPermissionDefaults.DELETE_CLAIMS
                            : FabricPermissionDefaults.IGNORE_CLAIMS))
            {
                return true;
            }
        }
        return allows(claim, player.getUUID(), required);
    }

    /**
     * Turns {@code /ignoreclaims} on or off for a player, as Paper's {@code toggleIgnoreClaims}.
     *
     * <p>A player granted automatic ignoring on join already has protections off, so their first
     * {@code /ignoreclaims} turns automatic ignoring back off for the rest of the session
     * (until they toggle it back on, or relog and are granted it again) instead of toggling a
     * second flag into the ignoring state they are already in.
     *
     * @return whether the player now ignores claims
     */
    boolean toggleIgnoringClaims(@NotNull UUID playerId)
    {
        if (this.autoIgnoreClaims.remove(playerId))
        {
            return this.ignoringClaims.contains(playerId);
        }
        if (this.ignoringClaims.remove(playerId))
        {
            return false;
        }
        this.ignoringClaims.add(playerId);
        return true;
    }

    boolean isIgnoringClaims(@NotNull UUID playerId)
    {
        return this.ignoringClaims.contains(playerId) || this.autoIgnoreClaims.contains(playerId);
    }

    /** Ends a player's {@code /ignoreclaims} mode, as logging out does on Paper. */
    void stopIgnoringClaims(@NotNull UUID playerId)
    {
        this.ignoringClaims.remove(playerId);
        this.autoIgnoreClaims.remove(playerId);
    }

    /** @return whether a claim, or the claim a subdivision belongs to, has no owning player */
    synchronized boolean isAdminClaim(@NotNull ClaimSnapshot claim)
    {
        return effectiveOwnerId(claim) == null;
    }

    /** @return the player a claim answers to, walking up from a subdivision; null for admin claims */
    synchronized @Nullable UUID effectiveOwnerId(@NotNull ClaimSnapshot claim)
    {
        return ClaimOwnership.effectiveOwnerId(claim, this.claimIndex::get);
    }

    /**
     * Checks a GriefPrevention permission node, applying plugin.yml's defaults and parent nodes
     * where the permission provider has no value.
     */
    boolean hasPermission(@NotNull ServerPlayer player, @NotNull String permission)
    {
        UUID playerId = player.getUUID();
        return FabricPermissionDefaults.resolve(
                permission,
                node -> this.permissions.permissionValue(playerId, node),
                isOperator(player));
    }

    /**
     * A permission node for a player who may be offline, with plugin.yml's defaults. May complete on
     * the permission provider's thread.
     *
     * @param operator whether the player is a server operator
     */
    @NotNull CompletableFuture<Boolean> hasPermissionOffline(
            @NotNull UUID playerId,
            @NotNull String permission,
            boolean operator)
    {
        return this.permissions.resolveOffline(playerId, permission, operator);
    }

    /**
     * @return the player's value for a permission node, or the given default when no permission
     *         provider decides it
     */
    boolean hasPermission(@NotNull ServerPlayer player, @NotNull String permission, boolean defaultValue)
    {
        return this.claimBlocks.permissionOrDefault(player.getUUID(), permission, defaultValue);
    }

    /**
     * @return the default Paper grants operators, for permissions whose plugin.yml default is op
     */
    static boolean isOperator(@NotNull ServerPlayer player)
    {
        return FabricVersionCompat.isGameMaster(player);
    }

    synchronized @Nullable ClaimDocument documentFor(long claimId)
    {
        return this.documentsByClaimId.get(claimId);
    }

    synchronized @NotNull ClaimBlockBalance claimBlockBalance(@NotNull UUID playerId) throws IOException
    {
        return this.claimBlocks.balance(playerId, this.claimIndex.snapshots());
    }

    /** Excluding the old claim first avoids refunding a large volume against a clamped balance. */
    synchronized @NotNull ResizeBudget resizeBudget(@NotNull ClaimSnapshot claim) throws IOException
    {
        UUID owner = Objects.requireNonNull(claim.ownerId());
        List<ClaimSnapshot> others = topLevelClaimsOwnedBy(owner);
        others.removeIf(other -> Objects.equals(other.id(), claim.id()));
        return new ResizeBudget(claim, this.claimBlocks.balance(owner, others).remaining(),
                this.claimBlocks.use2DClaimBlockCostFor3DClaims());
    }

    @NotNull String worldKey(@NotNull ServerLevel level)
    {
        String identifier = level.dimension().identifier().toString();
        if ("minecraft:overworld".equals(identifier))
        {
            return "world";
        }
        if ("minecraft:the_nether".equals(identifier))
        {
            return "world_nether";
        }
        if ("minecraft:the_end".equals(identifier))
        {
            return "world_the_end";
        }
        return identifier;
    }

    private void replaceAndSave(
            @NotNull List<ClaimDocument> documents)
            throws IOException
    {
        ClaimFileStore.save(this.dataFolder, documents, this.nextClaimId);
        List<ClaimSnapshot> snapshots = new ArrayList<>();
        Map<Long, ClaimDocument> byId = new LinkedHashMap<>();
        for (ClaimDocument document : documents)
        {
            snapshots.add(document.snapshot());
            byId.put(document.snapshot().id(), document);
        }
        this.claimIndex.rebuild(snapshots);
        this.documentsByClaimId.clear();
        this.documentsByClaimId.putAll(byId);
        this.logger.info("Saved {} native {} claims to {}.", snapshots.size(), ModPlatform.currentLoaderName(), this.dataFolder);
    }

    private @NotNull List<ClaimDocument> mutableDocuments()
    {
        return new ArrayList<>(this.documentsByClaimId.values());
    }

    private static void replaceDocument(
            @NotNull List<ClaimDocument> documents,
            @NotNull ClaimDocument updated)
    {
        Long updatedId = updated.snapshot().id();
        for (int i = 0; i < documents.size(); i++)
        {
            if (updatedId.equals(documents.get(i).snapshot().id()))
            {
                documents.set(i, updated);
                return;
            }
        }
        throw new IllegalStateException("Missing claim document " + updatedId + ".");
    }

    private static @NotNull Set<Long> descendantIds(
            @NotNull Long rootId,
            @NotNull Collection<ClaimDocument> documents)
    {
        Set<Long> result = new LinkedHashSet<>();
        result.add(rootId);
        boolean changed;
        do
        {
            changed = false;
            for (ClaimDocument document : documents)
            {
                Long parentId = document.snapshot().parentId();
                Long id = document.snapshot().id();
                if (parentId != null && result.contains(parentId) && result.add(id))
                {
                    changed = true;
                }
            }
        }
        while (changed);
        return result;
    }

    private @NotNull ClaimTrustSnapshot trustForOrEmpty(@NotNull ClaimSnapshot claim)
    {
        ClaimTrustSnapshot trust = trustFor(claim);
        return trust == null ? ClaimTrustSnapshot.empty(claim.ownerId()) : trust;
    }

    private static @NotNull String requireIdentifier(@NotNull String identifier)
    {
        String normalized = ClaimTrustSnapshot.normalizeIdentifier(identifier);
        if (normalized.isEmpty())
        {
            throw new IllegalArgumentException("Identifier cannot be blank.");
        }
        return normalized;
    }

    /** A scroll preview and its final commit use the same pricing and debt rules. */
    static final class ResizeBudget
    {
        private final int available;
        private final boolean threeDimensional;
        final boolean use2DCost;
        private final long originalCost;

        private ResizeBudget(ClaimSnapshot original, int available, boolean use2DCost)
        {
            this.available = available;
            this.threeDimensional = original.threeDimensional();
            this.use2DCost = use2DCost;
            this.originalCost = ClaimBlockCost.of(original, use2DCost);
        }

        int remaining(ClaimBounds bounds)
        {
            long cost = ClaimBlockCost.of(bounds, this.threeDimensional, this.use2DCost);
            return ClaimBlockCost.remainingAfterResize(this.available, 0, cost);
        }

        int missing(ClaimBounds bounds)
        {
            long cost = ClaimBlockCost.of(bounds, this.threeDimensional, this.use2DCost);
            // A price change can leave an existing claim over budget. Allow reducing that debt.
            if (cost <= this.originalCost) return 0;
            return (int) Math.min(Integer.MAX_VALUE, ClaimBlockCost.missing(cost, this.available));
        }
    }

    private boolean hasReachedClaimCountLimit(@NotNull UUID ownerId)
    {
        int maximumClaims = this.claimBlocks.maximumClaimsPerPlayer();
        if (maximumClaims <= 0)
        {
            return false;
        }

        int ownedTopLevelClaims = 0;
        for (ClaimSnapshot snapshot : this.claimIndex.snapshots())
        {
            if (ownerId.equals(snapshot.ownerId())
                    && snapshot.parentId() == null
                    && !snapshot.subdivision()
                    && ++ownedTopLevelClaims >= maximumClaims)
            {
                return true;
            }
        }
        return false;
    }

    private boolean bypassesClaimCountLimit(
            @NotNull UUID ownerId,
            @Nullable ServerPlayer player)
    {
        if (player == null || !ownerId.equals(player.getUUID()))
        {
            return false;
        }
        boolean operatorDefault = FabricVersionCompat.isGameMaster(player);
        return this.claimBlocks.permissionOrDefault(
                ownerId,
                OVERRIDE_CLAIM_COUNT_PERMISSION,
                operatorDefault
        );
    }

    // ClaimRepository interface methods

    @Override
    public @NotNull Collection<ClaimSnapshot> getClaims()
    {
        return this.claimIndex.snapshots();
    }

    @Override
    public @NotNull Collection<ClaimSnapshot> getClaims(@NotNull UUID owner)
    {
        List<ClaimSnapshot> result = new ArrayList<>();
        for (ClaimSnapshot snapshot : this.claimIndex.snapshots())
        {
            if (owner.equals(snapshot.ownerId()))
            {
                result.add(snapshot);
            }
        }
        return result;
    }

    @Override
    public @NotNull Optional<ClaimSnapshot> getClaim(long id)
    {
        return Optional.ofNullable(this.claimIndex.get(id));
    }

    @Override
    public @NotNull Optional<ClaimSnapshot> findClaimAt(
            @NotNull String worldKey,
            int x, int y, int z,
            boolean ignoreHeight,
            boolean ignoreSubclaims)
    {
        ClaimSnapshot result = this.claimIndex.findAt(worldKey, x, y, z, ignoreHeight, ignoreSubclaims);
        return Optional.ofNullable(result);
    }

    @Override
    public @NotNull Collection<ClaimSnapshot> candidates(@NotNull String worldKey, @NotNull ClaimBounds bounds)
    {
        return this.claimIndex.candidates(worldKey, bounds);
    }

    static final class CreateClaimResult
    {
        private final @Nullable ClaimSnapshot created;
        private final @Nullable ClaimSnapshot overlapping;
        private final boolean claimCountLimitReached;
        private final boolean insufficientClaimBlocks;
        private final int blocksNeeded;
        private final @Nullable Integer remainingBlocks;

        private CreateClaimResult(
                @Nullable ClaimSnapshot created,
                @Nullable ClaimSnapshot overlapping,
                boolean claimCountLimitReached,
                boolean insufficientClaimBlocks,
                int blocksNeeded,
                @Nullable Integer remainingBlocks)
        {
            this.created = created;
            this.overlapping = overlapping;
            this.claimCountLimitReached = claimCountLimitReached;
            this.insufficientClaimBlocks = insufficientClaimBlocks;
            this.blocksNeeded = blocksNeeded;
            this.remainingBlocks = remainingBlocks;
        }

        static @NotNull CreateClaimResult created(@NotNull ClaimSnapshot claim, @Nullable Integer remainingBlocks)
        {
            return new CreateClaimResult(claim, null, false, false, 0, remainingBlocks);
        }

        static @NotNull CreateClaimResult overlap(@NotNull ClaimSnapshot claim)
        {
            return new CreateClaimResult(null, claim, false, false, 0, null);
        }

        static @NotNull CreateClaimResult claimCountLimitReached()
        {
            return new CreateClaimResult(null, null, true, false, 0, null);
        }

        static @NotNull CreateClaimResult insufficientClaimBlocks(int blocksNeeded, int remainingBlocks)
        {
            return new CreateClaimResult(null, null, false, true, blocksNeeded, remainingBlocks);
        }

        boolean created()
        {
            return this.created != null;
        }

        @Nullable ClaimSnapshot createdClaim()
        {
            return this.created;
        }

        @Nullable ClaimSnapshot overlappingClaim()
        {
            return this.overlapping;
        }

        boolean hasReachedClaimCountLimit()
        {
            return this.claimCountLimitReached;
        }

        boolean hasInsufficientClaimBlocks()
        {
            return this.insufficientClaimBlocks;
        }

        int blocksNeeded()
        {
            return this.blocksNeeded;
        }

        @Nullable Integer remainingBlocks()
        {
            return this.remainingBlocks;
        }
    }

    /** Why a subdivision could not go where it was drawn, or a claim could not take its new shape. */
    enum PlacementProblem
    {
        OUTSIDE_PARENT,
        NESTING_DISABLED,
        DEPTH_LIMIT,
        OVERLAPS_SIBLING,
        EXCLUDES_SUBDIVISION
    }

    static final class SubdivisionResult
    {
        private final @Nullable ClaimSnapshot created;
        private final @Nullable PlacementProblem problem;
        private final @Nullable ClaimSnapshot conflicting;

        private SubdivisionResult(
                @Nullable ClaimSnapshot created,
                @Nullable PlacementProblem problem,
                @Nullable ClaimSnapshot conflicting)
        {
            this.created = created;
            this.problem = problem;
            this.conflicting = conflicting;
        }

        static @NotNull SubdivisionResult created(@NotNull ClaimSnapshot subdivision)
        {
            return new SubdivisionResult(subdivision, null, null);
        }

        static @NotNull SubdivisionResult failed(@NotNull PlacementProblem problem, @Nullable ClaimSnapshot conflicting)
        {
            return new SubdivisionResult(null, problem, conflicting);
        }

        @Nullable ClaimSnapshot createdClaim()
        {
            return this.created;
        }

        @Nullable PlacementProblem problem()
        {
            return this.problem;
        }

        /** The parent it left, or the sibling it overlapped. */
        @Nullable ClaimSnapshot conflictingClaim()
        {
            return this.conflicting;
        }
    }

    static final class UpdateClaimResult
    {
        private final @Nullable ClaimSnapshot updated;
        private final @Nullable ClaimSnapshot overlapping;
        private final boolean missing;
        private final boolean insufficientClaimBlocks;
        private final int blocksNeeded;
        private final @Nullable Integer remainingBlocks;
        private final @Nullable PlacementProblem problem;

        private UpdateClaimResult(
                @Nullable ClaimSnapshot updated,
                @Nullable ClaimSnapshot overlapping,
                boolean missing,
                boolean insufficientClaimBlocks,
                int blocksNeeded,
                @Nullable Integer remainingBlocks)
        {
            this(updated, overlapping, missing, insufficientClaimBlocks, blocksNeeded, remainingBlocks, null);
        }

        private UpdateClaimResult(
                @Nullable ClaimSnapshot updated,
                @Nullable ClaimSnapshot overlapping,
                boolean missing,
                boolean insufficientClaimBlocks,
                int blocksNeeded,
                @Nullable Integer remainingBlocks,
                @Nullable PlacementProblem problem)
        {
            this.updated = updated;
            this.overlapping = overlapping;
            this.missing = missing;
            this.insufficientClaimBlocks = insufficientClaimBlocks;
            this.blocksNeeded = blocksNeeded;
            this.remainingBlocks = remainingBlocks;
            this.problem = problem;
        }

        /** @param conflicting the parent left, the sibling overlapped or the subdivision left outside */
        static @NotNull UpdateClaimResult placement(@NotNull PlacementProblem problem, @NotNull ClaimSnapshot conflicting)
        {
            return new UpdateClaimResult(null, conflicting, false, false, 0, null, problem);
        }

        /** @return why a subdivision rule refused the new shape, or null */
        @Nullable PlacementProblem placementProblem()
        {
            return this.problem;
        }

        static @NotNull UpdateClaimResult updated(
                @NotNull ClaimSnapshot claim,
                @Nullable Integer remainingBlocks)
        {
            return new UpdateClaimResult(claim, null, false, false, 0, remainingBlocks);
        }

        static @NotNull UpdateClaimResult overlap(@NotNull ClaimSnapshot claim)
        {
            return new UpdateClaimResult(null, claim, false, false, 0, null);
        }

        static @NotNull UpdateClaimResult missingResult()
        {
            return new UpdateClaimResult(null, null, true, false, 0, null);
        }

        static @NotNull UpdateClaimResult insufficientClaimBlocks(int blocksNeeded, int remainingBlocks)
        {
            return new UpdateClaimResult(
                    null,
                    null,
                    false,
                    true,
                    blocksNeeded,
                    remainingBlocks
            );
        }

        boolean updated()
        {
            return this.updated != null;
        }

        boolean isMissing()
        {
            return this.missing;
        }

        @Nullable ClaimSnapshot updatedClaim()
        {
            return this.updated;
        }

        @Nullable ClaimSnapshot overlappingClaim()
        {
            return this.overlapping;
        }

        boolean hasInsufficientClaimBlocks()
        {
            return this.insufficientClaimBlocks;
        }

        int blocksNeeded()
        {
            return this.blocksNeeded;
        }

        @Nullable Integer remainingBlocks()
        {
            return this.remainingBlocks;
        }
    }
}
