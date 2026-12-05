package me.ryanhamshire.GriefPrevention;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.griefprevention.test.ServerMocks;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.Vector;
import me.ryanhamshire.GriefPrevention.DataStore.PlayerDataTransfer;
import me.ryanhamshire.GriefPrevention.DataStore.PlayerDataUnreadableException;
import me.ryanhamshire.GriefPrevention.events.ClaimTransferEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.plugin.PluginManager;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

/** {@code /aclaim transferplayer}: moving a lost account's claims, trust and claim blocks to a new one. */
@SuppressWarnings("null")
class PlayerDataTransferTest
{
    private static Server server;

    private final UUID oldAccount = UUID.randomUUID();
    private final UUID newAccount = UUID.randomUUID();
    private final UUID neighbor = UUID.randomUUID();
    private final String oldId = oldAccount.toString();
    private final String newId = newAccount.toString();

    private DataStore dataStore;
    private PlayerData oldData;
    private PlayerData newData;
    private Claim ownClaim;
    private Claim ownSubdivision;
    private Claim trustedClaim;
    private Claim trustedSubdivision;
    private Claim unrelatedClaim;

    @BeforeAll
    static void beforeAll()
    {
        server = ServerMocks.newServer();
        Bukkit.setServer(server);
    }

    @AfterAll
    static void afterAll()
    {
        ServerMocks.unsetBukkitServer();
    }

    @BeforeEach
    void setUp()
    {
        ownClaim = claim(oldAccount, 1L);
        ownSubdivision = subdivision(ownClaim, 2L);
        trustedClaim = claim(neighbor, 3L);
        trustedClaim.setPermission(oldId, ClaimPermission.Build);
        trustedClaim.setPermission(oldId, ClaimPermission.Manage);
        trustedClaim.setPermission(newId, ClaimPermission.Access);
        trustedSubdivision = subdivision(trustedClaim, 4L);
        trustedSubdivision.restoreDeniedPermissions(Collections.singletonList(oldId + "#build"));
        unrelatedClaim = claim(neighbor, 5L);

        oldData = account(new Vector<>(Collections.singletonList(ownClaim)), 500, 200);
        newData = account(new Vector<Claim>(), 100, -10);

        dataStore = mock(DataStore.class, CALLS_REAL_METHODS);
        DataStoreClaimTransferTest.giveSnapshotIndex(dataStore);
        dataStore.claims = new ArrayList<>(Arrays.asList(ownClaim, trustedClaim, unrelatedClaim));
        doNothing().when(dataStore).saveClaim(any());
        doNothing().when(dataStore).saveClaims(any());
        doNothing().when(dataStore).savePlayerData(any(), any());
        doReturn(oldData).when(dataStore).getPlayerData(oldAccount);
        doReturn(newData).when(dataStore).getPlayerData(newAccount);
        listenToTransfers(false);
    }

    @Test
    void movesClaimsTrustAndBlocksToTheNewAccount()
    {
        PlayerDataTransfer transfer = dataStore.transferPlayerData(oldAccount, newAccount);

        assertEquals(1, transfer.claims);
        assertEquals(0, transfer.claimsRefused);
        assertEquals(2, transfer.trustedClaims);
        assertEquals(500, transfer.accruedBlocks);
        assertEquals(200, transfer.bonusBlocks);

        assertEquals(newAccount, ownClaim.getOwnerID());
        assertEquals(newAccount, ownSubdivision.getOwnerID(), "subdivisions follow their parent's owner");
        assertTrue(newData.getClaims().contains(ownClaim));
        assertFalse(oldData.getClaims().contains(ownClaim));
        assertEquals(Arrays.asList(newAccount, newAccount), snapshotOwners(1L, 2L),
            "addons reading claim snapshots see the new owner without a restart");

        assertEquals(Collections.singletonList(newId), builders(trustedClaim), "the stronger trust is kept");
        assertEquals(Collections.singletonList(newId), managers(trustedClaim));
        assertFalse(trustedClaim.hasTrustee(oldId));
        assertTrue(trustedSubdivision.isPermissionDenied(newId, ClaimPermission.Build));
        assertFalse(trustedSubdivision.hasTrustee(oldId));

        verify(newData).setAccruedClaimBlocks(600);
        verify(newData).setBonusClaimBlocks(190);
        verify(oldData).setAccruedClaimBlocks(0);
        verify(oldData).setBonusClaimBlocks(0);
        verify(dataStore).savePlayerData(newAccount, newData);
        verify(dataStore).savePlayerData(oldAccount, oldData);
    }

    @Test
    void savesExactlyTheClaimsWhoseTrustChanged()
    {
        dataStore.transferPlayerData(oldAccount, newAccount);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<Claim>> saved = ArgumentCaptor.forClass(Collection.class);
        verify(dataStore).saveClaims(saved.capture());
        assertEquals(Arrays.asList(trustedClaim, trustedSubdivision), new ArrayList<>(saved.getValue()));
    }

