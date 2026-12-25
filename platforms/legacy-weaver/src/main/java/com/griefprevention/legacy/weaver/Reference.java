package com.griefprevention.legacy.weaver;

import net.fabricmc.mappingio.tree.MappingTree;
import net.fabricmc.mappingio.tree.MemoryMappingTree;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 1.21.11's Mojang names and the intermediary names behind them. */
final class Reference
{
    record Member(String intermediary, String desc)
    {
    }

    private final Map<String, String> toIntermediary = new HashMap<>();
    private final Map<String, String> toNamed = new HashMap<>();
    private final Map<String, String> memberNames = new HashMap<>();
    private final Map<String, Map<String, List<Member>>> methods = new HashMap<>();
    private final Map<String, Map<String, List<Member>>> fields = new HashMap<>();

    static Reference load(Path mojang, Path intermediary) throws IOException
    {
        MemoryMappingTree tree = Mappings.load(mojang, intermediary);
        Reference reference = new Reference();
        for (MappingTree.ClassMapping type : tree.getClasses())
        {
            String named = Mappings.name(type, tree, Mappings.NAMED);
            String stable = Mappings.name(type, tree, Mappings.INTERMEDIARY);
            if (named == null)
            {
                continue;
            }
            stable = stable == null ? named : stable;
            reference.toIntermediary.put(named, stable);
            reference.toNamed.put(stable, named);
            collect(type.getMethods(), tree, reference.methods.computeIfAbsent(named, ignored -> new HashMap<>()), reference);
            collect(type.getFields(), tree, reference.fields.computeIfAbsent(named, ignored -> new HashMap<>()), reference);
        }
        return reference;
    }

    private static void collect(
            Iterable<? extends MappingTree.MemberMapping> members,
            MappingTree tree,
            Map<String, List<Member>> into,
            Reference reference)
    {
        for (MappingTree.MemberMapping member : members)
        {
            String named = Mappings.name(member, tree, Mappings.NAMED);
            String stable = Mappings.name(member, tree, Mappings.INTERMEDIARY);
            if (named == null || stable == null)
            {
                continue;
            }
            into.computeIfAbsent(named, ignored -> new ArrayList<>())
                    .add(new Member(stable, member.getDesc(tree.getNamespaceId(Mappings.INTERMEDIARY))));
            if (Mappings.isUniqueMember(stable))
            {
                reference.memberNames.put(stable, named);
            }
        }
    }

    String classToIntermediary(String named)
    {
        return this.toIntermediary.getOrDefault(named, named);
    }

    String classToNamed(String intermediary)
    {
        return this.toNamed.getOrDefault(intermediary, intermediary);
    }

    String memberName(String intermediary)
    {
        return this.memberNames.getOrDefault(intermediary, intermediary);
    }

    /** @return the class's own methods with that name, or null if the class is not Minecraft's */
    List<Member> methods(String owner, String name)
    {
        Map<String, List<Member>> declared = this.methods.get(owner);
        return declared == null ? null : declared.getOrDefault(name, List.of());
    }

    List<Member> fields(String owner, String name)
    {
        Map<String, List<Member>> declared = this.fields.get(owner);
        return declared == null ? null : declared.getOrDefault(name, List.of());
    }
}
