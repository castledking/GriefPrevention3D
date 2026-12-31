"""Run opt-in, two-client regressions on disposable Paper, Purpur or Canvas servers."""
import argparse
import hashlib
from pathlib import Path
import re
import shutil
import socket
import struct
import subprocess
import sys
import tempfile
import time

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "modern"))
from client26 import (Markers, VERSIONS, allow_container_vehicle_damage, block_position, click, connect,
                      glow, player_3d, varint, vehicles)

VERSION = "26.4.1"
PLUGIN = "plugins/GriefPrevention3D.jar"
ERROR = re.compile(r"\b(?:ERROR|SEVERE|FATAL)\b|\w+Error:|Exception in thread|Could not pass event")


def kit_checks(guest, console, config):
    # Leave exactly one free slot. A partial grant would give the shovel or drop a stick.
    console("give LegacyGuest cobblestone 2240", "Gave 2240")
    guest.command("claimkit", b"make room in your inventory")
    console("execute unless entity @e[type=item]", "Test passed")
    console("clear LegacyGuest", "Removed 2240 item")

    # Only edit the generated configuration in our disposable world.
    original = config.read_text()
    pattern = r"(?m)^( +)ClaimKit:\n(?: +- .+\n)+"
    for entries, message in [("[STICK 3, INVALID_KIT_ITEM]", b"configured incorrectly"),
                             ("[]", b"claim kits are disabled"), ("[STICK 3]", b"received your claim kit")]:
        edited, count = re.subn(pattern, rf"\1ClaimKit: {entries}\n", original)
        if count != 1:
            raise RuntimeError("Expected one default ClaimKit list in config.yml")
        config.write_text(edited)
        console("gpreload", "Configuration updated")
        guest.command("claim kit", message)
    console("clear LegacyGuest stick", "Removed 3 item")
    guest.command("claimkit", b"you can claim another kit in")
    if edited.count("ClaimKitDelay: 86400") != 1:
        raise RuntimeError("Expected the default one-day kit delay")
    config.write_text(edited.replace("ClaimKitDelay: 86400", "ClaimKitDelay: 0"))
    console("gpreload", "Configuration updated")
    for command in ("claimkit", "claim kit"):
        guest.command(command, b"received your claim kit")
    console("clear LegacyGuest stick", "Removed 6 item")


def exercise(port, console, restart, root):
    wire = VERSIONS[VERSION]
    with connect(wire, port) as owner, connect(wire, port, "LegacyGuest") as guest:
        for player, z in ((owner, 100.5), (guest, 101.5)):
            console(f"tp {player.name} 100.5 -60 {z}")
            player.wait("position", (100.5, -60, z))
        if not restart:
            owner.command("claimkit", b"received your claim kit")
            owner.command("claim kit", b"you can claim another kit in")
            console("clear LegacyQA stick", "Removed 1 item")
            console("execute if items entity LegacyQA weapon.mainhand minecraft:golden_shovel", "Test passed")
            guest.command("claim kit LegacyQA", b"don't have permission")
            console("claimkit LegacyQA", "Gave a claim kit to LegacyQA.")
            owner.command("claimkit", b"you can claim another kit in")
            console("clear LegacyQA stick", "Removed 1 item")
            console("clear LegacyQA golden_shovel", "Removed 2 item")
            console("claimkit NotHere", "Could not find player NotHere.")
            console("op LegacyGuest", "Made LegacyGuest a server operator")
            guest.command("claim kit LegacyQA", b"gave a claim kit to legacyqa")
            console("deop LegacyGuest", "Made LegacyGuest no longer a server operator")
            guest.command("claimkit LegacyQA", b"don't have permission")
            console("clear LegacyQA stick", "Removed 1 item")
            console("execute if items entity LegacyQA weapon.mainhand minecraft:golden_shovel", "Test passed")
            console("setblock 102 -60 100 chest", "Changed the block at 102, -60, 100")
            guest.chest(True)
            console("adjustbonusclaimblocks LegacyQA 500", "Adjusted LegacyQA's bonus blocks by 500")
            owner.command("claim create 5", b"claim created!")
            guest.chest(False, claims_total=100)
            owner.command("containertrust LegacyGuest", b"permission to access containers")
            guest.chest(True)
        else:
            guest.chest(True)
            owner.command("untrust LegacyGuest", b"revoked")
            guest.chest(False, claims_total=100)
            owner.command("claimkit", b"you can claim another kit in")
            owner.command("extendclaim 2", b"457 available claim blocks")
            owner.command("abandonclaim", b"600 available claim blocks")
            guest.chest(True)
            kit_checks(guest, console, root / "plugins/GriefPreventionData/config.yml")


