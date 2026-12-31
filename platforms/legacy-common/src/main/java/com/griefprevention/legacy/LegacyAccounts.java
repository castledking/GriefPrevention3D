package com.griefprevention.legacy;

import com.griefprevention.claims.ClaimBlockAccrual;
import com.griefprevention.claims.ClaimBlockBalance;
import com.griefprevention.claims.ClaimBlockConfigCodec;
import com.griefprevention.claims.ClaimBlockConfigException;
import com.griefprevention.claims.ClaimBlockCost;
import com.griefprevention.claims.ClaimBlockSettings;
import com.griefprevention.claims.ClaimKit;
import com.griefprevention.claims.ClaimKitCooldown;
import com.griefprevention.claims.ClaimSnapshot;
import com.griefprevention.claims.PlayerClaimBlockAccount;
import com.griefprevention.compat.Compat;
import com.griefprevention.persistence.ClaimFileStore;
import com.griefprevention.persistence.PlayerDataDocument;
import com.griefprevention.persistence.PlayerDataDocumentCodec;
import com.griefprevention.persistence.PlayerDataFormatException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** The caller supplies active minutes. Persist deliveries immediately in the standard player record. */
final class LegacyAccounts
{
    private final PlayerDataDocumentCodec codec = new PlayerDataDocumentCodec();
    private final Map<UUID, Integer> minutes = new HashMap<>();
    private final ClaimBlockSettings settings;
    final ClaimKit kit;
    final long kitDelay;
    private final Path folder;

    LegacyAccounts(Path data) throws IOException
    {
        folder = data.resolve("PlayerData");
        Path config = data.resolve("config.yml");
        seed(config, false);
        String yaml = Compat.readString(config);
        ClaimKit configured;
        long delay = 0;
        try
        {
            configured = ClaimKit.decode(yaml);
            delay = ClaimKitCooldown.decode(yaml);
        }
        catch (IllegalArgumentException invalid)
        {
            // A malformed kit must not prevent claim protection from starting.
            java.util.logging.Logger.getLogger("GriefPrevention3D").warning(invalid.getMessage());
            configured = null;
        }
        kit = configured;
        kitDelay = delay;
        try
        {
            settings = new ClaimBlockConfigCodec().decode(yaml);
        }
        catch (ClaimBlockConfigException ex)
        {
            throw new IOException("Invalid claim block settings", ex);
        }
    }

    static void seed(Path config, boolean shovel) throws IOException
    {
        if (Files.notExists(config))
        {
            ClaimFileStore.writeAtomically(config, "GriefPrevention:\n  Locale: en\n"
                    + (shovel ? "  VisualizationTicks: 200\n" : "") + "  Claims:\n    InitialBlocks: 100\n"
                    + "    BlocksAccruedPerHour: 100\n    MaxAccruedBlocks: 80000\n    MaximumNumberOfClaimsPerPlayer: 0\n"
                    + "    MinimumWidth: 5\n    MinimumArea: 100\n    ShapedMinimumWidth: 1\n    ShapedMinimumArea: 25\n"
                    + "    # Set AllowBasicClaims to false to require 3D player main claims.\n"
                    + "    AllowBasicClaims: true\n    Allow3DClaims: false\n    Minimum3DClaimSize: 5\n"
                    + "    # Maximum inclusive player claim height in blocks. 0 means unlimited.\n"
                    + "    Maximum3DClaimHeight: 0\n"
                    + "    Use2DClaimBlockCostFor3DClaims: true\n"
                    + "    Allow3DSubdivisions: true\n    AllowNestedSubClaims: true\n"
                    + "    AllowShapedClaims: true\n    AllowShapedSubClaims: true\n"
                    + (shovel ? "    InvestigationTool: STICK\n    ModificationTool: GOLDEN_SHOVEL\n"
                    + "    InvestigationDistance: 100\n    NearbyRadius: 150\n" : "")
                    + "    ClaimKitDelay: " + ClaimKitCooldown.DEFAULT_SECONDS + "\n    ClaimKit:\n      - "
                    + String.join("\n      - ", ClaimKit.DEFAULT_ITEMS) + "\n");
        }
    }

    private String read(UUID player) throws IOException
    {
        Path file = folder.resolve(player.toString());
        return Files.notExists(file) ? codec.encode(new PlayerDataDocument(settings.initialBlocks(), 0))
                : Compat.readString(file);
    }

    int remaining(UUID player, Iterable<ClaimSnapshot> claims) throws IOException
    {
        return balance(player, readAccount(player), claims).remaining();
    }

    long cost(ClaimSnapshot claim)
    {
        return ClaimBlockCost.of(claim, settings.use2DClaimBlockCostFor3DClaims());
    }

    ClaimBlockBalance balance(UUID player, PlayerDataDocument data, Iterable<ClaimSnapshot> claims)
    {
        return new PlayerClaimBlockAccount(player, data.accruedClaimBlocks(), data.bonusClaimBlocks(), 0)
                .balance(claims, settings.use2DClaimBlockCostFor3DClaims());
    }

    PlayerDataDocument readAccount(UUID player) throws IOException
    {
        try
        {
            return codec.decode(read(player));
        }
        catch (PlayerDataFormatException ex)
        {
            throw new IOException("Invalid account " + player, ex);
        }
    }

    /** Preserve the original record, including unknown trailing fields from other plugins. */
    int adjust(UUID id, boolean bonus, int amount) throws IOException
    {
        try
        {
            String input = read(id);
            PlayerDataDocument previous = codec.decode(input);
            int updated = bonus ? Math.addExact(previous.bonusClaimBlocks(), amount) : amount;
            LegacyGeometry.require(bonus || updated >= 0, "amount");
            // Do not let a wrapped bonus or total turn a debit into a maximum balance.
            Math.addExact(updated, bonus ? previous.accruedClaimBlocks() : previous.bonusClaimBlocks());
            String output = bonus ? codec.replaceBonusClaimBlocks(input, updated)
                    : codec.replaceAccruedClaimBlocks(input, updated);
            ClaimFileStore.writeAtomically(folder.resolve(id.toString()), output);
            return updated;
        }
        catch (ArithmeticException ex)
        {
            throw new IllegalArgumentException("amount", ex);
        }
        catch (PlayerDataFormatException ex)
        {
            throw new IOException("Invalid account " + id, ex);
        }
    }

    int claimLimit()
    {
        return settings.maximumClaimsPerPlayer();
    }

    void quit(UUID id)
    {
        minutes.remove(id);
    }

    void accrue(UUID id) throws IOException
    {
        if (minutes.merge(id, 1, Integer::sum) < 10) return;
        try
        {
            String input = read(id);
            int prior = codec.decode(input).accruedClaimBlocks();
            int delivery = ClaimBlockAccrual.blocksForDelivery(settings.blocksAccruedPerHour(), false, 0);
            int next = ClaimBlockAccrual.materializeAccruedBlocks(prior, delivery, settings.maximumAccruedClaimBlocks());
            if (next > prior)
            {
                ClaimFileStore.writeAtomically(folder.resolve(id.toString()), codec.replaceAccruedClaimBlocks(input, next));
            }
            minutes.remove(id);
        }
        catch (PlayerDataFormatException ex)
        {
            throw new IOException("Invalid account " + id, ex);
        }
    }
}
