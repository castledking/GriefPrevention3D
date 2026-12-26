package com.griefprevention.poseidon;

import com.griefprevention.legacy.LegacyClaims;
import org.bukkit.entity.Player;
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
    @TempDir Path config;

    @Test
    void defaultBindsOnlyExactNamesAndIgnoresEntityUuids() throws Exception
    {
        BetaIdentity identity = BetaIdentity.load(config, false);
        assertEquals(BetaIdentity.NAME, identity);
        UUID owner = identity.resolve(player("LandOwner", null));
        assertEquals(LegacyClaims.nameId("LandOwner"), owner);
        assertEquals(owner, identity.resolve(player("LandOwner", UUID.randomUUID())));
        assertNotEquals(owner, identity.resolve(player("landowner", null)));
        assertThrows(IllegalArgumentException.class, () -> identity.resolve(player("Land Owner", null)));
        assertEquals(BetaIdentity.NAME, BetaIdentity.load(config, true));
    }

    @Test
    void authenticatedAccountsRequireOnlineModeAndRejectMissingOrOfflineIds() throws Exception
    {
        configure("authenticated-uuid");
        assertThrows(IOException.class, () -> BetaIdentity.load(config, false));
        assertFalse(Files.exists(config.resolve("data/identity.mode")));
        BetaIdentity identity = BetaIdentity.load(config, true);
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
        BetaIdentity.load(config, true);
        Files.delete(config.resolve("identity.properties"));
        assertThrows(IOException.class, () -> BetaIdentity.load(config, false));
        configure("authenticated-uuid");
        assertEquals(BetaIdentity.ACCOUNT, BetaIdentity.load(config, true));
    }

    @Test
    void unmarkedExistingDataRequiresReviewBeforeEitherMode() throws Exception
    {
        Path data = Files.createDirectories(config.resolve("data/ClaimData"));
        Files.write(data.resolve("0.yml"), new byte[]{1});
        assertThrows(IOException.class, () -> BetaIdentity.load(config, false));
        configure("authenticated-uuid");
        assertThrows(IOException.class, () -> BetaIdentity.load(config, true));
        assertFalse(Files.exists(config.resolve("data/identity.mode")));
    }

    @Test
    void rejectsUnknownModeAndSwitchesOnExistingData() throws Exception
    {
        configure("guess");
        assertThrows(IOException.class, () -> BetaIdentity.load(config, true));
        configure("name");
        BetaIdentity.load(config, true);
        configure("authenticated-uuid");
        assertThrows(IOException.class, () -> BetaIdentity.load(config, true));
        configure("name");
        assertEquals(BetaIdentity.NAME, BetaIdentity.load(config, false));
    }

    private void configure(String mode) throws IOException
    {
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
