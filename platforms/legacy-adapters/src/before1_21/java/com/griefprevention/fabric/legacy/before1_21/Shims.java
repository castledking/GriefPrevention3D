package com.griefprevention.fabric.legacy.before1_21;

import com.griefprevention.fabric.legacy.annotation.Absent;
import com.griefprevention.fabric.legacy.annotation.ShimFor;
import com.griefprevention.fabric.legacy.annotation.Static;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;

import java.nio.file.Path;

@Absent("com.griefprevention.fabric.mixin.BlockAttachedEntityMixin")
final class Shims
{
    private Shims()
    {
    }

    @Static
    @ShimFor("net.minecraft.resources.Identifier")
    static final class Identifiers
    {
        static Identifier fromNamespaceAndPath(String namespace, String path)
        {
            return new Identifier(namespace, path);
        }

        static Identifier withDefaultNamespace(String path)
        {
            return new Identifier("minecraft", path);
        }
    }

    @ShimFor("net.minecraft.server.MinecraftServer")
    static final class Server
    {
        static Path getServerDirectory(MinecraftServer server)
        {
            return server.getServerDirectory().toPath();
        }
    }
}
