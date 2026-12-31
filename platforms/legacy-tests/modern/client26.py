"""Small offline loopback client for the releases beyond minecraft-protocol's 26.1 codecs."""
from contextlib import contextmanager
import io
import socket
import struct
import sys
import time
import uuid
import zlib
from typing import NamedTuple


class Wire(NamedTuple):
    # IDs follow registration order in ConfigurationProtocols and GameProtocols.
    protocol: int
    known_packs: int
    disconnect: int
    keep_alive: int
    ping: int
    position: int
    system_chat: int
    open_screen: int
    block_ack: int
    block_update: int
    chunk_batch_finished: int
    remove_entities: int
    entity_data: int


VERSIONS = {
    "26.2": Wire(776, 14, 32, 44, 61, 72, 121, 59, 4, 8, 11, 77, 99),
    "26.3": Wire(777, 15, 32, 45, 62, 73, 124, 60, 4, 8, 11, 78, 101),
    "26.4": Wire(778, 15, 33, 46, 63, 74, 125, 61, 5, 9, 12, 79, 102),
    "26.4.1": Wire(779, 15, 33, 46, 63, 74, 125, 61, 5, 9, 12, 79, 102),
}


def varint(value):
    data = bytearray()
    while value >= 128:
        data.append(128 | (value & 127))
        value >>= 7
    data.append(value)
    return bytes(data)


def number(stream):
    value = 0
    for shift in range(0, 35, 7):
        byte = stream.read(1)
        if not byte:
            raise EOFError("Disconnected before command response")
        value |= (byte[0] & 127) << shift
        if byte[0] < 128:
            return value
    raise ValueError("Invalid VarInt")


def string(text):
    data = text.encode("utf8")
    return varint(len(data)) + data


def block_position(x, y, z):
    return struct.pack(">Q", (x & 0x3ffffff) << 38 | (z & 0x3ffffff) << 12 | (y & 0xfff))


