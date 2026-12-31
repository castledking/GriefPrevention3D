"""Exercise real claims on the installed Fabric, Quilt or NeoForge dedicated server."""
import argparse
from collections import Counter
from concurrent.futures import ThreadPoolExecutor, wait
from contextlib import ExitStack
import hashlib
import os
from pathlib import Path
import queue
import shutil
import socket
import subprocess
import sys
import tempfile
import threading
import time
import urllib.request
from zipfile import ZipFile

from client26 import VERSIONS, allow_container_vehicle_damage, connect, glow, player_3d, protection, string, varint, vehicles
from shaped import shaped_subdivisions, verify_saved_shape, verify_saved_nested

INSTALLER = "https://maven.quiltmc.org/repository/release/org/quiltmc/quilt-installer/0.15.1/quilt-installer-0.15.1.jar"
SHA256 = "0a229138caa1b87fd8f5622038410696f98bb85871a279640e7002404c4d0dc2"
CLIENT = Path(__file__).resolve().with_name("client.cjs")
SERVER_ERRORS = (
    "Mixin apply failed", "VerifyError", "NoSuchMethodError", "NoClassDefFoundError",
    "NoSuchFieldError", "InvalidInjectionException",
    "Duplicate handler name: neoforge:vanilla_filter",
    "NoSuchElementException: neoforge:vanilla_filter",
    "NoSuchElementException: net.neoforged.neoforge.network.filters.VanillaConnectionNetworkFilter",
)


def returning_visitors(step, owner, first, second, console):
    """Change which returning visitor may take the second stack while both are offline."""
    pos = "102 -60 100"

    def take(player, slot):
        window = player.chest(True, hold=True)
        player.shift_click(window, slot)
        player.send(19, varint(window))
        console(f"execute unless items block {pos} container.{slot} *", "Test passed")

    first.enter_test_area(console, 99.5)
    second.enter_test_area(console, 98.5)
    if first.wire.protocol >= 778:
        first.verify_step(console)
        second.verify_step(console)
    if step == 0:
        console(f"execute unless items block {pos} container.* *", "Test passed")
        for name in (first.name, second.name):
            console(f"execute unless items entity {name} container.* diamond", "Test passed")
        for slot, count in enumerate((3, 5)):
            console(f"item replace block {pos} container.{slot} with diamond {count}")
    else:
        # The first transfer survived a full logout. Neither player may have
        # taken the second stack during the previous session.
        console(f'execute if data entity {first.name} Inventory[{{id:"minecraft:diamond",count:3}}]', "Test passed")
        console(f"execute unless items entity {second.name} container.* diamond", "Test passed")
    if step != 1:
        # Demand an explicit permission denial, not just an acknowledgement.
        first.chest(False)
    if step == 0:
        owner.command(f"containertrust {first.name}", b"permission to access containers")
    if step != 2:
        first.chest(True)
        second.chest(False)
    first.break_torch(console, False)
    if step == 0:
        take(first, 0)
    console(f'execute if data block {pos} Items[{{Slot:1b,id:"minecraft:diamond",count:5}}]', "Test passed")
    if step == 2:
        take(second, 1)
        console(f"clear {first.name} diamond", "Removed 3 item")
        console(f"clear {second.name} diamond", "Removed 5 item")
        console(f"execute unless items block {pos} container.* *", "Test passed")
        print(f"Verified offline trust swap and diamond counts for {first.name} and {second.name}", flush=True)


def optional_channel(player, sequence):
    """Check an independent NeoForge mod's optional play payload on 26.4/26.4.1."""
    channel = "gp3d_echo_test:ping"
    prefix = string(channel)
    request = prefix + varint(sequence)
    replies = []

    class Observer:
        def observe(self, wire, packet_id, frame):
            if packet_id == 25:  # clientbound custom payload
                data = frame.read()
                if data.startswith(prefix):
                    replies.append(data)

    previous = player.markers
    player.markers = Observer()
    try:
        player.send(22, string("minecraft:register") + channel.encode("ascii"))
        player.send(22, request)
        player.wait("chat", b"neo test ping accepted")
        if replies != [request]:
            raise RuntimeError(f"Expected one echo of {sequence} for {player.name}, got {replies!r}")
    finally:
        player.markers = previous
    print(f"Verified optional channel for {player.name} sequence {sequence}", flush=True)


