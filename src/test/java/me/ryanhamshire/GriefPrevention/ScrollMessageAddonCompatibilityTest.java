package me.ryanhamshire.GriefPrevention;

import com.griefprevention.messages.MessageKey;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class ScrollMessageAddonCompatibilityTest {
    @Test
    @SuppressWarnings("deprecation")
    void oldFieldReadsUseTheCurrentLocalizedScrollInstruction() {
        assertSame(Messages.ScrollResizeStart, Messages.ScrollResizeStartCorner);
        assertSame(MessageKey.SCROLL_RESIZE_START, MessageKey.SCROLL_RESIZE_START_CORNER);
        assertEquals(Messages.ScrollResizeStartCorner.name(), MessageKey.SCROLL_RESIZE_START_CORNER.key());
    }
}
