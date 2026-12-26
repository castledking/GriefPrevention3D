package com.griefprevention.legacy;

import java.util.ArrayList;
import java.util.List;

/** One run of protocol 5 text. The client copies component styles, not inline codes, when wrapping. */
public final class LegacyChatPart
{
    public final String text;
    /** Lower-case legacy color code, or zero for default text. */
    public final char color;
    public final boolean obfuscated, bold, strikethrough, underlined, italic;

    private LegacyChatPart(String text, char color, int modifiers)
    {
        this.text = text;
        this.color = color;
        obfuscated = (modifiers & 1) != 0;
        bold = (modifiers & 2) != 0;
        strikethrough = (modifiers & 4) != 0;
        underlined = (modifiers & 8) != 0;
        italic = (modifiers & 16) != 0;
    }

    /** Parse a single application line without guessing the client's chat width. */
    public static List<LegacyChatPart> parse(String line)
    {
        List<LegacyChatPart> parts = new ArrayList<>();
        int start = 0, modifiers = 0;
        char color = 0;
        for (int i = 0; i + 1 < line.length(); i++)
        {
            if (line.charAt(i) != '§') continue;
            char code = Character.toLowerCase(line.charAt(i + 1));
            int modifier = "klmno".indexOf(code);
            if (modifier < 0 && "0123456789abcdefr".indexOf(code) < 0) continue;
            if (start < i) parts.add(new LegacyChatPart(line.substring(start, i), color, modifiers));
            if (modifier >= 0) modifiers |= 1 << modifier;
            else
            {
                // Any color starts a fresh style, including a repeated color.
                color = code == 'r' ? 0 : code;
                modifiers = 0;
            }
            start = i + 2;
            i++;
        }
        if (start < line.length()) parts.add(new LegacyChatPart(line.substring(start), color, modifiers));
        return parts;
    }
}