def first_chest(wire, port, console, restart):
    """Place the owner's first chest in survival and stack an independent claim directly on top."""
    with connect(wire, port) as owner, connect(wire, port, "LegacyGuest") as guest:
        owner.enter_test_area(console, 100.5)
        guest.enter_test_area(console, 101.5)
        if not restart:
            console("execute if entity @a[name=LegacyQA,gamemode=survival]", "Test passed")
            console("give LegacyQA chest", "Gave 1")
            click(owner, 102, -61, 100)
            owner.wait("chat", b"this chest and nearby blocks are protected")
        console("execute if block 102 -60 100 chest", "Test passed")
        owner.command("claimslist", b" = 919 blocks")
        owner.chest(True)
        guest.chest(False)
        if not restart:
            console("tp LegacyGuest 102.5 -58 100.5 0 -90")
            guest.wait("position", (102.5, -58, 100.5))
            guest.command("claim create 9 9 5", b"overlap")
        console("tp LegacyGuest 102.5 -57 100.5 0 -90")
        guest.wait("position", (102.5, -57, 100.5))
        if not restart:
            guest.command("claim create 9 9 5", b"claim created!")
        guest.command("claimslist", b" = 919 blocks")
        if restart:
            guest.command("abandonclaim", b"1000 available claim blocks")
            owner.command("abandonclaim", b"1000 available claim blocks")
        print(f"PASS 3D first chest and adjacent claim with separate owners, restart={restart}", flush=True)


def verify_chest_claims(folder):
    # Inspect the files only after a clean shutdown has flushed the async writer.
    claims = [path.read_text().splitlines() for path in folder.glob("*.yml")]
    if len(claims) != 2:
        raise RuntimeError(f"Expected two saved claims, got {len(claims)}")
    for bottom in (-62, -57):
        expected = {f"Lesser Boundary Corner: world;98;{bottom};96",
                    f"Greater Boundary Corner: world;106;{bottom + 4};104",
                    "Parent Claim ID: -1", "Is3D: true"}
        if not any(expected.issubset(lines) for lines in claims):
            raise RuntimeError(f"Missing saved 9x9x5 main claim starting at Y={bottom}: {claims}")


