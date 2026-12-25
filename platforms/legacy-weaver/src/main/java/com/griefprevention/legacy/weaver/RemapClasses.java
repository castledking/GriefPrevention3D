package com.griefprevention.legacy.weaver;

import net.fabricmc.mappingio.tree.MappingTree;
import net.fabricmc.mappingio.tree.MemoryMappingTree;
import net.fabricmc.tinyremapper.IMappingProvider;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * Rewrites compiled classes, mixin annotations included, from Mojang names to intermediary.
 *
 * <pre>
 * RemapClasses --input classes/ --output classes.jar --classpath minecraft-named.jar [...]
 *     (--names names.tsv | --mojang 1.21.11.txt --intermediary intermediary-1.21.11-v2.jar)
 * </pre>
 */
public final class RemapClasses
{
    private RemapClasses()
    {
    }

    public static void main(String[] args) throws IOException
    {
        PrepareMinecraft.Arguments arguments = new PrepareMinecraft.Arguments(args);
        List<Path> classpath = arguments.all("--classpath").stream().map(Paths::get).toList();
        IMappingProvider names = arguments.all("--names").isEmpty()
                ? reference(Paths.get(arguments.require("--mojang")), Paths.get(arguments.require("--intermediary")))
                : NameTable.read(Paths.get(arguments.require("--names"))).toIntermediary();
        Remapping.remap(Paths.get(arguments.require("--input")), Paths.get(arguments.require("--output")), names, classpath, true);
    }

    private static IMappingProvider reference(Path mojang, Path intermediary) throws IOException
    {
        MemoryMappingTree tree = Mappings.load(mojang, intermediary);
        int named = tree.getNamespaceId(Mappings.NAMED);
        int target = tree.getNamespaceId(Mappings.INTERMEDIARY);
        return acceptor -> {
            for (MappingTree.ClassMapping type : tree.getClasses())
            {
                String owner = type.getName(named);
                if (owner == null || type.getName(target) == null)
                {
                    continue;
                }
                acceptor.acceptClass(owner, type.getName(target));
                for (MappingTree.MethodMapping method : type.getMethods())
                {
                    if (method.getName(named) != null && method.getName(target) != null)
                    {
                        acceptor.acceptMethod(new IMappingProvider.Member(owner, method.getName(named), method.getDesc(named)),
                                method.getName(target));
                    }
                }
                for (MappingTree.FieldMapping field : type.getFields())
                {
                    if (field.getName(named) != null && field.getName(target) != null)
                    {
                        acceptor.acceptField(new IMappingProvider.Member(owner, field.getName(named), field.getDesc(named)),
                                field.getName(target));
                    }
                }
            }
        };
    }
}
