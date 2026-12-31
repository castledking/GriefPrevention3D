package com.griefprevention.legacy;

import com.griefprevention.messages.MessageKey;

import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Paper's messages and TextMode colors for clients predating RGB chat. */
public final class LegacyMessages implements LegacyClaims.MessageRenderer
{
    private static final Pattern ENTRY = Pattern.compile("^([ \\t]*)([\\w.-]+):(?:[ \\t]+(.*))?$");
    private static final Pattern HEX = Pattern.compile("&?#[0-9a-fA-F]{6}");
    private static final Pattern FORMAT = Pattern.compile("[&$]([0-9a-fA-Fk-oK-OrR])");

    private static final String INFO = "\u00a7b";
    private static final String INSTRUCTION = "\u00a7e";
    private static final String ERROR = "\u00a7c";
    private static final String SUCCESS = "\u00a7a";

    private final Map<String, String> messages = new HashMap<>();

    public static LegacyMessages load(Path data) throws IOException
    {
        Path config = data.resolve("config.yml");
        String locale = "en";
        if (Files.exists(config))
        {
            LoaderOptions options = new LoaderOptions();
            options.setAllowDuplicateKeys(false);
            try (InputStream in = Files.newInputStream(config))
            {
                Object root = new Yaml(new SafeConstructor(options)).load(in);
                Object gp = root instanceof Map ? ((Map<?, ?>) root).get("GriefPrevention") : null;
                Object setting = gp instanceof Map ? ((Map<?, ?>) gp).get("Locale") : null;
                if (setting != null && !(setting instanceof String))
                    throw new IOException("GriefPrevention.Locale must be a language code");
                if (setting != null) locale = (String) setting;
            }
            catch (YAMLException ex)
            {
                throw new IOException("Invalid " + config, ex);
            }
        }
        return new LegacyMessages(data, locale);
    }

    public LegacyMessages(Path data, String locale) throws IOException
    {
        locale = locale.trim().replace('-', '_');
        Path lang = Files.createDirectories(data.resolve("Lang"));
        String selected = "messages_" + locale + ".yml";
        try (BufferedReader index = new BufferedReader(
                new InputStreamReader(resource("/gp3d-locales.txt"), StandardCharsets.UTF_8)))
        {
            for (String name; (name = index.readLine()) != null; )
            {
                if (name.isEmpty()) continue;
                seed(lang.resolve(name), "/Lang/" + name);
                if (selected.equalsIgnoreCase(name)) selected = name;
            }
        }
        readMessages(lang.resolve("messages_en.yml"));
        if (!selected.equals("messages_en.yml") && locale.matches("[a-zA-Z0-9_]+"))
            readMessages(lang.resolve(selected));
        Path overrides = data.resolve("messages.yml");
        seed(overrides, "/legacy-messages.yml");
        readMessages(overrides);
    }

    private static InputStream resource(String name) throws IOException
    {
        InputStream input = LegacyMessages.class.getResourceAsStream(name);
        if (input == null) throw new IOException("Missing legacy message resource " + name);
        return input;
    }

    private static void seed(Path target, String name) throws IOException
    {
        if (Files.exists(target)) return;
        try (InputStream source = resource(name))
        {
            Files.copy(source, target);
        }
    }

    // Paper's MessageFile accepts literal text after the colon, including unquoted & colors, # and ": ".
    // Those are anchors, comments and mappings to a YAML parser. A later definition wins, just as on Paper.
    private void readMessages(Path file) throws IOException
    {
        if (Files.notExists(file)) return;
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        boolean inMessages = false;
        String parent = null;
        int parentIndent = 0;
        for (int i = 0; i < lines.size(); i++)
        {
            Matcher entry = ENTRY.matcher(lines.get(i));
            if (!entry.matches()) continue;
            int indent = entry.group(1).length();
            String key = entry.group(2);
            if (indent == 0)
            {
                inMessages = key.equals("Messages");
                parent = null;
                continue;
            }
            if (!inMessages) continue;
            String value = entry.group(3);
            if (value == null || value.trim().isEmpty())
            {
                parent = key;
                parentIndent = indent;
                continue;
            }
            if (parent != null && indent > parentIndent)
            {
                if (!key.equals("Text")) continue;
                key = parent;
            }
            else parent = null;
            while (i + 1 < lines.size())
            {
                String next = lines.get(i + 1);
                String trimmed = next.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#") || next.indexOf(trimmed) <= indent) break;
                value += " " + trimmed;
                i++;
            }
            messages.put(key, color(unquote(value.trim())));
        }
    }