def waterlogging(wire, port, console, restart):
    """Use buckets along both sides of a claim spanning X 95 through 105."""
    edge = "105 -59 100"
    outside = "106 -59 100"
    dry = "stone_brick_slab[type=bottom,waterlogged=false]"
    wet = "stone_brick_slab[type=bottom,waterlogged=true]"

    with connect(wire, port) as owner, connect(wire, port, "LegacyGuest") as guest:
        owner.enter_test_area(console, 100.5)
        guest.enter_test_area(console, 101.5)

        def aim_west(x):
            console(f"tp LegacyGuest {x} -60 100.5 90 8")
            guest.wait("position", (x, -60, 100.5))

        def use_bucket(item, x=105):
            console(f"execute if items entity LegacyGuest weapon.mainhand {item}", "Test passed")
            # Vanilla uses the east face first, then uses the item along the same westward ray.
            hit = block_position(x, -59, 100) + struct.pack(">Bfff??", 5, 1, .27, .5, False, False)
            guest.sequence += 1
            guest.send(66, varint(0) + hit + varint(guest.sequence))
            guest.sequence += 1
            guest.send(67, varint(0) + varint(guest.sequence) + struct.pack(">ff", 90, 8))
            guest.wait("ack", guest.sequence)

        def check_denied():
            use_bucket("water_bucket")
            console(f"execute if block {edge} {dry}", "Test passed")
            console("execute if items entity LegacyGuest weapon.mainhand water_bucket", "Test passed")

        aim_west(108.5)
        if not restart:
            console("give LegacyQA golden_shovel", "Gave 1")
            owner.command("claim create 5", b"claim created!")
            console("give LegacyGuest water_bucket", "Gave 1")
            console(f"setblock {edge} stone", "Changed the block")
            use_bucket("water_bucket")
            console(f"execute if block {outside} water[level=0]", "Test passed")
            print("PASS untrusted bucket against solid edge places water outside the claim", flush=True)
            console(f"setblock {outside} air", "Changed the block")
            console("item replace entity LegacyGuest weapon.mainhand with water_bucket")
            console(f"setblock {edge} {dry}", "Changed the block")
            check_denied()
            owner.command("containertrust LegacyGuest", b"permission to access containers")
            check_denied()
            print("PASS without build trust the slab stays dry and the guest keeps the water", flush=True)

            # Mirror the claim boundary. The guest can now edit the slab but not its neighbor.
            aim_west(97.5)
            console(f"setblock 94 -59 100 {dry}", "Changed the block")
            use_bucket("water_bucket", 94)
            console(f"execute if block 94 -59 100 {wet}", "Test passed")
            use_bucket("bucket", 94)
            console(f"execute if block 94 -59 100 {dry}", "Test passed")
            print("PASS guest can waterlog and drain the wilderness slab facing the claim", flush=True)
            owner.command("trust LegacyGuest", b"permission to build in this claim")
        else:
            console(f"execute if block {edge} {dry}", "Test passed")
            use_bucket("water_bucket")
            console(f"execute if block {edge} {wet}", "Test passed")
            print("PASS build-trusted player waterlogs the same slab after restart", flush=True)
            owner.command("untrust LegacyGuest", b"revoked")
            use_bucket("bucket")
            console(f"execute if block {edge} {wet}", "Test passed")
            console("execute if items entity LegacyGuest weapon.mainhand bucket", "Test passed")
            print("PASS revoked player cannot drain the claimed slab", flush=True)
            owner.command("trust LegacyGuest", b"permission to build in this claim")
            use_bucket("bucket")
            console(f"execute if block {edge} {dry}", "Test passed")
            console("execute if items entity LegacyGuest weapon.mainhand water_bucket", "Test passed")
            print("PASS restoring build trust allows the same player to drain the slab", flush=True)


