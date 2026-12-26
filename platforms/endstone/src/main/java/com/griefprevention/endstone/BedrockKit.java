package com.griefprevention.endstone;

import com.griefprevention.legacy.LegacyKit;
import java.util.Map;

/** Plan grants only into empty main-inventory slots. Do not merge items with native Bedrock NBT. */
final class BedrockKit extends LegacyKit<BedrockKit.Stack> {
    record Stack(String name, int count, int limit) {}

    private final Map<String, Integer> limits;

    BedrockKit(Map<String, Integer> limits) {
        this.limits = limits;
    }

    protected Stack resolve(String name) {
        int limit = limits.getOrDefault(name, 0);
        return limit > 0 ? new Stack(name, 1, limit) : null;
    }

    protected int count(Stack stack) { return stack.count(); }
    protected int limit(Stack stack) { return stack.limit(); }
    protected boolean matches(Stack current, Stack item) { return current.name().equals(item.name()); }
    protected Stack copy(Stack item, int count) { return new Stack(item.name(), count, item.limit()); }
}
