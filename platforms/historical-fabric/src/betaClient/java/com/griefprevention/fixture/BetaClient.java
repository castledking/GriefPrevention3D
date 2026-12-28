package com.griefprevention.fixture;

import net.minecraft.network.packet.BlockUpdatePacket;
import net.minecraft.network.packet.ChatMessagePacket;
import net.minecraft.network.packet.CloseInventoryMenuPacket;
import net.minecraft.network.packet.DisconnectPacket;
import net.minecraft.network.packet.OpenInventoryMenuPacket;
import net.minecraft.network.packet.InventoryMenuClickSlotPacket;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.PlayerHandActionPacket;
import net.minecraft.network.packet.PlayerUsePacket;
import net.minecraft.network.packet.SelectSlotPacket;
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
import java.util.regex.Pattern;

/** Protocol 14 loopback client. Optional OSL probes also understand the custom payload envelope. */
public final class BetaClient implements Closeable
{
    private static final boolean OSL = Boolean.getBoolean("gp3d.oslClient");
    private static final Pattern CLAIM_ID = Pattern.compile("(?i)claim\\s*#\\d+");
    private static final String CREATED = "§aClaim created! Use /trust to share it with friends.";
    private static final String REMAINING = "§eYou may claim up to ";
    private static final String NO_PERMISSION = "§cYou don't have permission to do that.";
    private static final String INSPECTION = "§bThat block has been claimed by ClaimOwner.";
    private static final String KIT_RECEIVED = "§aYou received your claim kit.";
    private static final String COOLDOWN = "§cYou can claim another kit in ";
    private static final String CUSTOM_COOLDOWN = "§c§dNext kit in ";
    private static final String[] CLAIMS_LIST = {"§e100 blocks from play + 0 bonus = 100 total.", "§eClaims:",
            "§eworld: x5, z105(-49 blocks)", "§e = 51 blocks left to spend"};
    private static final String[] TRUST_LIST = {"§bExplicit permissions here:", "§6>", "§e>", "§a>GuestTester ", "§9>",
            "§6Manage §eBuild §aContainers §9Access"};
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
            if (packet instanceof ChatMessagePacket)
            {
                last = ((ChatMessagePacket) packet).message;
                if (CLAIM_ID.matcher(last.replaceAll("§.", "")).find())
                    throw new AssertionError("Internal claim number in chat: " + last);
            }
            if (condition.test(packet)) return;
        }
        throw new AssertionError("Missing " + description + ", last message " + last);
    }

    private void chat(String reply) throws IOException
    {
        await(packet -> packet instanceof ChatMessagePacket && ((ChatMessagePacket) packet).message.contains(reply), reply);
    }

    private void command(String action, String... replies) throws IOException
    {
        send(new ChatMessagePacket(action));
        for (String reply : replies) chat(reply);
    }

    private void fixture(String action) throws IOException
    {
        send(new ChatMessagePacket("/fixture " + action));
        await(packet -> packet instanceof ChatMessagePacket
                && ((ChatMessagePacket) packet).message.contains("verified " + action), action);
    }

    private void click() throws IOException
    {
        use(8, 104, 109, 1);
    }

    private void use(int x, int y, int z, int face) throws IOException
    {
        PlayerUsePacket use = new PlayerUsePacket();
        use.x = x;
        use.y = y;
        use.z = z;
        use.face = face;
        send(use);
    }

    private void chest(boolean permitted, String... replies) throws IOException
    {
        chestAt(8, 104, permitted, replies);
    }

    private void chestAt(int x, int y, boolean permitted, String... replies) throws IOException
    {
        int before = opens;
        use(x, y, 109, 1);
        for (String reply : replies) chat(reply);
        command("/claim blocks", REMAINING);
        if (opens != before + (permitted ? 1 : 0)) throw new AssertionError("Chest access " + permitted);
    }

    private void drawVolume() throws IOException
    {
        command("/3dssc", "§e3D shaped subdivision mode.");
        for (int[] corner : new int[][]{{6, 106}, {10, 106}, {10, 108}, {8, 108}, {8, 110}, {6, 110}})
        {
            use(corner[0], 103, corner[1], 1);
            chat("§eCorner set.");
        }
        use(6, 103, 106, 1);
        chat("§eOutline closed at Y=103.");
        use(10, 105, 110, 1);
        chat("§aShaped subdivision created.");
        command("/bc", "§aReturned to basic claim creation mode.");
    }

    private void select(int index) throws IOException
    {
        SelectSlotPacket select = new SelectSlotPacket();
        select.slot = index;
        send(select);
    }

    private void scrollVolume(BetaClient guest, boolean restart) throws IOException
    {
        if (!restart)
        {
            fixture("prepare");
            guest.fixture("prepare");
            fixture("subdivisionLane");
            fixture("shovel");
            drawVolume();
            command("/restrictsubclaim", "§aThis subclaim's permissions will no longer inherit");
            guest.fixture("shovel");
            guest.command("/src", NO_PERMISSION);
            guest.fixture("prepare");
        }
        fixture(restart ? "scrollProbe" : "scrollLane");
        if (!restart)
        {
            guest.chest(false);
            guest.chestAt(8, 106, true);
            updates.clear();
            guest.updates.clear();
            command("/sr", "§eScroll resize:");
            select(8);
            chat("Y 103–106");
            endUpdates();
            guest.endUpdates();
            if (updates.stream().noneMatch(p -> p.x == 8 && p.y == 106 && p.z == 109 && p.block == 41)
                    || updates.stream().anyMatch(p -> p.x == 10 && p.y == 106 && p.z == 109 && p.block == 41))
                throw new AssertionError("Missing or rectangular scroll preview at Y=106");
            if (guest.updates.stream().anyMatch(BetaClient::marker))
                throw new AssertionError("Private scroll preview reached guest");
            guest.chestAt(8, 106, true);
            updates.clear();
            PlayerHandActionPacket dig = new PlayerHandActionPacket();
            dig.action = 0;
            dig.x = 7;
            dig.y = 103;
            dig.z = 107;
            send(dig);
            chat("§eScroll resize cancelled.");
            endUpdates();
            if (updates.stream().noneMatch(p -> p.x == 8 && p.y == 106 && p.z == 109 && p.block == 54))
                throw new AssertionError("Cancel did not restore the chest under the preview");
            guest.chestAt(8, 106, true);
            select(0);
            command("/scrollresizeclaim", "§eScroll resize:");
            select(8);
            chat("Y 103–106");
            command("/claim sr cancel", "§eScroll resize cancelled.");
            select(0);
            command("/claim scrollresize", "§eScroll resize:");
            select(8);
            chat("Y 103–106");
            PlayerUsePacket apply = new PlayerUsePacket();
            apply.x = 7;
            apply.y = 103;
            apply.z = 107;
            apply.face = 1;
            apply.itemInHand = new ItemStack(1, 2, 0);
            send(apply);
            use(-1, 255, -1, 255);
            chat("§aClaim resized.");
            fixture("scrollAppliedBeta");
        }
        // Guest can still use the parent in the notch and immediately above the resized child.
        guest.chest(false);
        guest.chestAt(8, 106, false);
        guest.chestAt(10, 104, true);
        fixture("scrollAbove");
        guest.chestAt(8, 107, true);
        if (restart)
        {
            command("/abandonclaim", "§aClaim abandoned.");
            fixture("prepare");
            guest.chest(true);
        }
        System.out.println("Verified scroll volume, restricted child and notch, restart=" + restart);
    }

    private void splitChest(BetaClient guest) throws IOException
    {
        fixture("prepare");
        guest.fixture("splitChest");
        guest.keepOpen = true;
        guest.chestAt(11, 104, true);
        guest.keepOpen = false;
        guest.take(0, 3);
        guest.fixture("splitCarried");
        command("/claim 2", CREATED); // x10 claimed, x11 wilderness
        guest.fixture("revoked");
        guest.take(1, 5);
        guest.fixture("splitRetained");
        guest.chestAt(11, 104, false);
        command("/ct GuestTester", "§aGranted GuestTester");
        guest.chestAt(10, 104, true);
        guest.keepOpen = true;
        guest.chestAt(11, 104, true);
        guest.keepOpen = false;
        guest.take(1, 5);
        guest.fixture("splitTrusted");
        command("/untrust GuestTester", "§aRevoked GuestTester's access to this claim.");
        guest.fixture("splitClosed");
        guest.chestAt(11, 104, false);
        command("/claim abandon", "§aClaim abandoned.");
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
        if (stick)
        {
            click();
            chat(INSPECTION);
        }
        else command("/claim show", INSPECTION);
        command("/claim blocks", REMAINING);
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
            guest.command("/claim kit ClaimOwner", NO_PERMISSION);
            staff.command("/claimkit GuestTester", "§aGave a claim kit to GuestTester.");
            guest.chat(KIT_RECEIVED);
            guest.command("/claim kit", COOLDOWN);
            staff.command("/claim kit NobodyOnline", "§cUse the exact name");
            staff.command("/claimslist ClaimOwner", CLAIMS_LIST);
            staff.command("/adjustbonusclaimblocks ClaimOwner 12", "§aAdjusted ClaimOwner's bonus claim blocks by 12. New total bonus blocks: 12.");
            staff.command("/aclaim blocks bonus ClaimOwner -2", "§aAdjusted ClaimOwner's bonus claim blocks by -2. New total bonus blocks: 10.");
            staff.command("/setaccruedclaimblocks ClaimOwner 200", "§aUpdated accrued claim blocks.");
            owner.command("/claim blocks", REMAINING + "161 more blocks.");
            for (String denied : new String[]{"/claimslist ClaimOwner", "/adminclaimslist",
                    "/adjustbonusclaimblocks ClaimOwner 9", "/setaccruedclaimblocks ClaimOwner 0",
                    "/deleteclaim", "/ignoreclaims"})
                guest.command(denied, NO_PERMISSION);
            staff.fixture("queueArea");
            staff.command("/claim 4", CREATED);
            staff.fixture("queueShrink");
            staff.command("/claim resize 3", "§aClaim resized.");
            staff.fixture("waitShrink");
            staff.fixture("checkShrink");
            staff.fixture("queueTransfer");
            staff.command("/claim resize 4", "§aClaim resized.");
            staff.command("/transferclaim GuestTester", "§eRepeat /transferclaim");
            staff.command("/transferclaim GuestTester confirm", "§aClaim transferred.");
            staff.command("/claim resize 3", NO_PERMISSION);
            staff.fixture("pendingTransfer");
        }
    }

    private static void staffAccess(int port, BetaClient owner) throws IOException
    {
        owner.command("/claim 3", CREATED);
        owner.command("/claim blocks", REMAINING + "161 more blocks.");
        try (BetaClient staff = new BetaClient(port, "StaffTester"))
        {
            staff.fixture("prepare");
            staff.command("/deleteclaim", "§aClaim deleted.");
            staff.command("/aclaim create 2", CREATED);
            staff.command("/adminclaimslist", "§eClaims:", "§eworld: x6, z106");
            staff.command("/aclaim adminlist", "§eClaims:", "§eworld: x6, z106");
            staff.command("/aclaim delete", "§aClaim deleted.");
            owner.command("/claim create 3", CREATED);
            staff.chest(false, "§c§eChest protected by ClaimOwner");
            staff.command("/ignoreclaims", "§aNow ignoring claims.");
            staff.command("/claim resize 1", NO_PERMISSION);
            staff.chest(true);
            staff.command("/aclaim ignore", "§aNow respecting claims.");
            staff.chest(false);
            staff.command("/ignoreclaims", "§aNow ignoring claims.");
        }
        // Reconnect on the same server with operator status, but without the temporary override.
        try (BetaClient staff = new BetaClient(port, "StaffTester"))
        {
            staff.fixture("prepare");
            staff.chest(false);
            staff.command("/aclaim ignore", "§aNow ignoring claims.");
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
            staff.command("/ignoreclaims", NO_PERMISSION);
            staff.command("/deleteclaim", NO_PERMISSION);
            staff.fixture("denied");
            staff.chest(false);
        }
        owner.command("/claim abandon", "§aClaim abandoned.");
    }

    /** Replay the same fresh-install actions and replies as the protocol 5 client. */
    private static void defaults(BetaClient owner, BetaClient guest) throws IOException
    {
        for (String line : Files.readAllLines(Paths.get("default-claims.tsv")))
        {
            String[] step = line.split("\t");
            BetaClient player = step[0].equals("owner") ? owner : guest;
            if (step[1].startsWith("/"))
                player.send(new ChatMessagePacket(step[1]));
            else
            {
                String[] hit = step[1].split(",");
                player.use(Integer.parseInt(hit[0]), Integer.parseInt(hit[1]),
                        Integer.parseInt(hit[2]), Integer.parseInt(hit[3]));
            }
            for (int i = 2; i < step.length; i++) player.chat(step[i]);
        }
    }

    public static void main(String[] args) throws IOException
    {
        int port = Integer.parseInt(args[0]);
        try (BetaClient owner = new BetaClient(port, "ClaimOwner"); BetaClient guest = new BetaClient(port, "GuestTester"))
        {
            if (Boolean.getBoolean("gp3d.defaults"))
            {
                defaults(owner, guest);
                return;
            }
            if (Boolean.getBoolean("gp3d.quick"))
            {
                owner.fixture("prepare");
                guest.fixture("prepare");
                if ("0".equals(args[1]))
                {
                    owner.command("/claim 3", CREATED);
                    guest.chest(false, "§cYou don't have ClaimOwner's permission to use that.");
                    owner.command("/containertrust GuestTester", "§aGranted GuestTester");
                }
                owner.command("/claimslist", CLAIMS_LIST);
                owner.command("/trustlist", TRUST_LIST);
                guest.chest(true);
                if ("1".equals(args[1]))
                {
                    owner.command("/untrust GuestTester", "§aRevoked GuestTester's access to this claim.");
                    guest.chest(false, "§c§eChest protected by ClaimOwner");
                    owner.command("/abandonclaim", "§aClaim abandoned.");
                    guest.chest(true);
                }
                return;
            }
            if ("1".equals(args[1]))
            {
                guest.fixture("queueArea");
                guest.command("/claimslist", "§eworld: x36, z104(-81 blocks)");
                guest.fixture("waitTransfer");
                guest.fixture("checkTransfer");
                guest.fixture("loadDistant");
                guest.fixture("checkDistant");
                guest.command("/abandonclaim", "§aClaim abandoned.");
            }
            owner.fixture("prepare");
            guest.fixture("prepare");
            if ("0".equals(args[1]))
            {
                guest.command("/claimkit extra extra", "§eUsage: /claim kit");
                guest.command("/claim kit", KIT_RECEIVED);
                guest.command("/claimkit", COOLDOWN);
                guest.fixture("shovelLane");
                guest.use(-1, 255, -1, 255);
                guest.chat("§eClaim corner set!");
                guest.use(5, 103, 105, 1);
                guest.use(-1, 255, -1, 255);
                guest.chat(CREATED);
                guest.command("/claimslist", "§eworld: x5, z105(-60 blocks)");
                guest.use(5, 103, 105, 1);
                guest.chat("§eResizing claim.");
                guest.use(4, 103, 105, 1);
                guest.chat("§aClaim resized. 25 available");
                owner.fixture("shovel");
                owner.use(5, 103, 105, 1);
                owner.chat("overlap GuestTester's claim.");
                owner.fixture("prepare");
                guest.command("/abandonclaim", "§aClaim abandoned.");
                guest.command("/claim 4", CREATED);
                guest.fixture("subdivisionLane");
                guest.drawVolume();
                guest.command("/ct ClaimOwner", "§aGranted ClaimOwner");
                owner.chest(true);
                owner.chestAt(8, 107, false);
                guest.command("/abandonclaim", "§aClaim abandoned.");
                owner.chest(false);
                guest.command("/abandonclaim", "§aClaim abandoned.");
                owner.fixture("prepare");
                guest.fixture("kit");
                guest.command("/claim help", "§e/claim create [radius]");
                guest.command("/aclaim create 2", NO_PERMISSION);
                guest.fixture("cacheOutside");
                owner.command("/claim create 4", CREATED);
                guest.fixture("useCached");
                owner.command("/extendclaim 1", "§aClaim resized.");
                guest.fixture("cacheInside");
                owner.command("/claim resize 3", "§aClaim resized.");
                guest.fixture("useCached");
                guest.fixture("checkCached");
                owner.command("/claimslist", CLAIMS_LIST);
                owner.updates.clear();
                owner.send(new ChatMessagePacket("/gp3d show"));
                owner.send(new ChatMessagePacket("/claimant show"));
                owner.endUpdates();
                if (owner.updates.stream().anyMatch(BetaClient::marker))
                    throw new AssertionError("An unrelated command displayed claim markers");
                owner.fixture("stick");
                owner.outline(guest, "rectangle", true);
                guest.fixture("randomTicks");
                guest.fixture("checkRandom");
                guest.fixture("environment");
                guest.fixture("machine");
                guest.chest(false, "§cYou don't have ClaimOwner's permission to use that.");
                guest.fixture("denied");
                owner.command("/containertrust GuestTester", "§aGranted GuestTester permission to access containers and animals in this claim.");
                owner.command("/trustlist", TRUST_LIST);
                guest.command("/trustlist", "§cYou don't have ClaimOwner's permission to manage permissions here.");
                guest.chest(true);
                guest.fixture("denied");
                owner.command("/trust GuestTester", "§aGranted GuestTester permission to build in this claim.");
                guest.fixture("allowed");
                owner.command("/claimpvp", "§aPvP disabled in this claim.");
                guest.fixture("safe");
                owner.command("/claim pvp", "§aPvP enabled in this claim.");
                guest.fixture("pvp");
                owner.scrollVolume(guest, false);
                staffAccounts(port, owner, guest);
            }
            else
            {
                owner.scrollVolume(guest, true);
                guest.command("/claim kit", CUSTOM_COOLDOWN);
                guest.command("/claim tools", CUSTOM_COOLDOWN);
                guest.command("/gettools", CUSTOM_COOLDOWN);
                owner.outline(guest, "rectangle", false);
                guest.fixture("deferred");
                guest.fixture("allowed");
                guest.fixture("stock");
                guest.keepOpen = true;
                guest.chest(true);
                guest.keepOpen = false;
                guest.take(0, 3);
                guest.fixture("carried");
                owner.command("/claim untrust GuestTester", "§aRevoked GuestTester's access to this claim.");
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
                owner.command("/abandonclaim", "§aClaim abandoned.");
                owner.fixture("prepare");
                owner.command("/claim 3d 2 4", CREATED);
                owner.outline(guest, "frame", false);
                guest.fixture("volume");
                owner.command("/claim sub 1 2", "§aSubdivision created!");
                owner.command("/restrictsubclaim", "§aThis subclaim's permissions will no longer inherit");
                owner.command("/claim abandon", "§aClaim abandoned.");
                owner.command("/claim abandon", "§aClaim abandoned.");
                owner.fixture("prepare");
                int x = owner.x, z = owner.z;
                owner.command(String.format("/claim shape %d,%d %d,%d %d,%d %d,%d %d,%d %d,%d",
                        x - 2, z - 2, x + 3, z - 2, x + 3, z + 1, x + 1, z + 1, x + 1, z + 3, x - 2, z + 3), CREATED);
                owner.outline(guest, "shape", false);
                guest.fixture("shape");
                guest.chest(false);
                owner.command("/claim abandon", "§aClaim abandoned.");
                owner.command("/claim show", "§bNo one has claimed this block.");
                staffAccess(port, owner);
                owner.splitChest(guest);
            }
        }
    }
}
