"""Small, offline Minecraft 1.7.10 client for local dedicated-server integration tests.

This client speaks vanilla protocol 5. It deliberately cannot authenticate, negotiate
a modpack or connect anywhere except the loopback interface. Actions are asynchronous.
"""

from concurrent.futures import ThreadPoolExecutor
import io
import json
import socket
import struct
import threading
import time


def fml_markers(enabled):
    """Check both independent companion hooks on every requested server boot."""
    if not enabled:
        return {}
    return {f"[GP3D] FML {hook} compatibility active for ": 0 for hook in ("login", "activation")}


def verify_fml_markers(markers):
    for marker, count in markers.items():
        if count != 1:
            raise AssertionError(f"Expected exactly one {marker!r} marker, got {count}")


def _varint(n):
    result = bytearray()
    while n >= 128:
        result.append(n & 127 | 128)
        n >>= 7
    result.append(n)
    return bytes(result)


def _utf(text):
    encoded = text.encode()
    return _varint(len(encoded)) + encoded


def _read_varint(stream):
    result = 0
    for shift in range(0, 35, 7):
        value = stream.read(1)
        if not value:
            raise EOFError("Server closed connection")
        result |= (value[0] & 127) << shift
        if value[0] < 128:
            return result
    raise ValueError("Malformed VarInt")


def _server_status(port, timeout):
    with socket.create_connection(("127.0.0.1", port), timeout) as sock, sock.makefile("rb") as stream:
        hello = b"\x00\x05" + _utf("localhost") + struct.pack(">HB", port, 1)
        sock.sendall(_varint(len(hello)) + hello + b"\x01\x00")
        size = _read_varint(stream)
        if not 0 < size <= 0x1fffff:
            raise ValueError(f"Unexpected status length {size}")
        frame = io.BytesIO(stream.read(size))
        if _read_varint(frame) != 0:
            raise ValueError("Unexpected status packet")
        return json.loads(frame.read(_read_varint(frame)))


def check_status(port):
    """Wait for a populated protocol 5 server-list response before login."""
    deadline = time.monotonic() + 10
    while True:
        status = _server_status(port, max(.1, deadline - time.monotonic()))
        version, players = status.get("version"), status.get("players")
        if version is not None and version.get("protocol") != 5:
            raise AssertionError(f"Unexpected server version: {version}")
        if players is not None and players.get("online") != 0:
            raise AssertionError(f"Unexpected player list: {players}")
        if version is not None and players is not None:
            print("Verified protocol 5 status", flush=True)
            return
        # Some servers answer before their first tick populates both fields.
        # Only the status query may repeat. Never retry a player login here.
        if time.monotonic() >= deadline:
            raise TimeoutError(f"Incomplete server status: {status}")
        print(f"Waiting for version and players, status keys: {sorted(status)}", flush=True)
        time.sleep(.1)


_COLORS = dict(zip(("black", "dark_blue", "dark_green", "dark_aqua", "dark_red", "dark_purple",
                    "gold", "gray", "dark_gray", "blue", "green", "aqua", "red", "light_purple",
                    "yellow", "white"), "0123456789abcdef"))
_MODIFIERS = (("obfuscated", "k"), ("bold", "l"), ("strikethrough", "m"), ("underlined", "n"), ("italic", "o"))


def _text(component):
    """Flatten component styles for legacy assertions, preserving any inline codes verbatim."""
    result = []
    previous = ""

    def visit(node, color="", modifiers=""):
        nonlocal previous
        if isinstance(node, list):
            for child in node:
                visit(child, color, modifiers)
            return
        if isinstance(node, dict):
            if "color" in node:
                color = _COLORS.get(node["color"], "")
            modifiers = "".join(code for key, code in _MODIFIERS if node.get(key, code in modifiers))
            text = node.get("text", node.get("translate", ""))
        else:
            text = str(node)
        if text:
            style = color + modifiers
            if style != previous:
                if previous and not color:
                    result.append("§r")
                result.extend("§" + code for code in style)
                previous = style
            result.append(text)
        if isinstance(node, dict):
            for field in ("with", "extra"):
                for child in node.get(field, []):
                    visit(child, color, modifiers)

    visit(component)
    return "".join(result)


