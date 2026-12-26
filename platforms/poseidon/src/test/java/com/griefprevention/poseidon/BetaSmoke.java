package com.griefprevention.poseidon;

import com.sun.net.httpserver.HttpServer;
import net.minecraft.server.Packet;
import net.minecraft.server.Packet0KeepAlive;
import net.minecraft.server.Packet1Login;
import net.minecraft.server.Packet2Handshake;
import net.minecraft.server.Packet3Chat;
import net.minecraft.server.Packet7UseEntity;
import net.minecraft.server.Packet13PlayerLookMove;
import net.minecraft.server.Packet14BlockDig;
import net.minecraft.server.Packet15Place;
import net.minecraft.server.Packet21PickupSpawn;
import net.minecraft.server.Packet22Collect;
import net.minecraft.server.Packet53BlockChange;
import net.minecraft.server.Packet100OpenWindow;
import net.minecraft.server.Packet101CloseWindow;
import net.minecraft.server.Packet102WindowClick;
import net.minecraft.server.Packet106Transaction;
import net.minecraft.server.Packet255KickDisconnect;

import java.io.Closeable;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.jar.JarFile;

/** Real protocol 14 packets. The test client borrows only the pinned server's packet codecs. */
public final class BetaSmoke implements Closeable
{
    private static final int REJECT_PROTOCOL = Integer.getInteger("gp3d.test.rejectProtocol", 0);
    private final Socket socket;
    private final DataInputStream input;
    private final DataOutputStream output;
    private int windows;
    private int slots;
    private int windowId, closedId;
    private short transaction;
    private int entityId;
    private Packet21PickupSpawn dropped;

