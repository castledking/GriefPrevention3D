"""Bedrock clients exercise both ends of a hopper link across subdivision boundaries."""
import contextlib
import socket
import sys
import time

from smoke import Process, check_block, chest, log


def wide_boundary(server, owner, staff):
    # 48 full-height perimeter columns used to exceed the scan budget. The
    # hopper is high above the local terrain and the dispenser faces empty air.
    server.send('op TestStaff', 'Opped: TestStaff')
    staff.send('/acb TestOwner 1000', 'Adjusted TestOwner')
    server.send('deop TestStaff', 'De-opped: TestStaff')
    server.send('setblock 6 243 0 barrel', 'Block placed')
    server.send('setblock 7 243 0 hopper ["facing_direction"=4]', 'Block placed')
    owner.send('/claim 6', 'This boundary splits a hopper or dropper connection')
    server.send('setblock 7 243 0 hopper ["facing_direction"=5]', 'Block placed')
    server.send('setblock -7 275 0 dispenser ["facing_direction"=5]', 'Block placed')
    owner.send('/claim 6', 'A dispenser points across this boundary')
    server.send('setblock -7 275 0 dispenser ["facing_direction"=4]', 'Block placed')
    owner.send('/claim 6', 'Claim created')
    owner.send('/abandonclaim', 'Claim abandoned')
    server.send('fill 6 243 0 7 243 0 air', 'blocks filled')
    server.send('setblock -7 275 0 air', 'Block placed')
    log('PASS 13x13 full-height plot checked high hopper and outside dispenser, reversed outputs allowed')


def cart_intake(server, owner, guest):
    # The rail is inside the proposed room. Only the chest is above its ceiling.
    server.send('fill -2 200 1 2 200 1 stone', 'blocks filled')
    for x in (-2, 2):
        server.send(f'setblock {x} 201 1 stone', 'Block placed')
    server.send('fill -1 201 1 1 201 1 golden_rail ["rail_direction"=1]', 'blocks filled')
    server.send('setblock 1 201 1 rail ["rail_direction"=1]', 'Block placed')
    server.send('setblock 1 202 1 chest', 'Block placed')
    server.send('replaceitem block 1 202 1 slot.container 0 diamond 3', 'Replaced')
    denial = 'This boundary separates a rail from a connected inventory'
    owner.send('/claim sub 1 2', denial)
    server.send('setblock 1 201 1 air', 'Block placed')
    owner.send('/claim sub 1 2', 'Subdivision created')
    owner.send('/trust TestGuest', 'Granted TestGuest')
    server.send('give TestGuest rail 2')
    guest.wait(r'SLOT \d+ 2')
    guest.send('click 1 200 1', 'ACT click')
    check_block(server, '1 201 1', 'air')
    server.send('clear TestGuest rail 0 0', 'TestGuest has 2 items')
    log('PASS proposed ceiling and guest rail placement both protected the chest above the room')

    owner.send('/claim resize 1 3', 'Claim resized')
    guest.send('click 1 200 1', 'ACT click')
    guest.wait(r'SLOT \d+ 1')
    check_block(server, '1 201 1', 'rail')
    owner.send('/claim resize 1 2', denial)
    server.send('summon hopper_minecart -0.5 201 1.5', 'successfully summoned')
    cart = guest.wait('CART minecraft:hopper_minecart').split()[2]
    server.send('setblock -1 200 1 redstone_block', 'Block placed')
    time.sleep(1.6)
    guest.send('interact ' + cart, r'OPEN \d+ 8 \[1 201 1\]')
    guest.wait('CHEST 3 0')
    guest.send('take 0', 'RESULT 0 ')
    guest.send('close', 'CLOSE')
    server.send('clear TestGuest diamond', 'Cleared the inventory of TestGuest, removing 3 items')
    server.send('clear TestGuest rail', 'Cleared')
    log('PASS same-room rail placement and moving hopper cart delivered three diamonds, shrink denied')
    server.send('kill @e[type=hopper_minecart]')
    time.sleep(.3)
    server.send('kill @e[type=item]')
    server.send('fill -2 200 1 2 202 1 air', 'blocks filled')
    owner.send('/abandonclaim', 'abandoned')