class Client:
    def __init__(self, wire, name, sock, stream):
        self.wire = wire
        self.name = name
        self.sock = sock
        self.stream = stream
        self.state = "login"
        self.compression = None
        self.pending_compression = None
        self.sequence = 0
        self.entities = {}
        self.last_position = None
        self.markers = None

    def send(self, packet_id, payload=b""):
        packet = varint(packet_id) + payload
        if self.compression is not None:
            if len(packet) >= self.compression:
                packet = varint(len(packet)) + zlib.compress(packet)
            else:
                packet = b"\0" + packet
        self.sock.sendall(varint(len(packet)) + packet)

    def wait(self, event, expected=None):
        wire = self.wire
        deadline = time.monotonic() + 28
        # From 26.4 the server checks teleport replies against the position at
        # the start of its player tick. On loopback the initial reply can arrive
        # before that baseline is set. The first health sync comes from doTick,
        # after resetPosition. Keep reading play packets until both have arrived.
        await_tick = wire.protocol >= 778 and event == "position" and self.last_position is None
        pending_spawn = None
        while time.monotonic() < deadline:
            size = number(self.stream)
            if not 0 < size < 1 << 21:
                raise ValueError("Invalid frame length")
            payload = self.stream.read(size)
            if len(payload) != size:
                raise EOFError("Truncated packet")
            frame = io.BytesIO(payload)
            if self.compression is not None:
                length = number(frame)
                if length:
                    if not self.compression <= length <= 8 << 20:
                        raise ValueError(f"Invalid uncompressed size {length}")
                    codec = zlib.decompressobj()
                    decoded = codec.decompress(frame.read(), length + 1)
                    if not codec.eof or codec.unused_data or len(decoded) != length:
                        raise ValueError("Invalid compressed packet")
                    frame = io.BytesIO(decoded)
            packet_id = number(frame)
            if self.state == "play" and self.markers is not None:
                start = frame.tell()
                self.markers.observe(wire, packet_id, frame)
                frame.seek(start)  # let the existing entity tracker process the same packet
            if self.state == "login":
                if packet_id == 2:  # login finished
                    # 26.4+ applies the compression option only after the uncompressed login ACK.
                    if wire.protocol >= 778:
                        expected_options = 2 if self.pending_compression is not None else 0
                        if payload[-1] != expected_options:
                            raise ValueError("Unexpected offline login options")
                    self.send(3)
                    self.compression = self.pending_compression
                    self.state = "configuration"
                    if wire.protocol >= 778:
                        # Client brand and settings normally precede the known-pack reply.
                        self.send(2, string("minecraft:brand") + string("vanilla"))
                        self.send(0, string("en_us") + bytes([3, 0, 1, 127, 1, 0, 1, 0]))
                elif packet_id == 3:
                    self.pending_compression = number(frame)
                    if wire.protocol < 778:
                        self.compression = self.pending_compression
                elif packet_id == 4:  # no client mod support
                    self.send(2, varint(number(frame)) + b"\0")
                else:
                    raise RuntimeError(f"Unexpected offline login packet {packet_id}: {frame.read(256)!r}")
            elif self.state == "configuration":
                if packet_id == 2:
                    raise RuntimeError(f"Configuration rejected: {frame.read(256)!r}")
                if packet_id in (4, 5):  # keep-alive and ping
                    self.send(packet_id, frame.read())
                elif packet_id == wire.known_packs:
                    # Vanilla knows this release's core pack, never the loader's additional packs.
                    release = next(version for version, profile in VERSIONS.items() if profile == wire)
                    core = string("minecraft") + string("core") + string(release)
                    if not number(frame) or frame.read(len(core)) != core:
                        raise ValueError("Missing vanilla core pack")
                    self.send(7, varint(1) + core)
                elif packet_id == 3:  # finish configuration
                    self.send(3)
                    self.state = "play"
            elif packet_id == wire.disconnect:
                raise RuntimeError(f"Disconnected: {frame.read(256)!r}")
            elif event == "commands" and packet_id == (17 if wire.protocol >= 778 else 16):
                # The server sends a fresh command tree after /gpreload. Check the literal's
                # length-prefixed name in the commands packet independently of executing it.
                if string(expected) in frame.read():
                    print(f"Verified /{expected} in the refreshed client command tree", flush=True)
                    return
            elif packet_id == wire.chunk_batch_finished and wire.protocol >= 777:
                self.send(11, struct.pack(">f", 8.0))
            elif packet_id == 1 and wire.protocol >= 777:  # add entity
                entity = number(frame)
                frame.read(16)  # UUID
                number(frame)  # entity type
                position = struct.unpack(">ddd", frame.read(24))
                self.entities[position] = entity
                if event == "spawn" and position == expected:
                    return
            elif packet_id == wire.keep_alive:
                self.send(28, frame.read())
            elif packet_id == wire.ping:
                self.send(45, frame.read())
            elif await_tick and packet_id == 107:  # 26.4 / 26.4.1 set health
                await_tick = False
                if pending_spawn is not None:
                    teleport, self.last_position = pending_spawn
                    self.send(0, teleport)
                    return
            elif packet_id == wire.position:
                # 26.3+ echoes XYZ and yaw/pitch for absolute teleports. Skip velocity.
                teleport = varint(number(frame))
                pose = frame.read(56)
                if wire.protocol >= 777:
                    teleport += pose[:24] + pose[48:]
                if await_tick:
                    if pending_spawn is not None:
                        raise RuntimeError(f"Second spawn teleport before first tick for {self.name}")
                    pending_spawn = teleport, struct.unpack(">ddd", pose[:24])
                    continue
                self.send(0, teleport)
                if event == "position":
                    position = struct.unpack(">ddd", pose[:24])
                    if expected is not None and position != expected:
                        if position == self.last_position:
                            continue  # a repeated spawn correction can precede the requested teleport
                        raise RuntimeError(f"Unexpected {self.name} teleport to {position}")
                    self.last_position = position
                    return
            elif packet_id == wire.open_screen:
                window = number(frame)
                title = frame.read()
                if event == "cart" and b"entity.minecraft.chest_minecart" in title:
                    return window
                if event not in ("chest", "hold chest") or b"container.chest" not in title:
                    raise RuntimeError(f"Unexpected screen {title!r} for {self.name} while waiting for {event}")
                if event == "hold chest":
                    return window
                self.send(19, varint(window))  # close container
                return
            elif packet_id == wire.block_ack:
                if event == "ack" and number(frame) == expected:
                    return
            elif packet_id == wire.system_chat:
                data = frame.read()
                print(f"{self.name} system chat: {data[:512]!r}", flush=True)
                if event == "chat" and expected in data.lower():
                    return
        raise TimeoutError(f"No {event} matching {expected!r} for {self.name}")

    def command(self, command, expected):
        self.send(7, string(command))
        self.wait("chat", expected)

    def enter_test_area(self, console, z):
        # Require a new position before the first interaction. A correction to
        # the previous logout position must not acknowledge this teleport.
        x = 100.25 if self.last_position == (100.5, -60, z) else 100.5
        console(f"tp {self.name} {x} -60 {z} 0 0")
        self.wait("position", (x, -60, z))

    def verify_step(self, console):
        # Check both ends of a real client move independently of the setup TP.
        x, y, z = self.last_position

        def check(at):
            console(f"execute if entity @a[name={self.name},x={at},y={y},z={z},distance=..0.001]", "Test passed")

        check(x)
        x += 0.125
        self.send(30, struct.pack(">dddB", x, y, z, 1))  # move player, on ground
        self.command("claimslist", b"1000 total")  # flush movement on this connection
        check(x)
        self.last_position = (x, y, z)
        print(f"Verified player movement for {self.name}", flush=True)

    def chest(self, allowed, rate_limited=False, hold=False, *, claims_total=1000):
        # Main hand, packed BlockPos, west face, local hit coordinates, two flags, sequence.
        self.sequence += 1
        hit = block_position(102, -60, 100) + struct.pack(">Bfff??", 4, 0, 0.5, 0.5, False, False)
        self.send(66, varint(0) + hit + varint(self.sequence))
        if hold:
            return self.wait("hold chest")
        if allowed:
            self.wait("chest")
        else:
            if rate_limited:
                self.wait("ack", self.sequence)
            else:
                self.wait("chat", b"permission to use that")
            # Flush any screen queued after the denial with another server round trip.
            self.command("claimslist", f"{claims_total} total".encode())
        print(f"Verified chest {'open' if allowed else 'denied'} for {self.name}", flush=True)

    def shift_click(self, window, slot):
        # Quick move, no predicted slot changes and an empty carried stack.
        # A state ID of zero requests a full resync if the server is ahead.
        self.send(18, varint(window) + varint(0) + struct.pack(">hbBBB", slot, 0, 1, 0, 0))
        self.command("claimslist", b"1000 total")  # barrier on the same connection

    def break_torch(self, console, allowed):
        # START_DESTROY_BLOCK against an instant-break block. Never infer a denial from silence.
        self.sequence += 1
        self.send(41, varint(0) + block_position(102, -60, 102) + b"\x01" + varint(self.sequence))
        self.wait("ack", self.sequence)
        block = "air" if allowed else "torch"
        console(f"execute if block 102 -60 102 minecraft:{block}", "Test passed")
        print(f"Verified torch {'broken' if allowed else 'protected'} for {self.name}", flush=True)

    def entity_at(self, position):
        if position not in self.entities:
            self.wait("spawn", position)
        return varint(self.entities[position])

    def interact(self, position):
        # INTERACT with the main hand, a hit 0.25 blocks up and no secondary action.
        # LpVec3 packs scale 1 and three 15-bit components into a little-endian short and a big-endian int.
        packed = 1 | (16383 << 3) | (20479 << 18) | (16383 << 33)
        hit = struct.pack("<H", packed & 0xffff) + struct.pack(">I", packed >> 16)
        self.send(26, self.entity_at(position) + b"\0" + hit + b"\0")

    def take_boots(self, console, allowed):
        self.interact((101.5, -60, 101.5))
        self.command("claimslist", b"1000 total")  # flush the interaction before sampling equipment
        holder = "entity LegacyGuest weapon.mainhand" if allowed else "entity @e[type=armor_stand,limit=1] armor.feet"
        console(f"execute if items {holder} minecraft:iron_boots", "Test passed")
        if allowed:
            console("execute unless items entity @e[type=armor_stand,limit=1] armor.feet *", "Test passed")
        print(f"Verified armor stand {'unequipped' if allowed else 'protected'}", flush=True)

    def hit_cow(self, console, allowed):
        self.send(1, self.entity_at((99.5, -60, 102.5)))  # ATTACK
        self.command("claimslist", b"1000 total")
        console("execute if entity @e[type=cow,tag=gp3d_test]", "Test passed")
        check = "unless" if allowed else "if"
        console(f"execute {check} entity @e[type=cow,tag=gp3d_test,nbt={{Health:10.0f}}]", "Test passed")
        print(f"Verified cow {'damaged' if allowed else 'protected'}", flush=True)


