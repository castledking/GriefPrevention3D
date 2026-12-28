"""Two-player shaped subdivision regression for the modern smoke runner."""
import re
import struct
import time

from client26 import Markers, block_position, connect, varint


OUTLINE = [(98, 98), (102, 98), (102, 100), (100, 100), (100, 102), (98, 102)]


def click(player, x, y, z, expected=None):
    player.sequence += 1
    hit = block_position(x, y, z) + struct.pack(">Bfff??", 1, .5, 1, .5, False, False)
    player.send(66, varint(0) + hit + varint(player.sequence))
    if expected:
        player.wait("chat", expected)


def raise_ceiling(owner, console):
    console("tp LegacyQA 99.5 -60 100.5 0 -90")
    owner.wait("position", (99.5, -60, 100.5))
    owner.command("sr", b"scroll resize")
    owner.send(54, struct.pack(">h", 8))  # One wheel step up from slot zero.
    time.sleep(.4)
    click(owner, 99, -61, 100, b"claim resized")


def double_chest_hopper(console, source, below_x, allowed):
    hopper = f"{below_x} -59 101"
    console(f"item replace block {source} container.0 with emerald")
    console(f"execute if items block {source} container.0 emerald", "Test passed")
    console(f"setblock {hopper} hopper", "Changed the block")
    console("tick sprint 20", "Sprint completed")
    for pos, occupied in ((hopper, allowed), (source, not allowed)):
        console(f"execute {'if' if occupied else 'unless'} items block {pos} container.0 emerald", "Test passed")
    console(f"item replace block {hopper if allowed else source} container.0 with air")
    console(f"setblock {hopper} air", "Changed the block")
    print(f"Verified hopper X {below_x} opposite half transfer={allowed}", flush=True)


def split_chest(owner, guest, console):
    # At Z 101 the L ends at X 100. The guest can use X 100 but not the notch at X 101.
    for x in (100, 101):
        console(f"setblock {x} -58 101 chest[type=single]", "Changed the block")
    click(guest, 100, -58, 101)
    guest.wait("chest")
    click(guest, 101, -58, 101)
    guest.wait("ack", guest.sequence)
    guest.command("claimslist", b"1000 total")
    for x in (100, 101):
        console(f"setblock {x} -58 101 air", "Changed the block")
    print("Verified separate trust on touching single chests", flush=True)

    # Give build trust in just the L so the ordinary placement check passes.
    owner.command("trust LegacyGuest", b"permission to build in this claim")
    for left, allowed in ((99, True), (100, False)):
        first, second = f"{left} -58 101", f"{left + 1} -58 101"
        for pos, side in ((first, "left"), (second, "right")):
            console(f"setblock {pos} chest[facing=north,type={side}]", "Changed the block")
        for pos, side in ((first, "left"), (second, "right")):
            console(f"execute if block {pos} chest[type={side}]", "Test passed")
        double_chest_hopper(console, second, left, allowed)
        double_chest_hopper(console, first, left + 1, allowed)
        for slot, count in enumerate((3, 5)):
            console(f"item replace block {second} container.{slot} with diamond {count}")
        console(f"execute if items block {second} container.1 diamond", "Test passed")
        for holding in (False, True):
            if holding:
                console("give LegacyGuest stone", "Gave ")
                console("execute if items entity LegacyGuest weapon.mainhand minecraft:stone", "Test passed")
            click(guest, 100, -58, 101)
            if allowed:
                guest.wait("chest")
            else:
                guest.wait("ack", guest.sequence)
                guest.command("claimslist", b"1000 total")
            if holding:
                console("clear LegacyGuest stone", "Removed 1")
        if not allowed:
            # Grant the parent too, then revoke it mid-window.
            console("tp LegacyQA 102.5 -60 102.5")
            owner.wait("position", (102.5, -60, 102.5))
            owner.command("containertrust LegacyGuest", b"permission to access containers")
        click(guest, 100, -58, 101)
        window = guest.wait("hold chest")
        guest.shift_click(window, 0)
        console(f"execute unless items block {second} container.0 *", "Test passed")
        owner.command("untrust LegacyGuest", b"revoked")
        guest.shift_click(window, 1)
        guest.send(19, varint(window))
        console("clear LegacyGuest diamond", "Removed 3 item")
        if allowed:
            owner.command("trust LegacyGuest", b"permission to build in this claim")
        else:
            console("tp LegacyQA 99.5 -60 100.5")
            owner.wait("position", (99.5, -60, 100.5))
        console(f'execute if data block {second} Items[{{Slot:1b,id:"minecraft:diamond",count:5}}]', "Test passed")
        console(f"item replace block {second} container.1 with air")
        for pos in (first, second):
            console(f"setblock {pos} air", "Changed the block")
        print(f"Verified double chest X {left}/{left + 1} open={allowed} and stack counts", flush=True)
    owner.command("untrust LegacyGuest", b"revoked")
    owner.command("containertrust LegacyGuest", b"permission to access containers")


