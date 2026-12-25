package com.griefprevention.legacy.weaver;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Turns the shared adapter, written against Minecraft 1.21.11, into one for a range of older releases.
 *
 * <p>The input is the shared code under Fabric's intermediary names, which do not change between
 * releases, so most of it already links on an old one. The rest is supplied by shims: static methods
 * in {@code legacy.before<release>} packages that do on releases before that one what a member of
 * 1.21.11 does today. Every use of such a member is pointed at its shim. Where the adapter serves
 * releases on both sides of the change, a generated dispatcher picks the shim or the real member by the
 * running release, and the real member is only ever named inside a {@code legacy.since<release>} class,
 * so nothing an old release lacks is loaded there. The linkage check reads the same package names, so
 * it proves each class on exactly the releases that can run it.
 *
 * <p>The annotations a shim class carries say what it stands in for; they are documented in
 * {@code platforms/legacy-adapters}. Nothing else about the shared code changes.
 *
 * <pre>
 * LegacyWeaver --base shared.jar --shims before1_15.jar [--shims ...]
 *     --reference-mojang 1.21.11.txt --reference-intermediary intermediary-1.21.11-v2.jar
 *     --from 1.18.2 --to 1.21.1 --package com/griefprevention/fabric/mc1_18_2
 *     --mixins griefprevention3d.mixins.json --mixins-output griefprevention3d-mc1_18_2.mixins.json
 *     --output adapter.jar
 * </pre>
 */
public final class LegacyWeaver
{
    private static final String ROOT = "com/griefprevention/fabric/";
    private static final String BOOTSTRAP = ROOT + "bootstrap/";
    private static final String MIXINS = ROOT + "mixin/";
    private static final String LEGACY = ROOT + "legacy/";
    private static final String VERSION = LEGACY + "LegacyVersion";
    private static final String ANNOTATIONS = "L" + LEGACY + "annotation/";
    private static final String SHIM_FOR = ANNOTATIONS + "ShimFor;";
    private static final String TAKES_PLACE = ANNOTATIONS + "TakesPlaceOf;";
    private static final String STATIC = ANNOTATIONS + "Static;";
    private static final String FIELD = ANNOTATIONS + "Field;";
    private static final String CONSTRUCTOR = ANNOTATIONS + "Constructor;";
    private static final String CONSTANTS = ANNOTATIONS + "Constants;";
    private static final String INSTANCE_OF = ANNOTATIONS + "InstanceOf;";
    private static final String ABSENT = ANNOTATIONS + "Absent;";
    private static final String WAS_INTERFACE = ANNOTATIONS + "WasInterface;";
    private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final String OBJECT = "java/lang/Object";

    private final Reference reference;
    private final int from;
    private final int to;
    private final String targetPackage;

    private final Map<String, ClassNode> classes = new TreeMap<>();
    private final Set<String> shimClasses = new HashSet<>();
    /** Shims by the member they stand in for, each list ordered by the release that ends its use. */
    private final Map<String, List<Shim>> shims = new HashMap<>();
    private final Map<String, List<Shim>> constants = new HashMap<>();
    private final Map<String, List<Shim>> instanceOf = new HashMap<>();
    /** Classes some release in the range lacks, with the supertype values of that class are held as. */
    private final Map<String, Absence> absent = new HashMap<>();
    private final Map<String, String> replaced = new HashMap<>();
    /** Types that were interfaces before a release, by that release. */
    private final Map<String, Integer> wasInterface = new HashMap<>();
    private final Map<String, String> relocated = new HashMap<>();

    private final Map<String, ClassNode> generated = new LinkedHashMap<>();
    private final Map<String, Call> resolved = new HashMap<>();
    private final Set<String> unavailable = new TreeSet<>();

    private record Absence(int before, String heldAs)
    {
    }

    /** A static member to call or read in place of an instruction. */
    private record Call(String owner, String name, String desc, boolean field)
    {
    }

    /** One shim: {@code method} of {@code owner} serves releases before {@code before}. */
    private record Shim(int before, String owner, String method, String desc, Set<String> only)
    {
    }

    /** A use of a member, as the shared code spells it. */
    private record Use(int opcode, String owner, String name, String desc, boolean itf)
    {
        boolean isField()
        {
            return this.opcode >= Opcodes.GETSTATIC && this.opcode <= Opcodes.PUTFIELD;
        }

        boolean isConstructor()
        {
            return "<init>".equals(this.name);
        }

        boolean hasReceiver()
        {
            return this.opcode != Opcodes.INVOKESTATIC && this.opcode != Opcodes.GETSTATIC && !isConstructor();
        }
    }

    private LegacyWeaver(Reference reference, int from, int to, String targetPackage)
    {
        this.reference = reference;
        this.from = from;
        this.to = to;
        this.targetPackage = targetPackage;
    }

    public static void main(String[] args) throws IOException
    {
        PrepareMinecraft.Arguments arguments = new PrepareMinecraft.Arguments(args);
        LegacyWeaver weaver = new LegacyWeaver(
                Reference.load(Paths.get(arguments.require("--reference-mojang")),
                        Paths.get(arguments.require("--reference-intermediary"))),
                Release.number(arguments.require("--from")),
                Release.number(arguments.require("--to")),
                arguments.require("--package") + "/");
        weaver.readBase(Paths.get(arguments.require("--base")));
        for (String shims : arguments.all("--shims"))
        {
            weaver.readShims(Paths.get(shims));
        }
        JsonObject mixins = JsonParser.parseString(
                Files.readString(Paths.get(arguments.require("--mixins")))).getAsJsonObject();
        weaver.weave(mixins, arguments.require("--mixins-output"), Paths.get(arguments.require("--output")));
    }

    private void readBase(Path jar) throws IOException
    {
        read(jar, false);
    }

    private void readShims(Path jar) throws IOException
    {
        read(jar, true);
    }

