"""Forge 1614 integration test. Isolated, local-only and never installs into an existing server."""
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
from protocol5 import FmlClient


def dependencies(root):
    for line in Path("libraries.sha256").read_text().splitlines():
        digest, relative = line.split()
        target = Path("build/runtime") / relative
        target.parent.mkdir(parents=True, exist_ok=True)
        if not target.is_file() or hashlib.sha256(target.read_bytes()).hexdigest() != digest:
            if "--offline" in sys.argv:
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


def exercise(owner, visitor, send, wait, restart):
    # At restart the saved spawn can equal the requested destination. Client.loc is replaced
    # only after the position packet has been acknowledged. Wait for both fresh packets.
    owner_spawn, visitor_spawn = owner.loc, visitor.loc
    send("tp ForgeOwner 0 4 0")
    send("tp ForgeVisitor 1 4 1")
    owner.wait(lambda: owner.loc is not owner_spawn and abs(owner.loc[0]) < 1, "owner teleport")
    visitor.wait(lambda: visitor.loc is not visitor_spawn and abs(visitor.loc[0] - 1) < 1, "visitor teleport")

    def command(args, reply):
        count = len(owner.chats)
        owner.chat("/gp3d " + args)
        owner.wait_chat(reply, since=count)

    def chest(allowed):
        count = len(visitor.opened)
        visitor.click(2, 4, 0)
        if allowed:
            visitor.wait(lambda: len(visitor.opened) > count, "container access")
            visitor.send(0x0d, visitor.opened[-1][:1])
        else:
            # The reply to a later packet is a processing barrier for the interaction.
            before = len(visitor.chats)
            visitor.chat("/gp3d blocks")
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
        visitor.chat("/gp3d blocks")
        visitor.wait_chat("Remaining", since=before)
        probe(phase)

    glowstone = b"\x59\x00"

    def outline(viewer, since, expected, columns=False):
        viewer.wait(lambda: sum(block == glowstone for _, block in viewer.blocks[since:]) >= len(expected),
                    f"{len(expected)} glowstone outline positions")
        markers = [pos for pos, block in viewer.blocks[since:] if block == glowstone]
        positions = {(x, z) for x, _, z in markers} if columns else set(markers)
        if len(markers) != len(expected) or positions != set(expected):
            raise AssertionError(f"Wrong preview positions: {markers}")

    if restart:
        probe("persisted")
        probe("reloadRails")
        command("show", "Claim #0 (81)")
        chest(True)
        probe("window")
        window = open_double()
        shift(window, 27, 3, "trusted")
        command("untrust ForgeVisitor", "Updated")
        shift(window, 28, 5, "revoked")
        chest(False)
        command("delete", "Updated")
        command("show", "No claim")
        probe("released")
        window = open_double()
        shift(window, 28, 5, "wilderness")
        command("claim 3", "Created claim")
        shift(window, 29, 7, "split")
        command("delete", "Updated")
        for kind, args in (("3d", "3d 2 3"), ("shape", "shape 0,0 6,0 6,2 2,2 2,6 0,6")):
            command(args, "Created claim")
            before = len(visitor.blocks)
            visitor.chat("/gp3d show")
            if kind == "3d":
                # Upper and lower loops plus the four corners between them.
                outline(visitor, before, {(x, y, z) for x in range(-2, 3) for y in range(4, 7) for z in range(-2, 3)
                                          if max(abs(x), abs(z)) == 2 and (y != 5 or abs(x) == abs(z))})
            else:
                # The saved fixtures change terrain heights. Check the L-shaped perimeter in X/Z.
                outline(visitor, before, {(x, z) for x in range(7) for z in range(7)
                                          if x == 0 or z == 0 or x == 6 and z <= 2 or z == 6 and x <= 2
                                          or x == 2 and z >= 2 or z == 2 and x >= 2}, columns=True)
            print(f"Verified {kind} preview after restart", flush=True)
            send("gp3dprobe " + kind)
            if kind == "3d":
                wait("GP3D hopper and minecart pulls passed")
            wait("GP3D probe passed " + kind)
            command("delete", "Updated")
        return

    command("claim 3", "Created claim #0")
    command("resize 4", "Updated")
    probe("terrain")
    # A raised stone, a source block and tall grass exercise three surface rules.
    expected = {(x, 3, z): b"\x02\x00" for x in range(-4, 5) for z in range(-4, 5)
                if max(abs(x), abs(z)) == 4}
    del expected[-4, 3, -4]
    expected[-4, 4, -4] = b"\x01\x00"
    expected[4, 3, -4] = b"\x09\x00"

    before = len(owner.blocks)
    command("show", "Claim #0 (81)")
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
    first = next(i for i, (_, block) in enumerate(packets) if block == glowstone)
    if not set(expected.items()).issubset(packets[:first]):
        raise AssertionError("Previous preview remained active when using the stick")
    before = len(owner.blocks)
    try:
        owner.wait(lambda: set(expected.items()).issubset(owner.blocks[before:]), "outline expiry", timeout=15)
    except AssertionError as failure:
        missing = set(expected.items()).difference(owner.blocks[before:])
        raise AssertionError(f"Did not restore {missing}, got {owner.blocks[before:]}") from failure
    messages = len(visitor.chats)
    visitor.chat("/gp3d blocks")
    visitor.wait_chat("Remaining", since=messages)
    if any(block == glowstone for _, block in visitor.blocks):
        raise AssertionError("Other player saw a private marker")
    print("Verified 32 private terrain markers, stick replacement and timed restoration", flush=True)
    send("gp3dprobe pvp")
    wait("GP3D probe passed pvp")
    command("pvp", "Updated")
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
    visitor.chat("/gp3d 3d 2 5")
    visitor.wait_chat("Created claim #")
    send("tp ForgeVisitor 1 4 1")
    visitor.wait(lambda: visitor.loc[0] == 1.5, "return from rail test")
    probe("rails")
    wait("GP3D moving hopper rail pickups passed")
    command("trust ForgeVisitor container", "Updated")
    chest(True)


