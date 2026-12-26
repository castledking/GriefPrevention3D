package com.griefprevention.legacy;

import com.griefprevention.claims.ClaimTrustLevel;
import com.griefprevention.claims.ClaimTrustSnapshot;
import com.griefprevention.compat.Compat;
import com.griefprevention.persistence.ClaimDocument;
import com.griefprevention.persistence.ClaimFileStore;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Offline, one-way export of a GP3D name-mode store. The operator must verify every name/profile
 * pair independently. Login events, spelling similarity and offline-mode UUIDs are never evidence.
 */
public final class IdentityMigration
{
    private final Map<UUID, UUID> ids = new HashMap<>();

    private IdentityMigration(Path file) throws IOException
    {
        Set<UUID> assigned = new HashSet<>();
        int line = 0;
        for (String raw : Files.readAllLines(file, StandardCharsets.UTF_8))
        {
            line++;
            if (raw.trim().isEmpty() || raw.startsWith("#")) continue;
            String[] pair = raw.split("=", -1);
            if (pair.length != 2) throw new IOException("Expected exact name=UUID at line " + line);
            UUID id = UUID.fromString(pair[1]);
            if (!id.toString().equalsIgnoreCase(pair[1]) || id.version() != 4 || id.variant() != 2
                    || !assigned.add(id) || ids.put(LegacyClaims.nameId(pair[0]), id) != null)
                throw new IOException("Duplicate or invalid profile mapping at line " + line);
        }
        if (ids.isEmpty()) throw new IOException("Empty identity mapping");
    }

    private UUID mapped(UUID source) throws IOException
    {
        UUID target = ids.get(source);
        if (target == null) throw new IOException("Missing verified mapping for " + source);
        return target;
    }

    private String identifier(String value) throws IOException
    {
        int suffix = value.indexOf('#');
        String id = suffix < 0 ? value : value.substring(0, suffix);
        if ("public".equals(id) || id.startsWith("[") && id.endsWith("]")) return value;
        UUID parsed = UUID.fromString(id);
        if (!parsed.toString().equalsIgnoreCase(id)) throw new IOException("Invalid trust identifier " + id);
        return mapped(parsed) + (suffix < 0 ? "" : value.substring(suffix));
    }

    private Set<String> converted(Collection<String> source) throws IOException
    {
        Set<String> result = new LinkedHashSet<>();
        for (String value : source) result.add(identifier(value));
        return result;
    }

    private ClaimDocument converted(ClaimDocument doc) throws IOException
    {
        ClaimTrustSnapshot old = doc.trust();
        UUID owner = old.ownerId() == null ? null : mapped(old.ownerId());
        Map<String, ClaimTrustLevel> grants = new LinkedHashMap<>();
        for (Map.Entry<String, ClaimTrustLevel> grant : old.permissionsByIdentifier().entrySet())
            grants.put(identifier(grant.getKey()), grant.getValue());
        ClaimTrustSnapshot trust = new ClaimTrustSnapshot(owner, grants, converted(old.managerIdentifiers()),
                converted(old.neighborIdentifiers()), converted(old.deniedIdentifiers()),
                converted(old.pvpTrustedIdentifiers()), converted(old.pveTrustedIdentifiers()));
        return doc.withOwner(owner, doc.modifiedDate()).withTrust(trust);
    }

    private void rewrite(Path folder) throws IOException
    {
        ClaimFileStore.LoadedClaims loaded = ClaimFileStore.load(folder, System.out::println);
        List<ClaimDocument> updated = new ArrayList<>();
        for (ClaimDocument doc : loaded.documents()) updated.add(converted(doc));
        ClaimFileStore.save(folder, updated, loaded.nextClaimId());
        rewritePlayerFiles(folder.resolve("PlayerData"));
        Path receipts = folder.resolve("ClaimKitData");
        if (!Files.notExists(receipts)) rewritePlayerFiles(receipts);
        ClaimFileStore.writeAtomically(folder.resolve("identity.mode"), "authenticated-uuid\n");
        ClaimFileStore.load(folder, System.out::println);
    }

    private void rewritePlayerFiles(Path players) throws IOException
    {
        List<Path> files = new ArrayList<>();
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(players))
        {
            for (Path path : entries) files.add(path);
        }
        for (Path path : files)
        {
            String key = path.getFileName().toString();
            if (key.startsWith("$") || key.startsWith("_") || key.startsWith(".")) continue;
            UUID id = UUID.fromString(key);
            if (!id.toString().equalsIgnoreCase(key)) throw new IOException("Invalid player file " + key);
            Files.move(path, players.resolve(mapped(id).toString()));
        }
    }

    public static void main(String[] args) throws IOException
    {
        if (args.length != 3) throw new IllegalArgumentException("Expected source, new destination, mapping file");
        Path source = Paths.get(args[0]).toRealPath();
        Path requested = Paths.get(args[1]).toAbsolutePath().normalize();
        Path parent = requested.getParent().toRealPath();
        Path destination = parent.resolve(requested.getFileName());
        if (parent.startsWith(source) || Files.exists(destination, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Choose a new destination outside the source");
        try (Stream<Path> paths = Files.walk(source))
        {
            if (paths.anyMatch(Files::isSymbolicLink)) throw new IOException("Refusing to migrate symbolic links");
        }
        if (!"name".equals(Compat.readString(source.resolve("identity.mode")).trim()))
            throw new IOException("Expected a GP3D name-mode source");
        IdentityMigration migration = new IdentityMigration(Paths.get(args[2]));
        Path staged = Files.createTempDirectory(parent, ".gp3d-migration-");
        try
        {
            ClaimFileStore.copyRecursively(source, staged);
            migration.rewrite(staged);
            Files.move(staged, destination);
        }
        finally
        {
            ClaimFileStore.deleteRecursivelyQuietly(staged);
        }
    }
}