@contextmanager
def connect(wire, port, name="LegacyQA"):
    host = "127.0.0.1"
    with socket.create_connection((host, port), 15) as sock, sock.makefile("rb") as stream:
        client = Client(wire, name, sock, stream)
        player_id = (uuid.UUID("feb411d4-f1b6-445c-8071-ae9d472fa058") if name == "LegacyQA"
                     else uuid.uuid5(uuid.NAMESPACE_DNS, name))
        client.send(0, varint(wire.protocol) + string(host) + struct.pack(">H", port) + varint(2))
        client.send(0, string(name) + player_id.bytes)
        client.wait("position")
        client.send(44)  # player loaded
        yield client
        # Drain queued chunks to avoid a connection reset on clean quit.
        sock.shutdown(socket.SHUT_WR)
        sock.settimeout(3)
        while stream.read(65536):
            pass


def play(wire, port, phase):
    command, expected = {"create": ("claim create 5", b"claim created!"),
                         "restart": ("claimslist", b" = 879 blocks")}[phase]
    with connect(wire, port) as player:
        player.command(command, expected)
    print("Verified " + phase)


class Markers:
    """Watch clientbound boundary packets, including the glowing entity flag."""
    def __init__(self):
        self.blocks = {}
        self.displays = {}
        self.display_metadata = {}
        self.glowing = set()
        self.spawns = 0

    def observe(self, wire, packet, frame):
        if packet == wire.block_update:
            pos = frame.read(8)
            self.blocks[pos] = number(frame)
        elif packet == 1:  # add entity
            entity = number(frame)
            frame.read(16)
            if number(frame) == 15:  # minecraft:block_display
                self.displays[entity] = struct.unpack(">ddd", frame.read(24))
                self.spawns += 1
        elif packet == wire.entity_data:  # shared flags are first (index 0, byte serializer)
            entity = number(frame)
            if entity in self.displays and frame.read(2) == b"\x00\x00":
                if frame.read(1)[0] & 0x40:
                    self.glowing.add(entity)
                    self.display_metadata[entity] = frame.read()
                else:
                    self.glowing.discard(entity)
        elif packet == wire.remove_entities:
            for _ in range(number(frame)):
                entity = number(frame)
                self.displays.pop(entity, None)
                self.display_metadata.pop(entity, None)
                self.glowing.discard(entity)


def glow(wire, port, phase, console, *, paper=False):
    # The sole claim is 11 x 11 in a stone flat world. Draw it once per connection.
    corners = {(x, -61, z) for x in (95, 105) for z in (95, 105)}
    nibs = {(x, -61, z) for x in (96, 104) for z in (95, 105)}
    boundary = corners | nibs | {(z, y, x) for x, y, z in nibs}
    positions = {block_position(*pos) for pos in boundary}
    if not paper:
        if phase == "create":
            console("forceload add 80 80 127 127", "Marked 9 chunks")
        console("tick sprint 50", "Sprint completed")
    with connect(wire, port) as owner, connect(wire, port, "LegacyGuest") as staff:
        owner.enter_test_area(console, 100.5)
        staff.enter_test_area(console, 101.5)
        if phase == "create":
            console("op LegacyGuest", "Made LegacyGuest a server operator")
        if paper:
            time.sleep(.75)  # Paper tracks real displays only after the client receives its chunks.
        owner.markers = markers = Markers()
        staff.markers = observer = Markers()
        if phase == "create":
            owner.command("claim create 5", b"claim created!")
        else:
            # Inspect the saved claim once. Every subsequent update must come from the toggle alone.
            console("give LegacyQA stick", "Gave ")
            console("execute if items entity LegacyQA weapon.mainhand minecraft:stick", "Test passed")
            owner.sequence += 1
            hit = block_position(102, -61, 100) + struct.pack(">Bfff??", 1, .5, 1, .5, False, False)
            owner.send(66, varint(0) + hit + varint(owner.sequence))
            owner.wait("chat", b"claimed by legacyqa")
        if paper:
            time.sleep(.5)  # Paper schedules the initial visualization after the command reply.
        owner.command("claimslist", b" = 879 blocks")  # flush updates after the creation message
        blocks = {pos: markers.blocks.get(pos) for pos in positions}
        corner_states = {blocks[block_position(*pos)] for pos in corners}
        nib_states = {blocks[block_position(*pos)] for pos in boundary - corners}
        if (None in blocks.values() or len(corner_states) != 1 or len(nib_states) != 1
                or corner_states == nib_states):
            raise RuntimeError(f"Missing corner or nib block updates, received {markers.blocks}")

        def verify(label, enabled):
            if paper:
                time.sleep(.5)  # The viewer's scheduler and the Paper entity tracker each tick separately.
            owner.command("claimslist", b"1000 total")
            staff.command("claimslist", b"1000 total")
            expected = boundary if enabled else set()
            if (set(markers.displays.values()) != expected or len(markers.displays) != len(expected)
                    or markers.glowing != set(markers.displays)):
                raise RuntimeError(f"{label}: incorrect displays {markers.displays}, glowing {markers.glowing}")
            if any(markers.blocks[pos] != state for pos, state in blocks.items()):
                raise RuntimeError(f"{label}: lost fake blocks")
            if observer.spawns or positions.intersection(observer.blocks):
                raise RuntimeError(f"{label}: marker leaked to another client")
            print(f"Verified {label}: 12 private markers, {len(expected)} glowing displays", flush=True)

        verify(phase, False)
        if phase == "create":
            staff.command("gpglow on", b"glow enabled globally")
            verify("global on", True)
            owner.command("claim glow off", b"glow disabled")
            verify("personal off", False)
            staff.command("gpglow off", b"glow disabled globally")
            staff.command("gpglow on", b"glow enabled globally")
            verify("personal opt-out across global toggle", False)
        else:
            owner.command("claimglow on", b"glow enabled")
            verify("personal on with persisted global setting", True)
            staff.command("gpglow toggle", b"glow disabled globally")
            verify("global toggle", False)
        if markers.spawns != len(boundary):
            raise RuntimeError(f"Expected one display per marker, saw {markers.spawns} spawns")


