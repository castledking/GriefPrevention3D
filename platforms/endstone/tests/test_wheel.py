"""Run the delivered engine from the built wheel, without a running Bedrock server."""
import os
from pathlib import Path
import subprocess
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
from endstone_griefprevention3d.plugin import GriefPrevention3D, configure_fire_tick
from endstone_griefprevention3d.protection import Protection, inspect_boundary, world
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
        self.engine = Engine(self.data, True, inspect=Mock(return_value="clear"))
        self.addCleanup(self.engine.close)
        self.assertTrue(self.join("a", "Bedrock Owner", "101"))
        self.assertTrue(self.join("b", "Other Player", "102"))

    def join(self, token, name, xuid):
        return self.engine.call("join", session=token, name=name, xuid=xuid)["allowed"]

    def command(self, label, *args, actor="a", point=(0, -12, 0), okay=True, staff=False,
                can_claim_3d=True, world=WORLD):
        reply = self.engine.call("command", label=label, args=args, session=actor, point=point,
                                 world=world, staff=staff, canClaim3D=can_claim_3d)
        self.assertEqual(okay, reply["allowed"], reply)
        return reply

    def allowed(self, op, actor="b", point=(0, -12, 0), world=WORLD, targets=(), staff=False):
        return self.engine.call(op, session=actor, world=world, point=point, targets=targets, staff=staff)["allowed"]

    def click(self, x, y, z, actor="a", staff=False, world=WORLD, okay=True, can_claim_3d=True):
        result = self.engine.call("shovel", session=actor, point=(x, y, z), world=world, staff=staff,
                                  canClaim3D=can_claim_3d)
        self.assertEqual(okay, result["allowed"], result)
        return result["markers"]

    def test_native_commands_cover_the_shared_registry(self):
        names = []
        for name, metadata in GriefPrevention3D.commands.items():
            # Endstone fails at server startup if a usage starts with a numeric label.
            self.assertTrue(name[0].isalpha(), name)
            names.extend([name, *metadata["aliases"]])
        self.assertCountEqual(self.engine.commands, names)
        self.assertIn("/3dc", str(self.command("claim", "help")["messages"]))
        self.assertIn("/3dsc", str(self.command("claim", "help")["messages"]))
        self.assertIn("/3dssc", str(self.command("claim", "help")["messages"]))
        self.assertNotIn("/acb", str(self.command("aclaim", "help", okay=False)["messages"]))
        self.assertIn("/acb", str(self.command("aclaim", "help", staff=True)["messages"]))

    def test_operator_balance_commands_check_each_request_and_survive_restart(self):
        self.command("acb", "Bedrock Owner", "10000", okay=False)
        self.command("acb", "Bedrock Owner", "10000", staff=True)
        self.assertIn("10100", str(self.command("claim", "blocks")["messages"]))
        self.command("adjustbonusclaimblocks", "Bedrock Owner", "-50", staff=True)
        self.command("scb", "Bedrock Owner", "700", staff=True)
        self.command("acb", "Bedrock Owner", "2147483647", staff=True, okay=False)
        self.command("scb", "Bedrock Owner", "-1", staff=True, okay=False)
        self.command("acb", "Missing", "500", staff=True, okay=False)
        self.command("scb", "Bedrock Owner", "0", okay=False)
        self.command("aclaim", "blocks", "bonus", "Bedrock Owner", "50", okay=False)
        self.engine.close()
        self.start()
        self.assertIn("10650", str(self.command("claim", "blocks")["messages"]))
        self.assertIn("100 ", str(self.command("claim", "blocks", actor="b")["messages"]))

    def test_3d_subdivision_shovel_retries_and_permissions(self):
        self.command("create")
        self.command("3dsc", actor="b")
        self.click(2, -10, 2, actor="b", okay=False)
        self.command("3dsc")
        self.assertEqual([[2, -10, 2, "CORNER"]], self.click(2, -10, 2))
        self.click(-5, -14, -2, okay=False)
        self.command("claim", "blocks")
        self.assertGreater(len(self.click(-2, -14, -2)), 1)
        self.command("bc")
        self.command("tr", "Other Player")
        self.engine.close()
        self.start()
        for pos in ((-2, -14, -2), (2, -10, 2)):
            self.assertTrue(self.allowed("build", point=pos))
        for pos in ((0, -15, 0), (0, -9, 0), (3, -12, 0)):
            self.assertFalse(self.allowed("build", point=pos))
        self.command("subdivideclaim")
        self.click(0, -12, 0, okay=False)
        self.command("ut", "Other Player")
        self.assertFalse(self.allowed("build"))

    def test_subdivision_discards_a_pending_selection_on_reset_dimension_or_mode_change(self):
        self.command("claim")
        self.command("subdivideclaim")
        self.click(-4, -11, -4)
        self.engine.call("reset", session="a")
        self.assertEqual(1, len(self.click(4, -10, 4)))
        self.click(0, -10, 0, world=NETHER, okay=False)
        self.assertEqual(1, len(self.click(-3, -11, -3)))
        self.command("claim", "mode", "3d")
        self.assertEqual(1, len(self.click(-2, -11, -2)))
        self.command("sc")
        self.assertEqual(1, len(self.click(2, -10, 2)))
        self.assertGreater(len(self.click(-2, -16, -2)), 1)
        self.command("ct", "Other Player")
        self.assertTrue(self.allowed("use", point=(2, 300, 2)))
        self.assertFalse(self.allowed("use", point=(3, 0, 0)))

    def test_volume_inspection_precedes_write_and_preserves_the_selection_on_denial(self):
        self.command("claim")
        self.engine.inspect.reset_mock()
        self.command("3dsc")
        self.click(-1, -11, -1)
        check = self.engine.inspect
        check.assert_not_called()
        check.side_effect = [RuntimeError("unavailable terrain"), "linked", "clear"]
        self.click(1, -13, 1, okay=False)
        self.click(1, -13, 1, okay=False)
        self.click(1, -13, 1)
        key, columns, low, high = check.call_args.args
        self.assertEqual((WORLD, -13, -11), (key, low, high))
        self.assertEqual(9, len(columns))
        self.command("tr", "Other Player")
        check.side_effect = None
        check.return_value = "linked"
        for action in (("claim", "extend", "up", "1"), ("extendclaim", "1"), ("claim", "resize", "2")):
            self.assertIn("hopper or dropper", str(self.command(*action, okay=False)["messages"]))
        self.engine.close()
        self.start()
        self.assertTrue(self.allowed("build", point=(0, -11, 0)))
        self.assertFalse(self.allowed("build", point=(0, -10, 0)))
        self.assertFalse(self.allowed("build", point=(0, -12, 2)))

    def test_full_height_claims_scan_only_valid_edits_and_keep_the_existing_claim_after_denial(self):
        check = self.engine.inspect
        check.return_value = "linked"
        self.command("claim", "20", okay=False)  # over budget
        check.assert_not_called()
        self.command("claim", okay=False)
        key, columns, low, high = check.call_args.args
        self.assertEqual((WORLD, -64, 319), (key, low, high))
        self.assertEqual(100, len(columns))
        self.assertTrue(self.allowed("build"))
        check.return_value = "clear"
        self.command("claim")
        self.command("tr", "Other Player")
        self.command("acb", "Bedrock Owner", "500", staff=True)
        check.reset_mock()
        check.return_value = "linked"
        self.command("claim", "sub", "1", actor="b", okay=False)
        check.assert_not_called()
        self.command("claim", "sub", "1", okay=False)
        self.click(-4, -10, -4)
        self.click(-5, -10, -5, okay=False)
        self.assertEqual(2, check.call_count)
        self.assertIn([-5, -5], check.call_args.args[1])
        self.assertTrue(self.allowed("build"))
        self.assertTrue(self.allowed("use"))
        check.return_value = "clear"
        self.click(-5, -10, -5)
        self.command("ut", "Other Player")
        self.assertFalse(self.allowed("build", point=(-5, -10, -5)))

    def enable_volumes(self, minimum=5, use_2d_cost=True):
        self.engine.close()
        config = self.data / "config.yml"
        text = config.read_text()
        self.assertIn("Allow3DClaims: false", text)
        self.assertIn("Minimum3DClaimSize: 5", text)
        self.assertIn("Use2DClaimBlockCostFor3DClaims: true", text)
        if not use_2d_cost:
            text = text.replace("Use2DClaimBlockCostFor3DClaims: true", "Use2DClaimBlockCostFor3DClaims: false")
        config.write_text(text.replace("Allow3DClaims: false", "Allow3DClaims: true")
                          .replace("Minimum3DClaimSize: 5", f"Minimum3DClaimSize: {minimum}"))
        self.start()

    def test_required_volumes_fit_bedrock_dimensions_and_enforce_height_before_inspection(self):
        self.engine.close()
        config = self.data / "config.yml"
        text = config.read_text()
        self.assertIn("AllowBasicClaims: true", text)
        self.assertIn("Maximum3DClaimHeight: 0", text)
        config.write_text(text.replace("AllowBasicClaims: true", "AllowBasicClaims: false")
                          .replace("Maximum3DClaimHeight: 0", "Maximum3DClaimHeight: 6"))
        self.start()
        self.command("claim", "2", can_claim_3d=False, okay=False)
        self.command("claim", "create", "5", "5")
        self.assertEqual((-12, -8), self.engine.inspect.call_args.args[2:])
        self.command("claim", "extend", "down", "1")
        self.engine.inspect.reset_mock()
        self.command("claim", "extend", "up", "1", okay=False)
        self.engine.inspect.assert_not_called()
        self.assertFalse(self.allowed("build", point=(0, -13, 0)))
        self.assertTrue(self.allowed("build", point=(0, -7, 0)))
        for key, top in ((WORLD, 319), (NETHER, 127), (WORLD.replace("overworld", "end"), 255)):
            self.command("claim", "2", world=key, point=(0, top, 0))
            self.assertEqual((top - 4, top), self.engine.inspect.call_args.args[2:])

    def test_volume_price_includes_both_endpoints_below_zero_and_survives_restart(self):
        self.enable_volumes(use_2d_cost=False)
        self.command("claim", "create", "5", "5", "5", okay=False)
        self.engine.inspect.assert_not_called()
        self.command("acb", "Bedrock Owner", "50", staff=True)
        self.command("claim", "create", "5", "5", "5")
        self.assertIn("(-125 blocks)", str(self.command("claimslist")["messages"]))
        self.command("claim", "extend", "up", "1")
        self.engine.close()
        self.start()
        self.assertIn("(-150 blocks)", str(self.command("claimslist")["messages"]))
        self.command("claim", "extend", "down", "1", okay=False)
        self.assertTrue(self.allowed("build", point=(0, -13, 0)))
        self.command("abandonclaim")
        self.assertIn("150 ", str(self.command("claim", "blocks")["messages"]))

    def test_player_volume_gate_checks_live_permission_on_every_selection_and_command(self):
        entries = (("3dc",), ("claim", "mode", "basic3d"), ("claim", "create", "5", "5", "5"),
                   ("claim", "3d", "2", "5"))
        for command in entries:
            self.command(*command, okay=False)
        self.engine.inspect.assert_not_called()
        self.enable_volumes()
        for command in entries:
            self.command(*command, okay=False, can_claim_3d=False)
        for dimensions in (("4", "5", "5"), ("5", "4", "5"), ("5", "5", "4")):
            self.command("claim", "create", *dimensions, okay=False)
        for mode in ("3dc", "basicclaims3d", "3dbasicclaims", "3dclaims"):
            self.command(mode)
        self.click(2, -8, 2)
        self.click(-2, -12, -2, okay=False, can_claim_3d=False)
        self.engine.inspect.assert_not_called()
        self.assertTrue(self.allowed("build"))
        self.command("claim", "mode", "basic3d")
        self.click(2, -8, 2)
        markers = self.click(-2, -12, -2)
        self.assertEqual(44, len(markers))
        self.assertEqual({-12, -11, -10, -9, -8}, {marker[1] for marker in markers})
        self.command("claim", "extend", "up", "1", okay=False, can_claim_3d=False)
        self.assertTrue(self.allowed("build", point=(0, -7, 0)))
        self.assertFalse(self.allowed("build", point=(0, -8, 0)))
        self.click(2, -8, 2)
        self.click(2, -9, 2, okay=False)
        self.click(2, -7, 2)
        self.assertFalse(self.allowed("build", point=(0, -7, 0)))
        self.assertIn("75 ", str(self.command("claim", "blocks")["messages"]))

    def test_native_permission_is_rechecked_between_the_first_and_second_corner(self):
        self.enable_volumes()
        permissions = {"griefprevention.claims", "griefprevention.3dclaims"}
        player = SimpleNamespace(runtime_id="a", unique_id="player", name="Bedrock Owner", xuid="101",
                                 is_op=False, has_permission=permissions.__contains__)
        plugin = SimpleNamespace(engine=self.engine, failed=False, scrolling=set(),
                                 sessions={"a": (player.unique_id, player.name, player.xuid)})

        def send(op, point, **fields):
            return GriefPrevention3D.request(plugin, op, player, point=point, world=WORLD, **fields)["allowed"]

        for node in tuple(permissions):
            self.assertTrue(send("command", (0, 0, 0), label="3dc", args=[]))
            self.assertTrue(send("shovel", (0, 0, 0)))
            permissions.remove(node)
            self.assertFalse(send("shovel", (4, 4, 4)))
            self.assertFalse(send("command", (0, 0, 0), label="claim", args=["create", "5", "5", "5"]))
            permissions.add(node)
        self.engine.inspect.assert_not_called()

    def test_stack_by_dimensions_preserves_independent_owners_during_resize_restart_and_refund(self):
        self.command("claim", "create", "5", "20")
        self.assertEqual(100, len(self.engine.inspect.call_args.args[1]))
        self.assertFalse(self.allowed("build", point=(0, 319, 0)))
        self.command("abandonclaim")
        self.enable_volumes()
        self.command("claim", "create", "5", "5", "5")
        self.assertEqual((-12, -8), self.engine.inspect.call_args.args[2:])
        self.command("claim", "create", "5", "5", "5", actor="b", point=(0, -8, 0), okay=False)
        self.command("claim", "create", "5", "20", actor="b", point=(0, -6, 0), okay=False)
        self.command("claim", "create", "5", "5", "5", actor="b", point=(0, -6, 0))
        self.command("claim", "extend", "up", "1")
        self.command("claim", "extend", "up", "1", okay=False)
        for actor in ("a", "b"):
            self.assertIn("75 ", str(self.command("claim", "blocks", actor=actor)["messages"]))
        self.assertFalse(self.allowed("use", point=(0, -7, 0)))
        self.command("ct", "Other Player")
        self.engine.close()
        config = self.data / "config.yml"
        config.write_text(config.read_text().replace("Allow3DClaims: true", "Allow3DClaims: false"))
        self.start()
        self.assertTrue(self.allowed("use", point=(0, -7, 0)))
        self.assertFalse(self.allowed("build", point=(0, -7, 0)))
        self.assertFalse(self.allowed("use", actor="a", point=(0, -6, 0)))
        self.assertFalse(self.allowed("cross", None, (0, -7, 0), targets=[(0, -6, 0)]))
        self.command("claim", "extend", "down", "1", okay=False)
        self.command("abandonclaim")
        self.assertTrue(self.allowed("build", point=(0, -7, 0)))
        self.assertFalse(self.allowed("build", actor="a", point=(0, -6, 0)))
        self.assertIn("100 ", str(self.command("claim", "blocks")["messages"]))
        self.assertIn("75 ", str(self.command("claim", "blocks", actor="b")["messages"]))

    def test_player_volume_limits_respect_each_bedrock_dimension_before_inspection(self):
        self.enable_volumes()
        for world_key, top in ((WORLD, 319), (NETHER, 127), (WORLD.replace("overworld", "end"), 255)):
            self.engine.inspect.reset_mock()
            self.command("claim", "create", "5", "5", "5", world=world_key, point=(0, top - 3, 0), okay=False)
            self.engine.inspect.assert_not_called()
            self.command("claim", "create", "5", "5", "5", world=world_key, point=(0, top - 4, 0))
            self.assertEqual((top - 4, top), self.engine.inspect.call_args.args[2:])

    def test_direct_volume_uses_existing_budget_and_warns_before_skipping_a_large_scan(self):
        self.enable_volumes(minimum=3)
        self.command("acb", "Bedrock Owner", "10000", staff=True)
        self.engine.inspect.return_value = "linked"
        reply = self.command("claim", "3d", "5", "3", okay=False)
        self.assertIn("hopper or dropper", str(reply["messages"]))
        self.assertTrue(self.allowed("build"))
        reply = self.command("claim", "3d", "46", "3")
        self.assertIn("Large boundary", str(reply["messages"]))
        self.engine.inspect.assert_called_once()
        self.assertFalse(self.allowed("build", point=(46, -12, 46)))
        self.assertTrue(self.allowed("build", point=(46, -9, 46)))

    def test_volume_inspection_uses_exact_shaped_columns_and_rechecks_on_scroll_apply(self):
        self.command("claim")
        self.engine.inspect.reset_mock()
        self.command("3dssc")
        self.close_volume()
        check = self.engine.inspect
        check.assert_not_called()
        check.return_value = "linked"
        self.click(0, -14, 0, okay=False)
        _, columns, low, high = check.call_args.args
        self.assertEqual((-14, -12), (low, high))
        self.assertIn([1, 0], columns)
        self.assertNotIn([1, 1], columns)
        check.return_value = "clear"
        self.click(0, -14, 0)
        self.command("ct", "Other Player")

        def scroll(label):
            return self.engine.call("scroll", session="a", point=(-4, -14, -2), world=WORLD, label=label,
                                    ray=(-3.5, -13, -1.5, 1, 0, 0), previousSlot=0, newSlot=1, shovel=True)
        self.assertTrue(scroll("start")["allowed"])
        self.assertTrue(scroll("step")["allowed"])
        check.return_value = "linked"
        blocked = scroll("apply")
        self.assertFalse(blocked["allowed"])
        self.assertTrue(blocked["scrolling"])
        self.assertIn([-3, -2], check.call_args.args[1])
        self.assertFalse(self.allowed("use", point=(-3, -13, -2)))
        check.return_value = "clear"
        self.assertTrue(scroll("apply")["allowed"])
        self.assertTrue(self.allowed("use", point=(-3, -13, -2)))

    def test_admin_volume_requires_current_authority_at_both_corners(self):
        self.command("3dac", okay=False)
        self.command("3dac", staff=True)
        self.click(0, -12, 0, staff=True)
        self.click(9, 1, 9, okay=False)
        self.assertTrue(self.allowed("build"))
        self.command("adminclaims3d", staff=True)
        self.click(0, -12, 0, staff=True)
        self.click(9, 1, 9, staff=True)
        self.assertFalse(self.allowed("build", actor="a"))
        self.assertFalse(self.allowed("build", point=(9, 1, 9)))
        self.assertTrue(self.allowed("build", point=(9, 2, 9)))
        self.assertIn("overworld", str(self.command("adminclaimslist", staff=True)))

    def test_staff_transfer_rechecks_parent_and_invalidates_the_previous_owners_drawing(self):
        self.command("claim")
        self.command("makeadmin", okay=False)
        self.command("makeadmin", staff=True)
        self.assertFalse(self.allowed("build", actor="a"))
        self.command("makebasic", staff=True)
        self.command("3dsc")
        self.click(-3, -14, -3)
        self.command("giveclaim", "Other Player", actor="b", okay=False)
        self.command("giveclaim", "Other Player", actor="b", staff=True, okay=False)
        self.command("transferclaim", "Other Player", "confirm", actor="b", staff=True)
        self.click(3, -10, 3, okay=False)
        self.assertTrue(self.allowed("build"))
        self.assertFalse(self.allowed("build", actor="a"))
        self.command("deleteclaim", actor="a", okay=False)
        self.command("deleteclaim", actor="a", staff=True)
        self.assertTrue(self.allowed("build", actor="a"))

    def test_nested_volume_has_independent_trust_and_honors_config(self):
        self.command("claim")
        self.command("sc3d")
        self.click(-3, -15, -3)
        self.click(3, -9, 3)
        self.command("tr", "Other Player")
        self.click(-1, -13, -1)
        self.click(1, -8, 1, okay=False)
        self.click(1, -11, 1)
        self.assertFalse(self.allowed("build"))
        self.assertTrue(self.allowed("build", point=(0, -10, 0)))
        self.engine.close()
        config = self.data / "config.yml"
        settings = config.read_text()
        for option in ("Allow3DSubdivisions", "AllowShapedClaims", "AllowShapedSubClaims"):
            settings = settings.replace(option + ": true", option + ": false")
        config.write_text(settings)
        self.start()
        for label in ("3dsc", "shapedclaims", "ssc", "3dssc"):
            self.command(label, okay=False)
        self.command("claim", "mode", "3d", okay=False)
        self.assertFalse(self.allowed("build"))
        self.assertTrue(self.allowed("build", point=(0, -10, 0)))

    def test_shaped_modes_close_at_first_column_and_preserve_cutouts(self):
        self.command("shapedclaim")
        self.click(0, -12, 0)
        self.click(2, -12, 3, okay=False)
        for x, z in ((9, 0), (9, 6), (6, 6), (6, 9), (0, 9), (0, 0)):
            self.click(x, -11, z)
        self.assertTrue(self.allowed("build", point=(8, -12, 8)))
        self.assertFalse(self.allowed("build", point=(6, -12, 8)))
        self.command("ssc")
        for x, z in ((0, 0), (5, 0), (5, 5), (0, 5), (0, 0)):
            self.click(x, -11, z)
        self.command("tr", "Other Player")
        self.assertTrue(self.allowed("build", point=(5, 90, 5)))
        self.assertFalse(self.allowed("build", point=(6, 90, 5)))

    def close_volume(self, anchor=-12, staff=False):
        # The remaining terrain heights must not tilt the plane or set a ceiling.
        path = ((-2, -2), (2, -2), (2, 0), (0, 0), (0, 2), (-2, 2))
        for i, (x, z) in enumerate(path):
            marks = self.click(x, anchor + i, z, staff=staff)
            self.assertEqual({anchor}, {p[1] for p in marks})
        result = self.engine.call("shovel", session="a", point=(-2, anchor + 1, -2), world=WORLD, staff=staff)
        self.assertTrue(result["allowed"], result)
        self.assertIn(f"Outline closed at Y={anchor}", str(result["messages"]))
        self.assertEqual(6, len(result["markers"]))

    def test_shaped_volume_uses_explicit_height_preserves_cutout_and_stacks(self):
        self.command("claim")
        self.command("3dssc", actor="b")
        self.click(-2, -12, -2, actor="b", okay=False)
        self.command("claim", "mode", "3dshaped")
        self.close_volume()
        self.click(0, -65, 0, okay=False)
        frame = self.click(12, -14, 12)  # Only the height matters on this click.
        self.assertEqual({-14, -13, -12}, {p[1] for p in frame})
        self.assertEqual({"FRAME"}, {p[3] for p in frame})
        self.command("ct", "Other Player")
        self.command("3dshapedsubdivideclaims")
        self.close_volume(-16)
        self.click(0, -14, 0, okay=False)  # Inclusive face shared with the older sibling.
        self.click(0, -15, 0)
        self.command("tr", "Other Player", point=(0, -16, 0))
        self.engine.close()
        self.start()
        for y in (-16, -15):
            self.assertTrue(self.allowed("build", point=(2, y, 0)))
        for y in (-14, -13, -12):
            self.assertTrue(self.allowed("use", point=(-2, y, 2)))
            self.assertFalse(self.allowed("build", point=(-2, y, 2)))
        for point in ((0, -17, 0), (0, -11, 0), (2, -13, 2), (2, -15, 2)):
            self.assertFalse(self.allowed("use", point=point))
        self.command("claim", "extend", "down", "1", okay=False)
        self.command("claim", "extend", "up", "2")
        self.assertTrue(self.allowed("use", point=(0, -10, 0)))
        self.assertFalse(self.allowed("use", point=(2, -10, 2)))
        self.assertFalse(self.allowed("use", point=(0, -9, 0)))

    def test_shaped_scroll_target_preview_cancel_resize_and_restart(self):
        self.command("claim")
        self.command("3dssc")
        self.close_volume()
        self.click(0, -14, 0)
        self.command("ct", "Other Player")

        def scroll(action, actor="a", slot=8, tool=True, okay=True, ray=(-3.5, -13, -1.5, 1, 0, 0)):
            # From west of the outline, point at the northwest corner block.
            result = self.engine.call("scroll", session=actor, point=(-4, -14, -2), world=WORLD, label=action,
                                      ray=ray, previousSlot=0, newSlot=slot, shovel=tool)
            self.assertEqual(okay, result["allowed"], result)
            return result

        scroll("start", actor="b", okay=False)
        scroll("start", tool=False, okay=False)
        scroll("start")
        self.assertTrue(scroll("step", slot=1)["markers"])
        self.assertFalse(self.allowed("use", point=(-3, -13, -2)))
        self.assertFalse(scroll("cancel")["scrolling"])
        self.assertFalse(self.allowed("use", point=(-3, -13, -2)))
        scroll("start")
        self.assertFalse(scroll("step", slot=4, okay=False)["scrolling"])
        scroll("start")
        scroll("step", slot=1)
        self.assertFalse(scroll("apply")["scrolling"])
        self.assertTrue(self.allowed("use", point=(-3, -13, -2)))
        self.assertFalse(self.allowed("use", point=(-3, -11, -2)))
        scroll("start")
        scroll("step", ray=(0.5, -13, -1.5, 0, 1, 0))
        scroll("apply")
        self.engine.close()
        self.start()
        self.assertTrue(self.allowed("use", point=(-3, -11, -2)))
        self.assertFalse(self.allowed("use", point=(-3, -10, -2)))
        self.assertFalse(self.allowed("use", point=(1, -12, 1)))
        self.assertFalse(self.allowed("build", point=(-3, -13, -2)))

    def test_shaped_scroll_parent_boundary_and_mode_switch(self):
        self.command("claim")
        self.command("3dssc")
        self.close_volume()
        self.click(0, -14, 0)

        def scroll(label):
            return self.engine.call("scroll", session="a", point=(0, -12, 0), world=WORLD, label=label,
                                    ray=(.5, -12, .5, -1, 0, 0), previousSlot=0, newSlot=8, shovel=True)

        self.assertTrue(scroll("start")["scrolling"])
        for _ in range(3):
            self.assertTrue(scroll("step")["allowed"])
        self.assertFalse(scroll("apply")["allowed"])
        self.command("bc")
        self.assertFalse(scroll("apply")["allowed"])
        self.command("ct", "Other Player")
        self.assertFalse(self.allowed("use", point=(-3, -13, 0)))

    def test_shaped_height_stage_rechecks_parent_limits_and_live_authority(self):
        self.command("claim")
        self.command("3dsc")
        self.click(-3, -16, -3)
        self.click(3, -10, 3)
        self.command("3dssc")
        self.close_volume()
        self.click(1, -17, 0, okay=False)
        self.click(1, -9, 0, okay=False)
        self.click(1, -10, 0)
        self.command("tr", "Other Player")
        self.assertTrue(self.allowed("build", point=(0, -10, 0)))
        self.assertFalse(self.allowed("build", point=(0, -13, 0)))
        self.command("claim", "extend", "up", "1", okay=False)
        self.command("claim", "extend", "down", "4")
        self.assertTrue(self.allowed("build", point=(0, -16, 0)))
        self.assertFalse(self.allowed("build", point=(1, -16, 1)))
        self.command("claim", "extend", "down", "1", okay=False)

    def test_shaped_height_stage_cancels_and_rejects_lost_admin_privileges(self):
        self.command("adminclaims", staff=True)
        self.command("claim", staff=True)
        self.command("3dssc", staff=True)
        self.close_volume(staff=True)
        self.click(0, -13, 0, okay=False)
        self.engine.call("reset", session="a")
        self.close_volume(staff=True)
        self.click(0, -13, 0, staff=True, world=NETHER, okay=False)
        self.close_volume(staff=True)
        self.command("ssc", staff=True)
        self.assertEqual(1, len(self.click(0, -13, 0, staff=True)))
        self.command("bc", staff=True)
        self.command("3dssc", staff=True)
        self.close_volume(staff=True)
        frame = self.click(0, -12, 0, staff=True)
        self.assertEqual({-12}, {p[1] for p in frame})
        self.assertEqual({"FRAME"}, {p[3] for p in frame})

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

    def test_fire_tick_change_requires_explicit_operator_setting(self):
        config = self.data / "config.yml"
        server, logger = Mock(), Mock()
        configure_fire_tick(server, logger, config)
        logger.warning.assert_called_once()
        key = "GriefPrevention:\n  Endstone:\n    DisableFireTick: "
        config.write_text(key + "false")
        configure_fire_tick(server, logger, config)
        config.write_text(key + "'false'")
        with self.assertRaises(ValueError):
            configure_fire_tick(server, logger, config)
        server.dispatch_command.assert_not_called()
        config.write_text(key + "true")
        configure_fire_tick(server, logger, config)
        server.dispatch_command.assert_called_once_with(server.command_sender, "gamerule dofiretick false")
        server.dispatch_command.return_value = False
        with self.assertRaises(EngineError):
            configure_fire_tick(server, logger, config)

    def test_igniters_require_build_trust_across_air_gaps(self):
        self.command("claim")
        self.assertFalse(self.allowed("ignite", None, (7, -12, 0)))
        self.assertFalse(self.allowed("ignite", point=(6, -12, 6)))
        for x, z in ((7, 6), (7, 7), (7, 0), (0, 7)):
            self.assertFalse(self.allowed("ignite", point=(x, -12, z)))
        self.assertTrue(self.allowed("ignite", point=(8, -12, 6)))
        self.assertTrue(self.allowed("ignite", "a", (6, -12, 6)))
        self.command("ct", "Other Player")
        self.assertFalse(self.allowed("ignite", point=(7, -12, 0)))
        self.command("tr", "Other Player")
        self.assertTrue(self.allowed("ignite", point=(7, -12, 0)))
        self.command("ut", "Other Player")
        self.assertFalse(self.allowed("ignite", point=(7, -12, 0)))

    def test_ignition_checks_fuel_above_and_below_restricted_rooms(self):
        self.command("claim")
        self.command("tr", "Other Player")
        self.command("claim", "sub", "1", "2")
        self.assertTrue(self.allowed("ignite", point=(0, -17, 0)))
        self.command("rsc")
        for y in (-17, -13, -10, -9):
            self.assertTrue(self.allowed("build", point=(0, y, 0)))
            self.assertFalse(self.allowed("ignite", point=(0, y, 0)))
        for y in (-18, -8):
            self.assertTrue(self.allowed("ignite", point=(0, y, 0)))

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
        for formed, source in (("obsidian", "water"), ("cobblestone", "flowing_water"), ("basalt", "blue_ice"),
                               ("obsidian", "oak_stairs")):
            with self.subTest(formed=formed, source=source):
                lava = block(5, kind="minecraft:lava")
                change = SimpleNamespace(block=lava, new_state=block(5, kind="minecraft:" + formed), cancel=Mock())
                origin = block(6, kind="minecraft:" + source)
                lava.get_relative = lambda dx, dy, dz: origin if dx == 1 else block(5 + dx)
                hooks.solidify(change)
                change.cancel.assert_called_once()
                change.cancel.reset_mock()
                lava.get_relative = lambda dx, dy, dz: block(4, kind="minecraft:" + source)
                hooks.solidify(change)
                change.cancel.assert_not_called()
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
        # The piston at X 7 pulls east. It would take X 5, not X 9.
        event.block = block(7)
        event.block.get_relative = lambda face, distance: block(7 + distance)
        hooks.retract(event)
        event.cancel.assert_called_once()
        event.cancel.reset_mock()
        event.block.get_relative = lambda face, distance: block(7 - distance)
        hooks.retract(event)
        event.cancel.assert_not_called()

    def test_cart_window_follows_current_location_and_ends_on_lost_container_trust(self):
        self.command("claim")
        dimension = SimpleNamespace(type=Dimension.Type.OVERWORLD, level=SimpleNamespace(name="Bedrock level"))
        player = SimpleNamespace(runtime_id=7, dimension=dimension, kick=Mock())
        loc = SimpleNamespace(block_x=6, block_y=-12, block_z=0, dimension=dimension)
        cart = SimpleNamespace(id=12, type="minecraft:chest_minecart", dimension=dimension, location=loc, is_valid=True)
        dimension.actors = [cart]

        def request(op, viewer, location=None, **fields):
            if location:
                fields.update(world=world(location.dimension), point=(location.block_x, location.block_y, location.block_z))
            return self.engine.call(op, session="b", **fields)

        plugin = SimpleNamespace(request=request, show=Mock(), server=SimpleNamespace(online_players=[player]))
        hooks = Protection(plugin)
        interact = SimpleNamespace(actor=cart, player=player, cancel=Mock())
        window = SimpleNamespace(packet_id=46, payload=bytes([9]), player=player)
        for packet_id in (30, 144, 147):
            loc.block_x = 6
            hooks.entity(interact)
            interact.cancel.assert_not_called()
            hooks.window(window)
            incoming = SimpleNamespace(packet_id=packet_id, player=player, cancel=Mock())
            hooks.cart_transfer(incoming)
            incoming.cancel.assert_not_called()
            loc.block_x = 5
            hooks.cart_transfer(incoming)
            incoming.cancel.assert_called_once()
            player.kick.assert_called_once()
            player.kick.reset_mock()
            self.assertFalse(hooks.viewers)

        self.command("containertrust", "Other Player")
        cart.type = "minecraft:hopper_minecart"
        hooks.entity(interact)
        interact.cancel.assert_not_called()
        hooks.window(window)
        hooks.recheck()
        player.kick.assert_not_called()
        # A different close must not untrack the cart. Removing the cart
        # cannot transfer viewing rights to another cart at the same block.
        hooks.window(SimpleNamespace(packet_id=47, payload=bytes([8]), player=player))
        cart.id = 13
        hooks.recheck()
        player.kick.assert_called_once()
        cart.type = "minecraft:armor_stand"
        hooks.entity(interact)
        interact.cancel.assert_called_once()

    def test_inventory_placement_checks_existing_and_new_automation(self):
        self.command("claim")
        blocks = {}

        def block(x, y, z):
            kind, facing = blocks.get((x, y, z), ("air", None))
            return SimpleNamespace(
                location=SimpleNamespace(block_x=x, block_y=y, block_z=z), type="minecraft:" + kind,
                data=SimpleNamespace(block_states={"facing_direction": facing}),
                get_relative=lambda dx, dy, dz: block(x + dx, y + dy, z + dz))

        def request(op, player, loc, **fields):
            return {"allowed": self.allowed(op, point=(loc.block_x, loc.block_y, loc.block_z), **fields)}

        hooks = Protection(SimpleNamespace(request=request))
        # X 6 is wilderness, X 5 is protected. Only a west-facing output connects them.
        for mover in ("hopper", "dropper"):
            for new, existing in ((mover, "barrel"), ("red_shulker_box", mover)):
                for facing, denied in ((4 if new == mover else 5, True), (5 if new == mover else 4, False),
                                       (None, True)):
                    with self.subTest(new=new, existing=existing, facing=facing):
                        blocks[5, -12, 0] = existing, facing
                        blocks[6, -12, 0] = new, facing
                        event = SimpleNamespace(block_replaced=block(6, -12, 0), player=object(),
                                                block_placed_state=block(6, -12, 0), cancel=Mock())
                        hooks.placed(event)
                        self.assertEqual(event.cancel.call_count, int(denied))

        # Dispensers can light or fill the adjacent air block. The replacement
        # block can still report air before the new state is installed.
        blocks.clear()
        air = block(6, -12, 0)
        for facing, denied in ((4, True), (5, False), (0, False), (None, True), (9, True)):
            blocks[6, -12, 0] = "dispenser", facing
            event = SimpleNamespace(block_replaced=air, player=object(),
                                    block_placed_state=block(6, -12, 0), cancel=Mock())
            hooks.placed(event)
            self.assertEqual(event.cancel.called, denied)

        # Intake is vertical. Inspect both halves even when the closer half is unclaimed.
        blocks.clear()
        blocks[6, -12, 0] = "hopper", 0
        blocks[6, -11, 0] = blocks[5, -11, 0] = "chest", None
        pos = block(6, -12, 0)
        self.assertCountEqual(hooks.inventory_links(pos, pos), [(6, -11, 0), (5, -11, 0)])
        blocks[5, -11, 0] = "trapped_chest", None
        self.assertEqual(hooks.inventory_links(pos, pos), [(6, -11, 0)])
        for rail in ("rail", "golden_rail", "activator_rail", "detector_rail"):
            blocks[6, -12, 0] = rail, None
            track, chest = block(6, -12, 0), block(6, -11, 0)
            self.assertEqual(hooks.inventory_links(track, track), [(6, -11, 0)])
            self.assertEqual(hooks.inventory_links(chest, chest), [(6, -12, 0)])

    def test_existing_automation_inspects_only_boundary_blocks_and_permits_unconnected_neighbors(self):
        blocks = {}

        def block(x, y, z):
            kind, facing = blocks.get((x, y, z), ("air", None))
            return SimpleNamespace(type="minecraft:" + kind,
                                   data=SimpleNamespace(block_states={"facing_direction": facing}),
                                   get_relative=lambda dx, dy, dz: block(x + dx, y + dy, z + dz))

        world = SimpleNamespace(loaded_chunks=[SimpleNamespace(x=x, z=z) for x in (-1, 0) for z in (-1, 0)],
                                get_highest_block_y_at=Mock(return_value=319),
                                get_block_at=Mock(side_effect=block))
        columns = [[x, z] for x in range(-1, 2) for z in range(-1, 2)]
        self.assertEqual("clear", inspect_boundary(world, columns, -3, -1))
        self.assertEqual(26, world.get_block_at.call_count)
        for mover in ("hopper", "dropper"):
            for x, step in ((1, 1), (-1, -1)):
                blocks.clear()
                blocks[x, -2, 0] = "barrel", None
                for direction, result in ((4 if x > 0 else 5, "linked"), (5 if x > 0 else 4, "clear")):
                    blocks[x + step, -2, 0] = mover, direction
                    self.assertEqual(result, inspect_boundary(world, columns, -3, -1))
        blocks.clear()
        blocks[1, -2, 0] = blocks[2, -2, 0] = "chest", None
        self.assertEqual("clear", inspect_boundary(world, columns, -3, -1))
        blocks[2, -3, 0] = "hopper", 0
        self.assertEqual("linked", inspect_boundary(world, columns, -3, -1))
        blocks[2, -3, 0] = "rail", None
        self.assertEqual("linked", inspect_boundary(world, columns, -3, -1))
        blocks.clear()
        blocks[0, -4, 0] = "hopper", 0
        blocks[0, -3, 0] = "detector_rail", None
        self.assertEqual("rail", inspect_boundary(world, columns, -3, -1))
        self.assertEqual("clear", inspect_boundary(world, columns, -4, -1))
        blocks.clear()
        blocks[0, -3, 0] = "chest", None
        blocks[0, -4, 0] = "hopper", 0
        self.assertEqual("linked", inspect_boundary(world, columns, -3, -1))
        self.assertEqual("clear", inspect_boundary(world, columns, -4, -1))
        blocks.clear()
        blocks[14, -1, 2] = blocks[15, -1, 2] = "chest", None
        self.assertEqual("unloaded", inspect_boundary(world, [[14, 2]], -1, -1))
        world.get_block_at.reset_mock()
        self.assertEqual("unloaded", inspect_boundary(world, [[16, 0]], -3, -1))
        self.assertEqual("unloaded", inspect_boundary(world, [[15, 0]], -64, 319))
        world.get_highest_block_y_at.assert_not_called()
        square = [[x, z] for x in range(-6, 7) for z in range(-6, 7)]
        self.assertEqual("large", inspect_boundary(world, square, -64, 319))
        world.get_block_at.assert_not_called()
        blocks.clear()
        self.assertEqual("clear", inspect_boundary(world, columns, -64, 319))
        self.assertEqual(8 * 384, world.get_block_at.call_count)
        # A single-layer 3D room at a world limit still has one exposed surface.
        blocks[0, 319, 0] = "chest", None
        blocks[0, 318, 0] = "hopper", 0
        self.assertEqual("linked", inspect_boundary(world, columns, 319, 319))

    def test_dispenser_edits_check_both_sides_and_preserve_claim_budget(self):
        self.engine.inspect.return_value = "dispenser"
        denied = self.command("claim", okay=False)
        self.assertIn("dispenser points across", str(denied["messages"]))
        self.engine.inspect.return_value = "clear"
        self.command("claim")
        self.assertFalse(self.allowed("build"))

        blocks = {}

        def block(x, y, z):
            return SimpleNamespace(type="minecraft:dispenser" if (x, y, z) in blocks else "minecraft:air",
                                   data=SimpleNamespace(block_states={"facing_direction": blocks.get((x, y, z))}),
                                   get_relative=lambda dx, dy, dz: block(x + dx, y + dy, z + dz))

        dimension = SimpleNamespace(loaded_chunks=[SimpleNamespace(x=x, z=z) for x in (-1, 0) for z in (-1, 0)],
                                    get_highest_block_y_at=lambda x, z: 275 if (x, z) == (7, 0) else -60,
                                    get_block_at=block)
        square = [[x, z] for x in range(-6, 7) for z in range(-6, 7)]
        blocks[7, 275, 0] = 4
        self.assertEqual("dispenser", inspect_boundary(dimension, square, -64, 319))
        blocks[7, 275, 0] = 5
        self.assertEqual("clear", inspect_boundary(dimension, square, -64, 319))
        for y, facing in ((-2, 1), (-1, 0), (1, 1), (2, 0)):
            blocks.clear()
            blocks[0, y, 0] = facing
            self.assertEqual("dispenser", inspect_boundary(dimension, square, -1, 1))
            blocks[0, y, 0] = 1 - facing
            self.assertEqual("clear", inspect_boundary(dimension, square, -1, 1))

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

    def test_vm_startup_output_does_not_replace_the_engine_greeting(self):
        # Simulate launcher defaults that would write JVM startup details to stdout.
        launch = subprocess.Popen

        def noisy_launcher(args, **kwargs):
            return launch([args[0], "-Xlog:startuptime=info:stdout", *args[1:]], **kwargs)

        with patch("endstone_griefprevention3d.engine.subprocess.Popen", noisy_launcher):
            engine = Engine(self.data.parent.parent / "second" / "claims", True)
        self.addCleanup(engine.close)
        self.assertIn("claim", engine.commands)
        self.assertTrue(engine.call("join", session="second", name="Visitor", xuid="103")["allowed"])

    def test_dead_engine_never_fabricates_allow_decisions(self):
        self.engine.close()
        with self.assertRaises(EngineError):
            self.allowed("build")
