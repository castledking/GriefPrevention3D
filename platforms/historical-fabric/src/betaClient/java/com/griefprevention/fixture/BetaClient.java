package com.griefprevention.fixture;

import net.minecraft.network.packet.BlockUpdatePacket;
import net.minecraft.network.packet.ChatMessagePacket;
import net.minecraft.network.packet.CloseInventoryMenuPacket;
import net.minecraft.network.packet.DisconnectPacket;
import net.minecraft.network.packet.OpenInventoryMenuPacket;
import net.minecraft.network.packet.InventoryMenuClickSlotPacket;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.PlayerUsePacket;
import net.minecraft.network.packet.HandshakePacket;
import net.minecraft.network.packet.LoginPacket;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.PlayerMovePacket__PositionAndAngles;

import java.io.BufferedInputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

/** Protocol 14 loopback client. Optional OSL probes also understand the custom payload envelope. */
public final class BetaClient implements Closeable
{
    private static final boolean OSL = Boolean.getBoolean("gp3d.oslClient");
    private final Socket socket;
    private final DataInputStream input;
    private final DataOutputStream output;
    private final List<BlockUpdatePacket> updates = new ArrayList<>();
    private int x, z, opens;
    private int heldWindow = -1;
    private boolean keepOpen;

    private BetaClient(int port, String name) throws IOException
    {
        socket = new Socket("127.0.0.1", port);
        socket.setSoTimeout(10000);
        input = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
        output = new DataOutputStream(socket.getOutputStream());
        // Reproduce a client that connects before the first handshake packet is ready.
        if (Boolean.getBoolean("gp3d.delayBetaHandshake"))
        {
            try
            {
                Thread.sleep(100);
            }
            catch (InterruptedException interrupted)
            {
                Thread.currentThread().interrupt();
                socket.close();
                throw new IOException("Interrupted before Beta handshake", interrupted);
            }
        }
        send(new HandshakePacket(name));
        await(p -> p instanceof HandshakePacket, "handshake");
        // StationAPI decorates the four-argument constructor for server replies,
        // appending the server mod list. Send just the client name and protocol here.
        LoginPacket login = new LoginPacket();
        login.username = name;
        login.gameVersion = 14;
        send(login);
        await(p -> p instanceof PlayerMovePacket__PositionAndAngles, "spawn");
    }

    private void send(Packet packet) throws IOException
    {
        Packet.serialize(packet, output);
        output.flush();
    }

    private void await(Predicate<Packet> condition, String description) throws IOException
    {
        // New Beta worlds drain a large backlog of scheduled ticks after spawn.
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(description.equals("environment") ? 30 : 10);
        String last = "";
        while (System.nanoTime() < deadline)
        {
            if (OSL)
            {
                // OSL sends a length-prefixed plugin channel packet on login. Accept only
                // this envelope in the opt-in probe. Keep baseline protocol 14 strict.
                input.mark(1);
                if (input.readUnsignedByte() == 250)
                {
                    int channelLength = input.readUnsignedShort();
                    if (channelLength > 255) throw new IOException("Invalid OSL channel");
                    input.readFully(new byte[channelLength * 2]);
                    int length = input.readUnsignedShort();
                    if (length >= 32767) throw new IOException("Invalid OSL payload");
                    input.readFully(new byte[length]);
                    continue;
                }
                input.reset();
            }
            Packet packet = Packet.deserialize(input, false);
            if (packet == null) throw new IOException("EOF waiting for " + description);
            if (packet instanceof DisconnectPacket)
            {
                if (condition.test(packet)) return;
                throw new IOException(((DisconnectPacket) packet).reason);
            }
            if (packet instanceof PlayerMovePacket__PositionAndAngles)
            {
                PlayerMovePacket__PositionAndAngles move = (PlayerMovePacket__PositionAndAngles) packet;
                x = (int) Math.floor(move.x);
                z = (int) Math.floor(move.z);
                send(new PlayerMovePacket__PositionAndAngles(move.x, move.y, move.minY, move.z, move.yaw, move.pitch, true));
            }
            if (packet instanceof BlockUpdatePacket) updates.add((BlockUpdatePacket) packet);
            if (packet instanceof OpenInventoryMenuPacket)
            {
                int id = ((OpenInventoryMenuPacket) packet).menuId;
                if (keepOpen) heldWindow = id;
                else send(new CloseInventoryMenuPacket(id));
                opens++;
            }
            if (packet instanceof ChatMessagePacket) last = ((ChatMessagePacket) packet).message;
            if (condition.test(packet)) return;
        }
        throw new AssertionError("Missing " + description + ", last message " + last);
    }

