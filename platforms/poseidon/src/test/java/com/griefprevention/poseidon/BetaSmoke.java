package com.griefprevention.poseidon;

import com.sun.net.httpserver.HttpServer;
import net.minecraft.server.Packet;
import net.minecraft.server.Packet0KeepAlive;
import net.minecraft.server.Packet1Login;
import net.minecraft.server.Packet2Handshake;
import net.minecraft.server.Packet3Chat;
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
                + "\nonline-mode=false\nallow-nether=false\nspawn-animals=false\nspawn-monsters=false"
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
            exercise(run, server, java, port);
        }
        finally
        {
            profiles.stop(0);
        }
    }

    private static void exercise(Path run, Path server, String java, int port) throws Exception
    {
        for (int pass = 0; pass < 2; pass++)
        {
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
                if (!read(log).contains("[GP3D] Beta protection active")) throw new AssertionError("Enable failed: " + log);
                try (BetaSmoke owner = new BetaSmoke(port, "LandOwner"); BetaSmoke guest = new BetaSmoke(port, "GuestTest"))
                {
                    owner.command("/gpfixture prepare", "ready=prepare");
                    guest.command("/gpfixture prepare", "ready=prepare");
                    if (pass == 0) first(owner, guest);
                    else restart(owner, guest);
                }
            }
            finally
            {
                if (process.isAlive())
                {
                    process.getOutputStream().write("stop\n".getBytes(StandardCharsets.UTF_8));
                    process.getOutputStream().flush();
                    if (!process.waitFor(30, TimeUnit.SECONDS))
                    {
                        process.destroyForcibly();
                        throw new AssertionError("Server did not stop");
                    }
                }
            }
            String output = read(log);
            if (process.exitValue() != 0 || output.contains("Could not pass event") || output.contains("NoSuchMethodError")
                    || output.contains("NoSuchFieldError") || output.contains("NoClassDefFoundError"))
                throw new AssertionError("Server failed: " + log);
        }
        System.out.println("PASS Beta claims, trust, markers, interactions, event cancellation and persistence");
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
        guest.command("/gpfixture physics", "ready=physics");
        guest.ignite(false);
        owner.ignite(true);
        guest.chest(false);
        guest.torch(false);
        owner.torch(true);
        guest.dig(false);
        owner.dig(true);
        owner.command("/gp3d trust GuestTest container", "Updated claim #");
        guest.chest(true);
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
        owner.command("/gp3d delete", "Updated claim #");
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
    }

    private BetaSmoke(int port, String name) throws IOException
    {
        socket = new Socket("127.0.0.1", port);
        socket.setSoTimeout(15000);
        input = new DataInputStream(socket.getInputStream());
        output = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
        send(new Packet2Handshake(name));
        waitFor(p -> p instanceof Packet2Handshake, "handshake");
        send(new Packet1Login(name, 14, 0, (byte) 0));
        waitFor(p -> p instanceof Packet13PlayerLookMove, "login");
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

    private void chest(boolean allowed) throws IOException
    {
        hold(0);
        int before = windows;
        click(102, 100, 100);
        hold(0); // ordered chat reply is a barrier after the open-window packet
        if (windows != before + (allowed ? 1 : 0)) throw new AssertionError("chest access, expected=" + allowed);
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

    private void waitFor(Predicate<Packet> match, String description) throws IOException
    {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(35);
        String last = "";
        while (System.nanoTime() < deadline)
        {
            Packet packet = Packet.a(input, false);
            if (packet == null) throw new IOException("Disconnected during " + description);
            if (packet instanceof Packet255KickDisconnect) throw new IOException(((Packet255KickDisconnect) packet).a);
            if (packet instanceof Packet0KeepAlive) send(new Packet0KeepAlive());
            if (packet instanceof Packet3Chat) last = ((Packet3Chat) packet).message;
            if (packet instanceof Packet13PlayerLookMove)
            {
                Packet13PlayerLookMove pos = (Packet13PlayerLookMove) packet;
                send(new Packet13PlayerLookMove(pos.x, pos.stance, pos.y, pos.z, pos.yaw, pos.pitch, true));
            }
            if (packet instanceof Packet100OpenWindow)
            {
                windows++;
                send(new Packet101CloseWindow(((Packet100OpenWindow) packet).a));
            }
            if (match.test(packet))
            {
                System.out.println("PASS " + description);
                return;
            }
        }
        throw new AssertionError("Timeout: " + description + " (last chat: " + last + ")");
    }

    @Override
    public void close() throws IOException
    {
        try
        {
            send(new Packet255KickDisconnect("Quitting"));
            socket.setSoTimeout(2000);
            while (input.read() != -1) { /* drain queued chunks until the server closes */ }
        }
        finally
        {
            socket.close();
        }
    }
}
