package com.griefprevention.legacy;

import com.griefprevention.claims.ClaimBlockBalance;
import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.claims.ClaimDimensions;
import com.griefprevention.claims.ClaimKitCooldown;
import com.griefprevention.claims.ClaimOwnership;
import com.griefprevention.claims.ClaimPlacement;
import com.griefprevention.claims.ClaimSnapshot;
import com.griefprevention.claims.ClaimSnapshotIndex;
import com.griefprevention.claims.ClaimTrustLevel;
import com.griefprevention.claims.ShapedClaimSettings.Shortfall;
import com.griefprevention.claims.ClaimTrustSnapshot;
import com.griefprevention.persistence.ClaimDocument;
import com.griefprevention.persistence.ClaimFileStore;
import com.griefprevention.persistence.PlayerDataDocument;
import com.griefprevention.protection.BlockPoint;
import com.griefprevention.protection.FluidFlowPolicy;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;

import static com.griefprevention.legacy.LegacyGeometry.require;

/**
 * One instance per server, shared by all dimensions. Adapters supply authenticated identities,
 * stable world keys and client-only markers. No platform classes or mutable world objects here.
 */
public final class LegacyClaims
{
    private static final Logger LOG = Logger.getLogger("GriefPrevention3D");
    private final Path folder;
    private final int minY, maxY;
    private final LegacyAccounts accounts;
    private final LegacyStaff staff = new LegacyStaff();
    private final Map<UUID, LegacyShovelMode> modes = new HashMap<>();
    private final Map<UUID, String> online = new HashMap<>();
    // Display only. Permission grants and identity resolution must use live sessions.
    private final Map<UUID, String> names = new HashMap<>();
    private final Properties defaults = new Properties();
    private final Properties messages = new Properties(defaults);
    private final MessageRenderer renderer;
    private final Function<ClaimSnapshot, String> boundaryCheck;

    /** The default renderer uses the shared Paper message catalogs. */
    @FunctionalInterface
    public interface MessageRenderer
    {
        String render(String key, String fallback, Object... args);
    }
    public final LegacyCommands commands;
    public final LegacyToolSettings tools;
    private final ClaimSnapshotIndex index = new ClaimSnapshotIndex();
    private Map<Long, ClaimDocument> documents = new LinkedHashMap<>();
    private long nextId;

    public LegacyClaims(Path folder, int minY, int maxY) throws IOException
    {
        this(folder, minY, maxY, null);
    }

    public LegacyClaims(Path folder, int minY, int maxY, MessageRenderer renderer) throws IOException
    {
        this(folder, minY, maxY, renderer, null);
    }

    /**
     * An optional platform check runs on the final geometry after validation and before saving.
     * Return a localized denial or null to allow. The check must not mutate claims.
     */
    public LegacyClaims(Path folder, int minY, int maxY, MessageRenderer renderer,
                        Function<ClaimSnapshot, String> boundaryCheck) throws IOException
    {
        this.boundaryCheck = boundaryCheck;
        this.renderer = renderer == null ? LegacyMessages.load(folder) : renderer;
        require(minY <= maxY, "height");
        this.folder = folder;
        this.minY = minY;
        this.maxY = maxY;
        ClaimFileStore.LoadedClaims loaded = ClaimFileStore.load(folder, LOG::info);
        for (ClaimDocument d : loaded.documents()) documents.put(d.snapshot().id(), d);
        index.rebuild(loaded.snapshots());
        nextId = loaded.nextClaimId();
        accounts = new LegacyAccounts(folder);
        tools = new LegacyToolSettings(com.griefprevention.compat.Compat.readString(folder.resolve("config.yml")));
        commands = new LegacyCommands(folder, LOG);
        try (Reader reader = new java.io.InputStreamReader(
                LegacyClaims.class.getResourceAsStream("/gp3d-legacy.properties"), StandardCharsets.UTF_8))
        {
            defaults.load(reader);
        }
        Path overrides = folder.resolve("messages.properties");
        if (Files.exists(overrides))
        {
            try (Reader reader = Files.newBufferedReader(overrides, StandardCharsets.UTF_8))
            {
                messages.load(reader);
            }
        }
    }

    /** Check before opening the store. An existing unmarked import must be reviewed offline. */
    public static void checkIdentityMode(Path folder, boolean useAuthenticatedUuid) throws IOException
    {
        String expected = useAuthenticatedUuid ? "authenticated-uuid" : "name";
        Path marker = folder.resolve("identity.mode");
        Files.createDirectories(folder);
        if (Files.notExists(marker))
        {
            try (java.nio.file.DirectoryStream<Path> entries = Files.newDirectoryStream(folder))
            {
                if (entries.iterator().hasNext())
                {
                    throw new IOException("Refusing to guess identity mode for " + folder);
                }
            }
            Files.write(marker, (expected + "\n").getBytes(StandardCharsets.UTF_8),
                    java.nio.file.StandardOpenOption.CREATE_NEW);
        }
        if (!expected.equals(com.griefprevention.compat.Compat.readString(marker).trim()))
        {
            throw new IOException("Identity mode mismatch in " + folder + ". Migrate offline before switching.");
        }
    }

    /** Vanilla dimensions keep the existing GP3D flat-file keys. Do not alias custom dimensions to them. */
    public static String dimensionKey(int dimension)
    {
        switch (dimension)
        {
            case 0: return "world";
            case -1: return "world_nether";
            case 1: return "world_the_end";
            default: return "legacy:dim_" + dimension;
        }
    }

    /** Exact names only. Never infer an authenticated profile from a display name or offline UUID. */
    public static UUID nameId(String name)
    {
        require(name != null && name.matches("[a-zA-Z0-9_]{1,16}"), "identity");
        return UUID.nameUUIDFromBytes(("GP3D:LegacyName:" + name).getBytes(StandardCharsets.UTF_8));
    }

    public synchronized void join(UUID id, String name)
    {
        join(id, name, () -> false);
    }

    public synchronized void join(UUID id, String name, BooleanSupplier operator)
    {
        join(id, name, operator, operator);
    }

    public synchronized void join(UUID id, String name, BooleanSupplier canIgnore, BooleanSupplier canAdmin)
    {
        join(id, name, canIgnore, canAdmin, () -> true);
    }

    /** Adapters with permission providers supply a live check for griefprevention.3dclaims. */
    public synchronized void join(UUID id, String name, BooleanSupplier canIgnore, BooleanSupplier canAdmin,
                                  BooleanSupplier canClaim3D)
    {
        online.put(Objects.requireNonNull(id), Objects.requireNonNull(name));
        names.put(id, name);
        modes.remove(id);
        staff.join(id, canIgnore, canAdmin, canClaim3D);
    }

    /** Run once per tick. A lost session privilege also invalidates previously opened inventories. */
    public synchronized boolean recheckIgnoring()
    {
        return staff.recheck();
    }

    public synchronized void quit(UUID id)
    {
        online.remove(id);
        modes.remove(id);
        staff.quit(id);
        accounts.quit(id);
    }

