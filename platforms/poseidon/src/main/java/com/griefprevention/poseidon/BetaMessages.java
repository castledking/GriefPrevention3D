package com.griefprevention.poseidon;

import com.griefprevention.legacy.LegacyClaims;
import com.griefprevention.messages.MessageKey;

import java.util.Locale;

/** Paper's command messages and TextMode colors, encoded for Beta chat. */
final class BetaMessages implements LegacyClaims.MessageRenderer
{
    private static final String INFO = "\u00a7b";
    private static final String INSTRUCTION = "\u00a7e";
    private static final String ERROR = "\u00a7c";
    private static final String SUCCESS = "\u00a7a";

    private final BetaSettings settings;

    BetaMessages(BetaSettings settings)
    {
        this.settings = settings;
    }

    private String text(MessageKey key, Object... args)
    {
        return settings.message(key.key(), key.defaultValue(), args);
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
            case "kitusage": return INSTRUCTION + settings.message("ClaimKitUsage", fallback);
            case "created":
                if ("subshape".equals(args[2])) return SUCCESS + text(MessageKey.SHAPED_SUBDIVISION_SUCCESS);
                if ("sub".equals(args[2])) return SUCCESS + text(MessageKey.SUBDIVISION_SUCCESS);
                return SUCCESS + text(MessageKey.CREATE_CLAIM_SUCCESS);
            case "saved": return SUCCESS + saved(fallback, args);
            case "deleted": return SUCCESS + text(MessageKey.DELETE_SUCCESS);
            case "ignoreon": return SUCCESS + text(MessageKey.IGNORING_CLAIMS);
            case "ignoreoff": return SUCCESS + text(MessageKey.RESPECTING_CLAIMS);
            case "adminmode": return SUCCESS + text(MessageKey.ADMIN_CLAIMS_MODE);
            case "basicmode": return SUCCESS + text(MessageKey.BASIC_CLAIMS_MODE);
            case "adminlist": return INSTRUCTION + text(MessageKey.CLAIMS_LIST_HEADER);
            case "blocks":
                boolean list = args.length > 1 && (boolean) args[1];
                return INSTRUCTION + text(list ? MessageKey.END_BLOCK_MATH : MessageKey.REMAINING_BLOCKS, args[0]);
            case "bonus":
                return SUCCESS + text(MessageKey.ADJUST_BLOCKS_SUCCESS, args[0], args[2], args[1]);
            case "accrued": return SUCCESS + text(MessageKey.SET_CLAIM_BLOCKS_SUCCESS);
            case "trustlist": return INFO + text(MessageKey.TRUST_LIST_HEADER);
            case "trustentry": return trustColor(fallback) + fallback;
            case "listed": return INSTRUCTION + fallback;
            case "show": return INFO + fallback;
            case "none": return ERROR + text(MessageKey.DELETE_CLAIM_MISSING);
            case "owner": return ERROR + text(MessageKey.NO_PERMISSION_FOR_COMMAND);
            case "overlap": return ERROR + text(MessageKey.CREATE_CLAIM_FAIL_OVERLAP_SHORT);
            case "limit": return ERROR + text(MessageKey.CLAIM_CREATION_FAILED_OVER_CLAIM_COUNT_LIMIT);
            // Keep the actual Beta syntax and constraints where the Paper command differs.
            case "usage": case "edithelp": case "trusthelp": case "staffhelp": case "staffedit": case "confirm":
                return INSTRUCTION + settings.message(key, fallback);
            default: return ERROR + settings.message(key, fallback);
        }
    }

    private String saved(String fallback, Object[] args)
    {
        String[] action = (String[]) args[0];
        Integer remaining = (Integer) args[2];
        switch (action[0])
        {
            case "delete":
                return remaining == null ? "Claim abandoned." : text(MessageKey.ABANDON_SUCCESS, remaining);
            case "resize": case "extend": case "expand":
                return remaining == null ? "Claim resized." : text(MessageKey.CLAIM_RESIZE_SUCCESS, remaining);
            case "merge": return "Claims merged successfully.";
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
                // Paper's stock English hint suggests global trust, which Beta doesn't support.
                return settings.message(MessageKey.UNTRUST_INDIVIDUAL_SINGLE_CLAIM.key(),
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

    private static String trustColor(String entry)
    {
        if (entry.startsWith("manage - ")) return "\u00a76";
        if (entry.startsWith("build - ")) return "\u00a7e";
        if (entry.startsWith("container - ")) return "\u00a7a";
        if (entry.startsWith("access - ")) return "\u00a79";
        return INFO;
    }
}
