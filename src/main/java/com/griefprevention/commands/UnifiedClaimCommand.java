package com.griefprevention.commands;

import me.ryanhamshire.GriefPrevention.*;
import me.ryanhamshire.GriefPrevention.util.SchedulerUtil;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Unified command handler for /claim with subcommands
 */
public class UnifiedClaimCommand extends UnifiedCommandHandler {
    private final ClaimCreateCommandAction claimCreateAction;

    public UnifiedClaimCommand(@NotNull GriefPrevention plugin) {
        super(plugin, "claim");
        this.claimCreateAction = new ClaimCreateCommandAction(plugin);

        // Register subcommands
        // Each subcommand checks its own permission node on top of the root griefprevention.claims, so servers can
        // negate a single claim command without removing the rest. Trust, abandon, mode, siege, PvP/PvE trust, and
        // scroll resize check the node for the variant being used inside their handlers.
        registerSubcommand("create", this.claimCreateAction);
        registerSubcommand("trust", createTrustTabExecutor(), "accesstrust", "containertrust", "managetrust");
        registerSubcommand("untrust", requires("griefprevention.untrust", this::handleUntrust));
        registerSubcommand("trustlist", requires("griefprevention.trustlist", this::handleTrustList));
        registerSubcommand("list", requires("griefprevention.claimslist", this::handleList));
        TabExecutor kit = new TabExecutor() {
            @Override public boolean onCommand(CommandSender sender, org.bukkit.command.Command command,
                                               String label, String[] args) {
                return plugin.handleClaimKitCommand(sender, args);
            }

            @Override public List<String> onTabComplete(CommandSender sender, org.bukkit.command.Command command,
                                                        String alias, String[] args) {
                return args.length == 1 && sender.hasPermission("griefprevention.claimkit")
                        && sender.hasPermission("griefprevention.claimkit.others")
                        ? TabCompletions.visiblePlayers(sender, args) : java.util.Collections.emptyList();
            }
        };
        registerSubcommand("kit", kit);
        registerSubcommand("glow", requires("griefprevention.glow", plugin::handleClaimGlowCommand));
        registerSubcommand("mode", createModeTabExecutor());
        registerSubcommand("restrictsubclaim", requires("griefprevention.restrictsubclaim", this::handleRestrictSubclaim));
        registerSubcommand("explosions", requires("griefprevention.claimexplosions", createExplosionsTabExecutor()));
        registerSubcommand("witherexplosions",
                requires("griefprevention.witherexplosions", createWitherExplosionsTabExecutor()), "witherexplosion");
        registerSubcommand("pvp", requires("griefprevention.claimpvp", createPvpTabExecutor()));
        registerSubcommand("buyblocks", requires("griefprevention.buysellclaimblocks", createBuyBlocksTabExecutor()));
        registerSubcommand("sellblocks", requires("griefprevention.buysellclaimblocks", createSellBlocksTabExecutor()));
        registerSubcommand("abandon", this::handleAbandon, "abandonall");
        registerSubcommand("siege", this::handleSiege);
        registerSubcommand("trapped", requires("griefprevention.trapped", this::handleTrapped));
        registerSubcommand("expand", requires("griefprevention.extendclaim", this::handleExpand));
        registerSubcommand("scrollresize", this::handleScrollResize);
        registerSubcommand("alerts", requires("griefprevention.claimalerts", createAlertsTabExecutor()));
        registerSubcommand("transfer", this::handleTransfer);
        registerSubcommand("help", this::handleHelp);

        // Register standalone commands from Alias enum
        registerStandaloneCommand(Alias.ClaimCreate, this.claimCreateAction);
        registerStandaloneCommand(Alias.ClaimTrust, this::handleTrust);
        registerStandaloneCommand(Alias.ClaimUntrust, requires("griefprevention.untrust", this::handleUntrust));
        registerStandaloneCommand(Alias.ClaimTrustlist, requires("griefprevention.trustlist", this::handleTrustList));
        registerStandaloneCommand(Alias.ClaimList, requires("griefprevention.claimslist", this::handleList));
        registerStandaloneCommand(Alias.ClaimKit, kit);
        registerStandaloneCommand(Alias.ClaimGlow, requires("griefprevention.glow", plugin::handleClaimGlowCommand));
        registerStandaloneCommand(Alias.ClaimMode, createModeTabExecutor());
        registerStandaloneCommand(Alias.ClaimRestrictSubclaim,
                requires("griefprevention.restrictsubclaim", this::handleRestrictSubclaim));
        registerStandaloneCommand(Alias.ClaimExplosions, requires("griefprevention.claimexplosions", this::handleExplosions));
        registerStandaloneCommand(Alias.ClaimWitherExplosions,
                requires("griefprevention.witherexplosions", this::handleWitherExplosions));
        registerStandaloneCommand(Alias.ClaimPvp, requires("griefprevention.claimpvp", createPvpTabExecutor()));
        registerStandaloneCommand(Alias.ClaimBuyBlocks,
                requires("griefprevention.buysellclaimblocks", createBuyBlocksTabExecutor()));
        registerStandaloneCommand(Alias.ClaimSellBlocks,
                requires("griefprevention.buysellclaimblocks", createSellBlocksTabExecutor()));
        registerStandaloneCommand(Alias.ClaimAbandon, createNoArgStandaloneTabExecutor(this::handleAbandon));
        registerStandaloneCommand(Alias.ClaimPvpTrust, this::handlePvpTrust);
        registerStandaloneCommand(Alias.ClaimPveTrust, this::handlePveTrust);
        registerStandaloneCommand(Alias.ClaimSiege, this::handleSiege);
        registerStandaloneCommand(Alias.ClaimTrapped, requires("griefprevention.trapped", this::handleTrapped));
        registerStandaloneCommand(Alias.ClaimExpand, requires("griefprevention.extendclaim", this::handleExpand));
        registerStandaloneCommand(Alias.ClaimHelp, this::handleHelp);
        registerStandaloneCommand(Alias.ClaimAlerts,
                requires("griefprevention.toggleclaimalerts", createAlertsStandaloneTabExecutor()));
    }

