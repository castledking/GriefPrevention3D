package com.griefprevention.endstone;

import com.google.gson.Gson;
import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.claims.ClaimKit;
import com.griefprevention.claims.ClaimSnapshot;
import com.griefprevention.legacy.LegacyClaims;
import com.griefprevention.legacy.LegacyCommands;
import com.griefprevention.legacy.LegacyMessages;
import com.griefprevention.legacy.LegacyMarker;
import com.griefprevention.legacy.LegacyOutline;
import com.griefprevention.legacy.LegacyShovel;
import com.griefprevention.legacy.LegacyShovelMode;
import com.griefprevention.messages.MessageKey;
import com.griefprevention.protection.BlockPoint;

import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Private, ordered stdin/stdout channel to a single Endstone process. No network listener. */
public final class BedrockClaims {
    private record Request(String op, String session, String xuid, String name, boolean staff,
                           String world, int[] point, int[][] targets, String label, String[] args,
                           float yaw, float pitch, String recipient, int slots,
                           Map<String, Integer> limits, boolean others, boolean bypass) {}

    private static final class Session {
        final UUID id;
        boolean staff;
        String world;
        LegacyShovel selection;
        Drawing drawing;

        Session(UUID id) { this.id = id; }

        void reset() {
            selection = null;
            drawing = null;
        }
    }

    private record Drawing(LegacyShovelMode mode, ClaimSnapshot parent, List<BlockPoint> corners) {}

    private static final class Reply {
        boolean allowed;
        final List<String> messages = new ArrayList<>();
        final List<List<Object>> markers = new ArrayList<>();
        final List<BedrockKit.Stack> items = new ArrayList<>();
        String notice;

        void mark(BlockPoint p, LegacyMarker role) {
            if (markers.size() < LegacyOutline.MAX_MARKERS)
                markers.add(List.of(p.x(), p.y(), p.z(), role.name()));
        }
    }

    private final LegacyClaims claims;
    private final LegacyMessages messages;
    private final Map<String, Session> online = new HashMap<>();
    private final boolean authenticated;

    private BedrockClaims(Path data, boolean authenticated) throws IOException {
        this.authenticated = authenticated;
        // These keys are deliberately incompatible with Java UUID and historical name stores.
        String mode = authenticated ? "bedrock-xuid-v1" : "bedrock-offline-test-v1";
        Path marker = data.resolve("identity.mode");
        Files.createDirectories(data);
        if (Files.notExists(marker)) {
            try (var entries = Files.list(data)) {
                if (entries.findAny().isPresent()) throw new IOException("Refusing an unmarked GP3D store");
            }
            Files.writeString(marker, mode + "\n", StandardOpenOption.CREATE_NEW);
        }
        if (!mode.equals(Files.readString(marker).trim()))
            throw new IOException("GP3D identity mode mismatch. Use the original mode or a separate server directory.");
        messages = LegacyMessages.load(data);
        claims = new LegacyClaims(data, -64, 319, (key, fallback, arguments) -> {
            if (key.equals("listed")) {
                String[] parts = arguments[0].toString().split(":", 4);
                if (parts.length == 4 && parts[0].equals("bedrock") && parts[1].matches("(?:[0-9a-f]{2})+")) {
                    String level = new String(HexFormat.of().parseHex(parts[1]), StandardCharsets.UTF_8);
                    arguments[0] = level + " (" + parts[2] + "):" + parts[3];
                }
            }
            return messages.render(key, fallback, arguments);
        });
        claims.commands.enableShovelModes();
    }

    private static List<String> kitItems(Path data) throws IOException {
        try {
            return ClaimKit.decode(Files.readString(data.resolve("config.yml"))).items()
                    .stream().map(ClaimKit.Item::name).distinct().toList();
        } catch (IllegalArgumentException invalid) {
            return List.of(); // The shared command reports invalid kits without disabling protection.
        }
    }

