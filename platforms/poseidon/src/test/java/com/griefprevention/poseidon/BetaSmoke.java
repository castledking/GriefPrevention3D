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
import net.minecraft.server.Packet53BlockChange;
import net.minecraft.server.Packet100OpenWindow;
import net.minecraft.server.Packet101CloseWindow;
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
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.jar.JarFile;

/** Real protocol 14 packets. The test client borrows only the pinned server's packet codecs. */
public final class BetaSmoke implements Closeable
{
    private final Socket socket;
    private final DataInputStream input;
    private final DataOutputStream output;
    private int windows;
    private int slots;
    private int entityId;

    public static void main(String[] args) throws Exception
    {
        Path run = Files.createTempDirectory(Paths.get(args[0]), "beta-");
        System.out.println("Test server logs: " + run);
        Path plugins = Files.createDirectories(run.resolve("plugins"));
        Files.copy(Paths.get(args[1]), plugins.resolve("GP3D.jar"));
        Files.copy(Paths.get(args[2]), plugins.resolve("fixture.jar"));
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
                if (pass == 2)
                {
                    if (!read(log).contains("authenticated-uuid requires online-mode"))
                        throw new AssertionError("Expected identity refusal: " + log);
                    try (BetaSmoke ignored = new BetaSmoke(port, "LandOwner"))
                    {
                        throw new AssertionError("Offline login admitted with authenticated-uuid");
                    }
                    catch (IOException expected)
                    {
                        if (!"Claim protection unavailable".equals(expected.getMessage())) throw expected;
                    }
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
                        if (pass == 0) first(owner, guest);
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

    private static void first(BetaSmoke owner, BetaSmoke guest) throws IOException
    {
        owner.command("/gp3d claim 4", "Created claim #");
        owner.build("100 100 100", true);
        guest.build("104 100 100", false);
        guest.build("105 100 100", true);
        owner.command("/gp3d pvp", "Updated claim #");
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
        guest.chest(102, 100, 0);
        guest.torch(false);
        owner.torch(true);
        guest.dig(false);
        owner.dig(true);
        owner.command("/gp3d trust GuestTest container", "Updated claim #");
        guest.chest(102, 100, 27);
        guest.build("100 100 100", false);
        owner.command("/gp3d trust GuestTest build", "Updated claim #");
        guest.torch(true);
        guest.dig(true);
        owner.command("/gp3d resize 3", "Updated claim #");
        owner.hold(280);
        owner.click(102, 100, 100);
        owner.waitFor(packet -> packet instanceof Packet53BlockChange && ((Packet53BlockChange) packet).material == 41
                && ((Packet53BlockChange) packet).a == 97 && ((Packet53BlockChange) packet).c == 97, "stick marker");
        owner.command("/gp3d show", "Claim #");
        owner.waitFor(packet -> packet instanceof Packet53BlockChange && ((Packet53BlockChange) packet).material == 1
                && ((Packet53BlockChange) packet).a == 97 && ((Packet53BlockChange) packet).c == 97, "marker restored");
    }

    private static void restart(BetaSmoke owner, BetaSmoke guest) throws IOException
    {
        guest.build("100 100 100", true);
        owner.command("/gp3d untrust GuestTest", "Updated claim #");
        guest.build("103 100 100", false);
        guest.build("104 100 100", true);
        // After the resize, x=103 belongs to the owner while x=104 is wilderness.
        // An untrusted player cannot join a chest to the claimed half from outside.
        owner.placeChest(103, "54,0 held=empty");
        guest.placeChest(104, "54,0 held=54x1");
        owner.placeChest(104, "54,54 held=empty");
        guest.chest(104, 98, 0);
        owner.chest(104, 98, 54);
        owner.command("/gp3d trust GuestTest container", "Updated claim #");
        guest.chest(104, 98, 54);
        owner.command("/gp3d untrust GuestTest", "Updated claim #");
        guest.chest(104, 98, 0);
        owner.command("/gp3d delete", "Updated claim #");
        guest.chest(104, 98, 54);
        guest.build("100 100 100", true);
        owner.command("/gp3d 3d 3 4", "Created claim #");
        guest.build("100 99 100", true);
        guest.build("100 100 100", false);
        guest.build("100 103 100", false);
        guest.build("100 104 100", true);
        owner.command("/gp3d extend east 1", "Updated claim #");
        guest.build("104 100 100", false);
        owner.command("/gp3d sub 2 2", "Created claim #");
        owner.command("/gp3d trust GuestTest build", "Updated claim #");
        guest.build("100 101 100", true);
        guest.build("100 102 100", false);
        owner.command("/gp3d sub 1 1", "Created claim #");
        guest.build("100 100 100", false);
        guest.build("100 101 100", true);
        owner.command("/gp3d delete", "Updated claim #");
        owner.command("/gp3d delete", "Updated claim #");
        owner.command("/gp3d delete", "Updated claim #");
        owner.command("/gp3d shape 98,98 104,98 104,101 101,101 101,104 98,104", "Created claim #");
        guest.build("99 100 103", false);
        guest.build("103 100 99", false);
        guest.build("103 100 103", true);
        owner.command("/gpfixture nether 100", "ready=nether");
        owner.command("/gp3d claim 2", "Created claim #");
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
            send(new Packet1Login(name, 14, 0, (byte) 0));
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
        hold(0);
        int before = windows;
        slots = 0;
        click(x, 100, z);
        hold(0); // ordered chat reply is a barrier after the open-window packet
        if (windows != before + (expectedSlots > 0 ? 1 : 0) || slots != expectedSlots)
            throw new AssertionError("chest at " + x + "," + z + " expected " + expectedSlots + " slots, got " + slots);
        System.out.println("PASS chest at " + x + "," + z + " opened slots=" + slots);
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
                send(new Packet101CloseWindow(((Packet100OpenWindow) packet).a));
            }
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
