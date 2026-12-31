package com.griefprevention.fabric;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FabricPermissionDefaultsTest
{
    private static final Function<String, Boolean> UNDEFINED = permission -> null;

    @Test
    void playerCommandsAreGrantedToEveryoneByDefault()
    {
        assertTrue(FabricPermissionDefaults.resolve(FabricPermissionDefaults.TRUST, UNDEFINED, false));
        assertTrue(FabricPermissionDefaults.resolve(FabricPermissionDefaults.MANAGE_TRUST, UNDEFINED, false));
        assertTrue(FabricPermissionDefaults.resolve(FabricPermissionDefaults.CLAIMS_LIST, UNDEFINED, false));
        assertTrue(FabricPermissionDefaults.resolve(FabricPermissionDefaults.CLAIM_KIT, UNDEFINED, false));
    }

    @Test
    void playerVolumesFollowTheClaimsPermissionAndRespectAnExplicitDenial()
    {
        String node = FabricPermissionDefaults.CLAIMS_3D;
        assertTrue(FabricPermissionDefaults.resolve(node, UNDEFINED, false));
        assertFalse(FabricPermissionDefaults.resolve(node, Map.of(FabricPermissionDefaults.CLAIMS, false)::get, false));
        assertFalse(FabricPermissionDefaults.resolve(node, Map.of(FabricPermissionDefaults.CLAIMS, true, node, false)::get, true));
    }

    @Test
    void kitStaffPermissionsRequireAdminWildcardOrExplicitGrant()
    {
        for (String node : new String[]{FabricPermissionDefaults.CLAIM_KIT_OTHERS, FabricPermissionDefaults.CLAIM_KIT_BYPASS})
        {
            assertFalse(FabricPermissionDefaults.resolve(node, UNDEFINED, false));
            assertTrue(FabricPermissionDefaults.resolve(node, UNDEFINED, true));
            assertFalse(FabricPermissionDefaults.resolve(node, explicit(Map.of("griefprevention.admin", true)), false));
            assertTrue(FabricPermissionDefaults.resolve(node, explicit(Map.of(FabricPermissionDefaults.ADMIN, true)), false));
            assertFalse(FabricPermissionDefaults.resolve(node, explicit(Map.of(FabricPermissionDefaults.ADMIN, true, node, false)), true));
        }
    }

    @Test
    void staffCommandsNeedOperatorByDefault()
    {
        assertFalse(FabricPermissionDefaults.resolve(FabricPermissionDefaults.ADJUST_CLAIM_BLOCKS, UNDEFINED, false));
        assertTrue(FabricPermissionDefaults.resolve(FabricPermissionDefaults.ADJUST_CLAIM_BLOCKS, UNDEFINED, true));
        assertFalse(FabricPermissionDefaults.resolve(FabricPermissionDefaults.ADMIN_CLAIMS, UNDEFINED, false));
        assertTrue(FabricPermissionDefaults.resolve(FabricPermissionDefaults.ADMIN_CLAIMS, UNDEFINED, true));
        assertFalse(FabricPermissionDefaults.resolve(FabricPermissionDefaults.RESTORE_NATURE, UNDEFINED, false));
        assertTrue(FabricPermissionDefaults.resolve(FabricPermissionDefaults.RESTORE_NATURE, UNDEFINED, true));
        assertFalse(FabricPermissionDefaults.resolve(FabricPermissionDefaults.RESTORE_NATURE_AGGRESSIVE, UNDEFINED, false));
        assertTrue(FabricPermissionDefaults.resolve(FabricPermissionDefaults.RESTORE_NATURE_AGGRESSIVE, UNDEFINED, true));
    }

    @Test
    void dontExpireIsForOperatorsUnlessAProviderSaysOtherwise()
    {
        String node = FabricPermissionDefaults.DONT_EXPIRE;
        assertFalse(FabricPermissionDefaults.resolve(node, UNDEFINED, false));
        assertTrue(FabricPermissionDefaults.resolve(node, UNDEFINED, true));
        // A LuckPerms grant on the node, or on griefprevention.admin.* above it, exempts any player.
        assertTrue(FabricPermissionDefaults.resolve(node, explicit(Map.of(node, true)), false));
        assertTrue(FabricPermissionDefaults.resolve(node, explicit(Map.of(FabricPermissionDefaults.ADMIN, true)), false));
        // And an explicit denial takes it from an operator.
        assertFalse(FabricPermissionDefaults.resolve(node, explicit(Map.of(node, false)), true));
    }

    @Test
    void withoutAProviderTheOfflineLookupUsesTheDefaults()
    {
        FabricPermissionResolver none = (playerId, permission) -> null;
        java.util.UUID player = java.util.UUID.randomUUID();

        assertTrue(none.resolveOffline(player, FabricPermissionDefaults.DONT_EXPIRE, true).join());
        assertFalse(none.resolveOffline(player, FabricPermissionDefaults.DONT_EXPIRE, false).join());
    }

    @Test
    void unknownNodesAreOperatorOnly()
    {
        assertFalse(FabricPermissionDefaults.resolve("griefprevention.somethingnew", UNDEFINED, false));
        assertTrue(FabricPermissionDefaults.resolve("griefprevention.somethingnew", UNDEFINED, true));
    }

    @Test
    void adminClaimsPermissionSuppliesItsPermissionTrustChild()
    {
        Function<String, Boolean> adminClaims = explicit(Map.of(FabricPermissionDefaults.ADMIN_CLAIMS, true));

        assertTrue(FabricPermissionDefaults.resolve(FabricPermissionDefaults.PERMISSION_TRUST, adminClaims, false));
        assertFalse(FabricPermissionDefaults.resolve(FabricPermissionDefaults.PERMISSION_TRUST, UNDEFINED, false));
        assertTrue(FabricPermissionDefaults.resolve(FabricPermissionDefaults.PERMISSION_TRUST, UNDEFINED, true));
    }

    @Test
    void explicitChildDenialOverridesParentGrantsAndOperatorDefaults()
    {
        Function<String, Boolean> denied = explicit(Map.of(
                FabricPermissionDefaults.PERMISSION_TRUST, false,
                FabricPermissionDefaults.ADMIN_CLAIMS, true));

        assertFalse(FabricPermissionDefaults.resolve(FabricPermissionDefaults.PERMISSION_TRUST, denied, true));
    }

    @Test
    void denyingTheParentTakesItsChildrenAway()
    {
        Function<String, Boolean> noClaims = explicit(Map.of(FabricPermissionDefaults.CLAIMS, false));
        Function<String, Boolean> noAdmin = explicit(Map.of(FabricPermissionDefaults.ADMIN, false));

        assertFalse(FabricPermissionDefaults.resolve(FabricPermissionDefaults.TRUST, noClaims, true));
        assertFalse(FabricPermissionDefaults.resolve(FabricPermissionDefaults.CLAIM_KIT, noClaims, true));
        assertFalse(FabricPermissionDefaults.resolve(FabricPermissionDefaults.CLAIM_KIT,
                explicit(Map.of(FabricPermissionDefaults.CLAIM_KIT, false)), true));
        assertFalse(FabricPermissionDefaults.resolve(FabricPermissionDefaults.ADJUST_CLAIM_BLOCKS, noAdmin, true));
    }

    @Test
    void grantingTheAdminBundleGrantsStaffCommandsToNonOperators()
    {
        Function<String, Boolean> admin = explicit(Map.of(FabricPermissionDefaults.ADMIN, true));

        assertTrue(FabricPermissionDefaults.resolve(FabricPermissionDefaults.ADJUST_CLAIM_BLOCKS, admin, false));
        assertTrue(FabricPermissionDefaults.resolve(FabricPermissionDefaults.ADMIN_CLAIMS, admin, false));
    }

    private static Function<String, Boolean> explicit(Map<String, Boolean> values)
    {
        return values::get;
    }
}
