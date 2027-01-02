package com.griefprevention.fabric;

import com.griefprevention.claims.ClaimBlockConfigCodec;
import com.griefprevention.claims.ClaimBlockConfigException;
import com.griefprevention.claims.ClaimBlockSettings;
import com.griefprevention.claims.ClaimKit;
import com.griefprevention.claims.ClaimKitCooldown;
import com.griefprevention.compat.Compat;
import com.griefprevention.persistence.ClaimFileStore;
import org.jetbrains.annotations.NotNull;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Locale;

final class FabricDataFolder
{
    static final String LOCATION_MIGRATION_MARKER = "_fabricDataLocation";
    private static final String LOCATION_MIGRATION_MARKER_CONTENT =
            "version=1\n"
                    + "source=config/GriefPreventionData\n"
                    + "destination=plugins/GriefPreventionData\n";

    private static final ClaimBlockConfigCodec CLAIM_BLOCK_CONFIG_CODEC = new ClaimBlockConfigCodec();
    private static final String DEFAULT_CONFIG_TEMPLATE =
            "# GriefPrevention3D Fabric uses the same data folder name and top-level config shape as the Paper plugin.\n"
                    + "# Only the options wired by the Fabric port are active right now; /gpreload rereads the claim tool,\n"
                    + "# visualization, fire, fluid, piston, combat, block-use, raid-trigger and claim expiration options.\n"
                    + "GriefPrevention:\n"
                    + "  ConfigVersion: 1\n"
                    + "  BlockLandClaimExplosions: true\n"
                    + "  BlockSurfaceCreeperExplosions: true\n"
                    + "  BlockSurfaceOtherExplosions: true\n"
                    + "  PistonMovement: CLAIMS_ONLY\n"
                    + "  EndermenMoveBlocks: false\n"
                    + "  SilverfishBreakBlocks: false\n"
                    + "  CreaturesTrampleCrops: false\n"
                    + "  RabbitsEatCrops: true\n"
                    + "  LimitTreeGrowth: false\n"
                    + "  PvP:\n"
                    + "    ProtectFreshSpawns: true\n"
                    + "    CombatTimeoutSeconds: 15\n"
                    + "    AntiBorderHopping:\n"
                    + "      Enabled: false\n"
                    + "      BlockTeleports: true\n"
                    + "      ShowBarrier: true\n"
                    + "      BarrierRadius: 4\n"
                    + "      PushBackForce: 0.6\n"
                    + "    AllowContainerAccess: false\n"
                    + "    AllowRespawnAnchor: false\n"
                    + "    ProtectPlayersInLandClaims:\n"
                    + "      PlayerOwnedClaims: true\n"
                    + "      AdministrativeClaims: true\n"
                    + "      AdministrativeSubdivisions: true\n"
                    + "  ProtectItemsDroppedOnDeath:\n"
                    + "    PvPWorlds: false\n"
                    + "    NonPvPWorlds: true\n"
                    + "  Claims:\n"
                    + "    InitialBlocks: %d\n"
                    + "    Claim Blocks Accrued Per Hour:\n"
                    + "      Default: %d\n"
                    + "    Max Accrued Claim Blocks:\n"
                    + "      Default: %d\n"
                    + "    Accrued Idle Threshold: %d\n"
                    + "    AccruedIdlePercent: %d\n"
                    + "    MaximumNumberOfClaimsPerPlayer: %d\n"
                    + "    AbandonReturnRatio: %s\n"
                    + "    Mode:\n"
                    + "      world: Survival\n"
                    + "      world_nether: Disabled\n"
                    + "      world_the_end: Disabled\n"
                    + "    InvestigationTool: STICK\n"
                    + "    ModificationTool: GOLDEN_SHOVEL\n"
                    + "    ClaimKit:\n"
                    + "      - '" + String.join("'\n      - '", ClaimKit.DEFAULT_ITEMS) + "'\n"
                    + "    ClaimKitDelay: " + ClaimKitCooldown.DEFAULT_SECONDS + "\n"
                    + "    MinimumWidth: 5\n"
                    + "    MinimumArea: 100\n"
                    + "    AllowNestedSubClaims: false\n"
                    + "    AllowBasicClaims: true\n"
                    + "    Allow3DClaims: false\n"
                    + "    Use2DClaimBlockCostFor3DClaims: %b\n"
                    + "    Minimum3DClaimSize: 5\n"
                    + "    Maximum3DClaimHeight: 0\n"
                    + "    Allow3DSubdivisions: true\n"
                    + "    AllowShapedClaims: false\n"
                    + "    AllowShapedSubClaims: false\n"
                    + "    ShapedMinimumWidth: 1\n"
                    + "    ShapedMinimumArea: 25\n"
                    + "    AllowTrappedInAdminClaims: false\n"
                    + "    EnderPearlsRequireAccessTrust: true\n"
                    + "    RefundDeniedEnderPearls: true\n"
                    + "    RaidTriggersRequireBuildTrust: true\n"
                    + "    PreventCushionMount: false\n"
                    + "    ProtectBrittleIce: true\n"
                    + "    HoppersRequireBuildTrust: false\n"
                    + "    UseClaimSelectSessions: true\n"
                    + "    UseClaimSelectedMessages: false\n"
                    + "    FireSpreadsInClaims: false\n"
                    + "    FireDamagesInClaims: false\n"
                    + "    ProtectCreatures: true\n"
                    + "    RavagersBreakBlocks: true\n"
                    + "    PreventTheft: true\n"
                    + "    SignsRequireBuildTrust: false\n"
                    + "    VehiclesRequireBuildTrust: true\n"
                    + "    PreventBlockPlaceClimbing: false\n"
                    + "    LockWoodenDoors: false\n"
                    + "    LockTrapDoors: false\n"
                    + "    LockFenceGates: true\n"
                    + "    PreventButtonsSwitches: true\n"
                    + "    LecternReadingRequiresAccessTrust: true\n"
                    + "    TransferClaim:\n"
                    + "      Enabled: false\n"
                    + "      Price: 0.0\n"
                    + "    PvPToggle:\n"
                    + "      Claim:\n"
                    + "        Enabled: false\n"
                    + "      Subdivision:\n"
                    + "        Enabled: false\n"
                    + "    AutomaticNewPlayerClaimsRadius: 4\n"
                    + "    Expiration:\n"
                    + "      ChestClaimDays: 7\n"
                    + "      UnusedClaimDays: 0\n"
                    + "      AllClaims:\n"
                    + "        DaysInactive: 60\n"
                    + "        ExceptWhenOwnerHasTotalClaimBlocks: 10000\n"
                    + "        ExceptWhenOwnerHasBonusClaimBlocks: 5000\n"
                    + "      AutomaticNatureRestoration:\n"
                    + "        SurvivalWorlds: false\n"
                    + "  Advanced:\n"
                    + "    ClaimExpirationCheckRate: 60\n"
                    + "  Economy:\n"
                    + "    ClaimBlocksEnabled: false\n"
                    + "    ClaimBlocksMaxBonus: 0\n"
                    + "    ClaimBlocksPurchaseCost: 1.0\n"
                    + "    ClaimBlocksSellValue: 0.5\n"
                    + "  AutoIgnoreClaims: false\n"
                    + "  RequireIgnoreClaimsInAdminClaims: false\n"
                    + "  VisualizationGlow: false\n"
                    + "  FireSpreads: false\n"
                    + "  FireDestroys: false\n";
    private static final String DEFAULT_CONFIG = defaultConfig(ClaimBlockSettings.upstreamDefaults());