def glow_cleanup(wire, port, console, restart):
    markers = "@e[type=block_display,tag=gp_vis,tag=!control]"
    if restart:
        with connect(wire, port) as owner:
            owner.enter_test_area(console, 100.5)
            console("execute if entity @e[type=block_display,tag=control]", "Test passed")
            console(f"execute unless entity {markers}", "Test passed")
            print("PASS saved GP3D displays removed and unrelated display retained", flush=True)

            def inspect():
                # Drain chunk and inventory changes before sending the stick click.
                time.sleep(.75)
                owner.command("claimslist", b" = 879 blocks")
                owner.markers = view = Markers()
                click(owner, 102, -61, 100)
                owner.wait("chat", b"claimed by legacyqa")
                time.sleep(1)
                owner.command("claimslist", b"1000 total")
                if len(view.glowing) != 12:
                    raise RuntimeError(f"Expected 12 glowing markers, received {len(view.glowing)}")
                console(f"execute if entity {markers}", "Test passed. Count: 12")

            console("give LegacyQA stick", "Gave ")
            inspect()
            console("tp LegacyQA 5000.5 -60 5000.5")
            owner.wait("position", (5000.5, -60, 5000.5))
            # Let the default ten-second chunk unload delay elapse, well before
            # the 60-second preview expires. Serve keepalives while waiting.
            for _ in range(4):
                time.sleep(4)
                owner.command("claimslist", b"1000 total")
            console("execute unless loaded 100 -60 100", "Test passed")
            owner.enter_test_area(console, 100.5)
            console("execute if entity @e[type=block_display,tag=control]", "Test passed")
            console(f"execute unless entity {markers}", "Test passed")
            inspect()
            print("PASS stick redraws all 12 markers after unloading and returning", flush=True)
        return

    with connect(wire, port, "LegacyGuest") as observer:
        observer.enter_test_area(console, 101.5)
        with connect(wire, port) as owner:
            owner.enter_test_area(console, 100.5)
            owner.command("claim create 5", b"claim created!")
            time.sleep(1)
            console(f"execute if entity {markers}", "Test passed. Count: 12")
            console("tp LegacyQA 1024.5 -60 1024.5")
            owner.wait("position", (1024.5, -60, 1024.5))
        # Keep the original region loaded and let the viewer's scheduler retire.
        time.sleep(1)
        console("execute unless entity @a[name=LegacyQA]", "Test passed")
        console(f"execute unless entity {markers}", "Test passed")
        print("PASS 12 private glow displays removed on disconnect after teleport", flush=True)

        # Simulate a marker saved by a previous GP3D build, plus a partial tag match.
        console('summon block_display 100 -59 100 {Tags:["gp_vis","gp_vis_outline",'
                '"gp_vis_12345678-1234-1234-1234-123456789abc"]}', "Summoned new")
        console('summon block_display 100 -59 100 {Tags:["gp_vis","control"]}', "Summoned new")
        console(f"execute if entity {markers}", "Test passed")


def double_chest_hopper(console, open_chest, left, hopper_x, allowed):
    # The L's narrow leg ends at X 100. A combined inventory has one midpoint,
    # but its two actual block positions can be in different claims.
    first, second = f"{left} -58 98", f"{left + 1} -58 98"
    hopper = f"{hopper_x} -59 98"
    source = first if hopper_x == left + 1 else second
    for pos, side in ((first, "left"), (second, "right")):
        item = '{Items:[{Slot:0b,id:"minecraft:diamond",count:1}]}' if pos == source else ''
        console(f"setblock {pos} chest[facing=north,type={side}]{item}", "Changed the block")
    for pos, side in ((first, "left"), (second, "right")):
        console(f"execute if block {pos} chest[type={side}]", "Test passed")
    console(f"execute if items block {source} container.0 diamond", "Test passed")
    # The guest has container trust at X 100 but not in the notch at X 101.
    open_chest(100, -58, 98, allowed)
    console(f"setblock {hopper} hopper", "Changed the block")
    time.sleep(.75)
    for pos, occupied in ((hopper, allowed), (source, not allowed)):
        console(f"execute {'if' if occupied else 'unless'} items block {pos} container.0 diamond", "Test passed")
    console(f"item replace block {hopper if allowed else source} container.0 with air")
    for pos in (hopper, first, second):
        console(f"setblock {pos} air", "Changed the block")
    print(f"PASS double chest X {left}/{left + 1} hopper X {hopper_x} transfer={allowed}", flush=True)


