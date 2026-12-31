"""Check dedicated historical servers with real vanilla clients. No client-side mods or APIs."""

import argparse
import contextlib
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import socket
import struct
import subprocess
import sys
import tempfile
import time
import uuid
from zipfile import ZipFile

from server_libraries import (BUILD, ROOT, ORNITHE_BETA, ORNITHE_GAMES, QUILT_LOADERS,
                              game_server, libraries, ornithe_versions, pinned, quilt_beta_overlay)

sys.path.insert(0, str(ROOT.parent / "legacy-tests"))
from protocol5 import Client, check_status
from artifacts import verify

LEGACY_FABRIC_GAMES = ("1.7.6", "1.7.7", "1.7.8", "1.7.9", "1.7.10")


def matrix(ranged, ornithe_only):
    # The individual Ornithe artifacts stay pinned to their exact compile-time targets.
    for game in (ORNITHE_GAMES if ranged else ("b1.7.3", "1.7.10")):
        for platform in ("Ornithe", "OrnitheGen1"):
            for loader in ("fabric", "quilt"):
                yield loader, platform, game
    if not ornithe_only:
        yield "fabric", "Babric", "b1.7.3"
        # Legacy Fabric uses different intermediary mappings. Keep its supported set independent.
        for game in (LEGACY_FABRIC_GAMES if ranged else ("1.7.10",)):
            yield "fabric", "LegacyFabric", game


def targets(options):
    rows = list(matrix(options.release_assets or options.ranged_ornithe, options.ranged_ornithe))
    if not options.target:
        return rows
    # Exact names must win. For instance, b1.7 must not start b1.7.2 and b1.7.3 as well.
    if any(options.target in (row[2], "-".join(row)) for row in matrix(True, False)):
        return [row for row in rows if options.target in (row[2], "-".join(row))]
    return [row for row in rows if options.target in "-".join(row)]


CREATED = "§aClaim created! Use /trust to share it with friends."
REMAINING = "§eYou may claim up to "
NO_PERMISSION = "§cYou don't have permission to do that."
INSPECTION = "§bThat block has been claimed by ClaimOwner."
KIT_RECEIVED = "§aYou received your claim kit."
COOLDOWN = "§cYou can claim another kit in "
CUSTOM_COOLDOWN = "§dNext kit in "
CLAIMS_LIST = ("§e100 blocks from play + 0 bonus = 100 total.", "§eClaims:",
               "§eworld: x5, z105(-49 blocks)", "§e = 51 blocks left to spend")
TRUST_LIST = ("§bExplicit permissions here:", "§6>", "§e>", "§a>GuestTester ", "§9>",
              "§6Manage §eBuild §aContainers §9Access")


def check_server_log(contents, log):
    # A throwing shutdown hook or failed Netty write can still leave exit code zero.
    # Both clients now wait for the server's final disconnect packet.
    failures = ("Exception stopping the server", "NoClassDefFoundError", "NoSuchFieldError",
                "NoSuchMethodError", "MixinApplyError", "java.nio.channels.ClosedChannelException",
                "java.lang.AssertionError")
    for line in contents.splitlines():
        if "exception in thread" in line.lower() or any(error in line for error in failures):
            raise AssertionError(f"Server error: {line.strip()}, see {log}")


def check_mod_list(contents, requested, log):
    # Fabric prints a dependency tree. Quilt prints an indexed table. A path
    # or a warning mentioning an ID is insufficient evidence of a loaded mod.
    loaded = set(re.findall(
        r"(?m)^[ \t]*(?:[|\\]?-+\s+|\|\s*\d+\s*\|[^|\n]+\|\s*)([\w.-]+)\s+(?:\|\s*)?([^\s|]+)", contents))
    required = set(requested)
    if "osl" in required:
        # On Beta the wrong Gen1 distribution still loads the parent and Core.
        required.update(("osl-core", "osl-entrypoints", "osl-lifecycle-events", "osl-networking"))
    if "legacy-fabric-api" in required:
        required.update(("legacy-fabric-permissions-api-v1", "legacy-fabric-permissions-api-v1-common"))
    missing = required - {name for name, _ in loaded}
    if missing:
        raise AssertionError(f"Missing optional modules {sorted(missing)}, see {log}")
    # A nested module with the same ID may have been selected over a supplied update.
    for name, version in requested.items():
        if (name, version) not in loaded:
            raise AssertionError(f"Expected {name} {version} in the loaded mod list, see {log}")


def ground_markers(corners, nibs):
    # Each entry is the expected marker ID and the block ID and metadata to restore.
    raised = {(9, 111), (11, 111)}
    states = {(5, 106): (9, 0), (11, 110): (35, 4)}
    result = {}
    for marker, points in ((89, corners), (41, nibs)):
        for x, z in points:
            y = 102 if (x, z) == (6, 105) else 104 if (x, z) in raised else 103
            result[x, y, z] = (marker, *states.get((x, z), (1, 0)))
    return result


# Both protocol clients use these explicit coordinates, independent of the outline algorithm.
MARKERS = {
    "rectangle": ground_markers(
        [(5, 105), (11, 105), (11, 111), (5, 111)],
        [(6, 105), (10, 105), (11, 106), (11, 110), (10, 111), (6, 111), (5, 110), (5, 106)]),
    "shape": ground_markers(
        [(6, 106), (11, 106), (11, 109), (9, 109), (9, 111), (6, 111)],
        # Each two-block edge of the notch has a single shared gold midpoint.
        [(7, 106), (10, 106), (11, 107), (11, 108), (10, 109), (9, 110), (8, 111), (7, 111), (6, 110), (6, 107)]),
    "frame": {(x, y, z): (41, 0, 0) for x in range(6, 11) for y in range(104, 108) for z in range(106, 111)
              if sum((x in (6, 10), y in (104, 107), z in (106, 110))) >= 2},
}


class ReleaseClient(Client):
    # Give 1.7.10's network pipeline time to switch from handshake to login.
    # Sending both frames together occasionally stalled before the first position.
    handshake_delay = .1


@contextlib.contextmanager
def release_session(name, port, log):
    with contextlib.closing(ReleaseClient(name, port)) as player:
        yield player
        # 1.7.10 ticks the play handler after processing incoming commands.
        # Let its periodic keepalive finish before requesting the fixture kick
        # so the same tick cannot queue that write behind the disconnect.
        previous_ping = player.keep_alives
        player.wait(lambda: player.keep_alives > previous_ping, "keepalive before disconnect")
        # Netty can deliver the kick before the next server tick removes the
        # player. Don't overlap the leave broadcast with another disconnect,
        # a staff rejoin or server shutdown. Staff can log out twice per boot.
        departed = f"{name} left the game"
        previous = log.read_text(errors="replace").count(departed)
        player.chat("/fixture disconnect")
        player.expect_disconnect("Fixture complete")
        for line in player.chats:
            if re.search(r"(?i)claim\s*#\d+", re.sub(r"§.", "", line)):
                raise AssertionError(f"Internal claim number in {name}'s chat: {line!r}")
        deadline = time.monotonic() + 5
        while log.read_text(errors="replace").count(departed) == previous:
            if time.monotonic() >= deadline:
                raise AssertionError(f"Server did not record {name} leaving, see {log}")
            time.sleep(.025)