def concurrent_logins(wire, port, total, pairs, console, wait_for, *, gameplay=None, owner=None, echo=False):
    """Overlap the configuration-to-play transitions of several local clients."""
    names = [f"LegacyQA{i:02}" for i in range(2 * pairs)]
    residents = 2 if gameplay else 0
    with ThreadPoolExecutor(max_workers=len(names)) as pool:
        for start in range(0, total, pairs):
            with ExitStack() as sessions:
                # Each worker owns a separate stack. Wait for all workers before
                # cleanup, even if one login failed while others were connecting.
                ready = threading.Barrier(len(names) + (1 if gameplay else 0))

                def join(index, name, stack):
                    ready.wait(timeout=15)
                    player = stack.enter_context(connect(wire, port, name))
                    # Alternate the role of each returning name on every batch.
                    if echo and (index + start // pairs) % 2 == 0:
                        optional_channel(player, 2 * start + index)
                    return player

                futures = [pool.submit(join, i, name, sessions.enter_context(ExitStack()))
                           for i, name in enumerate(names)]
                try:
                    if gameplay:
                        # The controller alone reads console replies. Start its trust
                        # changes at the same barrier as the new connections.
                        ready.wait(timeout=15)
                        gameplay()
                finally:
                    wait(futures)
                players = [job.result() for job in futures]
                console("list", f"There are {len(names) + residents} of a max of")
                if owner:
                    step = (start // pairs) % 3
                    returning_visitors(step, owner, players[0], players[1], console)
            wait_for("disconnect", *(name + " left the game" for name in names))
            console("list", f"There are {residents} of a max of")
            if owner and step == 1:
                owner.command(f"untrust {names[0]}", f"revoked {names[0].lower()}".encode())
                owner.command(f"containertrust {names[1]}", b"permission to access containers")
            if owner and step == 2:
                owner.command(f"untrust {names[1]}", f"revoked {names[1].lower()}".encode())
                print(f"Verified visitor trust across logout and offline revocation for {names[0]}", flush=True)
            if gameplay:
                # Two to four non-op trust commands per burst otherwise trigger the
                # vanilla spam limit. Advance game time between bursts only.
                console("tick sprint 75" if owner else "tick sprint 50", "Sprint completed")
            print(f"Verified concurrent clients {len(names)}, pairs {start + pairs}/{total}", flush=True)


def claim_kit(wire, port, phase, console, data):
    """Exercise both spellings and verify the real server inventory, including failed deliveries."""
    received = b"you received your claim kit"
    cooldown = b"you can claim another kit in "

    def check_default(name):
        console(f"clear {name} golden_shovel", "Removed 1 item")
        console(f"clear {name} stick", "Removed 1 item")
        console(f"execute unless items entity {name} container.* *", "Test passed")

    def reload(entries):
        (data / "config.yml").write_text(
            "GriefPrevention:\n  Claims:\n    InitialBlocks: 1000\n    ClaimKitDelay: 0\n"
            f"    ClaimKit: {entries}\n")
        console("gpreload", "messages, settings and command aliases reloaded")

    console("claimkit", "This command can only be used by players.")
    with connect(wire, port) as owner:
        if phase == "create":
            owner.command("claim create 5", b"claim created!")
            owner.command("claimkit", received)
            owner.command("claim kit", cooldown)
            check_default(owner.name)
        else:
            owner.command("claimslist", b" = 879 blocks")
            owner.command("claim kit", cooldown)
            console("execute unless items entity LegacyQA container.* *", "Test passed")
            with connect(wire, port, "LegacyGuest") as guest:
                # One empty slot fits the shovel but not the whole kit. Do not drop items or
                # consume the guest's cooldown. A second account has an independent receipt.
                console("give LegacyGuest stone 2240", "Gave ")
                guest.command("claimkit", b"make room in your inventory")
                console("clear LegacyGuest", "Removed 2240 item")
                console("execute unless entity @e[type=item]", "Test passed")
                guest.command("claim kit", received)
                guest.command("claimkit", cooldown)
                check_default(guest.name)
                guest.command("claim kit LegacyQA", b"don't have permission")
                console("claimkit LegacyQA", "Gave a claim kit to LegacyQA.")
                check_default(owner.name)
                console("claimkit NotHere", "Could not find player NotHere.")
                console("op LegacyGuest", "Made LegacyGuest a server operator")
                guest.command("claim kit LegacyQA", b"gave a claim kit to legacyqa")
                check_default(owner.name)
                console("deop LegacyGuest", "Made LegacyGuest no longer a server operator")
                guest.command("claimkit LegacyQA", b"don't have permission")
                owner.command("claimkit", cooldown)

            (data / "alias.yml").write_text(
                "subcommands:\n  claim:\n    kit:\n      commands: [kit, tools]\n      standalone: [gettools]\n")
            reload("['STICK 3', 'missing:unknown_item 1']")
            owner.wait("commands", "gettools")
            owner.command("claim tools", b"configured incorrectly")
            reload("[]")
            owner.command("gettools", b"claim kits are disabled")
            console("execute unless items entity LegacyQA container.* *", "Test passed")

            # Exactly two empty slots remain for the unstackable tools. The ordinary sticks must
            # merge with each other while the first, customized stack stays intact.
            console("give LegacyQA stone 2048", "Gave ")
            console("give LegacyQA stick[custom_data={kit_test:1}] 10", "Gave ")
            console("give LegacyQA stick 58", "Gave ")
            messages = data / "messages.yml"
            messages.write_text(messages.read_text().replace("You received your claim kit.", "Test kit delivered."))
            reload("['STICK 4', 'minecraft:stick 2', 'GOLDEN_SHOVEL 2']")
            owner.command("claimkit", b"test kit delivered")
            console("clear LegacyQA stick[custom_data={kit_test:1}]", "Removed 10 item")
            console("clear LegacyQA stick", "Removed 64 item")
            console("clear LegacyQA golden_shovel", "Removed 2 item")
            console("clear LegacyQA", "Removed 2048 item")
            console("execute unless entity @e[type=item]", "Test passed")
    print(f"Verified {phase} claim kit", flush=True)


def run(args, directory, port, phase, launch):
    # Verification eagerly links all adapter classes and prints from both threads
    # during configuration. Repeat the gameplay control without those timing changes.
    diagnostics = [] if args.normal_startup else ["-Dgriefprevention3d.verifyMixins=true"]
    process = subprocess.Popen([args.java, "-XX:ActiveProcessorCount=3", "-Xmx1536m",
                                *diagnostics, *launch, "nogui"],
                               cwd=directory, stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                               stderr=subprocess.STDOUT, text=True)
    output = queue.Queue()
    errors = []
    observed_filters = Counter()
    arrivals, departures = Counter(), Counter()
    decisions = []

    def read():
        for line in process.stdout:
            print(line.rstrip(), flush=True)
            # Netty's optional BSD native transport is probed by the NeoForge log appender on Linux.
            if "io.netty.channel.kqueue" not in line and any(word in line for word in SERVER_ERRORS):
                errors.append(line)
            if "GP3D NeoForge filter registration completed on " in line:
                observed_filters[line.split("registration completed on ", 1)[1].strip()] += 1
            if "GP3D NeoForge filter enabled=" in line:
                decisions.append(line.split("filter enabled=", 1)[1].strip())
            if args.churn_pairs:
                if args.minecraft in ("26.4", "26.4.1") and ("moved too quickly!" in line or "moved wrongly!" in line):
                    errors.append(line)
                message = line.partition("System chat: ")[2].strip()
                if message.endswith(" joined the game"):
                    arrivals[message.removesuffix(" joined the game")] += 1
                if message.endswith(" left the game"):
                    departures[message.removesuffix(" left the game")] += 1
                if args.normal_startup and "GriefPrevention3D verified " in line:
                    errors.append(line)
            output.put(line)
        output.put(None)

    thread = threading.Thread(target=read, daemon=True)
    thread.start()

    def wait_for(command, *expected):
        pending = set(expected)
        deadline = time.monotonic() + 15
        while pending:
            try:
                line = output.get(timeout=max(0, deadline - time.monotonic()))
            except queue.Empty as timeout:
                raise TimeoutError(f"Missing {pending} after {command}") from timeout
            if line is None or errors:
                raise RuntimeError(f"Server failed during {command}: {errors}")
            if "Test failed" in line:
                raise RuntimeError(f"World state mismatch for {command}")
            pending = {text for text in pending if text not in line}

    def console(command, expected=None):
        process.stdin.write(command + "\n")
        process.stdin.flush()
        if expected:
            wait_for(command, expected)

    try:
        deadline = time.monotonic() + 180
        quilt_verified = False
        while True:
            line = output.get(timeout=max(0, deadline - time.monotonic()))
            if line is None or errors:
                raise RuntimeError(f"Server startup failed: {errors}")
            if "GriefPrevention3D verified " in line and " Quilt mixin targets." in line:
                quilt_verified = True
            if "Done (" in line:
                break
        if args.quilt_standalone and not args.normal_startup and not quilt_verified:
            raise RuntimeError("Standalone Quilt adapter did not verify its mixins")
        if args.jar:
            console("gpstatus")
        # Newer servers can still be preparing the first tick when they print "Done".
        if args.jar and (args.boot_only or args.minecraft in VERSIONS):
            count = 0 if phase == "create" else 3 if args.nested_subdivisions else 2 if args.shaped_subdivisions or args.player_3d else 1
            while True:
                line = output.get(timeout=max(0, deadline - time.monotonic()))
                if line is None or errors:
                    raise RuntimeError("Missing GP3D status")
                if "GriefPrevention3D" in line and "claims:" in line and "loaded from" in line:
                    if args.quilt_standalone and "GriefPrevention3D Quilt claims:" not in line:
                        raise RuntimeError("Unexpected adapter: " + line.rstrip())
                    if f"claims: {count} loaded from" not in line:
                        raise RuntimeError(f"Unexpected GP3D status: {line.rstrip()}")
                    break
        if args.login_control or args.login_pairs:
            # No retries. An empty control and the candidate must use identical clients.
            wire = VERSIONS[args.minecraft]
            console("list", "There are 0 of a max of")
            if args.concurrent_pairs:
                concurrent_logins(wire, port, args.login_pairs or 10, args.concurrent_pairs, console, wait_for)
            else:
                for attempt in range(1, (args.login_pairs or 10) + 1):
                    with connect(wire, port), connect(wire, port, "LegacyGuest"):
                        console("list", "There are 2 of a max of")
                    # A closed socket can precede removal from the server's player list.
                    wait_for("disconnect", "LegacyQA left the game", "LegacyGuest left the game")
                    console("list", "There are 0 of a max of")
                    print(f"Verified paired login {attempt}", flush=True)
        elif args.protection:
            wire = VERSIONS[args.minecraft]

            def churn(gameplay, owner):
                concurrent_logins(wire, port, args.churn_pairs, args.concurrent_pairs, console, wait_for,
                                  gameplay=gameplay, owner=owner if args.rejoin_trust else None,
                                  echo=bool(args.neo_echo_test_jar))

            protection(wire, port, phase, console, not args.allow_cross_claim_hoppers,
                       churn=churn if args.churn_pairs else None)
            if args.churn_pairs:
                wait_for("resident disconnect", "LegacyQA left the game", "LegacyGuest left the game")
                console("list", "There are 0 of a max of")
        elif args.vehicles:
            vehicles(VERSIONS[args.minecraft], port, console, phase == "restart")
        elif args.player_3d and args.minecraft in VERSIONS:
            player_3d(port, console, phase == "restart", directory / "plugins/GriefPreventionData/config.yml",
                      VERSIONS[args.minecraft])
        elif args.shaped_subdivisions or args.nested_subdivisions:
            shaped_subdivisions(VERSIONS[args.minecraft], port, phase, console, directory if args.nested_subdivisions else None)
        elif args.glow:
            glow(VERSIONS[args.minecraft], port, phase, console)
        elif args.claim_kit and args.minecraft in VERSIONS:
            claim_kit(VERSIONS[args.minecraft], port, phase, console, directory / "plugins/GriefPreventionData")
        elif args.menu:
            # Pre-1.17 uses the older inventory transaction protocol and a
            # different field descriptor for the menu's slot list.
            if phase == "create":
                console("gamerule spawnRadius 0")
                console("setworldspawn 100 4 100")
                console("forceload add 100 100")
                console('setblock 102 4 100 chest{Items:[{Slot:0b,id:"minecraft:diamond",Count:3b},'
                        '{Slot:1b,id:"minecraft:diamond",Count:5b}]}')
            console("execute if block 102 4 100 chest", "Test passed")
            player_session(args, port, phase)
        elif not args.boot_only:
            player_session(args, port, phase)
    finally:
        if process.poll() is None:
            try:
                process.stdin.write("stop\n")
                process.stdin.flush()
                process.wait(timeout=60)
            finally:
                if process.poll() is None:
                    process.kill()
                    process.wait()
        thread.join(5)
    if process.returncode or errors:
        raise RuntimeError(f"Server failed ({process.returncode}): {errors}")
    if args.nested_subdivisions:
        verify_saved_nested(directory, phase)
    if args.shaped_subdivisions:
        verify_saved_shape(directory, phase)
    if args.churn_pairs:
        batches = args.churn_pairs // args.concurrent_pairs
        expected = Counter({"LegacyQA": 1, "LegacyGuest": 1})
        expected.update({f"LegacyQA{i:02}": batches for i in range(2 * args.concurrent_pairs)})
        if arrivals != expected or departures != expected:
            raise RuntimeError(f"Expected {expected} sessions, got {arrivals} arrivals and {departures} departures")
        if args.normal_startup and (decisions or observed_filters):
            raise RuntimeError("Unexpected verification output at normal startup")
        print(f"Verified {sum(arrivals.values())} joins and departures by name on {phase}", flush=True)
    active = args.neo_compat or args.neo_standalone
    if args.neo_ranged:
        loader = Path(launch[0]).parent.name
        with ZipFile(args.jar) as jar:
            allowed = jar.read("gp3d-neocompat-versions.txt").decode().splitlines()
        active = loader in allowed
        expected = []
        if args.minecraft in ("26.4", "26.4.1"):
            expected = [f"{str(active).lower()} for {args.minecraft} / {loader}"]
        if decisions != expected or (not active and observed_filters):
            raise RuntimeError(f"Unexpected filter decision on {loader}: {decisions}, {observed_filters}")
    if active and not args.boot_only:
        minimum = 2 * args.login_pairs if args.login_pairs else 1
        if args.churn_pairs:
            minimum = 2 + 2 * args.churn_pairs
        if min(observed_filters["event loop"], observed_filters["server thread"]) < minimum:
            raise RuntimeError(f"Missing NeoForge filter registration evidence: {observed_filters}")


def player_session(args, port, phase):
    client = [sys.executable, CLIENT.with_name("client26.py")] if args.minecraft in VERSIONS else ["node", CLIENT]
    if args.menu:
        client = ["node", CLIENT.with_name("menu.cjs")]
    flags = ["--claim-kit"] if args.claim_kit else ["--player-3d"] if args.player_3d else []
    session = subprocess.run([*client, args.minecraft, str(port), phase, *flags], text=True,
                             stdout=subprocess.PIPE, timeout=45)
    print(session.stdout)
    if session.returncode or "Verified " + phase not in session.stdout:
        raise RuntimeError("Unverified client session")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("minecraft")
    parser.add_argument("jar", type=Path, nargs="?")
    parser.add_argument("--java", default="java")
    parser.add_argument("--installer-java", help="Java 17+ for the Quilt installer when the server needs an older JVM")
    parser.add_argument("--loader", default="0.30.2")
    parser.add_argument("--gradle-home", type=Path, default=Path(os.getenv("GRADLE_USER_HOME", Path.home() / ".gradle")))
    parser.add_argument("--platform", choices=("fabric", "quilt", "neoforge"), default="quilt")
    parser.add_argument("--server-dir", type=Path)
    parser.add_argument("--nio", action="store_true", help="Set use-native-transport=false on this disposable server")
    parser.add_argument("--no-compression", action="store_true", help="Disable the server's default packet compression")
    parser.add_argument("--concurrent-pairs", type=int, choices=range(1, 6),
                        help="Start this many pairs simultaneously in each repeated-login round")
    parser.add_argument("--churn-pairs", type=int,
                        help="Connect this many extra pairs per boot during protection checks")
    parser.add_argument("--rejoin-trust", action="store_true",
                        help="Check two visitors' inventories and swapped trust across logout and rejoin")
    parser.add_argument("--normal-startup", action="store_true",
                        help="Repeat a churn test without eager adapter linkage or Mixin diagnostics")
    parser.add_argument("--allow-cross-claim-hoppers", action="store_true",
                        help="Run the protection suite with HoppersRequireBuildTrust explicitly disabled")
    compat = parser.add_mutually_exclusive_group()
    compat.add_argument("--neo-compat", type=Path, help="Install the experimental 26.4 NeoForge login companion")
    compat.add_argument("--neo-standalone", action="store_true",
                        help="Verify the login mixin in a single experimental 26.4 NeoForge server JAR")
    compat.add_argument("--neo-ranged", action="store_true",
                        help="Check the ranged JAR's filter decision against the installed NeoForge version")
    parser.add_argument("--neo-echo-test-jar", type=Path,
                        help="Add the optional payload fixture to NeoForge 26.4/26.4.1 protection runs")
    parser.add_argument("--quilt-standalone", action="store_true",
                        help="Use the dedicated Quilt 26.4 adapter without Fabric API")
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--boot-only", action="store_true")
    mode.add_argument("--login-control", action="store_true", help="Check repeated vanilla logins without installing GP3D")
    mode.add_argument("--login-pairs", type=int, help="Check N pairs of vanilla logins with the supplied NeoForge mods")
    mode.add_argument("--menu", action="store_true", help="Test pre-1.17 open chest transfers after revocation")
    mode.add_argument("--claim-kit", action="store_true",
                      help="Test kit delivery, inventory limits, reload and cooldown persistence")
    mode.add_argument("--vehicles", action="store_true",
                      help="Test container access and damage to chest minecarts, boats and mounts")
    mode.add_argument("--player-3d", action="store_true",
                      help="Test two stacked player-owned main claims, trust, resize, cost and restart")
    mode.add_argument("--shaped-subdivisions", action="store_true",
                      help="Check shaped 3D boundaries, wheel resize, trust, persistence and 2D creation")
    mode.add_argument("--nested-subdivisions", action="store_true",
                      help="Check nesting, config reload, independent trust and deleting a shaped 3D child")
    mode.add_argument("--glow", action="store_true",
                      help="Test immediate personal and global glow refresh on active 26.3+ claim boundaries")
    mode.add_argument("--protection", action="store_true",
                      help="Check players, blocks, chests, pistons, water, TNT and (on 26.4+) entities")
    args = parser.parse_args()
    if args.churn_pairs is not None and (not args.protection or not args.concurrent_pairs or args.churn_pairs < 1):
        parser.error("--churn-pairs requires a positive count, --protection and --concurrent-pairs")
    total_pairs = 10 if args.login_control else args.login_pairs or args.churn_pairs
    if args.concurrent_pairs and (not total_pairs or total_pairs % args.concurrent_pairs):
        parser.error("--concurrent-pairs must divide the login or churn pair count (10 for --login-control)")
    if args.rejoin_trust and (not args.churn_pairs or args.churn_pairs % (3 * args.concurrent_pairs)):
        parser.error("--rejoin-trust requires groups of three --churn-pairs batches")
    if args.normal_startup and (not args.churn_pairs or args.neo_compat or args.neo_standalone or args.neo_ranged):
        parser.error("--normal-startup requires --churn-pairs without GP3D verification flags")
    if args.neo_echo_test_jar and (args.platform != "neoforge" or args.minecraft not in ("26.4", "26.4.1")
                                  or not args.churn_pairs):
        parser.error("--neo-echo-test-jar requires NeoForge 26.4 or 26.4.1 and --churn-pairs")
    if args.allow_cross_claim_hoppers and not args.protection:
        parser.error("--allow-cross-claim-hoppers requires --protection")
    if args.menu and (args.platform == "neoforge" or args.minecraft not in ("1.14", "1.14.4", "1.15.2", "1.16.5")):
        parser.error("--menu requires a Fabric or Quilt 1.14, 1.14.4, 1.15.2 or 1.16.5 test server")
    if args.neo_compat or args.neo_standalone:
        if args.platform != "neoforge" or args.minecraft not in ("26.4", "26.4.1") or args.boot_only:
            parser.error("NeoForge login compatibility requires a NeoForge 26.4 or 26.4.1 client test")
        if args.neo_standalone and not args.jar:
            parser.error("--neo-standalone requires the standalone GP3D JAR")
    if args.neo_ranged and (args.platform != "neoforge" or not args.jar):
        parser.error("--neo-ranged requires the gated NeoForge split JAR")
    if args.login_control or args.login_pairs is not None:
        if args.platform != "neoforge" or args.minecraft not in VERSIONS:
            parser.error("Paired logins require NeoForge 26.2–26.4.1")
        if args.login_control and (args.jar or args.neo_compat):
            parser.error("--login-control requires an empty mods directory")
        if args.login_pairs is not None and (args.login_pairs < 1 or not (args.jar or args.neo_compat)):
            parser.error("--login-pairs requires a positive count and a mod to test")
    elif not args.jar:
        parser.error("Supply the GP3D JAR")
    if args.quilt_standalone and (args.platform != "quilt" or args.minecraft not in ("26.4", "26.4.1")):
        parser.error("--quilt-standalone requires Quilt on 26.4 or 26.4.1")
    if args.protection and args.minecraft not in VERSIONS:
        parser.error("--protection requires a supported client26.py version")
    if args.player_3d and args.minecraft in VERSIONS and args.minecraft not in ("26.3", "26.4", "26.4.1"):
        parser.error("The two-player volume test requires 26.3, 26.4 or 26.4.1")
    if (args.shaped_subdivisions or args.nested_subdivisions) and args.minecraft not in ("26.3", "26.4", "26.4.1"):
        parser.error("Subdivision tests require 26.3, 26.4 or 26.4.1")
    if args.vehicles and args.minecraft not in ("26.3", "26.4", "26.4.1"):
        parser.error("--vehicles requires 26.3, 26.4 or 26.4.1")
    if args.glow and args.minecraft not in ("26.3", "26.4", "26.4.1"):
        parser.error("--glow requires 26.3, 26.4 or 26.4.1")
    cache = args.gradle_home / "caches/griefprevention3d"
    family = "neoforge" if args.platform == "neoforge" else "fabric"
    base = cache / (family + "-servers")
    if args.server_dir:
        base = args.server_dir.resolve()
    else:
        matches = sorted(base.glob(f"{args.minecraft}-*"))
        if len(matches) != 1:
            parser.error(f"Specify --server-dir for {args.minecraft}. Found {matches}")
        base = matches[0]
    if "eula=true" not in (base / "eula.txt").read_text().splitlines():
        raise RuntimeError("Requires the corresponding test server's eula.txt")
    print(f"Testing {args.platform} {args.minecraft} with "
          f"{'Java NIO' if args.nio else 'default transport'}, "
          f"{'no compression' if args.no_compression else 'default compression'} and "
          + (", ".join(jar.name for jar in (args.jar, args.neo_compat, args.neo_echo_test_jar) if jar)
             or "no mods"), flush=True)
    if args.normal_startup:
        print("Normal startup without GP3D Mixin diagnostics", flush=True)
    build = Path("build/modern-client-test").resolve()
    build.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=build) as temp:
        server = Path(temp) / "server"
        installed_quilt = args.quilt_standalone or args.vehicles or args.player_3d or args.shaped_subdivisions or args.nested_subdivisions
        if args.platform == "quilt" and installed_quilt and (base / "quilt-server-launch.jar").is_file():
            # An installed Quilt server can run this regression without the network installer.
            server.mkdir()
            shutil.copytree(base / "libraries", server / "libraries")
            for name in ("server.jar", "quilt-server-launch.jar", "quilt-server-launcher.properties"):
                shutil.copyfile(base / name, server / name)
            launch = ["-jar", "quilt-server-launch.jar"]
        elif args.platform == "quilt":
            installer = build / "installer.jar"
            if not installer.exists():
                with urllib.request.urlopen(INSTALLER, timeout=30) as response:
                    installer.write_bytes(response.read())
            if hashlib.sha256(installer.read_bytes()).hexdigest() != SHA256:
                raise RuntimeError("Unexpected Quilt installer")
            subprocess.run([args.installer_java or args.java, "-jar", installer, "install", "server", args.minecraft, args.loader],
                           cwd=temp, check=True, timeout=180)
            if not (server / "quilt-server-launch.jar").is_file():
                raise RuntimeError(f"Quilt installer did not create a server for {args.minecraft} and {args.loader}")
            shutil.copyfile(base / f".fabric/server/{args.minecraft}-server.jar", server / "server.jar")
            launch = ["-jar", "quilt-server-launch.jar"]
        else:
            server.mkdir()
            shutil.copytree(base / "libraries", server / "libraries")
            if args.platform == "fabric":
                shutil.copytree(base / ".fabric/server", server / ".fabric/server")
                shutil.copyfile(base / "fabric-server-launch.jar", server / "fabric-server-launch.jar")
                launch = ["-jar", "fabric-server-launch.jar"]
            else:
                argfile, = server.glob("libraries/net/neoforged/neoforge/*/unix_args.txt")
                launch = ["@" + str(argfile.relative_to(server))]
        shutil.copyfile(base / "eula.txt", server / "eula.txt")
        (server / "mods").mkdir(exist_ok=True)
        if args.platform != "neoforge" and not args.quilt_standalone:
            for jar in (base / "mods").glob("fabric*.jar"):
                shutil.copy(jar, server / "mods")
        if args.neo_compat:
            shutil.copy(args.neo_compat, server / "mods")
        if args.neo_echo_test_jar:
            shutil.copy(args.neo_echo_test_jar, server / "mods")
        if args.jar:
            shutil.copy(args.jar, server / "mods")
            config = server / "plugins/GriefPreventionData/config.yml"
            config.parent.mkdir(parents=True)
            # The flat world's sea level is -63. Allow unclaimed surface TNT damage
            # so the explosion control must succeed independently of claim protection.
            surface = "  BlockSurfaceOtherExplosions: false\n" if args.protection else ""
            hoppers = ""
            if args.protection or args.shaped_subdivisions:
                hoppers = "    HoppersRequireBuildTrust: " + ("false" if args.allow_cross_claim_hoppers else "true") + "\n"
            shaped = ("    AllowShapedClaims: false\n    AllowShapedSubClaims: true\n    Allow3DSubdivisions: true\n"
                      if args.shaped_subdivisions or args.nested_subdivisions else "")
            if args.player_3d and args.minecraft not in VERSIONS:
                shaped += "    Allow3DClaims: true\n"
            if args.nested_subdivisions:
                shaped += "    AllowNestedSubClaims: false\n"
            config.write_text(f"GriefPrevention:\n{surface}  Claims:\n    InitialBlocks: 1000\n{hoppers}{shaped}")
            metrics = server / "config/faststats/config.properties"
            metrics.parent.mkdir(parents=True)
            metrics.write_text("enabled=false\n")
        with socket.socket() as sock:
            sock.bind(("127.0.0.1", 0))
            port = sock.getsockname()[1]
        (server / "server.properties").write_text(
            f"server-ip=127.0.0.1\nserver-port={port}\nlevel-type=flat\nview-distance=3\n"
            "generate-structures=false\nspawn-protection=0\nonline-mode=false\nallow-flight=true\n"
            # The extended flat-world run otherwise lets slimes kill the
            # stationary residents. Keep survival mode and the fixture entities.
            + ("difficulty=peaceful\n" if args.churn_pairs or args.vehicles or args.player_3d or args.shaped_subdivisions or args.nested_subdivisions else "")
            + ("use-native-transport=false\n" if args.nio else "")
            + ("network-compression-threshold=-1\n" if args.no_compression else "")
            + ('white-list=false\n'
               'generator-settings={"layers":[{"block":"minecraft:stone","height":4}],"biome":"minecraft:plains"}\n'
               if args.minecraft in VERSIONS and not args.boot_only else ""))
        run(args, server, port, "create", launch)
        if args.login_control:
            print(f"PASS login control without GP3D, {args.platform}, Minecraft {args.minecraft}")
            return
        if args.login_pairs:
            print(f"PASS {args.login_pairs} paired logins, {args.platform}, Minecraft {args.minecraft}, cache {base.name}")
            return
        if args.vehicles:
            allow_container_vehicle_damage(config)
        if not args.boot_only:
            run(args, server, port, "restart", launch)
        check = ("boot" if args.boot_only else "protection and restart" if args.protection
                 else "nested subdivisions and restart" if args.nested_subdivisions
                 else "vehicle trust and restart" if args.vehicles
                 else "player volumes and restart" if args.player_3d
                 else "shaped subdivisions and restart" if args.shaped_subdivisions
                 else "glow and restart" if args.glow
                 else "menu and restart" if args.menu else "claim kit and restart" if args.claim_kit
                 else "client and restart")
        print(f"PASS {check} {args.platform}, Minecraft {args.minecraft}, cache {base.name}")


if __name__ == "__main__":
    main()