    @Override
    protected void handleDefault(CommandSender sender) {
        // Check if root command is disabled first
        if (!rootCommandEnabled) {
            sender.sendMessage("This command is disabled.");
            return;
        }

        if (handleConfiguredFallback(sender)) {
            return;
        }

        // Check if use-as-help-cmd is enabled
        if (rootCommandConfig != null && rootCommandConfig.shouldUseAsHelpCmd()) {
            sendHelpMessage(sender, new String[0]);
            return;
        }

        // Default behavior: create a claim
        this.claimCreateAction.execute(sender, new String[0]);
    }

    @Override
    protected boolean handleUnknownSubcommand(CommandSender sender, String subcommand, String[] args) {
        if (sender instanceof Player) {
            GriefPrevention.sendMessage((Player) sender, TextMode.Err, Messages.CommandNotFound, subcommand);
        } else {
            sender.sendMessage("Unknown subcommand: " + subcommand);
        }
        return true;
    }

    private boolean handleTrust(CommandSender sender, String[] args) {
        if (!(sender instanceof Player))
            return false;

        // /claim trust permission <node> <type> - grant a permission node a specific trust type
        if (args.length == 3 && "permission".equalsIgnoreCase(args[0])) {
            return handlePermissionGrant((Player) sender, args[1], args[2]);
        }

        if (args.length < 1 || args.length > 2)
            return false;

        String recipientName = args[0];

        if (args.length == 1) {
            // No trust type specified, use default trust command
            if (!GriefPrevention.checkCommandPermission(sender, "griefprevention.trust")) return true;
            return plugin.handleTrustCommand(sender, new String[] { recipientName });
        }

        // Handle specific trust types
        String type = args[1].toLowerCase();
        switch (type) {
            case "build":
                // Build trust is the default, so just use the standard trust command
                if (!GriefPrevention.checkCommandPermission(sender, "griefprevention.trust")) return true;
                return plugin.handleTrustCommand(sender, new String[] { recipientName });
            case "access":
                if (!GriefPrevention.checkCommandPermission(sender, "griefprevention.accesstrust")) return true;
                return plugin.getCommand("accesstrust").execute(sender, "accesstrust", new String[] { recipientName });
            case "container":
                if (!GriefPrevention.checkCommandPermission(sender, "griefprevention.containertrust")) return true;
                return plugin.getCommand("containertrust").execute(sender, "containertrust",
                        new String[] { recipientName });
            case "manage":
            case "manager":
                if (!GriefPrevention.checkCommandPermission(sender, "griefprevention.managetrust")) return true;
                return plugin.getCommand("managetrust").execute(sender, "managetrust",
                        new String[] { recipientName });
            case "pvp":
                return handlePvpTrust(sender, new String[] { recipientName });
            case "pve":
                return handlePveTrust(sender, new String[] { recipientName });
            default:
                return false;
        }
    }

    /**
     * Grants a permission node (bracket identifier) one of the supported trust types.
     * Shared by "/claim trust permission &lt;node&gt; &lt;type&gt;" and the standalone
     * permission-trust command.
     */
    private boolean handlePermissionGrant(@NotNull Player player, @NotNull String permissionNode,
            @NotNull String type) {
        if (!player.hasPermission(com.griefprevention.claims.ClaimTrustCommandPermissions.PERMISSION_TRUST)) {
            GriefPrevention.sendMessage(player, TextMode.Err, Messages.NoPermissionForCommand);
            return true;
        }

        String identifier = com.griefprevention.claims.ClaimTrustIdentifier.fromPermissionTarget(permissionNode);
        if (identifier == null) {
            GriefPrevention.sendMessage(player, TextMode.Err, Messages.InvalidPermissionID);
            return true;
        }

        ClaimPermission permissionLevel = parsePermissionTrustType(type);
        if (permissionLevel == null) {
            return false;
        }

        // Combat trusts are opt-in features; reject the grant while disabled.
        if ((permissionLevel == ClaimPermission.PVP && !plugin.config_claims_allowPvPTrust)
                || (permissionLevel == ClaimPermission.PVE && !plugin.config_claims_allowPvETrust)) {
            GriefPrevention.sendMessage(player, TextMode.Err, Messages.NoPermissionForCommand);
            return true;
        }

        plugin.handleTrustCommand(player, permissionLevel, identifier, false);
        return true;
    }

