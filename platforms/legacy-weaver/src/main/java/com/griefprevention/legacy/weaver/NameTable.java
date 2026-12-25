package com.griefprevention.legacy.weaver;

import net.fabricmc.tinyremapper.IMappingProvider;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * One release's named-to-intermediary table, as written next to its prepared jar.
 *
 * <p>A plain tab-separated file: {@code c named intermediary}, {@code m owner name desc intermediary}
 * and {@code f owner name desc intermediary}, with owners and descriptors in named form.
 */
final class NameTable
{
    record Member(String owner, String name, String desc, String intermediary)
    {
    }

    final Map<String, String> classes = new HashMap<>();
    final List<Member> methods = new ArrayList<>();
    final List<Member> fields = new ArrayList<>();

    static NameTable read(Path file) throws IOException
    {
        NameTable table = new NameTable();
        try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8))
        {
            for (String line = reader.readLine(); line != null; line = reader.readLine())
            {
                String[] parts = line.split("\t");
                switch (parts[0])
                {
                    case "c" -> table.classes.put(parts[1], parts[2]);
                    case "m" -> table.methods.add(new Member(parts[1], parts[2], parts[3], parts[4]));
                    case "f" -> table.fields.add(new Member(parts[1], parts[2], parts[3], parts[4]));
                    default -> throw new IOException("Unreadable line in " + file + ": " + line);
                }
            }
        }
        return table;
    }

    void write(Path file) throws IOException
    {
        try (BufferedWriter writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8))
        {
            for (Map.Entry<String, String> entry : this.classes.entrySet())
            {
                writer.write("c\t" + entry.getKey() + "\t" + entry.getValue() + "\n");
            }
            for (Member method : this.methods)
            {
                writer.write("m\t" + method.owner + "\t" + method.name + "\t" + method.desc + "\t" + method.intermediary + "\n");
            }
            for (Member field : this.fields)
            {
                writer.write("f\t" + field.owner + "\t" + field.name + "\t" + field.desc + "\t" + field.intermediary + "\n");
            }
        }
    }

    IMappingProvider toIntermediary()
    {
        return acceptor -> {
            this.classes.forEach(acceptor::acceptClass);
            for (Member method : this.methods)
            {
                acceptor.acceptMethod(new IMappingProvider.Member(method.owner, method.name, method.desc), method.intermediary);
            }
            for (Member field : this.fields)
            {
                acceptor.acceptField(new IMappingProvider.Member(field.owner, field.name, field.desc), field.intermediary);
            }
        };
    }

    IMappingProvider fromIntermediary()
    {
        return acceptor -> {
            this.classes.forEach((named, intermediary) -> acceptor.acceptClass(intermediary, named));
            for (Member method : this.methods)
            {
                acceptor.acceptMethod(new IMappingProvider.Member(
                        mapClass(method.owner), method.intermediary, mapDescriptor(method.desc)), method.name);
            }
            for (Member field : this.fields)
            {
                acceptor.acceptField(new IMappingProvider.Member(
                        mapClass(field.owner), field.intermediary, mapDescriptor(field.desc)), field.name);
            }
        };
    }

    String mapClass(String named)
    {
        return this.classes.getOrDefault(named, named);
    }

    String mapDescriptor(String descriptor)
    {
        return mapDescriptor(descriptor, this::mapClass);
    }

    static String mapDescriptor(String descriptor, Map<String, String> classes)
    {
        return mapDescriptor(descriptor, name -> classes.getOrDefault(name, name));
    }

    static String mapDescriptor(String descriptor, UnaryOperator<String> classes)
    {
        StringBuilder result = new StringBuilder(descriptor.length());
        int index = 0;
        while (index < descriptor.length())
        {
            char character = descriptor.charAt(index);
            result.append(character);
            index++;
            if (character == 'L')
            {
                int end = descriptor.indexOf(';', index);
                String name = descriptor.substring(index, end);
                result.append(classes.apply(name)).append(';');
                index = end + 1;
            }
        }
        return result.toString();
    }
}