def check_corner_chat(packets):
    # Legacy color codes in a plain text component turn white when the 1.7.10 client wraps it.
    def yellow_text(node):
        if not isinstance(node, dict):
            raise AssertionError(f"Unstyled claim corner text: {node!r}")
        text = node.get("text", "")
        if text and (node.get("color") != "yellow" or "§" in text):
            raise AssertionError(f"Expected a yellow JSON text component: {node!r}")
        return text + "".join(map(yellow_text, node.get("extra", [])))

    expected = ("Claim corner set! Use the shovel again at the opposite corner to claim a rectangle "
                "of land. To cancel, put your shovel away.")
    if len(packets) != 1 or yellow_text(packets[0]).split() != expected.split():
        raise AssertionError(f"Expected one complete claim corner packet, got {packets!r}")


def default_claim_checks(restart):
    """One player script for both protocols. Tuples after the actor are block hits (x, y, z, face)."""
    if restart:
        return [
            ("owner", "/claimslist", "x2, z105(-25 blocks)", "75 blocks left to spend"),
            ("guest", "/claimslist", "x4, z109(-100 blocks)", "0 blocks left to spend"),
            ("guest", "/claimkit", COOLDOWN),
        ]
    # The first kit slot equips the shovel. Wait for its mode prompt before clicking.
    mode = "Shovel returned to basic claims mode."
    basic = "Returned to basic claim creation mode."
    return [
        ("owner", "/fixture prepare", "verified prepare"),
        ("guest", "/fixture prepare", "verified prepare"),
        ("owner", "/fixture shovelDefaultLane", "verified shovelDefaultLane"),
        ("owner", "/3dc", "3D player claims are disabled"),
        ("guest", "/claim create 5 5 5", "3D player claims are disabled"),
        ("owner", "/claim 3", "100 total claim blocks"),
        ("owner", "/claim kit", KIT_RECEIVED, mode),
        ("owner", (5, 103, 105, 1), "Claim corner set!"),
        ("owner", (11, 103, 111, 1), "100 total claim blocks"),
        ("guest", "/claimkit", KIT_RECEIVED, mode),
        # A vanilla air click should find (8,105,128). Reject 4x25 without spending the 100 blocks.
        ("guest", (-1, 255, -1, 255), "Claim corner set!"),
        ("guest", (5, 103, 104, 1), "5 blocks wide"),
        ("guest", "/claim blocks", "100 more blocks"),
        ("guest", (4, 103, 109, 1), CREATED),
        ("guest", "/claimslist", "x4, z109(-100 blocks)", "0 blocks left to spend"),
        ("guest", "/subdivideclaim", "Subdivision mode."),
        ("guest", (5, 103, 109, 1), "Subdivision corner set!"),
        ("guest", (7, 103, 111, 1), "Subdivision created!"),
        ("guest", "/bc", basic),
        ("guest", "/3dsc", "3D Subdivision mode."),
        ("guest", (8, 104, 109, 1), "Subdivision corner set!"),
        ("guest", (8, 103, 112, 1), "Subdivision created!"),
        ("guest", "/3dssc", "3D shaped subdivision mode."),
        ("guest", "/bc", basic),
        ("owner", "/claim shape 2,105 4,105 4,106 8,106 8,108 2,108", "25 total claim blocks"),
        ("owner", "/claim shape 2,105 5,105 5,106 8,106 8,108 2,108", CREATED),
        ("owner", "/claimslist", "x2, z105(-25 blocks)", "75 blocks left to spend"),
    ]


def player_3d_checks(restart, permissions=False):
    """Two real players at the same X/Z, with an exact boundary between Y 107 and 108."""
    checks = [
        ("owner", "/fixture prepare", "verified prepare"),
        ("guest", "/fixture prepare", "verified prepare"),
    ]
    if not restart:
        if permissions:
            # The API's stock operator fallback should still permit creation. A real provider can revoke it.
            checks += [
                ("guest", "/3dc", "3D basic claims mode active."),
                ("guest", "/fixture denyPlayer3D", "verified denyPlayer3D"),
                ("guest", "/claim mode basic3d", NO_PERMISSION),
                ("guest", "/claim create 5 5 5", NO_PERMISSION),
                ("guest", "/fixture allowPlayer3D", "verified allowPlayer3D"),
            ]
        checks += [
            ("owner", "/claim mode basic3d", "3D basic claims mode active."),
            ("owner", "/fixture shovel", "verified shovel"),
            ("owner", "/fixture playerCorner", "verified playerCorner"),
            ("owner", (6, 103, 106, 1), "3D claim corner set."),
            ("owner", (10, 107, 110, 1), CREATED),
            ("guest", "/claim create 5 5 5", "overlap"),
        ]
    checks.append(("guest", "/fixture upperFloor", "verified upperFloor"))
    if not restart:
        checks += [
            ("guest", "/3dc", "3D basic claims mode active."),
            ("guest", "/claim create 10 10", "overlap"),
            ("guest", "/claim create 5 5 4", "3D claims must be at least 5"),
            ("guest", "/claim create 5 5 5", CREATED),
        ]
    cost = 125 if restart else 25
    checks += [
        (player, "/claimslist", f"x6, z106(-{cost} blocks)", f"{150 - cost} blocks left to spend")
        for player in ("owner", "guest")
    ]
    checks += [
        ("owner", "/fixture lowerAccess", "verified lowerAccess"),
        ("guest", "/fixture upperAccess", "verified upperAccess"),
        ("owner", "/claim extend up 1", "overlap"),
    ]
    if restart:
        checks += [
            ("owner", "/abandonclaim", "150 available claim blocks"),
            ("guest", "/abandonclaim", "150 available claim blocks"),
            ("owner", "/claim create 5 5 6", CREATED),
            ("owner", "/claimslist", "0 blocks left to spend"),
            ("owner", "/abandonclaim", "150 available claim blocks"),
            ("owner", "/claim create 8 11", "100 total claim blocks"),
            ("owner", "/claim create 5 20", CREATED),
            ("owner", "/claimslist", "50 blocks left to spend"),
            ("guest", "/claim create 5 5 5", "overlap"),
        ]
    return checks


