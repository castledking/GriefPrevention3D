package com.griefprevention.compat;

/**
 * Which Minecraft releases a class is for, as its package says it: {@code since1_19_3} and
 * {@code before1_21_2} segments bound it from below and above, the second one exclusively.
 *
 * <p>Adapters that serve a wide range of old releases keep what differs between them in such packages.
 * The mixin gates, the adapters themselves and the build's checks all have to read them the same way.
 */
public final class ReleaseBounds
{
    private static final String SINCE = "since";
    private static final String BEFORE = "before";

    private ReleaseBounds()
    {
    }

    /**
     * @param version a Minecraft version; snapshots and release candidates count as the release they lead to
     * @return a number that compares as releases do: 1.16.5 is 11605
     */
    public static int number(String version)
    {
        int number = 0;
        int part = 0;
        int parts = 0;
        for (int i = 0; i < version.length(); i++)
        {
            char c = version.charAt(i);
            if (c == '.' && parts < 2)
            {
                number = number * 100 + part;
                part = 0;
                parts++;
            }
            else if (c >= '0' && c <= '9')
            {
                part = part * 10 + (c - '0');
            }
            else
            {
                break;
            }
        }
        number = number * 100 + part;
        for (; parts < 2; parts++)
        {
            number *= 100;
        }
        return number;
    }

    /** @return whether a class, named with dots or slashes, is for the release with this {@link #number} */
    public static boolean serves(String className, int release)
    {
        int start = 0;
        for (int i = 0; i < className.length(); i++)
        {
            char c = className.charAt(i);
            if (c == '.' || c == '/')
            {
                if (!allows(className, start, i, release))
                {
                    return false;
                }
                start = i + 1;
            }
        }
        return true;
    }

    private static boolean allows(String className, int start, int end, int release)
    {
        if (isBound(className, start, end, SINCE))
        {
            return release >= bound(className, start + SINCE.length(), end);
        }
        if (isBound(className, start, end, BEFORE))
        {
            return release < bound(className, start + BEFORE.length(), end);
        }
        return true;
    }

    private static boolean isBound(String className, int start, int end, String kind)
    {
        int digit = start + kind.length();
        return digit < end && className.startsWith(kind, start) && Character.isDigit(className.charAt(digit));
    }

    private static int bound(String className, int start, int end)
    {
        return number(className.substring(start, end).replace('_', '.'));
    }
}
