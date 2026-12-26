package com.griefprevention.claims;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Immutable contents of one claim kit. Each adapter resolves items against its own registry. */
public final class ClaimKit
{
    public static final String PATH = "GriefPrevention.Claims.ClaimKit";
    public static final List<String> DEFAULT_ITEMS =
            Collections.unmodifiableList(Arrays.asList("GOLDEN_SHOVEL 1", "STICK 1"));
    private static final Pattern ENTRY = Pattern.compile(
            "((?:[a-zA-Z0-9_.-]+:)?[a-zA-Z0-9_./-]+)(?:\\s+([1-9][0-9]?))?");
    private static final ClaimKit DEFAULT = parse(DEFAULT_ITEMS);

    private final List<Item> items;

    private ClaimKit(List<Item> items)
    {
        this.items = Collections.unmodifiableList(items);
    }

    public static ClaimKit defaults()
    {
        return DEFAULT;
    }

    /** An empty list deliberately disables the kit. A missing setting uses the standard claim tools. */
    public List<Item> items()
    {
        return items;
    }

    public static ClaimKit decode(String yaml)
    {
        try
        {
            return parse(new ClaimToolConfigCodec().readClaimSetting(yaml, "ClaimKit"));
        }
        catch (ClaimToolConfigException exception)
        {
            throw new IllegalArgumentException(exception.getMessage(), exception);
        }
    }

    /** Validate the complete list before any item is handed to the player. */
    public static ClaimKit parse(Object raw)
    {
        if (raw == null) return defaults();
        if (!(raw instanceof List<?>) || ((List<?>) raw).size() > 36)
            throw new IllegalArgumentException(PATH + " must be a list of up to 36 items.");

        List<Item> items = new ArrayList<>();
        for (Object entry : (List<?>) raw)
        {
            Matcher match = ENTRY.matcher(entry instanceof String ? ((String) entry).trim() : "");
            if (!match.matches())
                throw new IllegalArgumentException(PATH + " entry " + (items.size() + 1) + " must be ITEM [amount].");
            String name = match.group(1).toUpperCase(Locale.ROOT);
            if (name.startsWith("MINECRAFT:")) name = name.substring("MINECRAFT:".length());
            int amount = match.group(2) == null ? 1 : Integer.parseInt(match.group(2));
            if (amount > 64 || name.equals("AIR") || name.equals("0"))
                throw new IllegalArgumentException(PATH + " entry " + (items.size() + 1) + " must give 1 to 64 items.");
            items.add(new Item(name, amount));
        }
        return new ClaimKit(items);
    }

    public static final class Item
    {
        private final String name;
        private final int amount;

        private Item(String name, int amount)
        {
            this.name = name;
            this.amount = amount;
        }

        public String name() { return name; }
        public int amount() { return amount; }
    }
}
