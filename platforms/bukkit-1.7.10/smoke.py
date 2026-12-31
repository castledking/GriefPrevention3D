"""Disposable 1.7.10 CraftBukkit/Spigot server test. See README.md for inputs and scope."""

import argparse
from contextlib import contextmanager
from pathlib import Path
import queue
import shutil
import socket
import struct
import subprocess
import sys
import tempfile
import threading
import time

sys.dont_write_bytecode = True
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "legacy-tests"))
from protocol5 import Client, FmlClient, check_status, disconnect_fml, fml_markers, join_fml_pair, verify_fml_markers


class HybridClient(FmlClient):
    # A 1.7.10 hybrid changes Netty handlers between handshake and login. Give it
    # several ticks to do that even when both local frames could fit in one read.
    handshake_delay = 0.4


def exercise(owner, guest, console, restart, machine):
    def probe(phase):
        console("gp3dprobe " + phase, "GP3D_PROBE_OK " + phase)

    def vertical():
        probe("claims-only")
        probe("vertical")
        owner_start, guest_start = len(owner.chats), len(guest.chats)
        probe("precise")
        # Each player owns one of the two stacked claims. The owner of each
        # removed piston receives its coordinates, including after a reload.
        for x in (5, 8):
            owner.wait_chat(f"The piston at {x}, 85, 39 exploded", since=owner_start)
            guest.wait_chat(f"The piston at {x}, 88, 32 exploded", since=guest_start)
        print("GP3D precise piston owner warnings passed", flush=True)

    def command(text, response):
        start = len(owner.chats)
        owner.chat(text)
        owner.wait_chat(response, since=start)

    def chest():
        windows = len(guest.opened)
        guest.click(8, 4, 9)
        guest.wait(lambda: len(guest.opened) > windows, "trusted chest open")
        guest.send(0x0d, guest.opened[-1][:1])  # Close Window

    def shift_diamonds(slot, amount, transaction=None, client=guest):
        # Protocol 5 Click Window, using the actual item stack in the source slot.
        number = slot + 1 if transaction is None else transaction
        body = struct.pack(">hbhbhbhh", slot, 0, number, 1, 264, amount, 0, -1)
        client.send(0x0e, client.opened[-1][:1] + body)
        console(None, f"GP3D_WINDOW_CLICK slot={slot}")

    def attack_guest(claimed=False):
        suffix = "-claimed" if claimed else ""
        owner.wait(lambda: owner.loc[0] == (8.5 if claimed else 1.5), "melee teleport")
        target = int(console("gp3dprobe melee" + suffix, "GP3D_MELEE_TARGET ").split("GP3D_MELEE_TARGET ")[1])
        owner.send(2, struct.pack(">iB", target, 1))  # Use Entity, attack.
        hit = console(None, "GP3D_MELEE cancelled=", timeout=10)
        if f"cancelled={str(claimed).lower()}" not in hit:
            raise AssertionError(hit)
        probe("hit" + suffix)

    def storage_window(kind):
        line = console(f"gp3dprobe {kind}-window", "GP3D_STORAGE_ID ")
        cart = int(line.split("GP3D_STORAGE_ID ")[1].strip())
        guest.wait(lambda: guest.loc[0] == 2.5, "storage rail teleport")
        windows = len(guest.opened)
        guest.send(2, struct.pack(">iB", cart, 0))  # Use Entity
        guest.wait(lambda: len(guest.opened) > windows, "wilderness cart open")
        shift_diamonds(0, 3, 1)
        probe("cart-enter")
        console(None, "GP3D_STORAGE_CROSS 2 -> 3")
        shift_diamonds(1, 5, 2)
        probe("cart-denied")
        command("/accesstrust GuestTester", "Granted")
        shift_diamonds(1, 5, 3)
        probe("cart-denied")
        command("/containertrust GuestTester", "Granted")
        shift_diamonds(1, 5, 4)
        probe("cart-trusted")
        command("/untrust GuestTester", "Revoked")
        shift_diamonds(2, 7, 5)
        probe("cart-revoked")
        attack_guest()
        shift_diamonds(2, 7, 6)
        probe("cart-combat")
        shift_diamonds(2, 7, 7)
        probe("cart-unprotected")
        guest.send(0x0d, guest.opened[-1][:1])
        probe("cart-finished")

    def siege():
        line = console("gp3dprobe siege-window", "GP3D_SIEGE_ID ")
        cart = int(line.split("GP3D_SIEGE_ID ")[1])
        owner.wait(lambda: owner.loc[0] == 3.5, "siege defender teleport")
        windows = len(owner.opened)
        owner.send(2, struct.pack(">iB", cart, 0))
        owner.wait(lambda: len(owner.opened) > windows, "defender opened hopper cart")
        windows = len(guest.opened)
        guest.click(1, 4, 7)
        guest.wait(lambda: len(guest.opened) > windows, "attacker opened wilderness chest")
        guest.chat("/siege ClaimOwner")
        guest.wait_chat("siege has begun")
        owner.wait_chat("under siege!")
        probe("siege-active")
        shift_diamonds(0, 5, 1, owner)
        probe("siege-cart")
        shift_diamonds(0, 3, 1)
        probe("siege-chest")
        guest.close()
        owner.wait_chat("defeated GuestTester in siege warfare!")
        shift_diamonds(0, 5, 2, owner)
        probe("siege-ended")
        owner.send(0x0d, owner.opened[-1][:1])

    if machine and restart:
        # Both callbacks must come from the saved tick queue. Read these lines
        # before issuing other console commands, even if the clients joined late.
        console(None, "GP3D queued callback ran")
        console(None, "GP3D queued callback ran")
        probe("completedSaved")
        probe("completedLive")
        probe("randomPersisted")
    probe("hoppers-on" if isinstance(guest, FmlClient) else "hoppers-off")
    # Protocol 5 Animation (arm swing). Require the real server event on both boots.
    line = console("gp3dprobe swing", "GP3D_SWING_PLAYER ")
    player_id = int(line.split("GP3D_SWING_PLAYER ")[1])
    owner.send(0x0a, struct.pack(">iB", player_id, 1))
    console(None, f"GP3D_ARM_SWING {player_id}", timeout=10)
    if not restart:
        if not isinstance(owner, FmlClient):
            for prefix, expected in (("/claim k", "kit"), ("/claimk", "/claimkit")):
                matches = owner.complete(prefix)
                print(f"Non-op completion {prefix!r}: {matches}", flush=True)
                if expected not in matches:
                    raise AssertionError(f"Missing tab suggestion {expected!r} for {prefix!r}")
        for name in ("/claimkit", "/claim kit"):
            command(name, "You received your claim kit")
            probe("kit")
    probe("setup")
    owner.wait(lambda: owner.loc[0] == 8.5, "owner teleport")
    guest.wait(lambda: guest.loc[0] == 9.5, "guest teleport")
    if restart:
        probe("restart")
        vertical()
        if machine:
            probe("hoppers")
            probe("reloadRails")
            probe("delayed")
        chest()
        attack_guest(claimed=True)
        probe("window")
        guest.wait(lambda: guest.loc[0] == 2.5, "window teleport")
        windows = len(guest.opened)
        guest.click(2, 4, 9)
        guest.wait(lambda: len(guest.opened) > windows, "open double chest")
        attack_guest()
        shift_diamonds(0, 3, 0)
        probe("window-combat")
        shift_diamonds(0, 3)
        probe("transferred")
        command("/untrust GuestTester", "Revoked")
        shift_diamonds(1, 5)
        probe("retained")
        guest.send(0x0d, guest.opened[-1][:1])
        # Check the chest denial before the cart interaction events consume
        # the same player's permission message cooldown.
        probe("setup")
        guest.wait(lambda: guest.loc[0] == 9.5, "return to single chest")
        start = len(guest.chats)
        windows = len(guest.opened)
        guest.click(8, 4, 9)
        guest.wait_chat("permission to use", since=start)
        if len(guest.opened) != windows:
            raise AssertionError("Revoked guest reopened the chest")
        storage_window("cart")
        storage_window("hopper")
        siege()
        command("/abandonclaim", "Claim abandoned")
        probe("deleted")
        # The siege test deliberately closes the attacker's socket and verifies defeat.
        return (owner,)

    probe("deny-create")
    for route in ("/claim", "/claim create 5", "/claim create 5 20", "/claim create 5 5 5", "/createclaim 5"):
        command(route, "permission to do that")
    probe("restore-create")
    # Give protocol 5's vanilla chat limit time to decay between the extra commands.
    for route, expected in (
        ("/3dc", "3D basic claims mode active"),
        ("/claim create 5 5 4", "3D claims must be at least 5"),
        ("/claim create 5 5 5", "Claim created"),
        ("/claimslist", "4975 blocks"),
        ("/claim create 5 20", "overlap"),
        ("/abandonclaim", "5000 available"),
        ("/basicclaims", "basic claim"),
    ):
        time.sleep(1.3)
        command(route, expected)
    print("GP3D player 3D permissions, height, footprint and refund passed", flush=True)
    command("/claim create 5", "Claim created")
    owner.wait(lambda: ((3, 3, 3), b"\x59\x00") in owner.blocks, "glowstone corner packet")
    owner.wait(lambda: ((4, 3, 3), b"\x29\x00") in owner.blocks, "gold border packet")
    if ((3, 3, 3), b"\x59\x00") in guest.blocks:
        raise AssertionError("Visualization leaked to another player")
    guest.click(8, 4, 9)
    guest.wait_chat("permission to use")
    if guest.opened:
        raise AssertionError("Untrusted player opened a container")
    probe("untrusted")
    probe("lightning")
    probe("ignition")
    probe("lava")
    if isinstance(guest, FmlClient):
        probe("hybrid")
        if machine:
            probe("machine")
            for allowed in ("false", "true"):
                console(None, "GP3D cached wrapper, overridden inventory and cart checks passed, allowed=" + allowed)
            result = console(None, "GP3D_MACHINE_RESULT")
            console(None, "GP3D deferred block and chest checks passed")
            probe("delayed")
            probe("readback")
            expected = "protectedWrite=false controlWrite=true protectedRead=-1 controlRead=1"
            if expected not in result:
                raise AssertionError("Hybrid machine isolation failed: " + result)
    command("/trust GuestTester", "Granted")
    chest()
    probe("trusted")
    command("/extendclaim 2", "Claim resized")
    probe("geometry")
    vertical()
    if machine:
        probe("carts")
        probe("rails")
        console(None, "GP3D moving hopper rail pickups passed")
        for phase in ("Live", "Saved"):
            probe("queue" + phase)
            console(None, "GP3D machine queued")
            console(None, "GP3D machine queued")
            probe("pending" + phase)
            if phase == "Live":
                console(None, "GP3D queued callback ran")
                console(None, "GP3D queued callback ran")
                probe("completedLive")
                probe("randomTicks")
                console(None, "GP3D random callbacks complete")
                probe("randomResult")
            else:
                # The newly enclosed chest must lose its shared stacks before shutdown.
                console(None, "GP3D retained references exercised x=38")
    return owner, guest


