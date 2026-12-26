"""Forge 1614 integration test. Isolated, local-only and never installs into an existing server."""
import argparse
from concurrent.futures import ThreadPoolExecutor
import hashlib
import queue
import shutil
import socket
import struct
import subprocess
import sys
import tempfile
import threading
import time
import urllib.request
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "legacy-tests"))
from protocol5 import Client, FmlClient, check_status, disconnect_fml, fml_markers, join_fml_pair, verify_fml_markers


def dependencies(root, offline=False):
    for line in Path("libraries.sha256").read_text().splitlines():
        digest, relative = line.split()
        target = Path("build/runtime") / relative
        target.parent.mkdir(parents=True, exist_ok=True)
        if not target.is_file() or hashlib.sha256(target.read_bytes()).hexdigest() != digest:
            if offline:
                raise RuntimeError("No verified local copy of " + relative)
            artifact = relative[len("libraries/"):]
            if artifact.startswith(("org/scala-lang/scala-xml_", "org/scala-lang/scala-swing_",
                                    "org/scala-lang/scala-parser-combinators_")):
                artifact = artifact.replace("org/scala-lang/", "org/scala-lang/modules/")
            for repo in ("https://repo.maven.apache.org/maven2/", "https://libraries.minecraft.net/",
                         "https://maven.minecraftforge.net/"):
                try:
                    with urllib.request.urlopen(repo + artifact, timeout=30) as response:
                        contents = response.read()
                    if hashlib.sha256(contents).hexdigest() == digest:
                        target.write_bytes(contents)
                        break
                except OSError:
                    continue
            else:
                raise RuntimeError("No verified download of " + relative)
        (root / relative).parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(target, root / relative)


