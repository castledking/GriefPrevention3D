package com.griefprevention.legacy.weaver;

import net.fabricmc.mappingio.tree.MappingTree;
import net.fabricmc.mappingio.tree.MemoryMappingTree;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Gives a woven adapter Mojang's names, which NeoForge runs Minecraft under, in place of Fabric's.
 *
 * <p>Mojang renames things between releases. A class in a {@code before<release>} package gets the
 * names of the last release it serves, every other class those of the last release of all. A name that
 * changed under a class serving both sides fails the linkage check, and is given a shim of its own.
 *
 * <pre>
 * NameForReleases --input woven.jar --output adapter.jar
 *     --release 1.20.4 --mojang 1.20.4-server.txt --intermediary intermediary-1.20.4-v2.jar
 *     --release 1.21.1 --mojang 1.21.1-server.txt --intermediary intermediary-1.21.1-v2.jar
 * </pre>
 */
public final class NameForReleases
{
    private static final Pattern INTERMEDIARY =
            Pattern.compile("net/minecraft/(?:class_[0-9]+(?:\\$class_[0-9]+)*)|(?:method|field|comp)_[0-9]+");

    private static final String MIXIN_EXTRAS = "Lcom/llamalad7/mixinextras/injector/";
    private static final String GROUP = "Lorg/spongepowered/asm/mixin/injection/Group;";

    private NameForReleases()
    {
    }

    public static void main(String[] args) throws IOException
    {
        PrepareMinecraft.Arguments arguments = new PrepareMinecraft.Arguments(args);
        List<String> releases = arguments.all("--release");
        List<String> mojang = arguments.all("--mojang");
        List<String> intermediary = arguments.all("--intermediary");
        TreeMap<Integer, Names> names = new TreeMap<>();
        for (int i = 0; i < releases.size(); i++)
        {
            names.put(Release.number(releases.get(i)), Names.of(Mappings.load(
                    Paths.get(mojang.get(i)), Paths.get(intermediary.get(i)))));
        }

        Map<String, byte[]> written = new TreeMap<>();
        Path input = Paths.get(arguments.require("--input"));
        try (ZipFile zip = new ZipFile(input.toFile()))
        {
            for (ZipEntry entry : zip.stream().toList())
            {
                byte[] bytes;
                try (InputStream stream = zip.getInputStream(entry))
                {
                    bytes = stream.readAllBytes();
                }
                if (entry.getName().endsWith(".class"))
                {
                    Map.Entry<Integer, Names> last = names.lowerEntry(Release.Bounds.of(entry.getName()).before());
                    if (last == null)
                    {
                        throw new IllegalStateException(entry.getName() + " serves none of " + releases + ".");
                    }
                    bytes = rename(bytes, last.getValue());
                }
                written.put(entry.getName(), bytes);
            }
        }
        LegacyWeaver.write(Paths.get(arguments.require("--output")), written);
        System.out.println("Named " + input.getFileName() + " for " + releases + ".");
    }

    private static byte[] rename(byte[] bytes, Names names)
    {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(new ClassRemapper(node, names), 0);
        renameStrings(node.visibleAnnotations, names);
        renameStrings(node.invisibleAnnotations, names);
        for (FieldNode field : node.fields)
        {
            renameStrings(field.visibleAnnotations, names);
            renameStrings(field.invisibleAnnotations, names);
        }
        for (MethodNode method : node.methods)
        {
            ungroup(method);
            renameStrings(method.visibleAnnotations, names);
            renameStrings(method.invisibleAnnotations, names);
        }
        ClassWriter writer = new ClassWriter(0);
        node.accept(writer);
        return writer.toByteArray();
    }

    /**
     * The MixinExtras of NeoForge 20.2 and 20.3 applies its injectors only after Mixin has counted how
     * many of a {@code @Group} did, and so every such group fails. Its members are optional on their
     * own, which leaves the checks of the build to tell when none applies.
     */
    static void ungroup(MethodNode method)
    {
        // @Group itself is not kept for the runtime to see, the injectors are.
        if (method.visibleAnnotations != null && method.invisibleAnnotations != null
                && method.visibleAnnotations.stream().anyMatch(annotation -> annotation.desc.startsWith(MIXIN_EXTRAS)))
        {
            method.invisibleAnnotations.removeIf(annotation -> annotation.desc.equals(GROUP));
        }
    }

    /** Mixins name what they target in strings. */
    private static void renameStrings(List<AnnotationNode> annotations, Names names)
    {
        if (annotations != null)
        {
            annotations.forEach(annotation -> rename(annotation, names));
        }
    }

    private static Object rename(Object value, Names names)
    {
        if (value instanceof AnnotationNode annotation && annotation.values != null)
        {
            for (int i = 1; i < annotation.values.size(); i += 2)
            {
                annotation.values.set(i, rename(annotation.values.get(i), names));
            }
        }
        else if (value instanceof List<?> list)
        {
            List<Object> renamed = new ArrayList<>();
            list.forEach(element -> renamed.add(rename(element, names)));
            return renamed;
        }
        else if (value instanceof String text)
        {
            return INTERMEDIARY.matcher(text).replaceAll(match -> Matcher.quoteReplacement(names.lookUp(match.group())));
        }
        return value;
    }

    /** One release's names. Fabric's member names are unique, so they need no owner. */
    private static final class Names extends Remapper
    {
        private final Map<String, String> names = new HashMap<>();

        private Names()
        {
            super(Opcodes.ASM9);
        }

        private static Names of(MemoryMappingTree tree)
        {
            Names result = new Names();
            for (MappingTree.ClassMapping type : tree.getClasses())
            {
                result.add(type, tree);
                type.getMethods().forEach(method -> result.add(method, tree));
                type.getFields().forEach(field -> result.add(field, tree));
            }
            return result;
        }

        private void add(MappingTree.ElementMapping element, MappingTree tree)
        {
            String intermediary = Mappings.name(element, tree, Mappings.INTERMEDIARY);
            String named = Mappings.name(element, tree, Mappings.NAMED);
            if (intermediary != null && named != null)
            {
                this.names.put(intermediary, named);
            }
        }

        private String lookUp(String name)
        {
            return this.names.getOrDefault(name, name);
        }

        @Override
        public String map(String internalName)
        {
            return lookUp(internalName);
        }

        @Override
        public String mapMethodName(String owner, String name, String descriptor)
        {
            return Mappings.isUniqueMember(name) ? lookUp(name) : name;
        }

        @Override
        public String mapFieldName(String owner, String name, String descriptor)
        {
            return Mappings.isUniqueMember(name) ? lookUp(name) : name;
        }

        @Override
        public String mapInvokeDynamicMethodName(String name, String descriptor)
        {
            return Mappings.isUniqueMember(name) ? lookUp(name) : name;
        }

        @Override
        public String mapRecordComponentName(String owner, String name, String descriptor)
        {
            return Mappings.isUniqueMember(name) ? lookUp(name) : name;
        }
    }
}
