package com.griefprevention.legacy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class LegacyKitAliasesTest
{
    @TempDir Path folder;

    private LegacyCommands load(String yaml) throws IOException
    {
        if (yaml != null) Files.write(folder.resolve("alias.yml"), yaml.getBytes(StandardCharsets.UTF_8));
        return new LegacyCommands(folder, Logger.getAnonymousLogger());
    }

    @Test void defaultsDoNotCreateAnAliasFile() throws Exception
    {
        LegacyCommands commands = load(null);
        assertFalse(Files.exists(folder.resolve("alias.yml")));
        assertArrayEquals(new String[]{"kit"}, commands.resolve("claim", new String[]{"kit"}, 0, 0));
        assertArrayEquals(new String[]{"kit"}, commands.resolve("claimkit", new String[0], 0, 0));
        assertNull(commands.resolve("gettools", new String[0], 0, 0));
    }

    @Test void optionalAliasesRouteOnlyToKitAndPreserveExistingCommands() throws Exception
    {
        LegacyCommands commands = load("subcommands:\n  claim:\n    kit:\n"
                + "      commands: [tools, expand, trust]\n      standalone: [gettools, deleteclaim, trust]\n");
        assertTrue(commands.registeredNames().contains("gettools"));
        assertTrue(commands.isKitAlias("GETTOOLS"));
        assertFalse(commands.isKitAlias("deleteclaim"));
        assertArrayEquals(new String[]{"kit"}, commands.resolve("gettools", new String[0], 0, 0));
        assertArrayEquals(new String[]{"kit"}, commands.resolve("claim", new String[]{"Tools"}, 0, 0));
        assertArrayEquals(new String[]{"kit", "extra"}, commands.resolve("claim", new String[]{"tools", "extra"}, 0, 0));
        assertArrayEquals(new String[0], commands.resolve("claim", new String[]{"kit"}, 0, 0));
        assertArrayEquals(new String[]{"trust", "Alice"}, commands.resolve("trust", new String[]{"Alice"}, 0, 0));
        assertEquals("expand", commands.resolve("claim", new String[]{"expand", "1"}, 0, 0)[0]);
        assertArrayEquals(new String[]{"kit"}, commands.resolve("claimkit", new String[0], 0, 0));
    }

    @Test void standaloneSettingDisablesOnlyExtraShortcuts() throws Exception
    {
        LegacyCommands commands = load("standalone: false\nsubcommands:\n  claim:\n    kit:\n"
                + "      commands: [tools]\n      standalone: [gettools]\n");
        assertFalse(commands.registeredNames().contains("gettools"));
        assertNull(commands.resolve("gettools", new String[0], 0, 0));
        assertArrayEquals(new String[]{"kit"}, commands.resolve("claim", new String[]{"tools"}, 0, 0));
    }

    @Test void completionsFollowAliasResolutionAndNeverShadowCommands() throws Exception
    {
        LegacyCommands commands = load("subcommands:\n  claim:\n    kit:\n"
                + "      commands: [tools, expand, trust, deleteclaim]\n      standalone: [gettools, deleteclaim]\n");
        List<String> names = Arrays.asList("Alice", "Bob");
        assertEquals(Collections.singletonList("gettools"), commands.suggest("GETT", new String[0], false, names));
        assertEquals(Collections.singletonList("tools"), commands.suggest("claim", new String[]{"TO"}, false, names));
        assertTrue(commands.suggest("claim", new String[]{"k"}, true, names).isEmpty());
        assertTrue(commands.suggest("claim", new String[]{"delete"}, true, names).isEmpty());
        assertEquals(Collections.singletonList("expand"), commands.suggest("claim", new String[]{"exp"}, true, names));
        assertTrue(commands.suggest("claim", new String[]{"expand", "Al"}, true, names).isEmpty());
        assertTrue(commands.suggest("deletec", new String[0], false, names).isEmpty());
        assertEquals(Collections.singletonList("deleteclaim"), commands.suggest("deletec", new String[0], true, names));
        assertTrue(commands.suggest("gettools", new String[]{""}, false, names).isEmpty());
        assertTrue(commands.suggest("claim", new String[]{"tools", "b"}, false, names).isEmpty());
        assertEquals(Collections.singletonList("Bob"), commands.suggest("claim", new String[]{"tools", "b"}, true, names));
        assertEquals(Collections.singletonList("Alice"), commands.suggest("gettools", new String[]{"al"}, true, names));
        assertTrue(commands.suggest("claim", new String[]{"tools", "Bob", ""}, true, names).isEmpty());
    }

    @Test void disabledKitSubcommandLeavesCanonicalShortcutAvailable() throws Exception
    {
        LegacyCommands commands = load("subcommands:\n  claim:\n    kit:\n      enable: false\n");
        assertTrue(commands.suggest("claim", new String[]{"k"}, false, Collections.emptyList()).isEmpty());
        assertEquals(Collections.singletonList("claimkit"),
                commands.suggest("claimk", new String[0], false, Collections.emptyList()));
    }
}
