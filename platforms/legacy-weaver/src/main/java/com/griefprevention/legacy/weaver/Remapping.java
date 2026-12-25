package com.griefprevention.legacy.weaver;

import net.fabricmc.tinyremapper.IMappingProvider;
import net.fabricmc.tinyremapper.NonClassCopyMode;
import net.fabricmc.tinyremapper.OutputConsumerPath;
import net.fabricmc.tinyremapper.TinyRemapper;
import net.fabricmc.tinyremapper.extension.mixin.MixinExtension;

import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

final class Remapping
{
    private Remapping()
    {
    }

    static void remap(Path input, Path output, IMappingProvider names, List<Path> classpath, boolean mixins) throws IOException
    {
        TinyRemapper.Builder builder = TinyRemapper.newRemapper()
                .withMappings(names)
                .ignoreConflicts(true)
                .threads(4);
        if (mixins)
        {
            builder.extension(new MixinExtension());
        }
        else
        {
            builder.extraPostApplyVisitor((type, next) -> new WithoutParameterAnnotations(next));
        }
        TinyRemapper remapper = builder.build();
        Files.deleteIfExists(output);
        Files.createDirectories(output.toAbsolutePath().getParent());
        try (OutputConsumerPath consumer = new OutputConsumerPath.Builder(output).assumeArchive(true).build())
        {
            consumer.addNonClassFiles(input, NonClassCopyMode.UNCHANGED, remapper);
            remapper.readInputs(input);
            remapper.readClassPath(classpath.toArray(new Path[0]));
            remapper.apply(consumer);
        }
        finally
        {
            remapper.finish();
        }
    }

    /** Mojang's obfuscator left some old releases counts of annotated parameters that javac refuses to read. */
    private static final class WithoutParameterAnnotations extends ClassVisitor
    {
        private WithoutParameterAnnotations(ClassVisitor next)
        {
            super(Opcodes.ASM9, next);
        }

        @Override
        public MethodVisitor visitMethod(int access, String name, String desc, String signature, String[] exceptions)
        {
            return new MethodVisitor(Opcodes.ASM9, super.visitMethod(access, name, desc, signature, exceptions))
            {
                @Override
                public void visitAnnotableParameterCount(int count, boolean visible)
                {
                }

                @Override
                public AnnotationVisitor visitParameterAnnotation(int parameter, String type, boolean visible)
                {
                    return null;
                }
            };
        }
    }
}