    private static final String DEFAULT_MESSAGES = defaultMessages();

    /** Generate valid YAML from the shared defaults so regex escapes and new keys cannot drift. */
    private static String defaultMessages()
    {
        StringBuilder yaml = new StringBuilder("# GriefPrevention3D Fabric message defaults.\nMessages:\n");
        for (com.griefprevention.messages.MessageKey key : com.griefprevention.messages.MessageKey.values())
        {
            String text = key.defaultValue().replace("\\", "\\\\").replace("\"", "\\\"")
                    .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
            yaml.append("  ").append(key.key()).append(": \"").append(text).append("\"\n");
        }
        for (String level : new String[] {"Unclaimed", "Owner", "Manager", "Builder", "Access", "Container", "Untrusted"})
        {
            yaml.append("  PlaceholderTrustLevel").append(level).append(": \"").append(level).append("\"\n");
        }
        return yaml.toString();
    }

    private FabricDataFolder()
    {
    }

    /**
     * Resolves the Paper-compatible datastore location, importing the previous Fabric-only
     * location after a complete validation when necessary.
     */
    static @NotNull Path resolveSharedDataFolder(
            @NotNull Path gameDirectory,
            @NotNull Path configDirectory,
            @NotNull Logger logger)
    {
        Path shared = gameDirectory.resolve("plugins").resolve("GriefPreventionData").normalize();
        Path previousFabric = configDirectory.resolve("GriefPreventionData").normalize();
        if (shared.toAbsolutePath().normalize().equals(previousFabric.toAbsolutePath().normalize()))
        {
            return shared;
        }

        boolean sharedExists = existsWithoutFollowingLinks(shared);
        boolean previousExists = existsWithoutFollowingLinks(previousFabric);
        requireDirectoryWhenPresent(shared, sharedExists, "shared Paper/Fabric datastore");
        requireDirectoryWhenPresent(previousFabric, previousExists, "previous Fabric datastore");

        if (sharedExists)
        {
            if (previousExists && !hasLocationMigrationMarker(shared))
            {
                throw new IllegalStateException(
                        "Both " + shared + " and " + previousFabric + " contain GriefPrevention data, "
                                + "but no completed location-migration marker exists. Refusing to choose a datastore."
                );
            }
            if (previousExists)
            {
                logger.info(
                        "Using shared GriefPrevention datastore {}; the previous Fabric copy remains at {} as a rollback backup.",
                        shared,
                        previousFabric
                );
            }
            return shared;
        }

        if (!previousExists)
        {
            return shared;
        }

        return importPreviousFabricData(previousFabric, shared, logger);
    }

