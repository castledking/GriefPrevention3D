package com.griefprevention.ornithe;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.throwables.MixinError;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AdapterGateTest {
    @TempDir Path server;

    private URLClassLoader profile(String markers) throws Exception {
        // Empty markers ensure that selection cannot accidentally load a game class.
        Path names = Files.createDirectories(server.resolve("net/minecraft/unmapped"));
        for (String marker : markers.split(" ")) {
            Files.createFile(names.resolve("C_" + marker + ".class"));
        }
        URL classes = Path.of(System.getProperty("ornitheGate")).toUri().toURL();
        return new URLClassLoader(new URL[]{classes, server.toUri().toURL()}, getClass().getClassLoader());
    }

    private static IMixinConfigPlugin gate(ClassLoader loader) throws ReflectiveOperationException {
        return (IMixinConfigPlugin) loader.loadClass("com.griefprevention.ornithe.AdapterGate")
                .getConstructor().newInstance();
    }

    @ParameterizedTest
    @CsvSource({"beta1, 2128050 3881094", "beta2, 14230742 72739095",
            "release1, 2128050 4354908", "release2, 14230742 05587068"})
    void selectsOnlyMatchingConfig(String selected, String markers) throws Exception {
        try (URLClassLoader loader = profile(markers)) {
            for (String key : List.of("beta1", "beta2", "release1", "release2")) {
                IMixinConfigPlugin gate = gate(loader);
                String pkg = "com.griefprevention.ornithe." + key + ".mixin";
                gate.onLoad(pkg);
                assertEquals(selected.equals(key), gate.shouldApplyMixin("target", pkg + ".MiningMixin"));
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"unknown", "2128050", "14230742 3881094", "2128050 3881094 4354908",
            "2128050 14230742 72739095"})
    void rejectsUnknownOrAmbiguousMappingsInCallback(String markers) throws Exception {
        try (URLClassLoader loader = profile(markers)) {
            IMixinConfigPlugin gate = gate(loader);
            assertThrows(MixinError.class, () -> gate.onLoad("com.griefprevention.ornithe.beta1.mixin"));
        }
    }
}
