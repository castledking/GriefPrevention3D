"""Forge 1614 integration test. Isolated, local-only and never installs into an existing server."""
import argparse
from concurrent.futures import ThreadPoolExecutor
import hashlib
import queue
import re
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

# Protocol 5 component styles are flattened to legacy codes for these comparisons.
CREATED = "§aClaim created! Use /trust to share it with friends."
ABANDONED = "§aClaim abandoned."
NO_PERMISSION = "§cYou don't have permission to do that."
REMAINING = "§eYou may claim up to "
KIT_RECEIVED = "§aYou received your claim kit."
CONTAINER_GRANT = "§aGranted ForgeVisitor permission to access containers and animals in this claim."
REVOKED = "§aRevoked ForgeVisitor's access to this claim."
NO_MANAGE = "§cYou don't have ForgeOwner's permission to manage permissions here."


def trust_list(granted=None):
    rows = ["§bExplicit permissions here:"]
    for color, level in (("6", "manage"), ("e", "build"), ("a", "container"), ("9", "access")):
        rows.append(f"§{color}>" + ("ForgeVisitor " if level == granted else ""))
    return (*rows, "§6Manage §eBuild §aContainers §9Access")


def claim_list(x, z, area, *, accrued=100, bonus=0):
    total = accrued + bonus
    return (f"§e{accrued} blocks from play + {bonus} bonus = {total} total.", "§eClaims:",
            f"§eworld: x{x}, z{z}(-{area} blocks)", f"§e = {total - area} blocks left to spend")


def expect_command(player, line, reply):
    """Strings match a snippet. Tuples check every Paper row, including colors and spacing."""
    start = len(player.chats)
    player.chat("/" + line)
    if isinstance(reply, str):
        player.wait_chat(reply, since=start)
        return
    player.wait_chat(reply[-1], since=start)
    actual = tuple(player.chats[start:])
    if actual != reply:
        raise AssertionError(f"/{line}: expected {reply!r}, got {actual!r}")
    for component in player.chat_components[start:start + len(reply)]:
        if "§" in str(component):
            raise AssertionError(f"/{line}: raw color codes lose styling on wrap: {component!r}")


def finish_session(player, send, wait):
    # The disconnect drains all chat packets, including extra lines after a successful command.
    disconnect_fml(player, send, wait)
    for line in player.chats:
        plain = re.sub(r"§[0-9a-fk-or]", "", line, flags=re.I)
        if re.search(r"#\s*\d+|\b(?:claim|subclaim|subdivision|id)\s*(?:id)?\s*[:=]?\s*\d+\b"
                     r"|^\s*\d+\s+world\b", plain, re.I):
            raise AssertionError(f"Claim ID in {player.name}'s chat: {line!r}")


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