class Client:
    handshake_delay = 0

    def __init__(self, name, port, timeout=15):
        self.name = name
        self.loc = None
        self.chats = []
        self.chat_components = []
        self.completions = []
        self.blocks = []
        self.opened = []
        self.closed_windows = []
        self.error = None
        self.disconnect_reason = None
        self.keep_alives = 0
        self._lock = threading.Lock()
        self._socket = socket.create_connection(("127.0.0.1", port), timeout=timeout)
        self._socket.settimeout(None)
        self._reader = threading.Thread(target=self._read, daemon=True)
        self._reader.start()
        try:
            self.send(0, b"\x05" + _utf("localhost") + struct.pack(">HB", port, 2))
            if self.handshake_delay:
                time.sleep(self.handshake_delay)
            self.send(0, _utf(name))
            self.wait(lambda: self.loc is not None, "initial position", timeout)
        except BaseException:
            self.close()
            raise

    def send(self, packet_id, body):
        packet = _varint(packet_id) + body
        with self._lock:
            self._socket.sendall(_varint(len(packet)) + packet)

    def _read(self):
        try:
            with self._socket.makefile("rb") as stream:
                play = False
                while True:
                    size = _read_varint(stream)
                    if not 0 < size <= 0x1fffff:
                        raise ValueError(f"Invalid frame length {size}")
                    packet = stream.read(size)
                    if len(packet) != size:
                        raise EOFError("Incomplete frame")
                    kind, body = packet[0], packet[1:]
                    if not play:
                        if kind != 2:
                            raise RuntimeError(f"Login failed, packet {kind}: {body!r}")
                        play = True
                    elif kind == 0:
                        self.send(0, body)  # KeepAlive
                        self.keep_alives += 1
                    elif kind == 2:
                        data = io.BytesIO(body)
                        component = json.loads(data.read(_read_varint(data)))
                        text = _text(component)
                        self.chat_components.append(component)
                        self.chats.append(text)
                    elif kind == 8:
                        x, stance, z, yaw, pitch, _ = struct.unpack(">dddff?", body)
                        feet = stance - 1.62
                        self.send(6, struct.pack(">ddddff?", x, feet, stance, z, yaw, pitch, True))
                        self.loc = (x, feet, z)
                    elif kind == 0x23:
                        self.blocks.append((struct.unpack(">iBi", body[:9]), body[9:]))
                    elif kind == 0x2d:
                        self.opened.append(body)
                    elif kind == 0x2e:
                        self.closed_windows.append(body[0])
                    elif kind == 0x3a:  # Tab Complete (protocol 5 has no transaction ID).
                        data = io.BytesIO(body)
                        self.completions.append([data.read(_read_varint(data)).decode()
                                                 for _ in range(_read_varint(data))])
                    elif kind == 0x3f:
                        self._plugin_message(body)
                    elif kind == 0x40:
                        data = io.BytesIO(body)
                        self.disconnect_reason = _text(json.loads(data.read(_read_varint(data))))
                        raise EOFError(f"Disconnected: {self.disconnect_reason}")
        except Exception as error:
            self.error = error

    def _plugin_message(self, body):
        pass

    def wait(self, predicate, description, timeout=5):
        deadline = time.monotonic() + timeout
        while not predicate():
            if self.error:
                raise self.error
            if time.monotonic() > deadline:
                raise AssertionError(f"{self.name} expected {description}, last messages: {self.chats[-6:]}")
            time.sleep(0.025)

    def wait_chat(self, snippet, since=0, timeout=5):
        self.wait(lambda: any(snippet in line for line in self.chats[since:]), repr(snippet), timeout)

    def chat(self, text):
        self.send(1, _utf(text))

    def complete(self, prefix):
        index = len(self.completions)
        self.send(0x14, _utf(prefix))
        self.wait(lambda: len(self.completions) > index, f"tab completion for {prefix!r}")
        return self.completions[index]

    def click(self, x, y, z, item=-1):
        stack = struct.pack(">h", item)
        if item >= 0:
            stack += struct.pack(">Bhh", 1, 0, -1)
        self.send(8, struct.pack(">iBiB", x, y, z, 1) + stack + b"\x08\x0f\x08")

    def dig(self, x, y, z, status=0):
        self.send(7, struct.pack(">BiBiB", status, x, y, z, 1))

    def expect_disconnect(self, reason, timeout=5):
        self._reader.join(timeout)
        if self.disconnect_reason != reason:
            raise AssertionError(f"{self.name} expected disconnect {reason!r}, got {self.disconnect_reason!r}") from self.error

    def close(self):
        try:
            self._socket.shutdown(socket.SHUT_RDWR)
        except OSError:
            pass
        self._socket.close()
        self._reader.join(timeout=2)


