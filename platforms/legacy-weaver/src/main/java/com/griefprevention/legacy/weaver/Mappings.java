package com.griefprevention.legacy.weaver;

import net.fabricmc.mappingio.MappingReader;
import net.fabricmc.mappingio.adapter.MappingSourceNsSwitch;
import net.fabricmc.mappingio.format.MappingFormat;
import net.fabricmc.mappingio.format.proguard.ProGuardFileReader;
import net.fabricmc.mappingio.tree.MappingTree;
import net.fabricmc.mappingio.tree.MemoryMappingTree;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Loads one release's names in the official (obfuscated), intermediary and named (Mojang) namespaces. */
final class Mappings
{
    static final String OFFICIAL = "official";
    static final String INTERMEDIARY = "intermediary";
    static final String NAMED = "named";

    private Mappings()
    {
    }

    static MemoryMappingTree load(Path mojang, Path intermediaryJar) throws IOException
    {
        MemoryMappingTree tree = new MemoryMappingTree();
        try (ZipFile jar = new ZipFile(intermediaryJar.toFile()))
        {
            ZipEntry entry = jar.getEntry("mappings/mappings.tiny");
            if (entry == null)
            {
                throw new IOException(intermediaryJar + " has no mappings/mappings.tiny.");
            }
            try (Reader reader = new InputStreamReader(jar.getInputStream(entry), StandardCharsets.UTF_8))
            {
                MappingReader.read(reader, MappingFormat.TINY_2_FILE, tree);
            }
        }

        // Mojang's files map named to official; flip them onto the official names the tree shares.
        MemoryMappingTree named = new MemoryMappingTree();
        try (Reader reader = Files.newBufferedReader(mojang, StandardCharsets.UTF_8))
        {
            ProGuardFileReader.read(reader, NAMED, OFFICIAL, named);
        }
        named.accept(new MappingSourceNsSwitch(tree, OFFICIAL));
        return tree;
    }

    static String name(MappingTree.ElementMapping element, MappingTree tree, String namespace)
    {
        return element.getName(tree.getNamespaceId(namespace));
    }

    /** @return whether an intermediary member name identifies one member across every class and release */
    static boolean isUniqueMember(String intermediaryName)
    {
        return intermediaryName != null
                && (intermediaryName.startsWith("method_") || intermediaryName.startsWith("field_")
                || intermediaryName.startsWith("comp_"));
    }
}