    /** Resolve names from the same connected sessions used for kit and trust commands. */
    public synchronized List<String> suggestions(UUID id, String label, String[] args, boolean operator)
    {
        if (!online.containsKey(id)) return Collections.emptyList();
        return commands.suggest(label, args, operator, online.values());
    }

    public synchronized void accrue(UUID id)
    {
        if (!online.containsKey(id)) return;
        try
        {
            accounts.accrue(id);
        }
        catch (IOException ex)
        {
            LOG.log(Level.WARNING, "Could not save claim block delivery for " + id, ex);
        }
    }

    public synchronized ClaimSnapshot at(String world, int x, int y, int z)
    {
        return index.findAt(world, x, y, z, false, false);
    }

    public synchronized UUID ownerOf(ClaimSnapshot claim)
    {
        return ClaimOwnership.effectiveOwnerId(claim, index::get);
    }

    public synchronized String ownerName(ClaimSnapshot claim)
    {
        UUID id = ownerOf(claim);
        if (id == null || staffSubdivision(claim)) return message("adminowner");
        String name = names.get(id);
        return name != null ? name : message("unknownplayer");
    }

    public synchronized boolean adminMode(UUID player)
    {
        return staff.adminMode(player);
    }

    public synchronized LegacyShovelMode shovelMode(UUID id)
    {
        LegacyShovelMode standard = tools.allowBasicClaims ? LegacyShovelMode.BASIC : LegacyShovelMode.BASIC_3D;
        LegacyShovelMode mode = modes.getOrDefault(id, standard);
        if (staff.adminMode(id)) return mode == LegacyShovelMode.ADMIN_3D ? mode : LegacyShovelMode.ADMIN;
        if (mode == LegacyShovelMode.ADMIN_3D)
        {
            modes.remove(id);
            return standard;
        }
        return mode;
    }

    private void setMode(UUID id, String name, Consumer<String> reply)
    {
        LegacyShovelMode mode = LegacyShovelMode.fromCommand(name);
        require(mode != null, "usage");
        require(mode != LegacyShovelMode.SHAPED || tools.allowBasicClaims, "disabledbasic");
        if (mode == LegacyShovelMode.BASIC_3D) requirePlayer3D(id);
        checkMode(mode.subdivision, mode.volume, mode.shaped);
        staff.setAdminMode(id, mode == LegacyShovelMode.ADMIN_3D);
        modes.put(id, mode);
        reply.accept(message(mode == LegacyShovelMode.BASIC_3D && !tools.allowBasicClaims ? "required3d" : name));
        if (mode == LegacyShovelMode.SUBDIVIDE || mode == LegacyShovelMode.SUBDIVIDE_3D)
            reply.accept(message("subvideo"));
    }

    private void requirePlayer3D(UUID id)
    {
        require(tools.allow3DClaims, "disabled3dclaims");
        require(staff.canClaim3D(id), "owner");
    }

    synchronized boolean canStartPlayer3D(UUID id, Consumer<String> reply)
    {
        try
        {
            requirePlayer3D(id);
            return true;
        }
        catch (IllegalArgumentException ex)
        {
            reply.accept(rejection(ex));
            return false;
        }
    }

    private void checkMode(boolean sub, boolean volume, boolean shaped)
    {
        require(!sub || !volume || tools.allow3DSubdivisions, "disabled3d");
        if (shaped) require(sub ? tools.shaped.allowShapedSubdivisions() : tools.shaped.allowShapedClaims(),
                sub ? "disabledsubshape" : "disabledshape");
    }

    public synchronized boolean canEdit(UUID player, ClaimSnapshot claim, boolean admin)
    {
        // A selection may outlive its document if another player deletes or edits it.
        return online.containsKey(player) && claim != null && claim.id() != null && claim.equals(index.get(claim.id()))
                && owns(claim, player, admin);
    }

    /** Two inclusive shovel corners. A resize keeps the original document, height and trust. */
    public synchronized ClaimSnapshot drawRectangle(UUID id, boolean admin, String world, int x, int z,
            int otherX, int otherZ, ClaimSnapshot selected, Consumer<String> reply)
    {
        try
        {
            require(online.containsKey(id) && world != null && !world.trim().isEmpty() && world.indexOf(';') < 0,
                    "identity");
            int left = Math.min(x, otherX), right = Math.max(x, otherX);
            int front = Math.min(z, otherZ), back = Math.max(z, otherZ);
            LegacyGeometry.checkSize(left, front, right, back);
            if (selected == null)
            {
                boolean administrative = staff.adminMode(id);
                require(!administrative || admin, "owner");
                ClaimBounds bounds = ClaimBounds.rectangle(left, minY, front, right, maxY, back);
                ClaimSnapshot created = new ClaimSnapshot(nextId, world, administrative ? null : id, null, bounds, false, false);
                replace(ClaimDocument.create(created, System.currentTimeMillis()), null);
                reply.accept(format("created", "", created.id(), available(id), "claim"));
                return created;
            }
            require(world.equals(selected.worldKey()) && selected.equals(index.get(selected.id()))
                    && owns(selected, id, admin), "owner");
            ClaimBounds old = selected.bounds();
            require(!old.isShaped() && !selected.threeDimensional() && !selected.subdivision(), "shape");
            ClaimBounds bounds = ClaimBounds.rectangle(left, old.minY(), front, right, old.maxY(), back);
            ClaimSnapshot resized = new ClaimSnapshot(selected.id(), world, selected.ownerId(), null, bounds, false, false);
            replace(documents.get(selected.id()).withSnapshot(resized, System.currentTimeMillis()), null);
            reply.accept(saved(id, new String[]{"resize"}, resized));
            return resized;
        }
        catch (IllegalArgumentException | ArithmeticException ex)
        {
            reply.accept(rejection(ex));
        }
        catch (IOException ex)
        {
            LOG.log(Level.SEVERE, "Could not save shovel edit", ex);
            reply.accept(message("io"));
        }
        return null;
    }

    /** Commit a shaped subdivision preview only if the original selection is still editable.
     * Keep the current document's trust and flags, including changes made during the preview. */
    public synchronized ClaimSnapshot resizeShapedSubdivision(UUID id, boolean admin, String world,
            ClaimSnapshot selected, ClaimBounds proposed, Consumer<String> reply)
    {
        try
        {
            require(canEdit(id, selected, admin) && selected.worldKey().equals(world), "owner");
            require(selected.subdivision() && selected.bounds().isShaped()
                    && proposed != null && proposed.isShaped(), "shape");
            checkMode(true, selected.threeDimensional(), true);
            if (!selected.threeDimensional())
                require(proposed.minY() == selected.bounds().minY() && proposed.maxY() == selected.bounds().maxY(), "height");
            ClaimSnapshot updated = new ClaimSnapshot(selected.id(), world, selected.ownerId(), selected.parentId(),
                    proposed, selected.threeDimensional(), true);
            replace(documents.get(selected.id()).withSnapshot(updated, System.currentTimeMillis()), null);
            reply.accept(saved(id, new String[]{"resize"}, updated));
            return updated;
        }
        catch (IllegalArgumentException | ArithmeticException ex)
        {
            reply.accept(rejection(ex));
        }
        catch (IOException ex)
        {
            LOG.log(Level.SEVERE, "Could not save shaped subdivision resize", ex);
            reply.accept(message("io"));
        }
        return null;
    }

