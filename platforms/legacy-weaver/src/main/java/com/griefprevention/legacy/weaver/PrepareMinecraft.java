package com.griefprevention.legacy.weaver;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.mappingio.tree.MappingTree;
import net.fabricmc.mappingio.tree.MemoryMappingTree;
import net.fabricmc.tinyremapper.IMappingProvider;
import org.objectweb.asm.ClassReader;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Prepares an old Minecraft server to compile shims against, under the names 1.21.11 gives it.
 *
 * <p>Mojang renames classes and members between releases, and the shared sources speak 1.21.11's
 * names. Fabric's intermediary names never change, so everything an old release shares with 1.21.11 is
 * given its 1.21.11 name here, and everything 1.21.11 no longer has keeps the old release's own
 * Mojang name. A shim for 1.14 can then be written, and read, in the same vocabulary as the code it
 * stands in for.
 *
 * <pre>
 * PrepareMinecraft --minecraft 1.16.5 --output cache/1.16.5
 *     --reference-mojang 1.21.11.txt --reference-intermediary intermediary-1.21.11-v2.jar
 *     [--mod fabric-api-module.jar ...]
 * </pre>
 *
 * Writes {@code named.jar}, {@code names.tsv}, {@code libraries/} and {@code mods/} into the output
 * directory, then a {@code complete} marker.
 */
public final class PrepareMinecraft
{
    private static final String VERSION_MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";
    private static final String INTERMEDIARY = "https://maven.fabricmc.net/net/fabricmc/intermediary/%1$s/intermediary-%1$s-v2.jar";

    private PrepareMinecraft()
    {
    }

    public static void main(String[] args) throws IOException
    {
        Arguments arguments = new Arguments(args);
        String minecraft = arguments.require("--minecraft");
        Path output = Paths.get(arguments.require("--output"));
        MemoryMappingTree reference = Mappings.load(
                Paths.get(arguments.require("--reference-mojang")),
                Paths.get(arguments.require("--reference-intermediary")));

        deleteRecursively(output);
        Path work = Files.createDirectories(output.resolve("work"));
        JsonObject release = releaseMetadata(minecraft);
        JsonObject downloads = release.getAsJsonObject("downloads");
        if (!downloads.has("server_mappings"))
        {
            throw new IOException("Mojang publishes no server mappings for Minecraft " + minecraft + ".");
        }
        Path mojang = download(downloads.getAsJsonObject("server_mappings").get("url").getAsString(), work.resolve("mojang.txt"));
        Path intermediary = download(String.format(INTERMEDIARY, minecraft), work.resolve("intermediary.jar"));
        Path server = download(downloads.getAsJsonObject("server").get("url").getAsString(), work.resolve("server.jar"));
        server = unbundle(server, work, Files.createDirectories(output.resolve("libraries")));

        MemoryMappingTree tree = Mappings.load(mojang, intermediary);
        Map<String, String> officialToNamed = new HashMap<>();
        NameTable names = overlay(tree, reference, hierarchy(server), officialToNamed);
        names.write(output.resolve("names.tsv"));

        List<Path> libraries = list(output.resolve("libraries"));
        Remapping.remap(server, output.resolve("named.jar"), officialProvider(tree, names, officialToNamed), libraries, false);

        List<Path> mods = new ArrayList<>();
        for (String mod : arguments.all("--mod"))
        {
            mods.addAll(unnest(Paths.get(mod), Files.createDirectories(work.resolve("mods"))));
        }
        Files.createDirectories(output.resolve("mods"));
        List<Path> classpath = new ArrayList<>(libraries);
        // Modules are remapped against Minecraft under the names they were built with.
        if (!mods.isEmpty())
        {
            Path runtime = work.resolve("intermediary-server.jar");
            Remapping.remap(output.resolve("named.jar"), runtime, names.toIntermediary(), libraries, false);
            classpath.add(runtime);
            for (Path mod : mods)
            {
                List<Path> others = new ArrayList<>(classpath);
                mods.stream().filter(other -> !other.equals(mod)).forEach(others::add);
                Remapping.remap(mod, output.resolve("mods").resolve(mod.getFileName().toString()),
                        names.fromIntermediary(), others, false);
            }
        }

        deleteRecursively(work);
        Files.write(output.resolve("complete"), minecraft.getBytes(StandardCharsets.UTF_8));
        System.out.println("Prepared Minecraft " + minecraft + ": " + names.classes.size() + " classes under 1.21.11 names.");
    }