    private static String unquote(String value)
    {
        if (value.length() > 1 && value.charAt(0) == value.charAt(value.length() - 1))
        {
            if (value.charAt(0) == '"')
                return value.substring(1, value.length() - 1).replace("\\\"", "\"").replace("\\\\", "\\");
            if (value.charAt(0) == '\'') value = value.substring(1, value.length() - 1);
        }
        return value.replace("''", "'");
    }

    public String message(String key, String fallback, Object... args)
    {
        String text = messages.get(key);
        if (text == null) text = color(fallback);
        for (int i = 0; i < args.length; i++) text = text.replace("{" + i + "}", String.valueOf(args[i]));
        return text;
    }

    public static String color(String text)
    {
        // Like pre-1.16 Paper, suppress RGB codes the client cannot display.
        text = HEX.matcher(text).replaceAll("");
        return FORMAT.matcher(text).replaceAll("\u00a7$1").replace("\\n", "\n");
    }

    public static void sendBeta(String message, Consumer<String> send)
    {
        // Leave room for a carried color code. Never split a code or a UTF-16 pair.
        for (String line : color(message).split("\\r?\\n"))
        {
            String color = "";
            for (int start = 0; start < line.length();)
            {
                int end = Math.min(start + 119 - color.length(), line.length());
                if (end < line.length())
                {
                    // Keep words and player names together when they fit in one packet.
                    int space = line.lastIndexOf(' ', end - 1);
                    if (space > start) end = space + 1;
                    else
                    {
                        char last = line.charAt(end - 1);
                        if (last == '§' || Character.isHighSurrogate(last)) end--;
                    }
                }
                String part = color + line.substring(start, end);
                send.accept(part);
                int code = part.lastIndexOf('§');
                if (code >= 0 && code + 1 < part.length()) color = part.substring(code, code + 2);
                start = end;
            }
        }
    }

    public String text(MessageKey key, Object... args)
    {
        return message(key.key(), key.defaultValue(), args);
    }

    /** The mode reminder shown when equipping the shovel. Other modes keep their existing instructions. */
    public String equipMode(LegacyShovelMode mode)
    {
        return equipMode(mode, true);
    }

    public String equipMode(LegacyShovelMode mode, boolean allowBasicClaims)
    {
        switch (mode)
        {
            case BASIC_3D: return allowBasicClaims ? basic3DMode() : text(MessageKey.BASIC_3D_CLAIMS_REQUIRED);
            case ADMIN: return text(MessageKey.ADMIN_CLAIMS_MODE);
            case BASIC: return message("ShovelBasicClaimMode", "Shovel returned to basic claims mode.");
            default: return null;
        }
    }

    public String basic3DMode()
    {
        return text(MessageKey.BASIC_3D_CLAIMS_MODE);
    }

