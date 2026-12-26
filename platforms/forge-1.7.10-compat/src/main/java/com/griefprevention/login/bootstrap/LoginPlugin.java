package com.griefprevention.login.bootstrap;

import cpw.mods.fml.relauncher.FMLLaunchHandler;
import cpw.mods.fml.relauncher.IFMLLoadingPlugin;
import java.util.Map;

@IFMLLoadingPlugin.MCVersion("1.7.10")
@IFMLLoadingPlugin.SortingIndex(1002)
@IFMLLoadingPlugin.TransformerExclusions("com.griefprevention.login.bootstrap.")
public final class LoginPlugin implements IFMLLoadingPlugin
{
    @Override public String[] getASMTransformerClass()
    {
        return FMLLaunchHandler.side().isServer() ? new String[]{LoginTransformer.class.getName()} : new String[0];
    }

    @Override public String getModContainerClass() { return null; }
    @Override public String getSetupClass() { return null; }
    @Override public String getAccessTransformerClass() { return null; }
    @Override public void injectData(Map<String, Object> data) {}
}