    static @Nullable ClaimPermission parsePermissionTrustType(@NotNull String type) {
        switch (type.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "access":
                return ClaimPermission.Access;
            case "container":
            case "inventory":
                return ClaimPermission.Container;
            case "build":
                return ClaimPermission.Build;
            case "manage":
            case "manager":
                return ClaimPermission.Manage;
            case "pvp":
                return ClaimPermission.PVP;
            case "pve":
                return ClaimPermission.PVE;
            default:
                return null;
        }
    }

    /**
     * Trust subcommand with flag-aware tab completion: pvp/pve suggestions only appear while
     * their Allow*Trust config flags are enabled, so /gpreload updates completions instantly.
     */
    private org.bukkit.command.TabExecutor createTrustTabExecutor() {
        return new org.bukkit.command.TabExecutor() {
            @Override
            public boolean onCommand(@NotNull CommandSender sender, @NotNull org.bukkit.command.Command command,
                    @NotNull String alias, @NotNull String[] args) {
                return handleTrust(sender, args);
            }

            @Override
            public @Nullable java.util.List<String> onTabComplete(@NotNull CommandSender sender,
                    @NotNull org.bukkit.command.Command command, @NotNull String alias,
                    @NotNull String[] args) {
                java.util.List<String> types = new java.util.ArrayList<>(
                        java.util.Arrays.asList("access", "container", "manage", "manager", "build"));
                if (plugin.config_claims_allowPvPTrust) types.add("pvp");
                if (plugin.config_claims_allowPvETrust) types.add("pve");

                // "/claim trust permission <node> <type>"
                if (args.length >= 1 && "permission".equalsIgnoreCase(args[0])) {
                    if (args.length == 3) {
                        return filterPrefix(types, args[2]);
                    }
                    return java.util.Collections.emptyList();
                }

                if (args.length == 1) {
                    java.util.List<String> names = com.griefprevention.commands.TabCompletions.visiblePlayers(
                            sender, new String[] { args[0] });
                    if (sender instanceof Player) {
                        names.removeIf(name -> name.equalsIgnoreCase(((Player) sender).getName()));
                    }
                    names.add("public");
                    names.add("permission");
                    return filterPrefix(names, args[0]);
                }

                if (args.length == 2) {
                    return filterPrefix(types, args[1]);
                }

                return java.util.Collections.emptyList();
            }

            private @Nullable java.util.List<String> filterPrefix(java.util.List<String> options,
                    @Nullable String prefix) {
                String lower = prefix == null ? "" : prefix.toLowerCase(java.util.Locale.ROOT);
                return options.stream()
                        .filter(option -> option.toLowerCase(java.util.Locale.ROOT).startsWith(lower))
                        .collect(java.util.stream.Collectors.toList());
            }
        };
    }

    private boolean handleUntrust(CommandSender sender, String[] args) {
        // Delegate to existing untrust command logic
        // The new structure uses a single options argument that can be:
        // - A player name (from player: player)
        // - "all" (from all: [all])
        // - "public" (from public: [public])
        return plugin.handleUntrustCommand(sender, args);
    }

    public boolean handlePvpTrust(CommandSender sender, String[] args) {
        return plugin.handlePvpTrustCommand(sender, args);
    }

    public boolean handlePveTrust(CommandSender sender, String[] args) {
        return plugin.handlePveTrustCommand(sender, args);
    }

    private boolean handleTrustList(CommandSender sender, String[] args) {
        // Delegate to existing trustlist command logic
        return plugin.handleTrustListCommand(sender, args);
    }

    private boolean handleList(CommandSender sender, String[] args) {
        // Delegate to existing claimslist command logic
        return plugin.handleClaimsListCommand(sender, args);
    }

    private boolean handleMode(CommandSender sender, String[] args) {
        // Handle mode switching (basic, subdivide, 3d)
        return plugin.handleModeCommand(sender, args);
    }

