package com.griefprevention.legacy;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Paper command spellings shared by the legacy Bukkit, historical loader and native Forge adapters. */
public final class LegacyCommands
{
    private static final Map<String, String> COMMANDS = new LinkedHashMap<>();

    static
    {
        register("claim");
        register("aclaim");
        register("ignoreclaims", "ic");
        register("adminclaims", "ac", "aclaims");
        register("basicclaims", "bc");
        register("adminclaimslist");
        register("adjustbonusclaimblocks", "acb");
        register("setaccruedclaimblocks", "scb");
        register("deleteclaim");
        register("makeadmin");
        register("makebasic");
        register("transferclaim", "giveclaim");
        register("create");
        register("trust", "tr");
        register("untrust", "ut");
        register("accesstrust", "at");
        register("containertrust", "ct");
        register("managetrust", "mt");
        register("trustlist");
        register("claimslist", "claimlist", "listclaims");
        register("abandonclaim", "unclaim", "declaim", "removeclaim", "disclaim");
        register("restrictsubclaim", "rsc");
        register("claimpvp");
        register("extendclaim", "expandclaim", "resizeclaim");
        register("mergeclaims", "mergeclaim");
    }

    private LegacyCommands() {}

    private static void register(String name, String... aliases)
    {
        COMMANDS.put(name, name);
        for (String alias : aliases) COMMANDS.put(alias, name);
    }

    public static Set<String> names()
    {
        return Collections.unmodifiableSet(COMMANDS.keySet());
    }

    /** Null leaves an unrelated command alone. Invalid arguments go to the shared usage handler. */
    public static String[] parse(String label, String[] args, float yaw, float pitch)
    {
        String name = COMMANDS.get(label.toLowerCase(Locale.ROOT));
        if (name == null) return null;
        if ("aclaim".equals(name))
        {
            if (args.length == 0 || numeric(args[0])) return prepend("admin", args);
            String action = args[0].toLowerCase(Locale.ROOT);
            args = Arrays.copyOfRange(args, 1, args.length);
            switch (action)
            {
                case "create": return prepend("admin", args);
                case "help": return single("staffhelp", args);
                case "ignore": return single("ignore", args);
                case "list": case "adminlist": return single("adminlist", args);
                case "delete": return single("staffdelete", args);
                case "makeadmin": case "makebasic": return single(action, args);
                case "transfer": return prepend("transfer", args);
                case "blocks":
                    if (args.length != 3) return new String[0];
                    String type = args[0].toLowerCase(Locale.ROOT);
                    if (!"bonus".equals(type) && !"accrued".equals(type)) return new String[0];
                    return new String[]{type, args[1], args[2]};
                case "mode":
                    if (args.length != 1) return new String[0];
                    if ("admin".equalsIgnoreCase(args[0])) return new String[]{"adminmode"};
                    if ("basic".equalsIgnoreCase(args[0])) return new String[]{"basicmode"};
                    return new String[0];
                default: return new String[0];
            }
        }
        // Only standalone labels and /aclaim can reach privileged actions.
        switch (name)
        {
            case "ignoreclaims": return single("ignore", args);
            case "adminclaims": return single("adminmode", args);
            case "basicclaims": return single("basicmode", args);
            case "adminclaimslist": return single("adminlist", args);
            case "adjustbonusclaimblocks": return prepend("bonus", args);
            case "setaccruedclaimblocks": return prepend("accrued", args);
            case "deleteclaim": return single("staffdelete", args);
            case "makeadmin": case "makebasic": return single(name, args);
            case "transferclaim": return prepend("transfer", args);
        }
        if ("claim".equals(name))
        {
            if (args.length == 0 || numeric(args[0])) return prepend("claim", args);
            name = args[0].toLowerCase(Locale.ROOT);
            args = Arrays.copyOfRange(args, 1, args.length);
        }
        switch (name)
        {
            case "create": return prepend("claim", args);
            case "abandonclaim":
            case "abandon": return prepend("delete", args);
            case "restrictsubclaim": return prepend("restrict", args);
            case "list": case "claimslist": return prepend("list", args);
            case "claimpvp": return prepend("pvp", args);
            case "mergeclaims": return prepend("merge", args);
            case "accesstrust":
            case "containertrust":
            case "managetrust":
                if (args.length != 1) return new String[0];
                return new String[]{"trust", args[0], name.substring(0, name.length() - "trust".length())};
            case "extendclaim":
            case "expand":
                if (args.length != 1 || !Float.isFinite(yaw) || !Float.isFinite(pitch)) return new String[0];
                return new String[]{"expand", Float.toString(yaw), Float.toString(pitch), args[0]};
            case "trust":
                if (args.length == 2 && "manager".equalsIgnoreCase(args[1]))
                    return new String[]{"trust", args[0], "manage"};
                return prepend(name, args);
            case "show": case "blocks": case "help": case "trustlist":
                if (args.length != 0) return new String[0];
                return new String[]{name};
            case "untrust": case "pvp": case "3d": case "sub": case "shape": case "subshape":
            case "resize": case "extend": case "merge":
                return prepend(name, args);
            default: return new String[0];
        }
    }

    private static String[] single(String action, String[] args)
    {
        return args.length == 0 ? new String[]{action} : new String[0];
    }

    /** Bukkit permissions are checked against the resolved action, including aliases. */
    public static String staffPermission(String[] args)
    {
        if (args.length == 0) return null;
        switch (args[0].toLowerCase(Locale.ROOT))
        {
            case "admin": case "adminmode": case "staffhelp": return "adminclaims";
            case "ignore": return "ignoreclaims";
            case "list": return args.length > 1 ? "claimslistother" : null;
            case "adminlist": return "adminclaimslist";
            case "bonus": case "accrued": return "adjustclaimblocks";
            case "staffdelete": return "deleteclaims";
            case "makeadmin": case "makebasic": return "adminclaims.convert";
            case "transfer": return "transferclaim.others";
            default: return null;
        }
    }

    /** Read-only commands and PvP toggles never revoke access to an open inventory. */
    public static boolean changesAccess(String[] args)
    {
        if (args.length == 0) return false;
        switch (args[0].toLowerCase(Locale.ROOT))
        {
            case "staffhelp": case "adminmode": case "basicmode":
            case "adminlist": case "bonus": case "accrued":
            case "show": case "blocks": case "list": case "trustlist": case "help": case "pvp":
                return false;
            default:
                return true;
        }
    }

    private static boolean numeric(String value)
    {
        return !value.isEmpty() && value.chars().allMatch(Character::isDigit);
    }

    private static String[] prepend(String op, String[] args)
    {
        String[] result = new String[args.length + 1];
        result[0] = op;
        System.arraycopy(args, 0, result, 1, args.length);
        return result;
    }
}
