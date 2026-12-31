"""Exercise player 3D claims, shaped subdivisions or entity protection on isolated CraftBukkit 1.7.x servers.

Run with a JDK 8 directory, server.jar, the staged Bukkit JAR, a game version
and --eula pointing to an existing accepted EULA. Uses two loopback clients
without operator permissions. Each invocation creates a fresh world.
"""
from argparse import ArgumentParser
from contextlib import ExitStack, contextmanager
from hashlib import sha256
from pathlib import Path
import re
import shutil
import socket
import struct
from subprocess import PIPE, STDOUT, Popen, TimeoutExpired, run
import sys
from tempfile import mkdtemp
import time
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT.parent / "legacy-tests"))
from protocol5 import Client, _server_status

PROTOCOLS = {"1.7.2": 4, "1.7.5": 4, "1.7.9": 5}
SHOVEL = 284
OUTLINE = [(196, 196), (203, 196), (203, 198), (199, 198), (199, 203), (196, 203)]
CHESTS = {
    "inside": (198, 4, 201),
    "bottom": (197, 3, 199),
    "below": (197, 2, 197),
    "top": (197, 6, 200),
    "above": (198, 7, 201),
    "notch": (202, 4, 201),
    "wilderness": (205, 4, 201),
}


class Player(Client):
    handshake_delay = .125

    def __init__(self, name, port, protocol, console):
        self.protocol = protocol
        self.console = console
        self.hello = True
        self.next_denial = 0
        super().__init__(name, port)
        self.slot(7)

    def send(self, packet_id, body):
        # Only the first outgoing packet is the login handshake. Everything
        # exercised here after login has the same encoding in protocols 4 and 5.
        if self.hello:
            self.hello = False
            body = bytes([self.protocol]) + body[1:]
        super().send(packet_id, body)

    def slot(self, number):
        self.send(9, struct.pack(">h", number))
        time.sleep(.15)

    def move(self, x, y, z):
        def arrived():
            return all(b <= a < b + 1 for a, b in zip(self.loc, (x, y, z)))
        if arrived():
            return
        self.console(f"tp {self.name} {x} {y} {z}")
        self.wait(arrived, f"arrive at {x} {y} {z}")
        time.sleep(.15)

    def response(self, before, action, word):
        def received():
            return any(word.lower() in re.sub("§.", "", msg).lower() for msg in self.chats[before:])
        try:
            self.wait(received, f"{action} returns {word}")
        finally:
            print(self.name, action, self.chats[before:], flush=True)

    def command(self, command, word):
        before = len(self.chats)
        self.chat(command)
        self.response(before, command, word)
        time.sleep(.3)

    def shovel(self, x, y, z, word):
        self.move(x - 1, 4, z)
        before = len(self.chats)
        self.click(x, y, z, SHOVEL)
        self.response(before, f"shovel {(x, y, z)}", word)
        time.sleep(.15)

    def chest(self, where, allowed):
        x, y, z = CHESTS[where]
        self.move(x - 1, 4, z)
        if not allowed:
            # Regular Bukkit suppresses identical errors for 10 seconds.
            # Wait so each denial proves both event handling and no window.
            time.sleep(max(0, self.next_denial - time.monotonic()))
        windows, messages = len(self.opened), len(self.chats)
        self.click(x, y, z)
        if allowed:
            self.wait(lambda: len(self.opened) > windows, f"open {where} chest")
            self.send(0x0d, self.opened[-1][:1])
        else:
            self.response(messages, f"deny {where} chest", "don't have ClaimOwner's permission")
            if self.protocol == 5:
                self.next_denial = time.monotonic() + 10.1
            self.command("/claimslist", "blocks")
            if len(self.opened) != windows:
                raise AssertionError(f"Unexpected open window for {where}")
        print(self.name, where, "opened" if allowed else "denied", flush=True)
        time.sleep(.3)


def exercise(owner, guest, console, restart, downward):
    if not restart:
        owner.move(194, 4, 195)
        owner.command("/claimkit", "received your claim kit")
        owner.slot(0)
        # Click before the 15-tick equipment reminder. Its delayed callback
        # must not discard a selection already started with the new shovel.
        owner.shovel(195, 3, 195, "claim corner set")
        time.sleep(1)
        owner.shovel(204, 3, 204, "claim created")
        owner.command("/3dssc", "3D shaped subdivision mode")
        # A raised first corner fixes the starting plane even though the
        # remaining vertices are on grass. The last point is in the L's notch.
        anchor, height = (6, 3) if downward else (3, 6)
        if downward:
            console("setblock 196 6 196 minecraft:stone")
        else:
            console("setblock 201 6 201 minecraft:stone")
        for x, z in OUTLINE:
            y = anchor if (x, z) == OUTLINE[0] else 3
            owner.shovel(x, y, z, "corner set" if owner.protocol == 4 else "shaped corner")
        owner.shovel(196, anchor, 196, f"outline closed at Y={anchor}")
        owner.shovel(201, height, 201, "shaped subdivision created")
        owner.slot(7)
        console("setblock 197 3 197 minecraft:air")
        for x, y, z in CHESTS.values():
            console(f"setblock {x} {y} {z} minecraft:chest")
        time.sleep(.4)
        guest.chest("inside", False)
        owner.move(197, 4, 201)
        owner.command("/containertrust GuestTester", "Granted GuestTester")
    owner.move(197, 4, 201)
    owner.command("/trustlist", "GuestTester")
    for location in CHESTS:
        owner.chest(location, True)
    for location in ("inside", "notch", "top", "above", "bottom", "below", "wilderness"):
        guest.chest(location, location in ("inside", "bottom", "top", "wilderness"))
    if restart:
        owner.move(197, 4, 201)
        owner.command("/untrust GuestTester", "Revoked GuestTester")
        guest.chest("inside", False)
        guest.chest("wilderness", True)
        owner.command("/claim kit", "can claim another kit in")


