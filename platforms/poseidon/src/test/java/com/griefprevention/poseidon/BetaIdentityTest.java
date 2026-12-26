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
