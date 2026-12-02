package me.ryanhamshire.GriefPrevention;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.griefprevention.test.ServerMocks;
import java.util.Collections;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * {@code griefprevention.deleteclaims} lets staff resize or abandon another player's claim only while
 * they are ignoring claims, as every other claim bypass works. Without /ignoreclaims, staff are
 * treated like anyone else on someone else's claim; /deleteclaim remains the deliberate way to remove
 * one.
 */
@SuppressWarnings("null")
class DeleteClaimsEditBypassTest
{
    private static final UUID OWNER_ID = UUID.fromString("5a0e7c3b-2d84-4f19-a6c1-8e3b9d2f0a47");
    private static final UUID STAFF_ID = UUID.fromString("c93f1a28-6e5b-4d07-b24a-0f7d1c8e3b95");

    private static DataStore dataStore;

    @BeforeAll
    static void beforeAll()
    {
        Server server = ServerMocks.newServer();
        doReturn(mock(PluginManager.class)).when(server).getPluginManager();
        Bukkit.setServer(server);

        GriefPrevention plugin = mock(GriefPrevention.class);
        dataStore = mock(DataStore.class);
        plugin.dataStore = dataStore;
        GriefPrevention.instance = plugin;
        when(dataStore.getPlayerData(OWNER_ID)).thenReturn(new PlayerData());
    }

    @AfterAll
    static void afterAll()
    {
        GriefPrevention.instance = null;
        ServerMocks.unsetBukkitServer();
    }

    @Test
    void deleteClaimsAloneDoesNotLetStaffEditAnotherPlayersClaim()
    {
        Player staff = staff(true, true, new PlayerData());

        assertNotNull(playerClaim().checkPermission(staff, ClaimPermission.Edit, null));
    }

    @Test
    void staffIgnoringClaimsWithDeleteClaimsMayEditAnotherPlayersClaim()
    {
        PlayerData staffData = new PlayerData();
        staffData.ignoreClaims = true;
        Player staff = staff(true, true, staffData);

        assertNull(playerClaim().checkPermission(staff, ClaimPermission.Edit, null));
    }

    @Test
    void anAutomaticIgnoreClaimsSessionCountsAsIgnoringClaims()
    {
        PlayerData staffData = new PlayerData();
        staffData.autoIgnoreClaims = true;
        Player staff = staff(true, true, staffData);

        assertNull(playerClaim().checkPermission(staff, ClaimPermission.Edit, null));
    }

    @Test
    void ignoringClaimsWithoutDeleteClaimsBypassesEverythingButEditing()
    {
        PlayerData staffData = new PlayerData();
        staffData.ignoreClaims = true;
        Player staff = staff(false, true, staffData);
        Claim claim = playerClaim();

        assertNotNull(claim.checkPermission(staff, ClaimPermission.Edit, null));
        assertNull(claim.checkPermission(staff, ClaimPermission.Build, null));
        assertNull(claim.checkPermission(staff, ClaimPermission.Manage, null));
    }

    @Test
    void ownersStillEditTheirOwnClaims()
    {
        Player owner = mock(Player.class);
        when(owner.getUniqueId()).thenReturn(OWNER_ID);
        doReturn(owner).when(Bukkit.getServer()).getPlayer(OWNER_ID);

        assertNull(playerClaim().checkPermission(owner, ClaimPermission.Edit, null));
    }

    @Test
    void adminClaimsAreStillEditedWithAdminClaimsAlone()
    {
        Player staff = staff(false, false, new PlayerData());
        when(staff.hasPermission("griefprevention.adminclaims")).thenReturn(true);

        assertNull(claim(null).checkPermission(staff, ClaimPermission.Edit, null));
    }

    private static Player staff(boolean deleteClaims, boolean ignoreClaims, PlayerData playerData)
    {
        Player staff = mock(Player.class);
        when(staff.getUniqueId()).thenReturn(STAFF_ID);
        when(staff.hasPermission("griefprevention.deleteclaims")).thenReturn(deleteClaims);
        when(staff.hasPermission("griefprevention.ignoreclaims")).thenReturn(ignoreClaims);
        when(dataStore.getPlayerData(STAFF_ID)).thenReturn(playerData);
        doReturn(staff).when(Bukkit.getServer()).getPlayer(STAFF_ID);
        return staff;
    }

    private static Claim playerClaim()
    {
        return claim(OWNER_ID);
    }

    private static Claim claim(UUID ownerId)
    {
        return new Claim(
                new Location(null, 0, 64, 0),
                new Location(null, 9, 64, 9),
                ownerId,
                Collections.<String>emptyList(),
                Collections.<String>emptyList(),
                Collections.<String>emptyList(),
                Collections.<String>emptyList(),
                1L);
    }
}
