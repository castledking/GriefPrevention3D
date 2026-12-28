"""Check loopback spawn timing without starting a Minecraft server."""
from io import BytesIO
import struct
import unittest

from client26 import Client, VERSIONS, varint


def frame(packet_id, body):
    data = varint(packet_id) + body
    return varint(len(data)) + data


class SpawnTest(unittest.TestCase):
    xyz = (100.5, -60.0, 99.5)
    pose = struct.pack(">ddd", *xyz) + bytes(24) + struct.pack(">ff", 90.0, 0.0)
    health = frame(107, struct.pack(">fbf", 20.0, 20, 5.0))

    def position(self, wire, number):
        return frame(wire.position, varint(number) + self.pose + bytes(4))

    def observe(self, wire, frames):
        stream = BytesIO(frames)
        client = Client(wire, "TestPlayer", None, stream)
        client.state = "play"
        replies = []
        # Record how far the client had read when it sent each reply.
        client.send = lambda packet, data: replies.append((stream.tell(), packet, data))
        return client, replies

    def check_teleports(self, wire, spawn, earlier=()):
        later = self.position(wire, 1235)
        echo = self.pose[:24] + self.pose[48:] if wire.protocol >= 777 else b""
        client, replies = self.observe(wire, spawn + later)
        client.wait("position")
        self.assertEqual(client.last_position, self.xyz)
        self.assertEqual(replies, [*earlier, (len(spawn), 0, varint(1234) + echo)])
        client.wait("position", self.xyz)
        self.assertEqual(replies[-1], (len(spawn + later), 0, varint(1235) + echo))

    def test_immediate_spawn_on_earlier_releases(self):
        for release in ("26.2", "26.3"):
            with self.subTest(release=release):
                wire = VERSIONS[release]
                self.check_teleports(wire, self.position(wire, 1234))

    def test_wait_for_both_spawn_packets_but_keep_responding_to_server(self):
        for release in ("26.4", "26.4.1"):
            wire = VERSIONS[release]
            first = self.position(wire, 1234)
            keep_alive = frame(wire.keep_alive, bytes(8))
            ping = frame(wire.ping, bytes(4))
            for start, end in ((first, self.health), (self.health, first)):
                with self.subTest(release=release, position_first=start == first):
                    self.check_teleports(wire, start + keep_alive + ping + end, [
                        (len(start + keep_alive), 28, bytes(8)),
                        (len(start + keep_alive + ping), 45, bytes(4)),
                    ])

    def test_second_spawn_before_first_tick(self):
        for release in ("26.4", "26.4.1"):
            with self.subTest(release=release):
                wire = VERSIONS[release]
                client, replies = self.observe(wire, self.position(wire, 1) + self.position(wire, 2))
                with self.assertRaisesRegex(RuntimeError, "Second spawn teleport"):
                    client.wait("position")
                self.assertEqual(replies, [])


if __name__ == "__main__":
    unittest.main()
