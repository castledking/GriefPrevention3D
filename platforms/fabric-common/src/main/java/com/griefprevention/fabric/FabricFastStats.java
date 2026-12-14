package com.griefprevention.fabric;

import com.google.gson.JsonObject;
import com.griefprevention.protection.ExplosionProtectionSettings.ClaimWorldMode;
import dev.faststats.FastStatsContext;
import dev.faststats.Metrics;
import dev.faststats.SimpleContext;
import dev.faststats.config.SimpleConfig;
import dev.faststats.data.Metric;
import dev.faststats.internal.PlatformLoggerFactory;
import net.minecraft.server.MinecraftServer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * FastStats usage reporting for the Fabric and NeoForge adapters.
 *
 * <p>Uses the platform-neutral FastStats core directly instead of the per-release Fabric and
 * NeoForge mod artifacts: the universal jar serves whole Minecraft ranges from one adapter, so a
 * single core shade instantiated here covers every release. The shared config at
 * {@code config/faststats/config.properties} carries FastStats' own opt-outs, and the project token
 * is injected at build time ({@code META-INF/faststats/griefprevention3d.token}); without one the
 * context stays disabled and nothing is sent. Metrics suppliers read {@link FabricSettings} live,
 * so a {@code /gpreload} is reflected in the next submission. Settings that only exist on Bukkit
 * (spam, siege, ban commands, ...) are simply not reported from the adapters; Bukkit runs report
 * the full set.
 */
final class FabricFastStats
{
    private static final AtomicReference<@Nullable MinecraftServer> SERVER = new AtomicReference<>();

    private FabricFastStats()
    {
    }

    static void start(@NotNull ModPlatform platform, @NotNull FabricSettings settings, @NotNull Logger logger)
    {
        PlatformLoggerFactory loggerFactory = new PlatformLoggerFactory((level, throwable, message) -> {
            switch (level)
            {
                case INFO ->
                {
                    if (throwable == null)
                    {
                        logger.info(message);
                    }
                    else
                    {
                        logger.info(message, throwable);
                    }
                }
                case WARN ->
                {
                    if (throwable == null)
                    {
                        logger.warn(message);
                    }
                    else
                    {
                        logger.warn(message, throwable);
                    }
                }
                case ERROR ->
                {
                    if (throwable == null)
                    {
                        logger.error(message);
                    }
                    else
                    {
                        logger.error(message, throwable);
                    }
                }
            }
        });
        SimpleConfig config = SimpleConfig.read(configPath(platform), loggerFactory, false);
        boolean neoForge = "NeoForge".equals(platform.loaderName());
        boolean quilt = !neoForge && platform.isModLoaded("quilt_loader");
        String serverType = quilt ? "Quilt" : platform.loaderName();

        FastStatsContext context = new SimpleContext.Builder(neoForge ? "neoforge" : "fabric")
                .loggerFactory(loggerFactory)
                .config(config)
                .projectName(ModPlatform.MOD_ID)
                .tokenResource(FabricFastStats.class.getClassLoader(), ModPlatform.MOD_ID)
                .clientApplication(false)
                .defaultMetrics((ignored, metrics) -> appendPlatformMetrics(metrics, platform, serverType))
                .metrics(factory -> {
                    addCustomMetrics(factory, settings, platform::loaderName, platform::modVersion);
                    return factory.create();
                })
                .build();
        context.ready();
        platform.onServerStarted(server -> {
            SERVER.set(server);
            if (config.preSubmissionStart(loggerFactory))
            {
                ((SimpleContext) context).startSubmission();
            }
        });
        platform.onServerStopping(server -> {
            SERVER.set(null);
            context.shutdown();
        });
    }

    private static @NotNull Path configPath(@NotNull ModPlatform platform)
    {
        return platform.configDir().resolve("faststats").resolve("config.properties");
    }

    private static void appendPlatformMetrics(@NotNull JsonObject metrics, @NotNull ModPlatform platform, @NotNull String serverType)
    {
        try
        {
            String minecraftVersion = platform.minecraftVersion();
            if (minecraftVersion != null)
            {
                metrics.addProperty("game_version", minecraftVersion);
            }
            String loaderVersion = platform.loaderVersion();
            if (loaderVersion != null)
            {
                metrics.addProperty("platform_version", loaderVersion);
            }
            String modVersion = platform.modVersion();
            if (modVersion != null)
            {
                metrics.addProperty("plugin_version", modVersion);
            }
            metrics.addProperty("server_type", serverType);
            MinecraftServer server = SERVER.get();
            metrics.addProperty("player_count", server == null ? 0 : server.getPlayerCount());
            metrics.addProperty("online_mode", server != null && server.usesAuthentication());
        }
        catch (Throwable ignored)
        {
            // Platform defaults are best-effort; a failure here must never break submission.
        }
    }

    static void addCustomMetrics(
            @NotNull Metrics.Factory factory,
            @NotNull FabricSettings settings,
            @NotNull Supplier<@Nullable String> loaderName,
            @NotNull Supplier<@Nullable String> modVersion)
    {
        for (Metric<?> metric : customMetrics(settings, loaderName, modVersion))
        {
            factory.addMetric(metric);
        }
    }