class FmlClient(Client):
    """Forge 10.13 handshake, no extra client mods. Does not install a modpack or render content."""

    # Let historical FML pipelines switch to the login handler before the next packet arrives.
    handshake_delay = 0.1

    def _custom_payload(self, channel, data):
        self.send(0x17, _utf(channel) + struct.pack(">H", len(data)) + data)

    def _plugin_message(self, body):
        packet = io.BytesIO(body)
        if packet.read(_read_varint(packet)) != b"FML|HS":
            return
        length = int.from_bytes(packet.read(2), "big")
        if length & 0x8000:
            length = (length & 0x7fff) | (packet.read(1)[0] << 15)
        data = packet.read(length)
        if data[0] == 0:  # ServerHello
            self._custom_payload("REGISTER", b"FML|HS\0FML")
            self._custom_payload("FML|HS", b"\x01\x02")
            self._custom_payload("FML|HS", b"\x02\x00")
        elif data[0] in (2, 3):  # Server mod list, then registry IDs
            self._custom_payload("FML|HS", bytes([255, data[0]]))
        elif data[0] == 255 and data[1] in (2, 3):
            self._custom_payload("FML|HS", bytes([255, data[1] + 2]))


class InterruptedLogin(Exception):
    """Raised only at the requested point in the test handshake."""


def disconnect_fml(player, send, wait):
    """Finish server writes before closing the client or starting another login."""
    send(f"kick {player.name} FixtureEnd")
    player.expect_disconnect("FixtureEnd")
    wait(player.name + " left the game")
    player.close()


def join_fml_pair(port, clients, client_type, names, *, parallel=True, sync_registry=True, interrupt=False):
    """Keep the requested player order even when the second client finishes first."""
    if len(names) != 2 or (sync_registry and not parallel) or (interrupt and not sync_registry):
        raise ValueError("Expected a pair and compatible FML handshake options")
    gate = threading.Barrier(len(names)) if parallel else None

    class PairedClient(client_type):
        acknowledged = False

        def _custom_payload(self, channel, data):
            # Server state COMPLETE handles this acknowledgement by issuing
            # the internal completion. Both peers must have read the registry.
            if channel == "FML|HS" and data == bytes((255, 3)):
                if self.acknowledged:
                    raise AssertionError("Duplicate registry acknowledgement")
                self.acknowledged = True
                if sync_registry:
                    gate.wait(timeout=5)
                if interrupt and self.name == names[0]:
                    raise InterruptedLogin()
            super()._custom_payload(channel, data)

    def connect(name):
        if gate:
            gate.wait(timeout=5)
        return PairedClient(name, port)

    with ThreadPoolExecutor(max_workers=len(names) if parallel else 1) as pool:
        attempts = [pool.submit(connect, name) for name in names]
    # Preserve every successful connection for cleanup even if its peer failed.
    clients.extend(f.result() for f in attempts if f.exception() is None)
    for i, attempt in enumerate(attempts):
        if interrupt and i == 0:
            if not isinstance(attempt.exception(), InterruptedLogin):
                raise AssertionError("Expected interruption at registry ack") from attempt.exception()
        else:
            attempt.result()
    if sync_registry:
        print("Verified both clients reached the registry barrier", flush=True)
    if interrupt:
        # A new connection must still complete after its peer's successful login.
        clients.insert(0, client_type(names[0], port))
    if {client.name for client in clients} != set(names):
        raise AssertionError("Incomplete FML pair")