def player_volumes(owner, guest, console, restart):
    owner.move(198, 4, 200)
    if not restart:
        console("setblock 198 8 200 minecraft:stone")
        for client in (owner, guest):
            client.command("/claimkit", "received your claim kit")
            client.slot(0)
        owner.command("/3dc", "3D basic claims mode active")
        owner.command("/claim create 5 5 4", "3D claims must be at least 5")
        owner.command("/claim create 5 5 5", "claim created")
        guest.move(198, 9, 200)
        guest.command("/claim mode basic3d", "3D basic claims mode active")
        guest.command("/claim create 5 5 5", "claim created")
        for client in (owner, guest):
            client.slot(7)
        console("setblock 198 4 201 minecraft:chest")
        time.sleep(.4)
        guest.chest("inside", False)
        owner.command("/containertrust GuestTester", "Granted GuestTester")
    for client in (owner, guest):
        client.command("/claimslist", "75 blocks")
    owner.command("/trustlist", "GuestTester")
    guest.chest("inside", True)
    if restart:
        owner.command("/untrust GuestTester", "Revoked GuestTester")
        guest.chest("inside", False)
        guest.move(198, 9, 200)
        guest.command("/abandonclaim", "100 available claim blocks")
        owner.command("/claimslist", "75 blocks")
        owner.command("/abandonclaim", "100 available claim blocks")
        owner.slot(0)
        owner.command("/claim create 5 20", "claim created")
        owner.command("/claimslist", "0 blocks left")
        guest.move(215, 4, 216)
        console("setblock 220 7 220 minecraft:stone")
        guest.slot(0)
        guest.command("/3dclaims", "3D basic claims mode active")
        guest.shovel(216, 3, 216, "3D claim corner set")
        guest.shovel(220, 7, 220, "claim created")
        guest.command("/claimslist", "75 blocks left")


def install_entities(folder, jdk):
    source = ROOT / "src/entity"
    classes = folder / "classes"
    classes.mkdir()
    run([jdk / "bin/javac", "-J-XX:ActiveProcessorCount=2", "-encoding", "UTF-8", "-proc:none",
         "-cp", "server.jar", "-d", "classes", source / "ClassicEntities.java"], cwd=folder, check=True)
    with ZipFile(folder / "plugins/ClassicEntities.jar", "w") as fixture:
        for entry in classes.glob("ClassicEntities*.class"):
            fixture.write(entry, entry.name)
        fixture.write(source / "plugin.yml", "plugin.yml")


def check_entities(owner, guest, console, log):
    # Load both chunks before setblock. A fresh flat world leaves the air
    # above the platform clear for the five real projectile collisions.
    players = ((owner, 1023), (guest, 1033))
    for player, x in players:
        player.move(x, 4, 1024)
    for x in range(1022, 1036):
        for z in range(1023, 1026):
            console(f"setblock {x} 63 {z} minecraft:stone")
    owner.wait(lambda: log.read_text(errors="replace").count("Block placed") == 42, "stone floor")
    for player, x in players:
        player.move(x, 64, 1024)
        player.command("/claim", "claim created")

    def complete():
        text = log.read_text(errors="replace")
        if "MID ENTITIES FAIL" in text or " ERROR]" in text:
            raise AssertionError(f"Entity checks failed, see {log}")
        return "MID ENTITIES PASS" in text

    console("midentities")
    owner.wait(complete, f"entity protection checks in {log}", timeout=18)
    print("MID ENTITIES PASS", flush=True)