    /** Names every class and member of {@code tree}: the reference's name where it has one, else its own. */
    private static NameTable overlay(
            MappingTree tree,
            MappingTree reference,
            Map<String, List<String>> hierarchy,
            Map<String, String> officialToNamed)
    {
        Map<String, String> referenceClasses = new HashMap<>();
        Map<String, String> referenceMembers = new HashMap<>();
        for (MappingTree.ClassMapping type : reference.getClasses())
        {
            String intermediary = Mappings.name(type, reference, Mappings.INTERMEDIARY);
            String named = Mappings.name(type, reference, Mappings.NAMED);
            if (intermediary != null && named != null)
            {
                referenceClasses.put(intermediary, named);
            }
            for (MappingTree.MemberMapping member : members(type))
            {
                String unique = Mappings.name(member, reference, Mappings.INTERMEDIARY);
                String memberName = Mappings.name(member, reference, Mappings.NAMED);
                if (memberName != null && Mappings.isUniqueMember(unique))
                {
                    referenceMembers.putIfAbsent(unique, memberName);
                }
            }
        }

        NameTable names = new NameTable();
        List<MappingTree.ClassMapping> classes = new ArrayList<>(tree.getClasses());
        classes.sort(Comparator.comparingInt(type -> type.getSrcName().length()));
        Map<String, String> byIntermediary = new HashMap<>();
        Set<String> taken = new HashSet<>();
        for (MappingTree.ClassMapping type : classes)
        {
            String intermediary = Mappings.name(type, tree, Mappings.INTERMEDIARY);
            String shared = intermediary == null ? null : referenceClasses.get(intermediary);
            if (shared != null)
            {
                byIntermediary.put(intermediary, shared);
                taken.add(shared);
            }
        }
        for (MappingTree.ClassMapping type : classes)
        {
            String intermediary = Mappings.name(type, tree, Mappings.INTERMEDIARY);
            String own = Mappings.name(type, tree, Mappings.NAMED);
            if (own == null)
            {
                own = type.getSrcName();
            }
            if (intermediary == null)
            {
                intermediary = own;
            }
            String named = byIntermediary.get(intermediary);
            if (named == null)
            {
                // A nested class 1.21.11 lacks stays inside its outer class, wherever that moved to.
                int nested = intermediary.lastIndexOf('$');
                String outer = nested < 0 ? null : byIntermediary.get(intermediary.substring(0, nested));
                named = outer == null ? own : outer + own.substring(own.lastIndexOf('$'));
                while (!taken.add(named))
                {
                    named += "Old";
                }
                byIntermediary.put(intermediary, named);
            }
            names.classes.put(named, intermediary);
            officialToNamed.put(type.getSrcName(), named);
        }

        Map<String, String> memberNames = memberNames(tree, referenceMembers, hierarchy);
        for (MappingTree.ClassMapping type : classes)
        {
            String owner = officialToNamed.get(type.getSrcName());
            for (MappingTree.MemberMapping member : members(type))
            {
                String intermediary = Mappings.name(member, tree, Mappings.INTERMEDIARY);
                String own = Mappings.name(member, tree, Mappings.NAMED);
                if (intermediary == null && (own == null || overrides(type, member, tree, hierarchy)))
                {
                    // Intermediary only lists a member where it is first declared; overrides follow it.
                    continue;
                }
                // No intermediary name means unobfuscated or synthetic: the name is the same at run time.
                String runtime = intermediary == null ? member.getSrcName() : intermediary;
                String named = memberNames.getOrDefault(runtime, own == null ? runtime : own);
                (member instanceof MappingTree.MethodMapping ? names.methods : names.fields).add(new NameTable.Member(
                        owner, named, NameTable.mapDescriptor(member.getSrcDesc(), officialToNamed), runtime));
            }
        }
        return names;
    }