def exercise(owner, visitor, send, wait, restart, *, vanilla=False):
    # At restart the saved spawn can equal the requested destination. Client.loc is replaced
    # only after the position packet has been acknowledged. Wait for both fresh packets.
    def position(origin):
        for viewer, target in ((owner, origin), (visitor, origin + 1)):
            spawn = viewer.loc
            send(f"tp {viewer.name} {target} 4 {target}")
            viewer.wait(lambda: viewer.loc is not spawn and abs(viewer.loc[0] - target) < 1
                        and abs(viewer.loc[2] - target) < 1, f"{viewer.name} teleport")

    position(0)

    for prefix, expected in [("/claimk", ["/claimkit"]), ("/claim k", ["kit"]), ("/claimkit ForgeO", [])]:
        actual = visitor.complete(prefix)
        if actual != expected:
            raise AssertionError(f"Tab {prefix!r} returned {actual}, expected {expected}")

    def command(line, reply, player=owner):
        count = len(player.chats)
        player.chat("/" + line)
        player.wait_chat(reply, since=count)

    def chest(allowed):
        count = len(visitor.opened)
        visitor.click(2, 4, 0)
        if allowed:
            visitor.wait(lambda: len(visitor.opened) > count, "container access")
            visitor.send(0x0d, visitor.opened[-1][:1])
        else:
            # The reply to a later packet is a processing barrier for the interaction.
            before = len(visitor.chats)
            visitor.chat("/claim blocks")
            visitor.wait_chat("Remaining", since=before)
            if len(visitor.opened) != count:
                raise AssertionError("Untrusted player opened chest")

    def probe(phase):
        send("gp3dprobe " + phase)
        wait("GP3D probe passed " + phase)

    def open_double():
        count = len(visitor.opened)
        visitor.click(4, 4, 3)
        visitor.wait(lambda: len(visitor.opened) > count, "double chest access")
        return visitor.opened[-1][:1]

    def shift(window, slot, amount, phase):
        # Protocol 5 shift-click, retaining the original window ID across permission changes.
        body = struct.pack(">hbhbhbhh", slot, 0, slot + 1, 1, 264, amount, 0, -1)
        visitor.send(0x0e, window + body)
        before = len(visitor.chats)
        visitor.chat("/claim blocks")
        visitor.wait_chat("Remaining", since=before)
        probe(phase)

    glowstone, gold = b"\x59\x00", b"\x29\x00"

    def rectangle(left, right, front, back):
        expected = {}
        for x, inside_x in ((left, left + 1), (right, right - 1)):
            for z, inside_z in ((front, front + 1), (back, back - 1)):
                expected[x, 3, z] = glowstone
                expected[inside_x, 3, z] = gold
                expected[x, 3, inside_z] = gold
        return expected

    def outline(viewer, since, expected):
        def markers():
            return [(pos, block) for pos, block in viewer.blocks[since:] if block in (glowstone, gold)]

        viewer.wait(lambda: len(markers()) >= len(expected), f"{len(expected)} outline positions")
        # A later chat packet brackets the whole preview, including any unwanted mid-edge blocks.
        messages = len(viewer.chats)
        send(f"tell {viewer.name} previewComplete")
        viewer.wait_chat("previewComplete", since=messages)
        actual = markers()
        if len(actual) != len(expected) or dict(actual) != expected:
            raise AssertionError(f"Unexpected preview markers: {actual}")

    if vanilla:
        if not restart:
            send("setblock 2 4 0 minecraft:chest")
            command("claim create 3", "Created claim #0")
            command("claimkit", "You received your claim kit.")
        command("claim kit", "You can claim another kit in ")
        command("claim show", "Claim #0 (49)")
        command("claim blocks", "Remaining")  # finish the command preview before using the stick
        owner.send(0x09, struct.pack(">h", 1))  # second hotbar slot in the default kit
        before, messages = len(owner.blocks), len(owner.chats)
        owner.click(0, 3, 1, 280)
        owner.wait_chat("Claim #0 (49)", since=messages)
        outline(owner, before, rectangle(-3, 3, -3, 3))
        if restart:
            chest(True)
            command("untrust ForgeVisitor", "Updated")
            chest(False)
        else:
            chest(False)
            command("containertrust ForgeVisitor", "Updated")
            chest(True)
        if any(block in (glowstone, gold) for _, block in visitor.blocks):
            raise AssertionError("FML visitor received private vanilla markers")
        print("Verified vanilla claim, kit cooldown, stick and FML chest "
              + ("trust persistence and revocation" if restart else "denial and grant"), flush=True)
        return

    if restart:
        # Both updates were still in the chunk queue after the last resize. No
        # machine is armed on this boot, so both callbacks must come from disk.
        wait("GP3D queued callback ran")
        wait("GP3D queued callback ran")
        for queue in ("saved", "live"):
            send("gp3dprobe completed " + queue)
            wait("GP3D probe passed completed")
        print("Verified restored callbacks and saved outcomes after both claim edits", flush=True)
        if visitor.complete("/claim too") != ["tools"] or visitor.complete("/getto") != ["/gettools"]:
            raise AssertionError("Missing kit aliases in Forge tab completion after restart")
        for label in ("claimkit", "claim tools", "gettools"):
            command(label, "You can claim another kit in ", visitor)
        print("Verified kit cooldown across restart and both custom aliases", flush=True)
        probe("persisted")
        probe("reloadRails")
        command("claim show", "Claim #0 (81)")
        chest(True)
        probe("window")
        window = open_double()
        shift(window, 27, 3, "trusted")
        command("untrust ForgeVisitor", "Updated")
        shift(window, 28, 5, "revoked")
        chest(False)
        command("abandonclaim", "Updated")
        command("claim show", "No claim")
        probe("released")
        window = open_double()
        shift(window, 28, 5, "wilderness")
        command("claim 3", "Created claim")
        shift(window, 29, 7, "split")
        command("claim abandon", "Updated")
        for kind, args in (("3d", "3d 2 3"), ("shape", "shape 40,40 46,40 46,42 42,42 42,46 40,46")):
            if kind == "shape":
                position(40)  # Flat terrain outside the saved machine fixtures.
            command("claim " + args, "Created claim")
            before = len(visitor.blocks)
            visitor.chat("/claim show")
            if kind == "3d":
                # Upper and lower loops plus the four corners between them.
                expected = {(x, y, z): glowstone for x in range(-2, 3) for y in range(4, 7) for z in range(-2, 3)
                            if max(abs(x), abs(z)) == 2 and (y != 5 or abs(x) == abs(z))}
            else:
                corners = [(40, 40), (46, 40), (46, 42), (42, 42), (42, 46), (40, 46)]
                # Both ends of each two-block edge share the same gold marker.
                nibs = [(41, 40), (45, 40), (46, 41), (45, 42), (43, 42),
                        (42, 43), (42, 45), (41, 46), (40, 45), (40, 41)]
                expected = {(x, 3, z): glowstone for x, z in corners}
                expected.update({(x, 3, z): gold for x, z in nibs})
            outline(visitor, before, expected)
            print(f"Verified {kind} preview after restart", flush=True)
            send("gp3dprobe " + kind)
            if kind == "3d":
                wait("GP3D hopper and minecart pulls passed")
            wait("GP3D probe passed " + kind)
            command("claim abandon", "Updated")
        return

    command("gp3d blocks", "commands.generic.notFound")
    command("aclaim create 3", "lack permission")
    command("claimkit extra extra", "Usage: /claim kit", visitor)
    command("claim kit", "You received your claim kit.", visitor)
    command("claimkit", "You can claim another kit in ", visitor)
    probe("kit")
    command("claim help", "/claim create [radius]")
    command("claim create 3", "Created claim #0")
    command("claimslist", "(-3, -3) 49")
    # Protocol 5 look packet. Yaw -90 faces east, so only the positive X edge moves.
    owner.send(0x05, struct.pack(">ff?", -90.0, 0.0, True))
    command("extendclaim 1", "Updated")
    before = len(owner.blocks)
    command("claim show", "Claim #0 (56)")
    outline(owner, before, rectangle(-3, 4, -3, 3))
    command("claim resize 4", "Updated")
    print("Verified obsolete command rejection and east-facing extension", flush=True)
    probe("ignition boundary")
    probe("lightning")
    wait("GP3D lightning checks passed")
    probe("terrain")
    # A raised stone, a source block and tall grass exercise three surface rules.
    expected = rectangle(-4, 4, -4, 4)
    expected[-4, 4, -4] = expected.pop((-4, 3, -4))
    original = {pos: b"\x02\x00" for pos in expected}
    original[-4, 4, -4] = b"\x01\x00"
    original[4, 3, -4] = b"\x09\x00"

    before = len(owner.blocks)
    command("claim show", "Claim #0 (81)")
    outline(owner, before, expected)
    probe("outline")
    # A second preview should restore the previous blocks before replacing them.
    before = len(owner.blocks)
    messages = len(owner.chats)
    owner.click(0, 3, 1, 280)
    owner.wait_chat("Claim #0 (81)", since=messages)
    outline(owner, before, expected)
    probe("outline")
    packets = owner.blocks[before:]
    first = next(i for i, (_, block) in enumerate(packets) if block in (glowstone, gold))
    if not set(original.items()).issubset(packets[:first]):
        raise AssertionError("Previous preview remained active when using the stick")
    before = len(owner.blocks)
    try:
        owner.wait(lambda: set(original.items()).issubset(owner.blocks[before:]), "outline expiry", timeout=15)
    except AssertionError as failure:
        missing = set(original.items()).difference(owner.blocks[before:])
        raise AssertionError(f"Did not restore {missing}, got {owner.blocks[before:]}") from failure
    messages = len(visitor.chats)
    visitor.chat("/claim blocks")
    visitor.wait_chat("Remaining", since=messages)
    probe("outline")
    if any(block in (glowstone, gold) for _, block in visitor.blocks):
        raise AssertionError("Other player saw a private marker")
    print("Verified four private glowstone corners and eight gold markers, stick replacement and timed restoration", flush=True)
    send("gp3dprobe pvp")
    wait("GP3D probe passed pvp")
    command("claimpvp", "Updated")
    send("gp3dprobe")
    wait("GP3D hopper pushes and mixed pickups passed")
    wait("GP3D event and world probes passed")
    for allowed in ("false", "true"):
        wait("GP3D cached wrapper, overridden inventory and cart checks passed, allowed=" + allowed)
    wait("GP3D retained double chest and moving cart passed")
    wait("GP3D chunk and cached inventory passed, tile tick: false true false true")
    wait("GP3D deferred block and chest checks passed")
    send("gp3dprobe persisted")
    wait("GP3D probe passed persisted")
    chest(False)
    # The second player's 3D claim supplies a persisted floor above the rails.
    probe("platform")
    send("tp ForgeVisitor 23 6 7")
    visitor.wait(lambda: visitor.loc[0] == 23.5, "rail teleport")
    command("claim 3d 2 5", "Created claim #", visitor)
    command("claim sub 1 2", "Created claim #", visitor)
    command("restrictsubclaim", "Updated", visitor)
    command("claim abandon", "Updated", visitor)
    print("Verified non-operator admin denial and 3D subdivision restriction", flush=True)
    send("tp ForgeVisitor 1 4 1")
    visitor.wait(lambda: visitor.loc[0] == 1.5, "return from rail test")
    probe("rails")
    wait("GP3D moving hopper rail pickups passed")
    command("accesstrust ForgeVisitor", "Updated")
    chest(False)
    command("claim untrust ForgeVisitor", "Updated")
    command("trust ForgeVisitor", "Updated")
    probe("ignition trusted")
    chest(True)
    command("untrust ForgeVisitor", "Updated")
    chest(False)
    command("containertrust ForgeVisitor", "Updated")
    probe("ignition container")
    command("trustlist", "container - ForgeVisitor")
    chest(True)
    print("Verified access, build and container trust shortcuts against the chest", flush=True)