def shaped_subdivisions(wire, port, phase, console, nested_directory=None):
    console("tick sprint 30", "Sprint completed")
    with connect(wire, port) as owner, connect(wire, port, "LegacyGuest") as guest:
        owner.enter_test_area(console, 100.5)
        guest.enter_test_area(console, 101.5)

        def chest(x, y, z, allowed):
            pos = f"{x} {y} {z}"
            console(f"setblock {pos} chest", "Changed the block")
            click(guest, x, y, z)
            if allowed:
                guest.wait("chest")
            else:
                # A window before or after the ack fails this round trip.
                guest.wait("ack", guest.sequence)
                guest.command("claimslist", b"1000 total")
            console(f"setblock {pos} air", "Changed the block")
            print(f"Verified chest {pos} {'open' if allowed else 'denied'}", flush=True)

        if nested_directory is not None:
            nested_subdivisions(owner, chest, phase, console, nested_directory)
            return

        if phase == "create":
            console("give LegacyQA golden_shovel", "Gave ")
            console("execute if items entity LegacyQA weapon.mainhand minecraft:golden_shovel", "Test passed")
            owner.command("3dssc", b"3d shaped subdivision mode")
            click(owner, 98, -61, 98, b"right-click inside a claim")
            owner.command("claim create 5", b"claim created!")
            console("give LegacyGuest golden_shovel", "Gave ")
            guest.command("3dshapedsubdivideclaims", b"3d shaped subdivision mode")
            click(guest, 98, -61, 98, b"isn't your claim")
            console("clear LegacyGuest", "Removed 1")

            owner.command("3dssc", b"3d shaped subdivision mode")
            click(owner, 98, -61, 98, b"first shaped corner set")
            console("clear LegacyQA golden_shovel", "Removed 1")
            console("tick sprint 5", "Sprint completed")
            console("give LegacyQA golden_shovel", "Gave ")
            click(owner, 98, -61, 98, b"first shaped corner set")
            owner.command("basicclaims", b"basic claim")
            owner.command("claim mode 3dshaped", b"3d shaped subdivision mode")
            click(owner, 98, -61, 98, b"first shaped corner set")
            print("Verified tool put-away and mode cancellation", flush=True)

            for x, z in OUTLINE[1:]:
                click(owner, x, -61, z, b"corner added")
            click(owner, 98, -61, 98, b"outline closed at y=-61")
            console("setblock 102 -58 102 stone", "Changed the block")
            owner.markers = Markers()
            click(owner, 102, -58, 102, b"shaped subdivision created")  # outside the polygon, only Y counts
            owner.command("claimslist", b"879 blocks")
            states = {owner.markers.blocks.get(block_position(x, -58, z)) for x, z in OUTLINE}
            if None in states or len(states) != 1 or owner.markers.blocks.get(block_position(102, -58, 102)) in states:
                raise AssertionError("Expected the six ceiling corners, excluding the notch")
            print("Verified top-face inner marker and missing bounding corner", flush=True)
            chest(99, -60, 99, False)
            owner.command("containertrust LegacyGuest", b"permission to access containers")
            chest(99, -58, 99, True)
            chest(99, -57, 99, False)

            raise_ceiling(owner, console)
            print("Verified upward scroll without flattening", flush=True)

        chest(99, -60, 99, True)
        chest(102, -60, 101, False)  # Inside the bounding box but in the missing part of the L.
        chest(99, -57, 99, True)
        chest(99, -56, 99, False)
        chest(99, -61, 99, True)
        chest(99, -62, 99, False)
        split_chest(owner, guest, console)
        if phase == "restart":
            owner.command("untrust LegacyGuest", b"revoked")
            chest(99, -60, 99, False)
            owner.command("ssc", b"shaped subdivision mode")
            owner.command("claim mode shapedsubdivide", b"shaped subdivision mode")
            click(owner, 101, -61, 101, b"first shaped corner set")
            for x, z in [(102, 101), (102, 102), (101, 102)]:
                click(owner, x, -61, z, b"corner added")
            click(owner, 101, -61, 101, b"shaped subdivision created")
            print("Verified /ssc mode and flat outline inside the missing corner", flush=True)


