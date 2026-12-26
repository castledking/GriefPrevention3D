"""Run the delivered engine from the built wheel, without a running Bedrock server."""
import os
from pathlib import Path
import sys
import tempfile
import unittest
from types import SimpleNamespace
from unittest.mock import Mock, patch
from zipfile import ZipFile

unpacked = tempfile.TemporaryDirectory()
with ZipFile(os.environ["GP3D_WHEEL"]) as package:
    assert package.testzip() is None
    package.extractall(unpacked.name)
sys.path.insert(0, unpacked.name)
from endstone_griefprevention3d.engine import Engine, EngineError
from endstone_griefprevention3d.plugin import GriefPrevention3D
from endstone_griefprevention3d.protection import Protection, world
from endstone.level import Dimension

WORLD = "bedrock:426564726f636b206c6576656c:overworld"
NETHER = "bedrock:426564726f636b206c6576656c:nether"


def tearDownModule():
    sys.path.remove(unpacked.name)
    unpacked.cleanup()


class ClaimTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.data = Path(temp.name) / "plugins" / "GriefPreventionData"
        self.start()

    def start(self):
        self.engine = Engine(self.data, True)
        self.addCleanup(self.engine.close)
        self.assertTrue(self.join("a", "Bedrock Owner", "101"))
        self.assertTrue(self.join("b", "Other Player", "102"))

    def join(self, token, name, xuid):
        return self.engine.call("join", session=token, name=name, xuid=xuid)["allowed"]

    def command(self, label, *args, actor="a", point=(0, -12, 0), okay=True, staff=False):
        reply = self.engine.call("command", label=label, args=args, session=actor, point=point,
                                 world=WORLD, staff=staff)
        self.assertEqual(okay, reply["allowed"], reply)
        return reply

    def allowed(self, op, actor="b", point=(0, -12, 0), world=WORLD, targets=(), staff=False):
        return self.engine.call(op, session=actor, world=world, point=point, targets=targets, staff=staff)["allowed"]

    def test_xuid_is_the_online_identity(self):
        for xuid in ("", "0", "00101", "-1", "18446744073709551616", "101", None):
            self.assertFalse(self.join("bad", "Impostor", xuid))
        self.command("claim")
        self.engine.call("quit", session="a")
        self.assertTrue(self.join("c", "Bedrock Owner", "103"))
        self.assertTrue(self.join("d", "Renamed", "101"))
        self.assertFalse(self.allowed("build", "a"))
        self.assertFalse(self.allowed("build", "c"))
        self.assertTrue(self.allowed("build", "d"))
        self.assertFalse(self.allowed("build", None))

    def test_storage_refuses_identity_switch_and_concurrent_writers(self):
        self.command("claim")
        snapshot = {p: p.read_bytes() for p in self.data.rglob("*") if p.is_file()}
        with self.assertRaises(EngineError):
            Engine(self.data, True)
        self.engine.close()
        with patch.dict(os.environ, GP3D_ENDSTONE_OFFLINE_TEST="1"):
            with self.assertRaises(EngineError):
                Engine(self.data, False)
        self.assertEqual(snapshot, {p: p.read_bytes() for p in self.data.rglob("*") if p.is_file()})
        with patch.dict(os.environ, GP3D_ENDSTONE_OFFLINE_TEST=""):
            with self.assertRaises(EngineError):
                Engine(self.data, False)

    def test_trust_persistence_and_boundary(self):
        self.command("claim")
        self.assertTrue(self.allowed("build", "a"))
        self.assertFalse(self.allowed("use", point=(-4, -64, -4)))
        self.assertFalse(self.allowed("build", point=(5, 319, 5)))
        self.assertTrue(self.allowed("build", point=(6, -12, 5)))
        self.assertTrue(self.allowed("build", world=NETHER))
        self.command("containertrust", "Other Player")
        self.assertTrue(self.allowed("use"))
        self.assertFalse(self.allowed("build"))
        self.engine.close()
        self.start()
        self.assertTrue(self.allowed("use"))
        self.command("untrust", "Other Player")
        self.assertFalse(self.allowed("use"))
        self.command("trust", "Other Player")
        self.assertTrue(self.allowed("build"))
        self.command("abandonclaim", actor="b", okay=False)
        self.command("abandonclaim")
        self.assertTrue(self.allowed("use", None))

    def test_tools_and_preview(self):
        self.assertTrue(self.allowed("shovel", "a"))
        self.assertFalse(self.allowed("shovel", "a", (3, -12, 24)))
        self.assertTrue(self.allowed("shovel", "a", (4, -12, 19)))
        markers = self.command("claim", "show")["markers"]
        self.assertEqual(12, len(markers))
        self.assertEqual(4, sum(p[3] == "CORNER" for p in markers))
        self.assertIn("Bedrock level (overworld)", str(self.command("claimslist")))
        self.assertFalse(self.allowed("shovel", "b"))
        self.assertTrue(self.allowed("shovel", "a", (4, -12, 19)))
        self.assertTrue(self.allowed("shovel", "a", (9, -12, 9)))
        self.assertTrue(self.allowed("build", point=(4, -12, 19)))
        self.assertFalse(self.allowed("build", point=(9, -12, 9)))

    def test_shaped_and_three_dimensional_boundaries(self):
        self.command("claim", "shape", "0,0", "3,0", "3,1", "6,1", "6,3", "0,3")
        self.assertFalse(self.allowed("build", point=(3, -12, 0)))
        self.assertTrue(self.allowed("build", point=(4, -12, 0)))
        self.assertFalse(self.allowed("build", point=(4, -12, 1)))
        self.command("abandonclaim")
        self.command("claim")
        self.command("claim", "sub", "1", "2")
        self.command("trust", "Other Player")
        self.assertTrue(self.allowed("build", point=(1, -11, 1)))
        self.assertFalse(self.allowed("build", point=(1, -10, 1)))
        self.assertFalse(self.allowed("build", point=(2, -11, 1)))

    def test_environment_and_staff_controls(self):
        self.command("aclaim", "create", okay=False)
        self.command("claim")
        for op in ("flow", "cross", "blast"):
            with self.subTest(op=op):
                self.assertFalse(self.allowed(op, None, (6, -12, 0), targets=[(5, -12, 0)]))
                self.assertTrue(self.allowed(op, None, (6, -12, 0), targets=[(7, -12, 0)]))
        self.command("claimpvp", "off")
        self.assertFalse(self.allowed("pvp", None))
        self.assertTrue(self.allowed("pvp", None, (6, -12, 0)))
        self.command("ignoreclaims", actor="b", staff=True)
        self.assertTrue(self.allowed("build", staff=True))
        self.assertFalse(self.allowed("build", staff=False))
        self.assertFalse(self.allowed("build", staff=True))

    def test_events_use_native_locations_and_the_destination_of_every_effect(self):
        self.assertEqual("0.11", GriefPrevention3D.api_version)
        self.command("claim")
        dimension = SimpleNamespace(type=Dimension.Type.OVERWORLD, level=SimpleNamespace(name="Bedrock level"))
        self.assertEqual(WORLD, world(dimension))
        self.assertEqual(NETHER, world(SimpleNamespace(type=Dimension.Type.NETHER, level=dimension.level)))

        def block(x, z=0, kind="minecraft:stone"):
            loc = SimpleNamespace(block_x=x, block_y=-12, block_z=z, dimension=dimension)
            return SimpleNamespace(location=loc, type=kind)

        def request(op, player, loc, **fields):
            return self.engine.call(op, world=world(loc.dimension), point=[loc.block_x, loc.block_y, loc.block_z],
                                    **fields)
        hooks = Protection(SimpleNamespace(request=request))
        outside = block(6)
        event = SimpleNamespace(block=outside, to_block=block(5), cancel=Mock())
        hooks.flow(event)
        event.cancel.assert_called_once()
        event.cancel.reset_mock()
        event.to_block = block(7)
        hooks.flow(event)
        event.cancel.assert_not_called()
        event.location = outside.location
        event.block_list = [block(8), block(7), block(5)]
        for action in (hooks.block_blast, hooks.actor_blast):
            event.cancel.reset_mock()
            action(event)
            event.cancel.assert_called_once()
        event.cancel.reset_mock()
        event.block_list = [block(7)]
        hooks.actor_blast(event)
        event.cancel.assert_not_called()

        # A straight piston entirely outside the claim is safe. A lateral slime
        # attachment can still reach the protected block at x5 on the next column.
        event.direction = "south"
        outside.get_relative = lambda face, distance: block(6, distance, "minecraft:air")
        hooks.extend(event)
        event.cancel.assert_not_called()
        outside.get_relative = lambda face, distance: block(6, distance, "minecraft:slime")
        hooks.extend(event)
        event.cancel.assert_called_once()
        event.cancel.reset_mock()
        outside.get_relative = lambda face, distance: block(6 - distance)
        hooks.retract(event)
        event.cancel.assert_called_once()

    def test_kit_for_other_player_checks_authority_capacity_and_receipt_owner(self):
        def grant(**fields):
            return self.engine.call("kit", session="a", recipient="b", slots=2, args=["kit", "Other Player"],
                                    limits={"GOLDEN_SHOVEL": 1, "STICK": 64}, **fields)
        self.assertFalse(grant()["allowed"])
        self.assertIn("notice", grant(others=True))
        self.assertFalse(grant(others=True)["allowed"])
        self.assertTrue(self.engine.call("kit", session="a", recipient="a", slots=2, args=["kit"],
                                         limits={"GOLDEN_SHOVEL": 1, "STICK": 64})["allowed"])

    def test_kit_checks_whole_inventory_before_charging_and_survives_restart(self):
        def give(slots, **options):
            return self.engine.call("kit", session="a", slots=slots, recipient="a", args=["kit"],
                                    limits={"GOLDEN_SHOVEL": 1, "STICK": 64}, **options)
        self.assertFalse(give(1)["allowed"])
        self.assertEqual(["GOLDEN_SHOVEL", "STICK"], [i["name"] for i in give(2)["items"]])
        self.engine.close()
        self.start()
        self.assertFalse(give(2)["allowed"])
        self.assertTrue(give(2, bypass=True)["allowed"])

    def test_dead_engine_never_fabricates_allow_decisions(self):
        self.engine.close()
        with self.assertRaises(EngineError):
            self.allowed("build")