@contextmanager
def server(folder, java, game, attempt, entities):
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        port = sock.getsockname()[1]
    spawn = str(entities).lower()
    (folder / "server.properties").write_text(
        f"server-ip=127.0.0.1\nserver-port={port}\nonline-mode=false\nlevel-type=FLAT\nlevel-seed=12345\n"
        f"spawn-animals={spawn}\nspawn-monsters={spawn}\nallow-nether=false\nview-distance=3\nspawn-protection=0\n"
        "allow-flight=true\nmax-players=4\ngenerate-structures=false\nsnooper-enabled=false\n")
    log = folder / f"server-{attempt}.log"
    with log.open("w") as stream:
        proc = Popen([java, "-XX:ActiveProcessorCount=2", "-Djava.awt.headless=true", "-Xmx562m",
                      "-jar", "server.jar", "--nojline", "nogui"], cwd=folder,
                     stdin=PIPE, stdout=stream, stderr=STDOUT, text=True)

    def console(msg):
        proc.stdin.write(msg + "\n")
        proc.stdin.flush()

    try:
        deadline = time.monotonic() + 70
        while "Done (" not in log.read_text(errors="replace"):
            if proc.poll() is not None or time.monotonic() > deadline:
                raise AssertionError(f"Server did not finish startup, see {log}")
            time.sleep(.2)
        activation = "Classic Bukkit protection active" if PROTOCOLS[game] == 4 else "Enabling GriefPrevention3D"
        if activation not in log.read_text(errors="replace"):
            raise AssertionError(f"Missing {activation}, see {log}")
        status = _server_status(port, 5)
        if status["version"]["protocol"] != PROTOCOLS[game] or status["players"]["online"]:
            raise AssertionError(status)
        print("Boot", attempt, game, status["version"], flush=True)
        yield port, console, log
    finally:
        if proc.poll() is None:
            console("stop")
            try:
                proc.wait(timeout=25)
            except TimeoutExpired:
                proc.kill()
                proc.wait()
        proc.stdin.close()
    text = log.read_text(errors="replace")
    if proc.returncode or "Saving chunks" not in text or any(marker in text for marker in (
            "Could not pass event", "NoClassDefFoundError", "NoSuchMethodError", "NoSuchFieldError",
            "AssertionError", "Error occurred while", "Exception in thread", " ERROR]", " SEVERE]")):
        raise AssertionError(f"Unexpected server result, see {log}")


def check(jdk, server_jar, plugin, game, eula, output, downward, entities, player_3d=False):
    if "eula=true" not in eula.read_text().splitlines():
        raise ValueError("Expected an accepted EULA file")
    output.mkdir(exist_ok=True, parents=True)
    folder = Path(mkdtemp(dir=output, prefix=f"craftbukkit-{game}-"))
    print(f"Testing in {folder}", flush=True)
    (folder / "plugins").mkdir()
    for source, dest in ((server_jar, "server.jar"), (plugin, "plugins/GriefPrevention3D.jar")):
        shutil.copyfile(source, folder / dest)
        print(f"{dest} SHA-256 {sha256((folder / dest).read_bytes()).hexdigest()}", flush=True)
    shutil.copyfile(eula, folder / "eula.txt")
    if player_3d:
        config = folder / "plugins/GriefPreventionData/config.yml"
        config.parent.mkdir()
        if PROTOCOLS[game] == 4:
            config.with_name("identity.mode").write_text("name\n")
        config.write_text("GriefPrevention:\n  Claims:\n    Allow3DClaims: true\n    InitialBlocks: 100\n")
    elif PROTOCOLS[game] == 5:
        config = folder / "plugins/GriefPreventionData/config.yml"
        config.parent.mkdir()
        config.write_text("GriefPrevention:\n  Claims:\n    AllowShapedClaims: true\n    AllowShapedSubClaims: true\n")
    if entities:
        install_entities(folder, jdk)
    for attempt in range(1 if entities else 2):
        with server(folder, jdk / "bin/java", game, attempt, entities) as (port, console, log), ExitStack() as clients:
            def player(name):
                client = Player(name, port, PROTOCOLS[game], console)
                clients.callback(client.close)
                return client
            owner, guest = player("ClaimOwner"), player("GuestTester")
            if entities:
                check_entities(owner, guest, console, log)
            elif player_3d:
                player_volumes(owner, guest, console, attempt)
            else:
                exercise(owner, guest, console, attempt, downward)
    case = "entities" if entities else "3D shaped subdivision trust, height and restart"
    if player_3d:
        case = "player 3D main claims, stacked owners, trust, refunds, rectangles and shovel corners"
    print(f"PASS {game} {case}", flush=True)


if __name__ == "__main__":
    parser = ArgumentParser(description=__doc__)
    parser.add_argument("jdk", type=Path)
    parser.add_argument("server", type=Path)
    parser.add_argument("plugin", type=Path)
    parser.add_argument("game", choices=PROTOCOLS)
    parser.add_argument("--eula", required=True, type=Path)
    parser.add_argument("--output", type=Path, default=ROOT / "build/classic")
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--downward", action="store_true", help="Start at Y=6 and choose Y=3, instead of 3 to 6")
    mode.add_argument("--player-3d", action="store_true", help="Stack two player-owned 3D main claims")
    mode.add_argument("--entities", action="store_true", help="Use the Classic entity fixture on 1.7.2 or 1.7.5")
    args = parser.parse_args()
    if args.entities and PROTOCOLS[args.game] != 4:
        parser.error("--entities requires the Classic Bukkit adapter on 1.7.2 or 1.7.5")
    check(args.jdk.resolve(), args.server, args.plugin, args.game, args.eula, args.output, args.downward, args.entities, args.player_3d)
