import net.minecraft.server.*;

import java.io.*;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;

/** Two headless players on a real legacy server. The corresponding server JAR supplies packet codecs. */
public final class EarlyClient implements Closeable
{
    private final Socket socket;
    private final String name;
    private final DataInputStream input;
    private final DataOutputStream output;
    private int window = -1;
    private int opened;
    private boolean denied;
    private final List<String> markers = new ArrayList<>();

    private EarlyClient(String name, int port, int protocol) throws IOException
    {
        this.name = name;
        socket = new Socket("127.0.0.1", port);
        socket.setSoTimeout(10000);
        input = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
        output = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
        send(new Packet2Handshake(name));
        await(p -> p instanceof Packet2Handshake, "handshake");
        Packet1Login login = new Packet1Login();
        login.a = protocol;
        login.name = name;
        send(login);
        if (protocol == 23)
        {
            // CraftBukkit's server-side Packet1Login parser treats a low player entity ID as
            // an obsolete protocol and stops halfway through a valid 1.1 server response.
            if (input.readUnsignedByte() != 1) throw new IOException("Expected a 1.1 login response");
            input.readInt();  // player entity ID
            input.readFully(new byte[input.readUnsignedShort() * 2]); // username
            input.readLong(); // seed
            input.readFully(new byte[input.readUnsignedShort() * 2]); // world type
            input.readInt();  // game mode
            input.readInt();  // dimension, difficulty, height, client limit
        }
        await(p -> p instanceof Packet13PlayerLookMove, "spawn");
    }

    private void send(Packet packet) throws IOException
    {
        Packet.a(packet, output);
        output.flush();
    }

    private void await(Predicate<Packet> match, String what) throws IOException
    {
        long stop = System.nanoTime() + 10_000_000_000L;
        while (System.nanoTime() < stop)
        {
            Packet packet = Packet.a(input, false);
            if (packet == null) throw new EOFException(name + " during " + what);
            if (packet instanceof Packet255KickDisconnect && !match.test(packet))
                throw new IOException(((Packet255KickDisconnect) packet).a);
            if (packet instanceof Packet0KeepAlive) send(packet);
            if (packet instanceof Packet3Chat)
            {
                String message = ((Packet3Chat) packet).message;
                if (message.contains("don't have LandOwner's permission to use that.")) denied = true;
                System.out.println(name + " " + message);
            }
            if (packet instanceof Packet13PlayerLookMove)
            {
                Packet13PlayerLookMove pos = (Packet13PlayerLookMove) packet;
                send(new Packet13PlayerLookMove(pos.x, pos.stance, pos.y, pos.z, pos.yaw, pos.pitch, true));
                System.out.println(name + " POSITION " + pos.x + " " + pos.stance + " " + pos.z);
            }
            if (packet instanceof Packet100OpenWindow)
            {
                Packet100OpenWindow open = (Packet100OpenWindow) packet;
                if (open.d != 27) throw new AssertionError("Unexpected chest slots: " + open.d);
                window = open.a;
                opened++;
            }
            if (packet instanceof Packet53BlockChange)
            {
                Packet53BlockChange block = (Packet53BlockChange) packet;
                if (block.material == 41 || block.material == 89)
                    markers.add(block.a + "," + block.b + "," + block.c + "=" + block.material + ":" + block.data);
            }
            if (match.test(packet)) return;
        }
        throw new AssertionError(name + " timed out waiting for " + what);
    }

    private void command(String action, String reply) throws IOException
    {
        send(new Packet3Chat("/" + action));
        await(p -> p instanceof Packet3Chat && ((Packet3Chat) p).message.contains(reply), action + " -> " + reply);
    }

    private void stock(int playerCount, int chestCount) throws IOException
    {
        verify("stock", "player=" + playerCount + " chest=" + chestCount);
    }

    private void verify(String action, String expected) throws IOException
    {
        send(new Packet3Chat("/gpearly " + action));
        String prefix = expected.substring(0, expected.indexOf('=') + 1);
        await(p -> {
            if (!(p instanceof Packet3Chat)) return false;
            String result = ((Packet3Chat) p).message;
            if (!result.startsWith(prefix)) return false;
            if (!result.equals(expected)) throw new AssertionError("Expected " + expected + ", got " + result);
            return true;
        }, expected);
    }