def click(client, x, y, z):
    client.sequence += 1
    hit = block_position(x, y, z) + struct.pack(">Bfff??", 1, .5, 1, .5, False, False)
    client.send(66, varint(0) + hit + varint(client.sequence))


def vertical_player_boundaries(console):
    """Compare crossings at -55/-56 with movement in one claim and flow in wilderness."""
    def set_block(x, y, z, block):
        console(f"setblock {x} {y} {z} {block}", "Changed the block")

    for z, y in ((98, -54), (102, -53)):
        set_block(98, y - 1, z, "stone")
        set_block(98, y, z, "piston[facing=down]")
        set_block(98, y + 1, z, "redstone_block")
    for x in (102, 106):
        for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            console(f"fill {x + dx} -60 {102 + dz} {x + dx} -55 {102 + dz} glass", "filled")
        set_block(x, -55, 102, "water")
    time.sleep(1)
    for x, y, z, block in ((98, -55, 102, "stone"), (98, -56, 98, "air"), (98, -55, 98, "stone"),
                           (106, -56, 102, "water"), (102, -56, 102, "air")):
        console(f"execute if block {x} {y} {z} {block}", "Test passed")
    console("fill 97 -60 97 107 -52 103 air", "filled")
    print("PASS piston and water across the two owners' floors, with positive controls", flush=True)


def verify_3d_glow(owner, observer, console, floors):
    """Compare both packet layers with real block states from this server version."""
    console("setblock 96 -60 100 glowstone", "Changed the block")
    console("setblock 96 -60 101 gold_block", "Changed the block")
    time.sleep(.75)  # The preview and entity tracker run on separate ticks.
    owner.command("claimslist", b" = 975 blocks")
    observer.command("claimslist", b"1000 total")
    view = owner.markers
    glowstone = view.blocks[block_position(96, -60, 100)]
    gold = view.blocks[block_position(96, -60, 101)]
    console("fill 96 -60 100 96 -60 101 air", "filled")

    corners, nibs = set(), set()
    for floor in floors:
        for x in (98, 102):
            for z in (98, 102):
                for y in (floor, floor + 4):
                    corners.add((x, y, z))
                    nibs.add((99 if x == 98 else 101, y, z))
                    nibs.add((x, y, 99 if z == 98 else 101))
                    nibs.add((x, y + 1 if y == floor else y - 1, z))
    expected = corners | nibs
    for pos in expected:
        state = glowstone if pos in corners else gold
        if view.blocks.get(block_position(*pos)) != state:
            raise RuntimeError(f"Incorrect fake block at {pos}")
    actual = set(view.displays.values())
    if actual != expected or len(view.displays) != len(expected) or view.glowing != set(view.displays):
        raise RuntimeError(f"3D glow mismatch: missing {expected - actual}, extra {actual - expected}, "
                           f"{len(view.glowing)} glowing of {len(view.displays)} displays")
    for entity, pos in view.displays.items():
        # BlockDisplay's final metadata entry is block state (index 23, serializer 14).
        state = glowstone if pos in corners else gold
        if not view.display_metadata[entity].endswith(b"\x17\x0e" + varint(state) + b"\xff"):
            raise RuntimeError(f"Glow display covers the fake block with the wrong material at {pos}")
    if observer.markers.spawns or any(block_position(*p) in observer.markers.blocks for p in expected):
        raise RuntimeError("3D preview leaked to another player")
    owner.markers = observer.markers = None
    print(f"PASS private 3D glow matches {len(corners)} glowstone corners and {len(nibs)} gold nibs", flush=True)


def allow_container_vehicle_damage(config):
    contents = config.read_text()
    if contents.count("VehiclesRequireBuildTrust: true") != 1:
        raise RuntimeError("Missing default build trust requirement")
    config.write_text(contents.replace("VehiclesRequireBuildTrust: true", "VehiclesRequireBuildTrust: false"))


def vehicles(wire, port, console, restart):
    """Attack each vehicle twice, first with container trust and then with build trust."""
    with connect(wire, port) as owner, connect(wire, port, "LegacyGuest") as guest:
        owner.enter_test_area(console, 99.5)
        guest.enter_test_area(console, 100.5)
        if not restart:
            owner.command("claim create 5", b"claim created!")
            owner.command("containertrust LegacyGuest", b"permission to access containers")
        # A single fully charged hit must destroy each target. Check the same target
        # again with build trust to rule out missed hits, range or immunity.
        console("attribute LegacyGuest minecraft:attack_damage base set 60")

        def attack(target):
            console("tick sprint 25", "Sprint completed")
            guest.send(1, target)  # ServerboundAttackPacket
            guest.command("claimslist", b"1000 total")
            console("tick sprint 25", "Sprint completed")

        for kind, x in (("chest_minecart", 100.5), ("oak_boat", 99.5), ("horse", 101.5)):
            position = (x, -60, 102.5)
            # Keep the horse at full health so random regeneration cannot change the assertion.
            extra = ',NoAI:1b,attributes:[{id:"minecraft:max_health",base:5d}],Health:5f' if kind == "horse" else ""
            console(f'summon {kind} {x} -60 102.5 {{Tags:["probe"]{extra}}}', "Summoned")
            console("data get entity @e[tag=probe,limit=1] Pos")
            target = guest.entity_at(position)
            if kind == "horse":
                console("execute if entity @e[tag=probe,nbt={Health:5f}]", "Test passed")
            if kind == "chest_minecart":
                guest.interact(position)
                guest.send(19, varint(guest.wait("cart")))
                print("PASS container trust opens the chest minecart", flush=True)
            attack(target)
            if not restart:
                console("execute if entity @e[tag=probe]", "Test passed")
                if kind == "horse":
                    console("execute if entity @e[tag=probe,nbt={Health:5f}]", "Test passed")
                owner.command("trust LegacyGuest", b"permission to build in this claim")
                attack(target)
            console("execute unless entity @e[tag=probe]", "Test passed")
            # A saved drop at the same coordinates can be mistaken for a new cart on restart.
            console("kill @e[type=item]")
            console("clear LegacyGuest")
            if not restart:
                owner.command("untrust LegacyGuest", b"revoked")
                owner.command("containertrust LegacyGuest", b"permission to access containers")
            print(f"PASS {kind} damage with VehiclesRequireBuildTrust={not restart}", flush=True)


