package com.griefprevention.endstone;

import com.google.gson.Gson;
import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.claims.ClaimKit;
import com.griefprevention.claims.ClaimSnapshot;
import com.griefprevention.legacy.LegacyClaims;
import com.griefprevention.legacy.LegacyDrawing;
import com.griefprevention.legacy.LegacyCommands;
import com.griefprevention.legacy.LegacyMessages;
import com.griefprevention.legacy.LegacyMarker;
import com.griefprevention.legacy.LegacyOutline;
import com.griefprevention.legacy.LegacyScroll;
import com.griefprevention.legacy.LegacyShovel;
import com.griefprevention.legacy.LegacyShovelMode;
import com.griefprevention.messages.MessageKey;
import com.griefprevention.protection.BlockPoint;

import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.function.Function;

/** Private, ordered stdin/stdout channel to a single Endstone process. No network listener. */
public final class BedrockClaims {
    private record Request(String op, String session, String xuid, String name, boolean staff,
                           String world, int[] point, int[][] targets, String label, String[] args,
                           float yaw, float pitch, String recipient, int slots,
                           Map<String, Integer> limits, boolean others, boolean bypass,
                           double[] ray, int previousSlot, int newSlot, boolean shovel, boolean canClaim3D) {}

    private static final class Session {
        final UUID id;
        boolean staff;
        boolean canClaim3D;
        String world;
        LegacyShovel selection;
        LegacyDrawing drawing;
        LegacyScroll scroll;

        Session(UUID id) { this.id = id; }

        void reset() {
            selection = null;
            drawing = null;
            scroll = null;
        }
    }

    private static final class Reply {
        boolean allowed;
        boolean scrolling;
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
    private final Function<ClaimBounds, String> inspect;
    private boolean largeBoundary;