    private void click(int x, int y, int z, int item) throws IOException
    {
        Packet15Place click = new Packet15Place();
        click.a = x;
        click.b = y;
        click.c = z;
        click.face = 1;
        if (item != 0) click.itemstack = new ItemStack(item, 1, 0);
        send(click);
    }

    private void build(boolean reverse, boolean allowed) throws IOException
    {
        // A torch breaks on the initial dig packet in survival. A second torch is
        // placed on the opposite side of the player, both inside the same claim.
        command("gpearly hand 50", "verified hand");
        click(100, 99, reverse ? 98 : 102, 50);
        Packet14BlockDig dig = new Packet14BlockDig();
        dig.a = 100;
        dig.b = 100;
        dig.c = reverse ? 102 : 98;
        dig.face = 1;
        send(dig);
        String blocks = reverse == allowed ? "north=50 south=0" : "north=0 south=50";
        verify("build", blocks + " held=" + (allowed ? 0 : 50));
    }

    private List<String> boundary() throws IOException
    {
        send(new Packet3Chat("/gpearly boundary"));
        await(p -> p instanceof Packet53BlockChange && ((Packet53BlockChange) p).a == 100
                && ((Packet53BlockChange) p).b == 0 && ((Packet53BlockChange) p).c == 100, "block change barrier");
        List<String> result = new ArrayList<>(markers);
        markers.clear();
        Collections.sort(result);
        return result;
    }

    private void inspect(EarlyClient observer) throws IOException
    {
        command("gpearly hand 280", "verified hand");
        observer.boundary(); // Drain any changes from /claim.
        if (!boundary().isEmpty()) throw new AssertionError("Private markers reached the guest before inspection");
        click(100, 99, 102, 280);
        List<String> expected = new ArrayList<>();
        for (int x : new int[]{96, 105})
            for (int z : new int[]{96, 105})
            {
                expected.add(x + ",99," + z + "=89:0");
                expected.add((x == 96 ? 97 : 104) + ",99," + z + "=41:0");
                expected.add(x + ",99," + (z == 96 ? 97 : 104) + "=41:0");
            }
        Collections.sort(expected);
        List<String> actual = boundary();
        if (!expected.equals(actual)) throw new AssertionError("Unexpected stick markers " + actual);
        if (!observer.boundary().isEmpty()) throw new AssertionError("Private markers reached the owner");
        System.out.println("PASS stick, four glowstone corners, eight gold nibs, private unchanged terrain");
    }

    private void claimWithShovel() throws IOException
    {
        command("gpearly corner first", "verified corner");
        click(96, 99, 96, 284);
        await(p -> p instanceof Packet3Chat && ((Packet3Chat) p).message.contains("Claim corner set!"), "first corner");
        command("gpearly corner last", "verified corner");
        click(105, 99, 105, 284);
        await(p -> p instanceof Packet3Chat && ((Packet3Chat) p).message.contains("Claim created!"), "second corner");
        command("claimslist", "(-100 blocks)");
        System.out.println("PASS claim kit shovel persisted and created a new 10x10 claim");
    }

    private void chest(boolean allowed) throws IOException
    {
        int before = opened;
        click(102, 100, 100, 0);
        if (allowed) await(p -> p instanceof Packet100OpenWindow, "chest access");
        else command("claim blocks", "You may claim up to");
        if (opened != before + (allowed ? 1 : 0)) throw new AssertionError("Chest access expected " + allowed);
        if (!allowed && !denied) throw new AssertionError("No chest permission denial");
    }

    private void take(int slot, int count) throws IOException
    {
        // Packet102WindowClick fields changed names in 1.1 R6. The wire format for an
        // unenchanted diamond stack is identical from Beta 1.7.3 through 1.2.5.
        output.writeByte(102);
        output.writeByte(window);
        output.writeShort(slot);
        output.writeByte(0);
        output.writeShort(slot + 1);
        output.writeBoolean(false);
        output.writeShort(264);
        output.writeByte(count);
        output.writeShort(0);
        output.flush();
        if (slot == 0) await(p -> p instanceof Packet106Transaction && ((Packet106Transaction) p).a == window
                && ((Packet106Transaction) p).c, "first stack accepted");
    }

