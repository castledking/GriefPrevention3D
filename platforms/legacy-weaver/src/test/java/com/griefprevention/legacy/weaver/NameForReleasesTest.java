package com.griefprevention.legacy.weaver;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.MethodNode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NameForReleasesTest
{
    private static final String GROUP = "Lorg/spongepowered/asm/mixin/injection/Group;";

    @Test
    void mixinExtrasInjectorsLeaveTheirGroup()
    {
        MethodNode method = injector("Lcom/llamalad7/mixinextras/injector/ModifyExpressionValue;");
        method.visitAnnotation("Lorg/example/Other;", false);

        NameForReleases.ungroup(method);

        assertEquals(1, method.invisibleAnnotations.size());
        assertEquals("Lorg/example/Other;", method.invisibleAnnotations.get(0).desc);
    }

    @Test
    void mixinsOwnInjectorsKeepTheirs()
    {
        MethodNode method = injector("Lorg/spongepowered/asm/mixin/injection/Inject;");

        NameForReleases.ungroup(method);

        assertTrue(method.invisibleAnnotations.stream().anyMatch(annotation -> annotation.desc.equals(GROUP)));
    }

    private static MethodNode injector(String annotation)
    {
        MethodNode method = new MethodNode(Opcodes.ACC_PRIVATE, "handler", "()V", null, null);
        method.visitAnnotation(annotation, true);
        method.visitAnnotation(GROUP, false);
        return method;
    }
}