    static @NotNull java.util.List<Metric<?>> customMetrics(
            @NotNull FabricSettings settings,
            @NotNull Supplier<@Nullable String> loaderName,
            @NotNull Supplier<@Nullable String> modVersion)
    {
        java.util.List<Metric<?>> metrics = new java.util.ArrayList<>();
        metrics.add(Metric.bool("uses_claims", () -> claimsEnabled(settings)));
        metrics.add(Metric.bool("portals_require_build_permission", () -> claimsEnabled(settings)));
        metrics.add(Metric.bool("uses_claims_survival",
                () -> settings.tools().worldModes().containsValue(ClaimWorldMode.SURVIVAL)));
        metrics.add(Metric.bool("uses_claims_creative",
                () -> settings.tools().worldModes().containsValue(ClaimWorldMode.CREATIVE)));
        metrics.add(Metric.bool("fire_spreads", () -> settings.world().fireSpreads()));
        metrics.add(Metric.bool("fire_destroys", () -> settings.world().fireDestroys()));
        metrics.add(Metric.bool("lock_wooden_doors", () -> settings.blockUse().lockWoodenDoors()));
        metrics.add(Metric.bool("lock_fence_gates", () -> settings.blockUse().lockFenceGates()));
        metrics.add(Metric.bool("lock_trapdoors", () -> settings.blockUse().lockTrapDoors()));
        metrics.add(Metric.bool("prevent_buttons_switches", () -> settings.blockUse().preventButtonsSwitches()));
        metrics.add(Metric.bool("lectern_reading_requires_accesstrust",
                () -> settings.blockUse().lecternReadingRequiresAccessTrust()));
        metrics.add(Metric.bool("survival_nature_restoration",
                () -> settings.expiration().automaticNatureRestorationSurvivalWorlds()));
        metrics.add(Metric.string("pistons_only_work_in_claims",
                () -> settings.world().pistonMode().name().toLowerCase(Locale.ROOT).replace('_', ' ')));
        metrics.add(Metric.bool("limit_tree_growth", () -> settings.world().limitTreeGrowth()));
        metrics.add(Metric.string("claim_tool", () -> settings.tools().modificationTool()));
        metrics.add(Metric.string("claim_inspect_tool", () -> settings.tools().investigationTool()));
        metrics.add(Metric.bool("creatures_trample_crops", () -> settings.world().creaturesTrampleCrops()));
        metrics.add(Metric.bool("endermen_move_blocks", () -> settings.world().endermenMoveBlocks()));
        metrics.add(Metric.bool("no_pvp_in_player_claims", () -> settings.world().noCombatInPlayerClaims()));
        metrics.add(Metric.bool("protect_fresh_spawns_pvp", settings::protectFreshSpawns));
        metrics.add(Metric.bool("lock_death_drops_pvp", () -> settings.lockDeathDrops(true)));
        metrics.add(Metric.bool("lock_death_drops_nonpvp", () -> settings.lockDeathDrops(false)));
        metrics.add(Metric.string("bukkit_impl", loaderName::get));
        metrics.add(Metric.string("build_version_format", () -> {
            String version = modVersion.get();
            return version != null && version.matches("[0-9]+\\.[0-9]+\\.[0-9]+") ? "Release format" : "Other format";
        }));
        metrics.add(Metric.bool("prevent_theft", () -> settings.blockUse().preventTheft()));
        metrics.add(Metric.bool("uses_claimblock_economy",
                () -> settings.economy().claimBlocksEnabled()
                        && (settings.economy().claimBlocksPurchaseCost() > 0 || settings.economy().claimBlocksSellValue() > 0)));
        metrics.add(Metric.bool("silverfish_break_blocks", () -> settings.world().silverfishBreakBlocks()));
        metrics.add(Metric.bool("rabbits_eat_crops", () -> settings.world().rabbitsEatCrops()));
        metrics.add(Metric.bool("ravagers_break_blocks", () -> settings.world().ravagersBreakBlocks()));
        metrics.add(Metric.bool("protect_creatures", () -> settings.world().protectCreatures()));
        metrics.add(Metric.bool("ender_pearls_require_accesstrust",
                () -> settings.enderPearls().requireAccessTrust()));
        metrics.add(Metric.bool("raid_triggers_require_buildtrust", settings::raidTriggersRequireBuildTrust));
        metrics.add(Metric.bool("allow_3d_subdivisions", () -> settings.tools().allow3DSubdivisions()));
        metrics.add(Metric.bool("allow_shaped_claims", () -> settings.tools().shaped().allowShapedClaims()));
        metrics.add(Metric.bool("allow_shaped_subdivisions",
                () -> settings.tools().shaped().allowShapedSubdivisions()));
        metrics.add(Metric.bool("visualization_glow", () -> settings.tools().visualizationGlow()));
        metrics.add(Metric.bool("auto_ignore_claims", settings::autoIgnoreClaimsEnabled));
        metrics.add(Metric.bool("claim_pvp_toggle", () -> settings.world().pvpToggleForClaims()));
        metrics.add(Metric.bool("subdivision_pvp_toggle", () -> settings.world().pvpToggleForSubdivisions()));
        metrics.add(Metric.bool("signs_require_build_trust", settings::signsRequireBuildTrust));
        metrics.add(Metric.bool("vehicles_require_build_trust", settings::vehiclesRequireBuildTrust));
        metrics.add(Metric.bool("protect_brittle_ice", settings::protectBrittleIce));
        return metrics;
    }

    private static boolean claimsEnabled(@NotNull FabricSettings settings)
    {
        return settings.tools().worldModes().values().stream()
                .anyMatch(mode -> mode != ClaimWorldMode.DISABLED);
    }
}
