package com.griefprevention.neocompat;

import com.griefprevention.neoforge.bootstrap.NeoForgeRuntime;
import net.neoforged.fml.loading.FMLLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

/** Only the dedicated-server mixin in the experimental ranged jar uses this gate. */
public final class FilterVersionGate implements IMixinConfigPlugin {
    private boolean enabled;

    @Override
    public void onLoad(String mixinPackage) {
        // Earlier FML releases don't provide the instance version API. The existing
        // bootstrap knows both layouts, so check Minecraft before linking that API.
        String game = NeoForgeRuntime.minecraftVersion();
        if (!game.equals("26.4") && !game.equals("26.4.1")) return;
        String loader = FMLLoader.getCurrent().getVersionInfo().neoForgeVersion();
        String prefix = game.equals("26.4") ? "26.4.0." : "26.4.1.";
        try (var versions = getClass().getResourceAsStream("/gp3d-neocompat-versions.txt")) {
            if (versions == null) throw new IllegalStateException("Missing GP3D filter version list");
            var lines = new BufferedReader(new InputStreamReader(versions, StandardCharsets.UTF_8));
            enabled = loader.startsWith(prefix) && lines.lines().anyMatch(loader::equals);
        } catch (IOException error) {
            throw new IllegalStateException("Cannot read GP3D filter version list", error);
        }
        if (Boolean.getBoolean("griefprevention3d.verifyMixins")) {
            System.out.println("GP3D NeoForge filter enabled=" + enabled + " for " + game + " / " + loader);
        }
    }

    @Override public boolean shouldApplyMixin(String target, String mixin) { return enabled; }
    @Override public String getRefMapperConfig() { return null; }
    @Override public List<String> getMixins() { return null; }
    @Override public void acceptTargets(Set<String> own, Set<String> other) {}
    @Override public void preApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
    @Override public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
}