    private void command(String action, String reply) throws IOException
    {
        send(new ChatMessagePacket(action));
        await(packet -> packet instanceof ChatMessagePacket && ((ChatMessagePacket) packet).message.contains(reply), action);
    }

    private void fixture(String action) throws IOException
    {
        send(new ChatMessagePacket("/fixture " + action));
        await(packet -> packet instanceof ChatMessagePacket
                && ((ChatMessagePacket) packet).message.contains("verified " + action), action);
    }

    private void click() throws IOException
    {
        PlayerUsePacket use = new PlayerUsePacket();
        use.x = 8;
        use.y = 104;
        use.z = 109;
        use.face = 1;
        send(use);
    }

    private void chest(boolean permitted) throws IOException
    {
        int before = opens;
        click();
        command("/claim blocks", "Remaining claim blocks");
        if (opens != before + (permitted ? 1 : 0)) throw new AssertionError("Chest access " + permitted);
    }

    private void take(int slot, int count) throws IOException
    {
        InventoryMenuClickSlotPacket click = new InventoryMenuClickSlotPacket();
        click.menuId = heldWindow;
        click.slot = slot;
        click.interactionId = (short) (slot + 1);
        click.item = new ItemStack(57, count, 0);
        send(click);
    }

    private void endUpdates() throws IOException
    {
        // Beta queues block packets separately from chat. Follow them with a
        // sentinel on the same queue so both clients have seen every update.
        send(new ChatMessagePacket("/fixture endUpdates"));
        await(packet -> packet instanceof BlockUpdatePacket && ((BlockUpdatePacket) packet).x == 8
                && ((BlockUpdatePacket) packet).y == 100 && ((BlockUpdatePacket) packet).z == 108, "block update queue");
    }

    private static boolean marker(BlockUpdatePacket p)
    {
        return p.block == 41 || p.block == 89;
    }

    private void outline(BetaClient guest, String name, boolean stick) throws IOException
    {
        updates.clear();
        guest.updates.clear();
        if (stick) click();
        else command("/claim show", "Claim #");
        command("/claim blocks", "Remaining claim blocks");
        endUpdates();
        guest.endUpdates();
        if (guest.updates.stream().anyMatch(BetaClient::marker)) throw new AssertionError("Guest saw private markers");

        Map<String, BlockUpdatePacket> shown = new HashMap<>();
        Map<String, BlockUpdatePacket> restored = new HashMap<>();
        for (BlockUpdatePacket p : updates)
        {
            String pos = p.x + "," + p.y + "," + p.z;
            if (marker(p))
            {
                if (shown.put(pos, p) != null) throw new AssertionError("Duplicate marker at " + pos);
            }
            else if (shown.containsKey(pos)) restored.put(pos, p);
        }
        // Use the same expected positions, materials and terrain as protocol 5.
        for (String row : Files.readAllLines(Paths.get("expected-markers.txt")))
        {
            String[] fields = row.split(" ");
            if (!name.equals(fields[0])) continue;
            String pos = fields[1];
            BlockUpdatePacket mark = shown.remove(pos);
            if (mark == null || mark.block != Integer.parseInt(fields[2]) || mark.metadata != 0)
                throw new AssertionError("Wrong " + name + " marker at " + pos + ", expected " + fields[2]);
            BlockUpdatePacket last = restored.get(pos);
            if (last == null || last.block != Integer.parseInt(fields[3]) || last.metadata != Integer.parseInt(fields[4]))
                throw new AssertionError("Unrestored " + name + " marker at " + pos);
        }
        if (!shown.isEmpty()) throw new AssertionError("Unexpected " + name + " markers at " + shown.keySet());
    }

    @Override
    public void close() throws IOException
    {
        try
        {
            // A client quit races the Beta server's outbound chunk writer. Let
            // the fixture close this connection and verify its terminal packet.
            send(new ChatMessagePacket("/fixture disconnect"));
            await(packet -> packet instanceof DisconnectPacket
                    && "Fixture complete".equals(((DisconnectPacket) packet).reason), "server disconnect");
            byte[] pending = new byte[8192];
            while (input.read(pending) >= 0) { /* Drain queued chunk data until disconnect. */ }
        }
        finally
        {
            socket.close();
        }
    }