    private TabExecutor createModeTabExecutor() {
        return new TabExecutor() {
            @Override
            public boolean onCommand(@NotNull CommandSender sender, @NotNull org.bukkit.command.Command command,
                    @NotNull String alias, @NotNull String[] args) {
                if (!"mode".equalsIgnoreCase(command.getName())) {
                    if (args.length > 0) {
                        return false;
                    }
                    String name = alias.substring(alias.lastIndexOf(':') + 1);
                    if ("3dbasicclaims".equalsIgnoreCase(name) || "3dclaims".equalsIgnoreCase(name)
                            || "3dc".equalsIgnoreCase(name) || "basicclaims3d".equalsIgnoreCase(name)) {
                        return handleMode(sender, new String[] { "basic3d" });
                    }
                    if ("shapedclaims".equalsIgnoreCase(alias) || "shapedclaim".equalsIgnoreCase(alias)) {
                        return handleMode(sender, new String[] { "shaped" });
                    }
                    return handleMode(sender, new String[0]);
                }

                if (args.length == 0 && ("shapedclaims".equalsIgnoreCase(alias) || "shapedclaim".equalsIgnoreCase(alias))) {
                    if (!plugin.config_claims_allowShapedClaims) {
                        if (sender instanceof org.bukkit.entity.Player) {
                            GriefPrevention.sendMessage((org.bukkit.entity.Player) sender, TextMode.Err, Messages.ShapedClaimsDisabled);
                        }
                        return true;
                    }
                    if (sender instanceof org.bukkit.entity.Player
                            && (!((org.bukkit.entity.Player) sender).hasPermission("griefprevention.shapedclaims")
                            || !((org.bukkit.entity.Player) sender).hasPermission("griefprevention.claims"))) {
                        org.bukkit.entity.Player player = (org.bukkit.entity.Player) sender;
                        GriefPrevention.sendMessage(player, TextMode.Err, Messages.NoPermissionForCommand);
                        return true;
                    }
                    return plugin.handleModeCommand(sender, new String[] { "shaped" });
                }
                return handleMode(sender, args);
            }

            @Override
            public @Nullable List<String> onTabComplete(@NotNull CommandSender sender,
                    @NotNull org.bukkit.command.Command command, @NotNull String alias, @NotNull String[] args) {
                if (!"mode".equalsIgnoreCase(command.getName())) {
                    return java.util.Collections.emptyList();
                }

                // Provide tab completion for mode options
                if (args.length == 1) {
                    String prefix = args[0].toLowerCase();
                    java.util.stream.Stream<String> modes = java.util.Arrays.asList("basic", "2d", "3d").stream();
                    if (ClaimCreateCommandAction.canSuggest3D(plugin, sender)) {
                        modes = java.util.stream.Stream.concat(modes, java.util.stream.Stream.of("basic3d"));
                    }
                    if (plugin.config_claims_allowShapedClaims && !plugin.config_claims_require3DClaims) {
                        modes = java.util.stream.Stream.concat(modes, java.util.stream.Stream.of("shaped"));
                    }
                    if (plugin.config_claims_allowShapedSubClaims) {
                        modes = java.util.stream.Stream.concat(modes, java.util.stream.Stream.of("shapedsubdivide"));
                        if (plugin.config_claims_allow3DSubdivisions
                                && sender.hasPermission("griefprevention.3dshapedsubdivideclaims")
                                && sender.hasPermission("griefprevention.shapedsubdivideclaims")
                                && sender.hasPermission("griefprevention.3dsubdivideclaims")) {
                            modes = java.util.stream.Stream.concat(modes, java.util.stream.Stream.of("3dshaped"));
                        }
                    }
                    return modes
                            .filter(mode -> mode.toLowerCase().startsWith(prefix))
                            .collect(java.util.stream.Collectors.toList());
                }
                return java.util.Collections.emptyList();
            }
        };
    }

    private boolean handleRestrictSubclaim(CommandSender sender, String[] args) {
        // Delegate to existing restrictsubclaim command logic
        return plugin.handleRestrictSubclaimCommand(sender, args);
    }

    private boolean handleExplosions(CommandSender sender, String[] args) {
        return plugin.handleClaimExplosionsCommand(sender, args);
    }

    private boolean handleWitherExplosions(CommandSender sender, String[] args) {
        return plugin.handleWitherExplosionsCommand(sender, args);
    }

    private boolean handlePvp(CommandSender sender, String[] args) {
        return plugin.handleClaimPvpCommand(sender, args);
    }

    private boolean handleAlerts(CommandSender sender, String[] args) {
        return plugin.handleClaimAlertsCommand(sender, args);
    }

    private boolean handleAlertsStandalone(CommandSender sender, String[] args) {
        return plugin.handleClaimToggleAlertsCommand(sender, args);
    }

    private TabExecutor createAlertsTabExecutor() {
        return new TabExecutor() {
            @Override
            public boolean onCommand(@NotNull CommandSender sender, @NotNull org.bukkit.command.Command command,
                    @NotNull String alias, @NotNull String[] args) {
                return handleAlerts(sender, args);
            }

            @Override
            public @Nullable List<String> onTabComplete(@NotNull CommandSender sender,
                    @NotNull org.bukkit.command.Command command, @NotNull String alias, @NotNull String[] args) {
                if (args.length == 1) {
                    return java.util.Arrays.asList("on", "off").stream()
                            .filter(option -> option.startsWith(args[0].toLowerCase()))
                            .collect(java.util.stream.Collectors.toList());
                }
                return java.util.Collections.emptyList();
            }
        };
    }

