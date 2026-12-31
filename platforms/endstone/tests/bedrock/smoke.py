"""Real Bedrock protocol connections against a disposable Endstone world."""
import contextlib
import queue
import re
import socket
import subprocess
import sys
import threading
import time
from pathlib import Path

output_lock = threading.Lock()


def log(*parts):
    with output_lock:
        print(*parts, flush=True)


class Process:
    def __init__(self, name, *args):
        self.name = name
        self.lines = queue.Queue()
        self.proc = subprocess.Popen(args, stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                                     stderr=subprocess.STDOUT, encoding='utf8', errors='replace', bufsize=1)
        threading.Thread(target=self.read, daemon=True).start()

    def read(self):
        for line in self.proc.stdout:
            line = line.strip()
            log(self.name, line)
            self.lines.put(line)
        self.lines.put(None)

    def wait(self, pattern, timeout=6, forbidden=None):
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            try:
                line = self.lines.get(timeout=.25)
            except queue.Empty:
                continue
            if line is None or (forbidden and re.search(forbidden, line)):
                raise AssertionError((self.name, pattern, line))
            if re.search(pattern, line):
                return line
        raise TimeoutError((self.name, pattern))

    def send(self, line, expected=None):
        log(self.name, '>', line)
        self.proc.stdin.write(line + '\n')
        self.proc.stdin.flush()
        if expected:
            return self.wait(expected)

    def stop(self, command):
        if self.proc.poll() is None:
            self.send(command)
            self.proc.wait(20)
        if self.proc.returncode:
            raise AssertionError((self.name, self.proc.returncode))
        log('STOP', self.name, self.proc.returncode)


def check_block(server, position, expected):
    # Wait for the action to reach the server before asking the game to read the block.
    time.sleep(.35)
    server.send(f'testforblock {position} {expected}', 'Successfully found the block at ' + position.replace(' ', ','))


def chest(player, allowed, expected=None, pos='1 200 2', feedback=False, owner='TestOwner'):
    player.send('click ' + pos, 'ACT click')
    if allowed:
        player.wait(r'OPEN \d+ 0 \[' + pos)
        if expected:
            player.wait('CHEST ' + expected)
    else:
        # The denial sends a block correction. Use an additional, ordered game response
        # to distinguish it from a delayed open or a dead connection.
        if feedback:
            player.wait(f"§cYou don't have {owner}'s permission to use that", forbidden='OPEN')
        player.wait(r'BLOCK \[' + pos, forbidden='OPEN')
        player.send('/claim show')
        player.wait('claimed by ' + owner, forbidden='OPEN')


def account_actions(server, staff, owner, guest):
    denied = "§cYou don't have permission"
    guest.send('/claim help', '§e/bc .* /subdivideclaim .* /3dsc .* /3dssc')
    guest.send('/acb TestOwner 10000', denied)
    guest.send('/scb TestOwner 700', denied)
    owner.send('/claimslist', r'100 blocks from play \+ 0 bonus = 100 total\.')
    server.send('op TestStaff', 'Opped: TestStaff')
    staff.send('/aclaim help', '§e/acb .* /scb .* /3dac ')
    staff.send('/acb TestOwner 10000', 'Adjusted TestOwner.*10000')
    owner.send('/claimslist', r'100 blocks from play \+ 10000 bonus = 10100 total\.')
    staff.send('/scb TestOwner 700', 'Updated accrued claim blocks')
    server.send('deop TestStaff', 'De-opped: TestStaff')
    staff.send('/acb TestOwner -10', denied)
    owner.send('/claimslist', r'700 blocks from play \+ 10000 bonus = 10700 total\.')
    log('PASS operator changed bonus and accrued balances, guest and de-opped staff denied')