def vertical(port, console, restart, mode):
    """Power identical machines over a finite claim and over open ground."""
    def place(x, y, z, block):
        console(f"setblock {x} {y} {z} {block}", "Changed the block")

    def check(x, y, z, block):
        console(f"execute if block {x} {y} {z} {block}", "Test passed")

    with connect(VERSIONS[VERSION], port) as owner:
        owner.enter_test_area(console, 100.5)
        if not restart:
            console("op LegacyQA", "Made LegacyQA a server operator")
            console("give LegacyQA golden_shovel", "Gave 1")
            owner.command("3dac", b"3d administrative claims mode active")
            place(102, -58, 102, "stone")
            click(owner, 98, -61, 98)
            owner.wait("chat", b"claim corner set")
            click(owner, 102, -58, 102)
            owner.wait("chat", b"claim created!")
            console("deop LegacyQA", "Made LegacyQA no longer a server operator")
            place(102, -58, 102, "air")

        for x in (98, 106):
            # First piston pushes stone down. Extend the second empty before
            # placing its load, so a denied push cannot mask a broken pull.
            place(x, -57, 98, "stone")
            for z in (98, 100):
                place(x, -56, z, "sticky_piston[facing=down]")
                place(x, -55, z, "redstone_block")
            time.sleep(.4)  # The moving piston finishes several ticks after power is applied.
            check(x, -57, 100, "piston_head")
            place(x, -58, 100, "stone")
            place(x, -55, 100, "air")
            for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                console(f"fill {x + dx} -60 {102 + dz} {x + dx} -57 {102 + dz} glass", "filled")
            place(x, -57, 102, "water")
        time.sleep(1)
        for x, protected in ((106, False), (98, True)):
            # Precise mode drops the offending piston. Simple mode only stops it.
            for z in (98, 100):
                check(x, -56, z, "air" if protected and mode == "EVERYWHERE" else "sticky_piston")
            check(x, -58, 98, "air" if protected else "stone")
            check(x, -57, 98, "stone" if protected else "piston_head")
            check(x, -58, 100, "stone" if protected else "air")
            if not protected:
                check(x, -57, 100, "stone")
            check(x, -58, 102, "air" if protected else "water")
        console("fill 97 -60 97 107 -55 103 air", "filled")
        print("PASS downward push, upward pull and falling water checked at claim ceiling and in wilderness", flush=True)