def verify_saved_shape(directory, phase):
    claim_file, = (directory / "plugins/GriefPreventionData/ClaimData").glob("*.yml")
    text = claim_file.read_text()
    corners = [(int(x), int(z)) for x, z in re.findall(r"(?m)^ +- (\d+),(\d+)$", text)]
    if (corners[:6] != OUTLINE or text.count("Is3D: true") != 1
            or text.count("Shape Corners:") != (1 if phase == "create" else 2)
            or ";98;-61;98" not in text or ";102;-57;102" not in text):
        raise AssertionError(f"Unexpected saved subdivision after {phase}: {text}")
    print(f"Verified saved polygon and both heights after {phase}", flush=True)


def nested_subdivisions(owner, chest, phase, console, directory):
    def set_nesting(enabled):
        config = directory / "plugins/GriefPreventionData/config.yml"
        value = str(enabled).lower()
        config.write_text(re.sub(r"AllowNestedSubClaims: (true|false)", f"AllowNestedSubClaims: {value}",
                                 config.read_text()))
        console("gpreload", "messages, settings and command aliases reloaded")

    if phase == "create":
        console("give LegacyQA golden_shovel", "Gave ")
        owner.command("claim create 5", b"claim created!")
        owner.command("3dsc", b"3d subdivision mode")
        click(owner, 98, -61, 98, b"subdivision corner set")
        console("setblock 102 -57 102 stone", "Changed the block")
        click(owner, 102, -57, 102, b"subdivision created")
        owner.command("containertrust LegacyGuest", b"permission to access containers")
        chest(99, -60, 99, True)
        owner.command("3dssc", b"3d shaped subdivision mode")
        click(owner, 98, -61, 98, b"nested subdivisions are disabled")
        set_nesting(True)
        owner.command("3dssc", b"3d shaped subdivision mode")
        click(owner, 98, -61, 98, b"first shaped corner set")
        for x, z in OUTLINE[1:]:
            click(owner, x, -61, z, b"corner added")
        click(owner, 98, -61, 98, b"outline closed at y=-61")
        console("setblock 102 -59 102 stone", "Changed the block")
        click(owner, 102, -59, 102, b"shaped subdivision created")
        # Start a sibling in the notch, then try to cross the nested outline.
        owner.command("3dsc", b"3d subdivision mode")
        console("setblock 102 -58 101 stone", "Changed the block")
        console("setblock 99 -60 99 stone", "Changed the block")
        click(owner, 102, -58, 101, b"subdivision corner set")
        click(owner, 99, -60, 99, b"overlaps another subdivision")
        owner.command("basicclaims", b"basic claim")
        chest(99, -58, 99, True)
        raise_ceiling(owner, console)
        chest(99, -58, 99, False)
        print("Verified sibling conflict and nested ceiling resize", flush=True)
        owner.command("claimslist", b"879 blocks")
        owner.command("restrictsubclaim", b"does not inherit")
        chest(99, -60, 99, False)
        owner.command("containertrust LegacyGuest", b"permission to access containers")
        chest(99, -60, 99, True)
        owner.command("untrust LegacyGuest", b"revoked")
        set_nesting(False)
        print("Verified config reload, restricted trust and independent grants", flush=True)

    chest(99, -60, 99, False)
    chest(99, -61, 99, False)  # Shared floor belongs to the deepest claim.
    chest(99, -58, 99, False)
    chest(99, -57, 99, True)   # Parent ceiling.
    chest(102, -60, 101, True)  # Parent notch.
    chest(99, -56, 99, False)  # Root.
    chest(99, -62, 99, False)
    if phase == "restart":
        console("tp LegacyQA 101.5 -60 101.5")
        owner.wait("position", (101.5, -60, 101.5))
        owner.command("abandonclaim", b"to delete a subdivision")
        console("tp LegacyQA 99.5 -60 100.5")
        owner.wait("position", (99.5, -60, 100.5))
        owner.command("abandonclaim", b"claim abandoned")
        chest(99, -60, 99, True)
        owner.command("abandonclaim", b"claim abandoned")
        chest(99, -60, 99, False)
        owner.command("claimslist", b"879 blocks")
        print("Verified immediate parent protection after each deletion", flush=True)


def verify_saved_nested(directory, phase):
    claim_file, = (directory / "plugins/GriefPreventionData/ClaimData").glob("*.yml")
    text = claim_file.read_text()
    if phase == "create":
        corners = [(int(x), int(z)) for x, z in re.findall(r"(?m)^ +- (\d+),(\d+)$", text)]
        if (corners != OUTLINE or text.count("Is3D: true") != 2 or text.count("Children:") < 2
                or "inheritNothing: true" not in text or ";102;-58;102" not in text or ";102;-57;102" not in text):
            raise AssertionError(f"Unexpected nested claim: {text}")
    elif "Shape Corners:" in text or "Is3D: true" in text or text.count("Parent Claim ID:") != 1:
        raise AssertionError(f"Unexpected claim after nested deletion: {text}")
    print(f"Verified persisted claim tree after {phase}", flush=True)