    @Override
    public String render(String key, String fallback, Object... args)
    {
        switch (key)
        {
            case "kitgiven": return SUCCESS + text(MessageKey.CLAIM_KIT_GIVEN, args);
            case "kitothercooldown": return ERROR + text(MessageKey.CLAIM_KIT_OTHER_COOLDOWN, args);
            case "kitotherspace": return ERROR + text(MessageKey.CLAIM_KIT_OTHER_NO_SPACE, args);
            case "kitcooldown": return ERROR + text(MessageKey.CLAIM_KIT_COOLDOWN, args);
            case "kitreceived": return SUCCESS + text(MessageKey.CLAIM_KIT_RECEIVED);
            case "kitinvalid": return ERROR + text(MessageKey.CLAIM_KIT_INVALID);
            case "kitdisabled": return ERROR + text(MessageKey.CLAIM_KIT_DISABLED);
            case "kitspace": return ERROR + text(MessageKey.CLAIM_KIT_NO_SPACE);
            case "kitusage": return INSTRUCTION + message("ClaimKitUsage", fallback);
            case "created":
                if ("drawshape".equals(args[2])) return SUCCESS + text(MessageKey.SHAPED_CLAIM_SUCCESS);
                if ("subshape".equals(args[2])) return SUCCESS + text(MessageKey.SHAPED_SUBDIVISION_SUCCESS);
                if ("sub".equals(args[2])) return SUCCESS + text(MessageKey.SUBDIVISION_SUCCESS);
                return SUCCESS + text(MessageKey.CREATE_CLAIM_SUCCESS);
            case "saved": return SUCCESS + saved(fallback, args);
            case "deleted": return SUCCESS + text(MessageKey.DELETE_SUCCESS);
            case "ignoreon": return SUCCESS + text(MessageKey.IGNORING_CLAIMS);
            case "ignoreoff": return SUCCESS + text(MessageKey.RESPECTING_CLAIMS);
            case "adminmode": return SUCCESS + text(MessageKey.ADMIN_CLAIMS_MODE);
            case "2d": return INSTRUCTION + text(MessageKey.SUBDIVISION_MODE);
            case "3d": return INSTRUCTION + text(MessageKey.SUBDIVISION_MODE_3D);
            case "subvideo": return INSTRUCTION + text(MessageKey.SUBDIVISION_VIDEO_2, text(MessageKey.SUBDIVISION_VIDEO_URL));
            case "basic3d": return SUCCESS + basic3DMode();
            case "required3d": return SUCCESS + text(MessageKey.BASIC_3D_CLAIMS_REQUIRED);
            case "disabledbasic": return ERROR + text(MessageKey.BASIC_CLAIMS_DISABLED);
            case "disabled3dclaims": return ERROR + message("Claims3DDisabled", fallback);
            case "minimum3d": return ERROR + message("Minimum3DClaimSize", fallback, args);
            case "maximum3d": return ERROR + text(MessageKey.MAXIMUM_3D_CLAIM_HEIGHT, args);
            case "admin3d": return SUCCESS + message("_3DAdminClaimsMode", fallback);
            case "shaped": return INSTRUCTION + text(MessageKey.SHAPED_CLAIMS_MODE);
            case "shapedsubdivide": return INSTRUCTION + text(MessageKey.SHAPED_SUBDIVISION_MODE);
            case "3dshaped": return INSTRUCTION + text(MessageKey.SHAPED_SUBDIVISION_MODE_3D);
            case "disabled3d": return ERROR + text(MessageKey.SUBDIVISIONS_3D_DISABLED);
            case "disabledshape": return ERROR + text(MessageKey.SHAPED_CLAIMS_DISABLED);
            case "disabledsubshape": return ERROR + text(MessageKey.SHAPED_SUB_CLAIMS_DISABLED);
            case "basicmode": return SUCCESS + text(MessageKey.BASIC_CLAIMS_MODE);
            case "listheader": case "adminlist": return INSTRUCTION + text(MessageKey.CLAIMS_LIST_HEADER);
            case "blocks":
                boolean list = args.length > 1 && (boolean) args[1];
                return INSTRUCTION + text(list ? MessageKey.END_BLOCK_MATH : MessageKey.REMAINING_BLOCKS, args[0]);
            case "bonus":
                return SUCCESS + text(MessageKey.ADJUST_BLOCKS_SUCCESS, args[0], args[2], args[1]);
            case "accrued": return SUCCESS + text(MessageKey.SET_CLAIM_BLOCKS_SUCCESS);
            case "adminowner": return text(MessageKey.OWNER_NAME_FOR_ADMIN_CLAIMS);
            case "unknownplayer": return message("UnknownPlayerName", fallback);
            case "trustmissing": return ERROR + text(MessageKey.TRUST_LIST_NO_CLAIM);
            case "trustdenied": return ERROR + text(MessageKey.NO_MANAGE_TRUST, args);
            case "demote": return ERROR + text(MessageKey.MANAGERS_DONT_UNTRUST_MANAGERS);
            case "trustlist": return INFO + text(MessageKey.TRUST_LIST_HEADER, args);
            case "trustlegend":
                return "§6" + text(MessageKey.MANAGE) + " §e" + text(MessageKey.BUILD)
                        + " §a" + text(MessageKey.CONTAINERS) + " §9" + text(MessageKey.ACCESS)
                        + ((boolean) args[0] ? " §d" + text(MessageKey.NEIGHBOR) : "");
            case "restricted": return ERROR + text(MessageKey.HAS_SUBCLAIM_RESTRICTION);
            case "startblocks": return INSTRUCTION + text(MessageKey.START_BLOCK_MATH, args);
            case "listed":
                return INSTRUCTION + args[0] + (args[1] == null ? "" : text(MessageKey.CONTINUE_BLOCK_MATH, args[1]));
            case "show": return INFO + message(key, text(MessageKey.BLOCK_CLAIMED, args), args);
            case "unclaimed": return INFO + text(MessageKey.BLOCK_NOT_CLAIMED);
            case "none": return ERROR + text(MessageKey.DELETE_CLAIM_MISSING);
            case "narrow": return ERROR + text(MessageKey.NEW_CLAIM_TOO_NARROW, args);
            case "resizenarrow": return ERROR + text(MessageKey.RESIZE_CLAIM_TOO_NARROW, args);
            case "minarea": return ERROR + text(MessageKey.RESIZE_CLAIM_INSUFFICIENT_AREA, args);
            case "owner": return ERROR + text(MessageKey.NO_PERMISSION_FOR_COMMAND);
            case "overlap": return ERROR + text(MessageKey.CREATE_CLAIM_FAIL_OVERLAP_SHORT);
            case "limit": return ERROR + text(MessageKey.CLAIM_CREATION_FAILED_OVER_CLAIM_COUNT_LIMIT);
            // Keep the actual legacy syntax and constraints where the Paper command differs.
            case "usage": case "edithelp": case "trusthelp": case "staffhelp": case "staffedit": case "confirm":
                return INSTRUCTION + message(key, fallback);
            default: return ERROR + message(key, fallback);
        }
    }