    /** Reads the mod's classes from a jar or a directory of compiled classes. */
    private void read(Path source, boolean shim) throws IOException
    {
        if (Files.isDirectory(source))
        {
            List<Path> files;
            try (Stream<Path> walk = Files.walk(source))
            {
                files = walk.filter(Files::isRegularFile).sorted().toList();
            }
            for (Path file : files)
            {
                read(source.relativize(file).toString().replace('\\', '/'), Files.readAllBytes(file), shim);
            }
            return;
        }
        try (ZipFile zip = new ZipFile(source.toFile()))
        {
            for (ZipEntry entry : zip.stream().toList())
            {
                if (!entry.isDirectory())
                {
                    try (InputStream input = zip.getInputStream(entry))
                    {
                        read(entry.getName(), input.readAllBytes(), shim);
                    }
                }
            }
        }
    }

    private void read(String name, byte[] bytes, boolean shim)
    {
        if (!name.endsWith(".class") || !name.startsWith(ROOT) || name.startsWith(BOOTSTRAP)
                || name.startsWith(LEGACY + "annotation/"))
        {
            return;
        }
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, ClassReader.EXPAND_FRAMES);
        if (shim)
        {
            if (!Release.Bounds.of(node.name).overlaps(this.from, this.to))
            {
                return;
            }
            this.shimClasses.add(node.name);
        }
        if (this.classes.put(node.name, node) != null)
        {
            throw new IllegalStateException("Two classes are named " + node.name + ".");
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Shim index
    // ---------------------------------------------------------------------------------------------

    private void index()
    {
        // What types stand for has to be known before any descriptor can be compared.
        for (ClassNode node : shimNodes())
        {
            int before = Release.Bounds.of(node.name).before();
            for (String entry : strings(annotation(node.invisibleAnnotations, ABSENT)))
            {
                String[] parts = entry.split(" as ");
                String type = this.reference.classToIntermediary(parts[0].replace('.', '/'));
                String heldAs = parts.length == 1 ? OBJECT : this.reference.classToIntermediary(parts[1].replace('.', '/'));
                Absence earlier = this.absent.get(type);
                if (earlier == null || earlier.before < before)
                {
                    this.absent.put(type, new Absence(before, heldAs));
                }
            }
            for (String entry : strings(annotation(node.invisibleAnnotations, WAS_INTERFACE)))
            {
                this.wasInterface.put(this.reference.classToIntermediary(entry.replace('.', '/')), before);
            }
            AnnotationNode place = annotation(node.invisibleAnnotations, TAKES_PLACE);
            if (place != null)
            {
                if (before <= this.to)
                {
                    throw new IllegalStateException(node.name + " cannot take a class's place on only some releases.");
                }
                this.replaced.put(this.reference.classToIntermediary(string(place).replace('.', '/')), node.name);
            }
        }
        for (ClassNode node : shimNodes())
        {
            indexMembers(node, Release.Bounds.of(node.name).before());
        }
        Comparator<Shim> order = Comparator.comparingInt(Shim::before);
        for (Map<String, List<Shim>> index : List.of(this.shims, this.constants, this.instanceOf))
        {
            index.values().forEach(list -> list.sort(order));
        }
        this.shims.values().forEach(this::dropUnreachable);
        this.instanceOf.values().forEach(this::dropUnreachable);
    }

    /** Once a shim serves every release left in the range, the ones for later changes never run. */
    private void dropUnreachable(List<Shim> chain)
    {
        for (int i = 0; i < chain.size(); i++)
        {
            if (chain.get(i).before > this.to)
            {
                chain.subList(i + 1, chain.size()).clear();
            }
        }
    }

    private void indexMembers(ClassNode node, int before)
    {
        AnnotationNode shimFor = annotation(node.invisibleAnnotations, SHIM_FOR);
        if (shimFor == null)
        {
            return;
        }
        String named = string(shimFor).replace('.', '/');
        boolean allStatic = annotation(node.invisibleAnnotations, STATIC) != null;
        String owner = this.reference.classToIntermediary(named);
        for (MethodNode method : node.methods)
        {
            if ((method.access & Opcodes.ACC_STATIC) == 0 || (method.access & (Opcodes.ACC_SYNTHETIC | Opcodes.ACC_PRIVATE)) != 0
                    || method.name.startsWith("<"))
            {
                continue;
            }
            Shim shim = new Shim(before, node.name, method.name, method.desc, Set.of());
            AnnotationNode constantNames = annotation(method.invisibleAnnotations, CONSTANTS);
            if (constantNames != null)
            {
                this.constants.computeIfAbsent(owner, ignored -> new ArrayList<>())
                        .add(new Shim(before, node.name, method.name, method.desc, new HashSet<>(strings(constantNames))));
                continue;
            }
            if (annotation(method.invisibleAnnotations, INSTANCE_OF) != null)
            {
                this.instanceOf.computeIfAbsent(owner, ignored -> new ArrayList<>()).add(shim);
                continue;
            }

            boolean field = annotation(method.invisibleAnnotations, FIELD) != null;
            boolean constructor = annotation(method.invisibleAnnotations, CONSTRUCTOR) != null;
            boolean receiver = !constructor && !allStatic && annotation(method.invisibleAnnotations, STATIC) == null
                    && !(field && Type.getArgumentTypes(method.desc).length == 0);
            String desc = receiver ? withoutFirstArgument(method.desc) : method.desc;
            String key;
            if (constructor)
            {
                key = memberKey(owner, "<init>", "(" + argumentsOf(desc) + ")V", false);
            }
            else if (field)
            {
                String type = Type.getReturnType(desc).getDescriptor();
                key = memberKey(owner, fieldName(named, method.name, type, node.name), type, true);
            }
            else
            {
                key = memberKey(owner, methodName(named, method.name, desc, node.name), desc, false);
            }
            List<Shim> chain = this.shims.computeIfAbsent(key, ignored -> new ArrayList<>());
            for (Shim other : chain)
            {
                if (other.before == before)
                {
                    throw new IllegalStateException(node.name + "." + method.name + " and " + other.owner + " both stand in for "
                            + key + ".");
                }
            }
            chain.add(shim);
        }
    }

    private String methodName(String ownerNamed, String name, String desc, String where)
    {
        List<Reference.Member> candidates = this.reference.methods(ownerNamed, name);
        if (candidates == null)
        {
            return name;
        }
        for (Reference.Member candidate : candidates)
        {
            if (erase(candidate.desc()).equals(erase(desc)))
            {
                return candidate.intermediary();
            }
        }
        throw new IllegalStateException(where + "." + name + desc + " matches no 1.21.11 member of " + ownerNamed
                + "; found " + candidates + ".");
    }

    private String fieldName(String ownerNamed, String name, String type, String where)
    {
        List<Reference.Member> candidates = this.reference.fields(ownerNamed, name);
        if (candidates == null)
        {
            return name;
        }
        for (Reference.Member candidate : candidates)
        {
            if (erase(candidate.desc()).equals(erase(type)))
            {
                return candidate.intermediary();
            }
        }
        throw new IllegalStateException(where + "." + name + ":" + type + " matches no 1.21.11 field of " + ownerNamed
                + "; found " + candidates + ".");
    }

    /** Intermediary member names are unique, so they identify a member through any subclass. */
    private String memberKey(String owner, String name, String desc, boolean field)
    {
        String prefix = Mappings.isUniqueMember(name) ? "" : owner + ".";
        return (field ? "f " : "m ") + prefix + name + erase(desc);
    }

    // ---------------------------------------------------------------------------------------------
    // Weaving
    // ---------------------------------------------------------------------------------------------

    private void weave(JsonObject mixins, String mixinsOutput, Path output) throws IOException
    {
        index();
        List<String> mixinNames = placeMixins(mixins);
        placeAbsentClasses();

        // Only what the shared code reaches is woven and shipped.
        Deque<String> pending = new ArrayDeque<>();
        Set<String> reached = new LinkedHashSet<>();
        for (ClassNode node : this.classes.values())
        {
            if (!this.shimClasses.contains(node.name) || node.name.startsWith(MIXINS))
            {
                pending.add(node.name);
            }
        }
        Map<String, Set<String>> keptMethods = new HashMap<>();
        Set<String> wovenMethods = new HashSet<>();
        while (!pending.isEmpty())
        {
            String next = pending.pop();
            int separator = next.indexOf(' ');
            String owner = separator < 0 ? next : next.substring(0, separator);
            ClassNode node = this.classes.containsKey(owner) ? this.classes.get(owner) : this.generated.get(owner);
            if (node == null)
            {
                continue;
            }
            boolean methodByMethod = isShimHolder(node) || this.generated.containsKey(owner);
            if (reached.add(owner))
            {
                node.interfaces.forEach(pending::add);
                pending.add(node.superName);
            }
            for (MethodNode method : node.methods)
            {
                String id = method.name + method.desc;
                boolean wanted = !methodByMethod || "<clinit>".equals(method.name)
                        || separator >= 0 && next.substring(separator + 1).equals(id);
                if (!wanted || !wovenMethods.add(owner + " " + id))
                {
                    continue;
                }
                keptMethods.computeIfAbsent(owner, ignored -> new HashSet<>()).add(id);
                if (!this.generated.containsKey(owner))
                {
                    weaveMethod(node, method);
                }
                references(method, pending);
            }
        }

        Map<String, byte[]> written = new TreeMap<>();
        for (String name : reached)
        {
            ClassNode node = this.classes.containsKey(name) ? this.classes.get(name) : this.generated.get(name);
            Set<String> kept = keptMethods.getOrDefault(name, Set.of());
            node.methods.removeIf(method -> !kept.contains(method.name + method.desc));
            boolean verbatim = this.generated.containsKey(name);
            strip(node);
            ClassWriter writer = new ClassWriter(0);
            // Generated classes already name the types they mean; only their package moves.
            node.accept(new ClassRemapper(writer, verbatim ? new Relocator() : new AdapterRemapper(name)));
            written.put(relocate(name) + ".class", writer.toByteArray());
        }

        JsonObject config = mixins.deepCopy();
        config.addProperty("package", relocate(MIXINS + "x").replace('/', '.').replaceAll("\\.x$", ""));
        JsonArray list = new JsonArray();
        mixinNames.forEach(list::add);
        config.add("mixins", list);
        written.put(mixinsOutput, (new GsonBuilder().setPrettyPrinting().create().toJson(config) + "\n")
                .getBytes(StandardCharsets.UTF_8));
        write(output, written);
        System.out.println("Wove " + output.getFileName() + ": " + written.size() + " entries, " + this.shims.size()
                + " shimmed members, " + mixinNames.size() + " mixins.");
        for (String entry : this.unavailable)
        {
            System.out.println("  unavailable: " + entry);
        }
    }

    /**
     * Chooses, for each mixin name, the variants that apply in this range. A variant in a
     * {@code before<release>} package serves the releases before that one, back to where the variant
     * for an earlier release takes over; the shared mixin serves the rest.
     */
    private List<String> placeMixins(JsonObject mixins)
    {
        Map<String, List<ClassNode>> variants = new TreeMap<>();
        for (ClassNode node : shimNodes())
        {
            if (node.name.startsWith(MIXINS) && annotation(node.invisibleAnnotations, MIXIN) != null)
            {
                variants.computeIfAbsent(simpleName(node.name), ignored -> new ArrayList<>()).add(node);
            }
        }
        List<String> names = new ArrayList<>();
        Map<String, Integer> replacedUntil = new HashMap<>();
        for (Map.Entry<String, List<ClassNode>> entry : variants.entrySet())
        {
            entry.getValue().sort(Comparator.comparingInt(node -> Release.Bounds.of(node.name).before()));
            int since = 0;
            for (ClassNode node : entry.getValue())
            {
                Release.Bounds bounds = Release.Bounds.of(node.name);
                placeMixin(node.name, entry.getKey(), Math.max(since, bounds.since()), bounds.before(), names);
                since = bounds.before();
            }
            replacedUntil.put(entry.getKey(), since);
        }
        for (JsonElement element : mixins.getAsJsonArray("mixins"))
        {
            String simple = element.getAsString();
            String type = MIXINS + simple;
            if (!this.classes.containsKey(type))
            {
                throw new IllegalStateException("The shared jar has no mixin " + type + ".");
            }
            Absence absence = this.absent.get(type);
            placeMixin(type, simple, Math.max(replacedUntil.getOrDefault(simple, 0), absence == null ? 0 : absence.before),
                    Integer.MAX_VALUE, names);
        }
        names.sort(Comparator.naturalOrder());
        return names;
    }

    /** Moves a mixin to the package that says which releases it is for, or drops it if there are none. */
    private void placeMixin(String type, String simple, int since, int before, List<String> names)
    {
        if (since > this.to || before <= this.from)
        {
            this.classes.remove(type);
            return;
        }
        String place = (since > this.from ? Release.segment("since", since) + "/" : "")
                + (before <= this.to ? Release.segment("before", before) + "/" : "") + simple;
        this.relocated.put(type, MIXINS + place);
        names.add(place.replace('/', '.'));
    }

    private static String simpleName(String type)
    {
        return type.substring(type.lastIndexOf('/') + 1);
    }

    /** Shared classes some release cannot load move to the package that says so, or are left out. */
    private void placeAbsentClasses()
    {
        for (String name : new ArrayList<>(this.classes.keySet()))
        {
            int nested = name.indexOf('$');
            Absence absence = this.absent.get(nested < 0 ? name : name.substring(0, nested));
            if (absence == null || this.shimClasses.contains(name) || name.startsWith(MIXINS))
            {
                continue;
            }
            if (absence.before > this.to)
            {
                this.classes.remove(name);
            }
            else
            {
                this.relocated.put(name, LEGACY + Release.segment("since", absence.before) + "/" + name.substring(ROOT.length()));
            }
        }
    }

    private void weaveMethod(ClassNode owner, MethodNode method)
    {
        String self = owner.name + "." + method.name + method.desc;
        Deque<TypeInsnNode> allocations = new ArrayDeque<>();
        for (AbstractInsnNode insn : method.instructions.toArray())
        {
            if (insn instanceof TypeInsnNode type)
            {
                if (type.getOpcode() == Opcodes.NEW)
                {
                    allocations.push(type);
                }
                else if (type.getOpcode() == Opcodes.INSTANCEOF && this.absent.containsKey(type.desc))
                {
                    weaveInstanceOf(method, type);
                }
            }
            else if (insn instanceof FieldInsnNode field)
            {
                Call call = resolve(new Use(field.getOpcode(), field.owner, field.name, field.desc, false), self);
                if (call != null)
                {
                    method.instructions.set(insn, instruction(call));
                }
            }
            else if (insn instanceof MethodInsnNode call)
            {
                boolean allocation = "<init>".equals(call.name) && !allocations.isEmpty()
                        && allocations.peek().desc.equals(call.owner);
                TypeInsnNode allocated = allocation ? allocations.pop() : null;
                if ("<init>".equals(call.name) && !allocation)
                {
                    continue;
                }
                Call target = resolve(new Use(call.getOpcode(), call.owner, call.name, call.desc, call.itf), self);
                if (target != null)
                {
                    if (allocated != null)
                    {
                        removeAllocation(method, allocated, self);
                    }
                    method.instructions.set(insn, instruction(target));
                }
            }
            else if (insn instanceof InvokeDynamicInsnNode dynamic)
            {
                for (int i = 0; i < dynamic.bsmArgs.length; i++)
                {
                    if (dynamic.bsmArgs[i] instanceof Handle handle)
                    {
                        Call call = resolve(use(handle), self);
                        if (call != null)
                        {
                            dynamic.bsmArgs[i] = new Handle(call.field ? Opcodes.H_GETSTATIC : Opcodes.H_INVOKESTATIC,
                                    call.owner, call.name, call.desc, false);
                        }
                    }
                }
            }
        }
    }

    private static Use use(Handle handle)
    {
        int opcode = switch (handle.getTag())
        {
            case Opcodes.H_GETFIELD -> Opcodes.GETFIELD;
            case Opcodes.H_GETSTATIC -> Opcodes.GETSTATIC;
            case Opcodes.H_PUTFIELD -> Opcodes.PUTFIELD;
            case Opcodes.H_PUTSTATIC -> Opcodes.PUTSTATIC;
            case Opcodes.H_INVOKESTATIC -> Opcodes.INVOKESTATIC;
            case Opcodes.H_INVOKEINTERFACE -> Opcodes.INVOKEINTERFACE;
            case Opcodes.H_INVOKESPECIAL, Opcodes.H_NEWINVOKESPECIAL -> Opcodes.INVOKESPECIAL;
            default -> Opcodes.INVOKEVIRTUAL;
        };
        return new Use(opcode, handle.getOwner(), handle.getName(), handle.getDesc(), handle.isInterface());
    }

    /** {@code new X(...)} becomes a call, so the uninitialized object and its copy go, frames included. */
    private static void removeAllocation(MethodNode method, TypeInsnNode allocation, String self)
    {
        AbstractInsnNode copy = allocation.getNext();
        if (copy == null || copy.getOpcode() != Opcodes.DUP)
        {
            throw new IllegalStateException("Unexpected allocation of " + allocation.desc + " in " + self + ".");
        }
        Set<Object> labels = new HashSet<>();
        for (AbstractInsnNode insn = allocation.getPrevious(); insn != null && insn.getOpcode() < 0; insn = insn.getPrevious())
        {
            if (insn instanceof LabelNode)
            {
                labels.add(insn);
            }
        }
        for (AbstractInsnNode insn : method.instructions.toArray())
        {
            if (insn instanceof FrameNode frame && frame.stack != null)
            {
                frame.stack = new ArrayList<>(frame.stack);
                frame.stack.removeIf(labels::contains);
            }
        }
        method.instructions.remove(copy);
        method.instructions.remove(allocation);
    }

    private void weaveInstanceOf(MethodNode method, TypeInsnNode insn)
    {
        Absence absence = this.absent.get(insn.desc);
        List<Shim> chain = this.instanceOf.getOrDefault(insn.desc, List.of());
        if (chain.isEmpty() && absence.before > this.to)
        {
            // No release in the range has the class, so nothing is an instance of it.
            method.instructions.insert(insn, new InsnNode(Opcodes.ICONST_0));
            method.instructions.set(insn, new InsnNode(Opcodes.POP));
            return;
        }
        String type = insn.desc;
        // Nothing is an instance of the class where neither it nor a shim exists.
        int first = chain.isEmpty() ? absence.before : Release.Bounds.of(chain.get(0).owner).since();
        if (first > this.from)
        {
            Call never = member(LEGACY + "Dispatch", "never", "(L" + OBJECT + ";)Z", code -> {
                code.visitInsn(Opcodes.ICONST_0);
                code.visitInsn(Opcodes.IRETURN);
            });
            chain = new ArrayList<>(chain);
            chain.add(0, new Shim(first, never.owner, never.name, never.desc, Set.of()));
        }
        List<Shim> links = chain;
        Call call = this.resolved.computeIfAbsent("instanceof " + type, ignored -> dispatcher(
                links, "instanceOf", "(L" + OBJECT + ";)Z", absence.before, code -> {
                    code.visitVarInsn(Opcodes.ALOAD, 0);
                    code.visitTypeInsn(Opcodes.INSTANCEOF, type);
                    code.visitInsn(Opcodes.IRETURN);
                }, false));
        method.instructions.set(insn, instruction(call));
    }

    private static AbstractInsnNode instruction(Call call)
    {
        return call.field ? new FieldInsnNode(Opcodes.GETSTATIC, call.owner, call.name, call.desc)
                : new MethodInsnNode(Opcodes.INVOKESTATIC, call.owner, call.name, call.desc, false);
    }

    /** @return what to use in place of a member, or null to leave the use alone */
    private Call resolve(Use use, String self)
    {
        if (this.replaced.containsKey(use.owner))
        {
            return null;
        }
        List<Shim> chain = this.shims.getOrDefault(memberKey(use.owner, use.name, use.desc, use.isField()), List.of());
        String constant = null;
        if (chain.isEmpty() && use.opcode == Opcodes.GETSTATIC && this.constants.containsKey(use.owner))
        {
            String named = this.reference.memberName(use.name);
            chain = new ArrayList<>();
            for (Shim candidate : this.constants.get(use.owner))
            {
                if ((candidate.only.isEmpty() || candidate.only.contains(named))
                        && Type.getReturnType(erase(candidate.desc)).getDescriptor().equals(erase(use.desc)))
                {
                    chain.add(candidate);
                }
            }
            constant = chain.isEmpty() ? null : named;
        }
        // A shim may use the very member it stands in for, on the releases that have it.
        for (Shim shim : chain)
        {
            if ((shim.owner + "." + shim.method + shim.desc).equals(self))
            {
                return null;
            }
        }

        int since = 0;
        if (this.absent.containsKey(use.owner))
        {
            since = this.absent.get(use.owner).before;
        }
        for (Type type : typesOf(use))
        {
            Absence absence = type.getSort() == Type.OBJECT ? this.absent.get(type.getInternalName()) : null;
            if (absence != null && !use.owner.startsWith(ROOT))
            {
                since = Math.max(since, absence.before);
            }
        }
        // Shared classes erase their own signatures the same way as their callers, so they still match.
        // One that old releases lack is known to its callers only as what it is held as.
        boolean own = use.owner.startsWith(ROOT);
        boolean usesItself = self.startsWith(use.owner + ".");
        if (own && chain.isEmpty() && this.classes.containsKey(use.owner)
                && (usesItself || !this.absent.containsKey(use.owner)))
        {
            return null;
        }
        Integer flipped = this.wasInterface.get(use.owner);
        if (chain.isEmpty() && since == 0 && (flipped == null || flipped <= this.from))
        {
            return null;
        }

        requireNoGap(chain, this.reference.memberName(use.name) + use.desc, since, self);

        String key = use.opcode + " " + use.owner + "." + use.name + use.desc;
        Call known = this.resolved.get(key);
        if (known == null)
        {
            known = buildCall(use, chain, constant, since, flipped);
            this.resolved.put(key, known);
        }
        return known;
    }

    /**
     * Each shim has to exist from where the one before it ends, and the last to where the real member
     * begins. Otherwise a release in between would be sent to code written for a newer one.
     */
    private void requireNoGap(List<Shim> chain, String member, int absentBefore, String self)
    {
        Release.Bounds user = Release.Bounds.of(relocate(self.substring(0, self.indexOf('.'))));
        int covered = Math.max(this.from, user.since());
        int end = Math.min(this.to, user.before() - 1);
        for (Shim shim : chain)
        {
            int starts = Release.Bounds.of(shim.owner).since();
            if (starts > covered && covered <= end)
            {
                throw new IllegalStateException(self + " uses " + member + ", which has no shim from " + covered
                        + " until " + starts + ".");
            }
            covered = Math.max(covered, shim.before);
        }
        if (!chain.isEmpty() && covered < absentBefore && covered <= end)
        {
            throw new IllegalStateException(self + " uses " + member + ", which has no shim from " + covered
                    + " until " + absentBefore + ".");
        }
    }

    private Call buildCall(Use use, List<Shim> chain, String constant, int absentBefore, Integer flipped)
    {
        List<Shim> links = chain;
        if (constant != null)
        {
            links = new ArrayList<>();
            for (Shim shim : chain)
            {
                links.add(constantHolder(shim, use, constant));
            }
        }
        if (use.opcode == Opcodes.PUTFIELD || use.opcode == Opcodes.PUTSTATIC)
        {
            throw new IllegalStateException("Cannot shim a write to " + use.owner + "." + use.name + ".");
        }

        String receiver = !use.hasReceiver() ? "" : links.isEmpty() || constant != null
                ? "L" + heldAs(use.owner) + ";" : Type.getArgumentTypes(links.get(0).desc)[0].getDescriptor();
        String arguments = use.isField() ? "" : argumentsOf(erase(use.desc));
        String returns = use.isConstructor() ? "L" + heldAs(use.owner) + ";"
                : use.isField() ? erase(use.desc) : Type.getReturnType(erase(use.desc)).getDescriptor();
        String desc = "(" + receiver + arguments + ")" + returns;

        int since = absentBefore;
        for (Shim shim : links)
        {
            since = Math.max(since, shim.before);
        }
        if (flipped != null && flipped > this.from && since == 0)
        {
            return flip(use, flipped, desc);
        }
        String label = use.isConstructor() ? "create" : use.name;
        return dispatcher(links, label, desc, since, original(use, desc, use.itf), false);
    }

    /** A type that was an interface before {@code flipped} needs a different call on each side of it. */
    private Call flip(Use use, int flipped, String desc)
    {
        if (flipped > this.to)
        {
            return member(LEGACY + Release.segment("before", flipped) + "/Original", use.name, desc, original(use, desc, true));
        }
        Call before = member(LEGACY + Release.segment("before", flipped) + "/Original", use.name, desc, original(use, desc, true));
        Shim shim = new Shim(flipped, before.owner, before.name, before.desc, Set.of());
        return dispatcher(List.of(shim), use.name, desc, flipped, original(use, desc, false), false);
    }

    private interface Body
    {
        void write(MethodVisitor code);
    }

    private Body original(Use use, String desc, boolean itf)
    {
        return code -> {
            Type[] held = Type.getArgumentTypes(desc);
            List<Type> wanted = new ArrayList<>();
            if (use.hasReceiver())
            {
                wanted.add(Type.getObjectType(use.owner));
            }
            if (!use.isField())
            {
                wanted.addAll(List.of(Type.getArgumentTypes(use.desc)));
            }
            if (use.isConstructor())
            {
                code.visitTypeInsn(Opcodes.NEW, use.owner);
                code.visitInsn(Opcodes.DUP);
            }
            int slot = 0;
            for (int i = 0; i < held.length; i++)
            {
                code.visitVarInsn(held[i].getOpcode(Opcodes.ILOAD), slot);
                if (!held[i].equals(wanted.get(i)))
                {
                    code.visitTypeInsn(Opcodes.CHECKCAST, wanted.get(i).getInternalName());
                }
                slot += held[i].getSize();
            }
            if (use.isField())
            {
                code.visitFieldInsn(use.opcode, use.owner, use.name, use.desc);
            }
            else
            {
                int opcode = use.opcode == Opcodes.INVOKESTATIC || use.isConstructor() ? use.opcode
                        : itf ? Opcodes.INVOKEINTERFACE : Opcodes.INVOKEVIRTUAL;
                code.visitMethodInsn(opcode, use.owner, use.name, use.desc, itf && !use.isConstructor());
            }
            code.visitInsn(Type.getReturnType(desc).getOpcode(Opcodes.IRETURN));
        };
    }

    /**
     * @param since the release every use can go straight to {@code original} from, or 0 if always
     * @return a call that does the right thing on every release in the range
     */
    private Call dispatcher(List<Shim> chain, String label, String desc, int since, Body original, boolean field)
    {
        boolean needsOriginal = since <= this.to;
        if (chain.isEmpty() && !needsOriginal)
        {
            this.unavailable.add(label + desc);
            return member(LEGACY + "Unavailable", label, desc, code -> {
                code.visitTypeInsn(Opcodes.NEW, "java/lang/UnsupportedOperationException");
                code.visitInsn(Opcodes.DUP);
                code.visitLdcInsn(label);
                code.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/UnsupportedOperationException", "<init>",
                        "(Ljava/lang/String;)V", false);
                code.visitInsn(Opcodes.ATHROW);
            });
        }
        if (chain.size() == 1 && !needsOriginal && !chain.get(0).desc.startsWith("="))
        {
            Shim only = chain.get(0);
            return new Call(only.owner, only.method, only.desc, false);
        }
        Call modern = needsOriginal
                ? member(LEGACY + Release.segment("since", since) + "/Original", label, desc, original) : null;
        if (chain.isEmpty())
        {
            // The shared code must not get here on the releases before; the audit is a person's.
            if (since > this.from)
            {
                this.unavailable.add(label + desc + " before " + since);
            }
            return modern;
        }
        return member(LEGACY + "Dispatch", label, desc, code -> {
            for (int i = 0; i < chain.size(); i++)
            {
                Shim shim = chain.get(i);
                boolean last = i == chain.size() - 1 && modern == null;
                Label next = new Label();
                if (!last)
                {
                    code.visitFieldInsn(Opcodes.GETSTATIC, VERSION, "NUMBER", "I");
                    code.visitLdcInsn(shim.before);
                    code.visitJumpInsn(Opcodes.IF_ICMPGE, next);
                }
                forward(code, desc, new Call(shim.owner, shim.method,
                        shim.desc.startsWith("=") ? shim.desc.substring(1) : shim.desc, shim.desc.startsWith("=")));
                if (!last)
                {
                    code.visitLabel(next);
                    code.visitFrame(Opcodes.F_NEW, frameLocals(desc).length, frameLocals(desc), 0, new Object[0]);
                }
            }
            if (modern != null)
            {
                forward(code, desc, modern);
            }
        });
    }

