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

import com.griefprevention.visualization.BoundaryVisualization;
import com.griefprevention.visualization.VisualizationType;
import me.ryanhamshire.GriefPrevention.compat.CompatUtil;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

//tells a player about how many claim blocks he has, etc
//implemented as a task so that it can be delayed
//otherwise, it's spammy when players mouse-wheel past the shovel in their hot bars
class EquipShovelProcessingTask implements Runnable
{
    //player data
    private final Player player;

    public EquipShovelProcessingTask(Player player)
    {
        this.player = player;

        // Clear the previous tool session at equip time. A click or mode command can
        // start a new session before the delayed balance and help messages run.
        PlayerData playerData = GriefPrevention.instance.dataStore.getPlayerData(player.getUniqueId());
        playerData.lastShovelLocation = null;
        playerData.claimResizing = null;
        ClaimToolInteractionState.clearMergeSelection(playerData);

        // A mode selected before equipping the shovel remains active until it is put away.
        if (playerData.shovelMode != ShovelMode.Basic
                && playerData.shovelMode != ShovelMode.Basic3D
                && playerData.shovelMode != ShovelMode.Admin
                && playerData.shovelMode != ShovelMode.Admin3D
                && playerData.shovelMode != ShovelMode.Shaped
                && playerData.shovelMode != ShovelMode.ShapedSubdivide
                && playerData.shovelMode != ShovelMode.ShapedSubdivide3D
                && playerData.shovelMode != ShovelMode.Merge)
        {
            playerData.shovelMode = ShovelMode.Basic;
            playerData.shapedModeResetBySwitch = true;
        }
        if (GriefPrevention.instance.config_claims_require3DClaims && playerData.shovelMode == ShovelMode.Basic)
        {
            playerData.shovelMode = ShovelMode.Basic3D;
            playerData.shapedModeResetBySwitch = true;
        }
    }

    @Override
    public void run()
    {
        //if he's not holding the golden shovel anymore, do nothing
        ItemStack itemInHand = CompatUtil.getItemInMainHand(player);
        if (itemInHand == null || itemInHand.getType() != GriefPrevention.instance.config_claims_modificationTool)
            return;

        PlayerData playerData = GriefPrevention.instance.dataStore.getPlayerData(player.getUniqueId());

        if (playerData.shapedModeResetBySwitch)
        {
            playerData.shapedModeResetBySwitch = false;
            if (playerData.shovelMode == ShovelMode.Basic)
                GriefPrevention.sendMessage(player, TextMode.Info, Messages.ShovelBasicClaimMode);
            else if (playerData.shovelMode == ShovelMode.Basic3D && GriefPrevention.instance.config_claims_require3DClaims
                    && playerData.lastShovelLocation == null && GriefPrevention.check3DClaims(player))
                GriefPrevention.sendMessage(player, TextMode.Info, Messages.Basic3DClaimsRequired);
        }

        //tell him how many claim blocks he has available
        int remainingBlocks = playerData.getRemainingClaimBlocks();
        GriefPrevention.sendMessage(player, TextMode.Instr, Messages.RemainingBlocks, String.valueOf(remainingBlocks));

        //link to a video demo of land claiming, based on world type
        if (GriefPrevention.instance.creativeRulesApply(player.getLocation()))
        {
            GriefPrevention.sendMessage(player, TextMode.Instr, Messages.CreativeBasicsVideo2, GriefPrevention.instance.dataStore.getMessage(player, Messages.CreativeVideoURL));
        }
        else if (GriefPrevention.instance.claimsEnabledForWorld(player.getWorld()))
        {
            GriefPrevention.sendMessage(player, TextMode.Instr, Messages.SurvivalBasicsVideo2, GriefPrevention.instance.dataStore.getMessage(player, Messages.SurvivalVideoURL));
        }

        // Never replace an in-progress selection with the claim at the player's feet.
        if (playerData.lastShovelLocation != null || playerData.claimResizing != null
                || playerData.claimSubdividing != null || playerData.claimMerging != null
                || playerData.shovelMode != ShovelMode.Basic) return;

        //if standing in a claim owned by the player, visualize it
        Claim claim = GriefPrevention.instance.dataStore.getClaimAt(player.getLocation(), true, playerData.lastClaim);
        if (claim != null && claim.checkPermission(player, ClaimPermission.Edit, null) == null)
        {
            playerData.lastClaim = claim;
            BoundaryVisualization.visualizeClaim(player, claim, VisualizationType.CLAIM);
        }
    }
}
