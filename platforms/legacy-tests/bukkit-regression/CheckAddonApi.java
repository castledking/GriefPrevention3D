import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.reflect.Modifier;
import java.util.Set;
import java.util.TreeSet;
import java.util.jar.JarFile;
import java.util.regex.Pattern;

/**
 * Compare compiled Bukkit declarations without loading either plugin or a server.
 * Run as a standalone source file with JDK 25. See the adjacent README.
 */
final class CheckAddonApi {
    // A Universal baseline also contains non-Bukkit adapters and relocated libraries.
    private static final Pattern BUKKIT = Pattern.compile(
            "(?:me/ryanhamshire/GriefPrevention/|com/griefprevention/(?!(?:fabric|neoforge|internal|forge|legacy|core)/)).+\\.class");
    private static final String CLAIM = "me/ryanhamshire/GriefPrevention/Claim";

    public static void main(String[] args) throws IOException {
        if (args.length != 2) {
            throw new IllegalArgumentException("Expected a baseline JAR and a candidate JAR");
        }
        Set<String> missing = declarations(args[0]);
        missing.removeAll(declarations(args[1]));
        if (!missing.isEmpty()) {
            missing.forEach(System.err::println);
            throw new IllegalStateException(missing.size() + " changed or missing Bukkit declarations");
        }
        System.out.println("PASS All baseline Bukkit declarations retained");
    }

    private static Set<String> declarations(String path) throws IOException {
        Set<String> entries = new TreeSet<>();
        int classes = 0;
        ClassFile reader = ClassFile.of();
        try (JarFile jar = new JarFile(path)) {
            if (jar.getJarEntry(CLAIM + ".class") == null) {
                throw new IllegalArgumentException("Missing Bukkit Claim class in " + path);
            }
            var files = jar.entries();
            while (files.hasMoreElements()) {
                var file = files.nextElement();
                if (!BUKKIT.matcher(file.getName()).matches()) continue;
                try (var stream = jar.getInputStream(file)) {
                    var type = reader.parse(stream.readAllBytes());
                    if (!Modifier.isPublic(type.flags().flagsMask())) continue;
                    String owner = type.thisClass().asInternalName();
                    classes++;
                    entries.add("class " + owner + " " + type.flags().flagsMask() + " "
                            + type.superclass().map(c -> c.asInternalName()).orElse("") + " "
                            + type.interfaces().stream().map(c -> c.asInternalName()).sorted().toList());
                    // Descriptors include field and return types. Reflection by method name
                    // and arguments alone would miss these changes in an already-built addon.
                    for (var field : type.fields()) {
                        int flags = field.flags().flagsMask();
                        if (visible(flags)) {
                            entries.add("field " + owner + "." + field.fieldName().stringValue()
                                    + " " + field.fieldType().stringValue() + " " + flags);
                        }
                    }
                    for (var method : type.methods()) {
                        int flags = method.flags().flagsMask();
                        if (visible(flags)) {
                            entries.add("method " + owner + "." + method.methodName().stringValue()
                                    + " " + method.methodType().stringValue() + " " + flags);
                        }
                    }
                }
            }
        }
        System.out.printf("%s  %d classes, %d members%n", path, classes, entries.size() - classes);
        return entries;
    }

    private static boolean visible(int flags) {
        return Modifier.isPublic(flags) || Modifier.isProtected(flags);
    }
}
