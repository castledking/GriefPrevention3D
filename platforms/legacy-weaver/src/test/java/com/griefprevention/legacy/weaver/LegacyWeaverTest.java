package com.griefprevention.legacy.weaver;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.ToolProvider;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Weaves a one-class adapter that asks a stand-in for Minecraft what it does, and runs the result. */
class LegacyWeaverTest
{
    private static final String RELEASE = "griefprevention3d.test.release";

    @TempDir
    Path folder;

    @Test
    void eachReleaseRunsTheShimWrittenForItAndLaterOnesTheRealMember() throws Exception
    {
        shim("before1_16", "oldest");
        shim("since1_16.before1_17", "middle");
        weave("1.14", "1.18.2");

        assertEquals("oldest", askOn("1.14"));
        assertEquals("oldest", askOn("1.15.2"));
        assertEquals("middle", askOn("1.16"));
        assertEquals("middle", askOn("1.16.5"));
        assertEquals("real", askOn("1.17"));
        assertEquals("real", askOn("1.18.2"));
    }

    @Test
    void aReleaseBetweenTwoShimsIsRejected() throws Exception
    {
        shim("before1_15", "oldest");
        shim("since1_16.before1_17", "middle");

        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> weave("1.14", "1.18.2"));
        assertTrue(failure.getMessage().contains("has no shim from 11500 until 11600"), failure.getMessage());
    }

    @Test
    void aReleaseBeforeTheFirstShimIsRejected() throws Exception
    {
        shim("since1_16.before1_17", "middle");

        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> weave("1.14", "1.18.2"));
        assertTrue(failure.getMessage().contains("has no shim from 11400 until 11600"), failure.getMessage());
    }

    @Test
    void aGapOutsideTheRangeDoesNotMatter() throws Exception
    {
        shim("since1_16.before1_17", "middle");
        weave("1.16", "1.18.2");

        assertEquals("middle", askOn("1.16.5"));
        assertEquals("real", askOn("1.17.1"));
    }

    /** A class of the mod's own can need something only newer releases have, and be left out below them. */
    @Test
    void ourOwnClassThatOldReleasesLackIsUsedOnTheNewerOnes() throws Exception
    {
        this.shims.add(source("shims", "com.griefprevention.fabric.legacy.annotation", "Absent",
                "public @interface Absent { String[] value(); }"));
        this.shims.add(source("shims", "com.griefprevention.fabric.legacy.annotation", "Static",
                "public @interface Static { }"));
        this.shims.add(source("shims", "com.griefprevention.fabric.legacy.before1_16", "Shims",
                "import com.griefprevention.fabric.legacy.annotation.*;\n"
                        + "@Absent(\"com.griefprevention.fabric.Newer\") @Static @ShimFor(\"com.griefprevention.fabric.Newer\")\n"
                        + "public final class Shims { public static boolean supported() { return false; } }"));
        this.adapter.add(source("adapter", "com.griefprevention.fabric", "Newer",
                "final class Newer { static boolean supported() { return true; }\n"
                        + "static String answer(int times) { return times == 0 ? \"newer\" : answer(times - 1); } }"));
        this.asks = "Newer.supported() ? Newer.answer(2) : \"left out\"";
        weave("1.14", "1.18.2");

        assertEquals("left out", askOn("1.15.2"));
        assertEquals("newer", askOn("1.16"));
        assertEquals("newer", askOn("1.18.2"));
    }

    private final List<Path> shims = new ArrayList<>();
    private final List<Path> adapter = new ArrayList<>();
    private String asks = "new net.minecraft.class_1().method_1()";

    /** Writes a shim for {@code Oracle.answer()} in the package for the releases it serves. */
    private void shim(String releases, String answer) throws IOException
    {
        this.shims.add(source("shims", "com.griefprevention.fabric.legacy." + releases, "Shims",
                "@com.griefprevention.fabric.legacy.annotation.ShimFor(\"net.minecraft.Oracle\")\n"
                        + "public final class Shims { public static String answer(net.minecraft.class_1 self) { return \"" + answer + "\"; } }"));
    }

    private void weave(String from, String to) throws Exception
    {
        Path minecraft = source("minecraft", "net.minecraft", "class_1",
                "public class class_1 { public String method_1() { return \"real\"; } }");
        this.adapter.add(source("adapter", "com.griefprevention.fabric", "Adapter",
                "public class Adapter { public static String ask() { return " + this.asks + "; } }"));
        this.shims.add(source("shims", "com.griefprevention.fabric.legacy.annotation", "ShimFor",
                "public @interface ShimFor { String value(); }"));
        this.shims.add(source("shims", "com.griefprevention.fabric.legacy", "LegacyVersion",
                "public final class LegacyVersion { public static final int NUMBER = Integer.getInteger(\"" + RELEASE + "\"); }"));
        compile("minecraft", List.of(minecraft));
        compile("adapter", this.adapter);
        compile("shims", this.shims);

        Path mojang = Files.writeString(this.folder.resolve("mojang.txt"),
                "net.minecraft.Oracle -> a:\n    java.lang.String answer() -> b\n");
        Path intermediary = this.folder.resolve("intermediary.jar");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(intermediary)))
        {
            zip.putNextEntry(new ZipEntry("mappings/mappings.tiny"));
            zip.write(("tiny\t2\t0\tofficial\tintermediary\nc\ta\tnet/minecraft/class_1\n"
                    + "\tm\t()Ljava/lang/String;\tb\tmethod_1\n").getBytes(StandardCharsets.UTF_8));
        }
        Path mixins = Files.writeString(this.folder.resolve("mixins.json"), "{\"mixins\": []}");

        LegacyWeaver.main(new String[]{
                "--base", classes("adapter").toString(),
                "--shims", classes("shims").toString(),
                "--reference-mojang", mojang.toString(),
                "--reference-intermediary", intermediary.toString(),
                "--from", from,
                "--to", to,
                "--package", "com/griefprevention/fabric/test",
                "--mixins", mixins.toString(),
                "--mixins-output", "test.mixins.json",
                "--output", this.folder.resolve("woven.jar").toString()
        });
    }

    private String askOn(String release) throws Exception
    {
        System.setProperty(RELEASE, Integer.toString(Release.number(release)));
        URL[] path = {this.folder.resolve("woven.jar").toUri().toURL(), classes("minecraft").toUri().toURL()};
        try (URLClassLoader loader = new URLClassLoader(path, null))
        {
            return (String) loader.loadClass("com.griefprevention.fabric.test.Adapter").getMethod("ask").invoke(null);
        }
        finally
        {
            System.clearProperty(RELEASE);
        }
    }

    private Path source(String set, String packageName, String name, String code) throws IOException
    {
        Path file = this.folder.resolve(set + "-src").resolve(packageName.replace('.', '/')).resolve(name + ".java");
        Files.createDirectories(file.getParent());
        return Files.writeString(file, "package " + packageName + ";\n" + code + "\n");
    }

    private Path classes(String set) throws IOException
    {
        return Files.createDirectories(this.folder.resolve(set));
    }

    private void compile(String set, List<Path> sources) throws IOException
    {
        List<String> arguments = new ArrayList<>(List.of("--release", "8", "-Xlint:-options", "-proc:none",
                "-cp", classes("minecraft").toString(), "-d", classes(set).toString()));
        sources.forEach(source -> arguments.add(source.toString()));
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, arguments.toArray(new String[0])));
    }
}