@contextmanager
def server_process(java, root, login_compat=None, activation_probe=None, timing="delay", expected=0):
    lines = queue.Queue()
    errors = []
    markers = fml_markers(login_compat)
    timing_marker = f"[GP3D test] activation {timing}"
    observations = 0

    def read():
        nonlocal observations
        for line in process.stdout:
            if timing_marker in line:
                observations += 1
            print(line.rstrip(), flush=True)
            for marker in markers:
                if marker in line:
                    markers[marker] += 1
            if any(marker in line for marker in (" ERROR]", "SEVERE]", "NoSuchMethodError", "AssertionError",
                                                  "NoClassDefFoundError", "NMS packet failed", "generated an exception",
                                                  "FMLIndexedMessageCodec exception", "HandshakeCompletionHandler exception",
                                                  "Attempt to double complete", "NetworkDispatcher exception",
                                                  "ClosedChannelException", "Broken pipe")):
                errors.append(line)
            lines.put(line)
        lines.put(None)

    def console(command, marker=None, timeout=90):
        if command:
            process.stdin.write(command + "\n")
            process.stdin.flush()
        if marker:
            deadline = time.monotonic() + timeout
            while True:
                try:
                    line = lines.get(timeout=max(0, deadline - time.monotonic()))
                except queue.Empty as error:
                    raise AssertionError(f"Timed out waiting for {marker}") from error
                if line is None or errors:
                    raise AssertionError(f"Server failed waiting for {marker}: {errors}")
                if marker in line:
                    return line

    options = [f"-javaagent:{Path(activation_probe).resolve()}={timing}"] if activation_probe else []
    process = subprocess.Popen([java, *options, "-Xmx768m", "-Dlog4j2.formatMsgNoLookups=true",
                                "-jar", "server.jar", "--nojline", "nogui"], cwd=root,
                               stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                               text=True, errors="replace", bufsize=1)
    reader = threading.Thread(target=read, daemon=True)
    reader.start()
    clients = []
    try:
        console(None, "Done (")
        yield console, clients
    finally:
        for client in clients:
            client.close()
        if process.poll() is None:
            console("stop")
        try:
            process.wait(timeout=25)
        except subprocess.TimeoutExpired:
            process.kill()
            process.wait()
            raise
        reader.join(timeout=2)
    if process.returncode or errors:
        raise AssertionError(f"Server exited {process.returncode} with errors: {errors}")
    verify_fml_markers(markers)
    if activation_probe:
        if observations < expected:
            raise AssertionError(f"Expected at least {expected} activations, got {observations}")
        print(f"Verified {observations} connections with activation timing {timing}")