def player_3d(port, console, restart, config, wire, *, paper=False):
    """Stack independently owned main claims with two non-operator players."""
    reloaded = "Configuration updated" if paper else "messages, settings and command aliases reloaded"

    def move(player, x, y, z):
        console(f"tp {player.name} {x + .5} {y} {z + .5}")
        player.wait("position", (x + .5, y, z + .5))

    def chest(player, y, allowed):
        # Reach both sides of the boundary from the same standing position.
        console(f"setblock 101 {y} 100 chest", "Changed the block")
        click(player, 101, y, 100)
        if allowed:
            player.wait("chest")
        else:
            player.wait("ack", player.sequence)
            # An unexpected open-screen packet, even after the ack, fails this round trip.
            player.command("claimslist", b"1000 total")
        console(f"setblock 101 {y} 100 air", "Changed the block")

    console("difficulty peaceful")  # Keep slimes out of the flat world's interaction tests.
    with connect(wire, port) as lower, connect(wire, port, "LegacyGuest") as upper:
        lower.enter_test_area(console, 100.5)
        upper.enter_test_area(console, 101.5)
        if not restart:
            for player in (lower, upper):
                console(f"give {player.name} golden_shovel", "Gave 1")
            lower.command("claim create 5 5 5", b"3d player claims are disabled")
            original = config.read_text()
            if original.count("Allow3DClaims: false") != 1:
                raise RuntimeError("Expected player 3D claims to be disabled by default")
            config.write_text(original.replace("Allow3DClaims: false", "Allow3DClaims: true"))
            console("gpreload", reloaded)
            lower.command("claim mode basic3d", b"3d basic claims mode active")
            for dims in ("4 5 5", "5 4 5", "5 5 4"):
                lower.command("claim create " + dims, b"3d claims must be at least 5")
            lower.command("claim create 5 5", b"at least 100 total claim blocks")
            lower.command("claim create 41 25 5", b"need 25 more blocks")
            if paper:
                lower.markers, upper.markers = Markers(), Markers()
            lower.command("claim create 5 5 5", b"claim created!")
            if paper:
                verify_3d_glow(lower, upper, console, (-60,))
            # Y -56 is still inside the lower volume. Starting at -55 must fit.
            move(upper, 100, -56, 100)
            upper.command("claim create 5 5 5", b"overlap")
            move(upper, 100, -55, 100)
            upper.command("claim create 11 10", b"overlap")
            # Turning off basic claims alone makes the implicit rectangle a volume.
            # Keep the new policy and this claim on disk for the restart checks.
            if original.count("AllowBasicClaims: true") != 1 or original.count("Maximum3DClaimHeight: 0") != 1:
                raise RuntimeError("Expected ordinary claims and unlimited 3D height by default")
            config.write_text(original.replace("AllowBasicClaims: true", "AllowBasicClaims: false")
                              .replace("Maximum3DClaimHeight: 0", "Maximum3DClaimHeight: 6"))
            console("gpreload", reloaded)
            upper.command("claim create 5 5 7", b"3d claims can be at most 6")
            upper.command("claim create 5 5", b"claim created!")
            for player in (lower, upper):
                console(f"clear {player.name} golden_shovel", "Removed 1 item")
            print("PASS default-off setting, 3D minima, overlap and required 3D rectangle above a neighbor", flush=True)

        elif paper:
            # Pillars end exactly at a corner on each side of the shared boundary.
            # A terrain-snapped vertical nib could replace either corner with gold.
            console("fill 98 -60 98 98 -56 98 red_mushroom_block", "filled")
            console("fill 102 -60 102 102 -55 102 red_mushroom_block", "filled")
            console("give LegacyQA stick", "Gave ")
            lower.send(43, b"\x20")  # Player input, shift held.
            time.sleep(.75)
            for player in (lower, upper):
                player.command("claimslist", b" = 975 blocks")
                player.markers = Markers()
            click(lower, 101, -61, 100)
            lower.wait("chat", b"found 2 land claims")
            lower.send(43, b"\x00")
            verify_3d_glow(lower, upper, console, (-60, -55))
            console("clear LegacyQA stick", "Removed 1 item")
            console("fill 98 -60 98 98 -56 98 air", "filled")
            console("fill 102 -60 102 102 -55 102 air", "filled")

        for player, z in ((lower, 100), (upper, 101)):
            move(player, 100, -56, z)
            player.command("claimslist", b" = 975 blocks")
        chest(lower, -56, True)
        chest(upper, -55, True)
        chest(lower, -55, False)
        chest(upper, -56, restart)
        vertical_player_boundaries(console)
        if not restart:
            lower.command("containertrust LegacyGuest", b"permission to access containers")
            chest(upper, -56, True)
            # Simulate an existing data folder with the stock pre-feature mode aliases.
            aliases = config.with_name("alias.yml")
            if aliases.is_file():
                aliases.write_text(aliases.read_text()
                                   .replace(", 3dbasicclaims, 3dclaims, 3dc, basicclaims3d]", "]")
                                   .replace("            basic3d: [basic3d]\n", ""))
            print("PASS each owner paid 25 blocks and controls the correct layer", flush=True)
            return

        lower.command("untrust LegacyGuest", b"revoked")
        chest(upper, -56, False)
        lower.command("abandonclaim", b"1000 available claim blocks")
        chest(lower, -55, False)
        move(upper, 100, -55, 101)
        upper.command("abandonclaim", b"1000 available claim blocks")
        print("PASS persisted layers, trust, revocation and independent refunds", flush=True)

        required = config.read_text()
        for option in ("AllowBasicClaims: false", "Allow3DClaims: false", "Maximum3DClaimHeight: 6"):
            if required.count(option) != 1:
                raise RuntimeError(f"Required 3D policy lost across restart: {option}")
        config.write_text(required.replace("AllowBasicClaims: false", "AllowBasicClaims: true")
                          .replace("Allow3DClaims: false", "Allow3DClaims: true")
                          .replace("Maximum3DClaimHeight: 6", "Maximum3DClaimHeight: 0"))
        console("gpreload", reloaded)
        move(lower, 130, -60, 100)
        move(upper, 130, -50, 100)
        for player in (lower, upper):
            console(f"give {player.name} golden_shovel", "Gave 1")
        lower.command("claim create 11 10", b"claim created!")
        lower.command("claimslist", b" = 890 blocks")
        upper.command("claim create 5 5 5", b"overlap")
        lower.command("abandonclaim", b"1000 available claim blocks")
        for alias in ("3dbasicclaims", "3dclaims", "basicclaims3d", "3dc"):
            time.sleep(1.1)  # Let the non-op command spam counter drain between aliases.
            lower.command(alias, b"3d basic claims mode active")
        console("setblock 132 -57 102 stone", "Changed the block")
        click(lower, 128, -61, 98)
        lower.wait("chat", b"3d claim corner set")
        click(lower, 132, -57, 102)
        lower.wait("chat", b"claim created!")
        lower.command("claimslist", b" = 975 blocks")
        upper.command("claim create 5 5 5", b"claim created!")
        print("PASS 11 × 10 column and 5 × 5 × 5 player shovel claim", flush=True)
        console("tp LegacyQA 130.5 -60 100.5 0 -90")
        lower.wait("position", (130.5, -60, 100.5))
        # The lower claim ends at -57. Extending it to -51 changes no footprint.
        lower.command("extendclaim 6", b"975 available")
        lower.command("extendclaim 1", b"overlap")
        lower.command("extendclaim -7", b"3d claims must be at least 5")
        print("PASS vertical resizing keeps the same cost, respects the minimum and stops at the next owner", flush=True)
        enabled = config.read_text()
        pricing = "Use2DClaimBlockCostFor3DClaims"
        if enabled.count(f"{pricing}: true") != 1:
            raise RuntimeError("Expected footprint pricing by default in the generated config")
        config.write_text(enabled.replace(f"{pricing}: true", f"{pricing}: false"))
        console("gpreload", reloaded)
        # The shovel claim now spans -61 through -51. Its neighbor is still five blocks tall.
        for player, cost in ((lower, 275), (upper, 125)):
            player.command("claimslist", f"(-{cost} blocks)".encode())
            player.wait("chat", f" = {1000 - cost} blocks".encode())

        console("tp LegacyGuest 148.5 -60 100.5 0 -90")
        upper.wait("position", (148.5, -60, 100.5))
        upper.command("claim create 5 5 36", b"need 25 more blocks")
        upper.command("claim create 5 5 34", b"claim created!")
        upper.command("claimslist", b" = 25 blocks")
        upper.command("extendclaim 2", b"need 25 more")
        upper.command("extendclaim 1", b" 0 available claim blocks")
        upper.command("abandonclaim", b"875 available claim blocks")
        time.sleep(4.1)  # Allow four more commands through the non-op spam limiter.
        upper.command("claim create 11 10", b"claim created!")
        upper.command("claimslist", b" = 765 blocks")
        upper.command("abandonclaim", b"875 available claim blocks")
        print("PASS volume pricing on reload, creation and resize limits, full refund and unchanged 2D cost", flush=True)

        # Restore footprint pricing on both existing claims without restarting the server.
        config.write_text(enabled.replace("Minimum3DClaimSize: 5", "Minimum3DClaimSize: 6"))
        console("gpreload", reloaded)
        lower.command("claimslist", b" = 975 blocks")
        upper.command("claim create 5 6 6", b"3d claims must be at least 6")
        config.write_text(enabled.replace("Allow3DClaims: true", "Allow3DClaims: false"))
        console("gpreload", reloaded)
        upper.command("claim mode basic3d", b"3d player claims are disabled")
        console("clear LegacyGuest golden_shovel", "Removed 1 item")
        move(upper, 130, -51, 101)
        console("setblock 131 -51 100 chest", "Changed the block")
        click(upper, 131, -51, 100)
        upper.wait("ack", upper.sequence)
        upper.command("claimslist", b" = 975 blocks")
        print("PASS custom minimum and existing claim protection after disabling creation", flush=True)

        # Keep a basic claim and a player volume taller than the new limit through a policy change.
        console("tp LegacyQA 166.5 -60 100.5 0 0")
        lower.wait("position", (166.5, -60, 100.5))
        lower.command("claim create 11 10", b"claim created!")
        config.write_text(required)
        console("gpreload", reloaded)
        lower.command("extendclaim 1", b"only 3d main claims are enabled")
        move(upper, 166, -40, 100)
        console("give LegacyGuest golden_shovel", "Gave 1")
        time.sleep(2.1)  # Equip the shovel and let the non-op command counter drain.
        upper.command("claim create 5 5", b"overlap")
        lower.command("abandonclaim", b"975 available claim blocks")
        console("tp LegacyQA 130.5 -60 100.5 0 -90")
        lower.wait("position", (130.5, -60, 100.5))
        lower.command("extendclaim -1", b"975 available")
        lower.command("extendclaim 1", b"3d claims can be at most 6")
        print("PASS old columns retain protection and oversized claims can shrink without growing back", flush=True)

        # LegacyGuest has never explicitly selected 3D mode. A default shovel must use both Y values.
        move(upper, 166, -60, 100)
        console("setblock 168 -57 102 stone", "Changed the block")
        click(upper, 164, -61, 98)
        upper.wait("chat", b"3d claim corner set")
        click(upper, 168, -57, 102)
        upper.wait("chat", b"claim created!")
        upper.command("abandonclaim", b"975 available claim blocks")
        upper.command("basicclaims", b"3d basic claims mode active")
        print("PASS required 3D default shovel and /basicclaims redirection", flush=True)

        move(lower, 185, -60, 100)
        lower.command("claim", b"claim created!")
        move(upper, 185, -56, 100)
        time.sleep(3.1)
        upper.command("claim create 2", b"overlap")
        console("tp LegacyGuest 185.5 -55 100.5 0 -90")
        upper.wait("position", (185.5, -55, 100.5))
        upper.command("claim create 5 5 6", b"claim created!")
        upper.command("extendclaim 1", b"3d claims can be at most 6")
        upper.command("claimslist", b" = 950 blocks")
        print("PASS required /claim, radius, adjacent six-block claim and inclusive resize cap", flush=True)