def staff_checks(clients, port, send, wait, restart):
    """Exercise temporary staff access independently of the two rail and trust clients."""
    def connect(name):
        player = FmlClient(name, port)
        clients.append(player)
        move(player)
        return player

    def move(player):
        spawn = player.loc
        send(f"tp {player.name} 64 4 64")
        player.wait(lambda: player.loc is not spawn and player.loc[0] == 64.5, "staff test area")

    def reconnect(player):
        disconnect_fml(player, send, wait)
        clients.remove(player)
        return connect(player.name)

    def command(player, line, reply):
        # A burst of staff commands can trigger the 1.7.10 spam kick as soon as we de-op.
        time.sleep(.3)
        messages = len(player.chats)
        player.chat("/" + line)
        player.wait_chat(reply, since=messages)

    def probe(phase):
        send("gp3dprobe staff " + phase)
        wait("GP3D probe passed staff")

    def shift(slot, count):
        body = struct.pack(">hbhbhbhh", slot, 0, slot + 1, 1, 264, count, 0, -1)
        staff.send(0x0e, window + body)
        command(staff, "claim blocks", "Remaining")

    member = connect("ForgeMember")
    if restart:
        command(member, "claimslist", "(28, 28) 81")
        command(member, "claim blocks", "Remaining claim blocks: 56")
        send("tp ForgeMember 32 4 32")
        member.wait(lambda: member.loc[0] == 32.5, "transferred claim")
        command(member, "abandonclaim", "Updated")
        command(member, "claim blocks", "Remaining claim blocks: 137")
        print("Verified transferred claim ownership, staff balance and full refund after restart", flush=True)
        return
    staff = connect("ForgeStaff")
    command(member, "claim 3", "Created claim")
    command(member, "claim pvp", "Updated")
    probe("seed")
    staff.dig(65, 4, 65)
    for line in ("claimslist ForgeMember", "adminclaimslist", "adjustbonusclaimblocks ForgeMember 9",
                 "setaccruedclaimblocks ForgeMember 130", "deleteclaim", "ignoreclaims", "aclaim ignore"):
        command(staff, line, "lack permission")
    command(member, "claim blocks", "Remaining claim blocks: 51")
    probe("member")

    staff = reconnect(staff)
    send("op ForgeStaff")
    probe("op")
    if staff.complete("/claim kit ForgeM") != ["ForgeMember"]:
        raise AssertionError("Operator did not receive a matching kit recipient")
    command(member, "claimkit ForgeStaff", "lack permission")
    command(staff, "claim kit NobodyOnline", "Use the exact name")
    command(staff, "claimkit ForgeMember", "Gave a claim kit to ForgeMember.")
    command(staff, "claim kit ForgeMember", "Gave a claim kit to ForgeMember.")
    command(staff, "claimslist ForgeMember", "(61, 61) 49")
    command(staff, "adjustbonusclaimblocks ForgeMember 9", "Bonus claim blocks for ForgeMember: 9")
    command(staff, "aclaim blocks bonus ForgeMember -2", "Bonus claim blocks for ForgeMember: 7")
    command(staff, "setaccruedclaimblocks ForgeMember 130", "Accrued claim blocks for ForgeMember: 130")
    command(member, "claim blocks", "Remaining claim blocks: 88")
    command(staff, "ignoreclaims", "Ignoring claims enabled")
    staff.dig(65, 4, 65)
    command(staff, "claim resize 2", "lack permission")
    probe("dig")
    probe("enabled")
    staff.click(66, 4, 64)
    staff.wait(lambda: staff.opened, "temporary staff container access")
    window = staff.opened[-1][:1]
    shift(0, 3)
    probe("taken")
    send("deop ForgeStaff")
    wait("De-opped ForgeStaff")
    if staff.complete("/claimkit ForgeM"):
        raise AssertionError("Kit recipient suggestions survived de-op")
    staff.dig(65, 4, 65)
    shift(1, 5)
    probe("revoked")
    send("op ForgeStaff")
    probe("op")
    command(staff, "aclaim ignore", "Ignoring claims enabled")
    probe("enabled")
    staff = reconnect(staff)
    probe("op")
    command(staff, "ignoreclaims", "Ignoring claims enabled")
    probe("enabled")
    staff.click(66, 4, 64)
    staff.wait(lambda: staff.opened, "staff container after reconnect")
    probe("instant")
    send("op ForgeStaff")
    probe("op")
    command(staff, "ignoreclaims", "Ignoring claims enabled")
    command(staff, "kill", "commands.kill.success")
    spawn = staff.loc
    staff.send(0x16, b"\x00")  # Protocol 5 client status, perform respawn.
    staff.wait(lambda: staff.loc is not spawn, "operator respawn")
    move(staff)
    probe("op")
    command(staff, "deleteclaim", "Deleted claim #")
    command(member, "claim blocks", "Remaining claim blocks: 137")
    command(staff, "aclaim create 2", "Created claim")
    command(staff, "adminclaimslist", "(62, 62) 25")
    command(staff, "aclaim adminlist", "(62, 62) 25")
    command(staff, "aclaim delete", "Deleted claim #")
    print("Verified staff permissions, de-op with stale inventory, re-op, reconnect and respawn", flush=True)
    queued_updates(staff, member, command, send, wait)


