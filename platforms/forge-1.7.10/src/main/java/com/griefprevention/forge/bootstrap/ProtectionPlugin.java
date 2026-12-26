package com.griefprevention.forge.bootstrap;

import cpw.mods.fml.relauncher.IFMLLoadingPlugin;
import java.util.Map;

/** Run after FML's deobfuscation transformer. Do not link game classes during bootstrap. */
@IFMLLoadingPlugin.MCVersion("1.7.10")
@IFMLLoadingPlugin.SortingIndex(1001)
@IFMLLoadingPlugin.TransformerExclusions("com.griefprevention.forge.bootstrap.")
public final class ProtectionPlugin implements IFMLLoadingPlugin
{
    @Override public String[] getASMTransformerClass() { return new String[]{ProtectionTransformer.class.getName()}; }
    @Override public String getModContainerClass() { return null; }
    @Override public String getSetupClass() { return null; }
    @Override public String getAccessTransformerClass() { return null; }
    @Override public void injectData(Map<String, Object> data) {}
}