def boundary_effects(console, claimed):
    # The 11 x 11 claim ends at x=105. Confine the water to a three-block channel.
    def place(x, z, block):
        console(f"setblock {x} -60 {z} minecraft:{block}", f"Changed the block at {x}, -60, {z}")

    def check(x, z, block):
        console(f"execute if block {x} -60 {z} minecraft:{block}", "Test passed")

    console("fill 104 -60 103 108 -60 105 minecraft:stone", "Successfully filled")
    console("fill 105 -60 104 107 -60 104 minecraft:air", "Successfully filled")
    place(106, 104, "water")
    if claimed:
        # Default claims-only piston policy. Both pistons and both stones start inside.
        for x, z in [(103, 96), (104, 98)]:
            place(x + 1, z, "stone")
            place(x, z, "piston[facing=east]")
            place(x - 1, z, "redstone_block")

    # Blast two glass blocks high above the players, centered on the claim edge.
    console("fill 105 -30 100 106 -30 100 minecraft:glass", "Successfully filled 2")
    console('summon minecraft:tnt 106 -29 100.5 {fuse:40s,NoGravity:1b}', "Summoned")
    console("execute if entity @e[type=minecraft:tnt]", "Test passed")
    console("tick sprint 50", "Sprint completed")
    console("execute unless entity @e[type=minecraft:tnt]", "Test passed")
    console("execute if block 106 -30 100 minecraft:air", "Test passed")
    inside = "glass" if claimed else "air"
    console(f"execute if block 105 -30 100 minecraft:{inside}", "Test passed")
    if claimed:
        console("setblock 105 -30 100 minecraft:air", "Changed the block at 105, -30, 100")
    check(106, 104, "water[level=0]")
    check(107, 104, "water")
    check(105, 104, "air" if claimed else "water")
    console("fill 104 -60 103 108 -60 105 minecraft:air", "Successfully filled")
    if claimed:
        check(103, 96, "piston[extended=true]")
        check(105, 96, "stone")
        check(104, 98, "piston[extended=false]")
        check(105, 98, "stone")
        check(106, 98, "air")
        console("fill 102 -60 96 106 -60 98 minecraft:air", "Successfully filled")
    print("Verified " + ("piston, water and TNT boundaries" if claimed else "water and TNT after abandonment"),
          flush=True)