    private boolean join(Request request) {
        if (request.session == null || request.session.isBlank() || online.containsKey(request.session)
                || request.name == null || request.name.isBlank()) return false;
        String key;
        if (authenticated) {
            if (request.xuid == null || !request.xuid.matches("[1-9][0-9]{0,19}")) return false;
            try {
                Long.parseUnsignedLong(request.xuid);
            } catch (NumberFormatException invalid) {
                return false;
            }
            key = "GP3D:BedrockXuid:" + request.xuid;
        } else {
            key = "GP3D:BedrockTest:" + request.name;
        }
        UUID id = UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
        for (Session session : online.values()) if (session.id.equals(id)) return false;
        Session s = new Session(id);
        s.staff = request.staff;
        online.put(request.session, s);
        claims.join(id, request.name, () -> s.staff);
        return true;
    }

    private Reply handle(Request r) {
        Reply out = new Reply();
        if ("join".equals(r.op)) {
            out.allowed = join(r);
            return out;
        }
        Session s = online.get(r.session);
        if (r.session != null && s == null) return out;
        if (s != null) {
            s.staff = r.staff;
            claims.recheckIgnoring();
            switch (r.op) {
                case "quit" -> {
                    online.remove(r.session);
                    claims.quit(s.id);
                    return out;
                }
                case "reset" -> { s.reset(); return out; }
                case "accrue" -> { claims.accrue(s.id); return out; }
                case "kit" -> {
                    Map<Session, UUID> connected = new HashMap<>();
                    online.values().forEach(player -> connected.put(player, player.id));
                    Session recipient = online.get(r.recipient);
                    BedrockKit.Stack[] slots = new BedrockKit.Stack[Math.min(36, r.slots)];
                    out.messages.add(claims.giveKit(s, connected, r.args, r.others, r.bypass,
                            new BedrockKit(r.limits), target -> target == recipient ? slots : new BedrockKit.Stack[0],
                            target -> Arrays.stream(slots).filter(Objects::nonNull).forEach(out.items::add),
                            (target, notice) -> out.notice = notice));
                    out.allowed = !out.items.isEmpty();
                    return out;
                }
            }
        }

        String w = r.world;
        if (w == null || w.isBlank() || w.contains(";")) return out;
        if (s != null && !w.equals(s.world)) {
            s.reset();
            s.world = w;
        }
        int x = r.point[0], y = r.point[1], z = r.point[2];
        UUID id = s == null ? null : s.id;
        out.allowed = switch (r.op) {
            case "build" -> claims.canBuild(id, w, x, y, z);
            case "use" -> claims.canUse(id, w, x, y, z);
            case "access" -> claims.canAccess(id, w, x, y, z);
            case "pvp" -> claims.canPvp(w, x, y, z);
            case "flow" -> {
                int[] p = r.targets[0];
                yield claims.canFlow(w, x, y, z, p[0], p[1], p[2]);
            }
            case "cross" -> Arrays.stream(r.targets).allMatch(p -> claims.canCross(w, x, y, z, p[0], p[1], p[2]));
            case "sticky" -> sticky(w, x, y, z);
            case "blast" -> claims.canExplode(w, x, y, z)
                    && Arrays.stream(r.targets).allMatch(p -> claims.canExplode(w, p[0], p[1], p[2]));
            case "command" -> s != null && command(s, r, out);
            case "shovel" -> s != null && shovel(s, w, new BlockPoint(x, y, z), out);
            case "nearby" -> {
                if (s == null) yield false;
                var nearby = claims.nearby(w, x, y, z, claims.tools.radius);
                for (ClaimSnapshot claim : nearby) {
                    if (out.markers.size() >= LegacyOutline.MAX_MARKERS) break;
                    LegacyOutline.show(claim, y, out::mark, null);
                }
                out.messages.add("§b" + messages.text(MessageKey.SHOW_NEARBY_CLAIMS, nearby.size()));
                yield true;
            }
            default -> false;
        };
        if (!out.allowed && s != null) {
            MessageKey denial = switch (r.op) {
                case "build" -> MessageKey.NO_BUILD_PERMISSION;
                case "use" -> MessageKey.NO_CONTAINERS_PERMISSION;
                case "access" -> MessageKey.NO_ACCESS_PERMISSION;
                default -> null;
            };
            if (denial != null) {
                ClaimSnapshot claim = claims.at(w, x, y, z);
                if (claim != null) out.messages.add("§c" + messages.text(denial, claims.ownerName(claim)));
            }
        }
        return out;
    }