def shaped_volume(port, console, restart):
    outline = [(98, 98), (100, 98), (100, 100), (102, 100), (102, 102), (98, 102)]

    with connect(VERSIONS[VERSION], port) as owner, connect(VERSIONS[VERSION], port, "LegacyGuest") as guest:
        def open_chest(x, y, z, allowed):
            click(guest, x, y, z)
            if allowed:
                guest.wait("chest")
            else:
                guest.wait("ack", guest.sequence)
                # Any unexpected window, including one queued after the ack, fails the next round trip.
                guest.command("claimslist", b"1000 total")

        def chest(x, y, z, allowed):
            pos = f"{x} {y} {z}"
            if y < -61:
                console(f"setblock {x} -61 {z} air", "Changed the block")
            console(f"setblock {pos} chest", "Changed the block")
            open_chest(x, y, z, allowed)
            console(f"setblock {pos} {'stone' if y <= -61 else 'air'}", "Changed the block")
            if y < -61:
                console(f"setblock {x} -61 {z} stone", "Changed the block")
            print(f"PASS guest chest {pos} {'open' if allowed else 'denied'}", flush=True)

        def verify_markers(top):
            # Each two-block edge shares a single nib. The missing outer corner stays clear.
            nibs = [(99, 98), (100, 99), (101, 100), (102, 101),
                    (99, 102), (101, 102), (98, 99), (98, 101)]
            corners = {(x, y, z) for x, z in outline for y in (-61, top)}
            sides = {(x, y, z) for x, z in nibs for y in (-61, top)}
            sides.update((x, y, z) for x, z in outline for y in (-60, top - 1))
            time.sleep(.6)  # Flush the scheduled visualization on both connections.
            owner.command("claimslist", b" = 879 blocks")
            guest.command("claimslist", b"1000 total")
            blocks = owner.markers.blocks
            corner_states = {blocks.get(block_position(*p)) for p in corners}
            side_states = {blocks.get(block_position(*p)) for p in sides}
            if (None in corner_states | side_states or len(corner_states) != 1 or len(side_states) != 1
                    or corner_states == side_states):
                raise RuntimeError(f"Incorrect volume markers, corners={corner_states}, sides={side_states}")
            if any(blocks.get(block_position(102, y, 98)) in corner_states for y in (-61, top)):
                raise RuntimeError("The volume drew its bounding rectangle into the notch")
            if guest.markers.spawns or any(block_position(*p) in guest.markers.blocks for p in corners | sides):
                raise RuntimeError("The guest saw the owner's subdivision markers")
            owner.markers = guest.markers = None
            print(f"PASS private shaped markers Y=-61..{top}, {len(corners)} corners and {len(sides)} nibs", flush=True)

        def draw(command, anchor, top):
            owner.command(command, b"3d shaped subdivision mode")
            # Only the first corner sets the base Y. Later outline points can be on the ground.
            if anchor != -61:
                console(f"setblock 98 {anchor} 98 stone", "Changed the block")
            for i, (x, z) in enumerate(outline):
                click(owner, x, anchor if i == 0 else -61, z)
                owner.wait("ack", owner.sequence)
                time.sleep(.15)
            click(owner, 98, anchor, 98)
            owner.wait("chat", f"outline closed at y={anchor}".encode())
            console(f"setblock 103 {top} 100 stone", "Changed the block")
            if not restart:
                guest.command("claimslist", b"1000 total")
                owner.markers, guest.markers = Markers(), Markers()
            click(owner, 103, top, 100)  # Last click is outside the outline and supplies only the height.
            owner.wait("chat", b"shaped subdivision created")

        owner.enter_test_area(console, 100.5)
        guest.enter_test_area(console, 101.5)
        if not restart:
            # Prove the guest can actually reach each position that will be denied.
            for pos in [(99, -60, 99), (101, -60, 99), (99, -57, 99), (99, -56, 99), (99, -62, 99)]:
                chest(*pos, True)
            owner.command("claim create 5", b"claim created!")
            console("give LegacyQA golden_shovel", "Gave 1")
            draw("3dssc", -61, -58)
            verify_markers(-58)
            chest(99, -60, 99, False)
            owner.command("containertrust LegacyGuest", b"permission to access containers")
            chest(99, -58, 99, True)
            chest(99, -57, 99, False)
            console("tp LegacyQA 99.5 -60 100.5 0 -90")
            owner.wait("position", (99.5, -60, 100.5))
            owner.command("sr", b"scroll resize")
            # ServerboundSetCarriedItem, one wheel step up from slot zero while facing the ceiling.
            owner.send(54, struct.pack(">h", 8))
            time.sleep(.25)
            guest.command("claimslist", b"1000 total")
            owner.markers, guest.markers = Markers(), Markers()
            click(owner, 99, -61, 100)
            owner.wait("chat", b"claim resized")
            verify_markers(-57)
        chest(99, -60, 99, True)
        chest(101, -60, 99, False)
        chest(99, -57, 99, True)
        chest(99, -56, 99, False)
        chest(99, -61, 99, True)
        chest(99, -62, 99, False)
        # Independent single chests can touch across the same boundary on modern Paper.
        for x in (100, 101):
            console(f"setblock {x} -58 98 chest[type=single]", "Changed the block")
        open_chest(100, -58, 98, True)
        open_chest(101, -58, 98, False)
        for x in (100, 101):
            console(f"setblock {x} -58 98 air", "Changed the block")
        double_chest_hopper(console, open_chest, 99, 99, True)
        double_chest_hopper(console, open_chest, 100, 100, False)
        double_chest_hopper(console, open_chest, 100, 101, False)
        if restart:
            owner.command("untrust LegacyGuest", b"revoked")
            chest(99, -60, 99, False)
            # Repeat with the unified command and a single layer directly above the first volume.
            draw("claim mode 3dshaped", -56, -56)
            console("tp LegacyQA 99.5 -56 100.5")
            owner.wait("position", (99.5, -56, 100.5))
            owner.command("containertrust LegacyGuest", b"permission to access containers")
            chest(99, -56, 99, True)
            chest(99, -57, 99, False)