def existing_links(server, owner, guest):
    # Both inventories are in the parent before the room is drawn.
    denied = 'This boundary splits a hopper or dropper connection'
    # A full-height subdivision must also inspect the wall far below the player.
    server.send('setblock 1 14 0 barrel', 'Block placed')
    server.send('setblock 2 14 0 hopper ["facing_direction"=4]', 'Block placed')
    owner.send('/claim sub 1', denied)
    server.send('setblock 2 14 0 hopper ["facing_direction"=5]', 'Block placed')
    owner.send('/claim sub 1', 'Subdivision created')
    owner.send('/abandonclaim', 'abandoned')
    server.send('fill 1 14 0 2 14 0 air', 'blocks filled')
    log('PASS full-height subdivision detected the buried hopper output and allowed it reversed')
    server.send('setblock 0 202 1 hopper', 'Block placed')
    server.send('setblock 0 203 1 chest', 'Block placed')
    guest.wait(r'BLOCK \[0 203 1\]')
    owner.send('/claim sub 1 3', denied)
    server.send('setblock 1 201 -1 barrel', 'Block placed')
    server.send('setblock 2 201 -1 dropper ["facing_direction"=4]', 'Block placed')
    owner.send('/claim sub 1 4', denied)
    server.send('setblock 2 201 -1 dropper ["facing_direction"=5]', 'Block placed')
    owner.send('/claim sub 1 4', 'Subdivision created')
    log('PASS existing inward dropper blocked a new wall, reversed outlet allowed it')
    server.send('fill 1 201 -1 2 201 -1 air', 'blocks filled')
    owner.send('/trust TestGuest', 'Granted TestGuest')
    owner.send('/claim resize 1 3', denied)
    chest(guest, True, '0 0 0', '0 203 1')
    guest.send('close', 'CLOSE')
    log('PASS existing vertical link blocked a new ceiling and a resize, taller room allowed')
    server.send('replaceitem block 0 203 1 slot.container 0 diamond 3')
    time.sleep(1.6)
    guest.send('click 0 202 1', 'ACT click')
    guest.wait(r'OPEN \d+ 8 \[0 202 1\]')
    guest.wait('CHEST 3 0 0')
    guest.send('take 0', 'RESULT 0 ')
    guest.send('close', 'CLOSE')
    server.send('clear TestGuest diamond', 'Cleared the inventory of TestGuest, removing 3 items')
    server.send('setblock 0 202 1 air', 'Block placed')
    owner.send('/claim resize 1 3', 'Claim resized')
    chest(guest, False, pos='0 203 1')
    server.send('setblock 0 203 1 air', 'Block placed')
    log('PASS existing same-room link transferred three diamonds, disconnect allowed resize')


