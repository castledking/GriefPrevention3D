package com.griefprevention.poseidon;

import com.griefprevention.legacy.LegacyClaims;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class BetaIdentityTest
{
    @TempDir Path root;
    private Path config, previous;

    @BeforeEach
    void folders()
    {
        config = root.resolve("plugins/GriefPreventionData");
        previous = root.resolve("plugins/GriefPrevention3D-Beta");
    }

    private BetaIdentity open(boolean onlineMode) throws IOException
    {
        BetaIdentity.Store store = BetaIdentity.open(root, previous, onlineMode);
        assertEquals(config, store.folder);
        return store.identity;
    }

    @Test
    void defaultBindsOnlyExactNamesAndIgnoresEntityUuids() throws Exception
    {
        BetaIdentity identity = open(false);
        assertEquals(BetaIdentity.NAME, identity);
        assertTrue(Files.isRegularFile(config.resolve("identity.properties")));
        assertTrue(Files.isRegularFile(config.resolve("identity.mode")));
        assertFalse(Files.exists(config.resolve("data")));
        UUID owner = identity.resolve(player("LandOwner", null));
        assertEquals(LegacyClaims.nameId("LandOwner"), owner);
        assertEquals(owner, identity.resolve(player("LandOwner", UUID.randomUUID())));
        assertNotEquals(owner, identity.resolve(player("landowner", null)));
        assertThrows(IllegalArgumentException.class, () -> identity.resolve(player("Land Owner", null)));
        assertEquals(BetaIdentity.NAME, open(true));
    }

    @Test
    void authenticatedAccountsRequireOnlineModeAndRejectMissingOrOfflineIds() throws Exception
    {
        configure("authenticated-uuid");
        assertThrows(IOException.class, () -> open(false));
        assertFalse(Files.exists(config.resolve("identity.mode")));
        BetaIdentity identity = open(true);
        UUID account = UUID.randomUUID();
        assertEquals(account, identity.resolve(player("LandOwner", account)));
        assertEquals(account, identity.resolve(player("Renamed", account)));
        assertThrows(IllegalArgumentException.class, () -> identity.resolve(player("LandOwner", null)));
        UUID offline = UUID.nameUUIDFromBytes("OfflinePlayer:LandOwner".getBytes(StandardCharsets.UTF_8));
        assertThrows(IllegalArgumentException.class, () -> identity.resolve(player("LandOwner", offline)));
        assertThrows(IllegalArgumentException.class, () -> identity.resolve(player("LandOwner", new UUID(0x4000, 0))));
        assertThrows(IllegalArgumentException.class, () -> identity.resolve(player("Bad name", account)));
    }

    @Test
    void failedAccountProviderRejectsAnAccountWithoutANameFallback()
    {
        Player broken = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("getName")) return "LandOwner";
                    throw new UnsupportedOperationException(method.getName());
                });
        assertEquals(LegacyClaims.nameId("LandOwner"), BetaIdentity.NAME.resolve(broken));
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> BetaIdentity.ACCOUNT.resolve(broken));
        assertInstanceOf(UnsupportedOperationException.class, error.getCause());
    }

    @Test
    void missingConfigurationCannotDowngradeAnAccountStore() throws Exception
    {
        configure("authenticated-uuid");
        open(true);
        Files.delete(config.resolve("identity.properties"));
        assertThrows(IOException.class, () -> open(false));
        assertFalse(Files.exists(config.resolve("identity.properties")));
        configure("authenticated-uuid");
        assertEquals(BetaIdentity.ACCOUNT, open(true));
    }

    @Test
    void validatesAccountModeBeforeMovingTheOldSplitStore() throws Exception
    {
        Path old = Files.createDirectories(previous.resolve("data"));
        byte[] settings = "# keep my comments\nmode=authenticated-uuid\n".getBytes(StandardCharsets.UTF_8);
        Files.write(previous.resolve("identity.properties"), settings);
        Files.write(old.resolve("identity.mode"), "authenticated-uuid\n".getBytes(StandardCharsets.UTF_8));
        Files.write(old.resolve("config.yml"), new byte[]{1, 2, 3});
        assertThrows(IOException.class, () -> open(false));
        assertFalse(Files.exists(config));
        assertArrayEquals(settings, Files.readAllBytes(previous.resolve("identity.properties")));
        assertTrue(Files.isRegularFile(old.resolve("identity.mode")));

        assertEquals(BetaIdentity.ACCOUNT, open(true));
        assertArrayEquals(settings, Files.readAllBytes(config.resolve("identity.properties")));
        assertArrayEquals(new byte[]{1, 2, 3}, Files.readAllBytes(config.resolve("config.yml")));
        assertFalse(Files.exists(old));
        assertFalse(Files.exists(previous.resolve("identity.properties")));
        assertEquals(BetaIdentity.ACCOUNT, open(true));
    }

    @Test
    void refusesLegacyClaimsWithoutACompatibleMarkerBeforeWritingDefaults() throws Exception
    {
        Path data = Files.createDirectories(previous.resolve("data"));
        Path marker = data.resolve("identity.mode");
        Files.write(data.resolve("config.yml"), new byte[]{1});
        assertThrows(IOException.class, () -> open(true));
        assertFalse(Files.exists(marker));
        Files.write(marker, "authenticated-uuid\n".getBytes(StandardCharsets.UTF_8));
        // Even an online server needs an explicit account-mode setting.
        assertThrows(IOException.class, () -> open(true));
        assertTrue(Files.isRegularFile(marker));
        assertFalse(Files.exists(previous.resolve("identity.properties")));
        assertFalse(Files.exists(config));
    }

    @Test
    void rejectsUnknownOrConflictingPreUpgradeSettingsWithoutCreatingAMarker() throws Exception
    {
        Files.createDirectories(previous);
        Path old = previous.resolve("identity.properties");
        Files.write(old, "mode=guess\n".getBytes(StandardCharsets.UTF_8));
        assertThrows(IOException.class, () -> open(true));
        assertFalse(Files.exists(config));
        Files.write(old, "mode=name\n".getBytes(StandardCharsets.UTF_8));
        configure("authenticated-uuid");
        assertThrows(IOException.class, () -> open(true));
        assertTrue(Files.isRegularFile(old));
        assertFalse(Files.exists(config.resolve("identity.mode")));
        assertFalse(Files.exists(previous.resolve("data")));
    }

    @Test
    void honorsPreconfiguredLegacyIdentityEvenOnAFirstLaunch() throws Exception
    {
        Files.createDirectories(previous);
        Files.write(previous.resolve("identity.properties"), "mode=authenticated-uuid\n".getBytes(StandardCharsets.UTF_8));
        assertEquals(BetaIdentity.ACCOUNT, open(true));
        assertEquals(BetaIdentity.ACCOUNT, open(true));
        assertFalse(Files.exists(previous.resolve("identity.properties")));
    }

    @Test
    void unmarkedExistingDataRequiresReviewBeforeEitherMode() throws Exception
    {
        Path data = Files.createDirectories(config.resolve("ClaimData"));
        Files.write(data.resolve("0.yml"), new byte[]{1});
        assertThrows(IOException.class, () -> open(false));
        configure("authenticated-uuid");
        assertThrows(IOException.class, () -> open(true));
        assertFalse(Files.exists(config.resolve("identity.mode")));
    }

    @Test
    void rejectsUnknownModeAndSwitchesOnExistingData() throws Exception
    {
        configure("guess");
        assertThrows(IOException.class, () -> open(true));
        configure("name");
        open(true);
        configure("authenticated-uuid");
        assertThrows(IOException.class, () -> open(true));
        configure("name");
        assertEquals(BetaIdentity.NAME, open(false));
    }

    private void configure(String mode) throws IOException
    {
        Files.createDirectories(config);
        Files.write(config.resolve("identity.properties"), ("mode=" + mode + "\n").getBytes(StandardCharsets.UTF_8));
    }

    private static Player player(String name, UUID id)
    {
        return (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
                (proxy, method, args) -> {
                    switch (method.getName())
                    {
                        case "getName": return name;
                        case "getUniqueId": return id;
                        default: throw new AssertionError(method);
                    }
                });
    }
}