def run(java, root, port, restart, login_compat=None):
    with server_process(java, root, login_compat) as (console, clients):
        client = HybridClient if (root / "libraries").exists() else Client
        if client is HybridClient:
            console("gp3dprobe ready", "GP3D_PROBE_OK ready")
            check_status(port)
        names = ("ClaimOwner", "GuestTester")
        if login_compat:
            join_fml_pair(port, clients, client, names)
        else:
            for name in names:
                clients.append(client(name, port))
        clients[:] = exercise(*clients, console, restart, (root / "mods/machine.jar").is_file())
        # Verify the default was persisted. On restart, exercise an explicit
        # override only after the protected inventories have been checked.
        config = root / "plugins/GriefPreventionData/config.yml"
        default, override = ("true", "false") if client is HybridClient else ("false", "true")
        key = "HoppersRequireBuildTrust: "
        contents = config.read_text()
        if contents.count(key + default) != 1:
            raise AssertionError("Unexpected generated hopper setting")
        if restart:
            config.write_text(contents.replace(key + default, key + override))
            console("gpreload", "Configuration updated")
            state = "off" if client is HybridClient else "on"
            console("gp3dprobe hoppers-" + state, "GP3D_PROBE_OK hoppers-" + state)
        # Let the server flush its outstanding writes before closing the sockets.
        # The protocol-5 disconnect and leave announcement are the same on Bukkit and FML.
        while clients:
            disconnect_fml(clients[-1], console, lambda marker: console(None, marker, timeout=5))
            clients.pop()