    public static void main(String[] args) throws Exception
    {
        Path run = Files.createTempDirectory(Paths.get(args[0]), "beta-");
        System.out.println("Test server logs: " + run);
        Path plugins = Files.createDirectories(run.resolve("plugins"));
        Files.copy(Paths.get(args[1]), plugins.resolve("GP3D.jar"));
        // Incompatible Bukkit releases cannot load the fixture's event classes.
        if (REJECT_PROTOCOL == 0) Files.copy(Paths.get(args[2]), plugins.resolve("fixture.jar"));
        Path server = args[3].isEmpty() ? Paths.get(Packet.class.getProtectionDomain().getCodeSource().getLocation().toURI())
                : Paths.get(args[3]).toAbsolutePath();
        String java = args[4].isEmpty() ? System.getProperty("java.home") + "/bin/java" : args[4];
        int port;
        try (ServerSocket portFinder = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")))
        {
            port = portFinder.getLocalPort();
        }
        Files.write(run.resolve("server.properties"), ("server-ip=127.0.0.1\nserver-port=" + port
                + "\nonline-mode=false\nallow-nether=true\nspawn-animals=true\nspawn-monsters=true\npvp=true"
                + "\nlevel-seed=gp3dbeta\nview-distance=4\nspawn-protection=0\n").getBytes(StandardCharsets.UTF_8));
        // V2 and UberBukkit still query profile services in offline mode. Return "no such profile"
        // locally so no real account or external Minecraft session is required by the test.
        HttpServer profiles = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        profiles.createContext("/", exchange -> {
            if (exchange.getRequestMethod().equals("POST"))
            {
                exchange.sendResponseHeaders(200, 2);
                exchange.getResponseBody().write("[]".getBytes(StandardCharsets.UTF_8));
            }
            else exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        profiles.start();
        try (JarFile archive = new JarFile(server.toFile()))
        {
            String endpoint = "http://127.0.0.1:" + profiles.getAddress().getPort() + "/";
            if (archive.getEntry("com/legacyminecraft/poseidon/network/login/LoginProcessHandler.class") != null)
            {
                Path config = Files.createDirectories(run.resolve("config"));
                Files.write(config.resolve("global-config.yml"), ("version: 1\nupdate-notifier:\n  enabled: false\n"
                        + "profiles:\n  lookup-by-name-url: " + endpoint + "{name}\n").getBytes(StandardCharsets.UTF_8));
            }
            else
            {
                Files.write(run.resolve("poseidon.yml"), ("settings:\n  uuid-fetcher:\n    always-use-graceful-uuids:\n"
                        + "      enabled: true\n    post:\n      value: " + endpoint
                        + "\n  statistics:\n    enabled: false\n  update-checker:\n    enabled: false\n")
                        .getBytes(StandardCharsets.UTF_8));
            }
            exercise(run, server, java, port, archive.getEntry("uk/betacraft/uberbukkit/Uberbukkit.class") != null);
        }
        finally
        {
            profiles.stop(0);
        }
    }

    private static void exercise(Path run, Path server, String java, int port, boolean uberBukkit) throws Exception
    {
        Path identity = run.resolve("plugins/GriefPrevention3D-Beta/identity.properties");
        for (int pass = 0; pass < 3; pass++)
        {
            // The final startup deliberately requests authenticated profiles on an offline host.
            if (pass == 2)
                Files.write(identity, "mode=authenticated-uuid\n".getBytes(StandardCharsets.UTF_8));
            Path log = run.resolve("pass-" + pass + ".log");
            Process process = new ProcessBuilder(java, "-Xmx640m", "-XX:ActiveProcessorCount=2", "-jar",
                    server.toString(), "--nojline").directory(run.toFile()).redirectErrorStream(true)
                    .redirectOutput(log.toFile()).start();
            try
            {
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(90);
                while (!read(log).contains("Done ("))
                {
                    if (!process.isAlive() || System.nanoTime() > deadline) throw new AssertionError("Startup failed: " + log);
                    Thread.sleep(100);
                }
                if (REJECT_PROTOCOL != 0)
                {
                    String reason = REJECT_PROTOCOL == 14 ? "org/bukkit/event/block/BlockPistonEvent"
                            : "Expected Beta 1.7.3 cursor and inventory close methods";
                    String output = read(log);
                    if (!output.contains(reason) || !output.contains("[GP3D] Claim protection unavailable")
                            || output.contains("[GP3D] Beta protection active"))
                        throw new AssertionError("Expected incompatible server refusal: " + log);
                    expectRefusal(port);
                }
                else if (pass == 2)
                {
                    if (!read(log).contains("authenticated-uuid requires online-mode"))
                        throw new AssertionError("Expected identity refusal: " + log);
                    expectRefusal(port);
                    if (!"name".equals(read(identity.resolveSibling("data/identity.mode")).trim()))
                        throw new AssertionError("Mode changed on rejected startup");
                    System.out.println("PASS incompatible identity mode rejects login and preserves marker");
                }
                else
                {
                    if (!read(log).contains("[GP3D] Beta protection active")) throw new AssertionError("Enable failed: " + log);
                    try (BetaSmoke owner = new BetaSmoke(port, "LandOwner"); BetaSmoke guest = new BetaSmoke(port, "GuestTest"))
                    {
                        owner.command("/gpfixture prepare", "ready=prepare");
                        guest.command("/gpfixture prepare", "ready=prepare");
                        if (pass == 0) first(process, owner, guest);
                        else restart(owner, guest);
                        // The 2011 server closes both streams on a client quit even if the writer
                        // is flushing queued chunks. Ask the host to finish both sessions first.
                        console(process, "gpfixture disconnect");
                        guest.disconnected();
                        owner.disconnected();
                    }
                }
            }
            finally
            {
                if (process.isAlive())
                {
                    console(process, "stop");
                    if (!process.waitFor(30, TimeUnit.SECONDS))
                    {
                        process.destroyForcibly();
                        throw new AssertionError("Server did not stop");
                    }
                }
            }
            String output = read(log);
            if (REJECT_PROTOCOL != 0)
            {
                if (process.exitValue() != 0 || !output.contains("Saving chunks") || output.contains("Exception in thread"))
                    throw new AssertionError("Incompatible server failed to shut down: " + log);
                System.out.println("PASS incompatible host refused protocol " + REJECT_PROTOCOL + " login");
                return;
            }
            int threadFailure = output.indexOf("Exception in thread");
            if (threadFailure >= 0)
            {
                // UberBukkit 2.0.2 invokes its non-idempotent stop() again from a JVM shutdown hook.
                if (!uberBukkit || !output.startsWith("Exception in thread \"Thread-2\"", threadFailure)
                        || threadFailure < output.lastIndexOf("Stopping server")
                        || output.lastIndexOf("Stopping server") < output.lastIndexOf("Saving chunks"))
                    throw new AssertionError("Unexpected thread failure: " + log);
                System.out.println("WARN UberBukkit second shutdown after saving chunks: " + log);
            }
            if (process.exitValue() != 0 || output.contains("Could not pass event") || output.contains("NoSuchMethodError")
                    || output.contains("NoSuchFieldError") || output.contains("NoClassDefFoundError")
                    || output.contains("AssertionError") || output.contains("java.net.SocketException")
                    || !output.contains("[GP3DTestFixture] Online at shutdown: 0") || !output.contains("Saving chunks"))
                throw new AssertionError("Server failed: " + log);
            System.out.println("PASS shutdown with 0 online, save and exit 0 (pass " + pass + ")");
        }
        System.out.println("PASS Beta claims, trust, markers, interactions, event cancellation and persistence");
    }

    private static void console(Process process, String command) throws IOException
    {
        process.getOutputStream().write((command + "\n").getBytes(StandardCharsets.UTF_8));
        process.getOutputStream().flush();
    }

    private static String read(Path file) throws IOException
    {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }

    private void role(Process process, String role) throws IOException
    {
        console(process, ("staff".equals(role) ? "op" : "deop") + " GuestTest");
        console(process, "gpfixture " + role);
        waitFor(packet -> packet instanceof Packet3Chat && ((Packet3Chat) packet).message.equals("role=" + role), role);
    }

    private static void staff(Process process, BetaSmoke owner, BetaSmoke guest) throws IOException
    {
        guest.command("/claim list LandOwner", "You lack permission");
        guest.send(new Packet3Chat("/deleteclaim"));
        guest.send(new Packet3Chat("/ic"));
        guest.send(new Packet3Chat("/acb LandOwner 200"));
        guest.build("100 100 100", false);
        owner.command("/claim blocks", "Remaining claim blocks: 19");
        owner.role(process, "staff");
        guest.command("/aclaim help", "/aclaim create");
        guest.command("/claimslist LandOwner", "(96, 96) 81");
        guest.command("/gpfixture denystaff", "ready=denystaff");
        guest.command("/aclaim delete", "You lack permission");
        guest.command("/aclaim blocks bonus LandOwner 200", "You lack permission");
        guest.command("/gpfixture allowstaff", "ready=allowstaff");
        guest.command("/acb LandOwner 7", "Bonus claim blocks for LandOwner: 7");
        guest.command("/aclaim blocks accrued LandOwner 120", "Accrued claim blocks for LandOwner: 120");
        owner.command("/claim blocks", "Remaining claim blocks: 46");

        guest.build("100 100 100", false);
        guest.command("/ic", "Ignoring claims enabled");
        guest.build("100 100 100", true);
        guest.command("/claim resize 1", "You lack permission");
        guest.command("/trust GuestTest", "You lack permission");
        guest.command("/aclaim ignore", "Ignoring claims disabled");
        guest.chest(102, 100, 0);
        guest.command("/ignoreclaims", "Ignoring claims enabled");
        guest.command("/gpfixture seedblock 54", "ready=seedblock");
        guest.openWindow(102, 100, 27);
        owner.role(process, "ordinary");
        guest.waitFor(packet -> guest.closedId == guest.windowId, "revoked staff window closed");
        guest.verifyClosed(0, 3, "window block", "3 player=0 cursor=0");
        guest.build("100 100 100", false);
        owner.role(process, "staff");
        guest.chest(102, 100, 0);
        guest.command("/makeadmin", "Updated claim #");
        guest.command("/aclaim list", "Administrative claims");
        owner.build("100 100 100", false);
        guest.build("100 100 100", true);
        guest.command("/aclaim makebasic", "Updated claim #");
        guest.command("/transferclaim LandOwner", "Repeat /transferclaim");
        guest.command("/aclaim transfer LandOwner confirm", "Updated claim #");
        guest.build("100 100 100", false);
        owner.build("100 100 100", true);
        guest.command("/deleteclaim", "Deleted claim #");
        guest.command("/ac", "Administrative claim mode enabled");
        guest.command("/claim create 4", "Created claim #");
        guest.command("/bc", "Basic claim mode enabled");
        guest.command("/adminclaimslist", "(96, 96) 81");
        guest.openWindow(102, 100, 27);
        owner.role(process, "ordinary");
        guest.waitFor(packet -> guest.closedId == guest.windowId, "revoked administrative window closed");
        guest.verifyClosed(0, 3, "window block", "3 player=0 cursor=0");
        guest.build("100 100 100", false);
        owner.role(process, "staff");
        guest.command("/gpfixture emptyblock", "ready=emptyblock");
        guest.command("/aclaim delete", "Deleted claim #");
        owner.role(process, "ordinary");
        owner.command("/claim create 4", "Created claim #");
    }

    private static void first(Process process, BetaSmoke owner, BetaSmoke guest) throws IOException
    {
        owner.command("/gpfixture commands", "ready=commands");
        owner.command("/claim help", "/claim create");
        owner.command("/claim blocks", "Remaining claim blocks");
        owner.command("/claim create 4", "Created claim #");
        owner.command("/claimslist", "Remaining claim blocks");
        staff(process, owner, guest);
        owner.terrainPreview(guest);
        owner.build("100 100 100", true);
        guest.build("104 100 100", false);
        guest.build("105 100 100", true);
        owner.command("/claimpvp", "Updated claim #");
        guest.command("/gpfixture events", "ready=events");
        guest.command("/gpfixture spread", "ready=spread");
        guest.fight(owner, 104); // victim inside, attacker outside
        guest.fight(owner, 111); // all in wilderness
        guest.items(104, false);
        guest.items(111, true);
        owner.egg(104, true);
        owner.command("/gpfixture return", "ready=return");
        guest.command("/gpfixture return", "ready=return");
        guest.command("/gpfixture physics", "ready=physics");
        guest.ignite(false);
        owner.ignite(true);
        guest.checkResult("wildfire", "wildfire=", "protected shelf/air, wilderness consumed/fire");
        guest.chest(102, 100, 0);
        guest.torch(false);
        owner.torch(true);
        guest.dig(false);
        owner.dig(true);
        owner.command("/accesstrust GuestTest", "Updated claim #");
        guest.chest(102, 100, 0);
        owner.command("/gpfixture denyct", "ready=denyct");
        // Bukkit builds use different messages for a denied shortcut. Check the actual chest.
        owner.send(new Packet3Chat("/ct GuestTest"));
        owner.command("/gpfixture sync", "ready=sync");
        guest.chest(102, 100, 0);
        owner.command("/claim trust GuestTest container", "You lack permission");
        guest.chest(102, 100, 0);
        owner.command("/gpfixture allowct", "ready=allowct");
        owner.command("/containertrust GuestTest", "Updated claim #");
        owner.command("/trustlist", "container - GuestTest");
        guest.chest(102, 100, 27);
        guest.build("100 100 100", false);
        owner.command("/trust GuestTest", "Updated claim #");
        guest.torch(true);
        guest.dig(true);
        owner.command("/claim resize 3", "Updated claim #");
        owner.hold(280);
        owner.click(102, 100, 100);
        owner.waitFor(packet -> packet instanceof Packet53BlockChange && ((Packet53BlockChange) packet).material == 89
                && ((Packet53BlockChange) packet).a == 97 && ((Packet53BlockChange) packet).b == 99
                && ((Packet53BlockChange) packet).c == 97, "resized glowstone corner");
        owner.command("/claim show", "Claim #");
        owner.waitFor(packet -> packet instanceof Packet53BlockChange && ((Packet53BlockChange) packet).material == 1
                && ((Packet53BlockChange) packet).a == 97 && ((Packet53BlockChange) packet).b == 99
                && ((Packet53BlockChange) packet).c == 97, "marker restored");
    }

    private void terrainPreview(BetaSmoke guest) throws IOException
    {
        command("/gpfixture terrain", "ready=terrain");
        previewPackets(false); // Drain the terrain setup on both connections.
        guest.previewPackets(false);
        List<String> markers = new ArrayList<>();
        List<String> originals = new ArrayList<>();
        for (int x = 96; x <= 104; x++)
        {
            for (int z = 96; z <= 104; z++)
            {
                // Four glowstone corners, with a single gold step along each adjoining edge.
                int distance = Math.min(x - 96, 104 - x) + Math.min(z - 96, 104 - z);
                if (distance > 1) continue;
                int y = BetaFixture.surface(x, z);
                String position = x + "," + y + "," + z + "=";
                int id = BetaFixture.surfaceId(y);
                markers.add(position + (distance == 0 ? "89:0" : "41:0"));
                originals.add(position + id + (id == 35 ? ":11" : ":0"));
            }
        }
        if (markers.size() != 12) throw new AssertionError("Expected four corners and eight gold markers");
        send(new Packet3Chat("/claim show"));
        checkPreview("show", markers, previewPackets(false));
        checkPreview("show observer", Collections.emptyList(), guest.previewPackets(false));
        hold(280);
        click(102, 100, 100);
        List<String> replacement = previewPackets(false);
        int split = Math.min(originals.size(), replacement.size());
        checkPreview("replacement restore", originals, replacement.subList(0, split));
        checkPreview("stick", markers, replacement.subList(split, replacement.size()));
        checkPreview("stick observer", Collections.emptyList(), guest.previewPackets(false));
        checkPreview("timeout restore", originals, previewPackets(true));
        checkPreview("timeout observer", Collections.emptyList(), guest.previewPackets(false));
        hold(0);
        command("/gpfixture prepare", "ready=prepare");
    }

    private List<String> previewPackets(boolean expiry) throws IOException
    {
        send(new Packet3Chat(expiry ? "/gpfixture expiry" : "/gpfixture preview"));
        if (expiry) checkPreview("before timeout", Collections.emptyList(), throughBarrier(true));
        return throughBarrier(true);
    }

    private List<String> throughBarrier(boolean includeTerrain) throws IOException
    {
        List<String> changes = new ArrayList<>();
        waitFor(packet -> {
            if (!(packet instanceof Packet53BlockChange)) return false;
            Packet53BlockChange change = (Packet53BlockChange) packet;
            if (change.a == 100 && change.b == 0 && change.c == 100) return true;
            // Collect both marker materials anywhere, including unwanted mid-edge or off-height blocks.
            if (change.material == 41 || change.material == 89
                    || (includeTerrain && Math.max(Math.abs(change.a - 100), Math.abs(change.c - 100)) == 4))
                changes.add(change.a + "," + change.b + "," + change.c + "=" + change.material + ":" + change.data);
            return false;
        }, "preview packet barrier");
        return changes;
    }

    private static void checkPreview(String stage, List<String> expected, List<String> actual)
    {
        Collections.sort(expected);
        Collections.sort(actual);
        if (!actual.equals(expected))
            throw new AssertionError(stage + " expected " + expected.size() + " changes, got " + actual.size() + " " + actual);
        System.out.println("PASS preview " + stage + " changes=" + actual.size());
    }

    private static List<String> flatMarkers(int[][] corners, int[][] nibs)
    {
        List<String> markers = new ArrayList<>();
        for (int[] corner : corners) markers.add(corner[0] + ",99," + corner[1] + "=89:0");
        for (int[] nib : nibs) markers.add(nib[0] + ",99," + nib[1] + "=41:0");
        return markers;
    }

    private void verifyMarkers(String name, List<String> expected, BetaSmoke observer) throws IOException
    {
        send(new Packet3Chat("/gpfixture barrier"));
        checkPreview(name, expected, throughBarrier(false));
        observer.send(new Packet3Chat("/gpfixture barrier"));
        checkPreview(name + " observer", Collections.emptyList(), observer.throughBarrier(false));
    }

    private static void restart(BetaSmoke owner, BetaSmoke guest) throws IOException
    {
        owner.command("/claim blocks", "Remaining claim blocks: 78");
        guest.build("100 100 100", true);
        owner.command("/untrust GuestTest", "Updated claim #");
        guest.build("103 100 100", false);
        guest.build("104 100 100", true);
        // After the resize, x=103 belongs to the owner while x=104 is wilderness.
        // An untrusted player cannot join a chest to the claimed half from outside.
        owner.placeChest(103, "54,0 held=empty");
        guest.placeChest(104, "54,0 held=54x1");
        owner.placeChest(104, "54,54 held=empty");
        guest.chest(104, 98, 0);
        owner.chest(104, 98, 54);
        owner.command("/claim trust GuestTest container", "Updated claim #");
        guest.command("/gpfixture seedwindow", "ready=seedwindow");
        guest.openWindow(104, 98, 54);
        // A change that retains access must leave the same window usable.
        owner.command("/claim trust GuestTest build", "Updated claim #");
        guest.slot(0, 3, true);
        guest.slot(54, 0, true);
        owner.checkResult("window", "diamonds=", "0,5 player=3 cursor=0");
        owner.command("/claim untrust GuestTest", "Updated claim #");
        guest.verifyClosed(27, 5, "window", "0,5 player=3 cursor=0");
        guest.chest(104, 98, 0);
        guest.overflow(owner, 64, 0); // Full inventory, entire cursor drops.
        guest.overflow(owner, 63, 3); // One diamond still fits, two drop.
        guest.storageCart(owner);
        owner.command("/abandonclaim", "Updated claim #");
        guest.build("100 100 100", true);
        // Open in wilderness. Put three diamonds on the cursor, then claim just
        // one half of the inventory and retry a transfer through the old window.
        guest.command("/gpfixture seedwindow", "ready=seedwindow");
        guest.openWindow(104, 98, 54);
        guest.slot(0, 3, true);
        owner.checkResult("window", "diamonds=", "0,5 player=0 cursor=3");
        owner.command("/claim 3d 3 4", "Created claim #");
        guest.verifyClosed(27, 5, "window", "0,5 player=3 cursor=0");
        List<String> volume = new ArrayList<>();
        for (int x = 97; x <= 103; x++)
            for (int z = 97; z <= 103; z++)
                for (int y = 100; y <= 103; y++)
                {
                    int faces = (x == 97 || x == 103 ? 1 : 0) + (z == 97 || z == 103 ? 1 : 0)
                            + (y == 100 || y == 103 ? 1 : 0);
                    if (faces >= 2) volume.add(x + "," + y + "," + z + "=41:0");
                }
        owner.send(new Packet3Chat("/claim show"));
        owner.verifyMarkers("3D", volume, guest);
        guest.blockWindow(owner, 54, 27);
        guest.blockWindow(owner, 61, 3);
        guest.blockWindow(owner, 23, 9);
        guest.build("100 99 100", true);
        guest.build("100 100 100", false);
        guest.build("100 103 100", false);
        guest.build("100 104 100", true);
        owner.command("/claim extend east 1", "Updated claim #");
        guest.build("104 100 100", false);
        owner.command("/claim sub 2 2", "Created claim #");
        owner.command("/restrictsubclaim", "Updated claim #");
        owner.command("/claim restrictsubclaim", "Updated claim #");
        owner.command("/claim trust GuestTest build", "Updated claim #");
        guest.build("100 101 100", true);
        guest.build("100 102 100", false);
        owner.command("/claim sub 1 1", "Created claim #");
        guest.build("100 100 100", false);
        guest.build("100 101 100", true);
        owner.command("/claim abandon", "Updated claim #");
        owner.command("/claim abandon", "Updated claim #");
        owner.command("/claim abandon", "Updated claim #");
        // Reverse the double chest. A notch leaves x=103 in wilderness but
        // claims x=104, so the second backing inventory must also be checked.
        guest.command("/gpfixture seedwindow", "ready=seedwindow");
        guest.openWindow(103, 98, 54);
        owner.command("/claim shape 98,97 101,97 101,100 104,100 104,97 106,97 106,102 98,102", "Created claim #");
        guest.verifyClosed(0, 3, "window", "3,5 player=0 cursor=0");
        guest.build("103 100 99", true);
        guest.build("104 100 99", false);
        owner.command("/claim abandon", "Updated claim #");
        owner.command("/claim shape 98,98 104,98 104,101 101,101 101,104 98,104", "Created claim #");
        owner.command("/gpfixture prepare", "ready=prepare");
        List<String> outline = flatMarkers(
                new int[][]{{98,98}, {104,98}, {104,101}, {101,101}, {101,104}, {98,104}},
                new int[][]{{99,98}, {103,98}, {104,99}, {104,100}, {103,101}, {102,101},
                        {101,102}, {101,103}, {100,104}, {99,104}, {98,103}, {98,99}});
        owner.send(new Packet3Chat("/claim show"));
        owner.verifyMarkers("L shape", outline, guest);
        owner.hold(280);
        owner.click(102, 100, 100);
        owner.verifyMarkers("L shape stick", outline, guest);
        owner.hold(0);
        guest.build("99 100 103", false);
        guest.build("103 100 99", false);
        guest.build("103 100 103", true);
        // The one-block east edge has only corners. On the two-block south
        // edge the two inward steps meet at (99,104), which must appear once.
        owner.command("/claim abandon", "Updated claim #");
        owner.command("/claim shape 98,98 104,98 104,99 100,99 100,104 98,104", "Created claim #");
        owner.send(new Packet3Chat("/claim show"));
        owner.verifyMarkers("short edges", flatMarkers(
                new int[][]{{98,98}, {104,98}, {104,99}, {100,99}, {100,104}, {98,104}},
                new int[][]{{99,98}, {103,98}, {103,99}, {101,99}, {100,100}, {100,103},
                        {99,104}, {98,103}, {98,99}}), guest);
        owner.command("/gpfixture nether 100", "ready=nether");
        owner.command("/claim 2", "Created claim #");
        guest.bed(owner, 105, false);
        guest.bed(owner, 124, true);
    }

    private void bed(BetaSmoke owner, int x, boolean explode) throws IOException
    {
        command("/gpfixture nether " + x, "ready=nether");
        hold(0);
        click(x, 90, 100);
        Packet3Chat result = (Packet3Chat) owner.waitFor(p -> p instanceof Packet3Chat
                && ((Packet3Chat) p).message.startsWith("bed=" + x), "Nether bed at x=" + x);
        // The incendiary wilderness explosion can leave air or fire at the head's former position.
        String expected = explode ? "cancelled=false head=(0|51) explosions=1" : "cancelled=true head=26 explosions=0";
        if (!result.message.matches("bed=" + x + " " + expected)) throw new AssertionError(result.message);
        System.out.println("PASS " + result.message);
    }

    private void fight(BetaSmoke owner, int x) throws IOException
    {
        send(new Packet3Chat("/gpfixture arena " + x));
        Packet3Chat ids = (Packet3Chat) waitFor(p -> p instanceof Packet3Chat
                && ((Packet3Chat) p).message.startsWith("targets="), "combat targets at x=" + x);
        owner.command("/gpfixture sync", "ready=sync");
        for (String target : ids.message.substring("targets=".length()).split(" "))
        {
            Packet7UseEntity attack = new Packet7UseEntity();
            attack.a = entityId;
            attack.target = Integer.parseInt(target);
            attack.c = 1;
            send(attack);
        }
        command("/gpfixture melee", "ready=melee");
        owner.command("/gpfixture sync", "ready=sync");
        click(-1, 255, -1, 255); // fire the equipped bow
        command("/gpfixture arrow", "ready=arrow");
        command("/gpfixture dispense", "ready=dispense");
    }

    private void egg(int x, boolean allowed) throws IOException
    {
        command("/gpfixture items " + x, "ready=items");
        hold(344); // throw an egg into the wall
        click(-1, 255, -1, 255);
        checkResult("egg", "hatch=", allowed ? "true spawns=1 denied=0 present=true"
                : "false spawns=0 denied=0 present=false");
    }

    private void items(int x, boolean allowed) throws IOException
    {
        egg(x, allowed);
        checkResult("dispenseegg " + x, "hatch=", allowed ? "null spawns=1 denied=0 present=true"
                : "null spawns=0 denied=1 present=false");
        hold(326);
        click(-1, 255, -1, 255);
        checkResult("bucket", "bucket=", allowed ? "325 block=9" : "326 block=0");
        command("/gpfixture water", "ready=water");
        hold(325);
        click(-1, 255, -1, 255);
        checkResult("bucket", "bucket=", allowed ? "326 block=0" : "325 block=9");
    }

    private void checkResult(String test, String prefix, String expected) throws IOException
    {
        send(new Packet3Chat("/gpfixture " + test));
        Packet3Chat result = (Packet3Chat) waitFor(p -> p instanceof Packet3Chat &&
                ((Packet3Chat) p).message.startsWith(prefix), test + " -> " + prefix + expected);
        if (!result.message.equals(prefix + expected)) throw new AssertionError(result.message);
    }

    private static void expectRefusal(int port) throws IOException
    {
        try (BetaSmoke ignored = new BetaSmoke(port, "LandOwner"))
        {
            throw new AssertionError("Login admitted while protection was unavailable");
        }
        catch (IOException expected)
        {
            if (!"Claim protection unavailable".equals(expected.getMessage())) throw expected;
        }
    }

    private BetaSmoke(int port, String name) throws IOException
    {
        socket = new Socket("127.0.0.1", port);
        socket.setSoTimeout(15000);
        input = new DataInputStream(socket.getInputStream());
        output = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
        try
        {
            send(new Packet2Handshake(name));
            waitFor(p -> p instanceof Packet2Handshake, "handshake");
            if (REJECT_PROTOCOL == 17)
            {
                // Protocol 17 needs 16 zero bytes after the name. Protocol 14 already writes nine.
                Packet.a(new Packet1Login(name, 17, 0, (byte) 0), output);
                output.write(new byte[7]);
                output.flush();
            }
            else send(new Packet1Login(name, 14, 0, (byte) 0));
            waitFor(p -> p instanceof Packet13PlayerLookMove, "login");
        }
        catch (IOException | AssertionError failed)
        {
            socket.close();
            throw failed;
        }
    }

    private void send(Packet packet) throws IOException
    {
        Packet.a(packet, output);
        output.flush();
    }

    private void command(String command, String expected) throws IOException
    {
        send(new Packet3Chat(command));
        waitFor(p -> p instanceof Packet3Chat && ((Packet3Chat) p).message.contains(expected), command + " -> " + expected);
    }

    private void build(String at, boolean allowed) throws IOException
    {
        command("/gpfixture build " + at, "allowed=" + allowed);
    }

    private void hold(int id) throws IOException
    {
        command("/gpfixture hold " + id, "ready=hold");
    }

    private void click(int x, int y, int z) throws IOException
    {
        click(x, y, z, 1);
    }

    private void click(int x, int y, int z, int face) throws IOException
    {
        Packet15Place click = new Packet15Place();
        click.a = x;
        click.b = y;
        click.c = z;
        click.face = face;
        send(click);
    }

    private void ignite(boolean allowed) throws IOException
    {
        hold(259);
        click(105, 100, 101, 4); // wilderness face, fire lands on claimed side
        command("/gpfixture fire", allowed ? "fire=51" : "fire=0");
    }

    private void placeChest(int x, String expected) throws IOException
    {
        hold(54);
        click(x, 99, 98);
        checkResult("edgechest", "edgechest=", expected);
    }

    private void chest(int x, int z, int expectedSlots) throws IOException
    {
        openWindow(x, z, expectedSlots);
        if (expectedSlots > 0) send(new Packet101CloseWindow(windowId));
    }

    private void blockWindow(BetaSmoke owner, int type, int size) throws IOException
    {
        owner.command("/containertrust GuestTest", "Updated claim #");
        command("/gpfixture seedblock " + type, "ready=seedblock");
        openWindow(102, 100, size);
        owner.command("/untrust GuestTest", "Updated claim #");
        verifyClosed(0, 3, "window block", "3 player=0 cursor=0");
    }

    private void storageCart(BetaSmoke owner) throws IOException
    {
        send(new Packet3Chat("/gpfixture cart"));
        Packet3Chat id = (Packet3Chat) waitFor(p -> p instanceof Packet3Chat
                && ((Packet3Chat) p).message.startsWith("cart="), "storage cart spawned");
        int cart = Integer.parseInt(id.message.substring(5));
        openCart(cart, true);
        slot(0, 3, true);
        owner.checkResult("cartstate", "diamonds=", "12 player=0 cursor=3 x=104");
        owner.command("/gpfixture roll west", "cart crossed 104 to 103");
        owner.checkResult("cartstate", "diamonds=", "12 player=3 cursor=0 x=103");
        verifyClosed(1, 5, "cartstate", "12 player=3 cursor=0 x=103");
        openCart(cart, false);
        owner.openCart(cart, true);
        owner.send(new Packet101CloseWindow(owner.windowId));

        // Reverse on the same rails and repeat the crossing with container trust.
        owner.command("/gpfixture roll east", "cart crossed 103 to 104");
        owner.command("/containertrust GuestTest", "Updated claim #");
        openCart(cart, true);
        owner.command("/gpfixture roll west", "cart crossed 104 to 103");
        slot(1, 5, true);
        slot(28, 0, true);
        owner.checkResult("cartstate", "diamonds=", "7 player=8 cursor=0 x=103");
        owner.command("/untrust GuestTest", "Updated claim #");
        verifyClosed(2, 7, "cartstate", "7 player=8 cursor=0 x=103");
        command("/gpfixture clearcart", "ready=clearcart");
    }

    private void openCart(int cart, boolean allowed) throws IOException
    {
        int before = windows;
        Packet7UseEntity use = new Packet7UseEntity();
        use.a = entityId;
        use.target = cart;
        use.c = 0;
        send(use);
        if (allowed) waitFor(packet -> packet instanceof Packet100OpenWindow, "cart inventory opened");
        else command("/gpfixture sync", "ready=sync");
        if (windows != before + (allowed ? 1 : 0) || allowed && slots != 27)
            throw new AssertionError("Unexpected cart access, allowed=" + allowed);
    }

    private void overflow(BetaSmoke owner, int lastStack, int collected) throws IOException
    {
        owner.command("/containertrust GuestTest", "Updated claim #");
        command("/gpfixture seedwindow", "ready=seedwindow");
        openWindow(104, 98, 54);
        owner.command("/gpfixture fillwindow " + lastStack, "ready=fillwindow");
        slot(0, 3, true);
        int initial = 35 * 64 + lastStack;
        int excess = 3 - (64 - lastStack);
        owner.checkResult("overflow", "diamonds=", "0,5 player=" + initial + " cursor=3 dropped=0 owner=" + collected);
        dropped = null;
        owner.command("/untrust GuestTest", "Updated claim #");
        verifyClosed(27, 5, "overflow", "0,5 player=2304 cursor=0 dropped=" + excess + " owner=" + collected);
        if (dropped == null) waitFor(packet -> dropped != null, "overflow item spawn");
        if (dropped.i != excess) throw new AssertionError("Unexpected overflow amount " + dropped.i);
        owner.command("/gpfixture collect", "ready=collect");
        waitFor(packet -> packet instanceof Packet22Collect && ((Packet22Collect) packet).a == dropped.a
                && ((Packet22Collect) packet).b == owner.entityId, "owner picked up " + excess + " dropped diamonds");
        checkResult("overflow", "diamonds=", "0,5 player=2304 cursor=0 dropped=0 owner=" + (collected + excess));
        owner.command("/gpfixture return", "ready=return");
    }

    private void verifyClosed(int index, int count, String probe, String expected) throws IOException
    {
        slot(index, count, false);
        slot(slots + 1, 0, false);
        if (closedId != windowId) waitFor(packet -> closedId == windowId, "server close before chat");
        checkResult(probe, "diamonds=", expected);
    }

    private void slot(int index, int count, boolean accepted) throws IOException
    {
        Packet102WindowClick click = new Packet102WindowClick();
        click.a = windowId;
        click.b = index;
        click.d = ++transaction;
        if (count > 0) click.e = new net.minecraft.server.ItemStack(264, count, 0);
        send(click);
        // Beta ignores clicks for a closed window without sending a transaction.
        // The next ordered fixture response verifies the physical slot contents.
        if (!accepted) return;
        if (closedId == windowId) throw new AssertionError("Window already closed before slot " + index);
        Packet ack = waitFor(packet -> closedId == windowId || packet instanceof Packet106Transaction
                && ((Packet106Transaction) packet).a == windowId && ((Packet106Transaction) packet).b == transaction,
                "slot transaction " + index);
        if (closedId == windowId) throw new AssertionError("Unexpected close at slot " + index);
        if (!((Packet106Transaction) ack).c) throw new AssertionError("Rejected transaction at slot " + index);
    }

    private void openWindow(int x, int z, int expectedSlots) throws IOException
    {
        hold(0);
        int before = windows;
        slots = 0;
        click(x, 100, z);
        // UberBukkit closes any open window on chat, including a fixture command.
        if (expectedSlots == 0) hold(0);
        else waitFor(packet -> packet instanceof Packet100OpenWindow, "server open");
        if (windows != before + (expectedSlots > 0 ? 1 : 0) || slots != expectedSlots)
            throw new AssertionError("window at " + x + "," + z + " expected " + expectedSlots + " slots, got " + slots);
        System.out.println("PASS window at " + x + "," + z + " opened slots=" + slots);
    }

    private void torch(boolean allowed) throws IOException
    {
        hold(50);
        click(100, 99, 102);
        command("/gpfixture block", allowed ? "block=50" : "block=0");
    }

    private void dig(boolean allowed) throws IOException
    {
        hold(0);
        Packet14BlockDig dig = new Packet14BlockDig();
        dig.a = 100;
        dig.b = 100;
        dig.c = 102;
        dig.face = 1;
        send(dig);
        command("/gpfixture block", allowed ? "block=0" : "block=50");
    }

    private Packet waitFor(Predicate<Packet> match, String description) throws IOException
    {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(35);
        String last = "";
        while (System.nanoTime() < deadline)
        {
            Packet packet = Packet.a(input, false);
            if (packet == null) throw new IOException("Disconnected during " + description);
            if (packet instanceof Packet255KickDisconnect) throw new IOException(((Packet255KickDisconnect) packet).a);
            if (packet instanceof Packet0KeepAlive) send(new Packet0KeepAlive());
            if (packet instanceof Packet1Login) entityId = ((Packet1Login) packet).a;
            if (packet instanceof Packet21PickupSpawn && ((Packet21PickupSpawn) packet).h == 264)
                dropped = (Packet21PickupSpawn) packet;
            if (packet instanceof Packet3Chat)
            {
                last = ((Packet3Chat) packet).message;
                if (last.contains("internal error")) throw new AssertionError(description + ": " + last);
            }
            if (packet instanceof Packet13PlayerLookMove)
            {
                Packet13PlayerLookMove pos = (Packet13PlayerLookMove) packet;
                send(new Packet13PlayerLookMove(pos.x, pos.stance, pos.y, pos.z, pos.yaw, pos.pitch, true));
            }
            if (packet instanceof Packet100OpenWindow)
            {
                windows++;
                slots = ((Packet100OpenWindow) packet).d;
                windowId = ((Packet100OpenWindow) packet).a;
                closedId = -1;
                transaction = 0;
            }
            if (packet instanceof Packet101CloseWindow) closedId = ((Packet101CloseWindow) packet).a;
            if (match.test(packet))
            {
                System.out.println("PASS " + description);
                return packet;
            }
        }
        throw new AssertionError("Timeout: " + description + " (last chat: " + last + ")");
    }

    private void disconnected() throws IOException
    {
        socket.setSoTimeout(5000);
        Packet packet;
        do
        {
            packet = Packet.a(input, false);
            if (packet == null) throw new IOException("Missing server disconnect");
        }
        while (!(packet instanceof Packet255KickDisconnect));
        String reason = ((Packet255KickDisconnect) packet).a;
        if (!"Fixture complete".equals(reason)) throw new IOException("Unexpected disconnect: " + reason);
        byte[] buffer = new byte[8192];
        while (input.read(buffer) != -1) { /* drain queued chunks until the server closes */ }
    }

    @Override
    public void close() throws IOException
    {
        socket.close();
    }
}