    // StationAPI assigns its packet types at runtime. Use its real codecs on a worker
    // thread. Both clients still connect over TCP and perform the normal offline login.
    public static void startStationProbe(String port, String attempt)
    {
        Thread clients = new Thread(() -> {
            try
            {
                main(new String[]{port, attempt});
                System.out.println("[GP3D test] Station clients passed");
            }
            catch (Throwable failure)
            {
                failure.printStackTrace();
                System.out.println("[GP3D test] Station clients failed");
            }
        }, "GP3D StationAPI protocol tests");
        clients.setDaemon(true);
        clients.start();
    }

    private static void staffAccounts(int port, BetaClient owner, BetaClient guest) throws IOException
    {
        try (BetaClient staff = new BetaClient(port, "StaffTester"))
        {
            staff.fixture("prepare");
            guest.command("/claim kit ClaimOwner", "You lack permission");
            staff.command("/claimkit GuestTester", "Gave a claim kit to GuestTester.");
            guest.command("/claim kit", "You can claim another kit in ");
            staff.command("/claim kit NobodyOnline", "Use the exact name");
            staff.command("/claimslist ClaimOwner", "(5, 105) 49");
            staff.command("/adjustbonusclaimblocks ClaimOwner 12", "Bonus claim blocks for ClaimOwner: 12");
            staff.command("/aclaim blocks bonus ClaimOwner -2", "Bonus claim blocks for ClaimOwner: 10");
            staff.command("/setaccruedclaimblocks ClaimOwner 200", "Accrued claim blocks for ClaimOwner: 200");
            owner.command("/claim blocks", "Remaining claim blocks: 161");
            for (String denied : new String[]{"/claimslist ClaimOwner", "/adminclaimslist",
                    "/adjustbonusclaimblocks ClaimOwner 9", "/setaccruedclaimblocks ClaimOwner 0",
                    "/deleteclaim", "/ignoreclaims"})
                guest.command(denied, "You lack permission");
        }
    }

    private static void staffAccess(int port, BetaClient owner) throws IOException
    {
        owner.command("/claim 3", "Created claim #");
        owner.command("/claim blocks", "Remaining claim blocks: 161");
        try (BetaClient staff = new BetaClient(port, "StaffTester"))
        {
            staff.fixture("prepare");
            staff.command("/deleteclaim", "Deleted claim #");
            staff.command("/aclaim create 2", "Created claim #");
            staff.command("/adminclaimslist", "Administrative claims");
            staff.command("/aclaim adminlist", "Claim #");
            staff.command("/aclaim delete", "Deleted claim #");
            owner.command("/claim create 3", "Created claim #");
            staff.chest(false);
            staff.command("/ignoreclaims", "Ignoring claims enabled");
            staff.command("/claim resize 1", "You lack permission");
            staff.chest(true);
            staff.command("/aclaim ignore", "Ignoring claims disabled");
            staff.chest(false);
            staff.command("/ignoreclaims", "Ignoring claims enabled");
        }
        // Reconnect on the same server with operator status, but without the temporary override.
        try (BetaClient staff = new BetaClient(port, "StaffTester"))
        {
            staff.fixture("prepare");
            staff.chest(false);
            staff.command("/aclaim ignore", "Ignoring claims enabled");
            staff.fixture("allowed");
            staff.fixture("stock");
            staff.keepOpen = true;
            staff.chest(true);
            staff.keepOpen = false;
            staff.take(0, 3);
            staff.fixture("carried");
            staff.send(new ChatMessagePacket("/deop StaffTester"));
            staff.await(packet -> packet instanceof CloseInventoryMenuPacket
                    && ((CloseInventoryMenuPacket) packet).id == staff.heldWindow, "chest close after de-op");
            staff.fixture("revoked");
            staff.take(1, 5);
            staff.fixture("retained");
            staff.command("/ignoreclaims", "You lack permission");
            staff.command("/deleteclaim", "You lack permission");
            staff.fixture("denied");
            staff.chest(false);
        }
        owner.command("/claim abandon", "Updated claim #");
    }