def shovel_tools(owner, visitor, send, wait, restart):
    corners = ((-3, -3), (3, -3), (3, 0), (0, 0), (0, 3), (-3, 3))

    def tp(player, x, z, y=4):
        prev = player.loc
        send(f"tp {player.name} {x} {y} {z}")
        player.wait(lambda: player.loc is not prev and abs(player.loc[0] - x) < 1
                    and abs(player.loc[1] - y) < 1 and abs(player.loc[2] - z) < 1, f"{player.name} teleport")

    def slot(value):
        owner.send(9, struct.pack(">h", value))

    def look(yaw, pitch):
        owner.send(5, struct.pack(">ff?", yaw, pitch, True))

    def click(x, y, z, text):
        start = len(owner.chats)
        owner.click(x, y, z, 256 if restart else 284)
        owner.wait_chat(text, since=start)

    def air(item, text):
        start = len(owner.chats)
        owner.send(8, struct.pack(">iBiBhBhhBBB", -1, 255, -1, 255, item, 1, 0, -1, 0, 0, 0))
        owner.wait_chat(text, since=start)

    def chest(x, y, z, allowed, *, keep_open=False):
        count = len(visitor.opened)
        visitor.click(x, y, z)
        if allowed:
            visitor.wait(lambda: len(visitor.opened) == count + 1, f"trusted chest {x, y, z}")
            if keep_open:
                return visitor.opened[-1][0]
            visitor.send(0x0d, visitor.opened[-1][:1])
        else:
            visitor.complete("/claimk")
            if len(visitor.opened) != count:
                raise AssertionError(f"Unexpected chest access {x, y, z}")

    def scroll(command):
        look(0, -90)
        expect_command(owner, command, "Scroll resize:")
        start = len(owner.chats)
        owner.send(9, struct.pack(">h", 8))
        owner.wait_chat("(Y 3–7)", since=start)

    tp(visitor, 0, 0)
    if restart:
        tp(owner, -1, -1)
        chest(-2, 4, 0, True)
        chest(2, 4, 2, False)
        chest(-2, 7, -1, True)
        chest(0, 8, -2, False)
        expect_command(owner, "untrust ForgeVisitor", REVOKED)
        chest(-2, 7, -1, False)
        print("Verified persisted height, notch, trust and revocation", flush=True)

        # Use the changed tool names after restart and draw the same shape above the first.
        send("clear ForgeOwner")
        wait("Cleared the inventory of ForgeOwner")
        expect_command(owner, "claimkit", KIT_RECEIVED)
        slot(1)
        time.sleep(.15)
        look(0, 90)
        air(345, "claimed by ForgeOwner.")
        slot(0)
        tp(owner, -1, -1, 10)
        tp(visitor, 0, 0, 10)
        for x, z in corners:
            send(f"setblock {x} 11 {z} minecraft:stone")
        send("setblock -1 9 0 minecraft:stone")
        for root in ("3dshapedsubdivideclaims", "claim mode 3dshaped"):
            expect_command(owner, root, "3D shaped subdivision mode.")
        for x, z in corners:
            click(x, 11, z, "Corner set.")
        click(-3, 11, -3, "Outline closed at Y=11")
        click(-1, 9, 0, "Shaped subdivision created.")
        send("setblock -2 9 0 minecraft:chest")
        send("setblock 2 10 2 minecraft:chest")
        expect_command(owner, "containertrust ForgeVisitor", CONTAINER_GRANT)
        chest(-2, 9, 0, True)
        chest(2, 10, 2, False)
        chest(0, 8, -2, False)
        chest(-2, 7, -1, False)
        print("Verified custom tools, downward shape, separate room trust and gap", flush=True)

        # Face the very same corner from the north and west. Only the facing wall should move.
        send("setblock -3 9 -2 minecraft:chest")
        send("setblock -1 9 -3 minecraft:chest")

        def wall(x, z, yaw, moved):
            tp(owner, x, z, 9)
            look(yaw, 0)
            expect_command(owner, "sr", "Scroll resize:")
            start = len(owner.chats)
            before = len(owner.blocks)
            slot(8)
            owner.wait_chat("(Y 9–11)", since=start)
            if (moved, b"\x59\x00") not in owner.blocks[before:]:
                raise AssertionError(f"Expected corner at {moved} when aiming from {x, z}")

        wall(-3, -5, 0, (-3, 11, -2))
        expect_command(owner, "sr cancel", "Scroll resize cancelled.")
        chest(-1, 9, -3, True)
        window = chest(-3, 9, -2, True, keep_open=True)
        wall(-5, -3, -90, (-2, 11, -3))
        visitor.complete("/claimk")
        if window in visitor.closed_windows:
            raise AssertionError("Preview closed an authorized window before confirmation")
        click(-3, 11, -3, "Claim resized.")
        visitor.wait(lambda: window in visitor.closed_windows, "closed window on removed column")
        chest(-3, 9, -2, False)
        chest(-1, 9, -3, True)
        print("Verified corner direction, unchanged preview access and immediate window closure", flush=True)

        # The configured iron shovel creates a 5³ lower floor. The visitor owns the floor above it.
        tp(owner, 32, 0)
        tp(visitor, 32, 0, 8)
        send("setblock 34 7 2 minecraft:stone")
        send("setblock 33 7 0 minecraft:chest")
        send("setblock 31 8 0 minecraft:chest")
        time.sleep(1.1)
        expect_command(owner, "3dc", "3D basic claims mode active.")
        click(30, 3, -2, "3D claim corner set.")
        click(34, 7, 2, CREATED)
        expect_command(visitor, "claim create 5 5 4", "3D claims must be at least 5")
        expect_command(visitor, "claim create 5 5 5", CREATED)
        expect_command(visitor, "claim blocks", "175 more blocks")
        chest(33, 7, 0, False)
        chest(31, 8, 0, True)
        expect_command(owner, "claim extend up 1", "overlap")
        print("Verified independently owned player floors and shared X/Z chest boundaries", flush=True)
        return

    tp(owner, 0, 0)
    expect_command(owner, "claimkit", KIT_RECEIVED)
    owner.wait_chat("Shovel returned to basic claims mode.")
    expect_command(visitor, "claim mode basic3d", "3D player claims are disabled")
    expect_command(visitor, "sr", "Hold your claim tool")
    expect_command(visitor, "3dac", NO_PERMISSION)
    expect_command(owner, "bc", "Returned to basic")
    click(0, 3, 1, "Claim corner set!")
    slot(1)
    slot(0)
    before = len(owner.blocks)
    click(-3, 3, -3, "Claim corner set!")
    # Use completion packets as barriers without consuming the 1.7.10 chat budget.
    owner.complete("/claimk")
    owner.wait(lambda: owner.blocks[before:].count(((-3, 3, -3), b"\x59\x00")) >= 2,
               "corner after vanilla block correction")
    corner = [block for pos, block in owner.blocks[before:] if pos == (-3, 3, -3)]
    if not corner or corner[-1] != b"\x59\x00":
        raise AssertionError(f"Clicked corner was overwritten: {corner!r}")
    # The ground at (5,3,5) is outside direct block reach. The server must use the look ray.
    look(-45, 16.7)
    time.sleep(.15)
    air(284, "at least 100 total claim blocks")
    look(-45, 14.0)
    air(284, CREATED)
    expect_command(owner, "claimslist", claim_list(-3, -3, 100, accrued=200))
    click(-3, 3, -3, "Resizing claim.")
    look(135, 20.5)
    time.sleep(.15)
    air(284, "Claim resized.")
    expect_command(owner, "claimslist", claim_list(-4, -4, 121, accrued=200))
    slot(1)
    time.sleep(.15)
    air(280, "claimed by ForgeOwner.")
    owner.send(0x0b, struct.pack(">iBi", 0, 1, 0))  # start sneaking
    look(0, -90)
    air(280, "Found 1 land claims.")
    owner.send(0x0b, struct.pack(">iBi", 0, 2, 0))
    slot(0)
    print("Verified slot cancellation, far shovel create and resize, stick and nearby claims", flush=True)
    expect_command(owner, "3dssc", "3D shaped subdivision mode.")
    for x, z in corners:
        click(x, 3, z, "Corner set.")
    click(-3, 3, -3, "Outline closed at Y=3")
    send("setblock 3 6 0 minecraft:stone")
    owner.complete("/claimk")
    click(3, 6, 0, "Shaped subdivision created.")
    tp(owner, -1, -1)
    for x, y, z in ((-2, 4, 0), (2, 4, 2), (-2, 7, -1), (0, 8, -2)):
        send(f"setblock {x} {y} {z} minecraft:chest")
    expect_command(owner, "containertrust ForgeVisitor", CONTAINER_GRANT)
    chest(-2, 4, 0, True)
    chest(2, 4, 2, False)
    chest(-2, 7, -1, False)
    before = len(owner.blocks)
    scroll("claim sr")
    if ((-3, 7, -3), b"\x59\x00") not in owner.blocks[before:]:
        raise AssertionError("No raised preview on the selected corner")
    chest(-2, 7, -1, False)
    start = len(owner.chats)
    before = len(owner.blocks)
    owner.dig(-1, 3, -1)
    owner.wait_chat("Scroll resize cancelled.", since=start)
    if ((-3, 7, -3), b"\x00\x00") not in owner.blocks[before:]:
        raise AssertionError("Cancelled preview failed to restore air")
    chest(-2, 7, -1, False)
    scroll("scrollresize")
    start = len(owner.chats)
    owner.dig(0, 0, 0, status=4)  # Q cancels the edit and preserves the shovel.
    owner.wait_chat("Scroll resize cancelled.", since=start)
    scroll("sr")
    click(-1, 3, -1, "Claim resized.")
    chest(-2, 7, -1, True)
    chest(0, 8, -2, False)
    chest(2, 4, 2, False)
    if any(block in (b"\x59\x00", b"\x29\x00") for _, block in visitor.blocks):
        raise AssertionError("Visitor saw the owner's markers")
    print("Verified 3D shaped subdivision, private scroll preview, cancel and apply", flush=True)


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
    cooldown = "§dNext kit in " if restart else "§cYou can claim another kit in "
    claim_info = "§6Owner: ForgeOwner" if restart else "§bThat block has been claimed by ForgeOwner."
    chest_denial = "§eChest protected by ForgeOwner" if restart else "§cYou don't have ForgeOwner's permission to use that."

    for prefix, expected in [("/claimk", ["/claimkit"]), ("/claim k", ["kit"]), ("/claimkit ForgeO", [])]:
        actual = visitor.complete(prefix)
        if actual != expected:
            raise AssertionError(f"Tab {prefix!r} returned {actual}, expected {expected}")

    def command(line, reply, player=owner):
        expect_command(player, line, reply)

    def chest(allowed, *, check_message=False):
        count = len(visitor.opened)
        if check_message:
            # Earlier machine and combat probes may have triggered the half-second denial throttle.
            time.sleep(.55)
        messages = len(visitor.chats)
        visitor.click(2, 4, 0)
        if allowed:
            visitor.wait(lambda: len(visitor.opened) > count, "container access")
            visitor.send(0x0d, visitor.opened[-1][:1])
        else:
            # The reply to a later packet is a processing barrier for the interaction.
            if check_message:
                visitor.click(2, 4, 0)
            before = len(visitor.chats)
            visitor.chat("/claim blocks")
            visitor.wait_chat(REMAINING, since=before)
            if len(visitor.opened) != count:
                raise AssertionError("Untrusted player opened chest")
            if check_message and visitor.chats[messages:].count(chest_denial) != 1:
                raise AssertionError(f"Expected one localized chest denial, got {visitor.chats[messages:]}")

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
        visitor.wait_chat(REMAINING, since=before)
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
            command("claim create 3", CREATED)
            command("claimkit", KIT_RECEIVED)
        command("claim kit", cooldown)
        command("claimslist", claim_list(-3, -3, 49))
        command("trustlist", (NO_MANAGE,), visitor)
        command("claim show", (claim_info,))
        command("claim blocks", REMAINING)  # finish the command preview before using the stick
        owner.send(0x09, struct.pack(">h", 1))  # second hotbar slot in the default kit
        before, messages = len(owner.blocks), len(owner.chats)
        owner.click(0, 3, 1, 280)
        owner.wait_chat(claim_info, since=messages)
        owner.wait_chat("§b  7x7=49", since=messages)
        outline(owner, before, rectangle(-3, 3, -3, 3))
        if restart:
            chest(True)
            command("trustlist", trust_list("container"))
            command("untrust ForgeVisitor", REVOKED)
            command("trustlist", trust_list())
            chest(False, check_message=True)
        else:
            chest(False, check_message=True)
            command("containertrust ForgeVisitor", CONTAINER_GRANT)
            command("trustlist", trust_list("container"))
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
        probe("randomPersisted")
        if visitor.complete("/claim too") != ["tools"] or visitor.complete("/getto") != ["/gettools"]:
            raise AssertionError("Missing kit aliases in Forge tab completion after restart")
        for label in ("claimkit", "claim tools", "gettools"):
            command(label, cooldown, visitor)
        print("Verified kit cooldown across restart and both custom aliases", flush=True)
        probe("loadDistantChest")
        wait("GP3D machine loaded saved chest and retained claim protection")
        probe("persisted")
        probe("reloadRails")
        command("claimslist", claim_list(-4, -4, 81))
        command("trustlist", trust_list("container"))
        command("claim show", (claim_info,))
        messages = len(owner.chats)
        owner.click(0, 3, 1, 280)
        owner.wait_chat(claim_info, since=messages)
        owner.wait_chat("§b  9x9=81", since=messages)
        chest(True)
        probe("window")
        window = open_double()
        shift(window, 27, 3, "trusted")
        command("untrust ForgeVisitor", REVOKED)
        shift(window, 28, 5, "revoked")
        chest(False, check_message=True)
        command("abandonclaim", ABANDONED)
        command("claim show", ("§bNo one has claimed this block.",))
        command("trustlist", ("§cStand inside the claim you're curious about.",), visitor)
        probe("released")
        window = open_double()
        shift(window, 28, 5, "wilderness")
        command("claim 3", CREATED)
        shift(window, 29, 7, "split")
        command("claim abandon", ABANDONED)
        for kind, args in (("3d", "3d 2 3"), ("shape", "shape 40,40 46,40 46,42 42,42 42,46 40,46")):
            if kind == "shape":
                position(40)  # Flat terrain outside the saved machine fixtures.
            command("claim " + args, CREATED)
            before = len(visitor.blocks)
            command("claim show", (claim_info,), visitor)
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
            probe("splash " + kind)
            send("gp3dprobe " + kind)
            if kind == "3d":
                wait("GP3D hopper and minecart pulls passed")
            wait("GP3D probe passed " + kind)
            command("claim abandon", ABANDONED)
        return

    command("gp3d blocks", "commands.generic.notFound")
    command("aclaim create 3", NO_PERMISSION)
    command("claimkit extra extra", "§eUsage: /claim kit", visitor)
    command("claim kit", KIT_RECEIVED, visitor)
    command("claimkit", cooldown, visitor)
    probe("kit")
    command("claim help", "§e/claim create [radius]")
    command("claim create 3", CREATED)
    command("claimslist", claim_list(-3, -3, 49))
    command("trustlist", (NO_MANAGE,), visitor)
    # Protocol 5 look packet. Yaw -90 faces east, so only the positive X edge moves.
    owner.send(0x05, struct.pack(">ff?", -90.0, 0.0, True))
    command("extendclaim 1", "§aClaim resized.")
    before = len(owner.blocks)
    command("claim show", (claim_info,))
    outline(owner, before, rectangle(-3, 4, -3, 3))
    command("claim resize 4", "§aClaim resized.")
    print("Verified obsolete command rejection and east-facing extension", flush=True)
    probe("splash boundary")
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
    command("claim show", (claim_info,))
    outline(owner, before, expected)
    probe("outline")
    # A second preview should restore the previous blocks before replacing them.
    before = len(owner.blocks)
    messages = len(owner.chats)
    owner.click(0, 3, 1, 280)
    owner.wait_chat(claim_info, since=messages)
    owner.wait_chat("§b  9x9=81", since=messages)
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
    visitor.wait_chat(REMAINING, since=messages)
    probe("outline")
    if any(block in (glowstone, gold) for _, block in visitor.blocks):
        raise AssertionError("Other player saw a private marker")
    print("Verified four private glowstone corners and eight gold markers, stick replacement and timed restoration", flush=True)
    send("gp3dprobe pvp")
    wait("GP3D probe passed pvp")
    probe("splash pvp")
    command("claimpvp", "§aPvP disabled in this claim.")
    probe("splash safe")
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
    probe("seedDistantChest")
    chest(False, check_message=True)
    # The second player's 3D claim supplies a persisted floor above the rails.
    probe("platform")
    send("tp ForgeVisitor 23 6 7")
    visitor.wait(lambda: visitor.loc[0] == 23.5, "rail teleport")
    command("claim create 5 5 5", CREATED, visitor)
    command("claim sub 1 2", "§aSubdivision created!", visitor)
    command("restrictsubclaim", "§aThis subclaim's permissions will no longer inherit", visitor)
    command("claim abandon", ABANDONED, visitor)
    print("Verified non-operator admin denial and 3D subdivision restriction", flush=True)
    send("tp ForgeVisitor 1 4 1")
    visitor.wait(lambda: visitor.loc[0] == 1.5, "return from rail test")
    probe("rails")
    wait("GP3D moving hopper rail pickups passed")
    command("accesstrust ForgeVisitor", "§aGranted ForgeVisitor permission to use buttons and levers in this claim.")
    command("trustlist", trust_list("access"))
    chest(False)
    command("claim untrust ForgeVisitor", REVOKED)
    command("trust ForgeVisitor", "§aGranted ForgeVisitor permission to build in this claim.")
    command("trustlist", trust_list("build"))
    probe("ignition trusted")
    probe("splash trusted")
    chest(True)
    command("untrust ForgeVisitor", REVOKED)
    chest(False)
    command("containertrust ForgeVisitor", CONTAINER_GRANT)
    probe("ignition container")
    probe("splash container")
    command("trustlist", trust_list("container"))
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
        finish_session(player, send, wait)
        clients.remove(player)
        return connect(player.name)

    def command(player, line, reply):
        # A burst of staff commands can trigger the 1.7.10 spam kick as soon as we de-op.
        time.sleep(.3)
        expect_command(player, line, reply)

    def probe(phase):
        send("gp3dprobe staff " + phase)
        wait("GP3D probe passed staff")

    def shift(slot, count):
        body = struct.pack(">hbhbhbhh", slot, 0, slot + 1, 1, 264, count, 0, -1)
        staff.send(0x0e, window + body)
        command(staff, "claim blocks", REMAINING)

    member = connect("ForgeMember")
    if restart:
        command(member, "claimslist", claim_list(28, 28, 81, accrued=130, bonus=7))
        command(member, "claim blocks", REMAINING + "56 more blocks.")
        send("tp ForgeMember 32 4 32")
        member.wait(lambda: member.loc[0] == 32.5, "transferred claim")
        command(member, "abandonclaim", ABANDONED)
        command(member, "claimslist", ("§e130 blocks from play + 7 bonus = 137 total.",))
        command(member, "claim blocks", REMAINING + "137 more blocks.")
        print("Verified transferred claim ownership, staff balance and full refund after restart", flush=True)
        return
    staff = connect("ForgeStaff")
    command(member, "claim 3", CREATED)
    command(member, "claim pvp", "§aPvP disabled in this claim.")
    probe("seed")
    messages = len(staff.chats)
    staff.dig(65, 4, 65)
    staff.wait_chat("§cYou don't have ForgeMember's permission to build here.", since=messages)
    for line in ("claimslist ForgeMember", "adminclaimslist", "adjustbonusclaimblocks ForgeMember 9",
                 "setaccruedclaimblocks ForgeMember 130", "deleteclaim", "ignoreclaims", "aclaim ignore"):
        command(staff, line, NO_PERMISSION)
    command(member, "claim blocks", REMAINING + "51 more blocks.")
    probe("member")

    staff = reconnect(staff)
    send("op ForgeStaff")
    probe("op")
    if staff.complete("/claim kit ForgeM") != ["ForgeMember"]:
        raise AssertionError("Operator did not receive a matching kit recipient")
    command(member, "claimkit ForgeStaff", NO_PERMISSION)
    command(staff, "claim kit NobodyOnline", "§cUse the exact name")
    for label in ("claimkit", "claim kit"):
        messages = len(member.chats)
        command(staff, label + " ForgeMember", "§aGave a claim kit to ForgeMember.")
        member.wait_chat(KIT_RECEIVED, since=messages)
    command(staff, "claimslist ForgeMember", claim_list(61, 61, 49))
    command(staff, "adjustbonusclaimblocks ForgeMember 9", "§aAdjusted ForgeMember's bonus claim blocks by 9. New total bonus blocks: 9.")
    command(staff, "aclaim blocks bonus ForgeMember -2", "§aAdjusted ForgeMember's bonus claim blocks by -2. New total bonus blocks: 7.")
    command(staff, "setaccruedclaimblocks ForgeMember 130", "§aUpdated accrued claim blocks.")
    command(member, "claim blocks", REMAINING + "88 more blocks.")
    command(staff, "ignoreclaims", "§aNow ignoring claims.")
    staff.dig(65, 4, 65)
    command(staff, "claim resize 2", NO_PERMISSION)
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
    command(staff, "aclaim ignore", "§aNow ignoring claims.")
    probe("enabled")
    staff = reconnect(staff)
    probe("op")
    command(staff, "ignoreclaims", "§aNow ignoring claims.")
    probe("enabled")
    staff.click(66, 4, 64)
    staff.wait(lambda: staff.opened, "staff container after reconnect")
    probe("instant")
    send("op ForgeStaff")
    probe("op")
    command(staff, "ignoreclaims", "§aNow ignoring claims.")
    command(staff, "kill", "commands.kill.success")
    spawn = staff.loc
    staff.send(0x16, b"\x00")  # Protocol 5 client status, perform respawn.
    staff.wait(lambda: staff.loc is not spawn, "operator respawn")
    move(staff)
    probe("op")
    command(staff, "deleteclaim", "§aClaim deleted.")
    command(member, "claim blocks", REMAINING + "137 more blocks.")
    command(staff, "aclaim create 2", CREATED)
    for label in ("adminclaimslist", "aclaim adminlist"):
        command(staff, label, ("§eClaims:", "§eworld: x62, z62"))
    command(staff, "aclaim delete", "§aClaim deleted.")
    print("Verified staff permissions, de-op with stale inventory, re-op, reconnect and respawn", flush=True)
    queued_updates(staff, member, command, send, wait)