    private TabExecutor createAlertsStandaloneTabExecutor() {
        return new TabExecutor() {
            @Override
            public boolean onCommand(@NotNull CommandSender sender, @NotNull org.bukkit.command.Command command,
                    @NotNull String alias, @NotNull String[] args) {
                return handleAlertsStandalone(sender, args);
            }

            @Override
            public @Nullable List<String> onTabComplete(@NotNull CommandSender sender,
                    @NotNull org.bukkit.command.Command command, @NotNull String alias, @NotNull String[] args) {
                if (args.length == 1) {
                    return java.util.Arrays.asList("on", "off").stream()
                            .filter(option -> option.startsWith(args[0].toLowerCase()))
                            .collect(java.util.stream.Collectors.toList());
                }
                return java.util.Collections.emptyList();
            }
        };
    }

    private TabExecutor createExplosionsTabExecutor() {
        return new TabExecutor() {
            @Override
            public boolean onCommand(@NotNull CommandSender sender, @NotNull org.bukkit.command.Command command,
                    @NotNull String alias, @NotNull String[] args) {
                return handleExplosions(sender, args);
            }

            @Override
            public @Nullable List<String> onTabComplete(@NotNull CommandSender sender,
                    @NotNull org.bukkit.command.Command command, @NotNull String alias, @NotNull String[] args) {
                if (args.length == 1) {
                    return java.util.Arrays.asList("on", "off").stream()
                            .filter(option -> option.startsWith(args[0].toLowerCase()))
                            .collect(java.util.stream.Collectors.toList());
                }
                return java.util.Collections.emptyList();
            }
        };
    }

    private TabExecutor createWitherExplosionsTabExecutor() {
        return new TabExecutor() {
            @Override
            public boolean onCommand(@NotNull CommandSender sender, @NotNull org.bukkit.command.Command command,
                    @NotNull String alias, @NotNull String[] args) {
                return handleWitherExplosions(sender, args);
            }

            @Override
            public @Nullable List<String> onTabComplete(@NotNull CommandSender sender,
                    @NotNull org.bukkit.command.Command command, @NotNull String alias, @NotNull String[] args) {
                if (args.length == 1) {
                    return java.util.Arrays.asList("on", "off").stream()
                            .filter(option -> option.startsWith(args[0].toLowerCase()))
                            .collect(java.util.stream.Collectors.toList());
                }
                return java.util.Collections.emptyList();
            }
        };
    }

    private TabExecutor createPvpTabExecutor() {
        return new TabExecutor() {
            @Override
            public boolean onCommand(@NotNull CommandSender sender, @NotNull org.bukkit.command.Command command,
                    @NotNull String alias, @NotNull String[] args) {
                return handlePvp(sender, args);
            }

            @Override
            public @Nullable List<String> onTabComplete(@NotNull CommandSender sender,
                    @NotNull org.bukkit.command.Command command, @NotNull String alias, @NotNull String[] args) {
                if (args.length == 1) {
                    return java.util.Arrays.asList("true", "false", "on", "off", "enable", "disable").stream()
                            .filter(option -> option.startsWith(args[0].toLowerCase()))
                            .collect(java.util.stream.Collectors.toList());
                }
                if (args.length == 2) {
                    return java.util.Arrays.asList("confirm").stream()
                            .filter(option -> option.startsWith(args[1].toLowerCase()))
                            .collect(java.util.stream.Collectors.toList());
                }
                return java.util.Collections.emptyList();
            }
        };
    }

    private org.bukkit.command.TabExecutor createBuyBlocksTabExecutor() {
        return new org.bukkit.command.TabExecutor() {
            @Override
            public boolean onCommand(@NotNull CommandSender sender, @NotNull org.bukkit.command.Command command, @NotNull String label, String[] args) {
                return handleBuyBlocks(sender, args);
            }

            @Override
            public java.util.List<String> onTabComplete(@NotNull CommandSender sender, @NotNull org.bukkit.command.Command command, @NotNull String label, String[] args) {
                if (args.length == 1) {
                    java.util.List<String> result = java.util.Arrays.asList("10", "50", "100", "500", "1000").stream()
                            .filter(s -> s.startsWith(args[0]))
                            .collect(java.util.stream.Collectors.toList());
                    return result;
                }
                return java.util.Collections.emptyList();
            }
        };
    }