    /** Paper's area inspection is centered on the player, not the clicked block. */
    public synchronized List<ClaimSnapshot> nearby(String world, int x, int y, int z, int radius)
    {
        require(radius >= 0 && radius <= 512, "size");
        ClaimBounds box = ClaimBounds.rectangle(x - radius, minY, z - radius, x + radius, maxY, z + radius);
        List<ClaimSnapshot> result = new ArrayList<>();
        for (ClaimSnapshot claim : index.candidates(world, box))
        {
            if (claim.subdivision()) continue;
            ClaimBounds bounds = claim.bounds();
            if (claim.threeDimensional() && (bounds.minY() > y + 16 || bounds.maxY() < y - 16)) continue;
            if (bounds.overlaps(box, true)) result.add(claim);
        }
        result.sort(java.util.Comparator.comparingLong(claim -> distanceSquared(claim.bounds(), x, z)));
        return result;
    }

    private static long distanceSquared(ClaimBounds b, int x, int z)
    {
        long dx = Math.max(0, Math.max(b.minX() - x, x - b.maxX()));
        long dz = Math.max(0, Math.max(b.minZ() - z, z - b.maxZ()));
        return dx * dx + dz * dz;
    }

    public synchronized boolean claimed(String world, int x, int y, int z)
    {
        return at(world, x, y, z) != null;
    }

    /** Use the chunk index for bounded environmental effects instead of scanning every block. */
    public synchronized boolean intersects(String world, ClaimBounds box)
    {
        for (ClaimSnapshot claim : index.candidates(world, box))
        {
            if (claim.bounds().overlaps(box, claim.subdivision() && !claim.threeDimensional())) return true;
        }
        return false;
    }

    public synchronized boolean canBuild(UUID id, String world, int x, int y, int z)
    {
        return canInteract(at(world, x, y, z), id, ClaimTrustLevel.BUILD);
    }

    public synchronized boolean canUse(UUID id, String world, int x, int y, int z)
    {
        return canInteract(at(world, x, y, z), id, ClaimTrustLevel.CONTAINER);
    }

    /** Whether a menu can stay open independently of the viewer's live staff permissions. */
    public synchronized boolean canUseWithoutStaff(UUID id, String world, int x, int y, int z)
    {
        return allows(at(world, x, y, z), id, ClaimTrustLevel.CONTAINER);
    }

    public synchronized boolean canAccess(UUID id, String world, int x, int y, int z)
    {
        return canInteract(at(world, x, y, z), id, ClaimTrustLevel.ACCESS);
    }

    // Ignore mode is only for direct player actions. Never use it when checking
    // management authority, inherited grants, revocations or autonomous machines.
    private boolean canInteract(ClaimSnapshot claim, UUID player, ClaimTrustLevel level)
    {
        if (claim == null) return true;
        if (player == null) return false;
        boolean administrative = claim.ownerId() == null && (staffSubdivision(claim)
                || ClaimOwnership.effectiveOwnerId(claim, index::get) == null);
        return staff.allows(player, administrative) || allows(claim, player, level);
    }

    private boolean allows(ClaimSnapshot claim, UUID player, ClaimTrustLevel level)
    {
        if (claim == null) return true;
        if (player == null) return false; // machines and unknown actors never inherit public trust
        if (level == ClaimTrustLevel.MANAGE && staffSubdivision(claim)) return false;
        if (player.equals(ClaimOwnership.effectiveOwnerId(claim, index::get))) return true;
        ClaimDocument document = documents.get(claim.id());
        ClaimTrustSnapshot trust = document.trust();
        if (trust.hasExplicitPermission(player, level)) return true;
        if (trust.isPermissionDenied(player.toString(), level)) return false;
        if (trust.hasPublicPermission(level)) return true;
        if (!claim.subdivision() || document.inheritNothing()) return false;
        ClaimSnapshot parent = index.get(claim.parentId());
        return parent != null && !parent.subdivision() && allows(parent, player, level);
    }

    public synchronized boolean canPvp(String world, int x, int y, int z)
    {
        ClaimSnapshot claim = at(world, x, y, z);
        while (claim != null)
        {
            ClaimDocument doc = documents.get(claim.id());
            if (!claim.subdivision() || doc.pvpToggled()) return doc.pvpEnabled();
            claim = index.get(claim.parentId());
        }
        return true;
    }

    public synchronized boolean canExplode(String world, int x, int y, int z)
    {
        ClaimSnapshot claim = at(world, x, y, z);
        return claim == null || documents.get(claim.id()).explosivesAllowed();
    }

    public synchronized boolean canCross(String world, int x, int y, int z, int tx, int ty, int tz)
    {
        return at(world, x, y, z) == at(world, tx, ty, tz);
    }

    @FunctionalInterface
    public interface BlockTest
    {
        boolean test(int x, int y, int z);
    }

    // Numeric face order is shared by both releases, independent of the loader's enum names.
    private static final int[] DX = {0, 0, 0, 0, -1, 1};
    private static final int[] DY = {-1, 1, 0, 0, 0, 0};
    private static final int[] DZ = {0, 0, -1, 1, 0, 0};

    /** Protect the head, the entire pushed line and its final destination, or both sticky pull cells. */
    public boolean piston(String world, int x, int y, int z, boolean extend, int face, BlockTest air)
    {
        if (face < 0 || face >= DX.length) return false;
        for (int i = 1; i <= (extend ? 13 : 2); i++)
        {
            int tx = x + DX[face] * i, ty = y + DY[face] * i, tz = z + DZ[face] * i;
            if (ty < minY || ty > maxY) break;
            if (!canCross(world, x, y, z, tx, ty, tz)) return false;
            if (extend && air.test(tx, ty, tz)) break;
        }
        return true;
    }

    /** A combined chest can be reached through either half, including from a hopper. */
    public boolean safeChest(String world, int x, int y, int z, BlockTest chest)
    {
        if (!chest.test(x, y, z)) return true;
        for (int face = 2; face < 6; face++)
        {
            int tx = x + DX[face], tz = z + DZ[face];
            if (chest.test(tx, y, tz) && !canCross(world, x, y, z, tx, y, tz)) return false;
        }
        return true;
    }

    public synchronized boolean canFlow(String world, int x, int y, int z, int tx, int ty, int tz)
    {
        ClaimSnapshot target = at(world, tx, ty, tz);
        return FluidFlowPolicy.mayFlow(at(world, x, y, z), target,
                target != null && documents.get(target.id()).inheritNothing(), index::get);
    }

