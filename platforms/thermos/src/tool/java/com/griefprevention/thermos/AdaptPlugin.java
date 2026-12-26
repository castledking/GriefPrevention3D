package com.griefprevention.thermos;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.jar.JarFile;

/** Prepare GP3D for the ASM 4 visitor in the stock Thermos 57/58 plugin remapper. */
public final class AdaptPlugin
{
    private static final Handle LINK = new Handle(Opcodes.H_INVOKESTATIC,
            "com/griefprevention/thermos/InterfaceCalls", "link",
            "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                    + "Ljava/lang/Class;)Ljava/lang/invoke/CallSite;", false);

    public static void main(String[] args) throws Exception
    {
        Path output = Path.of(args[1]);
        try (JarFile plugin = new JarFile(args[0]))
        {
            for (var entry : Collections.list(plugin.entries()))
            {
                String name = entry.getName();
                // FastStats needs Java 17. The plugin already skips it on Java 8.
                if (!name.endsWith(".class") || name.startsWith("META-INF/versions/")
                        || name.startsWith("dev/faststats/")) continue;
                ClassNode node = new ClassNode();
                try (var input = plugin.getInputStream(entry))
                {
                    new ClassReader(input).accept(node, 0);
                }
                if (node.version > Opcodes.V1_8) throw new IllegalStateException("Newer bytecode in " + name);
                // Preserve declaration annotations (in particular @EventHandler) and parameter annotations.
                node.invisibleTypeAnnotations = node.visibleTypeAnnotations = null;
                node.fields.forEach(f -> f.invisibleTypeAnnotations = f.visibleTypeAnnotations = null);
                node.methods.forEach(AdaptPlugin::adapt);
                // Check even the rarely linked command, storage and addon classes at build time.
                node.check(Opcodes.ASM4);
                ClassWriter writer = new ClassWriter(0);
                node.accept(writer);
                Path path = output.resolve(name);
                Files.createDirectories(path.getParent());
                Files.write(path, writer.toByteArray());
            }
        }
    }

    private static void adapt(MethodNode method)
    {
        method.parameters = null;
        method.invisibleTypeAnnotations = method.visibleTypeAnnotations = null;
        method.invisibleLocalVariableAnnotations = method.visibleLocalVariableAnnotations = null;
        method.tryCatchBlocks.forEach(t -> t.invisibleTypeAnnotations = t.visibleTypeAnnotations = null);
        for (AbstractInsnNode insn : method.instructions.toArray())
        {
            insn.invisibleTypeAnnotations = insn.visibleTypeAnnotations = null;
            if (!(insn instanceof MethodInsnNode call) || !call.itf || call.getOpcode() == Opcodes.INVOKEINTERFACE)
                continue;
            if (call.getOpcode() != Opcodes.INVOKESTATIC)
                throw new IllegalStateException("Unsupported default method call " + call.owner + "." + call.name);
            // Keep the exact descriptor and stack effect. A Handle constant for the target loses
            // its interface flag in old SpecialSource, so pass the owner class instead.
            method.instructions.set(call, new InvokeDynamicInsnNode(call.name, call.desc, LINK, Type.getObjectType(call.owner)));
        }
    }
}
