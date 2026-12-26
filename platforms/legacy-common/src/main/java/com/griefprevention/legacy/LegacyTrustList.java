package com.griefprevention.legacy;

import com.griefprevention.claims.ClaimTrustLevel;
import com.griefprevention.claims.ClaimTrustSnapshot;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

/** Paper's permission rows. Deduplicate by identifier before looking up display names. */
final class LegacyTrustList
{
    private final Set<String> managers = new LinkedHashSet<>();
    private final Set<String> builders = new LinkedHashSet<>();
    private final Set<String> containers = new LinkedHashSet<>();
    private final Set<String> accessors = new LinkedHashSet<>();
    private final Set<String> neighbors = new LinkedHashSet<>();

    LegacyTrustList(ClaimTrustSnapshot direct, ClaimTrustSnapshot parent)
    {
        managers.addAll(direct.managerIdentifiers());
        neighbors.addAll(direct.neighborIdentifiers());
        direct.permissionsByIdentifier().forEach((id, level) -> add(id, level, null));
        if (parent == null) return;
        for (String id : parent.managerIdentifiers())
            if (!direct.isPermissionDenied(id, ClaimTrustLevel.MANAGE)) managers.add(id);
        for (String id : parent.neighborIdentifiers())
            if (!direct.isPermissionDenied(id, ClaimTrustLevel.NEIGHBOR)) neighbors.add(id);
        parent.permissionsByIdentifier().forEach((id, level) -> add(id, level, direct));
    }

    // A denied inherited grant can still grant a lower level. Direct grants take precedence over denies.
    private void add(String id, ClaimTrustLevel level, ClaimTrustSnapshot child)
    {
        if (level == ClaimTrustLevel.BUILD && (child == null || !child.isPermissionDenied(id, ClaimTrustLevel.BUILD)))
            builders.add(id);
        else if ((level == ClaimTrustLevel.BUILD || level == ClaimTrustLevel.CONTAINER)
                && (child == null || !child.isPermissionDenied(id, ClaimTrustLevel.CONTAINER)))
            containers.add(id);
        else if ((level == ClaimTrustLevel.BUILD || level == ClaimTrustLevel.CONTAINER || level == ClaimTrustLevel.ACCESS)
                && (child == null || !child.isPermissionDenied(id, ClaimTrustLevel.ACCESS)))
            accessors.add(id);
    }

    boolean hasNeighbors()
    {
        return !neighbors.isEmpty();
    }

    void send(Function<String, String> displayName, Consumer<String> reply)
    {
        reply.accept(row("§6>", managers, displayName));
        reply.accept(row("§e>", builders, displayName));
        reply.accept(row("§a>", containers, displayName));
        reply.accept(row("§9>", accessors, displayName));
        if (hasNeighbors()) reply.accept(row("§d>", neighbors, displayName));
    }

    private static String row(String prefix, Set<String> group, Function<String, String> displayName)
    {
        StringBuilder row = new StringBuilder(prefix);
        for (String id : group) row.append(displayName.apply(id)).append(' ');
        return row.toString();
    }
}