    private String saved(String fallback, Object[] args)
    {
        String[] action = (String[]) args[0];
        Integer remaining = (Integer) args[2];
        switch (action[0])
        {
            case "delete":
                return remaining == null ? message("AbandonNoBalance", "Claim abandoned.") : text(MessageKey.ABANDON_SUCCESS, remaining);
            case "resize": case "extend": case "expand":
                return remaining == null ? message("ResizeNoBalance", "Claim resized.") : text(MessageKey.CLAIM_RESIZE_SUCCESS, remaining);
            case "merge": return message("MergeSuccess", "Claims merged successfully.");
            case "makeadmin": return text(MessageKey.CONVERT_CLAIM_ADMIN_SUCCESS);
            case "makebasic": return text(MessageKey.CONVERT_CLAIM_BASIC_SUCCESS);
            case "transfer": return text(MessageKey.TRANSFER_SUCCESS);
            case "pvp":
                boolean enabled = (boolean) args[3];
                boolean subdivision = args.length > 5 && (boolean) args[5];
                String label = text(subdivision ? MessageKey.SUBDIVISION_LABEL : MessageKey.CLAIM_LABEL);
                return text(enabled ? MessageKey.PVP_TOGGLE_ENABLED : MessageKey.PVP_TOGGLE_DISABLED, label);
            case "restrict":
                if (args.length <= 4) return fallback;
                boolean restricted = (boolean) args[4];
                return text(restricted ? MessageKey.SUBCLAIM_RESTRICTED : MessageKey.SUBCLAIM_UNRESTRICTED);
            case "trust":
                return text(MessageKey.GRANT_PERMISSION_CONFIRMATION, action[1],
                        text(permission(action)), text(MessageKey.LOCATION_CURRENT_CLAIM));
            case "untrust":
                // Paper's stock English hint suggests global trust, which these adapters don't support.
                return message(MessageKey.UNTRUST_INDIVIDUAL_SINGLE_CLAIM.key(),
                        "Revoked {0}'s access to this claim.", action[1])
                        .replace(" To set permissions for an ALL your claims, stand outside them.", "");
            default: return fallback;
        }
    }

    private static MessageKey permission(String[] action)
    {
        if (action.length == 2) return MessageKey.BUILD_PERMISSION;
        switch (action[2].toLowerCase(Locale.ROOT))
        {
            case "manage": return MessageKey.MANAGE_PERMISSION;
            case "container": return MessageKey.CONTAINERS_PERMISSION;
            case "access": return MessageKey.ACCESS_PERMISSION;
            default: return MessageKey.BUILD_PERMISSION;
        }
    }
}