def intakes(server, owner, guest):
    # Only the lower three layers of the room belong to the guest's build grant.
    server.send('setblock 0 201 1 stone', 'Block placed')
    server.send('setblock 0 203 1 chest', 'Block placed')
    server.send('replaceitem block 0 203 1 slot.container 0 diamond 3')
    guest.wait(r'BLOCK \[0 203 1\]')
    chest(guest, False, pos='0 203 1')
    server.send('give TestGuest hopper 3')
    guest.wait(r'SLOT \d+ 3')
    guest.send('click 0 201 1', 'ACT click')
    check_block(server, '0 202 1', 'air')
    server.send('clear TestGuest hopper 0 0', 'TestGuest has 3 items')
    chest(owner, True, '3 0 0', '0 203 1')
    owner.send('close', 'CLOSE')
    log('PASS guest denied parent chest and hopper under it, owner retained three diamonds')

    # Same setup one block lower. A real transfer must reach the guest's inventory.
    server.send('setblock -1 200 -1 dirt', 'Block placed')
    server.send('setblock -1 202 -1 chest', 'Block placed')
    server.send('replaceitem block -1 202 -1 slot.container 0 diamond 3')
    guest.wait(r'BLOCK \[-1 202 -1\]')
    guest.send('click -1 200 -1', 'ACT click')
    check_block(server, '-1 201 -1', 'hopper')
    server.send('clear TestGuest hopper 0 0', 'TestGuest has 2 items')
    time.sleep(1.6)
    guest.send('click -1 201 -1', 'ACT click')
    guest.wait(r'OPEN \d+ 8 \[-1 201 -1\]')
    guest.wait('CHEST 3 0 0')
    guest.send('take 0', 'RESULT 0 ')
    server.send('clear TestGuest diamond 0 0', 'TestGuest has 3 items')
    guest.send('close', 'CLOSE')
    log('PASS same-room hopper transferred three diamonds to guest')


def outputs(server, owner, kind):
    # The player places the storage block last, next to an existing outlet in the room.
    if kind == 'dropper':
        server.send('clear TestOwner', 'Cleared')
    floor = 'dirt' if kind == 'hopper' else 'stone'
    server.send('give TestOwner chest 3')
    owner.wait(r'SLOT \d+ 3')
    for z, facing, expected in ((1, 5, 'air'), (-1, 4, 'chest')):
        server.send(f'setblock 1 200 {z} {kind} ["facing_direction"={facing}]', 'Block placed')
        server.send(f'setblock 2 199 {z} {floor}', 'Block placed')
        owner.wait(r'BLOCK \[2 199 ' + str(z) + r'\]')
        owner.send(f'click 2 199 {z}', 'ACT click')
        check_block(server, f'2 200 {z}', expected)
    server.send('clear TestOwner chest 0 0', 'TestOwner has 2 items')
    log(f'PASS new chest denied beside inward {kind} output, allowed beside outward output')


def pistons(server, owner):
    # Both pistons and both movement paths are within the same subdivision. Only one
    # intake connects to a chest above the ceiling after the move.
    for z, top in ((1, 203), (-1, 202)):
        y = top - 1
        server.send(f'setblock 1 {top} {z} chest', 'Block placed')
        server.send(f'replaceitem block 1 {top} {z} slot.container 0 diamond 3')
        server.send(f'setblock 0 {y} {z} hopper', 'Block placed')
        server.send(f'setblock -1 {y} {z} piston ["facing_direction"=4]', 'Block placed')
        server.send(f'setblock -2 {y} {z} redstone_block', 'Block placed')
    time.sleep(2)
    check_block(server, '0 202 1', 'hopper')
    check_block(server, '1 202 1', 'air')
    check_block(server, '1 201 -1', 'hopper')
    for pos, contents in (('1 203 1', '3 0 0'), ('1 202 -1', '0 0 0')):
        chest(owner, True, contents, pos)
        owner.send('close', 'CLOSE')
    log('PASS piston could drain only the chest inside its own room')


