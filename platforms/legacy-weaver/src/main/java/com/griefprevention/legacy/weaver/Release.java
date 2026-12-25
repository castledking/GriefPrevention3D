package com.griefprevention.legacy.weaver;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Release numbers as the run-time {@code LegacyVersion} counts them: 1.16.5 is 11605. */
final class Release
{
    private static final Pattern BOUND = Pattern.compile("(since|before)([0-9]+(?:_[0-9]+)*)");

    private Release()
    {
    }

    static int number(String version)
    {
        String[] parts = version.replace('_', '.').split("\\.");
        int number = 0;
        for (int i = 0; i < 3; i++)
        {
            number = number * 100 + (i < parts.length ? Integer.parseInt(parts[i]) : 0);
        }
        return number;
    }

    /** @return the package segment naming a bound, such as {@code since1_16_2} */
    static String segment(String kind, int number)
    {
        int patch = number % 100;
        return kind + number / 10000 + "_" + number / 100 % 100 + (patch == 0 ? "" : "_" + patch);
    }

    /** The releases a class may run on, read from the {@code since}/{@code before} segments of its package. */
    record Bounds(int since, int before)
    {
        static Bounds of(String className)
        {
            int since = 0;
            int before = Integer.MAX_VALUE;
            for (String segment : className.split("[/.]"))
            {
                Matcher matcher = BOUND.matcher(segment);
                if (matcher.matches())
                {
                    int number = number(matcher.group(2));
                    if (matcher.group(1).equals("since"))
                    {
                        since = Math.max(since, number);
                    }
                    else
                    {
                        before = Math.min(before, number);
                    }
                }
            }
            return new Bounds(since, before);
        }

        boolean overlaps(int from, int to)
        {
            return this.since <= to && this.before > from;
        }
    }
}