def boot(root, java, port, restart, *, brand, version, test_glow=False, test_cleanup=False,
         test_volume=False, test_vertical=None, test_player_3d=False, test_waterlogging=False, test_vehicles=False,
         test_first_chest=False):
    phase = "restart" if restart else "initial"
    log = root / f"{phase}.log"
    command = [java, "-Xmx1536m", "-XX:ActiveProcessorCount=3", "-Dterminal.jline=false",
               "-Dterminal.ansi=false", "-Dpaper.disableStartupVersionCheck=true", "-jar", "server.jar", "nogui"]
    with log.open("w") as output:
        server = subprocess.Popen(command, cwd=root, stdin=subprocess.PIPE, stdout=output,
                                  stderr=subprocess.STDOUT, text=True)

    def read():
        return log.read_text(errors="replace")

    def wait_for(expected, timeout=18, start=0):
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            text = read()
            if server.poll() is not None or ERROR.search(text):
                raise RuntimeError(f"Server failed while waiting for {expected}")
            if expected in text[start:]:
                return text
            time.sleep(.1)
        raise TimeoutError(f"Missing server response: {expected}")

    def console(cmd, expected=None):
        start = len(read())
        server.stdin.write(cmd + "\n")
        server.stdin.flush()
        if expected:
            wait_for(expected, start=start)

    try:
        try:
            startup = wait_for("Done (", 180)
            enabled = re.search(r"\[GriefPrevention3D\] Enabling GriefPrevention3D v(\S+)", startup)
            if not enabled or f"running {brand} version {version}-" not in startup or "Disabling GriefPrevention3D" in startup:
                raise RuntimeError(f"Expected enabled GP3D on {brand} {version}")
            console("version GriefPrevention3D", f"GriefPrevention3D version {enabled[1]}")
            if not test_waterlogging:  # 19.3.9, the original bucket regression, predates /claimkit.
                console("claimkit", "This command can only be used by players")
            if test_waterlogging:
                waterlogging(VERSIONS[version], port, console, restart)
            elif test_vehicles:
                vehicles(VERSIONS[version], port, console, restart)
            elif test_first_chest:
                first_chest(VERSIONS[version], port, console, restart)
            elif test_cleanup:
                glow_cleanup(VERSIONS[version], port, console, restart)
            elif test_player_3d:
                player_3d(port, console, restart, root / "plugins/GriefPreventionData/config.yml", VERSIONS[version], paper=True)
            elif test_vertical:
                vertical(port, console, restart, test_vertical)
            elif test_volume:
                shaped_volume(port, console, restart)
            elif test_glow:
                glow(VERSIONS[VERSION], port, "restart" if restart else "create", console, paper=True)
            else:
                exercise(port, console, restart, root)
        finally:
            if server.poll() is None:
                try:
                    console("stop")
                    server.wait(timeout=45)
                finally:
                    if server.poll() is None:
                        server.kill()
                        server.wait()
            server.stdin.close()
        text = read()
        if server.returncode or ERROR.search(text) or "Disabling GriefPrevention3D" not in text:
            raise RuntimeError(f"Unclean {phase} run (exit {server.returncode})")
    finally:
        for line in read().splitlines():
            if "JAVA_TOOL_OPTIONS" not in line:
                print(line)
    print(f"PASS {brand} {version} GP3D {enabled[1]} {phase}", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--server-dir", type=Path, required=True, help="Trusted server with accepted EULA")
    parser.add_argument("--java", type=Path, required=True, help="Path to Java 25")
    scenario = parser.add_mutually_exclusive_group()
    scenario.add_argument("--glow", action="store_true", help="Test live boundary glow changes and restart")
    scenario.add_argument("--glow-cleanup", nargs="?", const="paper", choices=("paper", "canvas"),
                          help="Test marker cleanup on Paper 26.4.1 or Canvas 26.3")
    scenario.add_argument("--volume", action="store_true", help="Test 3D shaped subdivisions, scrolling and trust")
    scenario.add_argument("--player-3d", nargs="?", const="paper", choices=("paper", "purpur"),
                          help="Test stacked 3D main claims on Paper 26.4.1 or Purpur 26.3")
    scenario.add_argument("--waterlogging", nargs="?", const="paper", choices=("paper", "purpur"),
                          help="Test buckets at a claim edge on Paper 26.4.1 or Purpur 26.3")
    scenario.add_argument("--vehicles", nargs="?", const="paper", choices=("paper", "purpur"),
                          help="Test vehicle damage and container access on Paper 26.4.1 or Purpur 26.3")
    scenario.add_argument("--first-chest", nargs="?", const="paper", choices=("paper", "purpur"),
                          help="Test automatic 3D survival chest claims on Paper 26.4.1 or Purpur 26.3")
    scenario.add_argument("--vertical", nargs="?", const="EVERYWHERE_SIMPLE", choices=("EVERYWHERE_SIMPLE", "EVERYWHERE"),
                          help="Test pistons and water crossing 3D ceilings")
    args = parser.parse_args()
    brand, version = ("Canvas", "26.3") if args.glow_cleanup == "canvas" else ("Paper", VERSION)
    if "purpur" in (args.player_3d, args.waterlogging, args.vehicles, args.first_chest):
        brand, version = "Purpur", "26.3"
    with tempfile.TemporaryDirectory(prefix=f"GP3D {brand} ") as folder:
        root = Path(folder)
        # Never copy server settings, worlds, players, other plugins or existing GP3D data.
        for name in ("eula.txt", "server.jar", f"cache/mojang_{version}.jar", PLUGIN):
            (root / name).parent.mkdir(exist_ok=True)
            shutil.copyfile(args.server_dir / name, root / name)
        lines = (root / "eula.txt").read_text().splitlines()
        if [s.strip() for s in lines if s.strip() and not s.lstrip().startswith("#")] != ["eula=true"]:
            parser.error("Supply an existing accepted eula.txt in --server-dir")
        print("GP3D SHA-256", hashlib.sha256((root / PLUGIN).read_bytes()).hexdigest(), flush=True)
        with socket.socket() as sock:
            sock.bind(("127.0.0.1", 0))
            port = sock.getsockname()[1]
        (root / "server.properties").write_text(
            f"server-ip=127.0.0.1\nserver-port={port}\nonline-mode=false\nenforce-secure-profile=false\n"
            "level-type=flat\nview-distance=3\nsimulation-distance=3\nspawn-protection=0\n"
            "white-list=false\nallow-flight=true\ngenerate-structures=false\n"
            'generator-settings={"layers":[{"block":"minecraft:stone","height":4}],"biome":"minecraft:plains"}\n')
        if args.vertical:
            config = root / "plugins/GriefPreventionData/config.yml"
            config.parent.mkdir()
            config.write_text(f"GriefPrevention:\n  PistonMovement: {args.vertical}\n")
        elif args.glow or args.volume or args.glow_cleanup or args.player_3d or args.waterlogging or args.vehicles or args.first_chest:
            config = root / "plugins/GriefPreventionData/config.yml"
            config.parent.mkdir()
            config.write_text("GriefPrevention:\n"
                              + ("  VisualizationGlow: true\n" if args.glow_cleanup or args.player_3d else "")
                              + ("  VisualizationAntiCheatCompatMode: true\n" if args.glow_cleanup else "")
                              + "  Claims:\n    InitialBlocks: 1000\n"
                              + ("    AllowBasicClaims: false\n    Allow3DClaims: false\n    Minimum3DClaimSize: 5\n"
                                 "    Maximum3DClaimHeight: 6\n    AutomaticNewPlayerClaimsRadius: 4\n"
                                 if args.first_chest else "")
                              + ("    AllowShapedSubClaims: true\n    HoppersRequireBuildTrust: true\n" if args.volume else ""))
        for restart in (False, True):
            if args.first_chest and restart:
                verify_chest_claims(config.parent / "ClaimData")
            if args.vehicles and restart:
                allow_container_vehicle_damage(config)
            boot(root, args.java.resolve(strict=True), port, restart, brand=brand, version=version, test_glow=args.glow,
                 test_cleanup=args.glow_cleanup, test_volume=args.volume, test_vertical=args.vertical,
                 test_player_3d=args.player_3d, test_waterlogging=args.waterlogging, test_vehicles=args.vehicles,
                 test_first_chest=args.first_chest)


if __name__ == "__main__":
    main()
