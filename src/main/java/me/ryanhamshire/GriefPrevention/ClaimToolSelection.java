package me.ryanhamshire.GriefPrevention;

import com.griefprevention.visualization.BoundaryVisualization;
import com.griefprevention.visualization.VisualizationType;
import me.ryanhamshire.GriefPrevention.events.StartClaimCreationEvent;
import me.ryanhamshire.GriefPrevention.events.StartClaimResizeEvent;
import me.ryanhamshire.GriefPrevention.events.StartSubdivideClaimCreationEvent;
import me.ryanhamshire.GriefPrevention.util.BoundingBox;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

/** Both interaction paths must give addons a chance to cancel before a corner or markers are set. */
final class ClaimToolSelection {
    private ClaimToolSelection() {}

    // The server may disable the mode or revoke permission between the two clicks.
    static boolean checkMode(Player player, PlayerData data) {
        if (GriefPrevention.instance.config_claims_require3DClaims) {
            // Also cover a shovel already in hand at login or when /gpreload changes the policy.
            if (data.shovelMode == ShovelMode.Shaped) {
                data.shovelMode = ShovelMode.Basic3D;
                data.setClaimEditorSession(null);
                data.lastShovelLocation = null;
                data.claimResizing = null;
                GriefPrevention.sendMessage(player, TextMode.Err, Messages.BasicClaimsDisabled);
                return false;
            }
            if (data.shovelMode == ShovelMode.Basic) {
                data.shovelMode = ShovelMode.Basic3D;
                if (data.claimResizing == null) data.lastShovelLocation = null;
            }
        }
        if (data.shovelMode != ShovelMode.Basic3D || GriefPrevention.check3DClaims(player)) return true;
        data.shovelMode = ShovelMode.Basic;
        data.lastShovelLocation = null;
        data.claimResizing = null;
        data.claimSelectionActive = false;
        data.setVisibleBoundaries(null);
        return false;
    }

    static void startClaim(Player player, PlayerData data, Block block) {
        StartClaimCreationEvent event = new StartClaimCreationEvent(player, block);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) return;

        data.lastShovelLocation = block.getLocation();
        boolean volume = data.shovelMode == ShovelMode.Basic3D || data.shovelMode == ShovelMode.Admin3D;
        GriefPrevention.sendMessage(player, TextMode.Instr, volume ? Messages.ClaimStart3D : Messages.ClaimStart);
        showCorner(player, block, volume);
    }

    static void startSubdivision(Player player, PlayerData data, Block block, Claim parent, boolean show2DMarker) {
        StartSubdivideClaimCreationEvent event = new StartSubdivideClaimCreationEvent(player, block, parent);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) return;

        GriefPrevention.sendMessage(player, TextMode.Instr, Messages.SubdivisionStart);
        data.lastShovelLocation = block.getLocation();
        boolean volume = data.shovelMode == ShovelMode.Subdivide3D;
        // The legacy fallback only draws an initial marker for 3D subdivisions.
        if (volume || show2DMarker) showCorner(player, block, volume);
        data.claimSubdividing = parent;
    }

    private static void showCorner(Player player, Block block, boolean volume) {
        if (volume) {
            BoundaryVisualization.visualizeArea(player, new BoundingBox(block),
                    VisualizationType.INITIALIZE_ZONE_3D, block.getY());
        } else {
            BoundaryVisualization.visualizeArea(player, new BoundingBox(block), VisualizationType.INITIALIZE_ZONE);
        }
    }

    // The caller resolves shared corners first, including the fallback's single-column exception.
    static void startResize(GriefPrevention instance, Player player, PlayerData playerData,
                            Claim selection, Block clickedBlock) {
        StartClaimResizeEvent event = new StartClaimResizeEvent(player, selection, clickedBlock);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            return;
        }

        playerData.claimResizing = selection;
        playerData.claimSelectionActive = instance.config_claims_useClaimSelectSessions;
        playerData.lastShovelLocation = clickedBlock.getLocation();
        GriefPrevention.sendMessage(player, TextMode.Instr, claimResizeStartMessage(instance, selection));

        BoundaryVisualization.visualizeClaim(player, selection, VisualizationType.forClaim(selection), clickedBlock);
    }

    private static Messages claimResizeStartMessage(GriefPrevention instance, Claim selection)
    {
        if (!instance.config_claims_useClaimSelectSessions || !instance.config_claims_useClaimSelectedMessages) {
            return Messages.ResizeStart;
        }

        if (selection.parent != null) {
            return Messages.SubdivisionSelected;
        }

        boolean hasNoChildren = selection.children == null || selection.children.isEmpty();
        return hasNoChildren ? Messages.ClaimSelected : Messages.ClaimSelectedTopLevel;
    }

    static boolean isCornerMatch(Claim claim, Block block) {
        if (claim == null || block == null) {
            return false;
        }

        int blockX = block.getX();
        int blockZ = block.getZ();

        if (claim.getCornerIndexAt(blockX, blockZ) < 0) {
            return false;
        }

        if (!claim.is3D()) {
            return true;
        }

        int blockY = block.getY();
        Location lesser = claim.getLesserBoundaryCorner();
        Location greater = claim.getGreaterBoundaryCorner();
        int minY = Math.min(lesser.getBlockY(), greater.getBlockY());
        int maxY = Math.max(lesser.getBlockY(), greater.getBlockY());
        return blockY == minY || blockY == maxY;
    }
}