    private BedrockClaims(Path data, boolean authenticated, Function<ClaimBounds, String> inspect) throws IOException {
        this.authenticated = authenticated;
        this.inspect = inspect;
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
        }, this::checkBoundary);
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
        claims.join(id, request.name, () -> s.staff, () -> s.staff, () -> s.canClaim3D);
        return true;
    }

    private Reply handle(Request r) {
        Reply out = new Reply();
        largeBoundary = false;
        if ("join".equals(r.op)) {
            out.allowed = join(r);
            return out;
        }
        Session s = online.get(r.session);
        if (r.session != null && s == null) return out;
        if (s != null) {
            s.staff = r.staff;
            if ("command".equals(r.op) || "shovel".equals(r.op) || "scroll".equals(r.op)) {
                s.canClaim3D = r.canClaim3D;
            }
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
            case "ignite" -> s != null && ignite(s.id, w, x, y, z, out);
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
            case "scroll" -> s != null && scroll(s, r, out);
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
        if (out.allowed && largeBoundary) {
            out.messages.add("§e" + messages.message("BedrockLargeBoundary",
                    "Large boundary. Check existing hoppers, droppers, dispensers and rails along the boundary manually."));
        }
        out.scrolling = s != null && s.scroll != null;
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

    // Fire can catch in air next to fuel. The Bedrock probe burned wool two blocks
    // across and five above an ignition. Cover the potential fire cells and their
    // adjacent fuel in the claim index, without fetching terrain or loading chunks.
    private boolean ignite(UUID id, String world, int x, int y, int z, Reply out) {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = -2; dy <= 5; dy++) {
                    if (claims.canBuild(id, world, x + dx, y + dy, z + dz)) continue;
                    ClaimSnapshot denied = claims.at(world, x + dx, y + dy, z + dz);
                    out.messages.add("§c" + messages.text(MessageKey.NO_BUILD_PERMISSION, claims.ownerName(denied)));
                    return false;
                }
            }
        }
        return true;
    }

    private boolean scroll(Session s, Request r, Reply out) {
        LegacyScroll edit = s.scroll;
        if ("cancel".equals(r.label)) {
            s.reset();
            out.messages.add("§e" + messages.text(MessageKey.SCROLL_RESIZE_CANCELLED));
            return edit != null;
        }
        if (!r.shovel) {
            s.reset();
            out.messages.add("§c" + messages.text(MessageKey.SCROLL_RESIZE_NEED_TOOL));
            return false;
        }
        if ("start".equals(r.label)) {
            s.reset();
            ClaimSnapshot selected = LegacyScroll.target(claims, s.world, r.point, r.ray);
            if (selected == null) {
                out.messages.add("§c" + messages.message("BedrockScrollTarget",
                        "Stand inside a shaped subdivision or aim at it with your shovel."));
                return false;
            }
            if (!claims.canEdit(s.id, selected, s.staff)) {
                out.messages.add("§c" + messages.text(MessageKey.NO_PERMISSION_FOR_COMMAND));
                return false;
            }
            s.scroll = new LegacyScroll(selected, r.previousSlot);
            out.messages.add("§e" + messages.message("BedrockScrollStart",
                    "Scroll resize. Look at a side and scroll. Right-click to apply or use /sr cancel."));
            LegacyOutline.show(selected, r.point[1], out::mark, null);
            return true;
        }
        if (edit == null || edit.expired() || !claims.canEdit(s.id, edit.selected, s.staff)) {
            s.reset();
            out.messages.add("§c" + messages.text(edit != null && edit.expired()
                    ? MessageKey.SCROLL_RESIZE_TIMED_OUT : MessageKey.SCROLL_RESIZE_CANCELLED));
            return false;
        }
        if ("step".equals(r.label)) {
            int step = edit.scroll(r.previousSlot, r.newSlot);
            if (step == 0) {
                s.reset();
                out.messages.add("§e" + messages.text(MessageKey.SCROLL_RESIZE_CANCELLED));
                return false;
            }
            if (!edit.move(r.ray, step, -64, 319)) {
                out.messages.add("§c" + messages.text(MessageKey.SCROLL_RESIZE_LIMIT));
                return true;
            }
            ClaimSnapshot preview = edit.preview();
            ClaimBounds b = preview.bounds();
            String size = messages.message("ScrollResizeSizeShaped", "{0} blocks", b.area());
            out.messages.add("§e" + size + (preview.threeDimensional() ? " (Y " + b.minY() + "–" + b.maxY() + ")" : ""));
            LegacyOutline.show(preview, r.point[1], out::mark, null);
            return true;
        }
        if (!"apply".equals(r.label)) return false;
        ClaimBounds proposed = edit.preview().bounds();
        if (proposed.equals(edit.selected.bounds())) {
            s.reset();
            out.messages.add("§e" + messages.text(MessageKey.SCROLL_RESIZE_UNCHANGED));
            return true;
        }
        ClaimSnapshot saved = claims.resizeShapedSubdivision(s.id, s.staff, s.world, edit.selected, proposed, out.messages::add);
        if (saved == null) return false;
        s.reset();
        LegacyOutline.show(saved, r.point[1], out::mark, null);
        return true;
    }

    private boolean command(Session s, Request r, Reply out) {
        String[] args = claims.commands.resolve(r.label, r.args, r.yaw, r.pitch);
        if (args == null || !claims.commandWithMarkers(s.id, s.staff, s.world, r.point[0], r.point[1], r.point[2],
                args, out.messages::add, out::mark, null, minY(s.world), maxY(s.world))) return false;
        switch (args[0]) {
            case "help" -> out.messages.add("§e" + messages.message("BedrockToolHelp",
                    "/bc | /3dc | /subdivideclaim | /3dsc | /shapedclaim | /ssc | /3dssc | /sr"));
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

    private boolean draw(Session s, LegacyShovelMode mode, BlockPoint p, Reply out) {
        if (s.drawing == null) s.drawing = new LegacyDrawing(mode);
        ClaimSnapshot created = s.drawing.click(claims, messages, s.id, s.staff, s.world, p, out.messages::add,
                corners -> corners.forEach(corner -> out.mark(corner, LegacyMarker.CORNER)));
        if (created == null) return !out.markers.isEmpty();
        s.reset();
        LegacyOutline.show(created, p.y() + 1, out::mark, null);
        return true;
    }

    private static int minY(String key) {
        return key.endsWith(":overworld") ? -64 : 0;
    }

    private static int maxY(String key) {
        return key.endsWith(":nether") ? 127 : key.endsWith(":end") ? 255 : 319;
    }

    private String checkBoundary(ClaimSnapshot proposed) {
        ClaimBounds bounds = proposed.bounds();
        // The shared index spans the entire Overworld. Reject edits beyond a shorter
        // dimension's build limits before either inspecting the terrain or saving.
        if (proposed.threeDimensional()) {
            String key = proposed.worldKey();
            if (bounds.minY() < minY(key) || bounds.maxY() > maxY(key)) {
                return "§c" + messages.message("ClaimDimensionsOutOfBounds",
                        "Those dimensions would put the claim outside the allowed world bounds.");
            }
        }
        String status = bounds.area() > 8192 || (long) bounds.xLength() * bounds.zLength() > 32768
                ? "large" : inspect.apply(bounds);
        return switch (status) {
            case "clear" -> null;
            case "large" -> {
                largeBoundary = true;
                yield null;
            }
            case "linked" -> "§c" + messages.message("BedrockInventoryBoundary",
                    "This boundary splits a hopper or dropper connection. Disconnect it or move the boundary.");
            case "dispenser" -> "§c" + messages.message("BedrockDispenserBoundary",
                    "A dispenser points across this boundary. Turn it away or move the boundary.");
            case "rail" -> "§c" + messages.message("BedrockRailBoundary",
                    "This boundary separates a rail from a connected inventory. Move the rail or the boundary.");
            default -> "§c" + messages.message("BedrockUnloadedBoundary",
                    "Could not inspect the whole boundary. Load the surrounding chunks and try again.");
        };
    }

    // Ask the server thread for one bounded scan before writing. The private channel
    // stays locked until this request and its eventual command reply have both completed.
    private static String inspect(ClaimBounds b, Gson json, BufferedReader input, PrintStream output) {
        List<int[]> columns = new ArrayList<>();
        for (int dx = 0; dx < b.xLength(); dx++) {
            int x = b.minX() + dx;
            for (int dz = 0; dz < b.zLength(); dz++) {
                int z = b.minZ() + dz;
                if (b.containsColumn(x, z)) columns.add(new int[]{x, z});
            }
        }
        output.println(json.toJson(Map.of("inspect", columns, "floor", b.minY(), "ceiling", b.maxY())));
        try {
            return Objects.requireNonNull(input.readLine(), "Endstone stopped during volume inspection");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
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
            Gson json = new Gson();
            BedrockClaims engine = new BedrockClaims(data, args[1].equals("online"),
                    b -> inspect(b, json, input, output));
            Set<String> commands = new LinkedHashSet<>(engine.claims.commands.registeredNames());
            Collections.addAll(commands, "scrollresize", "sr", "src", "scrollresizeclaim");
            output.println(json.toJson(Map.of("ready", 1, "kit", kitItems(data), "commands", commands)));
            for (String line; (line = input.readLine()) != null; ) {
                output.println(json.toJson(engine.handle(json.fromJson(line, Request.class))));
                if (output.checkError()) break;
            }
        }
    }
}