def subdivision_actions(server, owner, guest, move, reload):
    # Both footprints use the same dimensions. The right child ends at Y=201.
    for x, mode, top in ((-2, '/subdivideclaim', 199), (2, '/3dsc', 201)):
        move(owner, x + .5, 200, -.5)
        move(guest, x + 1.5, 200, -.5)
        if not reload:
            owner.send(mode, '3D Subdivision mode' if top == 201 else '§eSubdivision mode')
            for pos, response in ((f'{x-1} 199 0', 'Subdivision corner set'),
                                  (f'{x+1} {top} 2', 'Subdivision created')):
                server.send(f'setblock {pos} dirt', 'Block placed')
                owner.wait(r'BLOCK \[' + pos + r'\]')
                owner.send('click ' + pos, response)
            owner.send('/bc', 'basic claim creation mode')
        move(owner, x + .5)
        if reload:
            owner.send('/trustlist', '§a>TestGuest')
        else:
            owner.send('/at TestGuest', 'Granted TestGuest')
        low, high = f'{x} 200 1', f'{x} 202 1'
        for pos in (low, high):
            if reload:
                server.send(f'setblock {pos} air', 'Block placed')
            server.send(f'setblock {pos} chest', 'Block placed')
        time.sleep(.2)
        if not reload:
            chest(guest, False, pos=low)
            owner.send('/ut TestGuest', 'Revoked TestGuest')
            owner.send('/ct TestGuest', 'Granted TestGuest')
        chest(guest, True, pos=low)
        guest.send('close', 'CLOSE')
        chest(guest, top == 199, pos=high)
        if top == 199:
            guest.send('close', 'CLOSE')
        if not reload:
            # One column outside the child remains protected by the parent.
            chest(guest, False, pos='0 200 1')
            owner.send('/ut TestGuest', 'Revoked TestGuest')
            chest(guest, False, pos=low)
            owner.send('/mt TestGuest', 'Granted TestGuest permission to manage permissions')
            owner.send('/ut TestGuest', 'Revoked TestGuest')
            owner.send('/tr TestGuest', 'Granted TestGuest')
            torch = f'{x-1} 200 1'
            server.send(f'setblock {torch} torch', 'Block placed')
            check_block(server, torch, 'torch')
            guest.send('dig ' + torch, 'ACT dig')
            check_block(server, torch, 'air')
            owner.send('/ut TestGuest', 'Revoked TestGuest')
            owner.send('/ct TestGuest', 'Granted TestGuest')
        log('PASS', mode, 'child geometry and container access', 'after restart' if reload else 'from shovel clicks')
    move(owner, -.5, 200, -3.5)
    move(guest, .5, 200, -1.5)
    if not reload:
        owner.send('/3dssc', '3D shaped subdivision mode')
        for x, z in ((-3, -4), (1, -4), (1, -3), (-1, -3), (-1, -1), (-3, -1)):
            pos = f'{x} 199 {z}'
            server.send(f'setblock {pos} dirt', 'Block placed')
            owner.wait(r'BLOCK \[' + pos + r'\]')
            owner.send('click ' + pos, 'Corner set')
        owner.send('click -3 199 -4', 'Outline closed at Y=199')
        # This height reference is in the notch. It must not change the footprint.
        server.send('setblock 0 201 -1 dirt', 'Block placed')
        owner.wait(r'BLOCK \[0 201 -1\]')
        owner.send('click 0 201 -1', 'Shaped subdivision created')
        owner.send('/bc', 'basic claim creation mode')
        owner.send('/ct TestGuest', 'Granted TestGuest')
    for pos in ('-1 200 -2', '-1 202 -2', '1 200 -1'):
        if reload:
            server.send(f'setblock {pos} air', 'Block placed')
        server.send(f'setblock {pos} chest', 'Block placed')
    time.sleep(.2)
    chest(guest, True, pos='-1 200 -2')
    guest.send('close', 'CLOSE')
    chest(guest, False, pos='-1 202 -2')
    chest(guest, False, pos='1 200 -1')
    log('PASS /3dssc chest access inside only, denied above and in notch', 'after restart' if reload else 'from shovel clicks')
    move(owner, -1.5, 200, -2.5)
    move(guest, -2.5, 200, -1.5)
    low, high = '-4 200 -2', '-4 202 -2'
    for pos in (low, high):
        if reload:
            server.send(f'setblock {pos} air', 'Block placed')
        server.send(f'setblock {pos} chest', 'Block placed')
    time.sleep(.2)
    if not reload:
        chest(guest, False, pos=low)
        owner.send('west', 'LOOK west')
        time.sleep(.2)
        owner.send('/sr', 'Scroll resize')
        owner.send('scroll-up', r'TEXT .*20 blocks .*199.*201')
        chest(guest, False, pos=low)
        # Both chests are in the parent until the proposed wall moves. A hopper
        # added after preview would draw from the one above the new room.
        server.send('setblock -4 201 -2 hopper', 'Block placed')
        owner.send('click -3 199 -4', 'This boundary splits a hopper or dropper connection')
        chest(guest, False, pos=low)
        server.send('setblock -4 201 -2 air', 'Block placed')
        owner.send('click -3 199 -4', 'Claim resized')
        log('PASS /sr rechecked a new hopper on confirmation and allowed retry after removal')
        server.send('setblock -3 200 -3 torch', 'Block placed')
        check_block(server, '-3 200 -3', 'torch')
        owner.send('/claim scrollresize', 'Scroll resize')
        owner.send('scroll-down', r'TEXT .*16 blocks .*199.*201')
        owner.send('dig -3 200 -3', 'Scroll resize cancelled')
        check_block(server, '-3 200 -3', 'torch')
        log('PASS left-click cancelled the preview and left the clicked torch intact')
    chest(guest, True, pos=low)
    guest.send('close', 'CLOSE')
    chest(guest, False, pos=high)
    log('PASS /sr expanded the western edge and preserved the ceiling', 'after restart' if reload else 'on confirmation')
    owner.send('/claimslist', r'700 blocks from play \+ 10000 bonus = 10700 total\.')
    owner.wait('= 10600 blocks left')
    log('PASS all three subdivisions cost zero extra blocks')