    private org.bukkit.command.TabExecutor createSellBlocksTabExecutor() {
        return new org.bukkit.command.TabExecutor() {
            @Override
            public boolean onCommand(@NotNull CommandSender sender, @NotNull org.bukkit.command.Command command, @NotNull String label, String[] args) {
                return handleSellBlocks(sender, args);
            }

            @Override
            public java.util.List<String> onTabComplete(@NotNull CommandSender sender, @NotNull org.bukkit.command.Command command, @NotNull String label, String[] args) {
                if (args.length == 1) {
                    java.util.List<String> result = java.util.Arrays.asList("10", "50", "100", "500", "1000").stream()
                            .filter(s -> s.startsWith(args[0]))
                            .collect(java.util.stream.Collectors.toList());
                    return result;
                }
                return java.util.Collections.emptyList();
            }
        };
    }

    private boolean handleBuyBlocks(CommandSender sender, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(plugin.dataStore.getMessage(Messages.CommandRequiresPlayer));
            return true;
        }
        Player player = (Player) sender;

        // Check if economy is enabled in config
        if (!plugin.config_economy_claimBlocksEnabled) {
            GriefPrevention.sendMessage(player, TextMode.Err, Messages.EconomyDisabled);
            return true;
        }

        // Check for Vault economy
        net.milkbowl.vault.economy.Economy economy = getEconomy();
        if (economy == null) {
            GriefPrevention.sendMessage(player, TextMode.Err, Messages.EconomyNoVault);
            return true;
        }

        // Parse amount argument
        if (args.length < 1) {
            GriefPrevention.sendMessage(player, TextMode.Err, Messages.EconomyBuyBlocksUsage);
            return true;
        }

        int amount;
        try {
            amount = Integer.parseInt(args[0]);
            if (amount <= 0) throw new NumberFormatException();
        } catch (NumberFormatException e) {
            GriefPrevention.sendMessage(player, TextMode.Err, Messages.EconomyInvalidAmount);
            return true;
        }

        PlayerData playerData = plugin.dataStore.getPlayerData(player.getUniqueId());
        int bonusLimit = plugin.config_economy_claimBlocksMaxBonus;
        if (bonusLimit <= 0) bonusLimit = Integer.MAX_VALUE;
        if ((long) playerData.getBonusClaimBlocks() + amount > bonusLimit) {
            GriefPrevention.sendMessage(player, TextMode.Err, Messages.MaxBonusReached,
                    String.valueOf(amount), String.valueOf(bonusLimit));
            return true;
        }

        // Calculate cost
        double cost = amount * plugin.config_economy_claimBlocksPurchaseCost;
        double balance = economy.getBalance(player);

        if (balance < cost) {
            GriefPrevention.sendMessage(player, TextMode.Err, Messages.EconomyNotEnoughMoney,
                    String.format("%.2f", cost), String.format("%.2f", balance));
            return true;
        }

        // Direct purchase. The hopper confirmation GUI has been migrated to
        // GPExpansion; when that plugin is present it registers its own
        // /buyclaimblocks and takes priority, so this fallback path is used
        // only for the /claim buyblocks alias or when GPExpansion is absent.
        net.milkbowl.vault.economy.EconomyResponse withdrawal = economy.withdrawPlayer(player, cost);
        if (!withdrawal.transactionSuccess()) {
            GriefPrevention.sendMessage(player, TextMode.Err, Messages.EconomyNotEnoughMoney,
                    String.format("%.2f", cost), String.format("%.2f", balance));
            return true;
        }

        // A GPSend credit may have arrived during the Vault call.
        if (!playerData.tryAdjustBonusClaimBlocks(amount, bonusLimit)) {
            if (!economy.depositPlayer(player, cost).transactionSuccess()) {
                plugin.getLogger().severe("Failed to refund " + cost + " to " + player.getUniqueId()
                        + " after a claim block purchase exceeded the bonus limit.");
            }
            GriefPrevention.sendMessage(player, TextMode.Err, Messages.MaxBonusReached,
                    String.valueOf(amount), String.valueOf(bonusLimit));
            return true;
        }
        plugin.dataStore.savePlayerData(player.getUniqueId(), playerData);

        int newTotal = playerData.getRemainingClaimBlocks();
        GriefPrevention.sendMessage(player, TextMode.Success, Messages.EconomyBuyBlocksConfirmation,
                String.valueOf(amount), String.format("%.2f", cost), String.valueOf(newTotal));