    /**
     * Names every member by its intermediary name, so an override always follows what it overrides.
     * Two different members can end up claiming one name and descriptor in the same class, since old
     * and new releases overload differently; the one 1.21.11 no longer has then gives way.
     */
    private static Map<String, String> memberNames(
            MappingTree tree,
            Map<String, String> referenceMembers,
            Map<String, List<String>> hierarchy)
    {
        Map<String, String> names = new HashMap<>();
        for (MappingTree.ClassMapping type : tree.getClasses())
        {
            for (MappingTree.MemberMapping member : members(type))
            {
                String intermediary = Mappings.name(member, tree, Mappings.INTERMEDIARY);
                if (Mappings.isUniqueMember(intermediary))
                {
                    String own = Mappings.name(member, tree, Mappings.NAMED);
                    names.putIfAbsent(intermediary,
                            referenceMembers.getOrDefault(intermediary, own == null ? intermediary : own));
                }
            }
        }

        boolean changed = true;
        while (changed)
        {
            changed = false;
            for (MappingTree.ClassMapping type : tree.getClasses())
            {
                Map<String, String> claimed = new HashMap<>();
                for (String ancestor : closure(type.getSrcName(), hierarchy))
                {
                    MappingTree.ClassMapping declaring = tree.getClass(ancestor);
                    if (declaring == null)
                    {
                        continue;
                    }
                    for (MappingTree.MemberMapping member : members(declaring))
                    {
                        String intermediary = Mappings.name(member, tree, Mappings.INTERMEDIARY);
                        if (!Mappings.isUniqueMember(intermediary))
                        {
                            continue;
                        }
                        String key = names.get(intermediary) + member.getSrcDesc();
                        String other = claimed.putIfAbsent(key, intermediary);
                        if (other == null || other.equals(intermediary))
                        {
                            continue;
                        }
                        String loser = referenceMembers.containsKey(intermediary) && !referenceMembers.containsKey(other)
                                ? other : intermediary;
                        names.put(loser, names.get(loser) + "Old");
                        changed = true;
                    }
                }
            }
        }
        return names;
    }

    private static boolean overrides(
            MappingTree.ClassMapping type,
            MappingTree.MemberMapping member,
            MappingTree tree,
            Map<String, List<String>> hierarchy)
    {
        if (!(member instanceof MappingTree.MethodMapping))
        {
            return false;
        }
        for (String ancestor : closure(type.getSrcName(), hierarchy))
        {
            MappingTree.ClassMapping declaring = tree.getClass(ancestor);
            MappingTree.MethodMapping declared = declaring == null || declaring == type
                    ? null : declaring.getMethod(member.getSrcName(), member.getSrcDesc());
            if (declared != null && Mappings.name(declared, tree, Mappings.INTERMEDIARY) != null)
            {
                return true;
            }
        }
        return false;
    }

    private static Set<String> closure(String type, Map<String, List<String>> hierarchy)
    {
        Set<String> found = new LinkedHashSet<>();
        Deque<String> pending = new ArrayDeque<>(List.of(type));
        while (!pending.isEmpty())
        {
            String next = pending.pop();
            if (found.add(next))
            {
                pending.addAll(hierarchy.getOrDefault(next, List.of()));
            }
        }
        return found;
    }

    /** @return each class's superclass and interfaces */
    private static Map<String, List<String>> hierarchy(Path server) throws IOException
    {
        Map<String, List<String>> hierarchy = new HashMap<>();
        try (ZipFile jar = new ZipFile(server.toFile()))
        {
            for (ZipEntry entry : jar.stream().toList())
            {
                if (!entry.getName().endsWith(".class") || entry.getName().startsWith("META-INF/"))
                {
                    continue;
                }
                try (InputStream input = jar.getInputStream(entry))
                {
                    ClassReader reader = new ClassReader(input);
                    List<String> parents = new ArrayList<>(List.of(reader.getInterfaces()));
                    if (reader.getSuperName() != null)
                    {
                        parents.add(reader.getSuperName());
                    }
                    hierarchy.put(reader.getClassName(), parents);
                }
            }
        }
        return hierarchy;
    }

    private static IMappingProvider officialProvider(MappingTree tree, NameTable names, Map<String, String> officialToNamed)
    {
        Map<String, String> renamed = new HashMap<>();
        for (NameTable.Member member : names.methods)
        {
            renamed.put("m" + member.owner() + member.intermediary() + member.desc(), member.name());
        }
        for (NameTable.Member member : names.fields)
        {
            renamed.put("f" + member.owner() + member.intermediary() + member.desc(), member.name());
        }
        return acceptor -> {
            officialToNamed.forEach(acceptor::acceptClass);
            for (MappingTree.ClassMapping type : tree.getClasses())
            {
                String owner = officialToNamed.get(type.getSrcName());
                for (MappingTree.MemberMapping member : members(type))
                {
                    boolean method = member instanceof MappingTree.MethodMapping;
                    String intermediary = Mappings.name(member, tree, Mappings.INTERMEDIARY);
                    String name = renamed.get((method ? "m" : "f") + owner
                            + (intermediary == null ? member.getSrcName() : intermediary)
                            + NameTable.mapDescriptor(member.getSrcDesc(), officialToNamed));
                    if (name == null || name.equals(member.getSrcName()))
                    {
                        continue;
                    }
                    IMappingProvider.Member source =
                            new IMappingProvider.Member(type.getSrcName(), member.getSrcName(), member.getSrcDesc());
                    if (method)
                    {
                        acceptor.acceptMethod(source, name);
                    }
                    else
                    {
                        acceptor.acceptField(source, name);
                    }
                }
            }
        };
    }