def exercise(folder, boot, scenario=None):
    with contextlib.ExitStack() as cleanup:
        server = Process('Server', sys.executable, '-m', 'endstone', '--no-interactive', '-s', folder)
        cleanup.callback(server.stop, 'stop')
        server.wait('Experimental Bedrock protection enabled', 40)

        def join(name):
            player = Process(name, './probe', name)
            cleanup.callback(player.stop, 'quit')
            player.runtime_id = player.wait('SPAWN ' + name, 45).split()[2]
            aliases = set(player.wait('^ALIASES ').split()[1:])
            missing = {'acb', 'scb', '3dc', '3dbasicclaims', '3dclaims',
                       '3dsc', '3dssc', '3dshapedsubdivideclaims', 'subdivideclaim', 'sr',
                       'at', 'ct', 'tr', 'ut', 'mt', 'bc'} - aliases
            if missing:
                raise AssertionError(f'Missing Bedrock command aliases: {sorted(missing)}')
            server.wait(name + ' joined the game')
            return player

        def move(player, x, y=200, z=.5):
            server.send(f'tp {player.name} {x} {y} {z}', 'Teleported ' + player.name)
            player.wait(r'MOVE \[' + str(x))
            time.sleep(.15)

        owner, guest = join('TestOwner'), join('TestGuest')
        if scenario:
            return scenario(server, owner, guest, move, boot)
        if boot == 1:
            server.send('fill -5 198 -6 22 199 7 stone', 'blocks filled')
        move(owner, .5)
        move(guest, 1.5)
        if boot == 1:
            server.send('setblock 1 200 2 chest', 'Block placed')
            server.send('replaceitem block 1 200 2 slot.container 0 diamond 3')
            server.send('replaceitem block 1 200 2 slot.container 1 diamond 5')
            server.send('setblock 0 200 2 torch', 'Block placed')
            owner.send('/claim', 'Claim created')
            owner.send('/claimslist', r'Bedrock level \(overworld\): x-4, z-4\(-100 blocks\)')
            owner.wait('= 0 blocks left')
            owner.send('/claim pvp off', 'PvP disabled')
            chest(guest, False, feedback=True)
            owner.send('/containertrust TestGuest', 'Granted TestGuest')
            chest(guest, True, '3 5')
            guest.send('take 0', 'RESULT 0 ')
            server.send('clear TestGuest diamond 0 0', 'TestGuest has 3 items')
            owner.send('/untrust TestGuest', 'Revoked TestGuest')
            guest.proc.wait(6)
            server.wait('TestGuest left the game')
            log('PASS revocation while viewing chest ended access')
            guest = join('TestGuest')
            move(guest, 1.5)
            server.send('clear TestGuest diamond 0 0', 'TestGuest has 3 items')
            chest(owner, True, '0 5 306')
            owner.send('close', 'CLOSE')
            chest(guest, False)
            owner.send('/containertrust TestGuest', 'Granted TestGuest')
            chest(guest, True, '0 5 306')
            guest.send('close', 'CLOSE')
            owner.send('/untrust TestGuest', 'Revoked TestGuest')
            chest(guest, False)
            log('PASS 3 diamonds taken, 5 protected and closed-menu revocation kept guest online')
            guest.send('dig 0 200 2', 'ACT dig')
            check_block(server, '0 200 2', 'torch')
            owner.send('dig 0 200 2', 'ACT dig')
            check_block(server, '0 200 2', 'air')
            server.send('setblock 1 199 1 dirt', 'Block placed')
            guest.wait(r'BLOCK \[1 199 1\]')
            server.send('give TestGuest stone 3')
            guest.wait('SLOT 1 3')
            time.sleep(1.05)  # Allow the previous denial's message cooldown to expire.
            guest.send('click 1 199 1', 'ACT click')
            guest.wait("§cYou don't have TestOwner's permission to build here")
            check_block(server, '1 200 1', 'air')
            owner.send('/trust TestGuest', 'Granted TestGuest')
            guest.send('click 1 199 1', 'ACT click')
            guest.wait('SLOT 1 2')
            check_block(server, '1 200 1', 'stone')
            log('PASS owner and guest break, denied and trusted placement')
            server.send('gamerule pvp true')
            move(guest, .5, 200, 1.5)
            owner.send('attack ' + guest.runtime_id, 'ATTACK')
            time.sleep(.7)
            guest.send('/claim show')
            guest.wait('claimed by TestOwner', forbidden='HURT|HEALTH 1[0-9]')
            owner.send('/claim pvp on', 'PvP enabled')
            owner.send('attack ' + guest.runtime_id, 'ATTACK')
            guest.wait('HURT')
            guest.wait('HEALTH 19')
            log('PASS melee damage denied with PvP off, allowed with PvP on')
            # The first piston and its wool are in wilderness, only the destination
            # crosses x=5 into the claim. The second is entirely in wilderness.
            for x in (7, 17):
                server.send(f'setblock {x-1} 200 0 red_wool', 'Block placed')
                server.send(f'setblock {x} 200 0 piston ["facing_direction"=5]', 'Block placed')
                server.send(f'setblock {x+1} 200 0 redstone_block', 'Block placed')
                server.send(f'fill {x-3} 200 -5 {x} 200 -3 stone', 'blocks filled')
                server.send(f'fill {x-2} 200 -4 {x-1} 200 -4 air', 'blocks filled')
                server.send(f'setblock {x-1} 200 -4 flowing_water', 'Block placed')
            check_block(server, '15 200 0', 'red_wool')
            check_block(server, '5 200 0', 'air')
            check_block(server, '6 200 0', 'red_wool')
            log('PASS piston pushing into a claim denied, wilderness push allowed')
            check_block(server, '15 200 -4', 'water')
            check_block(server, '5 200 -4', 'air')
            log('PASS water crossed the wilderness channel only')
            move(owner, -3.5, 200, -3.5)
            move(guest, -2.5, 200, -3.5)
            for x in (4, 18):
                server.send(f'setblock {x} 200 4 red_wool', 'Block placed')
                server.send(f'summon tnt {x}.5 201 4.5', 'successfully summoned')
            time.sleep(5)
            check_block(server, '4 200 4', 'red_wool')
            check_block(server, '18 200 4', 'air')
            log('PASS TNT spared claimed wool and removed wilderness wool')
            # A dropped torch can occupy the shovel's hotbar slot. Ensure there is
            # always a torch to clear since Bedrock treats an empty clear as an error.
            server.send('give TestOwner torch 1')
            server.send('clear TestOwner', 'Cleared the inventory of TestOwner')
            owner.send('/claimkit', 'received your claim kit')
        elif boot == 2:
            owner.send('/claim show', 'claimed by TestOwner')
            markers = [owner.wait('^MARK ') for _ in range(12)]
            if len(set(markers)) != 12 or sum('flame_particle' in m for m in markers) != 4:
                raise AssertionError(markers)
            log('PASS 12 marker packets with 4 corners and 8 nibs')
            owner.send('/trustlist', '§e>TestGuest')
            owner.send('/claim kit', 'another kit in 23h 59m')
            check_block(server, '1 200 1', 'stone')
            server.send('setblock 0 200 2 torch', 'Block placed')
            guest.send('dig 0 200 2', 'ACT dig')
            check_block(server, '0 200 2', 'air')
            owner.send('/untrust TestGuest', 'Revoked TestGuest')
            server.send('setblock 0 200 2 torch', 'Block placed')
            guest.send('dig 0 200 2', 'ACT dig')
            check_block(server, '0 200 2', 'torch')
            owner.send('/claim sub 1 2', 'Subdivision created')
            owner.send('/containertrust TestGuest', 'Granted TestGuest')
            server.send('setblock 1 200 1 chest', 'Block placed')
            server.send('setblock 0 202 1 chest', 'Block placed')
            guest.wait(r'BLOCK \[0 202 1\]')
            chest(guest, False, pos='1 200 1')
            server.send('setblock 1 200 2 air', 'Block placed')
            time.sleep(.2)
            chest(guest, True, pos='1 200 1')
            guest.send('close', 'CLOSE')
            chest(guest, False, pos='0 202 1')
            log('PASS blocked adjacent cross-claim chest, opened inside and denied above 3D child')
            owner.send('/abandonclaim', 'Claim abandoned')
            owner.send('/abandonclaim', 'Claim abandoned')
            guest.send('dig 0 200 2', 'ACT dig')
            check_block(server, '0 200 2', 'air')
            log('PASS restart, trust, kit cooldown, subdivision and abandonment')
            move(owner, -3.5, 200, -5.5)
            server.send('setblock -4 199 -4 dirt', 'Block placed')
            owner.wait(r'BLOCK \[-4 199 -4')
            owner.send('click -4 199 -4', 'Claim corner set')
            move(owner, 5.5, 200, 3.5)
            server.send('setblock 5 199 5 dirt', 'Block placed')
            owner.wait(r'BLOCK \[5 199 5')
            owner.send('click 5 199 5', 'Claim created')
            owner.send('/claimslist', r'Bedrock level \(overworld\): x-4, z-4\(-100 blocks\)')
            owner.wait('= 0 blocks left')
            owner.send('/abandonclaim', 'Claim abandoned.*100 available')
            log('PASS shovel restored 10x10 and abandonment refunded it')
            staff = join('TestStaff')
            move(staff, 4.5)
            account_actions(server, staff, owner, guest)
            server.send('fill -4 200 -3 5 203 3 air', 'blocks filled')
            server.send('setblock 0 200 1 chest', 'Block placed')
            move(owner, .5)
            owner.send('/claim', 'Claim created')
            subdivision_actions(server, owner, guest, move, False)
        else:
            subdivision_actions(server, owner, guest, move, True)


if __name__ == '__main__':
    if {i for _, i in socket.if_nameindex()} != {'lo', 'local0'}:
        sys.exit('Expected the isolated network namespace')
    for boot in (1, 2, 3):
        exercise(Path(sys.argv[1]), boot)