def queued_updates(staff, member, command, send, wait):
    # Keep both edits clear of the hopper fixtures whose blocked transfers must
    # remain blocked until the original claim at (0, 0) is abandoned.
    send("tp ForgeStaff 32 4 32")
    staff.wait(lambda: staff.loc[0] == 32.5, "machine test area")
    command(staff, "claim 4", CREATED)
    for queue, radius in (("live", 3), ("saved", 4)):
        send("gp3dprobe queue " + queue)
        wait("GP3D probe passed queue")
        wait("GP3D machine queued")
        wait("GP3D machine queued")
        command(staff, f"claim resize {radius}", "§aClaim resized.")
        if queue == "saved":
            command(staff, "transferclaim ForgeMember", "§eRepeat /transferclaim")
            command(staff, "transferclaim ForgeMember confirm", "§aClaim transferred.")
            send("deop ForgeStaff")
            wait("De-opped ForgeStaff")
            command(staff, "claim resize 3", NO_PERMISSION)
            command(member, "claimslist", claim_list(28, 28, 81, accrued=130, bonus=7))
            command(member, "claim blocks", REMAINING + "56 more blocks.")
        send("gp3dprobe pending " + queue)
        wait("GP3D probe passed pending")
        if queue == "live":
            wait("GP3D queued callback ran")
            wait("GP3D queued callback ran")
            send("gp3dprobe completed live")
            wait("GP3D probe passed completed")
            print("Verified live callbacks after shrinking claim with two pending ticks", flush=True)
            send("gp3dprobe randomTicks")
            wait("GP3D probe passed randomTicks")
            wait("GP3D random callbacks complete")
            send("gp3dprobe randomResult")
            wait("GP3D probe passed randomResult")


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


