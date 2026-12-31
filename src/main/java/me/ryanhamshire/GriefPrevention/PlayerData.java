/*
    GriefPrevention Server Plugin for Minecraft
    Copyright (C) 2011 Ryan Hamshire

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

import com.griefprevention.claims.ClaimSnapshot;
import com.griefprevention.claims.PlayerClaimBlockAccount;
import com.griefprevention.claims.editor.ClaimEditorSession;
import com.griefprevention.geometry.OrthogonalPoint2i;
import com.griefprevention.persistence.PlayerDataDocument;
import com.griefprevention.visualization.BoundaryVisualization;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.Vector;
import java.util.concurrent.ConcurrentHashMap;

//holds all of GriefPrevention's player-tied data
public class PlayerData
{
    //the player's ID
    public UUID playerID;

    //the player's claims
    private Vector<Claim> claims = null;

    //how many claim blocks the player has earned via play time
    private volatile Integer accruedClaimBlocks = null;

    //temporary holding area to avoid opening data files too early
    private int newlyAccruedClaimBlocks = 0;

    //where this player was the last time we checked on him for earning claim blocks
    public Location lastAfkCheckLocation = null;

    //how many claim blocks the player has been gifted by admins, or purchased via economy integration
    private volatile Integer bonusClaimBlocks = null;

    /**
     * Set to {@code true} when the most recent attempt to read this player's
     * persisted data from secondary storage (database or flat file) failed
     * with an exception, as opposed to the player legitimately having no
     * saved record yet.
     *
     * <p>While this flag is set, the in-memory {@link PlayerData} should be
     * treated as untrustworthy: in particular, it must NOT be written back to
     * storage. Writing back a partially-loaded record would silently overwrite
     * the player's real accrued/bonus claim blocks with defaults — the root
     * cause of upstream issues #2589 and #666.</p>
     *
     * <p>Package-private so the data store implementations can flip it.</p>
     */
    volatile boolean loadFailedFromStorage = false;

    // A queued flat-file quit save may outlive the cache entry that requested it.
    boolean evicted;

    //what "mode" the shovel is in determines what it will do when it's used
    public ShovelMode shovelMode = ShovelMode.Basic;

    //radius for RestoreNatureFill mode
    public int fillRadius = 2;

    //last place the player used the shovel, useful in creating and resizing claims,
    //because the player must use the shovel twice in those instances
    public Location lastShovelLocation = null;

    //the claim this player is currently resizing
    public Claim claimResizing = null;

    //whether claimResizing should be preferred by commands while waiting for the second shovel click
    public boolean claimSelectionActive = false;

    //the claim this player is currently subdividing
    public Claim claimSubdividing = null;

    // Only the first corner sets the Y plane. Subsequent outline clicks supply X/Z only.
    transient @Nullable Integer shapedSubdivisionAnchorY;

    //the claim this player is currently merging (first claim in merge operation)
    public Claim claimMerging = null;

    //the edge index selected for merging (for shaped claims, the specific nib)
    public Integer mergeEdgeIndex = null;

    //the second claim's edge index for shaped claim merge (player-selected nib)
    public Integer mergeSecondEdgeIndex = null;

    //player position when first claim merge edge was selected (for nib depth)
    public @Nullable OrthogonalPoint2i mergeFirstDepthPoint = null;

    //player position when second claim merge edge was selected (for nib depth)
    public @Nullable OrthogonalPoint2i mergeSecondDepthPoint = null;

    //transient in-memory shaped-mode session state for the recode branch
    private transient @Nullable ClaimEditorSession claimEditorSession = null;

    /**
     * True while a boundary segment was selected via shift+right-click in basic mode (preview only; cleared when viz
     * clears or session is reset).
     */
    private transient boolean ephemeralBasicShapedSegmentPreview = false;

    // Track claims that have had boundary markers added during shaped editing for merge operations
    private transient Set<Long> crossClaimBoundaryMarkers = new HashSet<>();

    // set to true when shaped mode is reset by switching away from the shovel;
    // cleared when the player re-holds the shovel and the "returned to basic" message is sent
    public boolean shapedModeResetBySwitch = false;

    //whether or not the player has a pending /trapped rescue
    public boolean pendingTrapped = false;

    //whether this player was recently warned about building outside land claims
    boolean warnedAboutBuildingOutsideClaims = false;

    //whether the player was kicked (set and used during logout)
    boolean wasKicked = false;

    //visualization
    private transient @Nullable BoundaryVisualization visibleBoundaries = null;

    //anti-camping pvp protection
    public boolean pvpImmune = false;
    public long lastSpawn = 0;

    // active siege and the end of the most recent siege (not persisted)
    public SiegeData siegeData = null;
    public long lastSiegeEndTimeStamp = 0;