    /** Resolve only authenticated, connected recipients. Permission checks precede name lookup. */
    public synchronized <P, T> String giveKit(P sender, Map<P, UUID> connected, String[] args,
            boolean others, boolean bypass, LegacyKit<T> items, Function<P, T[]> slots,
            Consumer<P> changed, BiConsumer<P, String> notify)
    {
        if (args.length < 1 || args.length > 2 || !"kit".equals(args[0])) return message("kitusage");
        if (!online.containsKey(connected.get(sender))) return message("identity");
        P recipient = sender;
        if (args.length == 2)
        {
            if (!others) return message("owner");
            recipient = null;
            for (Map.Entry<P, UUID> entry : connected.entrySet())
            {
                if (!args[1].equals(online.get(entry.getValue()))) continue;
                if (recipient != null) return message("identity");
                recipient = entry.getKey();
            }
            if (recipient == null) return message("identity");
        }
        if (accounts.kit == null) return message("kitinvalid");
        if (accounts.kit.items().isEmpty()) return message("kitdisabled");
        P target = recipient;
        UUID id = connected.get(target);
        String name = online.get(id);
        BooleanSupplier grant = items.prepare(accounts.kit, slots.apply(target), () -> changed.accept(target));
        if (grant == null) return message("kitinvalid");
        try
        {
            long remaining = ClaimKitCooldown.grant(folder, id, bypass ? 0 : accounts.kitDelay, grant);
            if (sender != target)
            {
                if (remaining > 0)
                {
                    String wait = ClaimKitCooldown.format(remaining);
                    return format("kitothercooldown", "", name, wait).replace("{0}", name).replace("{1}", wait);
                }
                if (remaining < 0) return format("kitotherspace", "", name).replace("{0}", name);
                notify.accept(target, message("kitreceived"));
                return format("kitgiven", "", name).replace("{0}", name);
            }
            if (remaining <= 0) return message(remaining == 0 ? "kitreceived" : "kitspace");
            String wait = ClaimKitCooldown.format(remaining);
            return format("kitcooldown", "", wait).replace("{0}", wait);
        }
        catch (IOException failure)
        {
            LOG.log(Level.WARNING, "Could not record claim kit for " + id, failure);
            return message("io");
        }
    }

    private static final class SizeLimit extends IllegalArgumentException
    {
        final int minimum;

        SizeLimit(Shortfall problem, boolean resizing)
        {
            super(problem.rule() == Shortfall.Rule.TOO_SMALL ? "minarea" : resizing ? "resizenarrow" : "narrow");
            minimum = problem.minimum();
        }
    }

    private static final class BoundaryConflict extends IllegalArgumentException
    {
        BoundaryConflict(String denial) { super(denial); }
    }

    private String rejection(RuntimeException ex)
    {
        if (ex instanceof BoundaryConflict) return ex.getMessage();
        if ("minimum3d".equals(ex.getMessage())) return format("minimum3d", "", tools.minimum3DClaimSize);
        if ("maximum3d".equals(ex.getMessage())) return format("maximum3d", "", tools.maximum3DClaimHeight);
        if (ex instanceof SizeLimit) return format(ex.getMessage(), "", ((SizeLimit) ex).minimum);
        return message(ex.getMessage() == null ? "usage" : ex.getMessage());
    }

    private String message(String key)
    {
        return format(messages.getProperty(key) == null ? "usage" : key, "");
    }

    private String format(String key, String suffix, Object... args)
    {
        String fallback = messages.getProperty(key, "") + suffix;
        // Keep explicit overrides from pre-localization servers intact.
        if (messages.containsKey(key))
        {
            if ("show".equals(key) || "trustlist".equals(key) || "trustdenied".equals(key)
                    || "minimum3d".equals(key) || "maximum3d".equals(key)
                    || "narrow".equals(key) || "resizenarrow".equals(key) || "minarea".equals(key))
                fallback = fallback.replace("{0}", String.valueOf(args[0]));
            return LegacyMessages.color(fallback);
        }
        return renderer.render(key, fallback, args);
    }

    private Integer available(UUID id)
    {
        try
        {
            return accounts.remaining(id, index.snapshots());
        }
        catch (IOException error)
        {
            // The edit already committed. Do not report that it failed over an optional balance.
            LOG.log(Level.WARNING, "Could not read claim block balance", error);
            return null;
        }
    }

    private String saved(UUID id, String[] args, ClaimSnapshot current)
    {
        ClaimDocument doc = documents.get(current.id());
        String op = args[0];
        boolean budget = "delete".equals(op) || "resize".equals(op) || "extend".equals(op) || "expand".equals(op);
        return format("saved", "", args, current.id(), budget ? available(id) : null,
                doc != null && doc.pvpEnabled(), doc != null && doc.inheritNothing(), current.subdivision());
    }

    /** Returns false on a rejected edit. All commands including errors have already sent feedback. */
    public synchronized boolean command(UUID id, boolean admin, String world, int x, int y, int z,
            String[] args, Consumer<String> reply, Consumer<BlockPoint> show)
    {
        return command(id, admin, world, x, y, z, args, reply, show, null);
    }

    /** The optional terrain lookup is only used for ordinary, full-height claim previews. */
    public synchronized boolean command(UUID id, boolean admin, String world, int x, int y, int z,
            String[] args, Consumer<String> reply, Consumer<BlockPoint> show, LegacySurface surface)
    {
        return commandWithMarkers(id, admin, world, x, y, z, args, reply, (point, marker) -> show.accept(point), surface);
    }

    /** Shared command and inspection path for adapters that render different marker materials. */
    public synchronized boolean commandWithMarkers(UUID id, boolean admin, String world, int x, int y, int z,
            String[] args, Consumer<String> reply, BiConsumer<BlockPoint, LegacyMarker> show, LegacySurface surface)
    {
        return commandWithMarkers(id, admin, world, x, y, z, args, reply, show, surface, minY, maxY);
    }