@contextmanager
def loopback(java_server, eula, libraries):
    if "eula=true" not in Path(eula).read_text().splitlines():
        raise ValueError("Pass an existing, accepted Minecraft server eula.txt")
    with tempfile.TemporaryDirectory(prefix="gp3d-bukkit-1710-") as work:
        root = Path(work)
        with socket.socket() as sock:
            sock.bind(("127.0.0.1", 0))
            port = sock.getsockname()[1]
        (root / "server.properties").write_text(
            f"server-ip=127.0.0.1\nserver-port={port}\nonline-mode=false\n"
            "level-type=FLAT\nlevel-seed=1234567\ngenerate-structures=false\n"
            "view-distance=3\nspawn-protection=0\nallow-nether=false\nspawn-monsters=false\n")
        for name in ("ops.json", "banned-ips.json", "banned-players.json", "whitelist.json"):
            (root / name).write_text("[]")
        (root / "bukkit.yml").write_text("settings:\n  allow-end: false\n  connection-throttle: 0\n")
        if libraries:
            shutil.copytree(libraries, root / "libraries")
        shutil.copyfile(java_server, root / "server.jar")
        shutil.copyfile(eula, root / "eula.txt")
        yield root, port


def main(java, server, plugin, probe, eula, libraries=None, machine=None, bridge=None, login_compat=None):
    with loopback(server, eula, libraries) as (root, port):
        data = root / "plugins/GriefPreventionData"
        data.mkdir(parents=True)
        (data / "config.yml").write_text("GriefPrevention:\n  Claims:\n    InitialBlocks: 5000\n"
                                         "    ClaimKitDelay: 0\n    Allow3DClaims: true\n"
                                         "    AllowShapedClaims: true\n    AllowShapedSubClaims: true\n"
                                         "    AllowNestedSubClaims: true\n"
                                         "  Siege:\n    Worlds: [world]\n"
                                         "  PvP:\n    ProtectFreshSpawns: false\n    CombatTimeoutSeconds: 3\n"
                                         "    RulesEnabledInWorld:\n      world: true\n"
                                         "    ProtectPlayersInLandClaims:\n      PlayerOwnedClaims: true\n")
        (root / "plugins/bStats").mkdir()
        (root / "plugins/bStats/config.yml").write_text("enabled: false\n")
        if machine or bridge or login_compat:
            (root / "mods").mkdir()
        if login_compat:
            if not libraries:
                raise ValueError("The FML login companion requires a hybrid server")
            shutil.copy(login_compat, root / "mods")
        if machine:
            shutil.copyfile(machine, root / "mods/machine.jar")
        if bridge:
            shutil.copyfile(bridge, root / "mods/bridge.jar")
        shutil.copyfile(plugin, root / "plugins/GriefPrevention3D.jar")
        shutil.copyfile(probe, root / "plugins/LegacyProtectionProbe.jar")
        run(java, root, port, False, login_compat)
        run(java, root, port, True, login_compat)
        print("GP3D 1.7.10 client, event and restart checks passed")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for arg in ("java", "server", "plugin", "probe", "eula"):
        parser.add_argument(arg)
    for arg in ("libraries", "machine", "bridge"):
        parser.add_argument(arg, nargs="?")
    parser.add_argument("--login-compat", help="Load the experimental FML companion and synchronize player logins")
    main(**vars(parser.parse_args()))