def pulls(server, owner):
    # The actuator at X 7 and its head are outside. Only the wool at X 5 is claimed.
    for x in (7, 17):
        server.send(f'setblock {x - 2} 200 4 red_wool', 'Block placed')
        server.send(f'setblock {x} 200 4 sticky_piston ["facing_direction"=5]', 'Block placed')
        server.send(f'setblock {x + 1} 200 4 redstone_block', 'Block placed')
    time.sleep(.8)
    for x in (7, 17):
        server.send(f'setblock {x + 1} 200 4 air', 'Block placed')
    time.sleep(.8)
    check_block(server, '5 200 4', 'red_wool')
    check_block(server, '15 200 4', 'air')
    check_block(server, '16 200 4', 'red_wool')
    log('PASS sticky piston left the claim edge intact and pulled wilderness wool')

    # The entire piston and hopper path lies inside the room in both runs.
    for z, top in ((1, 203), (-1, 202)):
        y = top - 1
        server.send(f'setblock 0 {top} {z} chest', 'Block placed')
        server.send(f'replaceitem block 0 {top} {z} slot.container 0 diamond 3')
        server.send(f'setblock -1 {y} {z} sticky_piston ["facing_direction"=4]', 'Block placed')
        server.send(f'setblock -2 {y} {z} redstone_block', 'Block placed')
    time.sleep(.8)
    for z, y in ((1, 202), (-1, 201)):
        server.send(f'setblock 1 {y} {z} hopper', 'Block placed')
        server.send(f'setblock -2 {y} {z} air', 'Block placed')
    time.sleep(2)
    check_block(server, '1 202 1', 'hopper')
    check_block(server, '0 201 -1', 'hopper')
    for pos, contents in (('0 203 1', '3 0 0'), ('0 202 -1', '0 0 0')):
        chest(owner, True, contents, pos)
        owner.send('close', 'CLOSE')
    log('PASS sticky piston could pull a hopper only under a same-room chest')


def exercise(folder, restart):
    with contextlib.ExitStack() as cleanup:
        server = Process('Server', sys.executable, '-m', 'endstone', '--no-interactive', '-s', folder)
        cleanup.callback(server.stop, 'stop')
        server.wait('Experimental Bedrock protection enabled', 40)

        def join(name):
            player = Process(name, './probe', name)
            cleanup.callback(player.stop, 'quit')
            player.wait('SPAWN ' + name, 45)
            server.wait(name + ' joined the game')
            return player

        def move(player, x, z):
            server.send(f'tp {player.name} {x} 200 {z}', 'Teleported ' + player.name)
            player.wait(r'MOVE \[' + str(x))
            time.sleep(.2)

        owner, guest = join('TestOwner'), join('TestGuest')
        if not restart:
            server.send('fill -8 198 -6 20 199 7 stone', 'blocks filled')
        move(owner, .5, .5)
        move(guest, 1.5, .5)
        if restart:
            owner.send('/claim show', 'claimed by TestOwner')
            check_block(server, '5 200 4', 'red_wool')
            check_block(server, '1 202 1', 'hopper')
            check_block(server, '0 201 -1', 'hopper')
            chest(guest, False, pos='0 203 1', feedback=True)
            # The packet client learns runtime IDs from individual block updates, not
            # chunks. Get the server's correction for each saved chest before use.
            for viewer, pos in ((owner, '0 203 1'), (guest, '0 202 -1')):
                viewer.send('click ' + pos, 'ACT click')
                viewer.wait(r'BLOCK \[' + pos + r'\] [1-9]', forbidden='OPEN')
            chest(owner, True, '3 0 0', '0 203 1')
            owner.send('close', 'CLOSE')
            chest(guest, True, '0 0 0', '0 202 -1')
            guest.send('close', 'CLOSE')
            log('PASS restart kept the three protected diamonds and the room permissions')
            return
        wide_boundary(server, owner, join('TestStaff'))
        owner.send('/claim', 'Claim created')
        cart_intake(server, owner, guest)
        existing_links(server, owner, guest)
        intakes(server, owner, guest)
        server.send('fill -3 200 -2 3 203 3 air', 'blocks filled')
        move(guest, -1.5, -2.5)
        for kind in ('hopper', 'dropper'):
            outputs(server, owner, kind)
            server.send('fill -3 200 -2 3 203 3 air', 'blocks filled')
        move(owner, .5, -.5)
        pistons(server, owner)
        server.send('fill -3 200 -2 3 203 3 air', 'blocks filled')
        pulls(server, owner)


if __name__ == '__main__':
    if {i for _, i in socket.if_nameindex()} != {'lo', 'local0'}:
        sys.exit('Expected the isolated network namespace')
    exercise(sys.argv[1], False)
    exercise(sys.argv[1], True)
