"""Bedrock igniters, liquid contact and whole-level fire tick controls on a disposable world."""
import contextlib
from pathlib import Path
import re
import socket
import sys
import time

from smoke import Process, check_block, log


def dispensers(server, owner, guest):
    # The north face of Z 6 points into the proposed plot. The target is air.
    server.send('setblock 0 200 6 dispenser ["facing_direction"=2]', 'Block placed')
    owner.send('/claim', 'A dispenser points across this boundary')
    server.send('setblock 0 200 6 dispenser ["facing_direction"=3]', 'Block placed')
    owner.send('/claim', 'Claim created')
    server.send('setblock 0 200 6 air', 'Block placed')
    log('PASS existing dispenser blocked the edit until turned away')

    # The guest places the same north-facing device at the wall and in wilderness.
    server.send('give TestGuest dispenser 3')
    guest.wait(r'SLOT \d+ 3')
    for z, expected in ((6, 'air'), (9, 'dispenser')):
        server.send(f'tp TestGuest 1.5 200 {z-2}.5', 'Teleported TestGuest')
        guest.wait(r'MOVE \[1.5 ')
        time.sleep(.2)
        server.send(f'setblock 1 199 {z} netherrack', 'Block placed')
        server.send(f'setblock 1 199 {z-1} netherrack', 'Block placed')
        guest.wait(r'BLOCK \[1 199 ' + str(z) + r'\]')
        guest.send(f'click 1 199 {z}', 'ACT click')
        check_block(server, f'1 200 {z}', expected)
    server.send('clear TestGuest dispenser 0 0', 'TestGuest has 2 items')
    check_block(server, '1 200 9', 'dispenser ["facing_direction"=2]')
    server.send('replaceitem block 1 200 9 slot.container 0 flint_and_steel 1')
    server.send('setblock 2 200 9 redstone_block', 'Block placed')
    check_block(server, '1 200 8', 'fire')
    check_block(server, '1 200 5', 'air')
    server.send('clear TestGuest', 'Cleared')
    server.send('fill 1 200 8 2 200 9 air', 'blocks filled')
    log('PASS guest retained denied dispenser, second device ignited wilderness')

    # Both actuators and their movement paths are entirely in wilderness.
    for x in (7, 12):
        server.send(f'setblock {x} 200 4 dispenser ["facing_direction"=4]', 'Block placed')
        server.send(f'setblock {x+1} 200 4 piston ["facing_direction"=5]', 'Block placed')
        server.send(f'setblock {x+2} 200 4 redstone_block', 'Block placed')
    check_block(server, '6 200 4', 'air')
    check_block(server, '7 200 4', 'dispenser')
    check_block(server, '11 200 4', 'dispenser')
    server.send('fill 6 200 4 14 200 4 air', 'blocks filled')
    log('PASS piston moved only the dispenser whose outlet stayed in wilderness')


def igniters(server, owner, guest):
    def click(x, z, expected):
        pos = f'{x} 199 {z}'
        server.send(f'setblock {pos} netherrack', 'Block placed')
        guest.wait(r'BLOCK \[' + pos + r'\]')
        guest.send('click ' + pos, 'ACT click')
        check_block(server, f'{x} 200 {z}', expected)

    server.send('give TestGuest flint_and_steel 1')
    guest.wait(r'SLOT \d+ 1')
    click(5, 2, 'air')
    click(6, 2, 'air')
    click(7, 2, 'air')
    click(8, 2, 'fire')
    owner.send('/trust TestGuest', 'Granted TestGuest')
    guest.send('click 6 199 2', 'ACT click')
    check_block(server, '6 200 2', 'fire')
    owner.send('/untrust TestGuest', 'Revoked TestGuest')
    log('PASS flint denied inside and up to two blocks out, wilderness and trusted ignition allowed')

    server.send('clear TestGuest', 'Cleared the inventory of TestGuest')
    server.send('give TestGuest fire_charge 2')
    guest.wait(r'SLOT \d+ 2')
    click(6, -2, 'air')
    click(7, -2, 'air')
    click(8, -2, 'fire')
    log('PASS fire charge denied next to claim, wilderness allowed')

    server.send('clear TestGuest', 'Cleared the inventory of TestGuest')
    server.send('give TestGuest lava_bucket 1')
    guest.wait(r'SLOT \d+ 1')
    click(7, 0, 'air')
    for x, z in ((7, 0), (9, 0), (8, -1), (8, 1)):
        server.send(f'setblock {x} 200 {z} stone', 'Block placed')
    click(6, 0, 'air')
    click(8, 0, 'lava')
    server.send('setblock 8 200 0 air', 'Block placed')
    log('PASS lava bucket denied next to claim, wilderness allowed')