def release_clients(port, restart, log, permissions, quick=False, script=None):
    # A "Done" log alone doesn't exercise the server's protocol pipeline.
    check_status(port)
    with release_session("ClaimOwner", port, log) as owner, release_session("GuestTester", port, log) as guest:
        def complete(player, prefix, expected):
            actual = player.complete(prefix)
            if actual != expected:
                raise AssertionError(f"Tab {prefix!r} returned {actual}, expected {expected}")

        def command(player, action, *expected):
            time.sleep(.4)  # Respect vanilla chat spam limits while exercising multiple edits.
            before = len(player.chats)
            player.chat(action)
            for line in expected:
                player.wait_chat(line, since=before)
                before = next(i + 1 for i in range(before, len(player.chats)) if line in player.chats[i])

        def fixture(player, action):
            time.sleep(.35)
            before = len(player.chats)
            player.chat("/fixture " + action)
            # The transfer pair is saved with up to 400 ticks left to run.
            timeout = {"waitTransfer": 35, "waitShrink": 10}.get(action, 5)
            player.wait_chat("verified " + action, since=before, timeout=timeout)

        if script:
            for actor, action, *replies in script:
                player = {"owner": owner, "guest": guest}[actor]
                if isinstance(action, str):
                    command(player, action, *replies)
                else:
                    before = len(player.chats)
                    player.send(8, struct.pack(">iBiBhBhhBBB", *action, 284, 1, 0, -1, 8, 15, 8))
                    player.wait_chat(replies[0], since=before)
            return

        def shovel():
            fixture(guest, "shovelLane")
            guest.wait_chat("§bShovel returned to basic claims mode.")
            start = len(guest.chats)
            # Vanilla sends the sentinel coordinates and face 255 for a use in air.
            air = struct.pack(">iBiBhBhhBBB", -1, 255, -1, 255, 284, 1, 0, -1, 0, 0, 0)
            guest.send(8, air)
            guest.wait_chat("§eClaim corner set!", since=start)
            guest.click(5, 103, 105, item=284)
            guest.send(8, air)  # Vanilla fallback for the same block click must not start a resize.
            guest.wait_chat(CREATED, since=start)
            created = next(i for i in range(start, len(guest.chats)) if CREATED in guest.chats[i])
            check_corner_chat(guest.chat_components[start:created])
            command(guest, "/claimslist", "§eworld: x5, z105(-60 blocks)")
            if any("Resizing claim." in line for line in guest.chats[start:]):
                raise AssertionError("Duplicate air packet started a second selection")
            before = len(guest.chats)
            guest.click(5, 103, 105, item=284)
            guest.wait_chat("§eResizing claim.", since=before)
            guest.click(4, 103, 105, item=284)
            guest.wait_chat("§aClaim resized. 25 available", since=before)
            fixture(owner, "shovel")
            before = len(owner.chats)
            owner.click(5, 103, 105, item=284)
            owner.wait_chat("overlap GuestTester's claim.", since=before)
            fixture(owner, "prepare")
            command(guest, "/abandonclaim", "§aClaim abandoned.")

        def markers(case, stick=False):
            expected = MARKERS[case]
            before, other = len(owner.blocks), len(guest.blocks)
            if stick:
                messages = len(owner.chats)
                owner.click(8, 104, 109, item=280)
                owner.wait_chat(INSPECTION, since=messages)
            else:
                command(owner, "/claim show", INSPECTION)
            command(owner, "/claim blocks", REMAINING)
            fixture(owner, "endUpdates")
            fixture(guest, "endUpdates")
            if any(data[0] in (41, 89) for _, data in guest.blocks[other:]):
                raise AssertionError("Private markers reached the guest")
            updates = owner.blocks[before:]
            shown = [(pos, data) for pos, data in updates if data[0] in (41, 89)]
            wanted = {pos: bytes((block, 0)) for pos, (block, _, _) in expected.items()}
            if len(shown) != len(wanted) or dict(shown) != wanted:
                raise AssertionError(f"Expected {len(wanted)} {case} markers, got {shown}")
            restored = dict(updates)
            for pos, (_, block, metadata) in expected.items():
                if restored.get(pos) != bytes((block, metadata)):
                    raise AssertionError(f"Marker restoration at {pos}, got {restored.get(pos)}")

        def chest(allowed, hold=False, player=guest, *, denial=None, at=(8, 104, 109)):
            before = len(player.opened)
            messages = len(player.chats)
            player.click(*at)
            # The reply establishes that the server finished processing the click.
            command(player, "/claim blocks", REMAINING)
            if len(player.opened) != before + int(allowed):
                raise AssertionError(f"Unexpected chest access at {at}, expected {allowed}")
            if denial and denial not in player.chats[messages:]:
                raise AssertionError(f"Expected {denial!r}, received {player.chats[messages:]}")
            if allowed and not hold:
                player.send(0x0D, player.opened[-1][:1])

        def subdivisions():
            # GuestTester owns this temporary parent. ClaimOwner has no inherited access.
            command(guest, "/claim 4", CREATED)
            fixture(owner, "shovel")
            command(owner, "/sc", "§eSubdivision mode.")
            before = len(owner.chats)
            owner.click(6, 103, 106, item=284)
            owner.wait_chat(NO_PERMISSION, since=before)
            command(owner, "/bc", "§aReturned to basic claim creation mode.")
            fixture(owner, "prepare")
            fixture(guest, "subdivisionLane")
            for mode, feedback, above in (("/subdivideclaim", "§eSubdivision mode.", True),
                                          ("/3dsc", "§e3D Subdivision mode.", False)):
                command(guest, mode, feedback)
                before = len(guest.chats)
                guest.click(6, 103, 106, item=284)
                guest.wait_chat("§eSubdivision corner set!", since=before)
                guest.click(10, 105, 110, item=284)
                guest.wait_chat("§aSubdivision created!", since=before)
                command(guest, "/bc", "§aReturned to basic claim creation mode.")
                command(guest, "/containertrust ClaimOwner",
                        "§aGranted ClaimOwner permission to access containers and animals in this claim.")
                chest(True, player=owner)
                chest(above, player=owner, at=(8, 107, 109))
                chest(False, player=owner, at=(11, 104, 109))
                command(guest, "/abandonclaim", "§aClaim abandoned.")
                chest(False, player=owner)
            draw_volume(guest)
            command(guest, "/ct ClaimOwner", "§aGranted ClaimOwner")
            chest(True, player=owner)
            chest(False, player=owner, at=(8, 107, 109))
            command(guest, "/abandonclaim", "§aClaim abandoned.")
            chest(False, player=owner)
            command(guest, "/abandonclaim", "§aClaim abandoned.")
            fixture(owner, "prepare")

        def draw_volume(player):
            command(player, "/3dssc", "§e3D shaped subdivision mode.")
            for x, z in ((6, 106), (10, 106), (10, 108), (8, 108), (8, 110), (6, 110)):
                before = len(player.chats)
                player.click(x, 103, z, item=284)
                player.wait_chat("§eCorner set.", since=before)
            before = len(player.chats)
            player.click(6, 103, 106, item=284)
            player.wait_chat("§eOutline closed at Y=103.", since=before)
            player.click(10, 105, 110, item=284)
            player.wait_chat("§aShaped subdivision created.", since=before)
            command(player, "/bc", "§aReturned to basic claim creation mode.")

        def scroll_volume():
            if not restart:
                fixture(owner, "prepare")
                fixture(guest, "prepare")
                fixture(owner, "subdivisionLane")
                fixture(owner, "shovel")
                draw_volume(owner)
                command(owner, "/restrictsubclaim", "§aThis subclaim's permissions will no longer inherit")
                fixture(guest, "shovel")
                command(guest, "/src", NO_PERMISSION)
                fixture(guest, "prepare")
            fixture(owner, "scrollProbe" if restart else "scrollLane")

            def step(label):
                command(owner, label, "§eScroll resize:")
                before = len(owner.chats)
                owner.send(9, struct.pack(">h", 8))
                owner.wait_chat("Y 103–106", since=before)
                # A real 1.7.10 client echoes the server's hotbar correction on its next tick.
                owner.send(9, struct.pack(">h", 0))

            if not restart:
                complete(owner, "/claim scroll", ["scrollresize"])
                complete(owner, "/sr c", ["cancel"])
                chest(False)
                chest(True, at=(8, 106, 109))
                first, other = len(owner.blocks), len(guest.blocks)
                step("/sr")
                fixture(owner, "endUpdates")
                fixture(guest, "endUpdates")
                shown = dict(owner.blocks[first:])
                if shown.get((8, 106, 109)) != bytes((41, 0)) or shown.get((10, 106, 109)) == bytes((41, 0)):
                    raise AssertionError("Missing or rectangular scroll preview at Y=106")
                if any(data[0] in (41, 89) for _, data in guest.blocks[other:]):
                    raise AssertionError("Private scroll preview reached guest")
                chest(True, at=(8, 106, 109))
                before = len(owner.chats)
                owner.dig(7, 103, 107)
                owner.wait_chat("§eScroll resize cancelled.", since=before)
                fixture(owner, "endUpdates")
                if dict(owner.blocks[first:])[(8, 106, 109)][0] != 54:
                    raise AssertionError("Cancel did not restore the chest under the preview")
                chest(True, at=(8, 106, 109))
                step("/scrollresizeclaim")
                command(owner, "/claim sr cancel", "§eScroll resize cancelled.")
                step("/claim scrollresize")
                before = len(owner.chats)
                owner.click(7, 103, 107, item=284)
                owner.send(8, struct.pack(">iBiBhBhhBBB", -1, 255, -1, 255, 284, 1, 0, -1, 0, 0, 0))
                owner.wait_chat("§aClaim resized.", since=before)
                fixture(owner, "scrollAppliedRelease")
            # Guest can use the parent in the notch and immediately above the restricted child.
            chest(False)
            chest(False, at=(8, 106, 109))
            chest(True, at=(10, 104, 109))
            fixture(owner, "scrollAbove")
            chest(True, at=(8, 107, 109))
            if restart:
                command(owner, "/abandonclaim", "§aClaim abandoned.")
                fixture(owner, "prepare")
                chest(True)
            print(f"Verified scroll volume, restricted child and notch, restart={restart}", flush=True)

        def take(player, window, slot, count):
            player.send(0x0E, window + struct.pack(">hbhbhbhh", slot, 0, slot + 1, 0, 57, count, 0, -1))

        def split_chest():
            fixture(owner, "prepare")
            fixture(guest, "splitChest")
            # Open the wilderness side and pick up a stack from the side about to be claimed.
            chest(True, hold=True, at=(11, 104, 109))
            window = guest.opened[-1][:1]
            take(guest, window, 0, 3)
            fixture(guest, "splitCarried")
            command(owner, "/claim 2", CREATED)  # x10 claimed, x11 wilderness
            fixture(guest, "revoked")
            take(guest, window, 1, 5)
            fixture(guest, "splitRetained")
            chest(False, at=(11, 104, 109))
            command(owner, "/ct GuestTester", "§aGranted GuestTester")
            chest(True, at=(10, 104, 109))
            chest(True, hold=True, at=(11, 104, 109))
            take(guest, guest.opened[-1][:1], 1, 5)
            fixture(guest, "splitTrusted")
            command(owner, "/untrust GuestTester", "§aRevoked GuestTester's access to this claim.")
            fixture(guest, "splitClosed")
            chest(False, at=(11, 104, 109))
            fixture(guest, "trappedNeighbor")
            chest(True, hold=True, at=(11, 104, 109))
            fixture(guest, "singleChest")
            guest.send(0x0D, guest.opened[-1][:1])
            chest(False, at=(10, 104, 109))
            command(owner, "/claim abandon", "§aClaim abandoned.")

        def staff_accounts():
            with release_session("StaffTester", port, log) as staff:
                fixture(staff, "prepare")
                if permissions:
                    fixture(staff, "permissionYes")
                complete(staff, "/aclaim ign", ["ignore"])
                complete(staff, "/claim kit Gue", ["GuestTester"])
                complete(staff, "/claimkit Cl", ["ClaimOwner"])
                command(guest, "/claim kit ClaimOwner", NO_PERMISSION)
                before = len(guest.chats)
                command(staff, "/claimkit GuestTester", "§aGave a claim kit to GuestTester.")
                guest.wait_chat(KIT_RECEIVED, since=before)
                command(guest, "/claim kit", COOLDOWN)
                command(staff, "/claim kit NobodyOnline", "§cUse the exact name")
                command(staff, "/claimslist ClaimOwner", *CLAIMS_LIST)
                command(staff, "/adjustbonusclaimblocks ClaimOwner 12", "§aAdjusted ClaimOwner's bonus claim blocks by 12. New total bonus blocks: 12.")
                command(staff, "/aclaim blocks bonus ClaimOwner -2", "§aAdjusted ClaimOwner's bonus claim blocks by -2. New total bonus blocks: 10.")
                command(staff, "/setaccruedclaimblocks ClaimOwner 200", "§aUpdated accrued claim blocks.")
                command(owner, "/claim blocks", REMAINING + "161 more blocks.")
                for denied in ("/claimslist ClaimOwner", "/adminclaimslist", "/adjustbonusclaimblocks ClaimOwner 9",
                               "/setaccruedclaimblocks ClaimOwner 0", "/deleteclaim", "/ignoreclaims"):
                    command(guest, denied, NO_PERMISSION)
                fixture(staff, "queueArea")
                command(staff, "/claim 4", CREATED)
                fixture(staff, "queueShrink")
                command(staff, "/claim resize 3", "§aClaim resized.")
                fixture(staff, "waitShrink")
                fixture(staff, "checkShrink")
                fixture(staff, "queueTransfer")
                command(staff, "/claim resize 4", "§aClaim resized.")
                command(staff, "/transferclaim GuestTester", "§eRepeat /transferclaim")
                command(staff, "/transferclaim GuestTester confirm", "§aClaim transferred.")
                command(staff, "/claim resize 3", NO_PERMISSION)
                fixture(staff, "pendingTransfer")

        def staff_access():
            command(owner, "/claim 3", CREATED)
            command(owner, "/claim blocks", REMAINING + "161 more blocks.")
            with release_session("StaffTester", port, log) as staff:
                fixture(staff, "prepare")
                command(staff, "/deleteclaim", "§aClaim deleted.")
                command(staff, "/aclaim create 2", CREATED)
                command(staff, "/adminclaimslist", "§eClaims:", "§eworld: x6, z106")
                command(staff, "/aclaim adminlist", "§eClaims:", "§eworld: x6, z106")
                command(staff, "/aclaim delete", "§aClaim deleted.")
                command(owner, "/claim create 3", CREATED)
                chest(False, player=staff, denial="§eChest protected by ClaimOwner")
                command(staff, "/ignoreclaims", "§aNow ignoring claims.")
                command(staff, "/claim resize 1", NO_PERMISSION)
                chest(True, player=staff)
                command(staff, "/aclaim ignore", "§aNow respecting claims.")
                chest(False, player=staff)
                command(staff, "/ignoreclaims", "§aNow ignoring claims.")
            # Rejoin with operator permission intact. The previous session's override must be gone.
            with release_session("StaffTester", port, log) as staff:
                fixture(staff, "prepare")
                if permissions:
                    fixture(staff, "permissionYes")
                chest(False, player=staff)
                command(staff, "/aclaim ignore", "§aNow ignoring claims.")
                fixture(staff, "allowed")
                fixture(staff, "stock")
                chest(True, hold=True, player=staff)
                window = staff.opened[-1][:1]
                take(staff, window, 0, 3)
                fixture(staff, "carried")
                staff.chat("/deop StaffTester")
                fixture(staff, "revoked")
                if permissions:
                    fixture(staff, "permissionNo")
                complete(staff, "/claim tools Gue", [])
                take(staff, window, 1, 5)
                fixture(staff, "retained")
                command(staff, "/ignoreclaims", NO_PERMISSION)
                command(staff, "/deleteclaim", NO_PERMISSION)
                fixture(staff, "denied")
                chest(False, player=staff)
            command(owner, "/claim abandon", "§aClaim abandoned.")

        if quick:
            fixture(owner, "prepare")
            fixture(guest, "prepare")
            if not restart:
                command(owner, "/claim 3", CREATED)
                chest(False, denial="§cYou don't have ClaimOwner's permission to use that.")
                command(owner, "/containertrust GuestTester", "§aGranted GuestTester")
            command(owner, "/claimslist", *CLAIMS_LIST)
            command(owner, "/trustlist", *TRUST_LIST)
            chest(True)
            if restart:
                command(owner, "/untrust GuestTester", "§aRevoked GuestTester's access to this claim.")
                chest(False, denial="§eChest protected by ClaimOwner")
                command(owner, "/abandonclaim", "§aClaim abandoned.")
                chest(True)
            return

        if restart:
            fixture(guest, "queueArea")
            command(guest, "/claimslist", "§eworld: x36, z104(-81 blocks)")
            fixture(guest, "waitTransfer")
            fixture(guest, "checkTransfer")
            fixture(guest, "loadDistant")
            fixture(guest, "checkDistant")
            time.sleep(2)  # Let vanilla consume the two extra fixture commands before the cart checks.
            command(guest, "/abandonclaim", "§aClaim abandoned.")
        fixture(owner, "prepare")
        fixture(guest, "prepare")
        if permissions:
            fixture(guest, "permissionNo")
        complete(guest, "/claimk", ["/claimkit"])
        complete(guest, "/claim k", ["kit"])
        complete(guest, "/claim mode 3ds", ["3dshaped"])
        complete(guest, "/3dss", ["/3dssc"])
        complete(guest, "/claim kit Cl", [])
        complete(guest, "/aclaim", [])
        complete(guest, "/ct Cl", ["ClaimOwner"])
        complete(guest, "/hel", ["/help"])
        complete(guest, "hi Cl", ["ClaimOwner"])
        if restart:
            complete(guest, "/claim to", ["tools"])
            complete(guest, "/getto", ["/gettools"])
            complete(guest, "/gettools Cl", [])
        if not restart:
            command(guest, "/claim kit extra extra", "§eUsage: /claim kit")
            command(guest, "/claimkit", KIT_RECEIVED)
            command(guest, "/claim kit", COOLDOWN)
            shovel()
            subdivisions()
            fixture(guest, "kit")
            command(guest, "/claim help", "§e/claim create [radius]")
            command(guest, "/aclaim create 2", NO_PERMISSION)
            fixture(guest, "cacheOutside")
            command(owner, "/claim 4", CREATED)
            fixture(guest, "useCached")
            command(owner, "/extendclaim 1", "§aClaim resized.")
            fixture(guest, "cacheInside")
            command(owner, "/claim resize 3", "§aClaim resized.")
            fixture(guest, "useCached")
            fixture(guest, "checkCached")
            command(owner, "/claimslist", *CLAIMS_LIST)
            before = len(owner.blocks)
            for ignored in ("/gp3d show", "/claimant show"):
                time.sleep(.6)
                owner.chat(ignored)
            fixture(owner, "endUpdates")
            if any(data[0] in (41, 89) for _, data in owner.blocks[before:]):
                raise AssertionError("An unrelated command displayed claim markers")
            fixture(owner, "stick")
            markers("rectangle", stick=True)
            fixture(guest, "randomTicks")
            fixture(guest, "checkRandom")
            fixture(guest, "environment")
            fixture(guest, "machine")
            chest(False, denial="§cYou don't have ClaimOwner's permission to use that.")
            fixture(guest, "denied")
            command(owner, "/containertrust GuestTester", "§aGranted GuestTester permission to access containers and animals in this claim.")
            command(owner, "/trustlist", *TRUST_LIST)
            command(guest, "/trustlist", "§cYou don't have ClaimOwner's permission to manage permissions here.")
            chest(True)
            fixture(guest, "denied")
            command(owner, "/claim trust GuestTester build", "§aGranted GuestTester permission to build in this claim.")
            fixture(guest, "allowed")
            command(owner, "/claimpvp", "§aPvP disabled in this claim.")
            fixture(guest, "safe")
            command(owner, "/claim pvp", "§aPvP enabled in this claim.")
            fixture(guest, "pvp")
            scroll_volume()
            staff_accounts()
        else:
            scroll_volume()
            for label in ("/claimkit", "/claim tools", "/gettools"):
                command(guest, label, CUSTOM_COOLDOWN)
            markers("rectangle")
            fixture(guest, "deferred")
            chest(True)
            fixture(guest, "allowed")
            fixture(guest, "stock")
            chest(True, hold=True)
            window = guest.opened[-1][:1]
            # Left-click the first stack onto the cursor. Reuse the original
            # window ID after revocation and verify both inventories directly.
            take(guest, window, 0, 3)
            fixture(guest, "carried")
            command(owner, "/untrust GuestTester", "§aRevoked GuestTester's access to this claim.")
            take(guest, window, 1, 5)
            fixture(guest, "retained")
            fixture(guest, "cart")
            window = guest.opened[-1][:1]
            take(guest, window, 0, 3)
            fixture(guest, "moveCart")
            take(guest, window, 1, 5)
            fixture(guest, "movedCart")
            fixture(guest, "denied")
            chest(False)
            command(owner, "/abandonclaim", "§aClaim abandoned.")
            chest(True)
            fixture(owner, "prepare")
            command(owner, "/claim 3d 2 4", CREATED)
            markers("frame")
            fixture(guest, "volume")
            chest(False)
            command(owner, "/claim sub 1 2", "§aSubdivision created!")
            command(owner, "/claim restrictsubclaim", "§aThis subclaim's permissions will no longer inherit")
            command(owner, "/claim abandon", "§aClaim abandoned.")
            command(owner, "/claim abandon", "§aClaim abandoned.")
            fixture(owner, "prepare")
            command(owner, "/claim shape 6,106 11,106 11,109 9,109 9,111 6,111", CREATED)
            markers("shape")
            fixture(guest, "shape")
            chest(False)
            command(owner, "/claim abandon", "§aClaim abandoned.")
            command(owner, "/claim show", "§bNo one has claimed this block.")
            staff_access()
            split_chest()