    private void forward(MethodVisitor code, String desc, Call call)
    {
        Type[] held = Type.getArgumentTypes(desc);
        Type[] wanted = call.field ? new Type[0] : Type.getArgumentTypes(erase(call.desc));
        int slot = 0;
        for (int i = 0; i < wanted.length; i++)
        {
            code.visitVarInsn(held[i].getOpcode(Opcodes.ILOAD), slot);
            if (!erase(held[i].getDescriptor()).equals(wanted[i].getDescriptor()) && !wanted[i].getInternalName().equals(OBJECT))
            {
                code.visitTypeInsn(Opcodes.CHECKCAST, wanted[i].getInternalName());
            }
            slot += held[i].getSize();
        }
        if (call.field)
        {
            code.visitFieldInsn(Opcodes.GETSTATIC, call.owner, call.name, erase(call.desc));
        }
        else
        {
            code.visitMethodInsn(Opcodes.INVOKESTATIC, call.owner, call.name, erase(call.desc), false);
        }
        code.visitInsn(Type.getReturnType(desc).getOpcode(Opcodes.IRETURN));
    }

    private Object[] frameLocals(String desc)
    {
        List<Object> locals = new ArrayList<>();
        for (Type type : Type.getArgumentTypes(desc))
        {
            locals.add(switch (type.getSort())
            {
                case Type.BOOLEAN, Type.BYTE, Type.CHAR, Type.SHORT, Type.INT -> Opcodes.INTEGER;
                case Type.FLOAT -> Opcodes.FLOAT;
                case Type.LONG -> Opcodes.LONG;
                case Type.DOUBLE -> Opcodes.DOUBLE;
                default -> type.getInternalName();
            });
        }
        return locals.toArray();
    }