    @Test
    void movesTheBlocksBeforeTheClaims()
    {
        // Listing the new account's claims after they arrive would top up its balance for land the
        // old account's blocks then pay for twice, when FixNegativeClaimblockAmounts is on.
        dataStore.transferPlayerData(oldAccount, newAccount);

        InOrder order = inOrder(newData, dataStore);
        order.verify(newData).getClaims();
        order.verify(newData).setAccruedClaimBlocks(600);
        order.verify(dataStore).tryChangeClaimOwner(ownClaim, newAccount);
    }

    @Test
    void aClaimAListenerRefusesStaysWithTheOldAccount()
    {
        listenToTransfers(true);

        PlayerDataTransfer transfer = dataStore.transferPlayerData(oldAccount, newAccount);

        assertEquals(1, transfer.claimsRefused);
        assertEquals(oldAccount, ownClaim.getOwnerID());
        assertEquals(Collections.singletonList(newId), builders(trustedClaim));
    }

    @Test
    void anUnreadableAccountMovesNothing()
    {
        oldData.loadFailedFromStorage = true;

        assertThrows(PlayerDataUnreadableException.class, () -> dataStore.transferPlayerData(oldAccount, newAccount));

        assertEquals(oldAccount, ownClaim.getOwnerID());
        assertTrue(trustedClaim.hasTrustee(oldId));
        verify(newData, never()).setAccruedClaimBlocks(anyInt());
        verify(dataStore, never()).savePlayerData(any(), any());
    }

    @Test
    void aPreviewCountsWithoutChangingAnything()
    {
        PlayerDataTransfer preview = dataStore.previewPlayerDataTransfer(oldAccount, newAccount);

        assertEquals(1, preview.claims);
        assertEquals(2, preview.trustedClaims);
        assertEquals(500, preview.accruedBlocks);
        assertEquals(200, preview.bonusBlocks);
        assertEquals(oldAccount, ownClaim.getOwnerID());
        assertTrue(trustedClaim.hasTrustee(oldId));
        verify(newData, never()).setAccruedClaimBlocks(anyInt());
        verify(dataStore, never()).saveClaims(any());
    }

    @Test
    void replacingATrusteeMergesEveryKindOfTrust()
    {
        Claim claim = claim(neighbor, 6L);
        claim.setPermission(oldId, ClaimPermission.Container);
        claim.setPermission(newId, ClaimPermission.Build);
        claim.setPermission(oldId, ClaimPermission.Neighbor);
        claim.setPermission(oldId, ClaimPermission.PVP);
        claim.setPermission(oldId, ClaimPermission.PVE);
        claim.restoreDeniedPermissions(Arrays.asList(oldId, oldId + "#inventory"));

        assertTrue(claim.replaceTrustee(oldId, newId));

        assertEquals(Collections.singletonList(newId), builders(claim), "an existing stronger trust stays");
        assertEquals(Collections.singletonList(newId), claim.getNeighbors());
        assertTrue(claim.isPvpTrusted(newId));
        assertTrue(claim.isPveTrusted(newId));
        assertTrue(claim.isPermissionDenied(newId));
        assertTrue(claim.isPermissionDenied(newId, ClaimPermission.Container));
        assertFalse(claim.hasTrustee(oldId));
        assertFalse(claim.replaceTrustee(oldId, newId), "nothing left to move");
    }

    private List<UUID> snapshotOwners(long... ids)
    {
        List<UUID> owners = new ArrayList<>();
        for (long id : ids)
        {
            for (com.griefprevention.claims.ClaimSnapshot snapshot : dataStore.getClaimSnapshots())
            {
                if (snapshot.id() != null && snapshot.id() == id) owners.add(snapshot.ownerId());
            }
        }
        return owners;
    }

    private PlayerData account(Vector<Claim> claims, int accrued, int bonus)
    {
        PlayerData data = mock(PlayerData.class);
        when(data.getClaims()).thenReturn(claims);
        when(data.getAccruedClaimBlocks()).thenReturn(accrued);
        when(data.getBonusClaimBlocks()).thenReturn(bonus);
        return data;
    }

    private static Claim claim(UUID owner, long id)
    {
        Claim claim = new Claim(
            new Location(null, 0, 0, 0),
            new Location(null, 9, 64, 9),
            owner,
            Collections.<String>emptyList(),
            Collections.<String>emptyList(),
            Collections.<String>emptyList(),
            Collections.<String>emptyList(),
            id);
        claim.inDataStore = true;
        return claim;
    }

    private static Claim subdivision(Claim parent, long id)
    {
        Claim child = claim(null, id);
        child.parent = parent;
        parent.children.add(child);
        return child;
    }

    private static List<String> builders(Claim claim)
    {
        ArrayList<String> builders = new ArrayList<>();
        claim.getPermissions(builders, new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        return builders;
    }

    private static List<String> managers(Claim claim)
    {
        ArrayList<String> managers = new ArrayList<>();
        claim.getPermissions(new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), managers);
        return managers;
    }

    private static void listenToTransfers(boolean cancel)
    {
        PluginManager pluginManager = mock(PluginManager.class);
        doAnswer(invocation -> {
            invocation.<ClaimTransferEvent>getArgument(0).setCancelled(cancel);
            return null;
        }).when(pluginManager).callEvent(any(ClaimTransferEvent.class));
        when(server.getPluginManager()).thenReturn(pluginManager);
    }
}