def storage_cart(console, guest, trusted):
    # A chest minecart rolls from wilderness into the existing claim while the
    # guest keeps the menu open. An unpowered rail brakes it inside the claim.
    cart = "@e[type=chest_minecart,tag=storage,limit=1]"
    console("tp LegacyGuest 104.5 -60 100.5 0 0")
    guest.wait("position", (104.5, -60, 100.5))
    console("fill 104 -60 99 107 -60 99 rail[shape=east_west]", "Successfully filled")
    console("setblock 104 -60 99 powered_rail[shape=east_west]", "Changed the block")
    console('summon chest_minecart 106.5 -59.9375 99.5 {Tags:["storage"]}', "Summoned")
    console(f"item replace entity {cart} container.0 with emerald 3")
    console(f"item replace entity {cart} container.1 with emerald 5")
    console(f"execute as {cart} at @s if block ~ ~ ~ rail", "Test passed")
    guest.interact((106.5, -59.9375, 99.5))
    window = guest.wait("cart")
    guest.shift_click(window, 0)
    console(f"execute unless items entity {cart} container.0 *", "Test passed")
    console(f"data merge entity {cart} {{Motion:[-0.22d,0d,0d]}}")
    console("tick sprint 30", "Sprint completed")
    console(f"execute as {cart} at @s if block ~ ~ ~ powered_rail", "Test passed")
    guest.shift_click(window, 1)
    guest.send(19, varint(window))
    if trusted:
        console(f"execute unless items entity {cart} container.* *", "Test passed")
    else:
        console(f'execute if data entity {cart} Items[{{Slot:1b,id:"minecraft:emerald",count:5}}]', "Test passed")
    console("clear LegacyGuest emerald", f"Removed {8 if trusted else 3} item")
    # Move the guest away before destroying the cart. The retained stack would
    # otherwise drop at their feet and change the next empty-hand interaction.
    console("tp LegacyGuest 100.5 -60 101.5 0 0")
    guest.wait("position", (100.5, -60, 101.5))
    console("kill " + cart)
    console("fill 104 -60 99 107 -60 99 air", "Successfully filled")
    console("kill @e[type=item,x=103,y=-61,z=98,dx=5,dy=3,dz=2]")
    print(f"Verified moving chest cart, trusted={trusted}", flush=True)