def queued_updates(staff, member, command, send, wait):
    # Keep both edits clear of the hopper fixtures whose blocked transfers must
    # remain blocked until the original claim at (0, 0) is abandoned.
    send("tp ForgeStaff 32 4 32")
    staff.wait(lambda: staff.loc[0] == 32.5, "machine test area")
    command(staff, "claim 4", "Created claim")
    for queue, radius in (("live", 3), ("saved", 4)):
        send("gp3dprobe queue " + queue)
        wait("GP3D probe passed queue")
        wait("GP3D machine queued")
        wait("GP3D machine queued")
        command(staff, f"claim resize {radius}", "Updated")
        if queue == "saved":
            command(staff, "transferclaim ForgeMember", "Repeat /transferclaim")
            command(staff, "transferclaim ForgeMember confirm", "Updated")
            send("deop ForgeStaff")
            wait("De-opped ForgeStaff")
            command(staff, "claim resize 3", "lack permission")
            command(member, "claimslist", "(28, 28) 81")
            command(member, "claim blocks", "Remaining claim blocks: 56")
        send("gp3dprobe pending " + queue)
        wait("GP3D probe passed pending")
        if queue == "live":
            wait("GP3D queued callback ran")
            wait("GP3D queued callback ran")
            send("gp3dprobe completed live")
            wait("GP3D probe passed completed")
            print("Verified live callbacks after shrinking claim with two pending ticks", flush=True)