    /** Looks a registry constant up once, by the id its field is named after. */
    private Shim constantHolder(Shim shim, Use use, String named)
    {
        String holder = shim.owner.substring(0, shim.owner.lastIndexOf('/') + 1) + "Constants"
                + this.reference.classToNamed(use.owner).replaceAll(".*[/$]", "");
        String type = erase(use.desc);
        ClassNode node = generatedClass(holder);
        if (node.fields.stream().noneMatch(field -> field.name.equals(named)))
        {
            node.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL, named, type, null, null);
            MethodNode initializer = node.methods.stream().filter(method -> method.name.equals("<clinit>")).findFirst().orElse(null);
            if (initializer == null)
            {
                initializer = (MethodNode) node.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
                initializer.visitInsn(Opcodes.RETURN);
                initializer.visitMaxs(1, 0);
            }
            MethodNode lookup = new MethodNode();
            lookup.visitLdcInsn(named.toLowerCase(Locale.ROOT));
            lookup.visitMethodInsn(Opcodes.INVOKESTATIC, shim.owner, shim.method, erase(shim.desc), false);
            lookup.visitFieldInsn(Opcodes.PUTSTATIC, holder, named, type);
            initializer.instructions.insert(lookup.instructions);
        }
        return new Shim(shim.before, holder, named, "=" + type, Set.of());
    }

    private Call member(String owner, String label, String desc, Body body)
    {
        ClassNode node = generatedClass(owner);
        String name = label.replaceAll("[^A-Za-z0-9_$]", "") + "$" + node.methods.size();
        MethodVisitor code = node.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, name, desc, null, null);
        code.visitCode();
        body.write(code);
        int locals = 0;
        for (Type type : Type.getArgumentTypes(desc))
        {
            locals += type.getSize();
        }
        code.visitMaxs(Math.max(3, locals + 2), locals);
        code.visitEnd();
        return new Call(owner, name, desc, false);
    }

    private ClassNode generatedClass(String name)
    {
        return this.generated.computeIfAbsent(name, ignored -> {
            ClassNode node = new ClassNode();
            node.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER | Opcodes.ACC_SYNTHETIC,
                    name, null, OBJECT, null);
            return node;
        });
    }

    // ---------------------------------------------------------------------------------------------
    // Reachability and output
    // ---------------------------------------------------------------------------------------------

    private boolean isShimHolder(ClassNode node)
    {
        return this.shimClasses.contains(node.name) && annotation(node.invisibleAnnotations, SHIM_FOR) != null;
    }

    private void references(MethodNode method, Deque<String> pending)
    {
        for (AbstractInsnNode insn : method.instructions)
        {
            if (insn instanceof MethodInsnNode call)
            {
                reference(call.owner, call.name + call.desc, pending);
            }
            else if (insn instanceof FieldInsnNode field)
            {
                reference(field.owner, null, pending);
            }
            else if (insn instanceof TypeInsnNode type)
            {
                reference(type.desc, null, pending);
            }
            else if (insn instanceof InvokeDynamicInsnNode dynamic)
            {
                reference(Type.getReturnType(dynamic.desc).getInternalName(), null, pending);
                for (Object argument : dynamic.bsmArgs)
                {
                    if (argument instanceof Handle handle)
                    {
                        reference(handle.getOwner(), handle.getName() + handle.getDesc(), pending);
                    }
                }
            }
            else if (insn instanceof org.objectweb.asm.tree.LdcInsnNode constant && constant.cst instanceof Type type
                    && type.getSort() == Type.OBJECT)
            {
                reference(type.getInternalName(), null, pending);
            }
        }
        for (Type type : Type.getArgumentTypes(method.desc))
        {
            if (type.getSort() == Type.OBJECT)
            {
                reference(type.getInternalName(), null, pending);
            }
        }
    }

    private void reference(String owner, String member, Deque<String> pending)
    {
        String type = this.replaced.getOrDefault(owner, owner);
        if (this.classes.containsKey(type) || this.generated.containsKey(type))
        {
            pending.add(member == null ? type : type + " " + member);
        }
    }

    /**
     * Debugging needs line numbers; local names and nullness annotations are dropped for size. Classes
     * end up in other packages than they were compiled in, so what was visible to a package is public.
     */
    private void strip(ClassNode node)
    {
        node.invisibleAnnotations = withoutTooling(node.invisibleAnnotations);
        // Several of 1.21.11's classes can be one class on an old release, which would then be listed
        // as its own inner class. Only reflection reads these entries, and nothing here is reflected on.
        node.innerClasses.clear();
        node.outerClass = null;
        boolean mixin = node.name.startsWith(MIXINS);
        if (!mixin)
        {
            node.access = published(node.access);
        }
        for (FieldNode field : node.fields)
        {
            field.invisibleAnnotations = withoutTooling(field.invisibleAnnotations);
            field.access = mixin ? field.access : published(field.access);
        }
        for (MethodNode method : node.methods)
        {
            method.localVariables = null;
            method.parameters = null;
            method.invisibleAnnotations = withoutTooling(method.invisibleAnnotations);
            if (method.invisibleParameterAnnotations != null)
            {
                for (int i = 0; i < method.invisibleParameterAnnotations.length; i++)
                {
                    method.invisibleParameterAnnotations[i] = withoutTooling(method.invisibleParameterAnnotations[i]);
                }
            }
            method.access = mixin || "<clinit>".equals(method.name) ? method.access : published(method.access);
        }
    }

    /** Private members stay private; nothing outside the class was using them. */
    private static int published(int access)
    {
        return (access & Opcodes.ACC_PRIVATE) != 0 ? access : access & ~Opcodes.ACC_PROTECTED | Opcodes.ACC_PUBLIC;
    }

    private static List<AnnotationNode> withoutTooling(List<AnnotationNode> annotations)
    {
        if (annotations == null)
        {
            return null;
        }
        List<AnnotationNode> kept = new ArrayList<>(annotations);
        kept.removeIf(annotation -> annotation.desc.startsWith("Lorg/jetbrains/annotations/")
                || annotation.desc.startsWith(ANNOTATIONS));
        return kept.isEmpty() ? null : kept;
    }

    static void write(Path output, Map<String, byte[]> entries) throws IOException
    {
        Files.createDirectories(output.toAbsolutePath().getParent());
        try (OutputStream stream = Files.newOutputStream(output); ZipOutputStream zip = new ZipOutputStream(stream))
        {
            for (Map.Entry<String, byte[]> entry : entries.entrySet())
            {
                ZipEntry file = new ZipEntry(entry.getKey());
                file.setTime(315532800000L);
                CRC32 checksum = new CRC32();
                checksum.update(entry.getValue());
                zip.putNextEntry(file);
                zip.write(entry.getValue());
                zip.closeEntry();
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Names
    // ---------------------------------------------------------------------------------------------

    private String heldAs(String type)
    {
        Absence absence = this.absent.get(type);
        return absence == null ? this.replaced.getOrDefault(type, type) : absence.heldAs;
    }

    private String erase(String desc)
    {
        return NameTable.mapDescriptor(desc, this::heldAs);
    }

    private String relocate(String name)
    {
        String placed = name;
        int nested = name.indexOf('$');
        String outer = nested < 0 ? name : name.substring(0, nested);
        if (this.relocated.containsKey(name))
        {
            placed = this.relocated.get(name);
        }
        else if (this.relocated.containsKey(outer))
        {
            placed = this.relocated.get(outer) + name.substring(nested);
        }
        return placed.startsWith(ROOT) && !placed.startsWith(BOOTSTRAP)
                ? this.targetPackage + placed.substring(ROOT.length()) : placed;
    }

    private final class AdapterRemapper extends Remapper
    {
        private final String self;

        private AdapterRemapper(String self)
        {
            super(Opcodes.ASM9);
            this.self = self;
        }

        /** Others may hold this class as something else, but it is still itself. */
        @Override
        public String map(String internalName)
        {
            return relocate(internalName.equals(this.self) ? internalName : heldAs(internalName));
        }

        @Override
        public String mapMethodName(String owner, String name, String descriptor)
        {
            return replaced.containsKey(owner) ? reference.memberName(name) : name;
        }

        @Override
        public String mapFieldName(String owner, String name, String descriptor)
        {
            return replaced.containsKey(owner) ? reference.memberName(name) : name;
        }
    }

    private final class Relocator extends Remapper
    {
        private Relocator()
        {
            super(Opcodes.ASM9);
        }

        @Override
        public String map(String internalName)
        {
            return relocate(internalName);
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Small helpers
    // ---------------------------------------------------------------------------------------------

    private List<ClassNode> shimNodes()
    {
        List<ClassNode> nodes = new ArrayList<>();
        for (ClassNode node : this.classes.values())
        {
            if (this.shimClasses.contains(node.name))
            {
                nodes.add(node);
            }
        }
        return nodes;
    }

    private static List<Type> typesOf(Use use)
    {
        if (use.isField())
        {
            return List.of(Type.getType(use.desc));
        }
        List<Type> types = new ArrayList<>(List.of(Type.getArgumentTypes(use.desc)));
        types.add(Type.getReturnType(use.desc));
        return types;
    }

    private static String argumentsOf(String desc)
    {
        return desc.substring(1, desc.indexOf(')'));
    }

    private static String withoutFirstArgument(String desc)
    {
        String first = Type.getArgumentTypes(desc)[0].getDescriptor();
        return "(" + desc.substring(1 + first.length());
    }

    private static AnnotationNode annotation(List<AnnotationNode> annotations, String desc)
    {
        if (annotations != null)
        {
            for (AnnotationNode annotation : annotations)
            {
                if (annotation.desc.equals(desc))
                {
                    return annotation;
                }
            }
        }
        return null;
    }

    private static String string(AnnotationNode annotation)
    {
        return (String) annotation.values.get(1);
    }

    private static List<String> strings(AnnotationNode annotation)
    {
        List<String> result = new ArrayList<>();
        if (annotation != null && annotation.values != null)
        {
            Object value = annotation.values.get(1);
            if (value instanceof List<?> list)
            {
                list.forEach(element -> result.add((String) element));
            }
            else
            {
                result.add((String) value);
            }
        }
        return result;
    }
}