    private static @NotNull Path importPreviousFabricData(
            @NotNull Path source,
            @NotNull Path destination,
            @NotNull Logger logger)
    {
        Path staged = null;
        boolean promoted = false;
        try
        {
            Path parent = destination.getParent();
            Files.createDirectories(parent);
            staged = Files.createTempDirectory(parent, ".GriefPreventionData.import-");
            ClaimFileStore.copyRecursively(source, staged);

            // This validates the complete graph, schema, IDs, and player-data layout before the
            // shared path becomes visible. Any required schema normalization happens only in the copy.
            ClaimFileStore.load(staged, logger::info);
            Compat.writeString(
                    staged.resolve(LOCATION_MIGRATION_MARKER),
                    LOCATION_MIGRATION_MARKER_CONTENT,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.WRITE
            );

            Files.move(staged, destination, StandardCopyOption.ATOMIC_MOVE);
            promoted = true;
            logger.info(
                    "Imported and validated GriefPrevention data from {} to shared datastore {}; "
                            + "the source was retained as a rollback backup.",
                    source,
                    destination
            );
            return destination;
        }
        catch (IOException | IllegalStateException exception)
        {
            throw new IllegalStateException(
                    "Could not safely import the previous Fabric datastore from " + source
                            + " to " + destination + "; the source was left untouched.",
                    exception
            );
        }
        finally
        {
            if (!promoted && staged != null)
            {
                ClaimFileStore.deleteRecursivelyQuietly(staged);
            }
        }
    }

    private static boolean existsWithoutFollowingLinks(@NotNull Path path)
    {
        return Files.exists(path, LinkOption.NOFOLLOW_LINKS);
    }