def fire_tick(server, disabled):
    # Each ten-block wool row has a separate fireproof gap before one counting control at z=-8.
    # The control ensures /fill replace can count survivors even if the entire test row burnt.
    for x in (5, 15):
        server.send(f'fill {x} 200 -4 {x} 200 5 red_wool', '10 blocks filled')
        server.send(f'setblock {x} 200 -8 red_wool', 'Block placed')
        if not disabled:
            server.send(f'fill {x+1} 199 -4 {x+1} 199 5 netherrack', 'blocks filled')
        server.send(f'fill {x+1} 200 -4 {x+1} 200 5 fire', 'blocks filled')
        check_block(server, f'{x+1} 200 0', 'fire')
    time.sleep(7)
    for x in (5, 15):
        line = server.send(f'fill {x} 200 -8 {x} 200 5 blue_wool replace red_wool', 'blocks filled')
        remaining = int(re.search(r'(\d+) blocks filled', line)[1]) - 1
        if (remaining == 10) != disabled:
            raise AssertionError((x, disabled, remaining))
        log('PASS', 'claim boundary' if x == 5 else 'wilderness', 'doFireTick', not disabled,
            'wool remaining', remaining, 'of 10')
        server.send(f'fill {x} 200 -4 {x+1} 201 5 air', 'blocks filled')


def solidify(server):
    for z, source, result in ((-3, 'water', 'obsidian'), (3, 'blue_ice', 'basalt')):
        for x in (5, 15, -2):
            server.send(f'fill {x-1} 205 {z-1} {x+2} 206 {z+1} stone', 'blocks filled')
            if result == 'basalt':
                server.send(f'setblock {x} 205 {z} soul_soil', 'Block placed')
            server.send(f'setblock {x} 206 {z} lava', 'Block placed')
            server.send(f'setblock {x+1} 206 {z} {source}', 'Block placed')
        check_block(server, f'5 206 {z}', 'lava')
        check_block(server, f'15 206 {z}', result)
        check_block(server, f'-2 206 {z}', result)
        log('PASS exterior', source, 'preserved claimed lava, same-claim and wilderness made', result)


def exercise(folder, disabled):
    with contextlib.ExitStack() as cleanup:
        server = Process('Server', sys.executable, '-m', 'endstone', '--no-interactive', '-s', folder)
        cleanup.callback(server.stop, 'stop')
        server.wait('Experimental Bedrock protection enabled', 40)
        server.send('gamerule dofiretick', 'dofiretick = ' + ('false' if disabled else 'true'))

        def join(name):
            player = Process(name, './probe', name)
            cleanup.callback(player.stop, 'quit')
            player.wait('SPAWN ' + name, 45)
            server.wait(name + ' joined the game')
            return player

        def move(player, x):
            server.send(f'tp {player.name} {x} 200 0.5', 'Teleported ' + player.name)
            player.wait(r'MOVE \[' + str(x))
            time.sleep(.2)

        owner, guest = join('TestOwner'), join('TestGuest')
        if not disabled:
            server.send('fill -6 198 -9 20 199 8 stone', 'blocks filled')
        move(owner, .5)
        if not disabled:
            dispensers(server, owner, guest)
            move(guest, 5.5)
            igniters(server, owner, guest)
        else:
            owner.send('/claim show', 'claimed by TestOwner')
            server.send('give TestOwner flint_and_steel 1')
            owner.wait(r'SLOT \d+ 1')
            server.send('setblock 0 199 -2 netherrack', 'Block placed')
            owner.wait(r'BLOCK \[0 199 -2\]')
            owner.send('click 0 199 -2', 'ACT click')
            check_block(server, '0 200 -2', 'fire')
            log('PASS owner ignition permitted inside the saved claim with fire ticks off')
        move(guest, 1.5)
        fire_tick(server, disabled)
        if not disabled:
            solidify(server)


if __name__ == '__main__':
    if {i for _, i in socket.if_nameindex()} != {'lo', 'local0'}:
        sys.exit('Expected the isolated network namespace')
    folder = Path(sys.argv[1])
    exercise(folder, False)
    config = folder / 'plugins/GriefPreventionData/config.yml'
    config.write_text(config.read_text().replace('GriefPrevention:\n',
                      'GriefPrevention:\n  Endstone:\n    DisableFireTick: true\n', 1))
    exercise(folder, True)