    private boolean command(Session s, Request r, Reply out) {
        String[] args = claims.commands.resolve(r.label, r.args, r.yaw, r.pitch);
        if (args == null || !claims.commandWithMarkers(s.id, s.staff, s.world, r.point[0], r.point[1], r.point[2],
                args, out.messages::add, out::mark, null)) return false;
        switch (args[0]) {
            case "help" -> out.messages.add("§e" + messages.message("BedrockToolHelp",
                    "/bc | /subdivideclaim | /3dsc | /shapedclaim | /ssc"));
            case "staffhelp" -> out.messages.add("§e" + messages.message("BedrockStaffHelp",
                    "/acb <player> <amount> | /scb <player> <amount> | /ac | /3dac | /ic"));
            case "mode", "adminmode", "basicmode" -> s.reset();
            default -> {
                if (LegacyCommands.changesAccess(args)) s.reset();
            }
        }
        return true;
    }

    // Bedrock's piston events omit the attached blocks. A slime or honey assembly can
    // branch in any direction within the 12-block push limit, plus one destination.
    private boolean sticky(String world, int x, int y, int z) {
        int reach = 13;
        if (!claims.intersects(world, ClaimBounds.rectangle(x - reach, y - reach, z - reach,
                x + reach, y + reach, z + reach))) return true;
        ClaimSnapshot origin = claims.at(world, x, y, z);
        for (int dx = -reach; dx <= reach; dx++) {
            int dyMax = reach - Math.abs(dx);
            for (int dy = -dyMax; dy <= dyMax; dy++) {
                int dzMax = dyMax - Math.abs(dy);
                for (int dz = -dzMax; dz <= dzMax; dz++) {
                    if (claims.at(world, x + dx, y + dy, z + dz) != origin) return false;
                }
            }
        }
        return true;
    }

    private boolean shovel(Session s, String w, BlockPoint p, Reply out) {
        LegacyShovelMode mode = claims.shovelMode(s.id);
        if ((s.drawing != null && mode != s.drawing.mode)
                || (s.selection != null && s.selection.administrative != (mode == LegacyShovelMode.ADMIN))) {
            // A revoked administrative selection must never finish as a personal claim.
            s.reset();
            out.messages.add("§c" + messages.text(MessageKey.NO_PERMISSION_FOR_COMMAND));
            return false;
        }
        if (mode != LegacyShovelMode.BASIC && mode != LegacyShovelMode.ADMIN) return draw(s, mode, p, out);
        if (s.selection == null) {
            ClaimSnapshot at = claims.at(w, p.x(), p.y(), p.z());
            if (at != null && (!claims.canEdit(s.id, at, s.staff) || !LegacyShovel.isResizeCorner(at, p.x(), p.z()))) {
                out.messages.add("§c" + messages.text(MessageKey.CREATE_CLAIM_FAIL_OVERLAP));
                return false;
            }
            s.selection = new LegacyShovel(p, at, mode == LegacyShovelMode.ADMIN);
            out.messages.add("§e" + messages.text(at == null ? MessageKey.CLAIM_START : MessageKey.RESIZE_START));
            out.mark(p, LegacyMarker.CORNER);
            return true;
        }
        ClaimSnapshot created = s.selection.finish(claims, s.id, s.staff, w, p.x(), p.z(), out.messages::add);
        if (created == null) return false;
        s.selection = null;
        LegacyOutline.show(created, p.y() + 1, out::mark, null);
        return true;
    }