    /** Shorter dimensions may need to shift an implicit player claim down to fit their build limit. */
    public synchronized boolean commandWithMarkers(UUID id, boolean admin, String world, int x, int y, int z,
            String[] args, Consumer<String> reply, BiConsumer<BlockPoint, LegacyMarker> show, LegacySurface surface,
            int worldMinY, int worldMaxY)
    {
        try
        {
            require(id != null && world != null && !world.trim().isEmpty() && world.indexOf(';') == -1, "identity");
            require(args.length > 0, "usage");
            String op = args[0].toLowerCase(Locale.ROOT);
            require(admin || LegacyCommands.staffPermission(args) == null, "owner");
            if ("staffhelp".equals(op))
            {
                reply.accept(message("staffhelp"));
                reply.accept(message("staffedit"));
                return true;
            }
            if ("ignore".equals(op))
            {
                reply.accept(message(staff.toggleIgnore(id) ? "ignoreon" : "ignoreoff"));
                return true;
            }
            if ("mode".equals(op))
            {
                require(args.length == 2, "usage");
                setMode(id, args[1], reply);
                return true;
            }
            if ("adminmode".equals(op) || "basicmode".equals(op))
            {
                staff.setAdminMode(id, "adminmode".equals(op));
                modes.remove(id);
                if ("basicmode".equals(op) && !tools.allowBasicClaims)
                {
                    requirePlayer3D(id);
                    reply.accept(message("required3d"));
                }
                else reply.accept(message(op));
                return true;
            }
            if ("help".equals(op))
            {
                reply.accept(message("usage"));
                reply.accept(message("edithelp"));
                reply.accept(message("trusthelp"));
                return true;
            }
            if ("bonus".equals(op) || "accrued".equals(op))
            {
                require(args.length == 3, "staffedit");
                UUID target = UUID.fromString(resolve(args[1], false));
                int amount = Integer.parseInt(args[2]);
                int updated = accounts.adjust(target, "bonus".equals(op), amount);
                reply.accept(format(op, args[1] + ": " + updated, args[1], updated, amount));
                return true;
            }
            if ("blocks".equals(op) || "list".equals(op) || "adminlist".equals(op))
            {
                require(args.length == 1 || (args.length == 2 && "list".equals(op)), "usage");
                UUID target = args.length == 2 ? UUID.fromString(resolve(args[1], false)) : id;
                if ("blocks".equals(op))
                {
                    int remaining = accounts.remaining(target, index.snapshots());
                    reply.accept(format("blocks", Integer.toString(remaining), remaining, false));
                }
                else listClaims("adminlist".equals(op) ? null : target, reply);
                return true;
            }
            ClaimSnapshot current = at(world, x, y, z);
            if ("show".equals(op))
            {
                if (current == null)
                {
                    reply.accept(message("unclaimed"));
                    return false;
                }
                reply.accept(format("show", "", ownerName(current)));
                LegacyOutline.show(current, y, show, surface);
                return true;
            }
            if ("claim".equals(op) || "3d".equals(op) || "admin".equals(op) || "sub".equals(op)
                    || "shape".equals(op) || "subshape".equals(op))
            {
                ClaimSnapshot created = create(id, admin, world, x, y, z, args, op, current, worldMinY, worldMaxY);
                reply.accept(format("created", "", created.id(), available(id), op));
                if ("claim".equals(op) && (args.length >= 3 || created.threeDimensional()))
                    LegacyOutline.show(created, y, show, surface);
                return true;
            }
            require(current != null, "trustlist".equals(op) ? "trustmissing" : "none");
            ClaimDocument doc = documents.get(current.id());
            if ("staffdelete".equals(op))
            {
                require(args.length == 1, "staffhelp");
                edit(doc, x, y, z, "delete", args);
                reply.accept(message("deleted"));
                return true;
            }
            if ("transfer".equals(op) || "makeadmin".equals(op) || "makebasic".equals(op))
            {
                changeOwner(id, doc, op, args);
                reply.accept(saved(id, args, current));
                return true;
            }
            boolean owner = owns(current, id, admin);
            if ("trustlist".equals(op))
            {
                String name = ownerName(current);
                if (!owner && !allows(current, id, ClaimTrustLevel.MANAGE))
                {
                    reply.accept(format("trustdenied", "", name));
                    return false;
                }
                ClaimSnapshot parent = current.subdivision() ? index.get(current.parentId()) : null;
                boolean inherits = parent != null && !parent.subdivision() && !doc.inheritNothing();
                LegacyTrustList rows = new LegacyTrustList(doc.trust(), inherits ? documents.get(parent.id()).trust() : null);
                reply.accept(format("trustlist", "", name));
                rows.send(this::displayIdentifier, reply);
                reply.accept(format("trustlegend", "", rows.hasNeighbors()));
                if (current.subdivision() && !inherits) reply.accept(format("restricted", ""));
                return true;
            }
            if ("trust".equals(op) || "untrust".equals(op))
            {
                changeTrust(doc, id, owner, admin, args, "untrust".equals(op));
            }
            else
            {
                require(owner, "owner");
                edit(doc, x, y, z, op, args);
            }
            reply.accept(saved(id, args, current));
            return true;
        }
        catch (IllegalArgumentException | ArithmeticException ex)
        {
            reply.accept(rejection(ex));
        }
        catch (IOException ex)
        {
            LOG.log(Level.SEVERE, "Claim operation failed", ex);
            reply.accept(message("io"));
        }
        return false;
    }

    private void listClaims(UUID owner, Consumer<String> reply) throws IOException
    {
        ClaimBlockBalance balance = null;
        if (owner != null)
        {
            PlayerDataDocument account = accounts.readAccount(owner);
            balance = accounts.balance(owner, account, index.snapshots());
            reply.accept(format("startblocks", "", account.accruedClaimBlocks(), account.bonusClaimBlocks(),
                    balance.totalEntitlement()));
        }
        boolean any = false;
        for (ClaimDocument document : documents.values())
        {
            ClaimSnapshot claim = document.snapshot();
            if (claim.subdivision() || !Objects.equals(owner, claim.ownerId())) continue;
            if (!any) reply.accept(owner == null ? message("adminlist") : format("listheader", ""));
            any = true;
            ClaimBounds bounds = claim.bounds();
            String location = claim.worldKey() + ": x" + bounds.minX() + ", z" + bounds.minZ();
            reply.accept(format("listed", location, location, owner == null ? null : accounts.cost(claim)));
        }
        if (any && balance != null)
            reply.accept(format("blocks", Integer.toString(balance.remaining()), balance.remaining(), true));
    }

    private boolean owns(ClaimSnapshot claim, UUID id, boolean admin)
    {
        if (staffSubdivision(claim)) return admin;
        UUID owner = ClaimOwnership.effectiveOwnerId(claim, index::get);
        return owner == null ? admin : owner.equals(id);
    }

    // Preserve administrative subdivisions imported from Bukkit and modern loaders, including
    // their children. The surrounding landowner cannot grant trust or reshape staff space.
    private boolean staffSubdivision(ClaimSnapshot claim)
    {
        while (claim.subdivision())
        {
            if (Boolean.TRUE.equals(documents.get(claim.id()).extraFields().get("Admin Subdivision"))) return true;
            claim = index.get(claim.parentId());
        }
        return false;
    }

    private ClaimSnapshot create(UUID id, boolean admin, String world, int x, int y, int z,
            String[] args, String op, ClaimSnapshot current, int worldMinY, int worldMaxY) throws IOException
    {
        // Exact dimensions always create a personal claim, regardless of the current staff tool mode.
        if ("claim".equals(op) && (args.length >= 3 || !staff.adminMode(id)))
        {
            require(args.length <= 4, "usage");
            boolean volume = args.length == 4 || !tools.allowBasicClaims;
            if (volume) requirePlayer3D(id);
            int bottom = minY, top = maxY;
            if (args.length == 4)
            {
                int height = Integer.parseInt(args[3]);
                require(height > 0, "size");
                bottom = y;
                top = Math.addExact(y, height - 1);
            }
            else if (volume)
            {
                try
                {
                    bottom = ClaimDimensions.implicitBottom(y, tools.minimum3DClaimSize, worldMinY, worldMaxY, false);
                }
                catch (IllegalArgumentException outside)
                {
                    throw new IllegalArgumentException("height", outside);
                }
                top = Math.addExact(bottom, tools.minimum3DClaimSize - 1);
            }
            ClaimBounds bounds;
            if (args.length == 1) bounds = tools.defaultBounds(x, z, bottom, top);
            else if (args.length == 2) bounds = LegacyGeometry.rectangle(x, bottom, z, Integer.parseInt(args[1]), top);
            else
            {
                int width = Integer.parseInt(args[1]), length = Integer.parseInt(args[2]);
                require(width > 0 && length > 0, "size");
                bounds = ClaimDimensions.centered(x + .5, z + .5, width, length, bottom, top);
            }
            return createBounds(id, world, null, false, volume, bounds);
        }

        boolean sub = op.startsWith("sub"), shaped = op.endsWith("shape");
        boolean volume = "3d".equals(op) || ("sub".equals(op) && args.length == 3);
        checkMode(sub, volume, shaped);
        boolean administrative = "admin".equals(op) || (!sub && staff.adminMode(id));
        require(!administrative || admin, "owner");
        if (sub)
        {
            require(current != null && owns(current, id, admin), "owner");
            require(volume || !current.threeDimensional(), "height");
        }
        ClaimBounds bounds;
        if (shaped)
        {
            require(sub || administrative || tools.allowBasicClaims, "disabledbasic");
            bounds = LegacyGeometry.shape(args, minY, maxY);
            require(bounds.containsColumn(x, z), "shape");
        }
        else
        {
            require(volume ? args.length == 3 : args.length <= 2, "usage");
            int radius = args.length == 1 ? 4 : Integer.parseInt(args[1]);
            int top = volume ? Math.addExact(y, Math.subtractExact(Integer.parseInt(args[2]), 1)) : maxY;
            bounds = LegacyGeometry.rectangle(x, volume ? y : minY, z, radius, top);
        }
        return createBounds(id, world, sub ? current : null, administrative, volume, bounds);
    }