//ignore claims mode
public boolean ignoreClaims = false;

//session-only automatic ignore claims mode, granted on join when GriefPrevention.AutoIgnoreClaims
//is on and the player holds griefprevention.autoignoreclaims. Like ignoreClaims, never persisted.
public boolean autoIgnoreClaims = false;

/**
 * Whether this player is currently bypassing claim protections, either by having run /ignoreclaims
 * or by being granted automatic ignoring for the session on join.
 */
public boolean isIgnoringClaims()
{
    return this.ignoreClaims || this.autoIgnoreClaims;
}

    //the last claim this player was in or interacted with, that we know of.
    //only a lookup hint for DataStore.getClaimAt; it is not kept in sync with the player's location
    public Claim lastClaim = null;

    //rate limiting for unprotected chest warning
    public long lastUnprotectedChestWarningTime = 0;
    public Location lastUnprotectedChestWarningLocation = null;

    //pvp
    public long lastPvpTimestamp = 0;
    long nextCombatBorderFeedback;
    public String lastPvpPlayer = "";

    //safety confirmation for deleting multi-subdivision claims
    public boolean warnedAboutMajorDeletion = false;

    //pending PvP toggle action
    public Boolean pendingPvpToggle = null;
    public Long pendingPvpClaimId = null;

    public InetAddress ipAddress;

    //for addons to set per-player claim limits. Any negative value will use config's value
    private int AccruedClaimBlocksLimit = -1;

    //whether or not this player has received a message about unlocking death drops since his last death
    boolean receivedDropUnlockAdvertisement = false;

    //whether or not this player's dropped items (on death) are unlocked for other players to pick up
    boolean dropsAreUnlocked = false;

    //whether or not this player has glow enabled for claim visualizations
    public volatile boolean glowEnabled = true;

    /** A returning player can inspect a claim before anything has queried their block balance. */
    public synchronized boolean isGlowEnabled()
    {
        if (!isStorageLoaded()) loadDataFromSecondaryStorage();
        return this.glowEnabled;
    }

    //message to send to player after he respawns
    String messageOnRespawn = null;

    //player which a pet will be given to when it's right-clicked
    OfflinePlayer petGiveawayRecipient = null;

    //timestamp for last "you're building outside your land claims" message
    Long buildWarningTimestamp = null;

    //timestamp for last warning when placing TNT on explosion protected claim
    Long explosivesWarningTimestamp = null;

    //timestamp for last warning when placing TNT above sea level (rate-limited to avoid chat spam)
    //see upstream GriefPrevention/GriefPrevention#2586
    Long tntAboveSeaLevelWarningTimestamp = null;

    //player's client locale (e.g. "en_us", "es_es", "pt_br") for per-player messages
    public String locale = null;

    //spot where a player can't talk, used to mute new players until they've moved a little
    //this is an anti-bot strategy.
    Location noChatLocation = null;

    //ignore list
    //true means invisible (admin-forced ignore), false means player-created ignore
    public ConcurrentHashMap<UUID, Boolean> ignoredPlayers = new ConcurrentHashMap<>();
    public boolean ignoreListChanged = false;

    //profanity warning, once per play session
    boolean profanityWarned = false;

    //whether or not this player is "in" pvp combat
    public boolean inPvpCombat()
    {
        if (this.lastPvpTimestamp == 0) return false;

        long now = Calendar.getInstance().getTimeInMillis();

        long elapsed = now - this.lastPvpTimestamp;

        if (elapsed > GriefPrevention.instance.config_pvp_combatTimeoutSeconds * 1000) //X seconds
        {
            this.lastPvpTimestamp = 0;
            return false;
        }

        return true;
    }

    public @NotNull ClaimEditorSession getClaimEditorSession()
    {
        if (this.claimEditorSession == null)
        {
            this.claimEditorSession = ClaimEditorSession.idle(this.playerID);
        }

        return this.claimEditorSession;
    }

    public void setClaimEditorSession(@Nullable ClaimEditorSession claimEditorSession)
    {
        this.claimEditorSession = claimEditorSession;
        if (claimEditorSession == null) {
            this.shapedSubdivisionAnchorY = null;
            this.ephemeralBasicShapedSegmentPreview = false;
            this.clearCrossClaimBoundaryMarkers();
        }
    }

    public void setEphemeralBasicShapedSegmentPreview(boolean ephemeralBasicShapedSegmentPreview)
    {
        this.ephemeralBasicShapedSegmentPreview = ephemeralBasicShapedSegmentPreview;
    }

    public boolean isEphemeralBasicShapedSegmentPreview()
    {
        return this.ephemeralBasicShapedSegmentPreview;
    }

    public void addCrossClaimBoundaryMarker(Long claimId)
    {
        if (this.crossClaimBoundaryMarkers == null) {
            this.crossClaimBoundaryMarkers = new HashSet<>();
        }
        this.crossClaimBoundaryMarkers.add(claimId);
    }

    public boolean hasCrossClaimBoundaryMarker(Long claimId)
    {
        return this.crossClaimBoundaryMarkers != null && this.crossClaimBoundaryMarkers.contains(claimId);
    }

    public void clearCrossClaimBoundaryMarkers()
    {
        if (this.crossClaimBoundaryMarkers != null) {
            this.crossClaimBoundaryMarkers.clear();
        }
    }

    public @NotNull Set<Long> getCrossClaimBoundaryMarkers()
    {
        return this.crossClaimBoundaryMarkers != null
                ? Collections.unmodifiableSet(this.crossClaimBoundaryMarkers)
                : Collections.emptySet();
    }

    //the number of claim blocks a player has available for claiming land
    public int getRemainingClaimBlocks()
    {
        // Load/capture entitlements before getClaims(), preserving the established Bukkit order.
        // getClaims() may apply the optional negative-balance repair for future calculations.
        int accruedBlocks = this.getAccruedClaimBlocks();
        int bonusBlocks = this.getBonusClaimBlocks();
        int groupBonusBlocks = GriefPrevention.instance.dataStore.getGroupBonusBlocks(this.playerID);

        List<ClaimSnapshot> ownedClaims = new ArrayList<>();
        for (Claim claim : this.getClaims())
        {
            ownedClaims.add(claim.getSnapshot());
        }

        return new PlayerClaimBlockAccount(
                this.playerID,
                accruedBlocks,
                bonusBlocks,
                groupBonusBlocks
        ).balance(ownedClaims, GriefPrevention.instance.config_claims_use2DClaimBlockCostFor3DClaims).remaining();
    }

    //don't load data from secondary storage until it's needed
    public synchronized int getAccruedClaimBlocks()
    {
        if (this.accruedClaimBlocks == null) this.loadDataFromSecondaryStorage();

        //update claim blocks with any he has accrued during his current play session
        if (this.newlyAccruedClaimBlocks > 0)
        {
            int accruedLimit = this.getAccruedClaimBlocksLimit();

            //if over the limit before adding blocks, leave it as-is, because the limit may have changed AFTER he accrued the blocks
            if (this.accruedClaimBlocks < accruedLimit)
            {
                //move any in the holding area
                int newTotal = this.accruedClaimBlocks + this.newlyAccruedClaimBlocks;

                //respect limits
                synchronized (BonusTransfers.BALANCES)
                {
                    this.accruedClaimBlocks = Math.min(newTotal, accruedLimit);
                }
            }

            this.newlyAccruedClaimBlocks = 0;
            return this.accruedClaimBlocks;
        }

        return accruedClaimBlocks;
    }

    public synchronized void setAccruedClaimBlocks(Integer accruedClaimBlocks)
    {
        synchronized (BonusTransfers.BALANCES)
        {
            this.accruedClaimBlocks = accruedClaimBlocks;
            this.newlyAccruedClaimBlocks = 0;
        }
    }

    public synchronized int getBonusClaimBlocks()
    {
        if (this.bonusClaimBlocks == null) this.loadDataFromSecondaryStorage();
        synchronized (BonusTransfers.BALANCES) { return bonusClaimBlocks; }
    }

    public synchronized void setBonusClaimBlocks(Integer bonusClaimBlocks)
    {
        synchronized (BonusTransfers.BALANCES) { this.bonusClaimBlocks = bonusClaimBlocks; }
    }

    /** Apply an adjustment without losing a concurrent payment from another region. */
    public synchronized boolean tryAdjustBonusClaimBlocks(int delta, int maximum)
    {
        getBonusClaimBlocks();
        synchronized (BonusTransfers.BALANCES)
        {
            long next = (long) bonusClaimBlocks + delta;
            if (next > maximum || next < Integer.MIN_VALUE) return false;
            bonusClaimBlocks = (int) next;
            return true;
        }
    }

    /** Deduct a validated sale, using bonus blocks before accrued blocks. */
    public synchronized void spendClaimBlocks(int amount)
    {
        if (amount <= 0) throw new IllegalArgumentException("Amount must be positive");
        getAccruedClaimBlocks();
        getBonusClaimBlocks();
        synchronized (BonusTransfers.BALANCES)
        {
            int bonus = Math.min(amount, bonusClaimBlocks);
            accruedClaimBlocks -= amount - bonus;
            bonusClaimBlocks -= bonus;
        }
    }

    // These two operations are called with BALANCES held. Never lazy-load or
    // enter a player's monitor here: a save worker may hold it while loading.
    PlayerDataDocument loadedDocument()
    {
        if (loadFailedFromStorage || accruedClaimBlocks == null || bonusClaimBlocks == null) return null;
        return new PlayerDataDocument(accruedClaimBlocks, bonusClaimBlocks, glowEnabled);
    }

    void installBonus(int value)
    {
        bonusClaimBlocks = value;
    }

    synchronized boolean hasAccountChanges()
    {
        return accruedClaimBlocks != null || bonusClaimBlocks != null || newlyAccruedClaimBlocks > 0;
    }

    synchronized boolean isStorageLoaded()
    {
        return this.accruedClaimBlocks != null && this.bonusClaimBlocks != null;
    }

    private synchronized void loadDataFromSecondaryStorage()
    {
        //reach out to secondary storage to get any data there
        PlayerData storageData = GriefPrevention.instance.dataStore.getPlayerDataFromStorage(this.playerID);

        // If the storage layer reported a hard read failure (SQL exception,
        // unreadable file, etc.) we MUST NOT fall back to "default new player"
        // values and then later persist them — that's exactly how upstream
        // issues #2589 / #666 cause permanent claim-block resets when a
        // transient connection error occurs. Mark this PlayerData as
        // untrustworthy so the save path is blocked. Populate the in-memory
        // fields with conservative defaults so the player can still play this
        // session, but no save will run that could destroy their real record.
        if (storageData != null && storageData.loadFailedFromStorage)
        {
            this.loadFailedFromStorage = true;
            if (this.accruedClaimBlocks == null)
            {
                this.accruedClaimBlocks = GriefPrevention.instance.config_claims_initialBlocks;
            }
            if (this.bonusClaimBlocks == null)
            {
                this.bonusClaimBlocks = 0;
            }
            GriefPrevention.AddLogEntry(
                    "PlayerData for " + this.playerID
                            + " was loaded with conservative defaults because storage read failed. Saves are blocked until a successful re-load to protect the on-disk record.",
                    CustomLogEntryTypes.Exception, false);
            return;
        }

        if (this.accruedClaimBlocks == null)
        {
            if (storageData != null && storageData.accruedClaimBlocks != null)
            {
                this.accruedClaimBlocks = storageData.accruedClaimBlocks;

                //ensure at least minimum accrued are accrued (in case of settings changes to increase initial amount)
                if (GriefPrevention.instance.config_advanced_fixNegativeClaimblockAmounts && (this.accruedClaimBlocks < GriefPrevention.instance.config_claims_initialBlocks))
                {
                    this.accruedClaimBlocks = GriefPrevention.instance.config_claims_initialBlocks;
                }

            }
            else
            {
                this.accruedClaimBlocks = GriefPrevention.instance.config_claims_initialBlocks;
            }
        }

        if (this.bonusClaimBlocks == null)
        {
            if (storageData != null && storageData.bonusClaimBlocks != null)
            {
                this.bonusClaimBlocks = storageData.bonusClaimBlocks;
            }
            else
            {
                this.bonusClaimBlocks = 0;
            }
        }

        if (storageData != null)
        {
            this.glowEnabled = storageData.glowEnabled;
        }
    }

    public Vector<Claim> getClaims()
    {
        if (this.claims == null)
        {
            this.claims = new Vector<>();

            //find all the claims belonging to this player and note them for future reference
            DataStore dataStore = GriefPrevention.instance.dataStore;
            int totalClaimsArea = 0;
            for (int i = 0; i < dataStore.claims.size(); i++)
            {
                Claim claim = dataStore.claims.get(i);
                if (!claim.inDataStore)
                {
                    Claim remove = dataStore.claims.remove(i--);
                    dataStore.claimIDMap.remove(remove.getID());
                    for (Claim child : remove.children)
                    {
                        dataStore.claimIDMap.remove(child.getID());
                    }
                    continue;
                }
                if (playerID.equals(claim.ownerID))
                {
                    this.claims.add(claim);
                    dataStore.claimIDMap.put(claim.getID(), claim);
                    for (Claim child : claim.children)
                    {
                        dataStore.claimIDMap.put(child.getID(), child);
                    }
                    // Repair historical footprint deficits only. Enabling volume pricing
                    // must never grant permanent accrued or bonus blocks for the extra layers.
                    totalClaimsArea += claim.getArea();
                }
            }

            //ensure player has claim blocks for his claims, and at least the minimum accrued
            if (!isStorageLoaded()) this.loadDataFromSecondaryStorage();

            //if total claimed area is more than total blocks available
            int totalBlocks = this.accruedClaimBlocks + this.getBonusClaimBlocks() + GriefPrevention.instance.dataStore.getGroupBonusBlocks(this.playerID);
            if (GriefPrevention.instance.config_advanced_fixNegativeClaimblockAmounts && totalBlocks < totalClaimsArea)
            {
                OfflinePlayer player = GriefPrevention.instance.getServer().getOfflinePlayer(this.playerID);
                GriefPrevention.AddLogEntry(player.getName() + " has more claimed land than blocks available.  Adding blocks to fix.", CustomLogEntryTypes.Debug, true);
                GriefPrevention.AddLogEntry(player.getName() + " Accrued blocks: " + this.getAccruedClaimBlocks() + " Bonus blocks: " + this.getBonusClaimBlocks(), CustomLogEntryTypes.Debug, true);
                GriefPrevention.AddLogEntry("Total blocks: " + totalBlocks + " Total claimed area: " + totalClaimsArea, CustomLogEntryTypes.Debug, true);
                for (Claim claim : this.claims)
                {
                    if (!claim.inDataStore) continue;
                    GriefPrevention.AddLogEntry(
                            GriefPrevention.getfriendlyLocationString(claim.getLesserBoundaryCorner()) + " // "
                                    + GriefPrevention.getfriendlyLocationString(claim.getGreaterBoundaryCorner()) + " = "
                                    + claim.getArea()
                            , CustomLogEntryTypes.Debug, true);
                }

                //try to fix it by adding to accrued blocks
                this.setAccruedClaimBlocks(Math.min(this.getAccruedClaimBlocksLimit(), totalClaimsArea));
                GriefPrevention.AddLogEntry("New accrued blocks: " + this.accruedClaimBlocks, CustomLogEntryTypes.Debug, true);

                //Recalculate total blocks (accrued + bonus + permission group bonus)
                totalBlocks = this.accruedClaimBlocks + this.getBonusClaimBlocks() + GriefPrevention.instance.dataStore.getGroupBonusBlocks(this.playerID);
                GriefPrevention.AddLogEntry("New total blocks: " + totalBlocks, CustomLogEntryTypes.Debug, true);

                //if that didn't fix it, then make up the difference with bonus blocks
                if (totalBlocks < totalClaimsArea)
                {
                    int bonusBlocksToAdd = totalClaimsArea - totalBlocks;
                    this.tryAdjustBonusClaimBlocks(bonusBlocksToAdd, Integer.MAX_VALUE);
                    GriefPrevention.AddLogEntry("Accrued blocks weren't enough. Adding " + bonusBlocksToAdd + " bonus blocks.", CustomLogEntryTypes.Debug, true);
                }
                GriefPrevention.AddLogEntry(player.getName() + " Accrued blocks: " + this.getAccruedClaimBlocks() + " Bonus blocks: " + this.getBonusClaimBlocks() + " Group Bonus Blocks: " + GriefPrevention.instance.dataStore.getGroupBonusBlocks(this.playerID), CustomLogEntryTypes.Debug, true);
                //Recalculate total blocks (accrued + bonus + permission group bonus)
                totalBlocks = this.accruedClaimBlocks + this.getBonusClaimBlocks() + GriefPrevention.instance.dataStore.getGroupBonusBlocks(this.playerID);
                GriefPrevention.AddLogEntry("Total blocks: " + totalBlocks + " Total claimed area: " + totalClaimsArea, CustomLogEntryTypes.Debug, true);
                GriefPrevention.AddLogEntry("Remaining claim blocks to use: " + this.getRemainingClaimBlocks() + " (should be 0)", CustomLogEntryTypes.Debug, true);
            }
        }

        for (int i = 0; i < this.claims.size(); i++)
        {
            if (!claims.get(i).inDataStore)
            {
                claims.remove(i--);
            }
        }

        return claims;
    }

    //Limit can be changed by addons
    public int getAccruedClaimBlocksLimit()
    {
        if (this.AccruedClaimBlocksLimit < 0)
            return GriefPrevention.instance.config_claims_maxAccruedBlocks_default;
        return this.AccruedClaimBlocksLimit;
    }

    public void setAccruedClaimBlocksLimit(int limit)
    {
        this.AccruedClaimBlocksLimit = limit;
    }

    public synchronized void accrueBlocks(int howMany)
    {
        this.newlyAccruedClaimBlocks += howMany;
    }

    public @Nullable BoundaryVisualization getVisibleBoundaries()
    {
        return visibleBoundaries;
    }

    public void setVisibleBoundaries(@Nullable BoundaryVisualization visibleBoundaries)
    {
        if (this.visibleBoundaries != null) {
            this.visibleBoundaries.revert(Bukkit.getPlayer(playerID));
        }

        this.visibleBoundaries = visibleBoundaries;

        if (visibleBoundaries == null && this.ephemeralBasicShapedSegmentPreview) {
            this.setClaimEditorSession(null);
        }
    }

}
