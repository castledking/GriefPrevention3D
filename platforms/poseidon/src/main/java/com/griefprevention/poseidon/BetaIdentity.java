package com.griefprevention.poseidon;

import com.griefprevention.legacy.LegacyClaims;
import com.griefprevention.legacy.LegacyDataFolder;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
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

    static final class Store
    {
        final Path folder;
        final BetaIdentity identity;

        private Store(Path folder, BetaIdentity identity)
        {
            this.folder = folder;
            this.identity = identity;
        }
    }

    static Store open(Path serverRoot, Path previousPlugin, boolean onlineMode) throws IOException
    {
        // Name mode is the default even on an online server. Validate the operator's choice
        // and account API before moving the old store or creating the first identity marker.
        Path previous = configuration(previousPlugin);
        Path current = configuration(LegacyDataFolder.destination(serverRoot));
        if (previous != null && current != null)
            throw new IOException("Found both " + previous + " and " + current);
        Path config = previous != null ? previous : current;
        BetaIdentity identity = config == null ? NAME : read(config);
        if (identity == ACCOUNT && (!onlineMode || !hasAccountIds()))
            throw new IOException("authenticated-uuid requires online-mode and an account UUID API");

        Path folder = LegacyDataFolder.resolveBeta(serverRoot, previousPlugin, identity == ACCOUNT);
        if (config == null)
        {
            String defaults = "# Changing mode on existing claims requires an offline migration.\n"
                    + "# authenticated-uuid requires verified online accounts and no offline UUID fallback.\nmode=name\n";
            Files.write(folder.resolve("identity.properties"), defaults.getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE_NEW);
        }
        return new Store(folder, identity);
    }

    private static Path configuration(Path folder) throws IOException
    {
        if (Files.isSymbolicLink(folder) || Files.isSymbolicLink(folder.toAbsolutePath().getParent()))
            throw new IOException("Refusing symbolic link in " + folder);
        Path config = folder.resolve("identity.properties");
        if (Files.notExists(config, LinkOption.NOFOLLOW_LINKS)) return null;
        if (!Files.isRegularFile(config, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Expected an identity configuration file at " + config);
        return config;
    }

    private static BetaIdentity read(Path config) throws IOException
    {
        Properties settings = new Properties();
        try (InputStream input = Files.newInputStream(config, LinkOption.NOFOLLOW_LINKS))
        {
            settings.load(input);
        }
        String mode = settings.getProperty("mode", "").trim();
        if (NAME.key.equals(mode)) return NAME;
        if (ACCOUNT.key.equals(mode)) return ACCOUNT;
        throw new IOException("Unknown identity.properties mode: " + mode);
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