    @Override public void close() throws IOException
    {
        try
        {
            send(new Packet3Chat("/gpearly quit"));
            await(p -> p instanceof Packet255KickDisconnect
                    && "Probe complete".equals(((Packet255KickDisconnect) p).a), "clean disconnect");
        }
        finally
        {
            socket.close();
        }
    }

    private static EarlyClient guest(int port, int protocol) throws Exception
    {
        // These CraftBukkit builds require five seconds between connections from one address.
        Thread.sleep(5200);
        return new EarlyClient("GuestTest", port, protocol);
    }

    public static void main(String[] args) throws Exception
    {
        // mid.py uses the same packet codec with two independent owners and no EarlyFixture.
        if (args.length == 4)
        {
            Class.forName("net.minecraft.server.StatisticList");
            EarlyClient player = new EarlyClient(args[3], Integer.parseInt(args[1]), Integer.parseInt(args[2]));
            try
            {
                System.out.println(player.name + " LOGIN");
                player.await(p -> p instanceof Packet13PlayerLookMove && ((Packet13PlayerLookMove) p).z == 1024.5,
                        "adjacent claim position");
                BufferedReader control = new BufferedReader(new InputStreamReader(System.in));
                if (!"/claim".equals(control.readLine())) throw new AssertionError("Expected /claim");
                player.command("claim", "Claim created!");
                if (!"STOP".equals(control.readLine())) throw new AssertionError("Expected STOP");
                player.send(new Packet255KickDisconnect("Done"));
            }
            finally { player.socket.close(); }
            return;
        }
        int port = Integer.parseInt(args[0]);
        int protocol = Integer.parseInt(args[1]);
        boolean restart = "1".equals(args[2]);
        // Match the server bootstrap order before decoding Beta 1.8+ inventory packets. Initializing
        // Item first can leave its registry incomplete while AchievementList is initialized.
        if (protocol >= 17) Class.forName("net.minecraft.server.StatisticList");
        try (EarlyClient owner = new EarlyClient("LandOwner", port, protocol);
             EarlyClient guest = guest(port, protocol))
        {
            if (!restart) owner.command("gpearly setup", "verified setup");
            owner.command("gpearly home", "verified home");
            guest.command("gpearly home", "verified home");
            if (!restart)
            {
                owner.command("claimkit", "You received your claim kit.");
                // The delayed shovel hint also previews any claim below its holder. Wait here
                // while the land is still unclaimed so it cannot mask a leaked stick preview.
                owner.await(p -> p instanceof Packet3Chat && ((Packet3Chat) p).message
                        .contains("Shovel returned to basic claims mode."), "claim kit shovel in hand");
                owner.command("claim", "Claim created!");
                owner.command("claimslist", "(-100 blocks)");
                guest.chest(false);
                guest.inspect(owner);
                guest.build(false, false);
                owner.command("containertrust GuestTest", "Granted GuestTest permission");
                guest.build(false, false);
                owner.command("trust GuestTest", "Granted GuestTest permission to build");
                guest.build(false, true);
                owner.command("untrust GuestTest", "Revoked GuestTest");
                guest.build(true, false);
                guest.command("gpearly hand 0", "verified hand");
                System.out.println("PASS placement and breaking for untrusted, container, build and revoked access");
                owner.command("containertrust GuestTest", "Granted GuestTest permission");
                guest.chest(true);
                guest.send(new Packet101CloseWindow(guest.window));
                guest.stock(0, 8);
                System.out.println("PASS claim, kit, denied chest, container trust");
            }
            else
            {
                owner.command("claim kit", "You can claim another kit in ");
                owner.command("trustlist", "GuestTest");
                guest.chest(true);
                guest.take(0, 3);
                guest.stock(0, 5);
                owner.command("untrust GuestTest", "Revoked GuestTest");
                guest.await(p -> p instanceof Packet101CloseWindow
                        && ((Packet101CloseWindow) p).a == guest.window, "server close on revocation");
                guest.take(1, 5);
                guest.stock(3, 5);
                guest.chest(false);
                owner.command("abandonclaim", "Claim abandoned.");
                guest.chest(true);
                guest.send(new Packet101CloseWindow(guest.window));
                System.out.println("PASS persisted claim, trust, cooldown, cursor return, revocation and abandonment");
                owner.claimWithShovel();
                owner.verify("physics", "protected=0,1,0 control=1,34,9");
                System.out.println("PASS piston and water blocked at boundary, both active in wilderness");
            }
        }
    }
}