    // Collect only the clicks here. LegacyClaims checks the original parent again at commit
    // and owns geometry, overlap, nesting, limits, accounting and persistence.
    private boolean draw(Session s, LegacyShovelMode mode, BlockPoint p, Reply out) {
        if (s.drawing == null) {
            ClaimSnapshot at = claims.at(s.world, p.x(), p.y(), p.z());
            if (mode.subdivision) {
                if (at == null || !claims.canEdit(s.id, at, s.staff)) {
                    out.messages.add("§c" + messages.text(MessageKey.NO_PERMISSION_FOR_COMMAND));
                    return false;
                }
                if ((!mode.volume && at.threeDimensional()) || (at.subdivision() && !claims.tools.allowNestedSubClaims)) {
                    out.messages.add("§c" + messages.text(MessageKey.RESIZE_FAIL_OVERLAP_SUBDIVISION));
                    return false;
                }
            } else if (at != null) {
                out.messages.add("§c" + messages.text(MessageKey.CREATE_CLAIM_FAIL_OVERLAP_SHORT));
                return false;
            }
            s.drawing = new Drawing(mode, at, new ArrayList<>());
        }
        ClaimSnapshot parent = s.drawing.parent;
        if (parent != null && !parent.bounds().contains(p.x(), p.y(), p.z(), !parent.threeDimensional())) {
            out.messages.add("§c" + messages.text(MessageKey.RESIZE_FAIL_SUBDIVISION_EXCEEDS_PARENT));
            return false;
        }
        List<BlockPoint> corners = s.drawing.corners;
        if (corners.isEmpty() || (mode.shaped && !sameColumn(corners.get(0), p))) {
            if (!corners.isEmpty()) {
                BlockPoint last = corners.get(corners.size() - 1);
                if (sameColumn(last, p)) return false;
                if (corners.size() >= 64 || (last.x() != p.x() && last.z() != p.z())) {
                    out.messages.add("§c" + messages.message("ShapedAxis",
                            "Choose a corner on the same X or Z as your previous corner."));
                    return false;
                }
            }
            corners.add(p);
            corners.forEach(corner -> out.mark(corner, LegacyMarker.CORNER));
            out.messages.add("§e" + (mode.shaped ? messages.message("ShapedCornerPlaced",
                    "Corner set. Click the first corner again to close the outline.")
                    : messages.text(mode.subdivision ? MessageKey.SUBDIVISION_START : MessageKey.CLAIM_START)));
            return true;
        }
        if (!mode.shaped && corners.get(0).equals(p)) return false;
        List<BlockPoint> path = mode.shaped ? corners : List.of(corners.get(0), p);
        ClaimSnapshot created = claims.drawSelection(s.id, s.staff, s.world, mode, parent, path, out.messages::add);
        if (created == null) return false;
        s.reset();
        LegacyOutline.show(created, p.y() + 1, out::mark, null);
        return true;
    }

    private static boolean sameColumn(BlockPoint a, BlockPoint b) {
        return a.x() == b.x() && a.z() == b.z();
    }

    public static void main(String[] args) throws IOException {
        Path data = Path.of(args[0]).toAbsolutePath();
        if (!Set.of("online", "offline-test").contains(args[1])) throw new IOException("Unknown identity mode");
        Files.createDirectories(data.getParent());
        try (var file = FileChannel.open(data.resolveSibling(".gp3d-endstone.lock"),
                        StandardOpenOption.WRITE, StandardOpenOption.CREATE);
             var lock = file.tryLock();
             var input = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
             var output = new PrintStream(System.out, true, StandardCharsets.UTF_8)) {
            if (lock == null) throw new IOException("Another GP3D engine already owns this directory");
            System.setOut(System.err);
            BedrockClaims engine = new BedrockClaims(data, args[1].equals("online"));
            Gson json = new Gson();
            output.println(json.toJson(Map.of("ready", 1, "kit", kitItems(data),
                    "commands", engine.claims.commands.registeredNames())));
            for (String line; (line = input.readLine()) != null; ) {
                output.println(json.toJson(engine.handle(json.fromJson(line, Request.class))));
                if (output.checkError()) break;
            }
        }
    }
}