def vanilla_pair(port, clients, send, wait, restart):
    """Keep one FML client in negotiation while the vanilla client enters play."""
    if not restart:
        send("whitelist on")
        wait("Turned on the whitelist", 5)
        try:
            clients.append(Client("NotListed", port, timeout=8))
        except RuntimeError as error:
            if "white-list" not in str(error) and "whitelist" not in str(error):
                raise
        else:
            raise AssertionError("Unlisted player entered the world")
        send("whitelist off")
        wait("Turned off the whitelist", 5)
        print("Verified whitelist denial before vanilla negotiation", flush=True)

    registry = threading.Event()
    release = threading.Event()

    class Visitor(FmlClient):
        def _custom_payload(self, channel, data):
            if channel == "FML|HS" and data == bytes((255, 3)):
                if registry.is_set():
                    raise AssertionError("Repeated FML registry acknowledgement")
                registry.set()
                if not release.wait(18):
                    raise AssertionError("FML registry pause timed out")
            super()._custom_payload(channel, data)

    pending = threading.Event()

    class LastSlot(Client):
        def _plugin_message(self, body):
            # Receiving ServerHello confirms that the initial admission check already passed.
            if b"FML|HS" in body:
                pending.set()

    with ThreadPoolExecutor(max_workers=2) as pool:
        visitor = pool.submit(Visitor, "ForgeVisitor", port, timeout=25)
        try:
            if not registry.wait(5):
                raise AssertionError("Visitor did not reach the FML registry")
            started = time.monotonic()
            clients.append(Client("ForgeOwner", port, timeout=12))
            elapsed = time.monotonic() - started
            if elapsed >= 12:
                raise AssertionError(f"Vanilla login took {elapsed:.2f}s")
            # Stay beyond the fallback window. An FML peer that already sent its mod
            # list must not be promoted just because its acknowledgement is late.
            time.sleep(max(0, 6.5 - elapsed))
            send("list")
            wait("There are 1/2 players online:", 4)
            wait("ForgeOwner", 2)
            if not restart:
                contender = pool.submit(LastSlot, "LastSlot", port, timeout=12)
                if not pending.wait(3):
                    raise AssertionError("Second vanilla client did not reach negotiation")
        finally:
            release.set()
            clients.append(visitor.result())
        if not restart:
            try:
                clients.append(contender.result())
            except EOFError as error:
                if "server is full" not in str(error):
                    raise
            else:
                raise AssertionError("A waiting vanilla login exceeded the player limit")
            print("Verified last slot filled by FML during vanilla wait", flush=True)
    send("list")
    wait("There are 2/2 players online:", 5)
    print(f"Verified vanilla login in {elapsed:.2f}s alongside delayed FML negotiation", flush=True)
    exercise(*clients, send, wait, restart, vanilla=True)


