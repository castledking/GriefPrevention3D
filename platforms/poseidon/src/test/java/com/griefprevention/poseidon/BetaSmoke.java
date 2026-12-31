package com.griefprevention.poseidon;

import com.griefprevention.legacy.LegacyClaims;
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
import net.minecraft.server.Packet16BlockItemSwitch;
import net.minecraft.server.Packet19EntityAction;
import net.minecraft.server.Packet21PickupSpawn;
import net.minecraft.server.Packet22Collect;
import net.minecraft.server.Packet53BlockChange;
import net.minecraft.server.Packet100OpenWindow;
import net.minecraft.server.Packet101CloseWindow;
import net.minecraft.server.Packet102WindowClick;
import net.minecraft.server.Packet103SetSlot;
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
    private BetaSmoke peer;
    private long lastWrite;
    private final List<String> received = new ArrayList<>();
    private int windows;
    private int slots;
    private int windowId, closedId;
    private short transaction;
    private int entityId;
    private Packet21PickupSpawn dropped;
    private int stoneRefreshes;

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

    // These fixtures deliberately use small plots to check short marker edges, nesting and exact balances.
    static void allowSmallPlots(Path data) throws IOException
    {
        LegacyClaims.checkIdentityMode(data, false);
        Files.write(data.resolve("config.yml"), ("GriefPrevention:\n  Locale: en\n  Claims:\n"
                + "    InvestigationTool: STICK\n    MinimumWidth: 1\n    MinimumArea: 1\n    ShapedMinimumArea: 1\n"
                + "    Allow3DClaims: true\n    Minimum3DClaimSize: 4\n")
                .getBytes(StandardCharsets.UTF_8));
    }

    private static void exercise(Path run, Path server, String java, int port, boolean uberBukkit) throws Exception
    {
        Path data = run.resolve("plugins/GriefPreventionData");
        Path identity = data.resolve("identity.properties");
        Path previous = run.resolve("plugins/GriefPrevention3D-Beta");
        if (REJECT_PROTOCOL == 0) allowSmallPlots(data);
        for (int pass = 0; pass < 3; pass++)
        {
            if (pass == 1)
            {
                // Change only the disposable server. Real claim and account data must survive.
                Path config = data.resolve("config.yml");
                String updated = read(config).replace("Locale: en", "Locale: smoke")
                        .replace("InvestigationTool: STICK", "InvestigationTool: 352");
                Files.write(config, updated.getBytes(StandardCharsets.UTF_8));
                Files.write(data.resolve("Lang/messages_smoke.yml"), ("Messages:\n"
                        + "  BlockNotClaimed: Wilderness from locale.\n"
                        + "  BlockClaimed: Wrong translation.\n").getBytes(StandardCharsets.UTF_8));
                Files.write(data.resolve("messages.yml"), "Messages:\n  BlockClaimed: '&6Owner {0}'\n"
                        .getBytes(StandardCharsets.UTF_8));
                if (Files.exists(data.resolve("alias.yml"))) throw new AssertionError("Unexpected alias.yml");
                Files.write(data.resolve("alias.yml"), ("subcommands:\n  claim:\n    kit:\n"
                        + "      commands: [kit, tools]\n      standalone: [gettools]\n")
                        .getBytes(StandardCharsets.UTF_8));
                // Recreate the old split layout so the restart exercises the real upgrade path.
                Files.createDirectories(previous);
                Files.move(identity, previous.resolve("identity.properties"));
                Files.move(data, previous.resolve("data"));
            }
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
                            : "Expected known cursor and inventory close methods";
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
                    if (!"name".equals(read(data.resolve("identity.mode")).trim()))
                        throw new AssertionError("Mode changed on rejected startup");
                    System.out.println("PASS incompatible identity mode rejects login and preserves marker");
                }
                else
                {
                    if (!read(log).contains("[GP3D] Beta protection active")) throw new AssertionError("Enable failed: " + log);
                    if (!Files.isRegularFile(identity) || !"name".equals(read(data.resolve("identity.mode")).trim())
                            || Files.exists(previous.resolve("identity.properties")) || Files.exists(previous.resolve("data")))
                        throw new AssertionError("Unexpected Beta data location or identity mode: " + log);
                    try (BetaSmoke owner = new BetaSmoke(port, "LandOwner"); BetaSmoke guest = new BetaSmoke(port, "GuestTest"))
                    {
                        owner.peer = guest;
                        guest.peer = owner;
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
        guest.command("/claimkit LandOwner", "§cYou don't have permission");
        guest.command("/claim list LandOwner", "§cYou don't have permission to do that.");
        guest.send(new Packet3Chat("/deleteclaim"));
        guest.send(new Packet3Chat("/ic"));
        guest.send(new Packet3Chat("/acb LandOwner 200"));
        guest.build("100 100 100", false);
        owner.command("/claim blocks", "§eYou may claim up to 19");
        owner.role(process, "staff");
        guest.command("/claimkit LandOwner", "Gave a claim kit to LandOwner.");
        guest.command("/claim kit LandOwner", "Gave a claim kit to LandOwner.");
        guest.command("/aclaim help", "/aclaim create");
        guest.command("/claimslist LandOwner", ": x96, z96(-81 blocks)");
        guest.command("/gpfixture denystaff", "ready=denystaff");
        guest.command("/aclaim delete", "§cYou don't have permission to do that.");
        guest.command("/aclaim blocks bonus LandOwner 200", "§cYou don't have permission to do that.");
        guest.command("/gpfixture allowstaff", "ready=allowstaff");
        guest.command("/acb LandOwner 7", "§aAdjusted LandOwner's bonus claim blocks by 7.");
        guest.command("/aclaim blocks accrued LandOwner 120", "§aUpdated accrued claim blocks.");
        owner.command("/claim blocks", "§eYou may claim up to 46");

        guest.build("100 100 100", false);
        guest.command("/ic", "§aNow ignoring claims.");
        guest.build("100 100 100", true);
        guest.command("/claim resize 1", "§cYou don't have permission to do that.");
        guest.command("/trust GuestTest", "§cYou don't have permission to do that.");
        guest.command("/aclaim ignore", "§aNow respecting claims.");
        guest.chest(102, 100, 0);
        guest.command("/ignoreclaims", "§aNow ignoring claims.");
        guest.command("/gpfixture seedblock 54", "ready=seedblock");
        owner.command("/gpfixture blockmenus true", "ready=blockmenus");
        guest.chest(102, 100, 0);
        owner.command("/gpfixture blockmenus false", "ready=blockmenus");
        guest.openWindow(102, 100, 27);
        owner.checkResult("staffclick " + guest.windowId + " allow", "staffclick=", "0 player=3 cursor=0 closed=false");
        guest.send(new Packet101CloseWindow(guest.windowId));
        guest.revokeAndClick(owner, "ignoreclaims", 54, 27);
        guest.chest(102, 100, 0);
        guest.command("/ic", "§aNow ignoring claims.");
        guest.revokeAndClick(owner, "ignoreclaims", 61, 3);
        guest.command("/ic", "§aNow ignoring claims.");
        guest.revokeAndClick(owner, "ignoreclaims", 23, 9);
        // Existing inventory remains usable through ordinary trust, even with staff access denied.
        guest.command("/ic", "§aNow ignoring claims.");
        guest.command("/gpfixture seedblock 54", "ready=seedblock");
        guest.openWindow(102, 100, 27);
        owner.command("/containertrust GuestTest", "§aGranted GuestTest permission");
        owner.checkResult("staffclick " + guest.windowId + " ignoreclaims", "staffclick=", "0 player=3 cursor=0 closed=false");
        guest.send(new Packet101CloseWindow(guest.windowId));
        guest.command("/gpfixture allowstaff", "ready=allowstaff");
        // Conversely, the same open window may become dependent on staff access.
        guest.command("/ic", "§aNow ignoring claims.");
        guest.command("/gpfixture seedblock 54", "ready=seedblock");
        guest.openWindow(102, 100, 27);
        owner.command("/untrust GuestTest", "§aRevoked GuestTest");
        guest.revokeAndClick(owner, "ignoreclaims");
        guest.command("/ignoreclaims", "§aNow ignoring claims.");
        guest.command("/gpfixture seedblock 54", "ready=seedblock");
        guest.openWindow(102, 100, 27);
        owner.role(process, "ordinary");
        guest.waitFor(packet -> guest.closedId == guest.windowId, "revoked staff window closed");
        guest.verifyClosed(0, 3, "window block", "3 player=0 cursor=0");
        guest.build("100 100 100", false);
        owner.role(process, "staff");
        guest.chest(102, 100, 0);
        guest.command("/makeadmin", "§aClaim converted to an administrative claim.");
        guest.command("/aclaim list", "§eClaims:");
        owner.build("100 100 100", false);
        guest.build("100 100 100", true);
        guest.command("/aclaim makebasic", "§aAdministrative claim converted");
        guest.command("/transferclaim LandOwner", "Repeat /transferclaim");
        guest.command("/aclaim transfer LandOwner confirm", "§aClaim transferred.");
        guest.build("100 100 100", false);
        owner.build("100 100 100", true);
        guest.command("/deleteclaim", "§aClaim deleted.");
        guest.command("/ac", "§aAdministrative claims mode active.");
        guest.command("/create 4", "§aClaim created!");
        guest.command("/bc", "§aReturned to basic claim creation mode.");
        guest.command("/adminclaimslist", ": x96, z96");
        guest.revokeAndClick(owner, "adminclaims", 54, 27);
        guest.openWindow(102, 100, 27);
        owner.role(process, "ordinary");
        guest.waitFor(packet -> guest.closedId == guest.windowId, "revoked administrative window closed");
        guest.verifyClosed(0, 3, "window block", "3 player=0 cursor=0");
        guest.build("100 100 100", false);
        owner.role(process, "staff");
        guest.command("/gpfixture emptyblock", "ready=emptyblock");
        guest.command("/aclaim delete", "§aClaim deleted.");
        owner.role(process, "ordinary");
        owner.command("/claim create 4", "§aClaim created!");
    }

    private void revokeAndClick(BetaSmoke owner, String node, int type, int size) throws IOException
    {
        command("/gpfixture seedblock " + type, "ready=seedblock");
        openWindow(102, 100, size);
        revokeAndClick(owner, node);
    }

    private void revokeAndClick(BetaSmoke owner, String node) throws IOException
    {
        owner.checkResult("staffclick " + windowId + " " + node, "staffclick=", "3 player=0 cursor=0 closed=true");
        verifyClosed(0, 3, "window block", "3 player=0 cursor=0");
        command("/gpfixture allowstaff", "ready=allowstaff");
    }

    private static void first(Process process, BetaSmoke owner, BetaSmoke guest) throws IOException
    {
        owner.command("/gpfixture commands", "ready=commands");
        guest.command("/gpfixture denykit", "ready=denykit");
        guest.command("/claim kit", "§cYou don't have permission");
        guest.command("/gpfixture fillkit", "ready=fillkit");
        guest.command("/claimkit extra extra", "Usage: /claim kit");
        guest.command("/claim kit", "§cMake room in your inventory");
        guest.command("/gpfixture freekit", "ready=freekit");
        guest.command("/claimkit", "§aYou received your claim kit.");
        guest.command("/claim kit", "§cYou can claim another kit in ");
        guest.command("/gpfixture kit", "ready=kit");
        guest.claimTools(process, owner);
        owner.command("/claim help", "/claim create");
        owner.command("/claim blocks", "§eYou may claim up to");
        owner.command("/claim create 4", "§aClaim created!");
        // Poseidon V2 moves the leading space before the color code.
        owner.command("/claimslist", "19 blocks left to spend");
        if (owner.received.stream().noneMatch(line -> line.replace(" ", "").contains("§e=19blockslefttospend")))
            throw new AssertionError("Missing yellow claim balance");
        staff(process, owner, guest);
        guest.checkResult("weather", "weather=", "lightning, pigs, rain, tundra, desert, meltwater");
        owner.terrainPreview(guest);
        owner.investigation(guest);
        owner.build("100 100 100", true);
        guest.build("104 100 100", false);
        guest.build("105 100 100", true);
        owner.command("/claimpvp", "§aPvP disabled");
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
        owner.command("/accesstrust GuestTest", "§aGranted GuestTest permission to use buttons and levers");
        guest.chest(102, 100, 0);
        owner.command("/gpfixture denyct", "ready=denyct");
        // Bukkit builds use different messages for a denied shortcut. Check the actual chest.
        owner.send(new Packet3Chat("/ct GuestTest"));
        owner.command("/gpfixture sync", "ready=sync");
        guest.chest(102, 100, 0);
        owner.command("/claim trust GuestTest container", "§cYou don't have permission to do that.");
        guest.chest(102, 100, 0);
        owner.command("/gpfixture allowct", "ready=allowct");
        owner.command("/containertrust GuestTest", "§aGranted GuestTest permission to access containers");
        owner.command("/trustlist", "§bExplicit permissions here:");
        for (String row : new String[]{"§6>", "§e>", "§a>GuestTest", "§9>", "§6Manage §eBuild §aContainers §9Access"})
            owner.chat(row);
        guest.chest(102, 100, 27);
        guest.build("100 100 100", false);
        owner.command("/trust GuestTest", "§aGranted GuestTest permission to build");
        guest.torch(true);
        guest.dig(true);
        owner.command("/claim resize 3", "§aClaim resized.");
        owner.hold(280);
        owner.click(102, 100, 100);
        owner.waitFor(packet -> packet instanceof Packet53BlockChange && ((Packet53BlockChange) packet).material == 89
                && ((Packet53BlockChange) packet).a == 97 && ((Packet53BlockChange) packet).b == 99
                && ((Packet53BlockChange) packet).c == 97, "resized glowstone corner");
        owner.command("/claim show", "§bThat block has been claimed by LandOwner.");
        owner.waitFor(packet -> packet instanceof Packet53BlockChange && ((Packet53BlockChange) packet).material == 1
                && ((Packet53BlockChange) packet).a == 97 && ((Packet53BlockChange) packet).b == 99
                && ((Packet53BlockChange) packet).c == 97, "marker restored");
    }

    private void selectSlot(int slot) throws IOException
    {
        Packet16BlockItemSwitch select = new Packet16BlockItemSwitch();
        select.itemInHandIndex = slot;
        send(select);
    }

    private void ground(int x, int z, int item, String expected) throws IOException
    {
        toolClick(x, 99, z, item, expected);
    }

    private void toolClick(int x, int y, int z, int item, String expected) throws IOException
    {
        Packet15Place click = new Packet15Place();
        click.a = x;
        click.b = y;
        click.c = z;
        click.face = 1;
        click.itemstack = new net.minecraft.server.ItemStack(item, 1, 0);
        send(click);
        chat(expected);
    }

    private void chat(String expected) throws IOException
    {
        waitFor(p -> p instanceof Packet3Chat && ((Packet3Chat) p).message.contains(expected), expected);
    }

    private void claimTools(Process process, BetaSmoke observer) throws IOException
    {
        command("/gpfixture toolpad", "ready=toolpad");
        selectSlot(1);
        command("/gpfixture held 1 280", "ready=held");
        ground(81, 100, 280, "§bNo one has claimed this block.");

        selectSlot(0);
        chat("§bShovel returned to basic claims mode.");
        chat("§eYou may claim up to 100 more blocks.");
        command("/gpfixture held 0 284", "ready=held");
        ground(78, 100, 284, "Claim corner set!");
        selectSlot(1);
        command("/gpfixture held 1 280", "ready=held");
        // No intervening chat or delay. The old corner must be gone and the new one accepted immediately.
        selectSlot(0);
        ground(79, 98, 284, "Claim corner set!");
        ground(83, 102, 284, "Claim created!");
        command("/claimslist", ": x79, z98(-25 blocks)");
        selectSlot(1);
        ground(84, 100, 280, "§bNo one has claimed this block.");
        ground(81, 100, 280, "§bThat block has been claimed by GuestTest.");

        selectSlot(0);
        chat("§bShovel returned to basic claims mode.");
        chat("§eYou may claim up to 75 more blocks.");
        ground(83, 102, 284, "Resizing claim.");
        ground(84, 102, 284, "Claim resized.");
        command("/claimslist", ": x79, z98(-30 blocks)");
        selectSlot(1);
        ground(84, 100, 280, "§bThat block has been claimed by GuestTest.");
        selectSlot(0);
        drawingModes(observer);
        command("/abandonclaim", "§aClaim abandoned.");

        command("/gpfixture mainheight", "ready=mainheight");
        command("/3dc", "3D basic claims mode active.");
        ground(79, 98, 284, "3D claim corner set.");
        command("/gpfixture denymain", "ready=denymain");
        toolClick(83, 103, 102, 284, "You don't have permission");
        command("/claim mode basic3d", "You don't have permission");
        command("/claim create 5 5 5", "You don't have permission");
        command("/gpfixture allowvolume", "ready=allowvolume");
        command("/claim mode basic3d", "3D basic claims mode active.");
        ground(79, 98, 284, "3D claim corner set.");
        toolClick(83, 103, 102, 284, "Claim created!");
        command("/claimslist", ": x79, z98(-25 blocks)");
        observer.build("81 98 100", true);
        observer.build("81 99 100", false);
        observer.build("81 103 100", false);
        observer.build("81 104 100", true);
        command("/abandonclaim", "§aClaim abandoned.");
        System.out.println("PASS player 3D shovel, permission revocation, footprint and inclusive heights");

        command("/shapedclaim", "Shaped claim mode.");
        drawL("Shaped claim created!");
        observer.build("80 101 101", false);
        observer.build("82 101 101", true);
        command("/abandonclaim", "§aClaim abandoned.");
        observer.role(process, "staff");
        command("/3dac", "3D Administrative claims mode");
        ground(79, 98, 284, "Claim corner set!");
        toolClick(83, 102, 102, 284, "Claim created!");
        observer.build("80 102 101", false);
        observer.build("80 103 101", true);
        command("/deleteclaim", "§aClaim deleted.");
        observer.role(process, "ordinary");
        command("/bc", "Returned to basic claim creation mode.");
        selectSlot(1);
        ground(81, 100, 280, "§bNo one has claimed this block.");
        command("/gpfixture cleartools", "ready=cleartools");
        selectSlot(0);
        command("/gpfixture prepare", "ready=prepare");
    }

    private void drawL(String closed) throws IOException
    {
        for (int[] point : new int[][]{{79,98},{83,98},{83,100},{81,100},{81,102},{79,102}})
            ground(point[0], point[1], 284, "Corner set.");
        ground(79, 98, 284, closed);
    }

    private void inventoryClick(int slot, int item, int count) throws IOException
    {
        Packet102WindowClick click = new Packet102WindowClick();
        click.a = 0;
        click.b = slot;
        click.d = ++transaction;
        if (item != 0) click.e = new net.minecraft.server.ItemStack(item, count, 0);
        send(click);
        Packet106Transaction ack = (Packet106Transaction) waitFor(p -> p instanceof Packet106Transaction
                && ((Packet106Transaction) p).a == 0 && ((Packet106Transaction) p).b == transaction,
                "player inventory click " + slot);
        if (!ack.c) throw new AssertionError("Inventory click rejected for slot " + slot);
    }

    private void scrollInventory(BetaSmoke observer) throws IOException
    {
        // Q removes one held item before Bukkit fires the drop event. It must stay in the inventory.
        command("/sr", "Scroll resize:");
        Packet14BlockDig drop = new Packet14BlockDig();
        drop.e = 4;
        send(drop);
        chat("Scroll resize cancelled.");
        command("/gpfixture held 0 284", "ready=held");
        checkResult("scrollitems", "tools=", "1 stone=1 lapis=7 dropped=0 lostTools=0");

        // Move the shovel through the window 0 cursor while a preview is active.
        command("/sr", "Scroll resize:");
        selectSlot(8);
        chat("Y 99-103");
        int first = received.size();
        inventoryClick(36, 284, 1);
        inventoryClick(38, 0, 0);
        if (received.subList(first, received.size()).stream().noneMatch(line -> line.contains("Scroll resize cancelled.")))
            chat("Scroll resize cancelled.");
        checkResult("scrollitems", "tools=", "1 stone=1 lapis=7 dropped=0 lostTools=0");
        if (received.subList(first, received.size()).stream().anyMatch(line -> line.contains("Select hotbar slot")))
            throw new AssertionError("Told player to return to a slot that no longer holds the tool");
        observer.build("80 103 101", false);
        selectSlot(2);
        command("/gpfixture held 2 284", "ready=held");
        command("/sr", "Scroll resize:");
        selectSlot(6);
        chat("Scroll resize cancelled.");
        chat("§eSelect hotbar slot 3 to use your claim tool again.");
        inventoryClick(38, 284, 1);
        inventoryClick(36, 0, 0);
        selectSlot(0);
        command("/gpfixture held 0 284", "ready=held");
    }

    private void drawingModes(BetaSmoke observer) throws IOException
    {
        command("/gpfixture height", "ready=height");
        command("/sc", "Subdivision mode.");
        ground(79, 98, 284, "Subdivision corner set!");
        ground(83, 102, 284, "Subdivision created!");
        command("/abandonclaim", "§aClaim abandoned.");
        command("/3dsc", "3D Subdivision mode.");
        ground(79, 98, 284, "Subdivision corner set!");
        toolClick(83, 102, 102, 284, "Subdivision created!");
        command("/abandonclaim", "§aClaim abandoned.");
        command("/ssc", "Shaped subdivision mode.");
        drawL("Shaped subdivision created.");
        command("/abandonclaim", "§aClaim abandoned.");

        command("/shapedsubdivide3d", "3D shaped subdivision mode.");
        command("/3dshapedsubdivideclaim", "3D shaped subdivision mode.");
        command("/3dssc", "3D shaped subdivision mode.");
        ground(82, 101, 284, "Corner set.");
        selectSlot(1);
        selectSlot(0);
        drawL("Outline closed at Y=99");
        command("/gpfixture denyvolume", "ready=denyvolume");
        toolClick(83, 102, 102, 284, "You don't have permission");
        command("/claim mode 3dshaped", "You don't have permission");
        command("/gpfixture allowvolume", "ready=allowvolume");
        command("/3dshapedsubdivideclaims", "3D shaped subdivision mode.");
        ground(82, 101, 284, "Corner set.");
        command("/claim mode 3dshaped", "3D shaped subdivision mode.");
        drawL("Outline closed at Y=99");
        // This reference is in the notch. It selects height only.
        toolClick(83, 102, 102, 284, "Shaped subdivision created.");
        command("/trust LandOwner", "Granted LandOwner permission");
        observer.build("80 98 101", false);
        observer.build("80 99 101", true);
        observer.build("80 102 101", true);
        observer.build("80 103 101", false);
        observer.build("82 100 101", false);
        command("/gpfixture ceiling", "ready=ceiling");
        scrollInventory(observer);
        // A whole stack dragged outside the inventory is a real drop, not the Q shortcut.
        command("/sr", "Scroll resize:");
        inventoryClick(39, 22, 7);
        inventoryClick(-999, 0, 0);
        checkResult("scrollitems", "tools=", "1 stone=1 lapis=0 dropped=7 lostTools=0");
        observer.build("80 103 101", false);
        command("/sr", "Scroll resize:");
        selectSlot(8);
        chat("Y 99-103");
        observer.build("80 103 101", false);
        command("/claim sr cancel", "Scroll resize cancelled.");
        chat("§eSelect hotbar slot 1 to use your claim tool again.");
        observer.build("80 103 101", false);
        selectSlot(0);
        // Losing edit permission must discard an active preview, including with the new slot occupied.
        command("/src", "Scroll resize:");
        selectSlot(8);
        chat("Y 99-103");
        command("/gpfixture denyscroll", "ready=denyscroll");
        chat("Scroll resize cancelled.");
        command("/gpfixture unplaced", "ready=unplaced");
        observer.build("80 102 101", true);
        observer.build("80 103 101", false);
        selectSlot(0);
        command("/claim sr", "You don't have permission");
        command("/gpfixture allowscroll", "ready=allowscroll");
        // A fresh step must begin at the saved ceiling, not at the revoked preview.
        command("/claim scrollresize", "Scroll resize:");
        selectSlot(8);
        chat("Y 99-103");
        int before = stoneRefreshes;
        toolClick(82, 99, 99, 1, "Claim resized.");
        chat("§eSelect hotbar slot 1 to use your claim tool again.");
        command("/gpfixture unplaced", "ready=unplaced");
        if (stoneRefreshes == before) throw new AssertionError("No hotbar refresh for predicted placement");
        System.out.println("PASS server refreshed selected stone after confirmation");
        observer.build("80 103 101", true);
        observer.build("80 104 101", false);
        selectSlot(0);
        command("/claim blocks", "§eYou may claim up to 70 more blocks.");
        command("/abandonclaim", "§aClaim abandoned.");
        observer.build("80 99 101", false);

        // Start on the elevated block. The remaining ground clicks must not lower the plane.
        command("/3dssc", "3D shaped subdivision mode.");
        toolClick(83, 102, 102, 284, "Corner set.");
        for (int[] point : new int[][]{{79,102},{79,98},{81,98},{81,100},{83,100}})
            ground(point[0], point[1], 284, "Corner set.");
        toolClick(83, 102, 102, 284, "Outline closed at Y=102");
        ground(83, 98, 284, "Shaped subdivision created.");
        command("/trust LandOwner", "Granted LandOwner permission");
        observer.build("80 98 99", false);
        observer.build("80 99 99", true);
        observer.build("80 102 99", true);
        observer.build("80 103 99", false);
        observer.build("82 100 99", false);
        command("/claim blocks", "§eYou may claim up to 70 more blocks.");
        command("/abandonclaim", "§aClaim abandoned.");
        observer.build("80 99 99", false);
    }

    private void sneak(boolean enabled) throws IOException
    {
        Packet19EntityAction action = new Packet19EntityAction();
        action.a = entityId;
        action.animation = enabled ? 1 : 2;
        send(action);
    }

    private void airClick() throws IOException
    {
        Packet15Place click = new Packet15Place();
        click.a = click.b = click.c = -1;
        click.face = 255;
        click.itemstack = new net.minecraft.server.ItemStack(280, 1, 0);
        send(click);
    }

    private static List<String> square(int center, int radius)
    {
        List<String> result = new ArrayList<>();
        for (int x = -radius; x <= radius; x++)
            for (int z = -radius; z <= radius; z++)
            {
                int inset = 2 * radius - Math.abs(x) - Math.abs(z);
                if (inset <= 1) result.add((center + x) + ",99," + (100 + z) + "=" + (inset == 0 ? "89" : "41") + ":0");
            }
        return result;
    }

    private void checkInspection(String chat, List<String> expected, BetaSmoke observer) throws IOException
    {
        verifyMarkers(chat, expected, observer);
        if (!received.contains(chat)) throw new AssertionError("Expected " + chat + ", received " + received);
        received.clear();
    }

    private void investigation(BetaSmoke guest) throws IOException
    {
        guest.command("/gpfixture distant", "ready=distant");
        guest.command("/claim create 2", "§aClaim created!");
        command("/gpfixture look 100.5", "ready=look");
        hold(280);
        received.clear();
        airClick();
        checkInspection("§bThat block has been claimed by GuestTest.", square(132, 2), guest);
        command("/gpfixture obstruct", "ready=obstruct");
        airClick();
        checkInspection("§bNo one has claimed this block.", Collections.emptyList(), guest);
        command("/gpfixture look 114.5", "ready=look");
        sneak(true);
        List<String> all = square(100, 4);
        all.addAll(square(132, 2));
        airClick();
        checkInspection("§bFound 2 land claims.", all, guest);
        click(114, 99, 100);
        checkInspection("§bFound 2 land claims.", all, guest);
        sneak(false);
        command("/gpfixture sky", "ready=sky");
        command("/gpfixture sync", "ready=sync");
        airClick();
        checkInspection("§cThat's too far away.", Collections.emptyList(), guest);
        hold(0);
        guest.command("/abandonclaim", "§aClaim abandoned.");
        guest.command("/gpfixture prepare", "ready=prepare");
        command("/gpfixture prepare", "ready=prepare");
    }

    private void terrainPreview(BetaSmoke guest) throws IOException
    {
        // The preceding staff kit may have equipped the shovel and previewed this claim.
        // Stow it before changing the terrain so the next twelve markers come only from /claim show.
        hold(0);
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
        guest.command("/claimkit", "§cYou can claim another kit in ");
        guest.command("/claim tools", "§cYou can claim another kit in ");
        guest.command("/gettools", "§cYou can claim another kit in ");
        owner.command("/claim blocks", "§eYou may claim up to 78");
        guest.build("100 100 100", true);
        owner.command("/untrust GuestTest", "§aRevoked GuestTest");
        guest.build("103 100 100", false);
        guest.build("104 100 100", true);
        // After the resize, x=103 belongs to the owner while x=104 is wilderness.
        // An untrusted player cannot join a chest to the claimed half from outside.
        owner.placeChest(103, "54,0 held=empty");
        guest.placeChest(104, "54,0 held=54x1");
        owner.placeChest(104, "54,54 held=empty");
        guest.chest(104, 98, 0);
        owner.chest(104, 98, 54);
        // The clicked half is outside. Access to the other half comes solely
        // from a temporary permission, without ever granting operator status.
        guest.command("/gpfixture grantignore", "ready=grantignore");
        guest.command("/ic", "§aNow ignoring claims.");
        guest.command("/gpfixture seedwindow", "ready=seedwindow");
        guest.openWindow(104, 98, 54);
        guest.slot(0, 3, true);
        owner.checkResult("window", "diamonds=", "0,5 player=0 cursor=3");
        owner.checkResult("staffclick " + guest.windowId + " ignoreclaims 27", "staffclick=", "5 player=3 cursor=0 closed=true");
        guest.verifyClosed(27, 5, "window", "0,5 player=3 cursor=0");
        guest.command("/gpfixture allowstaff", "ready=allowstaff");
        guest.command("/gpfixture clearignore", "ready=clearignore");
        guest.chest(104, 98, 0);
        owner.command("/claim trust GuestTest container", "§aGranted GuestTest permission");
        guest.command("/gpfixture seedwindow", "ready=seedwindow");
        guest.openWindow(104, 98, 54);
        // A change that retains access must leave the same window usable.
        owner.command("/claim trust GuestTest build", "§aGranted GuestTest permission");
        guest.slot(0, 3, true);
        guest.slot(54, 0, true);
        owner.checkResult("window", "diamonds=", "0,5 player=3 cursor=0");
        owner.command("/claim untrust GuestTest", "§aRevoked GuestTest");
        guest.verifyClosed(27, 5, "window", "0,5 player=3 cursor=0");
        guest.chest(104, 98, 0);
        guest.overflow(owner, 64, 0); // Full inventory, entire cursor drops.
        guest.overflow(owner, 63, 3); // One diamond still fits, two drop.
        guest.storageCart(owner);
        owner.command("/abandonclaim", "§aClaim abandoned.");
        guest.build("100 100 100", true);
        // Open in wilderness. Put three diamonds on the cursor, then claim just
        // one half of the inventory and retry a transfer through the old window.
        guest.command("/gpfixture seedwindow", "ready=seedwindow");
        guest.openWindow(104, 98, 54);
        guest.slot(0, 3, true);
        owner.checkResult("window", "diamonds=", "0,5 player=0 cursor=3");
        owner.command("/claim create 7 7 4", "§aClaim created!");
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
        owner.verifyMarkers("3D creation", volume, guest);
        owner.send(new Packet3Chat("/claim show"));
        owner.verifyMarkers("3D", volume, guest);
        guest.blockWindow(owner, 54, 27);
        guest.blockWindow(owner, 61, 3);
        guest.blockWindow(owner, 23, 9);
        guest.build("100 99 100", true);
        guest.build("100 100 100", false);
        guest.build("100 103 100", false);
        guest.build("100 104 100", true);
        owner.command("/claim extend east 1", "§aClaim resized.");
        guest.build("104 100 100", false);
        owner.command("/claim sub 2 2", "§aSubdivision created!");
        owner.command("/restrictsubclaim", "§aThis subclaim");
        owner.command("/claim restrictsubclaim", "§aThis subclaim");
        owner.command("/claim trust GuestTest build", "§aGranted GuestTest permission");
        guest.build("100 101 100", true);
        guest.build("100 102 100", false);
        owner.command("/claim sub 1 1", "§aSubdivision created!");
        guest.build("100 100 100", false);
        guest.build("100 101 100", true);
        owner.command("/claim abandon", "§aClaim abandoned.");
        owner.command("/claim abandon", "§aClaim abandoned.");
        owner.command("/claim abandon", "§aClaim abandoned.");
        // Reverse the double chest. A notch leaves x=103 in wilderness but
        // claims x=104, so the second backing inventory must also be checked.
        guest.command("/gpfixture seedwindow", "ready=seedwindow");
        guest.openWindow(103, 98, 54);
        owner.command("/claim shape 98,97 101,97 101,100 104,100 104,97 106,97 106,102 98,102", "§aClaim created!");
        guest.verifyClosed(0, 3, "window", "3,5 player=0 cursor=0");
        guest.build("103 100 99", true);
        guest.build("104 100 99", false);
        owner.command("/claim abandon", "§aClaim abandoned.");
        owner.command("/claim shape 98,98 104,98 104,101 101,101 101,104 98,104", "§aClaim created!");
        owner.command("/gpfixture prepare", "ready=prepare");
        List<String> outline = flatMarkers(
                new int[][]{{98,98}, {104,98}, {104,101}, {101,101}, {101,104}, {98,104}},
                new int[][]{{99,98}, {103,98}, {104,99}, {104,100}, {103,101}, {102,101},
                        {101,102}, {101,103}, {100,104}, {99,104}, {98,103}, {98,99}});
        owner.send(new Packet3Chat("/claim show"));
        owner.verifyMarkers("L shape", outline, guest);
        owner.hold(352); // The restart selected a bone as the investigation tool.
        owner.received.clear();
        owner.click(102, 100, 100);
        owner.verifyMarkers("L shape custom tool", outline, guest);
        if (owner.received.stream().noneMatch(line -> line.endsWith("§6Owner LandOwner")))
            throw new AssertionError("Missing messages.yml override " + owner.received);
        owner.click(103, 99, 103);
        owner.checkInspection("§bWilderness from locale.", Collections.emptyList(), guest);
        owner.hold(0);
        guest.build("99 100 103", false);
        guest.build("103 100 99", false);
        guest.build("103 100 103", true);
        // The one-block east edge has only corners. On the two-block south
        // edge the two inward steps meet at (99,104), which must appear once.
        owner.command("/claim abandon", "§aClaim abandoned.");
        owner.command("/claim shape 98,98 104,98 104,99 100,99 100,104 98,104", "§aClaim created!");
        owner.send(new Packet3Chat("/claim show"));
        owner.verifyMarkers("short edges", flatMarkers(
                new int[][]{{98,98}, {104,98}, {104,99}, {100,99}, {100,104}, {98,104}},
                new int[][]{{99,98}, {103,98}, {103,99}, {101,99}, {100,100}, {100,103},
                        {99,104}, {98,103}, {98,99}}), guest);
        owner.nether(100);
        owner.command("/claim 2", "§aClaim created!");
        guest.bed(owner, 105, false);
        guest.openWindow(103, 90, 102, 0);
        owner.command("/containertrust GuestTest", "§aGranted GuestTest permission to access containers");
        guest.openWindow(103, 90, 102, 54);
        guest.send(new Packet101CloseWindow(guest.windowId));
        owner.command("/untrust GuestTest", "§aRevoked GuestTest");
        guest.openWindow(103, 90, 102, 0);
        guest.bed(owner, 124, true);
    }

    private void nether(int x) throws IOException
    {
        // waitFor acknowledges the server position. Only then stage the test in the new world.
        send(new Packet3Chat("/gpfixture nether " + x));
        waitFor(p -> p instanceof Packet13PlayerLookMove
                && ((Packet13PlayerLookMove) p).x == (x == 100 ? 100.5 : x - 2.5)
                && ((Packet13PlayerLookMove) p).z == 100.5, "Nether position for X=" + x);
        command("/gpfixture landed " + x, "ready=landed");
    }

    private void bed(BetaSmoke owner, int x, boolean explode) throws IOException
    {
        nether(x);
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
        lastWrite = System.nanoTime();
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
        owner.command("/containertrust GuestTest", "§aGranted GuestTest permission to access containers");
        command("/gpfixture seedblock " + type, "ready=seedblock");
        openWindow(102, 100, size);
        owner.command("/untrust GuestTest", "§aRevoked GuestTest");
        verifyClosed(0, 3, "window block", "3 player=0 cursor=0");
    }

    private int spawnCart() throws IOException
    {
        return spawnCart("");
    }

    private int spawnCart(String route) throws IOException
    {
        send(new Packet3Chat("/gpfixture cart" + (route.isEmpty() ? "" : " " + route)));
        Packet3Chat id = (Packet3Chat) waitFor(p -> p instanceof Packet3Chat
                && ((Packet3Chat) p).message.startsWith("cart="), "storage cart spawned");
        return Integer.parseInt(id.message.substring(5));
    }

    private void teleportedStorage(BetaSmoke owner) throws IOException
    {
        int cart = spawnCart();
        openCart(cart, true);
        owner.checkResult("staffclick " + windowId + " near", "staffclick=", "12 player=3 cursor=0 closed=false");
        for (String destination : new String[]{"nether", "far"})
        {
            owner.checkResult("staffclick " + windowId + " " + destination + " 1", "staffclick=",
                    "12 player=3 cursor=0 closed=true");
            verifyClosed(1, 5, "cartstate", "12 player=3 cursor=0 x=104");
            openCart(cart, true);
        }
        slot(1, 5, true);
        // Poseidon V1 and UberBukkit close in the teleport event constructor,
        // before plugins can return the cursor. Account for the actual dropped stack.
        owner.send(new Packet3Chat("/gpfixture staffclick " + windowId + " viewer 2"));
        Packet3Chat response = (Packet3Chat) owner.waitFor(p -> p instanceof Packet3Chat
                && ((Packet3Chat) p).message.startsWith("staffclick="), "cart viewer changed worlds");
        boolean early = response.message.contains("early=1");
        int kept = early ? 3 : 8;
        if (!response.message.equals("staffclick=7 player=" + kept + " cursor=0 closed=true "
                + (early ? "early=1 drop=5" : "early=0 drop=0"))) throw new AssertionError(response.message);
        System.out.println("PASS viewer teleport " + response.message);
        // The viewer returns to the drop location. Collect the stack first so a normal pickup
        // cannot race the stale-window assertions below.
        if (early)
        {
            owner.checkResult("collect teleport", "collected=", "5 dropped=0");
            owner.command("/gpfixture return", "ready=return");
        }
        command("/gpfixture back", "ready=back");
        verifyClosed(2, 7, "cartstate", "7 player=" + kept + " cursor=0 x=104");
        openCart(cart, true);
        owner.checkResult("staffclick " + windowId + " remove 2", "staffclick=",
                "7 player=" + kept + " cursor=0 closed=true");
        verifyClosed(2, 7, "cartstate", "7 player=" + kept + " cursor=0 x=104");
        command("/gpfixture clearcart", "ready=clearcart");
        if (early) command("/gpfixture return", "ready=return");

        // This chest has ordinary container trust, so no cart or staff click guard.
        owner.command("/containertrust GuestTest", "§aGranted GuestTest permission to access containers");
        for (String action : new String[]{"local", "cancel", "viewer"})
        {
            command("/gpfixture seedblock 54", "ready=seedblock");
            openWindow(102, 100, 27);
            boolean closed = "viewer".equals(action) || early && "cancel".equals(action);
            owner.checkResult("staffclick " + windowId + " " + action, "staffclick=",
                    closed ? "3 player=0 cursor=0 closed=true" : "0 player=3 cursor=0 closed=false");
            if ("viewer".equals(action)) command("/gpfixture back", "ready=back");
            if (closed) verifyClosed(0, 3, "window block", "3 player=0 cursor=0");
            else send(new Packet101CloseWindow(windowId));
        }
        owner.command("/untrust GuestTest", "§aRevoked GuestTest");
        command("/gpfixture emptyblock", "ready=emptyblock");
    }

    private void storageCart(BetaSmoke owner) throws IOException
    {
        teleportedStorage(owner);
        int cart = spawnCart();
        owner.command("/gpfixture blockmenus true", "ready=blockmenus");
        openCart(cart, false);
        owner.command("/gpfixture blockmenus false", "ready=blockmenus");
        openCart(cart, true);
        owner.checkResult("staffclick " + windowId + " warp", "staffclick=", "15 player=0 cursor=0 closed=true");
        verifyClosed(0, 3, "cartstate", "15 player=0 cursor=0 x=103");
        owner.command("/gpfixture roll east", "cart crossed 103 to 104");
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
        owner.command("/containertrust GuestTest", "§aGranted GuestTest permission to access containers");
        openCart(cart, true);
        owner.command("/gpfixture roll west", "cart crossed 104 to 103");
        slot(1, 5, true);
        slot(28, 0, true);
        owner.checkResult("cartstate", "diamonds=", "7 player=8 cursor=0 x=103");
        owner.command("/untrust GuestTest", "§aRevoked GuestTest");
        verifyClosed(2, 7, "cartstate", "7 player=8 cursor=0 x=103");
        command("/gpfixture clearcart", "ready=clearcart");

        railRoutes(owner);
    }

    private void railRoutes(BetaSmoke owner) throws IOException
    {
        for (String route : new String[]{"uphill", "downhill", "north", "south"})
        {
            railRoute(owner, route, false);
            if (!"south".equals(route)) railRoute(owner, route, true);
        }
    }

    private void railRoute(BetaSmoke owner, String route, boolean trusted) throws IOException
    {
        boolean wilderness = "south".equals(route);
        boolean junction = wilderness || "north".equals(route);
        int cart = spawnCart(route);
        if (trusted) owner.command("/containertrust GuestTest", "§aGranted GuestTest permission to access containers");
        openCart(cart, true);
        slot(0, 3, true);
        String crossing = junction ? "104 to " + (wilderness ? 105 : 103) : "103 to 102";
        String landing = junction ? " at=103,100," + (wilderness ? 105 : 103)
                : " at=102," + ("uphill".equals(route) ? 101 : 100) + ",102";
        landing += " drop=0";
        owner.command("/gpfixture launch " + route + " " + trusted, "cart crossed " + crossing);
        if (trusted || wilderness)
        {
            owner.checkResult("cartstate", "diamonds=", "12 player=0 cursor=3" + landing);
            slot(27, 0, true);
            slot(1, 5, true);
            slot(28, 0, true);
            owner.checkResult("cartstate", "diamonds=", "7 player=8 cursor=0" + landing);
            if (trusted)
            {
                owner.command("/untrust GuestTest", "§aRevoked GuestTest");
                verifyClosed(2, 7, "cartstate", "7 player=8 cursor=0" + landing);
            }
            else send(new Packet101CloseWindow(windowId));
        }
        else
        {
            verifyClosed(1, 5, "cartstate", "12 player=3 cursor=0" + landing);
            openCart(cart, false);
        }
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
        owner.command("/containertrust GuestTest", "§aGranted GuestTest permission to access containers");
        command("/gpfixture seedwindow", "ready=seedwindow");
        openWindow(104, 98, 54);
        owner.command("/gpfixture fillwindow " + lastStack, "ready=fillwindow");
        slot(0, 3, true);
        int initial = 35 * 64 + lastStack;
        int excess = 3 - (64 - lastStack);
        owner.checkResult("overflow", "diamonds=", "0,5 player=" + initial + " cursor=3 dropped=0 owner=" + collected);
        dropped = null;
        owner.command("/untrust GuestTest", "§aRevoked GuestTest");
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
        openWindow(x, 100, z, expectedSlots);
    }

    private void openWindow(int x, int y, int z, int expectedSlots) throws IOException
    {
        hold(0);
        int before = windows;
        slots = 0;
        click(x, y, z);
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
            // Both clients share one thread. A long dimension transfer can leave the
            // observer idle past CraftBukkit's read timeout before it reports the bed
            // explosion. Keep that socket active without consuming its queued events.
            if (peer != null && System.nanoTime() - peer.lastWrite >= TimeUnit.SECONDS.toNanos(5))
                peer.send(new Packet0KeepAlive());
            Packet packet = Packet.a(input, false);
            if (packet == null) throw new IOException("Disconnected during " + description + " (last chat: " + last + ")");
            if (packet instanceof Packet255KickDisconnect) throw new IOException(((Packet255KickDisconnect) packet).a);
            if (packet instanceof Packet0KeepAlive) send(new Packet0KeepAlive());
            if (packet instanceof Packet1Login) entityId = ((Packet1Login) packet).a;
            if (packet instanceof Packet103SetSlot)
            {
                Packet103SetSlot update = (Packet103SetSlot) packet;
                if (update.a == 0 && update.b == 44 && update.c != null && update.c.id == 1 && update.c.count == 1)
                    stoneRefreshes++;
            }
            if (packet instanceof Packet21PickupSpawn && ((Packet21PickupSpawn) packet).h == 264)
                dropped = (Packet21PickupSpawn) packet;
            if (packet instanceof Packet3Chat)
            {
                last = ((Packet3Chat) packet).message;
                if (last.replaceAll("§.", "").matches("(?i).*claim *# *[0-9]+.*"))
                    throw new AssertionError("Internal claim ID in chat: " + last);
                received.add(last);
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