    private static List<MappingTree.MemberMapping> members(MappingTree.ClassMapping type)
    {
        List<MappingTree.MemberMapping> members = new ArrayList<>(type.getMethods());
        members.addAll(type.getFields());
        return members;
    }

    /** 1.18 and later wrap the server and its libraries in a launcher jar; earlier jars carry both. */
    private static Path unbundle(Path server, Path work, Path libraries) throws IOException
    {
        try (ZipFile jar = new ZipFile(server.toFile()))
        {
            Path inner = null;
            for (ZipEntry entry : jar.stream().toList())
            {
                String name = entry.getName();
                if (entry.isDirectory() || !name.endsWith(".jar"))
                {
                    continue;
                }
                Path target = name.startsWith("META-INF/versions/") ? work.resolve("unbundled.jar")
                        : name.startsWith("META-INF/libraries/") ? libraries.resolve(name.substring(name.lastIndexOf('/') + 1))
                        : null;
                if (target == null)
                {
                    continue;
                }
                try (InputStream input = jar.getInputStream(entry))
                {
                    Files.copy(input, target, StandardCopyOption.REPLACE_EXISTING);
                }
                if (name.startsWith("META-INF/versions/"))
                {
                    inner = target;
                }
            }
            return inner == null ? server : inner;
        }
    }

    /** Fabric API ships as one jar of module jars. */
    private static List<Path> unnest(Path mod, Path directory) throws IOException
    {
        List<Path> modules = new ArrayList<>();
        try (ZipFile jar = new ZipFile(mod.toFile()))
        {
            for (ZipEntry entry : jar.stream().toList())
            {
                if (entry.getName().startsWith("META-INF/jars/") && entry.getName().endsWith(".jar"))
                {
                    Path target = directory.resolve(entry.getName().substring("META-INF/jars/".length()));
                    try (InputStream input = jar.getInputStream(entry))
                    {
                        Files.copy(input, target, StandardCopyOption.REPLACE_EXISTING);
                    }
                    modules.add(target);
                }
            }
        }
        if (modules.isEmpty())
        {
            modules.add(mod);
        }
        return modules;
    }

    private static JsonObject releaseMetadata(String minecraft) throws IOException
    {
        for (JsonElement element : json(VERSION_MANIFEST).getAsJsonArray("versions"))
        {
            JsonObject version = element.getAsJsonObject();
            if (minecraft.equals(version.get("id").getAsString()))
            {
                return json(version.get("url").getAsString());
            }
        }
        throw new IOException("Mojang's version manifest has no Minecraft " + minecraft + ".");
    }

    private static JsonObject json(String url) throws IOException
    {
        try (Reader reader = new InputStreamReader(URI.create(url).toURL().openStream(), StandardCharsets.UTF_8))
        {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    private static Path download(String url, Path target) throws IOException
    {
        try (InputStream input = URI.create(url).toURL().openStream())
        {
            Files.copy(input, target, StandardCopyOption.REPLACE_EXISTING);
        }
        return target;
    }

    private static List<Path> list(Path directory) throws IOException
    {
        try (Stream<Path> files = Files.list(directory))
        {
            return files.sorted().toList();
        }
    }

    private static void deleteRecursively(Path directory) throws IOException
    {
        if (!Files.exists(directory))
        {
            return;
        }
        try (Stream<Path> files = Files.walk(directory))
        {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList())
            {
                Files.delete(file);
            }
        }
    }

    /** {@code --name value} pairs, where a name may repeat. */
    static final class Arguments
    {
        private final Map<String, List<String>> values = new LinkedHashMap<>();

        Arguments(String[] args)
        {
            for (int i = 0; i < args.length; i += 2)
            {
                if (!args[i].startsWith("--") || i + 1 >= args.length)
                {
                    throw new IllegalArgumentException("Expected --name value pairs, found " + args[i] + ".");
                }
                this.values.computeIfAbsent(args[i], ignored -> new ArrayList<>()).add(args[i + 1]);
            }
        }

        String require(String name)
        {
            List<String> found = all(name);
            if (found.size() != 1)
            {
                throw new IllegalArgumentException(name + " is required once.");
            }
            return found.get(0);
        }

        List<String> all(String name)
        {
            return this.values.getOrDefault(name, List.of());
        }
    }
}