def hopper_effects(console, guarded):
    # The item entity's bounding box overlaps the collector, its center does not.
    # Stage the protected drop first. A denied pickup must not starve the next one.
    cart = "@e[type=hopper_minecart,tag=collector,limit=1]"
    console("setblock 105 -60 97 chest", "Changed the block")
    console("setblock 106 -60 97 hopper[facing=west]", "Changed the block")
    console("item replace block 106 -60 97 container.0 with emerald 2")
    console("setblock 106 -60 100 hopper", "Changed the block")
    console("setblock 105 -60 102 hopper", "Changed the block")
    console("setblock 106 -60 95 rail", "Changed the block")
    console('summon hopper_minecart 106.5 -59.9375 95.5 {Tags:["collector"]}', "Summoned")
    cases = [("block 106 -60 100", 105.96, 106.5, 100),
             ("block 105 -60 102", 106.04, 105.5, 102),
             ("entity " + cart, 105.96, 106.5, 95)]
    for _, edge, center, z in cases:
        for x, item in [(edge, "diamond"), (center, "iron_ingot")]:
            console(f'summon item {x} -59 {z + .5} {{Tags:["drop{z}"],NoGravity:1b,PickupDelay:32767s,'
                    f'Motion:[0d,0d,0d],Item:{{id:"minecraft:{item}",count:3}}}}', "Summoned")
    console("tick sprint 32", "Sprint completed")
    source, destination = ("if", "unless") if guarded else ("unless", "if")
    console(f"execute {source} items block 106 -60 97 container.* emerald", "Test passed")
    console(f"execute {destination} items block 105 -60 97 container.* emerald", "Test passed")
    for holder, _, _, z in cases:
        console(f"execute if items {holder} container.* iron_ingot", "Test passed")
        console(f"execute {destination} items {holder} container.* diamond", "Test passed")
        console(f'execute {source} entity @e[type=item,tag=drop{z},nbt={{Item:{{id:"minecraft:diamond",count:3}}}}]', "Test passed")
        console(f"kill @e[tag=drop{z}]")
    console("kill " + cart)
    console("fill 105 -60 95 106 -60 102 air", "Successfully filled")
    console("kill @e[type=item,x=104,y=-61,z=94,dx=4,dy=3,dz=10]")
    print("Verified hopper and cart pickups and block transfers, guarded=" + str(guarded), flush=True)


def protection(wire, port, phase, console, guard_hoppers=True, *, churn=None):
    def place_torch():
        console("setblock 102 -60 102 minecraft:torch", "Changed the block at 102, -60, 102")

    def rotate_access():
        # Each batch starts and ends with an untrusted guest. A successful open
        # proves the client can reach the chest before we check the denial.
        owner.command("containertrust LegacyGuest", b"permission to access containers")
        guest.chest(True)
        guest.break_torch(console, False)
        owner.command("untrust LegacyGuest", b"revoked legacyguest")
        guest.chest(False, rate_limited=True)

    def change_access(command, reply):
        pos = "102 -60 100"
        for slot, count in enumerate((3, 5)):
            console(f"item replace block {pos} container.{slot} with minecraft:diamond {count}")
        console(f"execute if items block {pos} container.1 minecraft:diamond", "Test passed")
        window = guest.chest(True, hold=True)
        guest.shift_click(window, 0)
        console(f"execute unless items block {pos} container.0 *", "Test passed")
        owner.command(command, reply)
        guest.shift_click(window, 1)
        guest.send(19, varint(window))
        console(f'execute if data block {pos} Items[{{Slot:1b,id:"minecraft:diamond",count:5}}]', "Test passed")
        console("clear LegacyGuest minecraft:diamond", "Removed 3 item")
        console(f"item replace block {pos} container.1 with air")
        print("Verified open chest transfers across " + command, flush=True)

    # Entity ticking can lag behind a teleport in a freshly generated flat world.
    if phase == "create":
        console("forceload add 80 80 127 127", "Marked 9 chunks")
        # A picked-up torch would make a chest click a build attempt, even after restart.
        console("gamerule minecraft:block_drops false", "block_drops is now set to")
    console("tick sprint 50", "Sprint completed")
    with connect(wire, port) as owner, connect(wire, port, "LegacyGuest") as guest:
        owner.enter_test_area(console, 100.5)
        guest.enter_test_area(console, 101.5)
        if phase == "create":
            console("setblock 102 -60 100 minecraft:chest", "Changed the block at 102, -60, 100")
            guest.chest(True)
            place_torch()
            guest.break_torch(console, True)
            place_torch()
            console("execute unless items entity LegacyGuest weapon.mainhand *", "Test passed")
            change_access("claim create 5", b"claim created!")
            guest.chest(False, rate_limited=True)  # the rejected transfer already generated feedback
            owner.chest(True)
            if wire.protocol >= 778:
                console("summon minecraft:cow 99.5 -60 102.5 {NoAI:1b,Tags:[\"gp3d_test\"]}", "Summoned")
                console("summon minecraft:armor_stand 101.5 -60 101.5", "Summoned")
                console("item replace entity @e[type=armor_stand,limit=1] armor.feet with minecraft:iron_boots")
                guest.hit_cow(console, False)
                storage_cart(console, guest, False)
            if churn:
                churn(rotate_access, owner)
            owner.command("containertrust LegacyGuest", b"permission to access containers")
            guest.chest(True)
            guest.break_torch(console, False)
            if wire.protocol >= 778:
                guest.hit_cow(console, True)
                guest.take_boots(console, False)
            boundary_effects(console, True)
            hopper_effects(console, guard_hoppers)
        else:
            owner.command("claimslist", b" = 879 blocks")
            console("execute unless items entity LegacyGuest weapon.mainhand *", "Test passed")
            guest.chest(True)
            guest.break_torch(console, False)
            if wire.protocol >= 778:
                guest.take_boots(console, False)
                storage_cart(console, guest, True)
            owner.command("trust LegacyGuest", b"permission to build in this claim")
            if wire.protocol >= 778:
                guest.take_boots(console, True)
            guest.break_torch(console, True)
            place_torch()
            change_access("untrust LegacyGuest", b"revoked legacyguest")
            guest.chest(False, rate_limited=True)  # the earlier block denial suppresses repeated chat
            guest.break_torch(console, False)
            owner.chest(True)
            if churn:
                churn(rotate_access, owner)
            boundary_effects(console, True)
            hopper_effects(console, guard_hoppers)
            owner.command("abandonclaim", b"1000 available claim blocks")
            guest.chest(True)
            guest.break_torch(console, True)
            boundary_effects(console, False)
            hopper_effects(console, False)
    print("Verified " + phase + " protection")


if __name__ == "__main__":
    _, version, port, phase = sys.argv
    play(VERSIONS[version], int(port), phase)