def run(root, java, port, restart, login_compat=None, *, vanilla=False, extra_mod=False, tools=False, buildcraft=None):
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
            if any(s in line for s in ("NoSuchFieldError", "NoSuchMethodError", "VerifyError", "AssertionError", "StackOverflowError",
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
        if buildcraft == "seed":
            clients.append(FmlClient(names[0], port))
            owner = clients[0]
            send("tp ForgeOwner 0 4.0 0")
            owner.wait(lambda: owner.loc[0] == owner.loc[2] == 0.5 and abs(owner.loc[1] - 4) < 0.01, "BuildCraft claim position")
            expect_command(owner, "claim 3d 2 5", CREATED)
        elif buildcraft:
            from buildcraft_tanks import check_transfers

            def console(command, marker):
                if command:
                    send(command)
                wait(marker)

            check_transfers(console, restart, edit=True)
        elif vanilla:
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
            if tools:
                shovel_tools(*clients, send, wait, restart)
            else:
                exercise(*clients, send, wait, restart)
                staff_checks(clients, port, send, wait, restart)
        while clients:
            finish_session(clients[-1], send, wait)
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


def check_data(root, *, first_boot=False):
    data = root / "plugins/GriefPreventionData"
    if (root / "config/GriefPrevention3D").exists():
        raise AssertionError("Obsolete Forge datastore still exists")
    if (data / "identity.mode").read_text().strip() != "name":
        raise AssertionError("Unexpected Forge identity mode")
    for name in ("config.yml", "messages.yml", "Lang/messages_en.yml"):
        if not (data / name).is_file():
            raise AssertionError("Missing " + str(data / name))
    if first_boot and not (data / "ClaimData/0.yml").is_file():
        raise AssertionError("Missing original claim")
    if not any((data / "ClaimKitData").iterdir()):
        raise AssertionError("Missing kit receipts")
    return data


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for arg in ("java", "plugin", "fixture", "eula"):
        parser.add_argument(arg)
    parser.add_argument("--offline", action="store_true")
    parser.add_argument("--login-compat", help="Load the experimental FML companion and synchronize player logins")
    parser.add_argument("--vanilla-login", action="store_true",
                        help="Test opt-in vanilla access, restart and refusal with an extra mod (offline only)")
    parser.add_argument("--tools", action="store_true", help="Use shovel and stick tools across a restart")
    parser.add_argument("--buildcraft", type=Path, help="Test the supplied BuildCraft 7.1.27 on a saved 3D claim")
    args = parser.parse_args()
    if args.buildcraft:
        if args.login_compat or args.vanilla_login or args.tools:
            parser.error("Run --buildcraft separately")
        from buildcraft_tanks import check_buildcraft
        check_buildcraft(args.buildcraft)
    if args.tools and args.vanilla_login:
        parser.error("Run --tools and --vanilla-login separately")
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
        if not args.vanilla_login and not args.tools:
            shutil.copy(fixture, root / "mods")
        shutil.copyfile(eula, root / "eula.txt")
        # The boundary and subdivision probes intentionally use tiny claims.
        data = root / "plugins/GriefPreventionData"
        data.mkdir(parents=True)
        (data / "identity.mode").write_text("name\n")
        (data / "config.yml").write_text("GriefPrevention:\n  Claims:\n    MinimumWidth: 1\n"
                                         "    MinimumArea: 1\n    ShapedMinimumArea: 1\n"
                                         "    Allow3DClaims: true\n    Minimum3DClaimSize: 3\n")
        with socket.socket() as sock:
            sock.bind(("127.0.0.1", 0))
            port = sock.getsockname()[1]
        (root / "server.properties").write_text(
            f"server-ip=127.0.0.1\nserver-port={port}\nlevel-type=FLAT\nallow-flight=true\n"
            "view-distance=3\nspawn-protection=0\nonline-mode=false\ngenerate-structures=false\ngamemode=1\n")
        if args.buildcraft:
            run(root, java, port, False, buildcraft="seed")
            shutil.copy(args.buildcraft, root / "mods")
            for restart in (False, True):
                run(root, java, port, restart, buildcraft="tanks")
            print("PASS Forge 1614 BuildCraft 7.1.27 tanks, cached handlers, pipe transfers and restart")
            return
        if args.tools:
            # Keep default minimum sizes. Reserve enough blocks for a legal resize.
            (data / "config.yml").write_text("GriefPrevention:\n  Claims:\n    InitialBlocks: 200\n")
            for restart in (False, True):
                run(root, java, port, restart, args.login_compat, tools=True)
                check_data(root, first_boot=not restart)
                if not restart:
                    with (data / "config.yml").open("a") as config:
                        config.write("    Allow3DClaims: true\n")
                        config.write("    InvestigationTool: 345\n    ModificationTool: IRON_SHOVEL\n")
                        config.write("    ClaimKitDelay: 0\n    ClaimKit: ['IRON_SHOVEL 1', '345 1']\n")
            print("PASS Forge 1614 shovel tools and restart")
            return
        if args.vanilla_login:
            with (root / "server.properties").open("a") as properties:
                properties.write("max-players=2\n")
            marker = root / "config/gp3d-allow-vanilla-1.7.10"
            marker.parent.mkdir(parents=True)
            marker.touch()
        run(root, java, port, False, args.login_compat, vanilla=args.vanilla_login)
        data = check_data(root, first_boot=True)
        if args.vanilla_login and (marker.exists() or not (data / marker.name).is_file()):
            raise AssertionError("Forge did not migrate the opt-in vanilla login marker")
        overrides = ("Messages:\n"
                     "  ClaimKitCooldown:\n"
                     "    Text: '&dNext kit in {0}.'\n"
                     "  BlockClaimed: '&6Owner: {0}'\n"
                     "  NoContainersPermission: '&eChest protected by {0}'\n")
        (data / "messages.yml").write_text(overrides, encoding="utf-8")
        if not args.vanilla_login:
            with (data / "alias.yml").open("x") as aliases:
                aliases.write("subcommands:\n  claim:\n    kit:\n      commands: [kit, tools]\n      standalone: [gettools]\n")
            # Simulate an upgrade from the old Forge path, including real saved claims and accounts.
            data.rename(root / "config/GriefPrevention3D")
        run(root, java, port, True, args.login_compat, vanilla=args.vanilla_login)
        if (check_data(root) / "messages.yml").read_text(encoding="utf-8") != overrides:
            raise AssertionError("Restart overwrote custom messages")
        print("Verified Paper chat colors, claim and trust lists, owner names and no internal claim IDs "
              "across restart with custom messages and shared data", flush=True)
        if args.vanilla_login:
            shutil.copy(fixture, root / "mods")
            run(root, java, port, True, args.login_compat, vanilla=True, extra_mod=True)
            print("PASS Forge 1614 opt-in vanilla and FML logins, protection, restart and modded refusal.")
            return
        print("Forge 1614 two-player, modded automation and restart checks passed.")


if __name__ == "__main__":
    main()
