package com.griefprevention.ornithe;

import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.mixin.throwables.MixinError;

/** Select one remap before Mixin resolves any Minecraft classes. */
public final class AdapterGate implements IMixinConfigPlugin {
    private boolean enabled;

    private static boolean present(String name) {
        return AdapterGate.class.getClassLoader().getResource("net/minecraft/unmapped/" + name + ".class") != null;
    }

    private static String select() {
        // Every supported patch uses the same interaction manager name within
        // each generation. AlphaChunkStorage and Connection distinguish the two eras.
        boolean gen1 = present("C_2128050");
        boolean gen2 = present("C_14230742");
        boolean beta = present(gen1 ? "C_3881094" : "C_72739095");
        boolean release = present(gen1 ? "C_4354908" : "C_05587068");
        if (gen1 == gen2 || beta == release) {
            throw new MixinError("Expected one supported Ornithe server mapping for Beta 1.7.x or release 1.7.x");
        }
        return (beta ? "beta" : "release") + (gen1 ? "1" : "2");
    }

    @Override public void onLoad(String mixinPackage) {
        // Mixin catches plugin construction failures and discards the gate.
        // Reject unknown mappings as a fatal error in the selection callback.
        String key = select();
        enabled = mixinPackage.equals("com.griefprevention.ornithe." + key + ".mixin");
        if (enabled) System.out.println("[GP3D] Ornithe adapter " + key);
    }

    @Override public boolean shouldApplyMixin(String target, String mixin) { return enabled; }
    @Override public String getRefMapperConfig() { return null; }
    @Override public List<String> getMixins() { return null; }
    @Override public void acceptTargets(Set<String> own, Set<String> other) {}
    @Override public void preApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
    @Override public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
}
