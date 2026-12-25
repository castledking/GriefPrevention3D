package com.griefprevention.compat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * For the boot checks: has the JVM verify every class of the adapter that is running. It otherwise
 * does that when a class is first used, so one that cannot work here would go unnoticed.
 */
public final class AdapterCheck
{
    /** Only used where they are found: other mods, and an event NeoForge 26.2 merged into another. */
    private static final List<String> OPTIONAL = Arrays.asList(
            "net/luckperms/",
            "com/reazip/",
            "net/neoforged/neoforge/event/entity/player/PlayerInteractEvent$EntityInteractSpecific"
    );

    private AdapterCheck()
    {
    }

    /**
     * @param anchor a class from the jar to look in
     * @param packageName the adapter's package; what is in {@code mixin} packages is left to Mixin
     * @param otherPackages packages of other adapters, which are skipped where they are inside this one
     * @param release the running release's {@link ReleaseBounds#number}
     * @return how many classes were verified
     */
    public static int verify(Class<?> anchor, String packageName, Collection<String> otherPackages, int release)
    {
        String prefix = path(packageName);
        List<String> nested = otherPackages.stream().map(AdapterCheck::path)
                .filter(other -> other.startsWith(prefix)).collect(Collectors.toList());
        int verified = 0;
        for (String entry : entries(anchor))
        {
            if (!entry.startsWith(prefix) || !entry.endsWith(".class") || entry.contains("/mixin/")
                    || !ReleaseBounds.serves(entry, release)
                    || nested.stream().anyMatch(entry::startsWith))
            {
                continue;
            }
            String name = entry.substring(0, entry.length() - ".class".length()).replace('/', '.');
            try
            {
                // Listing the members links the class, which verifies it, without running any of it.
                Class.forName(name, false, anchor.getClassLoader()).getDeclaredMethods();
                verified++;
            }
            catch (ClassNotFoundException | LinkageError problem)
            {
                String missing = String.valueOf(problem.getMessage());
                // FastStats is only started on Java 17.
                boolean optional = OPTIONAL.stream().anyMatch(missing::contains)
                        || problem instanceof UnsupportedClassVersionError && missing.contains("dev/faststats/");
                if (!optional)
                {
                    throw new IllegalStateException(name + " cannot run on this release.", problem);
                }
            }
        }
        if (verified == 0)
        {
            throw new IllegalStateException("Found no classes in " + packageName + ".");
        }
        return verified;
    }

    private static String path(String packageName)
    {
        return packageName.replace('.', '/') + "/";
    }

    private static List<String> entries(Class<?> anchor)
    {
        try
        {
            Path source = Paths.get(anchor.getProtectionDomain().getCodeSource().getLocation().toURI());
            if (Files.isRegularFile(source))
            {
                try (ZipFile jar = new ZipFile(source.toFile()))
                {
                    List<String> names = new ArrayList<>();
                    for (ZipEntry entry : Collections.list(jar.entries()))
                    {
                        names.add(entry.getName());
                    }
                    return names;
                }
            }
            try (Stream<Path> files = Files.walk(source))
            {
                return files.map(file -> source.relativize(file).toString().replace('\\', '/')).collect(Collectors.toList());
            }
        }
        catch (IOException | java.net.URISyntaxException problem)
        {
            throw new IllegalStateException("Could not list the classes next to " + anchor.getName() + ".", problem);
        }
    }
}