    private static void requireDirectoryWhenPresent(
            @NotNull Path path,
            boolean present,
            @NotNull String description)
    {
        if (present && !Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS))
        {
            throw new IllegalStateException("The " + description + " is not a regular directory: " + path);
        }
    }

    private static boolean hasLocationMigrationMarker(@NotNull Path dataFolder)
    {
        Path marker = dataFolder.resolve(LOCATION_MIGRATION_MARKER);
        if (!Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS))
        {
            return false;
        }
        try
        {
            return LOCATION_MIGRATION_MARKER_CONTENT.equals(
                    Compat.readString(marker)
            );
        }
        catch (IOException exception)
        {
            return false;
        }
    }

    static void ensureDefaults(@NotNull Path dataFolder, @NotNull Logger logger)
    {
        try
        {
            Files.createDirectories(dataFolder);
        }
        catch (IOException e)
        {
            logger.warn("Could not create the Fabric data folder {}.", dataFolder, e);
            return;
        }

        Path configFile = dataFolder.resolve("config.yml");
        try
        {
            boolean updated = ensureConfigDefaults(configFile);
            if (updated && Files.exists(configFile))
            {
                logger.info("Added missing Fabric defaults to {} without replacing existing values.", configFile);
            }
        }
        catch (IOException | ClaimBlockConfigException e)
        {
            logger.warn("Could not initialize or update Fabric config defaults in {}.", configFile, e);
        }

        Path messagesFile = dataFolder.resolve("messages.yml");
        try
        {
            ensureFileDefaults(messagesFile, DEFAULT_MESSAGES);
        }
        catch (IOException e)
        {
            logger.warn("Could not initialize or update Fabric message defaults in {}.", messagesFile, e);
        }
    }

    private static boolean ensureConfigDefaults(@NotNull Path file)
            throws IOException, ClaimBlockConfigException
    {
        if (!Files.exists(file))
        {
            Compat.writeString(file, DEFAULT_CONFIG);
            return false;
        }

        String existing = Compat.readString(file);
        ClaimBlockSettings effectiveSettings = CLAIM_BLOCK_CONFIG_CODEC.decode(existing);
        return mergeAndWrite(file, existing, defaultConfig(effectiveSettings));
    }

    private static boolean ensureFileDefaults(@NotNull Path file, @NotNull String defaults)
            throws IOException
    {
        if (!Files.exists(file))
        {
            Compat.writeString(file, defaults);
            return false;
        }

        String existing = Compat.readString(file);
        return mergeAndWrite(file, existing, defaults);
    }

    private static boolean mergeAndWrite(
            @NotNull Path file,
            @NotNull String existing,
            @NotNull String defaults)
            throws IOException
    {
        String merged = YamlDefaultsUpdater.mergeMissing(existing, defaults);
        if (merged.equals(existing))
        {
            return false;
        }
        writeAtomically(file, merged);
        return true;
    }

    private static void writeAtomically(@NotNull Path target, @NotNull String contents)
            throws IOException
    {
        Path writeTarget = Files.isSymbolicLink(target) ? target.toRealPath() : target;
        Path parent = writeTarget.getParent();
        Path temporary = Files.createTempFile(parent, "." + writeTarget.getFileName(), ".tmp");
        try
        {
            Compat.writeString(
                    temporary,
                    contents,
                    StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.WRITE
            );
            try
            {
                Files.move(
                        temporary,
                        writeTarget,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING
                );
            }
            catch (AtomicMoveNotSupportedException ignored)
            {
                Files.move(temporary, writeTarget, StandardCopyOption.REPLACE_EXISTING);
            }
        }
        finally
        {
            Files.deleteIfExists(temporary);
        }
    }

    private static @NotNull String defaultConfig(@NotNull ClaimBlockSettings settings)
    {
        return String.format(
                Locale.ROOT,
                DEFAULT_CONFIG_TEMPLATE,
                settings.initialBlocks(),
                settings.blocksAccruedPerHour(),
                settings.maximumAccruedClaimBlocks(),
                settings.accruedIdleThreshold(),
                settings.accruedIdlePercent(),
                settings.maximumClaimsPerPlayer(),
                Double.toString(settings.abandonReturnRatio()),
                settings.use2DClaimBlockCostFor3DClaims()
        );
    }
}
