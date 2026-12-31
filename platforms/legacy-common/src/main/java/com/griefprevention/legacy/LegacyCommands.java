package com.griefprevention.legacy;

import com.griefprevention.commands.CommandAliasConfiguration;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

/** Paper command spellings shared by the legacy Bukkit, historical loader and native Forge adapters. */
public final class LegacyCommands
{
    private static final Map<String, String> COMMANDS = new LinkedHashMap<>();
    private static final List<String> CLAIM_ACTIONS = Arrays.asList("create", "abandon", "abandonclaim",
            "restrictsubclaim", "list", "claimslist", "claimpvp", "mergeclaims", "accesstrust", "containertrust",
            "managetrust", "extendclaim", "expand", "trust", "show", "blocks", "help", "trustlist", "untrust",
            "pvp", "3d", "sub", "shape", "subshape", "resize", "extend", "merge");
    private static final List<String> STAFF_ACTIONS = Arrays.asList("create", "help", "ignore", "list",
            "adminlist", "delete", "makeadmin", "makebasic", "transfer", "blocks", "mode");

    static
    {
        register("claim");
        register("claimkit");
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

    private final Map<String, String> shovelModes = new LinkedHashMap<>();
    private final Set<String> kitSubcommands = new LinkedHashSet<>(Collections.singleton("kit"));
    private final Set<String> registered = new LinkedHashSet<>(names());

    /** Historical servers keep their fixed commands and optionally read kit aliases on startup. */
    LegacyCommands(Path folder, Logger log)
    {
        Path file = folder.resolve("alias.yml");
        if (!Files.isRegularFile(file)) return;
        CommandAliasConfiguration config = CommandAliasConfiguration.load(file, new CommandAliasConfiguration.Logger() {
            public void info(String message) { log.info(message); }
            public void warning(String message) { log.warning(message); }
            public void severe(String message) { log.severe(message); }
        });
        CommandAliasConfiguration.RootCommand claim = config.getRootCommand("claim");
        if (!config.isEnabled() || claim == null) return;
        CommandAliasConfiguration.Subcommand kit = claim.getSubcommand("kit");
        if (kit == null) return;
        if (!kit.isEnabled() || !kit.getCommands().isEmpty()) kitSubcommands.clear();
        if (!kit.isEnabled()) return;
        for (String alias : kit.getCommands())
            if (alias.matches("[a-zA-Z_][a-zA-Z0-9_-]*")) kitSubcommands.add(alias.toLowerCase(Locale.ROOT));
        if (config.isStandaloneEnabled())
            for (String alias : kit.getStandalone())
                if (alias.matches("[a-zA-Z_][a-zA-Z0-9_-]*")) registered.add(alias.toLowerCase(Locale.ROOT));
    }

    /** Only adapters implementing the corresponding use packets advertise shovel modes. */
    public void enableShovelModes()
    {
        mode("basic3d", "3dbasicclaims", "3dclaims", "3dc", "basicclaims3d");
        mode("2d", "subdivideclaims", "sc", "subdivideclaim");
        mode("3d", "3dsubdivideclaims", "3dsubdivideclaim", "3dsc", "sc3d", "subdivide3d", "3dsubdivide");
        mode("shaped", "shapedclaims", "shapedclaim");
        mode("shapedsubdivide", "shapedsubdivideclaims", "shapedsubdivideclaim", "ssc", "shapedsubdivide");
        mode("3dshaped", "shapedsubdivide3d", "3dshapedsubdivideclaims", "3dshapedsubdivideclaim", "3dssc");
        mode("admin3d", "3dadminclaims", "adminclaim3d", "adminclaims3d", "3dadminclaim", "3dac");
    }

    private void mode(String action, String... names)
    {
        for (String name : names)
        {
            shovelModes.put(name, action);
            registered.add(name);
        }
    }

    public Set<String> registeredNames()
    {
        return Collections.unmodifiableSet(registered);
    }

    public boolean isKitAlias(String label)
    {
        String key = label.toLowerCase(Locale.ROOT);
        return registered.contains(key) && !COMMANDS.containsKey(key) && !shovelModes.containsKey(key);
    }

    public String[] resolve(String label, String[] args, float yaw, float pitch)
    {
        if (!shovelModes.isEmpty())
        {
            String mode = shovelModes.get(label.toLowerCase(Locale.ROOT));
            if (mode != null) return args.length == 0 ? new String[]{"mode", mode} : new String[0];
            if (args.length == 2 && "mode".equalsIgnoreCase(args[0]))
            {
                String value = args[1].toLowerCase(Locale.ROOT);
                if ("claim".equalsIgnoreCase(label))
                {
                    if ("basic".equals(value)) return new String[]{"basicmode"};
                    if ("subdivide".equals(value)) value = "2d";
                    if (!"admin3d".equals(value) && shovelModes.containsValue(value))
                        return new String[]{"mode", value};
                    return new String[0];
                }
                if ("aclaim".equalsIgnoreCase(label) && "admin3d".equals(value))
                    return new String[]{"mode", value};
            }
        }
        if (isKitAlias(label)) return prepend("kit", args);
        return parse(label, args, yaw, pitch, kitSubcommands);
    }

    /** Minecraft 1.7.10 supplies the current word, including an empty one after a space. */
    List<String> suggest(String label, String[] args, boolean operator, Collection<String> players)
    {
        if (args.length == 0)
        {
            List<String> roots = matching(registered, label);
            if (!operator) roots.removeIf(root -> staffPermission(resolve(root, args, 0, 0)) != null);
            return roots;
        }
        String prefix = args[args.length - 1];
        if ("claim".equalsIgnoreCase(label) && args.length == 1)
        {
            List<String> actions = matching(CLAIM_ACTIONS, prefix);
            if (!shovelModes.isEmpty() && "mode".startsWith(prefix.toLowerCase(Locale.ROOT))) actions.add("mode");
            for (String alias : matching(kitSubcommands, prefix))
                if (!COMMANDS.containsKey(alias) && !actions.contains(alias)) actions.add(alias);
            return actions;
        }
        if (!shovelModes.isEmpty() && "claim".equalsIgnoreCase(label)
                && args.length == 2 && "mode".equalsIgnoreCase(args[0]))
            return matching(Arrays.asList("basic", "basic3d", "2d", "3d", "shaped", "shapedsubdivide", "3dshaped"), prefix);
        if ("aclaim".equalsIgnoreCase(label))
        {
            if (!operator) return Collections.emptyList();
            if (args.length == 1) return matching(STAFF_ACTIONS, prefix);
            if (args.length == 2 && "mode".equalsIgnoreCase(args[0]))
                return matching(shovelModes.isEmpty() ? Arrays.asList("admin", "basic")
                        : Arrays.asList("admin", "admin3d", "basic"), prefix);
            if (args.length == 2 && "blocks".equalsIgnoreCase(args[0]))
                return matching(Arrays.asList("bonus", "accrued"), prefix);
            if (args.length == 3 && "blocks".equalsIgnoreCase(args[0])
                    && ("bonus".equalsIgnoreCase(args[1]) || "accrued".equalsIgnoreCase(args[1])))
                return matching(players, prefix);
        }
        // Resolve aliases exactly as execution does. Only operators can give kits to another player.
        String[] action = resolve(label, args, 0, 0);
        if (action == null || action.length < 2) return Collections.emptyList();
        if ("trust".equals(action[0]) && action.length == 3)
        {
            // /ct and similar commands supply the trust level themselves.
            String name = "claim".equalsIgnoreCase(label) ? args[0] : COMMANDS.get(label.toLowerCase(Locale.ROOT));
            return "trust".equalsIgnoreCase(name)
                    ? matching(Arrays.asList("access", "container", "build", "manager"), prefix)
                    : matching(players, prefix);
        }
        if (action.length != 2) return Collections.emptyList();
        switch (action[0])
        {
            case "kit": case "list": case "bonus": case "accrued": case "transfer":
                return operator ? matching(players, prefix) : Collections.emptyList();
            case "trust": case "untrust":
                return matching(players, prefix);
            default:
                return Collections.emptyList();
        }
    }

    private static List<String> matching(Collection<String> choices, String prefix)
    {
        List<String> result = new ArrayList<>();
        for (String choice : choices)
            if (choice.regionMatches(true, 0, prefix, 0, prefix.length())) result.add(choice);
        return result;
    }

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
        return parse(label, args, yaw, pitch, Collections.singleton("kit"));
    }

    private static String[] parse(String label, String[] args, float yaw, float pitch, Set<String> kitAliases)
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
            case "claimkit": return prepend("kit", args);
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
            // A configured alias may never shadow another built-in command or a staff action.
            default: return kitAliases.contains(name) && !COMMANDS.containsKey(name)
                    ? prepend("kit", args) : new String[0];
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
            case "mode": return args.length == 2 && "admin3d".equals(args[1]) ? "3dadminclaims" : null;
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
            case "mode": case "staffhelp": case "adminmode": case "basicmode":
            case "adminlist": case "bonus": case "accrued":
            case "kit": case "show": case "blocks": case "list": case "trustlist": case "help": case "pvp":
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
