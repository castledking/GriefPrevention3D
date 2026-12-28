package com.griefprevention.api;

import org.bukkit.command.CommandSender;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class ClaimCommandAddonRegistryTest {
    private final CommandSender sender = mock(CommandSender.class);
    private final ClaimCommandContext context =
            new ClaimCommandContext(sender, "claim", "snapshot", new String[0], null);

    @Test
    void repeatedEnableDisableDoesNotRetainAProxyWithNonReflexiveEquals() {
        AtomicInteger calls = new AtomicInteger();
        for (int i = 0; i < 2; i++) {
            ClaimCommandAddon proxy = (ClaimCommandAddon) Proxy.newProxyInstance(
                    ClaimCommandAddon.class.getClassLoader(), new Class<?>[]{ClaimCommandAddon.class},
                    (self, method, args) -> {
                        if (method.getName().equals("handleSubcommand")) calls.incrementAndGet();
                        // Older GPExpansion proxies return false for all other booleans, even equals(self).
                        return method.getReturnType() == boolean.class ? false : Collections.emptyList();
                    });
            try {
                ClaimCommandAddonRegistry.register(proxy);
                ClaimCommandAddonRegistry.register(proxy);
                assertFalse(ClaimCommandAddonRegistry.handleAddonSubcommand(context));
                assertEquals(i + 1, calls.get());
            } finally {
                ClaimCommandAddonRegistry.unregister(proxy);
            }
            assertFalse(ClaimCommandAddonRegistry.handleAddonSubcommand(context));
            assertEquals(i + 1, calls.get());
        }
    }

    @Test
    void equalImplementationsKeepTheirExistingRegistrationSemantics() {
        class EqualAddon implements ClaimCommandAddon {
            @Override public boolean equals(Object other) { return other instanceof EqualAddon; }
            @Override public int hashCode() { return 0; }
            @Override public List<String> getTabCompletions(CommandSender sender, String root,
                                                            String sub, String[] args) {
                return Collections.emptyList();
            }
            @Override public boolean handleSubcommand(ClaimCommandContext context) { return true; }
        }
        EqualAddon first = new EqualAddon(), second = new EqualAddon();
        try {
            ClaimCommandAddonRegistry.register(first);
            ClaimCommandAddonRegistry.register(second);
            assertTrue(ClaimCommandAddonRegistry.handleAddonSubcommand(context));
            ClaimCommandAddonRegistry.unregister(second);
            assertFalse(ClaimCommandAddonRegistry.handleAddonSubcommand(context));
        } finally {
            ClaimCommandAddonRegistry.unregister(first);
            ClaimCommandAddonRegistry.unregister(second);
        }
    }

    @Test
    void addonCanUnregisterDuringDispatchAndTheFirstHandlerStillWins() {
        AtomicInteger calls = new AtomicInteger();
        ClaimCommandAddon first = new ClaimCommandAddon() {
            @Override public List<String> getTabCompletions(CommandSender sender, String root,
                                                            String sub, String[] args) {
                return Collections.emptyList();
            }
            @Override public boolean handleSubcommand(ClaimCommandContext context) {
                ClaimCommandAddonRegistry.unregister(this);
                return true;
            }
        };
        ClaimCommandAddon second = new ClaimCommandAddon() {
            @Override public List<String> getTabCompletions(CommandSender sender, String root,
                                                            String sub, String[] args) {
                return Collections.emptyList();
            }
            @Override public boolean handleSubcommand(ClaimCommandContext context) {
                calls.incrementAndGet();
                return true;
            }
        };
        try {
            ClaimCommandAddonRegistry.register(first);
            ClaimCommandAddonRegistry.register(second);
            assertTrue(ClaimCommandAddonRegistry.handleAddonSubcommand(context));
            assertEquals(0, calls.get());
            assertTrue(ClaimCommandAddonRegistry.handleAddonSubcommand(context));
            assertEquals(1, calls.get());
        } finally {
            ClaimCommandAddonRegistry.unregister(first);
            ClaimCommandAddonRegistry.unregister(second);
        }
    }
}
