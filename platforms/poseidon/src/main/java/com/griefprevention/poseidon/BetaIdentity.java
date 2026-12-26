package com.griefprevention.poseidon;

import com.griefprevention.legacy.LegacyClaims;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Properties;
import java.util.UUID;

/** The operator must authenticate account UUIDs. A version check alone cannot verify identity. */
enum BetaIdentity
{
    NAME("name"), ACCOUNT("authenticated-uuid");

    private final String key;

    BetaIdentity(String key)
    {
        this.key = key;
    }

    static BetaIdentity load(Path folder, boolean onlineMode) throws IOException
    {
        Files.createDirectories(folder);
        Path config = folder.resolve("identity.properties");
        if (Files.notExists(config))
        {
            String defaults = "# Changing mode on existing claims requires an offline migration.\n"
                    + "# authenticated-uuid requires verified online accounts and no offline UUID fallback.\nmode=name\n";
            Files.write(config, defaults.getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE_NEW);
        }
        Properties settings = new Properties();
        try (InputStream input = Files.newInputStream(config))
        {
            settings.load(input);
        }
        String mode = settings.getProperty("mode", "").trim();
        BetaIdentity identity;
        if (NAME.key.equals(mode)) identity = NAME;
        else if (ACCOUNT.key.equals(mode)) identity = ACCOUNT;
        else throw new IOException("Unknown identity.properties mode: " + mode);
        if (identity == ACCOUNT && (!onlineMode || !hasAccountIds()))
            throw new IOException("authenticated-uuid requires online-mode and an account UUID API");

        LegacyClaims.checkIdentityMode(folder.resolve("data"), identity == ACCOUNT);
        return identity;
    }

    // Original Beta CraftBukkit only inherited Entity#getUniqueId. Poseidon V1 overrides it on Player,
    // while V2 has an OfflinePlayer contract for persistent player IDs.
    private static boolean hasAccountIds()
    {
        try
        {
            Player.class.getDeclaredMethod("getUniqueId");
            return true;
        }
        catch (NoSuchMethodException ignored)
        {
            try
            {
                Class<?> offline = Class.forName("org.bukkit.OfflinePlayer");
                offline.getDeclaredMethod("getUniqueId");
                return offline.isAssignableFrom(Player.class);
            }
            catch (ReflectiveOperationException unavailable)
            {
                return false;
            }
        }
    }

    UUID resolve(Player player)
    {
        UUID nameId = LegacyClaims.nameId(player.getName());
        if (this == NAME) return nameId;
        UUID id;
        try
        {
            id = player.getUniqueId();
        }
        catch (RuntimeException | LinkageError failure)
        {
            // An incompatible provider must follow the same refusal path as a missing account ID.
            throw new IllegalArgumentException("Account UUID unavailable", failure);
        }
        if (id == null || id.version() != 4 || id.variant() != 2)
            throw new IllegalArgumentException("Expected an authenticated account UUID");
        return id;
    }
}