        return true;
    }

    private boolean handleSellBlocks(CommandSender sender, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(plugin.dataStore.getMessage(Messages.CommandRequiresPlayer));
            return true;
        }
        Player player = (Player) sender;

        // Check if economy is enabled in config
        if (!plugin.config_economy_claimBlocksEnabled) {
            GriefPrevention.sendMessage(player, TextMode.Err, Messages.EconomyDisabled);
            return true;
        }

        // Check for Vault economy
        net.milkbowl.vault.economy.Economy economy = getEconomy();
        if (economy == null) {
            GriefPrevention.sendMessage(player, TextMode.Err, Messages.EconomyNoVault);
            return true;
        }

        // Parse amount argument
        if (args.length < 1) {
            GriefPrevention.sendMessage(player, TextMode.Err, Messages.EconomySellBlocksUsage);
            return true;
        }

        int amount;
        try {
            amount = Integer.parseInt(args[0]);
            if (amount <= 0) throw new NumberFormatException();
        } catch (NumberFormatException e) {
            GriefPrevention.sendMessage(player, TextMode.Err, Messages.EconomyInvalidAmount);
            return true;
        }

        // Check if player has enough blocks to sell
        PlayerData playerData = plugin.dataStore.getPlayerData(player.getUniqueId());
        int availableBlocks = playerData.getRemainingClaimBlocks();

        if (availableBlocks < amount) {
            GriefPrevention.sendMessage(player, TextMode.Err, Messages.EconomyNotEnoughBlocks,
                    String.valueOf(amount), String.valueOf(availableBlocks));
            return true;
        }

        // Calculate value
        double value = amount * plugin.config_economy_claimBlocksSellValue;

        playerData.spendClaimBlocks(amount);
        plugin.dataStore.savePlayerData(player.getUniqueId(), playerData);

        economy.depositPlayer(player, value);

        int newTotal = playerData.getRemainingClaimBlocks();
        GriefPrevention.sendMessage(player, TextMode.Success, Messages.EconomySellBlocksConfirmation,
                String.valueOf(amount), String.format("%.2f", value), String.valueOf(newTotal));

        return true;
    }

    private net.milkbowl.vault.economy.Economy getEconomy() {
        try {
            if (plugin.getServer().getPluginManager().getPlugin("Vault") == null) {
                return null;
            }
            @SuppressWarnings("null")
            org.bukkit.plugin.RegisteredServiceProvider<net.milkbowl.vault.economy.Economy> rsp =
                    plugin.getServer().getServicesManager().getRegistration(net.milkbowl.vault.economy.Economy.class);
            if (rsp == null) return null;
            return rsp.getProvider();
        } catch (NoClassDefFoundError e) {
            return null;
        }
    }

    private boolean handleAbandon(CommandSender sender, String[] args) {
        if (args.length > 0 && "all".equalsIgnoreCase(args[0])) {
            if (!GriefPrevention.checkCommandPermission(sender, "griefprevention.abandonallclaims")) return true;
            return plugin.abandonAllClaimsHandler(sender);
        }
        if (args.length > 0 && "toplevel".equalsIgnoreCase(args[0])) {
            if (!GriefPrevention.checkCommandPermission(sender, "griefprevention.abandontoplevelclaim")) return true;
            if (sender instanceof Player) {
                return plugin.abandonClaimHandler((Player) sender, true);
            }
            return false;
        }
        if (!GriefPrevention.checkCommandPermission(sender, "griefprevention.abandonclaim")) return true;
        if (sender instanceof Player) {
            return plugin.abandonClaimHandler((Player) sender, false);
        }
        return false;
    }

    // Wraps a handler so it checks the command's own permission node first.
    private java.util.function.@NotNull BiFunction<CommandSender, String[], Boolean> requires(
            @NotNull String permission,
            java.util.function.@NotNull BiFunction<CommandSender, String[], Boolean> handler) {
        return (sender, args) -> !GriefPrevention.checkCommandPermission(sender, permission) || handler.apply(sender, args);
    }

    private @NotNull TabExecutor requires(@NotNull String permission, @NotNull TabExecutor executor) {
        return new TabExecutor() {
            @Override
            public boolean onCommand(@NotNull CommandSender sender, @NotNull org.bukkit.command.Command command,
                    @NotNull String label, @NotNull String[] args) {
                return !GriefPrevention.checkCommandPermission(sender, permission)
                        || executor.onCommand(sender, command, label, args);
            }

            @Override
            public @Nullable List<String> onTabComplete(@NotNull CommandSender sender,
                    @NotNull org.bukkit.command.Command command, @NotNull String alias, @NotNull String[] args) {
                if (sender instanceof Player && !sender.hasPermission(permission)) {
                    return java.util.Collections.emptyList();
                }
                return executor.onTabComplete(sender, command, alias, args);
            }
        };
    }

    // /claim transfer shares /transferclaim's handler: players give away their own claims, and staff
    // with griefprevention.transferclaim.others transfer any claim.
    private boolean handleTransfer(CommandSender sender, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(plugin.dataStore.getMessage(Messages.CommandRequiresPlayer));
            return true;
        }
        return plugin.handleTransferClaimCommand((Player) sender, args);
    }

    private boolean handleSiege(CommandSender sender, String[] args) {
        if (!(sender instanceof Player)) return false;
        Player attacker = (Player) sender;
        if (!attacker.hasPermission("griefprevention.siege")) {
            GriefPrevention.sendMessage(attacker, TextMode.Err, Messages.NoPermissionForCommand);
            return true;
        }
        if (!plugin.siegeEnabledForWorld(attacker.getWorld())) {
            GriefPrevention.sendMessage(attacker, TextMode.Err, Messages.NonSiegeWorld);
            return true;
        }
        if (args.length > 1) return false;

        PlayerData attackerData = plugin.dataStore.getPlayerData(attacker.getUniqueId());
        if (attackerData.siegeData != null) {
            GriefPrevention.sendMessage(attacker, TextMode.Err, Messages.AlreadySieging);
            return true;
        }
        if (attackerData.pvpImmune) {
            GriefPrevention.sendMessage(attacker, TextMode.Err, Messages.CantFightWhileImmune);
            return true;
        }

        Player defender = null;
        if (args.length == 1) defender = plugin.getServer().getPlayer(args[0]);
        else if (!attackerData.lastPvpPlayer.isEmpty()) defender = plugin.getServer().getPlayer(attackerData.lastPvpPlayer);
        if (defender == null) {
            if (args.length == 1) {
                GriefPrevention.sendMessage(attacker, TextMode.Err, Messages.PlayerNotFound2);
                return true;
            }
            return false;
        }
        if (attacker.getUniqueId().equals(defender.getUniqueId())) {
            GriefPrevention.sendMessage(attacker, TextMode.Err, Messages.NoSiegeYourself);
            return true;
        }

        final Player scheduledDefender = defender;
        final Location attackerLocation = attacker.getLocation().clone();
        SchedulerUtil.runLaterEntity(plugin, scheduledDefender,
                () -> completeSiegeStart(attacker, attackerLocation, scheduledDefender), 1L);
        return true;
    }

    private void completeSiegeStart(Player attacker, Location attackerLocation, Player defender) {
        PlayerData attackerData = plugin.dataStore.getPlayerData(attacker.getUniqueId());
        if (attackerData.siegeData != null) return;

        if (defender.hasPermission("griefprevention.siegeimmune")) {
            sendSiegeMessage(attacker, TextMode.Err, Messages.SiegeImmune);
            return;
        }

        PlayerData defenderData = plugin.dataStore.getPlayerData(defender.getUniqueId());
        if (defenderData.siegeData != null) {
            sendSiegeMessage(attacker, TextMode.Err, Messages.AlreadyUnderSiegePlayer, defender.getName());
            return;
        }
        if (defenderData.pvpImmune) {
            sendSiegeMessage(attacker, TextMode.Err, Messages.NoSiegeDefenseless);
            return;
        }

        Claim defenderClaim = plugin.dataStore.getClaimAt(defender.getLocation(), false, null);
        if (defenderClaim == null
                || defenderClaim.checkPermission(defender, ClaimPermission.Access, null) != null) {
            sendSiegeMessage(attacker, TextMode.Err, Messages.NotSiegableThere, defender.getName());
            return;
        }
        if (!defenderClaim.isNear(attackerLocation, 25)) {
            sendSiegeMessage(attacker, TextMode.Err, Messages.SiegeTooFarAway);
            return;
        }
        if (defenderClaim.siegeData != null) {
            sendSiegeMessage(attacker, TextMode.Err, Messages.AlreadyUnderSiegeArea);
            return;
        }
        if (defenderClaim.isAdminClaim()) {
            sendSiegeMessage(attacker, TextMode.Err, Messages.NoSiegeAdminClaim);
            return;
        }
        if (plugin.dataStore.onCooldown(attacker, defender, defenderClaim)) {
            sendSiegeMessage(attacker, TextMode.Err, Messages.SiegeOnCooldown);
            return;
        }

        plugin.dataStore.startSiege(attacker, defender, defenderClaim);
        GriefPrevention.sendMessage(defender, TextMode.Warn, Messages.SiegeAlert, attacker.getName());
        sendSiegeMessage(attacker, TextMode.Success, Messages.SiegeConfirmed, defender.getName());
    }

    private void sendSiegeMessage(Player player, org.bukkit.ChatColor color, Messages message, String... arguments) {
        SchedulerUtil.runLaterEntity(plugin, player,
                () -> GriefPrevention.sendMessage(player, color, message, arguments), 1L);
    }

    private boolean handleTrapped(CommandSender sender, String[] args) {
        if (sender instanceof Player) {
            return plugin.handleTrappedCommand((Player) sender, args);
        } else {
            return false;
        }
    }

    private boolean handleExpand(CommandSender sender, String[] args) {
        if (sender instanceof Player) {
            return plugin.handleExtendClaimCommand((Player) sender, args);
        } else {
            return false;
        }
    }

    private boolean handleScrollResize(CommandSender sender, String[] args) {
        if (!(sender instanceof Player)) {
            return false;
        }

        Player player = (Player) sender;
        if (!player.hasPermission("griefprevention.scrollresize")) {
            GriefPrevention.sendMessage(player, TextMode.Err, Messages.NoPermissionForCommand);
            return true;
        }

        plugin.scrollResizeHandler.start(player);
        return true;
    }

    private boolean handleHelp(CommandSender sender, String[] args) {
        sendHelpMessage(sender, args);
        return true;
    }
}
