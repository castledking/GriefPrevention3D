package com.griefprevention.legacy;

import com.griefprevention.persistence.ClaimDocument;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static com.griefprevention.legacy.LegacyGeometry.require;

/** Server-thread staff state. A fresh connection never inherits a prior session's privileges. */
final class LegacyStaff
{
    private static final class Session
    {
        final BooleanSupplier canIgnore, canAdmin, canClaim3D;
        boolean ignoring, usedAdmin, adminMode;
        ClaimDocument transfer;
        UUID recipient;
        long requestedAt;

        Session(BooleanSupplier canIgnore, BooleanSupplier canAdmin, BooleanSupplier canClaim3D)
        {
            this.canIgnore = canIgnore;
            this.canAdmin = canAdmin;
            this.canClaim3D = canClaim3D;
        }
    }

    private final Map<UUID, Session> sessions = new HashMap<>();
    private final Set<UUID> active = new HashSet<>();
    private boolean recheckWindows;

    void join(UUID id, BooleanSupplier canIgnore, BooleanSupplier canAdmin, BooleanSupplier canClaim3D)
    {
        active.remove(id);
        sessions.put(id, new Session(canIgnore, canAdmin, canClaim3D));
    }

    void quit(UUID id)
    {
        active.remove(id);
        sessions.remove(id);
    }

    boolean canClaim3D(UUID id)
    {
        Session session = sessions.get(id);
        return session != null && session.canClaim3D.getAsBoolean();
    }

    boolean toggleIgnore(UUID id)
    {
        Session session = sessions.get(id);
        require(session != null && session.canIgnore.getAsBoolean(), "owner");
        session.ignoring = !session.ignoring;
        active.add(id);
        return session.ignoring;
    }

    void setAdminMode(UUID id, boolean enabled)
    {
        Session session = sessions.get(id);
        require(session != null && (!enabled || session.canAdmin.getAsBoolean()), "owner");
        session.adminMode = enabled;
        if (enabled) active.add(id);
    }

    boolean adminMode(UUID id)
    {
        Session session = sessions.get(id);
        if (session == null || !session.adminMode) return false;
        refresh(session);
        return session.adminMode;
    }

    boolean allows(UUID id, boolean administrative)
    {
        Session session = sessions.get(id);
        if (session == null) return false;
        if (session.ignoring || session.usedAdmin) refresh(session);
        if (session.ignoring) return true;
        if (!administrative) return false;
        if (!session.usedAdmin && session.canAdmin.getAsBoolean())
        {
            session.usedAdmin = true;
            active.add(id);
        }
        return session.usedAdmin;
    }

    // The exact immutable claim record and recipient must still match the request.
    void confirmTransfer(UUID id, ClaimDocument doc, UUID recipient, boolean confirm)
    {
        Session session = sessions.get(id);
        require(session != null, "owner");
        if (!confirm)
        {
            session.transfer = doc;
            session.recipient = recipient;
            session.requestedAt = System.nanoTime();
            throw new IllegalArgumentException("confirm");
        }
        boolean matches = session.transfer == doc && recipient.equals(session.recipient)
                && System.nanoTime() - session.requestedAt <= TimeUnit.SECONDS.toNanos(30);
        session.transfer = null;
        session.recipient = null;
        require(matches, "expired");
    }

    private boolean refresh(Session session)
    {
        if (session.ignoring && !session.canIgnore.getAsBoolean())
        {
            session.ignoring = false;
            recheckWindows = true;
        }
        if ((session.usedAdmin || session.adminMode) && !session.canAdmin.getAsBoolean())
        {
            if (session.usedAdmin) recheckWindows = true;
            session.adminMode = session.usedAdmin = false;
        }
        return session.ignoring || session.usedAdmin || session.adminMode;
    }

    /** Also signal loss already observed by a block interaction between server ticks. */
    boolean recheck()
    {
        if (!active.isEmpty()) active.removeIf(id -> !refresh(sessions.get(id)));
        boolean changed = recheckWindows;
        recheckWindows = false;
        return changed;
    }
}