def vanilla_rejection(port, clients, send, wait):
    """The extra fixture mod requires FML negotiation, even with fallback enabled."""
    try:
        clients.append(Client("ForgeOwner", port, timeout=12))
    except EOFError as error:
        if "Forge 1.7.10" not in str(error):
            raise AssertionError("Expected a Forge 1.7.10 disconnect message") from error
    else:
        raise AssertionError("Vanilla client joined with an extra mod installed")
    send("list")
    wait("There are 0/2 players online:", 5)
    clients.append(FmlClient("ForgeVisitor", port))
    send("list")
    wait("There are 1/2 players online:", 5)
    wait("ForgeVisitor", 2)
    print("Verified explicit vanilla rejection and normal FML login with the fixture mod", flush=True)


def run(root, java, port, restart, login_compat=None, *, vanilla=False, extra_mod=False):
    process = subprocess.Popen([java, "-Xmx896m", "-XX:ActiveProcessorCount=2",
                                "-Dlog4j2.formatMsgNoLookups=true", "-jar", "forge.jar", "nogui"],
                               cwd=root, stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                               stderr=subprocess.STDOUT, text=True)
    output = queue.Queue()
    errors = []
    markers = fml_markers(login_compat)
    joins = []
    connections = []

    def read():
        for line in process.stdout:
            print(line.rstrip(), flush=True)
            if vanilla and " joined the game" in line:
                joins.append(line.split(" joined the game", 1)[0].split()[-1])
            if vanilla and "Server side " in line and " connection established" in line:
                connections.append(line.split("Server side ", 1)[1].split()[0])
            for marker in markers:
                if marker in line:
                    markers[marker] += 1
            if any(s in line for s in ("NoSuchFieldError", "NoSuchMethodError", "VerifyError", "AssertionError",
                                       "NoClassDefFoundError", "Exception caught during firing", "Encountered an unexpected",
                                       "FMLIndexedMessageCodec exception", "HandshakeCompletionHandler exception",
                                       "Attempt to double complete", "NetworkDispatcher exception",
                                       "ClosedChannelException", "Broken pipe")):
                errors.append(line)
            output.put(line)
        output.put(None)

    def send(command):
        process.stdin.write(command + "\n")
        process.stdin.flush()

    def wait(marker, timeout=100):
        deadline = time.monotonic() + timeout
        while True:
            line = output.get(timeout=max(0, deadline - time.monotonic()))
            if line is None or errors:
                raise AssertionError(f"Server failed before {marker}: {errors}")
            if marker in line:
                return

    thread = threading.Thread(target=read, daemon=True)
    thread.start()
    clients = []
    try:
        wait("Done (")
        send("list")
        wait("players online")
        check_status(port)
        names = ("ForgeOwner", "ForgeVisitor")
        if vanilla:
            if extra_mod:
                vanilla_rejection(port, clients, send, wait)
            else:
                vanilla_pair(port, clients, send, wait, restart)
        else:
            if login_compat:
                join_fml_pair(port, clients, FmlClient, names)
            else:
                for name in names:
                    clients.append(FmlClient(name, port))
            exercise(*clients, send, wait, restart)
            staff_checks(clients, port, send, wait, restart)
        while clients:
            disconnect_fml(clients[-1], send, wait)
            clients.pop()
        if vanilla:
            send("list")
            wait("There are 0/2 players online:", 5)
    finally:
        for client in clients:
            client.close()
        if process.poll() is None:
            try:
                send("stop")
                process.wait(timeout=40)
            finally:
                if process.poll() is None:
                    process.kill()
                    process.wait()
        thread.join(5)
    if process.returncode or errors:
        raise AssertionError(f"Forge exit {process.returncode}: {errors}")
    verify_fml_markers(markers)
    if vanilla and sorted(joins) != (["ForgeVisitor"] if extra_mod else sorted(names)):
        raise AssertionError(f"Unexpected or duplicate joins: {joins}")
    if vanilla and connections != (["modded"] if extra_mod else ["vanilla", "modded"]):
        raise AssertionError(f"Unexpected connection types: {connections}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for arg in ("java", "plugin", "fixture", "eula"):
        parser.add_argument(arg)
    parser.add_argument("--offline", action="store_true")
    parser.add_argument("--login-compat", help="Load the experimental FML companion and synchronize player logins")
    parser.add_argument("--vanilla-login", action="store_true",
                        help="Test opt-in vanilla access, restart and refusal with an extra mod (offline only)")
    args = parser.parse_args()
    if args.vanilla_login and not args.login_compat:
        parser.error("--vanilla-login requires --login-compat")
    java, plugin, fixture, eula = args.java, args.plugin, args.fixture, args.eula
    if "eula=true" not in Path(eula).read_text().splitlines():
        raise RuntimeError("Supply the EULA file from your existing server")
    with tempfile.TemporaryDirectory(prefix="forge-", dir="build") as tmp:
        root = Path(tmp)
        dependencies(root, args.offline or args.vanilla_login)
        shutil.copyfile("build/toolchain/forge.jar", root / "forge.jar")
        shutil.copyfile("build/toolchain/minecraft.jar", root / "minecraft_server.1.7.10.jar")
        (root / "mods").mkdir()
        if args.login_compat:
            shutil.copy(args.login_compat, root / "mods")
        shutil.copy(plugin, root / "mods")
        if not args.vanilla_login:
            shutil.copy(fixture, root / "mods")
        shutil.copyfile(eula, root / "eula.txt")
        with socket.socket() as sock:
            sock.bind(("127.0.0.1", 0))
            port = sock.getsockname()[1]
        (root / "server.properties").write_text(
            f"server-ip=127.0.0.1\nserver-port={port}\nlevel-type=FLAT\nallow-flight=true\n"
            "view-distance=3\nspawn-protection=0\nonline-mode=false\ngenerate-structures=false\ngamemode=1\n")
        if args.vanilla_login:
            with (root / "server.properties").open("a") as properties:
                properties.write("max-players=2\n")
            marker = root / "config/gp3d-allow-vanilla-1.7.10"
            marker.parent.mkdir(parents=True)
            marker.touch()
            for restart in (False, True):
                run(root, java, port, restart, args.login_compat, vanilla=True)
            shutil.copy(fixture, root / "mods")
            run(root, java, port, True, args.login_compat, vanilla=True, extra_mod=True)
            print("PASS Forge 1614 opt-in vanilla and FML logins, protection, restart and modded refusal.")
            return
        run(root, java, port, False, args.login_compat)
        with (root / "config/GriefPrevention3D/alias.yml").open("x") as aliases:
            aliases.write("subcommands:\n  claim:\n    kit:\n      commands: [kit, tools]\n      standalone: [gettools]\n")
        run(root, java, port, True, args.login_compat)
        print("Forge 1614 two-player, modded automation and restart checks passed.")


if __name__ == "__main__":
    main()