    private ClaimSnapshot createBounds(UUID id, String world, ClaimSnapshot current, boolean administrative,
                                       boolean volume, ClaimBounds bounds) throws IOException
    {
        boolean sub = current != null;
        require(!sub || !current.subdivision() || tools.allowNestedSubClaims, "nesteddisabled");
        ClaimSnapshot created = new ClaimSnapshot(nextId, world, sub || administrative ? null : id,
                sub ? current.id() : null, bounds, volume, sub);
        ClaimDocument doc = ClaimDocument.create(created, System.currentTimeMillis());
        if (sub && (current.subdivision() || documents.get(current.id()).inheritNothingForNewSubdivisions()))
        {
            doc = doc.withInheritNothing(true);
        }
        replace(doc, null);
        return created;
    }

    private void checkDrawing(UUID id, boolean admin, String world, LegacyShovelMode mode, ClaimSnapshot parent)
    {
        require(online.containsKey(id) && mode == shovelMode(id) && !world.trim().isEmpty()
                && world.indexOf(';') < 0, "identity");
        require(mode != LegacyShovelMode.BASIC && mode != LegacyShovelMode.ADMIN, "usage");
        require(mode.subdivision == (parent != null), "owner");
        require(mode != LegacyShovelMode.ADMIN_3D || admin, "owner");
        checkMode(mode.subdivision, mode.volume, mode.shaped);
        if (parent != null)
        {
            require(parent.worldKey().equals(world) && canEdit(id, parent, admin), "owner");
            require(mode.volume || !parent.threeDimensional(), "height");
            require(!parent.subdivision() || tools.allowNestedSubClaims, "nesteddisabled");
        }
    }

    /** Revalidate the original snapshot and keep the current document's trust, children and flags. */
    synchronized ClaimSnapshot resizePlayer3D(UUID id, String world, ClaimSnapshot selected, BlockPoint fixed,
                                              BlockPoint moved, Consumer<String> reply)
    {
        try
        {
            checkDrawing(id, false, world, LegacyShovelMode.BASIC_3D, null);
            require(canEdit(id, selected, false) && selected.worldKey().equals(world), "owner");
            require(selected.threeDimensional() && !selected.subdivision() && !selected.bounds().isShaped(), "shape");
            ClaimBounds bounds = ClaimBounds.rectangle(fixed.x(), fixed.y(), fixed.z(), moved.x(), moved.y(), moved.z());
            ClaimSnapshot resized = new ClaimSnapshot(selected.id(), world, id, null, bounds, true, false);
            replace(documents.get(selected.id()).withSnapshot(resized, System.currentTimeMillis()), null);
            reply.accept(saved(id, new String[]{"resize"}, resized));
            return resized;
        }
        catch (IllegalArgumentException | ArithmeticException ex)
        {
            reply.accept(rejection(ex));
        }
        catch (IOException ex)
        {
            LOG.log(Level.SEVERE, "Could not save 3D claim resize", ex);
            reply.accept(message("io"));
        }
        return null;
    }

    /** Validate the entire anchor plane before switching from corner selection to height selection. */
    synchronized boolean closeOutline(UUID id, boolean admin, String world, ClaimSnapshot parent,
                                      List<BlockPoint> corners, Consumer<String> reply)
    {
        try
        {
            checkDrawing(id, admin, world, LegacyShovelMode.SHAPED_SUBDIVIDE_3D, parent);
            require(!corners.isEmpty(), "shape");
            int y = corners.get(0).y();
            ClaimBounds plane = LegacyGeometry.outline(corners, y, y);
            checkPlacement(new ClaimSnapshot(nextId, world, null, parent.id(), plane, true, true), null);
            return true;
        }
        catch (IllegalArgumentException | ArithmeticException ex)
        {
            reply.accept(rejection(ex));
            return false;
        }
    }

    public synchronized ClaimSnapshot drawSelection(UUID id, boolean admin, String world, LegacyShovelMode mode,
            ClaimSnapshot parent, List<BlockPoint> corners, Consumer<String> reply)
    {
        return drawSelection(id, admin, world, mode, parent, corners, null, reply);
    }

    /** Revalidate the original parent, mode and live authority when committing the last click. */
    synchronized ClaimSnapshot drawSelection(UUID id, boolean admin, String world, LegacyShovelMode mode,
            ClaimSnapshot parent, List<BlockPoint> corners, Integer height, Consumer<String> reply)
    {
        try
        {
            checkDrawing(id, admin, world, mode, parent);
            require((height != null) == (mode.shaped && mode.volume), "height");
            ClaimBounds bounds;
            int bottom = parent == null ? minY : parent.bounds().minY();
            if (mode.shaped)
            {
                require(!corners.isEmpty(), "shape");
                bounds = height == null ? LegacyGeometry.outline(corners, bottom, maxY)
                        : LegacyGeometry.outline(corners, corners.get(0).y(), height);
            }
            else
            {
                require(corners.size() == 2, "usage");
                BlockPoint a = corners.get(0), b = corners.get(1);
                bounds = ClaimBounds.rectangle(a.x(), mode.volume ? a.y() : bottom, a.z(),
                        b.x(), mode.volume ? b.y() : maxY, b.z());
            }
            ClaimSnapshot created = createBounds(id, world, parent, mode == LegacyShovelMode.ADMIN_3D, mode.volume, bounds);
            String action = mode.subdivision ? (mode.shaped ? "subshape" : "sub")
                    : mode.shaped ? "drawshape" : mode == LegacyShovelMode.BASIC_3D ? "claim" : "admin";
            reply.accept(format("created", "", created.id(), available(id), action));
            return created;
        }
        catch (IllegalArgumentException | ArithmeticException ex)
        {
            reply.accept(rejection(ex));
        }
        catch (IOException ex)
        {
            LOG.log(Level.SEVERE, "Could not save shovel selection", ex);
            reply.accept(message("io"));
        }
        return null;
    }

