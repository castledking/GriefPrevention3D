"""Small offline loopback client for the releases beyond minecraft-protocol's 26.1 codecs."""
from contextlib import contextmanager
import io
import socket
import struct
import sys
import time
import uuid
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


VERSIONS = {
    "26.2": Wire(776, 14, 32, 44, 61, 72, 121, 59, 4),
    "26.3": Wire(777, 15, 32, 45, 62, 73, 124, 60, 4),
    "26.4": Wire(778, 15, 33, 46, 63, 74, 125, 61, 5),
    "26.4.1": Wire(779, 15, 33, 46, 63, 74, 125, 61, 5),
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
        self.sequence = 0

    def send(self, packet_id, payload=b""):
        packet = varint(packet_id) + payload
        self.sock.sendall(varint(len(packet)) + packet)

    def wait(self, event, expected=None):
        wire = self.wire
        deadline = time.monotonic() + 28
        while time.monotonic() < deadline:
            size = number(self.stream)
            if not 0 < size < 1 << 21:
                raise ValueError("Invalid frame length")
            payload = self.stream.read(size)
            if len(payload) != size:
                raise EOFError("Truncated packet")
            frame = io.BytesIO(payload)
            packet_id = number(frame)
            if self.state == "login":
                if packet_id == 2:  # login finished
                    self.send(3)
                    self.state = "configuration"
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
                    self.send(7, varint(0))
                elif packet_id == 3:  # finish configuration
                    self.send(3)
                    self.state = "play"
            elif packet_id == wire.disconnect:
                raise RuntimeError(f"Disconnected: {frame.read(256)!r}")
            elif packet_id == wire.keep_alive:
                self.send(28, frame.read())
            elif packet_id == wire.ping:
                self.send(45, frame.read())
            elif packet_id == wire.position:
                # 26.3+ echoes XYZ and yaw/pitch for absolute teleports. Skip velocity.
                teleport = varint(number(frame))
                pose = frame.read(56)
                if wire.protocol >= 777:
                    teleport += pose[:24] + pose[48:]
                self.send(0, teleport)
                if event == "position":
                    position = struct.unpack(">ddd", pose[:24])
                    if expected is not None and position != expected:
                        raise RuntimeError(f"Unexpected {self.name} teleport to {position}")
                    return
            elif packet_id == wire.open_screen:
                window = number(frame)
                if event != "chest" or b"container.chest" not in frame.read():
                    raise RuntimeError(f"Unexpected screen for {self.name} while waiting for {event}")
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

    def chest(self, allowed, rate_limited=False):
        # Main hand, packed BlockPos, west face, local hit coordinates, two flags, sequence.
        self.sequence += 1
        hit = block_position(102, -60, 100) + struct.pack(">Bfff??", 4, 0, 0.5, 0.5, False, False)
        self.send(66, varint(0) + hit + varint(self.sequence))
        if allowed:
            self.wait("chest")
        else:
            if rate_limited:
                self.wait("ack", self.sequence)
            else:
                self.wait("chat", b"permission to use that")
            # Flush any screen queued after the denial with another server round trip.
            self.command("claimslist", b"1000 total")
        print(f"Verified chest {'open' if allowed else 'denied'} for {self.name}", flush=True)

    def break_torch(self, console, allowed):
        # START_DESTROY_BLOCK against an instant-break block. Never infer a denial from silence.
        self.sequence += 1
        self.send(41, varint(0) + block_position(102, -60, 102) + b"\x01" + varint(self.sequence))
        self.wait("ack", self.sequence)
        block = "air" if allowed else "torch"
        console(f"execute if block 102 -60 102 minecraft:{block}", "Test passed")
        print(f"Verified torch {'broken' if allowed else 'protected'} for {self.name}", flush=True)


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


def protection(wire, port, phase, console):
    def place_torch():
        console("setblock 102 -60 102 minecraft:torch", "Changed the block at 102, -60, 102")

    with connect(wire, port) as owner, connect(wire, port, "LegacyGuest") as guest:
        if phase == "create":
            for player, z in [(owner, 100.5), (guest, 101.5)]:
                console(f"tp {player.name} 100.5 -60 {z} 0 0")
                player.wait("position", (100.5, -60, z))
            console("setblock 102 -60 100 minecraft:chest", "Changed the block at 102, -60, 100")
            guest.chest(True)
            place_torch()
            guest.break_torch(console, True)
            place_torch()
            owner.command("claim create 5", b"claim created!")
            guest.chest(False)
            owner.chest(True)
            owner.command("containertrust LegacyGuest", b"permission to access containers")
            guest.chest(True)
            guest.break_torch(console, False)
        else:
            owner.command("claimslist", b" = 879 blocks")
            guest.chest(True)
            guest.break_torch(console, False)
            owner.command("trust LegacyGuest", b"permission to build in this claim")
            guest.break_torch(console, True)
            place_torch()
            owner.command("untrust LegacyGuest", b"revoked legacyguest")
            guest.chest(False, rate_limited=True)  # the earlier block denial suppresses repeated chat
            guest.break_torch(console, False)
            owner.chest(True)
            owner.command("abandonclaim", b"1000 available claim blocks")
            guest.chest(True)
            guest.break_torch(console, True)
    print("Verified " + phase + " protection")


if __name__ == "__main__":
    _, version, port, phase = sys.argv
    play(VERSIONS[version], int(port), phase)
