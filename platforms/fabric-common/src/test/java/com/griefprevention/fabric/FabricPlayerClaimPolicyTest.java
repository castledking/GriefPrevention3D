package com.griefprevention.fabric;

import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.claims.ClaimSnapshot;
import com.griefprevention.claims.ClaimToolConfigCodec;
import com.griefprevention.claims.ClaimToolSettings;
import com.griefprevention.fabric.FabricClaimModes.Mode;
import com.griefprevention.messages.MessageKey;
import org.apache.logging.log4j.LogManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static com.griefprevention.fabric.FabricClaimResizer.creationDenial;
import static com.griefprevention.fabric.FabricClaimResizer.resizeDenial;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FabricPlayerClaimPolicyTest
{
    private static final UUID OWNER = UUID.randomUUID();
    private static final String CONFIG = """
            GriefPrevention:
              Claims:
                AllowBasicClaims: false
                Allow3DClaims: false
                Maximum3DClaimHeight: 64
            """;

    @Test
    void configReloadChangesDefaultAndDemotedShovelsWithoutOverridingOtherModes(@TempDir Path folder) throws Exception
    {
        var logger = LogManager.getLogger("test");
        FabricDataFolder.ensureDefaults(folder, logger);
        FabricSettings settings = new FabricSettings(folder, logger);
        FabricClaimModes modes = new FabricClaimModes();
        assertEquals(Mode.BASIC, FabricClaimModes.effectiveMode(modes.mode(OWNER), false, settings.tools()));
        assertNull(creationDenial(false, 384, settings.tools()));
        assertNull(creationDenial(true, 384, settings.tools()));

        Files.writeString(folder.resolve("config.yml"), CONFIG);
        FabricDataFolder.ensureDefaults(folder, logger);
        settings.reload();
        ClaimToolSettings tools = settings.tools();
        assertFalse(tools.allowBasicClaims());
        assertTrue(tools.allow3DClaims());
        assertEquals(64, tools.maximum3DClaimHeight());
        assertEquals(Mode.BASIC_3D, FabricClaimModes.effectiveMode(modes.mode(OWNER), false, tools));
        assertEquals(Mode.BASIC_3D, FabricClaimModes.effectiveMode(Mode.ADMIN, false, tools));
        assertEquals(Mode.ADMIN, FabricClaimModes.effectiveMode(Mode.ADMIN, true, tools));
        assertEquals(Mode.SUBDIVIDE, FabricClaimModes.effectiveMode(Mode.SUBDIVIDE, false, tools));
        assertEquals(Mode.SHAPED_SUBDIVIDE_3D, FabricClaimModes.effectiveMode(Mode.SHAPED_SUBDIVIDE_3D, false, tools));
    }

    @Test
    void heightLimitCountsBothFacesAndAllowsOnlyContainedOverLimitReductions() throws Exception
    {
        ClaimToolSettings tools = new ClaimToolConfigCodec().decode(CONFIG);
        assertNull(creationDenial(true, 64, tools));
        assertEquals(MessageKey.MAXIMUM_3D_CLAIM_HEIGHT, creationDenial(true, 65, tools));
        ClaimSnapshot old = new ClaimSnapshot(1L, "world", OWNER, null,
                ClaimBounds.rectangle(0, -64, 0, 20, 35, 20), true, false);
        assertNull(resizeDenial(old, ClaimBounds.rectangle(0, -64, 0, 25, -1, 20), tools));
        assertNull(resizeDenial(old, ClaimBounds.rectangle(0, -64, 0, 20, 0, 20), tools));
        assertEquals(MessageKey.MAXIMUM_3D_CLAIM_HEIGHT,
                resizeDenial(old, ClaimBounds.rectangle(0, -64, 0, 21, 0, 20), tools));
        assertEquals(MessageKey.MAXIMUM_3D_CLAIM_HEIGHT,
                resizeDenial(old, ClaimBounds.rectangle(0, -63, 0, 20, 36, 20), tools));
    }

    @Test
    void fullHeightClaimsCanGiveBackColumnsButCannotFillAConcaveNotch() throws Exception
    {
        ClaimToolSettings tools = new ClaimToolConfigCodec().decode(CONFIG);
        assertEquals(MessageKey.BASIC_CLAIMS_DISABLED, creationDenial(false, 384, tools));
        ClaimBounds box = ClaimBounds.rectangle(0, -64, 0, 40, 319, 40);
        ClaimSnapshot old = new ClaimSnapshot(1L, "world", OWNER, null, box, false, false);
        ClaimBounds reduced = ShapedSubdivisionDraftTest.drawL(old, 60, false).bounds(old, 60, -64, 319);
        assertNull(resizeDenial(old, reduced, tools));
        assertEquals(MessageKey.BASIC_CLAIMS_DISABLED,
                resizeDenial(old, ClaimBounds.rectangle(1, -64, 1, 41, 319, 20), tools));
        ClaimSnapshot shaped = new ClaimSnapshot(2L, "world", OWNER, null, reduced, false, false);
        assertEquals(MessageKey.BASIC_CLAIMS_DISABLED,
                resizeDenial(shaped, ClaimBounds.rectangle(21, -64, 21, 28, 319, 28), tools));
    }

    @Test
    void administrativeClaimsAndSubdivisionsKeepTheirOwnRules() throws Exception
    {
        ClaimToolSettings tools = new ClaimToolConfigCodec().decode(CONFIG);
        ClaimBounds old = ClaimBounds.rectangle(0, 0, 0, 5, 10, 5);
        ClaimBounds enlarged = ClaimBounds.rectangle(0, -64, 0, 40, 319, 40);
        for (boolean volume : new boolean[] { false, true })
        {
            assertNull(resizeDenial(new ClaimSnapshot(1L, "world", null, null, old, volume, false), enlarged, tools));
            assertNull(resizeDenial(new ClaimSnapshot(2L, "world", OWNER, 1L, old, volume, true), enlarged, tools));
        }
    }
}
