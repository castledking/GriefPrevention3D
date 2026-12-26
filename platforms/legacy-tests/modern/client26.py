"""Small offline loopback client for the releases beyond minecraft-protocol's 26.1 codecs."""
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


VERSIONS = {
    "26.2": Wire(776, 14, 32, 44, 61, 72, 121),
    "26.3": Wire(777, 15, 32, 45, 62, 73, 124),
    "26.4": Wire(778, 15, 33, 46, 63, 74, 125),
    "26.4.1": Wire(779, 15, 33, 46, 63, 74, 125),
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


def play(wire, port, phase):
    command, expected = {"create": ("claim create 5", b"claim created!"),
                         "restart": ("claimslist", b" = 879 blocks")}[phase]
    host = "127.0.0.1"
    with socket.create_connection((host, port), 15) as sock, sock.makefile("rb") as stream:
        def send(packet_id, payload=b""):
            packet = varint(packet_id) + payload
            sock.sendall(varint(len(packet)) + packet)

        send(0, varint(wire.protocol) + string(host) + struct.pack(">H", port) + varint(2))
        send(0, string("LegacyQA") + uuid.UUID("feb411d4-f1b6-445c-8071-ae9d472fa058").bytes)
        state = "login"
        sent = False
        deadline = time.monotonic() + 28
        while time.monotonic() < deadline:
            size = number(stream)
            if not 0 < size < 1 << 21:
                raise ValueError("Invalid frame length")
            payload = stream.read(size)
            if len(payload) != size:
                raise EOFError("Truncated packet")
            frame = io.BytesIO(payload)
            packet_id = number(frame)
            if state == "login":
                if packet_id == 2:  # login finished
                    send(3)
                    state = "configuration"
                elif packet_id == 4:  # no client mod support
                    send(2, varint(number(frame)) + b"\0")
                else:
                    raise RuntimeError(f"Unexpected offline login packet {packet_id}: {frame.read(256)!r}")
            elif state == "configuration":
                if packet_id == 2:
                    raise RuntimeError(f"Configuration rejected: {frame.read(256)!r}")
                if packet_id in (4, 5):  # keep-alive and ping
                    send(packet_id, frame.read())
                elif packet_id == wire.known_packs:
                    send(7, varint(0))
                elif packet_id == 3:  # finish configuration
                    send(3)
                    state = "play"
            elif packet_id == wire.disconnect:
                raise RuntimeError(f"Disconnected: {frame.read(256)!r}")
            elif packet_id == wire.keep_alive:
                send(28, frame.read())
            elif packet_id == wire.ping:
                send(45, frame.read())
            elif packet_id == wire.position:
                # 26.3+ echoes XYZ and yaw/pitch for the absolute spawn teleport. Skip velocity.
                teleport = varint(number(frame))
                if wire.protocol >= 777:
                    pose = frame.read(56)
                    teleport += pose[:24] + pose[48:]
                send(0, teleport)
                if not sent:
                    send(44)  # player loaded
                    send(7, string(command))
                    sent = True
            elif sent and packet_id == wire.system_chat:
                # These two English replies are contiguous UTF-8 text in a system chat NBT component.
                data = frame.read()
                print(f"System chat: {data[:512]!r}", flush=True)
                if expected in data.lower():
                    # Leave room for queued chunk data. Closing with unread bytes can
                    # make an otherwise clean quit look like a reset in the server log.
                    sock.shutdown(socket.SHUT_WR)
                    sock.settimeout(3)
                    while stream.read(65536):
                        pass
                    print("Verified " + phase)
                    return
    raise TimeoutError("No verified reply to /" + command)


if __name__ == "__main__":
    _, version, port, phase = sys.argv
    play(VERSIONS[version], int(port), phase)
