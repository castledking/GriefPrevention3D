package com.griefprevention.fabric;

import dev.faststats.data.Metric;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FabricFastStatsTest
{
    private static final Logger LOGGER = LogManager.getLogger(FabricFastStatsTest.class);

    @TempDir
    Path dataFolder;

    @Test
    void reportsTheAdapterSettingsWithStableIds() throws Exception
    {
        FabricDataFolder.ensureDefaults(this.dataFolder, LOGGER);
        FabricSettings settings = new FabricSettings(this.dataFolder, LOGGER);

        Map<String, Object> values = values(FabricFastStats.customMetrics(settings, () -> "Fabric", () -> "19.3.2"));

        assertEquals(42, values.size());
        assertEquals(Boolean.TRUE, values.get("uses_claims"));
        assertEquals(Boolean.TRUE, values.get("uses_claims_survival"));
        assertEquals(Boolean.FALSE, values.get("uses_claims_creative"));
        assertEquals(Boolean.TRUE, values.get("portals_require_build_permission"));
        assertEquals("GOLDEN_SHOVEL", values.get("claim_tool"));
        assertEquals("STICK", values.get("claim_inspect_tool"));
        assertEquals("claims only", values.get("pistons_only_work_in_claims"));
        assertEquals("Fabric", values.get("bukkit_impl"));
        assertEquals("Release format", values.get("build_version_format"));
        assertEquals(Boolean.TRUE, values.get("allow_3d_subdivisions"));
        assertEquals(Boolean.TRUE, values.get("protect_creatures"));
        assertEquals(Boolean.FALSE, values.get("fire_spreads"));

        Map<String, Object> otherVersion = values(
                FabricFastStats.customMetrics(settings, () -> "NeoForge", () -> "19.3.2-dev"));
        assertEquals("Other format", otherVersion.get("build_version_format"));
        assertEquals("NeoForge", otherVersion.get("bukkit_impl"));
    }

    @SuppressWarnings("removal")
    private static Map<String, Object> values(List<Metric<?>> metrics) throws Exception
    {
        Map<String, Object> values = new LinkedHashMap<>();
        for (Metric<?> metric : metrics)
        {
            metric.compute().ifPresent(value -> values.put(metric.getId(), value));
        }
        return values;
    }
}
