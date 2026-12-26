package com.griefprevention.legacy;

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LegacyChatPartTest
{
    @Test void keepsLongYellowTextTogetherForClientWrapping()
    {
        String message = "Claim corner set! Use the shovel again at the opposite corner to claim a rectangle "
                + "of land. To cancel, put your shovel away.";
        List<LegacyChatPart> parts = LegacyChatPart.parse("§e" + message);
        assertEquals(1, parts.size());
        assertEquals(message, parts.get(0).text);
        assertEquals('e', parts.get(0).color);
    }

    @Test void translatesOverridesAndPreservesLegendSpacing()
    {
        List<LegacyChatPart> parts = LegacyChatPart.parse(LegacyMessages.color("§b&6Manage &EBuild &aContainers &9Access"));
        assertEquals(4, parts.size());
        String[] labels = {"Manage ", "Build ", "Containers ", "Access"};
        for (int i = 0; i < labels.length; i++)
        {
            assertEquals(labels[i], parts.get(i).text);
            assertEquals("6ea9".charAt(i), parts.get(i).color);
        }
    }

    @Test void modifiersAccumulateUntilAColorOrReset()
    {
        List<LegacyChatPart> parts = LegacyChatPart.parse("§d§Lone§k§m§n§otwo§Dthree§l§rfour");
        assertEquals(4, parts.size());
        assertTrue(parts.get(0).bold);
        assertFalse(parts.get(0).italic);
        LegacyChatPart second = parts.get(1);
        assertEquals('d', second.color);
        assertTrue(second.bold && second.italic && second.underlined && second.strikethrough && second.obfuscated);
        LegacyChatPart third = parts.get(2);
        assertEquals('d', third.color);
        assertFalse(third.bold || third.italic || third.underlined || third.strikethrough || third.obfuscated);
        assertEquals(0, parts.get(3).color);
        assertFalse(parts.get(3).bold);
    }

    @Test void keepsUnknownCodesLiteralAndSkipsEmptyRuns()
    {
        assertTrue(LegacyChatPart.parse("").isEmpty());
        assertTrue(LegacyChatPart.parse("§4§e§r").isEmpty());
        assertEquals("§? §z 例 🍀§", LegacyChatPart.parse("§? §z 例 🍀§").get(0).text);
        for (char color : "0123456789abcdef".toCharArray())
            assertEquals(color, LegacyChatPart.parse("§" + color + "x").get(0).color);
    }
}