def staged_jar(directory, platform, game):
    """Select the advertised server download, never a per-generation development JAR."""
    manifest, = directory.glob("GriefPrevention3D-*.json")
    data = json.loads(manifest.read_text(encoding="utf-8"))
    version = data["version"]
    family = "Ornithe" if platform.startswith("Ornithe") else platform
    loader = {"Ornithe": "ornithe", "Babric": "babric", "LegacyFabric": "legacy-fabric"}[family]
    name = f"GriefPrevention3D-{family}-{version}.jar"
    row, = [item for item in data["artifacts"] if item["name"] == name]
    listing = row["modrinth"]
    if (listing["loaders"] != [loader] or game not in listing["game_versions"]
            or listing["environment"] != "dedicated_server_only"
            or listing["filename"] != "GriefPrevention3D.jar"):
        raise ValueError(f"Wrong release listing for {platform} {game}: {listing}")
    jar = directory / name
    if jar.stat().st_size != row["bytes"] or hashlib.sha256(jar.read_bytes()).hexdigest() != row["sha256"]:
        raise ValueError(f"Release manifest mismatch for {jar}")
    return jar


def check(args, loader, platform, game):
    target = f"{platform}-{game}"
    beta = game.startswith("b")
    # The fixtures use the same intermediary names as the corresponding adapter.
    fixture = f"{platform}-{'b1.7.3' if beta else '1.7.10'}"
    folder = Path(tempfile.mkdtemp(dir=BUILD, prefix=f"{loader}-{target}-"))
    print(f"Testing {loader} {target} in {folder}", flush=True)
    (folder / "mods").mkdir()
    if args.release_assets or args.ranged_ornithe:
        # Exercise the exact download under its Modrinth filename on each mapping set.
        installed = folder / "mods/GriefPrevention3D.jar"
        source = staged_jar(args.release_assets, platform, game) if args.release_assets else args.ranged_ornithe
        shutil.copyfile(source, installed)
        print(f"Installed {installed.name} SHA-256 {hashlib.sha256(installed.read_bytes()).hexdigest()}", flush=True)
    else:
        artifact = BUILD / "libs" / f"GriefPrevention3D-{target}.jar"
        installed = folder / "mods" / artifact.name
        shutil.copyfile(artifact, installed)
    ranged = platform.startswith("Ornithe") and (args.release_assets or args.ranged_ornithe)
    if ranged:
        with ZipFile(installed) as archive:
            mod = json.loads(archive.read("fabric.mod.json"))
        if (mod["id"] != "griefprevention3d" or mod["environment"] != "server"
                or mod["depends"]["minecraft"] != ornithe_versions()):
            raise AssertionError(f"Expected the ranged Ornithe server JAR, got {mod}")
    else:
        verify(installed, platform, game)
    shutil.copy(BUILD / "fixtures" / f"fixture-{fixture}.jar", folder / "mods")
    mod_ids = {}
    for mod in args.mod:
        with ZipFile(mod) as archive:
            metadata = json.loads(archive.read("fabric.mod.json"))
            if metadata["id"] in mod_ids:
                raise ValueError(f"Duplicate mod ID in {mod}")
            mod_ids[metadata["id"]] = metadata["version"]
        if (folder / "mods" / mod.name).exists():
            raise ValueError(f"Duplicate mod filename {mod.name}")
        shutil.copy(mod, folder / "mods")
    paths = [str(path.resolve(strict=True)) for path in args.library]
    server = game_server(game, args.offline)
    quilt = loader == "quilt"
    if args.profile and not quilt and not beta:
        # Fabric discovers logging libraries in an unordered set. Give it the
        # original logging resources separately, or it can pick up Minecraft's
        # embedded Log4j API alongside the profile's newer Log4j Core.
        resources = folder / "logging"
        resources.mkdir()
        with ZipFile(server) as archive:
            (resources / "log4j2.xml").write_bytes(archive.read("log4j2.xml"))
        paths.append(str(resources))
        paths.extend(map(str, pinned({"fabric-logging"}, args.offline)))
    quilt_beta = quilt and beta and platform == "Ornithe"
    quilt_version = args.quilt_beta_loader or QUILT_LOADERS[0]
    paths.extend(map(str, libraries(loader, target, args.offline, quilt_version,
                                    keep_calamus=args.quilt_beta_overlay)))
    paths.append(str(server))
    main = ("org.quiltmc" if quilt else "net.fabricmc") + ".loader.impl.launch.knot.KnotServer"
    flags = ["-Dgp3d.integrationTest=true"]
    if args.quilt_beta_overlay:
        calamus, = pinned({target}, offline=True)
        flags.append(quilt_beta_overlay(server, calamus, game))
    if args.delay_release_activation:
        flags.append("-Dgp3d.delayReleaseActivation=true")
    if args.quilt_copy_networking:
        # Beta interrupts its network reader. Avoid a first interruptible read
        # of OSL's packet handlers from Quilt's virtual filesystem on that thread.
        flags.append("-Dloader.workaround.jar_copied_mods=osl-networking")
    if beta and mod_ids:
        # Beta lacks the default logging configuration shipped with later servers.
        # Capture the loader's mod list when a library adds Log4j to the classpath.
        config = folder / "log4j2-test.xml"
        config.write_text('<Configuration><Appenders><Console name="stdout"><PatternLayout/></Console>'
                          '</Appenders><Loggers><Root level="info"><AppenderRef ref="stdout"/></Root>'
                          '</Loggers></Configuration>')
        flags.append(f"-Dlog4j.configurationFile={config}")
    if platform.startswith("Ornithe"):
        prefix = "loader" if quilt else "fabric"
        flags.append(f"-D{prefix}.gameVersion={game}")
        if platform == "Ornithe":
            flags.append(f"-D{prefix}.fixPackageAccess=true")
    if beta:
        (folder / "ops.txt").write_text("stafftester\n")
        # Both the ordinary Beta client and StationAPI's embedded test client run in this folder.
        (folder / "expected-markers.txt").write_text("".join(
            f"{case} {x},{y},{z} {marker} {block} {meta}\n"
            for case, markers in MARKERS.items() for (x, y, z), (marker, block, meta) in markers.items()))
    else:
        # Native 1.7.10 operator entries use the offline game profile, independent of GP3D's claim identity.
        profile = uuid.UUID(bytes=hashlib.md5(b"OfflinePlayer:StaffTester").digest(), version=3)
        (folder / "ops.json").write_text(json.dumps([{"uuid": str(profile), "name": "StaffTester", "level": 4}]))
        shutil.copyfile(args.eula, folder / "eula.txt")
    data = folder / "plugins/GriefPreventionData"
    previous = folder / "config/GriefPrevention3D"
    # These disposable boundary tests use deliberately small rectangles and polygons.
    # Keep the same fixture-only limits through migration, including the offline identity marker
    # required whenever the data folder already contains a config at startup.
    limits = ("GriefPrevention:\n  Claims:\n    MinimumWidth: 1\n    MinimumArea: 1\n"
              "    ShapedMinimumArea: 1\n    Allow3DClaims: true\n    Minimum3DClaimSize: 4\n")
    if args.player_3d:
        limits = "GriefPrevention:\n  Claims:\n    Allow3DClaims: true\n    InitialBlocks: 150\n"
    if not args.defaults:
        data.mkdir(parents=True)
        (data / "identity.mode").write_text("name\n")
        (data / "config.yml").write_text(limits)
    overrides = ("Messages:\n"
                 "  ClaimKitCooldown:\n"
                 "    Text: '&dNext kit in {0}.'\n"
                 "  NoContainersPermission: '&eChest protected by {0}'\n")
    for attempt in (0, 1):
        script = None
        if args.player_3d:
            if attempt:
                # Both existing 5x5x5 claims should now cost 125 instead of 25.
                limits += "    Use2DClaimBlockCostFor3DClaims: false\n"
                (data / "config.yml").write_text(limits)
            script = player_3d_checks(attempt, "legacy-fabric-api" in mod_ids)
        elif args.defaults:
            script = default_claim_checks(attempt)
        if attempt and not args.defaults:
            # Recreate a pre-upgrade server from the first run's real claims, accounts and cooldowns.
            (data / "messages.yml").write_text(overrides, encoding="utf-8")
            previous.parent.mkdir(exist_ok=True)
            data.rename(previous)
            with (previous / "alias.yml").open("x") as aliases:
                aliases.write("subcommands:\n  claim:\n    kit:\n      commands: [kit, tools]\n      standalone: [gettools]\n")
        with socket.socket() as listener:
            listener.bind(("127.0.0.1", 0))
            port = listener.getsockname()[1]
        (folder / "server.properties").write_text(
            f"server-ip=127.0.0.1\nserver-port={port}\nonline-mode=false\nallow-nether=false\n"
            "level-type=flat\nlevel-seed=12345\nspawn-animals=false\nspawn-monsters=false\n"
            "generate-structures=false\nspawn-protection=0\nview-distance=3\n")
        station = beta and "stationapi" in mod_ids
        probe = [f"-Dgp3d.stationPort={port}", f"-Dgp3d.stationAttempt={attempt}"] if station else []
        log = folder / f"server-{attempt}.log"
        with log.open("w") as output:
            process = subprocess.Popen([args.java, "-Xmx640m", "-XX:ActiveProcessorCount=2", "-Djava.awt.headless=true",
                                        *flags, *probe, "-cp", os.pathsep.join(paths), main, "nogui"],
                                       cwd=folder, stdin=subprocess.PIPE, stdout=output, stderr=subprocess.STDOUT, text=True)

        def console(line):
            process.stdin.write(line + "\n")
            process.stdin.flush()

        try:
            deadline = time.monotonic() + 100
            while "Done (" not in log.read_text(errors="replace"):
                if process.poll() is not None or time.monotonic() > deadline:
                    raise AssertionError(f"Server failed to start, see {log}")
                time.sleep(.15)
            contents = log.read_text(errors="replace")
            if "[GP3D] Historical server ready" not in contents:
                raise AssertionError(f"GP3D did not initialize, see {log}")
            if ranged:
                if f"Loading Minecraft {game} with {loader.title()} Loader " not in contents:
                    raise AssertionError(f"Expected {loader} on Minecraft {game}, see {log}")
                adapter = ("beta" if beta else "release") + ("1" if platform == "OrnitheGen1" else "2")
                selected = re.findall(r"\[GP3D\] Ornithe adapter (\w+)", contents)
                if selected != [adapter]:
                    raise AssertionError(f"Expected only {adapter}, got {selected}, see {log}")
            if (data / "identity.mode").read_text().strip() != "name" or (previous / "identity.mode").exists():
                raise AssertionError(f"Unexpected GP3D data location or identity mode, see {log}")
            config = (data / "config.yml").read_text(encoding="utf-8")
            if args.defaults:
                for key, value in (("MinimumWidth", 5), ("MinimumArea", 100), ("ShapedMinimumWidth", 1),
                                   ("ShapedMinimumArea", 25), ("ClaimKitDelay", 86400),
                                   ("AllowBasicClaims", "true"), ("Allow3DClaims", "false"),
                                   ("Minimum3DClaimSize", 5), ("Maximum3DClaimHeight", 0),
                                   ("Use2DClaimBlockCostFor3DClaims", "true")):
                    if not re.search(rf"^ +{key}: {value}$", config, re.MULTILINE):
                        raise AssertionError(f"Expected default {key} {value}, see {log}")
            elif config != limits:
                raise AssertionError(f"Fixture claim limits changed, see {log}")
            if not (data / "Lang/messages_en.yml").is_file() or not (data / "messages.yml").is_file():
                raise AssertionError(f"Missing message resources, see {log}")
            if attempt and not args.defaults and (data / "messages.yml").read_text(encoding="utf-8") != overrides:
                raise AssertionError(f"Restart overwrote custom messages, see {log}")
            if attempt and not args.defaults and not (data / "alias.yml").is_file():
                raise AssertionError(f"Existing aliases did not migrate, see {log}")
            if quilt_beta:
                check_mod_list(contents, {"quilt_loader": quilt_version}, log)
                if args.quilt_beta_overlay and "Loaded mapping namespaces: [intermediary, official]" not in contents:
                    raise AssertionError(f"Quilt did not select the Gen2 server mappings, see {log}")
                # These Beta patches share all 444 intermediary server class names.
                # Compare with the independent Tiny Remapper build of the compile-time target.
                remapped, = folder.glob(".cache/quilt_loader/remappedJars/*/server-intermediary.jar")
                with ZipFile(remapped) as actual, ZipFile(BUILD / "minecraft/BetaIntermediary.jar") as expected:
                    if ({n for n in actual.namelist() if n.endswith(".class")}
                            != {n for n in expected.namelist() if n.endswith(".class")}):
                        raise AssertionError(f"Quilt remapped a different Gen2 server, see {log}")
            if mod_ids:
                check_mod_list(contents, mod_ids, log)
                if beta and args.profile:
                    check_mod_list(contents, {"osl-lifecycle-events": "0.6.0+mcb1.3-mcb1.7.3"}, log)
                if args.quilt_copy_networking:
                    check_mod_list(contents, {"osl-networking": "0.9.0+mcb1.0-mc13w39b"}, log)
                    if not attempt and "Copying osl-networking to a temporary jar file" not in contents:
                        raise AssertionError(f"Quilt did not copy the OSL networking module, see {log}")
                    cached, = folder.glob(".cache/quilt_loader/transform-cache-server/transformed-mod-osl-networking-v*.jar")
                    with ZipFile(cached) as jar:
                        for name in ("Connections", "NotOnMainThreadException"):
                            jar.getinfo(f"net/ornithemc/osl/networking/impl/{name}.class")
            if station:
                deadline = time.monotonic() + 55
                while True:
                    contents = log.read_text(errors="replace")
                    if "[GP3D test] Station clients passed" in contents:
                        break
                    if (process.poll() is not None or time.monotonic() > deadline
                            or "[GP3D test] Station clients failed" in contents):
                        raise AssertionError(f"StationAPI clients failed, see {log}")
                    time.sleep(.15)
            elif beta:
                client = os.pathsep.join(map(str, (BUILD / "classes/java/betaClient", BUILD / "minecraft/BetaNamed.jar")))
                # Gen1 OSL 0.16.3-server and Gen2 0.18.0 use the strict protocol 14 client.
                extended = platform == "Ornithe" and "osl" in mod_ids and mod_ids["osl"] != "0.18.0"
                client_flags = ["-Dgp3d.oslClient=true"] if extended else []
                if args.delay_beta_handshake:
                    client_flags.append("-Dgp3d.delayBetaHandshake=true")
                if args.quick:
                    client_flags.append("-Dgp3d.quick=true")
                if script:
                    client_flags.append("-Dgp3d.script=true")
                    with (folder / "claims.tsv").open("w", encoding="utf-8") as output:
                        for actor, action, *replies in script:
                            if not isinstance(action, str):
                                action = ",".join(map(str, action))
                            print(actor, action, *replies, sep="\t", file=output)
                subprocess.run([args.java, *client_flags, "-cp", client, "com.griefprevention.fixture.BetaClient", str(port), str(attempt)],
                               cwd=folder, check=True, timeout=55)
            else:
                release_clients(port, attempt, log, "legacy-fabric-api" in mod_ids, args.quick, script)
        finally:
            if process.poll() is None:
                try:
                    console("stop")
                    process.wait(timeout=30)
                finally:
                    if process.poll() is None:
                        process.kill()
                        process.wait()
            process.stdin.close()
        contents = log.read_text(errors="replace")
        check_server_log(contents, log)
        if process.returncode:
            raise AssertionError(f"Server exited with {process.returncode}, see {log}")
        if args.player_3d:
            print("Verified volume pricing on restart, separate refunds and whole-column exclusion" if attempt else
                  "Verified independent stacked claims, shovel and command creation and exact Y boundaries", flush=True)
            continue
        if args.defaults:
            print("Verified saved claims, balances and kit cooldown" if attempt else
                  "Verified default limits, near and far clicks, subdivisions and shapes", flush=True)
            continue
        if args.quick:
            print("Verified saved trust, revocation and abandonment" if attempt else
                  "Verified claim creation, denied chest and container trust", flush=True)
            continue
        if args.delay_release_activation:
            # A status query, owner, guest and staff. Staff also rejoins after restart.
            delayed = contents.count("[GP3D test] Network tick before channel activation")
            if delayed < 4 + attempt:
                raise AssertionError(f"Only {delayed} connections crossed a network tick, see {log}")
            print(f"Verified {delayed} connections with delayed activation", flush=True)
        if not attempt:
            random_sides = re.findall(r"\[GP3D test\] random callback side=(\d+)", contents)
            if sorted(random_sides) != ["0", "1"]:
                raise AssertionError(f"Missing random tick controls: {random_sides}, see {log}")
        if "legacy-fabric-api" in mod_ids and not beta:
            results = re.findall(r"\[GP3D test\] Legacy Fabric player permission=(\w+)", contents)
            if results != (["false", "true", "false"] if attempt else ["false", "true"]):
                raise AssertionError(f"Unexpected player permission checks: {results}, see {log}")
        callbacks = re.findall(r"\[GP3D test\] queued callback x=(\d+) y=(\d+)", contents)
        expected = [("42", "78"), ("45", "81")] if attempt else [("42", "70"), ("45", "73")]
        if sorted(callbacks) != expected:
            raise AssertionError(f"Missing, repeated or early scheduled ticks: {callbacks}, see {log}")
        if attempt:
            print("Verified live shrink and transferred claim after restart with "
                  + ("requeued Beta work" if beta else "restored Anvil ticks"), flush=True)
        retained = "[GP3D test] Retained reads and insertions verified after creation and shrink, types="
        if contents.count(retained + ("3" if beta else "7")) != 1:
            raise AssertionError(f"Missing or repeated retained stack check, see {log}")
        if not beta:
            if contents.count("[GP3D test] Verified 8 rolling storage carts") != 1:
                raise AssertionError(f"Missing or repeated rail check, see {log}")
            if contents.count("[GP3D test] end-of-tick disconnect") != 3 + attempt:
                raise AssertionError(f"Unexpected end-of-tick disconnect count, see {log}")
            expected = (["environment", "denied", "denied", "allowed", "safe", "pvp"] if not attempt else
                        ["allowed", "denied", "volume", "shape", "allowed", "denied"])
            splashes = re.findall(r"\[GP3D test\] verified splash (\w+)", contents)
            if splashes != expected:
                raise AssertionError(f"Unexpected splash checks {splashes}, see {log}")
    label = "player-3d " if args.player_3d else "defaults " if args.defaults else "quick " if args.quick else ""
    print(f"PASS {label}{loader} {target} including restart", flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("java")
    parser.add_argument("--offline", action="store_true")
    parser.add_argument("--target", help="Select an exact game or full profile, otherwise match a substring")
    source = parser.add_mutually_exclusive_group()
    source.add_argument("--release-assets", type=Path, metavar="DIR",
                        help="Test the three staged server downloads against their release manifest")
    source.add_argument("--ranged-ornithe", type=Path, metavar="JAR",
                        help="Use one ranged server JAR for every selected Ornithe game, loader and generation")
    suite = parser.add_mutually_exclusive_group()
    suite.add_argument("--defaults", action="store_true",
                       help="Check the stock config, shovel, claim sizes, subdivisions and kit cooldown after restart")
    suite.add_argument("--player-3d", action="store_true",
                       help="Create stacked player claims and verify ownership, protection and refunds across a restart")
    suite.add_argument("--quick", action="store_true",
                        help="Run only the two-player claim, chest, trust and restart checks on baseline servers")
    parser.add_argument("--quilt-beta-loader", choices=QUILT_LOADERS,
                        help="Quilt loader for the dedicated Ornithe Gen2 Beta profile only")
    parser.add_argument("--quilt-beta-overlay", action="store_true",
                        help="Retain Gen2 Beta Calamus on the classpath and supply server mappings via a JVM option")
    parser.add_argument("--delay-beta-handshake", action="store_true",
                        help="Wait 100 ms after connecting before the first packet on Ornithe Gen2 Beta")
    parser.add_argument("--delay-release-activation", action="store_true",
                        help="Hold each 1.7.x release channel open across a full network tick before activation")
    parser.add_argument("--quilt-copy-networking", action="store_true",
                        help="Use Quilt's local JAR copy for the Beta OSL 0.18.0 networking module")
    parser.add_argument("--eula", type=Path, help="Path to an existing accepted eula.txt for release servers")
    parser.add_argument("--mod", type=Path, action="append", default=[], help="Extra local mod JAR for a single target")
    parser.add_argument("--library", type=Path, action="append", default=[], help="Extra server classpath JAR for a single target")
    parser.add_argument("--profile", choices=("osl-0.18.0", "osl-0.18.0-legacy-api"),
                        help="Ornithe Gen2 with OSL. Release servers add Lifecycle Events 0.6.1 and optionally Legacy Fabric API")
    options = parser.parse_args()
    selected = targets(options)
    if (options.quick or options.defaults) and (options.profile or options.mod or options.library or options.delay_release_activation):
        parser.error("--quick and --defaults only support baseline servers")
    if options.player_3d and (options.profile not in (None, "osl-0.18.0-legacy-api")
                              or options.mod or options.library or options.delay_release_activation):
        parser.error("--player-3d supports baseline servers and the Legacy Fabric API profile")
    if not selected:
        parser.error("No matching server")
    gen2_beta = len(selected) == 1 and selected[0][1] == "Ornithe" and selected[0][2] in ORNITHE_BETA
    quilt_beta = gen2_beta and selected[0][0] == "quilt"
    if (options.quilt_beta_loader or options.quilt_beta_overlay) and not quilt_beta:
        parser.error("Select one Gen2 Quilt Beta target for the dedicated mappings")
    if options.delay_beta_handshake and not gen2_beta:
        parser.error("Select one Ornithe Gen2 Beta target for --delay-beta-handshake")
    if options.delay_release_activation and any(game.startswith("b") for _, _, game in selected):
        parser.error("Select only release targets for --delay-release-activation")
    if options.quilt_copy_networking and (not quilt_beta or options.profile != "osl-0.18.0"):
        parser.error("Use a Gen2 Quilt Beta target with --profile osl-0.18.0 for --quilt-copy-networking")
    if (options.mod or options.library) and len(selected) != 1:
        parser.error("Choose a single --target for optional mods")
    if any(not game.startswith("b") for _, _, game in selected):
        if not options.eula or not options.eula.is_file() or "eula=true" not in options.eula.read_text().splitlines():
            parser.error("Release servers require --eula /path/to/accepted/eula.txt")
    if options.profile:
        if len(selected) != 1 or selected[0][1] != "Ornithe":
            parser.error("Select a single Ornithe Gen2 server for an OSL profile")
        mods = {"osl018-mod"}
        libs = {"osl018-lib"}
        if gen2_beta:
            if options.profile != "osl-0.18.0":
                parser.error("Legacy Fabric API requires a release target")
            libs.add("osl018-beta-lib")
        else:
            mods.add("osl018-release-mod")
            if options.profile == "osl-0.18.0-legacy-api":
                mods.add("legacy117-mod")
        options.mod.extend(pinned(mods, options.offline))
        options.library.extend(pinned(libs, options.offline))
    for case in selected:
        check(options, *case)
