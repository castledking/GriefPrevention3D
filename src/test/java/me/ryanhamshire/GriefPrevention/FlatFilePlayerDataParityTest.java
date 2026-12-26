package me.ryanhamshire.GriefPrevention;

import com.griefprevention.persistence.PlayerDataFormatException;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FlatFilePlayerDataParityTest
{
    private static final UUID PLAYER = UUID.fromString("11111111-2222-3333-4444-555555555555");

    @Test
    void paperReadsAndWritesTheSharedUpstreamPlayerDataShape() throws Exception
    {
        PlayerData playerData = FlatFileDataStore.decodePlayerData(PLAYER, "\n1200\n300\n\n");

        assertEquals(PLAYER, playerData.playerID);
        assertEquals(1200, playerData.getAccruedClaimBlocks());
        assertEquals(300, playerData.getBonusClaimBlocks());
        assertEquals(true, playerData.glowEnabled);
        assertEquals("\n1200\n300\ntrue\n", FlatFileDataStore.encodePlayerData(playerData));
    }

    @Test
    void inspectingBeforeBalanceLoadsSavedGlowAndDoesNotUndoTheNextToggle() throws Exception
    {
        GriefPrevention previous = GriefPrevention.instance;
        try
        {
            GriefPrevention plugin = mock(GriefPrevention.class);
            GriefPrevention.instance = plugin;
            plugin.dataStore = mock(DataStore.class);
            when(plugin.dataStore.getPlayerDataFromStorage(PLAYER))
                    .thenReturn(FlatFileDataStore.decodePlayerData(PLAYER, "\n1200\n300\nfalse\n"));
            PlayerData cached = new PlayerData();
            cached.playerID = PLAYER;
            assertFalse(cached.isGlowEnabled());
            cached.glowEnabled = true;
            assertTrue(cached.isGlowEnabled());
            assertEquals(1200, cached.getAccruedClaimBlocks());
            verify(plugin.dataStore, times(1)).getPlayerDataFromStorage(PLAYER);
        }
        finally
        {
            GriefPrevention.instance = previous;
        }
    }

    @Test
    void paperRejectsTheSameMalformedRecordAsFabric()
    {
        assertThrows(
                PlayerDataFormatException.class,
                () -> FlatFileDataStore.decodePlayerData(PLAYER, "\nnot-a-number\n300\n")
        );
    }
}
