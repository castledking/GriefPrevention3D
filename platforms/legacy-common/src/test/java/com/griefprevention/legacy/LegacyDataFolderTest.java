package com.griefprevention.legacy;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class LegacyDataFolderTest
{
    private static final String FORGE_MARKER = "gp3d-allow-vanilla-1.7.10";
    @TempDir Path root;
    private Path shared;
    private Path old;
    private Path beta;

    @BeforeEach void paths()
    {
        shared = root.resolve("plugins/GriefPreventionData");
        old = root.resolve("config/GriefPrevention3D");
        beta = root.resolve("plugins/GriefPrevention3D-Beta");
    }

    private static Path write(Path file, String value) throws IOException
    {
        Files.createDirectories(file.getParent());
        return Files.write(file, value.getBytes(StandardCharsets.UTF_8));
    }

    @Test void freshInstallAndSamePathUseTheReportedMode() throws IOException
    {
        assertEquals(shared, LegacyDataFolder.destination(root));
        assertEquals(shared, LegacyDataFolder.resolve(root, old, true));
        assertFalse(Files.exists(old));
        assertEquals(shared, LegacyDataFolder.resolve(root, shared.resolve("."), true));
        assertThrows(IOException.class, () -> LegacyDataFolder.resolve(root, old, false));
        LegacyClaims.checkIdentityMode(shared, true);
    }

    @Test void movesRealClaimsAndTrustIntoAnEmptyLauncherFolderOnce() throws IOException
    {
        LegacyClaims.checkIdentityMode(old, false);
        LegacyClaims claims = new LegacyClaims(old, 0, 127);
        UUID alice = LegacyClaims.nameId("Alice");
        UUID bob = LegacyClaims.nameId("Bob");
        claims.join(alice, "Alice");
        claims.join(bob, "Bob");
        for (String line : new String[]{"claim", "trust Bob container"})
            assertTrue(claims.command(alice, false, "world", 0, 64, 0, line.split(" "), s -> {}, p -> {}));
        claims.quit(alice);
        claims.quit(bob);
        Files.createDirectories(shared);
        byte[] config = Files.readAllBytes(write(old.resolve("config.yml"), "# preserved\r\nGriefPrevention: {}\r\n"));
        byte[] hidden = Files.readAllBytes(write(old.resolve(".backup/.previous"), "unchanged"));
        byte[] kit = Files.readAllBytes(write(old.resolve("ClaimKitData/" + bob), "12345\n"));

        assertEquals(shared, LegacyDataFolder.resolve(root, old, false));
        assertFalse(Files.exists(old));
        assertArrayEquals(config, Files.readAllBytes(shared.resolve("config.yml")));
        assertArrayEquals(hidden, Files.readAllBytes(shared.resolve(".backup/.previous")));
        assertArrayEquals(kit, Files.readAllBytes(shared.resolve("ClaimKitData/" + bob)));
        LegacyClaims reopened = new LegacyClaims(LegacyDataFolder.resolve(root, old, false), 0, 127);
        assertTrue(reopened.claimed("world", 0, 64, 0));
        assertTrue(reopened.canUse(bob, "world", 0, 64, 0));
        assertFalse(reopened.canBuild(bob, "world", 0, 64, 0));
    }

    @Test void neverChoosesBetweenTwoStoresEvenWhenModesMatch() throws IOException
    {
        LegacyClaims.checkIdentityMode(old, true);
        LegacyClaims.checkIdentityMode(shared, true);
        Path oldConfig = write(old.resolve("config.yml"), "old");
        Path newConfig = write(shared.resolve("config.yml"), "current");
        assertThrows(IOException.class, () -> LegacyDataFolder.resolve(root, old, true));
        assertEquals("old", Files.readAllLines(oldConfig).get(0));
        assertEquals("current", Files.readAllLines(newConfig).get(0));
    }

    @Test void refusesUnmarkedFilesAndWrongModeBeforeMoving() throws IOException
    {
        Path override = write(old.resolve("messages.properties"), "key=value");
        assertThrows(IOException.class, () -> LegacyDataFolder.resolve(root, old, false));
        assertTrue(Files.exists(override));
        assertFalse(Files.exists(old.resolve("identity.mode")));
        write(old.resolve("identity.mode"), "authenticated-uuid\n");
        assertThrows(IOException.class, () -> LegacyDataFolder.resolve(root, old, false));
        assertTrue(Files.exists(override));
        assertFalse(Files.exists(shared));
    }

    @Test void refusesUnmarkedImportsAndOverlappingLayouts() throws IOException
    {
        write(shared.resolve("ClaimData/1.yml"), "unknown identity");
        assertThrows(IOException.class, () -> LegacyDataFolder.resolve(root, old, true));
        assertFalse(Files.exists(shared.resolve("identity.mode")));
        assertThrows(IOException.class, () -> LegacyDataFolder.resolve(root, shared.getParent(), true));
        assertThrows(IOException.class, () -> LegacyDataFolder.resolve(root, shared.resolve("nested"), true));
    }

    @Test void rejectsDirectoryAndNestedLinksIncludingBrokenLinks() throws IOException
    {
        Path outside = Files.createDirectory(root.resolve("outside"));
        Files.createSymbolicLink(shared.getParent(), outside);
        assertThrows(IOException.class, () -> LegacyDataFolder.resolve(root, old, false));
        assertFalse(Files.exists(outside.resolve(shared.getFileName())));
        Files.delete(shared.getParent());
        LegacyClaims.checkIdentityMode(old, false);
        Files.createDirectories(old.resolve("PlayerData"));
        Path link = Files.createSymbolicLink(old.resolve("PlayerData/.broken"), outside.resolve("missing"));
        assertThrows(IOException.class, () -> LegacyDataFolder.resolve(root, old, false));
        assertTrue(Files.isSymbolicLink(link));
        assertFalse(Files.exists(shared));
        Files.delete(link);
        Files.createSymbolicLink(shared.getParent(), old);
        assertThrows(IOException.class, () -> LegacyDataFolder.resolve(root, old, false));
    }

    @Test void betaFlattensDataAndPreservesTheExplicitModeAndLanguage() throws IOException
    {
        Path data = beta.resolve("data");
        LegacyClaims.checkIdentityMode(data, true);
        byte[] mode = Files.readAllBytes(write(beta.resolve("identity.properties"),
                "# keep comment\nmode=authenticated-uuid\n"));
        byte[] language = Files.readAllBytes(write(data.resolve("Lang/messages_en.yml"), "greeting: hi\n"));
        assertEquals(shared, LegacyDataFolder.resolveBeta(root, beta, true));
        assertFalse(Files.exists(data));
        assertFalse(Files.exists(beta.resolve("identity.properties")));
        assertArrayEquals(mode, Files.readAllBytes(shared.resolve("identity.properties")));
        assertArrayEquals(language, Files.readAllBytes(shared.resolve("Lang/messages_en.yml")));
        assertEquals(shared, LegacyDataFolder.resolveBeta(root, beta, true));
        LegacyClaims.checkIdentityMode(shared, true);
    }

    @Test void betaAcceptsOnlyAnExplicitModeForConfigOnlyFirstBoot() throws IOException
    {
        Path config = write(shared.resolve("identity.properties"), "mode=name\n");
        assertThrows(IOException.class, () -> LegacyDataFolder.resolveBeta(root, beta, true));
        assertThrows(IOException.class, () -> LegacyDataFolder.resolve(root, old, false));
        Path unmarked = write(shared.resolve(".other"), "unknown");
        assertThrows(IOException.class, () -> LegacyDataFolder.resolveBeta(root, beta, false));
        assertFalse(Files.exists(shared.resolve("identity.mode")));
        Files.delete(unmarked);
        assertEquals(shared, LegacyDataFolder.resolveBeta(root, beta, false));
        assertEquals("mode=name", Files.readAllLines(config).get(0));
        LegacyClaims.checkIdentityMode(shared, false);
    }

    @Test void betaCanStartWithJustTheOldIdentityConfig() throws IOException
    {
        Path config = write(beta.resolve("identity.properties"), "mode=authenticated-uuid\n");
        assertEquals(shared, LegacyDataFolder.resolveBeta(root, beta, true));
        assertFalse(Files.exists(config));
        assertEquals("mode=authenticated-uuid", Files.readAllLines(shared.resolve("identity.properties")).get(0));
        LegacyClaims.checkIdentityMode(shared, true);
    }

    @Test void betaDoesNotGuessAfterAnInterruptedOrConflictingMove() throws IOException
    {
        Path config = write(beta.resolve("identity.properties"), "mode=name\n");
        LegacyClaims.checkIdentityMode(shared, false);
        assertThrows(IOException.class, () -> LegacyDataFolder.resolveBeta(root, beta, false));
        assertTrue(Files.exists(config));
        assertFalse(Files.exists(shared.resolve("identity.properties")));
    }

    @Test void forgeMovesThePreviousOptInWithTheStoreAndHonorsRemoval() throws IOException
    {
        LegacyClaims.checkIdentityMode(old, true);
        Path flag = write(old.resolveSibling(FORGE_MARKER), "");
        Path current = shared.resolve(FORGE_MARKER);
        assertEquals(shared, LegacyDataFolder.resolveForge(root, old, true));
        assertFalse(Files.exists(flag));
        assertTrue(Files.isRegularFile(current));
        LegacyClaims.checkIdentityMode(shared, true);
        assertEquals(shared, LegacyDataFolder.resolveForge(root, old, true));
        Files.delete(current);
        LegacyDataFolder.resolveForge(root, old, true);
        assertFalse(Files.exists(current));
        assertFalse(Files.exists(flag));
    }

    @Test void forgeAloneRecognizesAnOptInAsTheOnlyFileBeforeFirstStart() throws IOException
    {
        Path flag = write(shared.resolve(FORGE_MARKER), "");
        assertThrows(IOException.class, () -> LegacyDataFolder.resolve(root, old, true));
        Path config = write(shared.resolve("config.yml"), "GriefPrevention: {}");
        assertThrows(IOException.class, () -> LegacyDataFolder.resolveForge(root, old, true));
        assertFalse(Files.exists(shared.resolve("identity.mode")));
        Files.delete(config);
        LegacyDataFolder.resolveForge(root, old, true);
        assertTrue(Files.isRegularFile(flag));
        LegacyClaims.checkIdentityMode(shared, true);
        assertThrows(IOException.class, () -> LegacyDataFolder.resolveForge(root, old, false));
    }

    @Test void forgeNeverCreatesTheOptInAndWillMoveItOnALaterBoot() throws IOException
    {
        LegacyDataFolder.resolveForge(root, old, false);
        assertFalse(Files.exists(shared.resolve(FORGE_MARKER)));
        Path flag = write(old.resolveSibling(FORGE_MARKER), "");
        assertThrows(IOException.class, () -> LegacyDataFolder.resolveForge(root, old, true));
        assertTrue(Files.exists(flag));
        LegacyDataFolder.resolveForge(root, old, false);
        assertFalse(Files.exists(flag));
        assertTrue(Files.isRegularFile(shared.resolve(FORGE_MARKER)));
    }

    @Test void forgeRefusesDuplicateMisplacedOrLinkedMarkersBeforeAnyMove() throws IOException
    {
        Path current = write(shared.resolve(FORGE_MARKER), "");
        Path previous = write(old.resolveSibling(FORGE_MARKER), "");
        assertThrows(IOException.class, () -> LegacyDataFolder.resolveForge(root, old, false));
        assertTrue(Files.exists(current));
        assertTrue(Files.exists(previous));
        assertFalse(Files.exists(shared.resolve("identity.mode")));
        Files.delete(current);
        Files.delete(previous);
        LegacyClaims.checkIdentityMode(old, false);
        Path nested = write(old.resolve(FORGE_MARKER), "");
        assertThrows(IOException.class, () -> LegacyDataFolder.resolveForge(root, old, false));
        Files.delete(nested);
        Files.createSymbolicLink(previous, root.resolve("absent"));
        assertThrows(IOException.class, () -> LegacyDataFolder.resolveForge(root, old, false));
        assertTrue(Files.exists(old.resolve("identity.mode")));
        assertFalse(Files.exists(shared.resolve("identity.mode")));
    }
}