    private void changeOwner(UUID actor, ClaimDocument doc, String op, String[] args) throws IOException
    {
        ClaimSnapshot claim = doc.snapshot();
        require(!claim.subdivision(), "root");
        UUID next;
        if ("transfer".equals(op))
        {
            require(args.length == 2 || (args.length == 3 && "confirm".equalsIgnoreCase(args[2])), "staffhelp");
            next = UUID.fromString(resolve(args[1], false));
            require(!next.equals(claim.ownerId()), "root");
            staff.confirmTransfer(actor, doc, next, args.length == 3);
        }
        else
        {
            boolean makeAdmin = "makeadmin".equals(op);
            require(args.length == 1 && makeAdmin == (claim.ownerId() != null), "root");
            next = makeAdmin ? null : actor;
        }
        replace(doc.withOwner(next, System.currentTimeMillis()), null);
    }

    private void edit(ClaimDocument doc, int x, int y, int z, String op, String[] args) throws IOException
    {
        ClaimSnapshot claim = doc.snapshot();
        ClaimBounds b = claim.bounds();
        Long removed = null;
        switch (op)
        {
            case "delete":
                require(args.length == 1 && children(claim.id()).isEmpty(), "children");
                Map<Long, ClaimDocument> remaining = new LinkedHashMap<>(documents);
                remaining.remove(claim.id());
                commit(remaining, nextId);
                return;
            case "pvp":
                require(args.length <= 2, "usage");
                boolean enabled = !canPvp(claim.worldKey(), x, y, z);
                if (args.length == 2)
                {
                    switch (args[1].toLowerCase(Locale.ROOT))
                    {
                        case "true": case "on": enabled = true; break;
                        case "false": case "off": enabled = false; break;
                        default: throw new IllegalArgumentException("usage");
                    }
                }
                save(doc.withPvpToggle(enabled));
                return;
            case "restrict":
                require(args.length == 1 && claim.subdivision() && !index.get(claim.parentId()).subdivision(), "usage");
                save(doc.withInheritNothing(!doc.inheritNothing()));
                return;
            case "resize":
                require(args.length == 2 || (claim.threeDimensional() && args.length == 3), "usage");
                require(!b.isShaped(), "shape");
                int floor = args.length == 3 ? y : b.minY();
                int top = args.length == 3 ? Math.addExact(y, Math.subtractExact(Integer.parseInt(args[2]), 1)) : b.maxY();
                b = LegacyGeometry.rectangle(x, floor, z, Integer.parseInt(args[1]), top);
                break;
            case "expand":
                require(args.length == 4, "usage");
                b = LegacyGeometry.expandFacing(claim, x, z, Float.parseFloat(args[1]), Float.parseFloat(args[2]),
                        Integer.parseInt(args[3]));
                break;
            case "extend":
                require(args.length == 3, "usage");
                b = LegacyGeometry.extend(claim, x, z, args[1], Integer.parseInt(args[2]));
                break;
            case "merge":
                require((args.length == 2 || args.length == 3) && !claim.threeDimensional() && !claim.subdivision(), "merge");
                removed = args.length == 2 ? Long.parseLong(args[1])
                        : mergeTarget(claim, Integer.parseInt(args[1]), Integer.parseInt(args[2]));
                ClaimDocument other = documents.get(removed);
                require(other != null && other != doc && !other.snapshot().subdivision()
                        && !other.snapshot().threeDimensional() && claim.worldKey().equals(other.snapshot().worldKey())
                        && b.minY() == other.snapshot().bounds().minY() && b.maxY() == other.snapshot().bounds().maxY()
                        && Objects.equals(claim.ownerId(), other.snapshot().ownerId())
                        && doc.trust().equals(other.trust()) && children(removed).isEmpty()
                        && doc.pvpEnabled() == other.pvpEnabled() && doc.explosivesAllowed() == other.explosivesAllowed()
                        && doc.witherExplosionsAllowed() == other.witherExplosionsAllowed()
                        && doc.allowAllNeighbors() == other.allowAllNeighbors() && doc.alertsEnabled() == other.alertsEnabled()
                        && doc.inheritNothing() == other.inheritNothing()
                        && doc.inheritNothingForNewSubdivisions() == other.inheritNothingForNewSubdivisions()
                        && doc.extraFields().equals(other.extraFields()), "merge");
                b = LegacyGeometry.merge(b, other.snapshot().bounds());
                break;
            default: throw new IllegalArgumentException("usage");
        }
        ClaimSnapshot updated = new ClaimSnapshot(claim.id(), claim.worldKey(), claim.ownerId(), claim.parentId(),
                b, claim.threeDimensional(), claim.subdivision());
        replace(doc.withSnapshot(updated, System.currentTimeMillis()), removed);
    }

    // Use the same lesser coordinates as /claimslist. A shaped claim may not contain its bounding corner.
    private long mergeTarget(ClaimSnapshot source, int x, int z)
    {
        Long target = null;
        for (ClaimDocument document : documents.values())
        {
            ClaimSnapshot other = document.snapshot();
            if (other.subdivision() || other.threeDimensional() || source.id().equals(other.id())
                    || !source.worldKey().equals(other.worldKey()) || !Objects.equals(source.ownerId(), other.ownerId())
                    || other.bounds().minX() != x || other.bounds().minZ() != z) continue;
            require(target == null, "merge");
            target = other.id();
        }
        require(target != null, "merge");
        return target;
    }

    private List<ClaimSnapshot> children(long parent)
    {
        List<ClaimSnapshot> result = new ArrayList<>();
        for (ClaimDocument doc : documents.values())
        {
            if (Objects.equals(doc.snapshot().parentId(), parent)) result.add(doc.snapshot());
        }
        return result;
    }

    private void checkPlacement(ClaimSnapshot claim, Long removed)
    {
        ClaimBounds bounds = claim.bounds();
        LegacyGeometry.checkSize(bounds.minX(), bounds.minZ(), bounds.maxX(), bounds.maxZ());
        require(bounds.minY() >= minY && bounds.maxY() <= maxY, "height");
        if (claim.subdivision())
        {
            ClaimSnapshot parent = index.get(claim.parentId());
            require(ClaimPlacement.fitsInParent(parent, bounds, claim.threeDimensional()), "outside");
            require(!parent.threeDimensional() || claim.threeDimensional(), "height");
            require(!parent.subdivision() || !parent.bounds().equals(bounds), "overlap");
        }
        require(ClaimPlacement.subdivisionLeftOutside(claim, children(claim.id())) == null, "children");
        for (ClaimSnapshot other : index.candidates(claim.worldKey(), bounds))
        {
            if (!other.id().equals(removed) && !other.id().equals(claim.id())
                    && Objects.equals(other.parentId(), claim.parentId()) && claim.overlaps(other))
            {
                throw new IllegalArgumentException("overlap");
            }
        }
    }

    // A stricter policy still permits giving space back without acquiring any new blocks.
    private static boolean containedEdit(ClaimSnapshot previous, ClaimBounds bounds, Long removed)
    {
        if (previous == null || previous.adminClaim() || removed != null) return false;
        return ClaimPlacement.fitsInParent(previous, bounds, previous.threeDimensional());
    }

