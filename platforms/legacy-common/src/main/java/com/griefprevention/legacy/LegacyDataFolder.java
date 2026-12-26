package com.griefprevention.legacy;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Properties;

/** Resolve the legacy datastore before opening it, while no other server is writing to it. */
public final class LegacyDataFolder
{
    private static final String BETA_CONFIG = "identity.properties";
    private static final String FORGE_OPT_IN = "gp3d-allow-vanilla-1.7.10";

    private LegacyDataFolder() {}

    public static Path destination(Path serverRoot)
    {
        return serverRoot.resolve("plugins").resolve("GriefPreventionData").normalize();
    }

    /** The previous path is the whole mod datastore, including its identity.mode marker. */
    public static Path resolve(Path serverRoot, Path previous, boolean authenticated) throws IOException
    {
        return resolve(serverRoot, previous, authenticated, false, null);
    }

    /** Beta Bukkit kept identity.properties beside data/. The caller verifies the host's UUID API first. */
    public static Path resolveBeta(Path serverRoot, Path previousPlugin, boolean authenticated) throws IOException
    {
        return resolve(serverRoot, previousPlugin, authenticated, true, previousPlugin.resolve(BETA_CONFIG));
    }

    /** Native Forge's optional login marker was a sibling of the old GP3D folder. */
    public static Path resolveForge(Path serverRoot, Path previous, boolean authenticated) throws IOException
    {
        return resolve(serverRoot, previous, authenticated, false, previous.resolveSibling(FORGE_OPT_IN));
    }

    private static Path resolve(Path serverRoot, Path previous, boolean authenticated, boolean beta, Path separateConfig)
            throws IOException
    {
        Path shared = destination(serverRoot);
        Path oldPath = previous.toAbsolutePath().normalize();
        Path newPath = shared.toAbsolutePath().normalize();
        boolean same = oldPath.equals(newPath);
        if ((beta || !same) && (oldPath.startsWith(newPath) || newPath.startsWith(oldPath)))
            throw new IOException("Overlapping GriefPrevention paths: " + previous + " and " + shared);

        Path source = beta ? previous.resolve("data") : previous;
        boolean sharedPresent = inspect(shared);
        boolean sourcePresent = !same && inspect(source);
        boolean moving = sourcePresent && !empty(source);
        boolean oldConfig = separateConfig != null && present(separateConfig);
        // A standalone Forge flag has no ownership or account data. It can be added after
        // a previous boot already moved the store. Beta's identity setting cannot.
        if ((moving || (beta && oldConfig)) && sharedPresent && !empty(shared))
            throw new IOException("Both " + previous + " and " + shared
                    + " contain data. Refusing to merge them. Review both folders offline.");

        if (beta)
        {
            if (present(previous))
            {
                try (DirectoryStream<Path> entries = Files.newDirectoryStream(previous))
                {
                    for (Path entry : entries)
                        if (!entry.equals(source) && !entry.equals(separateConfig))
                            throw new IOException("Unexpected file in the old Beta plugin folder: " + entry);
                }
            }
        }
        if (separateConfig != null)
        {
            Path current = shared.resolve(separateConfig.getFileName());
            if (oldConfig) checkConfig(separateConfig, authenticated, beta);
            if (moving && present(source.resolve(separateConfig.getFileName())))
                throw new IOException("Unexpected nested configuration in " + source + ": " + separateConfig.getFileName());
            if (sharedPresent && present(current))
            {
                if (oldConfig)
                    throw new IOException("Duplicate configuration files: " + separateConfig + " and " + current);
                checkConfig(current, authenticated, beta);
                initializeConfigOnly(shared, current, authenticated);
            }
        }

        if (moving)
        {
            LegacyClaims.checkIdentityMode(source, authenticated);
            Files.createDirectories(shared.getParent());
            // Some launchers create the destination first. delete() refuses a populated directory.
            if (sharedPresent) Files.delete(shared);
            // A cross-device copy would leave two stores or expose a partially populated one.
            Files.move(source, shared, StandardCopyOption.ATOMIC_MOVE);
        }
        else
        {
            LegacyClaims.checkIdentityMode(shared, authenticated);
        }
        if (oldConfig)
        {
            // Only move this after a successful identity check. Never replace a current setting.
            Files.move(separateConfig, shared.resolve(separateConfig.getFileName()), StandardCopyOption.ATOMIC_MOVE);
        }
        return shared;
    }

    private static boolean present(Path path)
    {
        // An indeterminate result (e.g. missing read permission) must never count as absent.
        return !Files.notExists(path, LinkOption.NOFOLLOW_LINKS);
    }

    private static boolean empty(Path folder) throws IOException
    {
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(folder))
        {
            return !entries.iterator().hasNext();
        }
    }

    /** Do not follow directory links in the supplied paths or any link inside the store. */
    private static boolean inspect(Path folder) throws IOException
    {
        Path absolute = folder.toAbsolutePath();
        Path parent = absolute.getRoot();
        for (Path part : absolute)
        {
            parent = parent.resolve(part);
            if (!present(parent)) return false;
            if (!Files.isDirectory(parent, LinkOption.NOFOLLOW_LINKS))
                throw new IOException("Expected a directory without symbolic links: " + parent);
        }
        Files.walkFileTree(folder, new SimpleFileVisitor<Path>()
        {
            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException
            {
                if (!attrs.isRegularFile()) throw new IOException("Unsupported file in legacy datastore: " + file);
                return FileVisitResult.CONTINUE;
            }
        });
        return true;
    }

    private static void checkConfig(Path file, boolean authenticated, boolean beta) throws IOException
    {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Expected a regular configuration file: " + file);
        if (!beta) return; // Forge uses file presence only, never a mode from this file.
        Properties config = new Properties();
        try (InputStream input = Files.newInputStream(file))
        {
            config.load(input);
        }
        String expected = authenticated ? "authenticated-uuid" : "name";
        if (!expected.equals(config.getProperty("mode", "").trim()))
            throw new IOException("Identity mode mismatch in " + file);
    }

    /** A fresh installation can have just its host's explicit pre-start setting, never other data. */
    private static void initializeConfigOnly(Path folder, Path config, boolean authenticated) throws IOException
    {
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(folder))
        {
            for (Path entry : entries)
                if (!entry.equals(config)) return;
        }
        Path temporary = Files.createTempDirectory(folder.getParent(), ".gp3d-identity-");
        Path marker = temporary.resolve("identity.mode");
        try
        {
            LegacyClaims.checkIdentityMode(temporary, authenticated);
            Files.move(marker, folder.resolve("identity.mode"));
        }
        finally
        {
            Files.deleteIfExists(marker);
            Files.delete(temporary);
        }
    }
}