def run(root, java, port, restart):
    process = subprocess.Popen([java, "-Xmx896m", "-XX:ActiveProcessorCount=2",
                                "-Dlog4j2.formatMsgNoLookups=true", "-jar", "forge.jar", "nogui"],
                               cwd=root, stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                               stderr=subprocess.STDOUT, text=True)
    output = queue.Queue()
    errors = []

    def read():
        for line in process.stdout:
            print(line.rstrip(), flush=True)
            if any(s in line for s in ("NoSuchFieldError", "NoSuchMethodError", "VerifyError", "AssertionError",
                                       "NoClassDefFoundError", "Exception caught during firing", "Encountered an unexpected")):
                errors.append(line)
            output.put(line)
        output.put(None)

    def send(command):
        process.stdin.write(command + "\n")
        process.stdin.flush()

    def wait(marker):
        deadline = time.monotonic() + 100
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
        for name in ("ForgeOwner", "ForgeVisitor"):
            clients.append(FmlClient(name, port))
        exercise(*clients, send, wait, restart)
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


def main():
    java, plugin, fixture, eula = sys.argv[1:5]
    if "eula=true" not in Path(eula).read_text().splitlines():
        raise RuntimeError("Supply the EULA file from your existing server")
    with tempfile.TemporaryDirectory(prefix="forge-", dir="build") as tmp:
        root = Path(tmp)
        dependencies(root)
        shutil.copyfile("build/toolchain/forge.jar", root / "forge.jar")
        shutil.copyfile("build/toolchain/minecraft.jar", root / "minecraft_server.1.7.10.jar")
        (root / "mods").mkdir()
        for jar in (plugin, fixture):
            shutil.copy(jar, root / "mods")
        shutil.copyfile(eula, root / "eula.txt")
        with socket.socket() as sock:
            sock.bind(("127.0.0.1", 0))
            port = sock.getsockname()[1]
        (root / "server.properties").write_text(
            f"server-ip=127.0.0.1\nserver-port={port}\nlevel-type=FLAT\nallow-flight=true\n"
            "view-distance=3\nspawn-protection=0\nonline-mode=false\ngenerate-structures=false\ngamemode=1\n")
        run(root, java, port, False)
        run(root, java, port, True)
        print("Forge 1614 two-player, modded automation and restart checks passed.")


if __name__ == "__main__":
    main()