    private void replace(ClaimDocument replacement, Long removed) throws IOException
    {
        ClaimSnapshot claim = replacement.snapshot();
        checkPlacement(claim, removed);
        ClaimBounds bounds = claim.bounds();
        boolean creating = !documents.containsKey(claim.id());
        if (!claim.subdivision() && claim.ownerId() != null)
        {
            ClaimSnapshot previous = creating ? null : index.get(claim.id());
            ClaimBounds old = creating ? null : previous.bounds();
            require(tools.allowBasicClaims || claim.threeDimensional()
                    || containedEdit(previous, bounds, removed), "disabledbasic");
            // Recheck after both tool clicks, every resize and conversion from admin to personal.
            // Existing small volumes can still be loaded, trusted, transferred or abandoned.
            if (claim.threeDimensional() && (creating || previous.adminClaim() || !bounds.equals(old)))
            {
                requirePlayer3D(claim.ownerId());
                long height = (long) bounds.maxY() - bounds.minY() + 1;
                require(ClaimDimensions.meetsMinimum(bounds.xLength(), bounds.zLength(), height,
                        tools.minimum3DClaimSize), "minimum3d");
                require(tools.maximum3DClaimHeight == 0 || height <= tools.maximum3DClaimHeight
                        || containedEdit(previous, bounds, removed), "maximum3d");
            }
            else if (!bounds.equals(old))
            {
                Shortfall problem = tools.shortfall(bounds, old);
                if (problem != null) throw new SizeLimit(problem, !creating);
            }
            List<ClaimSnapshot> all = index.snapshots();
            UUID owner = claim.ownerId();
            boolean acquiring = creating || !owner.equals(previous.ownerId());
            long prior = acquiring ? 0 : accounts.cost(previous);
            if (removed != null) prior = Math.addExact(prior, accounts.cost(index.get(removed)));
            long increase = accounts.cost(claim) - prior;
            if (increase > 0) require(accounts.remaining(owner, all) >= increase, "budget");
            if (acquiring && accounts.claimLimit() > 0)
            {
                long count = all.stream().filter(c -> !c.subdivision() && owner.equals(c.ownerId())).count();
                require(count < accounts.claimLimit(), "limit");
            }
        }
        if (boundaryCheck != null && (creating || !bounds.equals(index.get(claim.id()).bounds())))
        {
            String denial = boundaryCheck.apply(claim);
            if (denial != null) throw new BoundaryConflict(denial);
        }
        Map<Long, ClaimDocument> updated = new LinkedHashMap<>(documents);
        if (removed != null) updated.remove(removed);
        updated.put(claim.id(), replacement);
        commit(updated, creating ? Math.addExact(nextId, 1L) : nextId);
    }

    private String displayIdentifier(String identifier)
    {
        try
        {
            String name = names.get(UUID.fromString(identifier));
            return name != null ? name : message("unknownplayer") + " (" + identifier + ")";
        }
        catch (IllegalArgumentException notPlayer)
        {
            return identifier; // public and [permission.node] entries
        }
    }

    private String resolve(String name, boolean revoke)
    {
        UUID result = null;
        for (Map.Entry<UUID, String> entry : online.entrySet())
        {
            if (!entry.getValue().equals(name)) continue;
            require(result == null, "identity");
            result = entry.getKey();
        }
        if (result == null && revoke)
        {
            UUID parsed = UUID.fromString(name);
            require(parsed.toString().equalsIgnoreCase(name), "identity");
            return parsed.toString();
        }
        require(result != null, "identity");
        return result.toString();
    }

    private void changeTrust(ClaimDocument doc, UUID actor, boolean owner, boolean admin, String[] args, boolean revoke)
            throws IOException
    {
        require(args.length == 2 || (!revoke && args.length == 3), "usage");
        String target = resolve(args[1], revoke);
        ClaimTrustLevel level = args.length == 2 ? ClaimTrustLevel.BUILD
                : ClaimTrustLevel.valueOf(args[2].toUpperCase(Locale.ROOT));
        require(level != ClaimTrustLevel.EDIT && level != ClaimTrustLevel.NEIGHBOR, "usage");
        ClaimTrustSnapshot trust = doc.trust();
        require(owner || (allows(doc.snapshot(), actor, ClaimTrustLevel.MANAGE)
                && level != ClaimTrustLevel.MANAGE), "owner");
        if (!revoke)
        {
            require(owner || !trust.managerIdentifiers().contains(target), "owner");
            save(doc.withTrust(trust.grant(target, level)));
            return;
        }
        UUID recipient = UUID.fromString(target);
        // A local deny would demote an inherited manager even without a direct grant.
        require(owner || !allows(doc.snapshot(), recipient, ClaimTrustLevel.MANAGE), "demote");
        Map<Long, ClaimDocument> updated = new LinkedHashMap<>(documents);
        for (ClaimDocument candidate : documents.values())
        {
            ClaimSnapshot ancestor = candidate.snapshot();
            if (!admin && staffSubdivision(ancestor)) continue;
            while (!ancestor.id().equals(doc.snapshot().id()) && ancestor.subdivision())
            {
                ancestor = index.get(ancestor.parentId());
            }
            if (ancestor.id().equals(doc.snapshot().id()))
            {
                require(owner || !candidate.trust().managerIdentifiers().contains(target), "demote");
                ClaimTrustSnapshot revoked = candidate.trust().revoke(target);
                // An explicit grant on the parent would immediately re-enable this player.
                // Apply a local deny when revoking inherited or public trust in the selected claim.
                if (candidate == doc && (revoked.hasPublicPermission(ClaimTrustLevel.ACCESS)
                        || (ancestor.subdivision() && !doc.inheritNothing()
                        && allows(index.get(ancestor.parentId()), recipient, ClaimTrustLevel.ACCESS))))
                {
                    java.util.Set<String> denied = new java.util.LinkedHashSet<>(revoked.deniedIdentifiers());
                    denied.add(target);
                    revoked = new ClaimTrustSnapshot(revoked.ownerId(), revoked.permissionsByIdentifier(),
                            revoked.managerIdentifiers(), revoked.neighborIdentifiers(), denied,
                            revoked.pvpTrustedIdentifiers(), revoked.pveTrustedIdentifiers());
                }
                updated.put(candidate.snapshot().id(), candidate.withTrust(revoked));
            }
        }
        commit(updated, nextId);
    }

    private void save(ClaimDocument doc) throws IOException
    {
        Map<Long, ClaimDocument> updated = new LinkedHashMap<>(documents);
        updated.put(doc.snapshot().id(), doc);
        commit(updated, nextId);
    }

    private void commit(Map<Long, ClaimDocument> updated, long next) throws IOException
    {
        ClaimFileStore.save(folder, updated.values(), next);
        documents = updated;
        nextId = next;
        List<ClaimSnapshot> snapshots = new ArrayList<>();
        for (ClaimDocument doc : documents.values()) snapshots.add(doc.snapshot());
        index.rebuild(snapshots);
    }
}