    public static void main(String[] args) throws IOException
    {
        int port = Integer.parseInt(args[0]);
        try (BetaClient owner = new BetaClient(port, "ClaimOwner"); BetaClient guest = new BetaClient(port, "GuestTester"))
        {
            owner.fixture("prepare");
            guest.fixture("prepare");
            if ("0".equals(args[1]))
            {
                guest.command("/claimkit extra extra", "Usage: /claim kit");
                guest.command("/claim kit", "You received your claim kit.");
                guest.command("/claimkit", "You can claim another kit in ");
                guest.fixture("kit");
                guest.command("/claim help", "/claim create [radius]");
                guest.command("/aclaim create 2", "You lack permission");
                guest.fixture("cacheOutside");
                owner.command("/claim create 4", "Created claim #");
                guest.fixture("useCached");
                owner.command("/extendclaim 1", "Updated claim #");
                guest.fixture("cacheInside");
                owner.command("/claim resize 3", "Updated claim #");
                guest.fixture("useCached");
                guest.fixture("checkCached");
                owner.command("/claimslist", "(5, 105) 49");
                owner.updates.clear();
                owner.send(new ChatMessagePacket("/gp3d show"));
                owner.send(new ChatMessagePacket("/claimant show"));
                owner.endUpdates();
                if (owner.updates.stream().anyMatch(BetaClient::marker))
                    throw new AssertionError("An unrelated command displayed claim markers");
                owner.fixture("stick");
                owner.outline(guest, "rectangle", true);
                guest.fixture("environment");
                guest.fixture("machine");
                guest.fixture("denied");
                guest.chest(false);
                owner.command("/containertrust GuestTester", "Updated claim #");
                owner.command("/trustlist", "container - GuestTester");
                guest.command("/trustlist", "You lack permission");
                guest.chest(true);
                guest.fixture("denied");
                owner.command("/trust GuestTester", "Updated claim #");
                guest.fixture("allowed");
                owner.command("/claimpvp", "Updated claim #");
                guest.fixture("safe");
                owner.command("/claim pvp", "Updated claim #");
                guest.fixture("pvp");
                staffAccounts(port, owner, guest);
            }
            else
            {
                guest.command("/claim kit", "You can claim another kit in ");
                guest.command("/claim tools", "You can claim another kit in ");
                guest.command("/gettools", "You can claim another kit in ");
                owner.outline(guest, "rectangle", false);
                guest.fixture("deferred");
                guest.fixture("allowed");
                guest.fixture("stock");
                guest.keepOpen = true;
                guest.chest(true);
                guest.keepOpen = false;
                guest.take(0, 3);
                guest.fixture("carried");
                owner.command("/claim untrust GuestTester", "Updated claim #");
                guest.await(packet -> packet instanceof CloseInventoryMenuPacket
                        && ((CloseInventoryMenuPacket) packet).id == guest.heldWindow, "server window close");
                guest.take(1, 5);
                guest.fixture("retained");
                guest.keepOpen = true;
                guest.fixture("cart");
                guest.keepOpen = false;
                guest.take(0, 3);
                guest.fixture("moveCart");
                guest.take(1, 5);
                guest.fixture("movedCart");
                guest.fixture("denied");
                guest.chest(false);
                owner.command("/abandonclaim", "Updated claim #");
                owner.fixture("prepare");
                owner.command("/claim 3d 2 4", "Created claim #");
                owner.outline(guest, "frame", false);
                guest.fixture("volume");
                owner.command("/claim sub 1 2", "Created claim #");
                owner.command("/restrictsubclaim", "Updated claim #");
                owner.command("/claim abandon", "Updated claim #");
                owner.command("/claim abandon", "Updated claim #");
                owner.fixture("prepare");
                int x = owner.x, z = owner.z;
                owner.command(String.format("/claim shape %d,%d %d,%d %d,%d %d,%d %d,%d %d,%d",
                        x - 2, z - 2, x + 3, z - 2, x + 3, z + 1, x + 1, z + 1, x + 1, z + 3, x - 2, z + 3), "Created claim #");
                owner.outline(guest, "shape", false);
                guest.fixture("shape");
                guest.chest(false);
                owner.command("/claim abandon", "Updated claim #");
                owner.command("/claim show", "No claim here.");
                staffAccess(port, owner);
            }
        }
    }
}
