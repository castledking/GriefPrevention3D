"""Bedrock container trust follows the open minecart through revocation and movement."""
import contextlib
import socket
import sys
import time

from smoke import Process, log


KINDS = {'chest_minecart': 2, 'hopper_minecart': -2}


def position(server, player, x):
    server.send(f'tp {player.name} {x} 200 0.5', 'Teleported ' + player.name)
    player.wait(r'MOVE \[' + str(x))
    time.sleep(.25)


def opened(player, cart, x, z, contents):
    runtime, unique = cart
    player.send('interact ' + runtime, 'INTERACT')
    player.wait(r'OPEN \d+ (0|8) \[' + f'{x} 200 {z}' + r'\] ' + unique + '$')
    player.wait('CHEST ' + contents)


def denied(guest, cart):
    # Commands can overtake a queued interaction. Wait for the permission
    # response itself, allowing the one-second denial cooldown to expire.
    time.sleep(1.05)
    guest.send('interact ' + cart[0], 'INTERACT')
    guest.wait("TestOwner's permission to use that", forbidden='OPEN')


def disconnected(server, guest):
    guest.proc.wait(6)
    server.wait('TestGuest left the game')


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

        owner = join('TestOwner')
        if not restart:
            server.send('fill -7 198 -6 12 199 7 stone', 'blocks filled')
            position(server, owner, .5)
            for kind, z in KINDS.items():
                server.send(f'setblock 1 200 {z} rail', 'Block placed')
                server.send(f'summon {kind} 1.5 200 {z + .5}', 'successfully summoned')
                for slot, count in enumerate((3, 5)):
                    server.send(f'replaceitem entity @e[type={kind}] slot.inventory {slot} diamond {count}', 'Replaced')
        # The game assigns fresh runtime IDs when reloading the saved entities.
        carts = {}
        for _ in KINDS:
            _, kind, runtime, unique, *_ = owner.wait('CART minecraft:').split()
            carts[kind.removeprefix('minecraft:')] = (runtime, unique)
        guest = join('TestGuest')
        position(server, guest, 1.5)
        if not restart:
            for kind, z in KINDS.items():
                opened(guest, carts[kind], 1, z, '3 5')
                guest.send('close', 'CLOSE')
            owner.send('/claim', 'Claim created')
            for kind, z in KINDS.items():
                cart = carts[kind]
                denied(guest, cart)
                owner.send('/accesstrust TestGuest', 'Granted TestGuest')
                denied(guest, cart)
                owner.send('/containertrust TestGuest', 'Granted TestGuest')
                opened(guest, cart, 1, z, '3 5')
                guest.send('take 0', 'RESULT 0 ')
                server.send('clear TestGuest diamond 0 0', 'TestGuest has 3 items')
                owner.send('/untrust TestGuest', 'Revoked TestGuest')
                disconnected(server, guest)
                guest = join('TestGuest')
                position(server, guest, 1.5)
                server.send('clear TestGuest diamond 0 0', 'TestGuest has 3 items')
                opened(owner, cart, 1, z, '0 5')
                owner.send('close', 'CLOSE')
                denied(guest, cart)
                log('PASS', kind, '3 taken with container trust, 5 retained through revocation and rejoin')
                owner.send('/ct TestGuest', 'Granted TestGuest')
                opened(guest, cart, 1, z, '0 5')
                guest.send('close', 'CLOSE')
                owner.send('/ut TestGuest', 'Revoked TestGuest')
                denied(guest, cart)
                server.send('clear TestGuest diamond', 'Cleared')
                log('PASS', kind, 'closed cart revocation kept the guest connected')
            return

        for kind, z in KINDS.items():
            denied(guest, carts[kind])
            opened(owner, carts[kind], 1, z, '0 5')
            owner.send('close', 'CLOSE')
        log('PASS restart retained both stacks and both denials')
        position(server, owner, 4.5)
        position(server, guest, 5.5)
        for kind, z in KINDS.items():
            # Open outside at X=7 and power real rails down to the claim edge at X=5.
            cart = carts[kind]
            server.send(f'setblock 4 200 {z} stone', 'Block placed')
            server.send(f'setblock 8 200 {z} stone', 'Block placed')
            server.send(f'fill 5 200 {z} 7 200 {z} golden_rail ["rail_direction"=1]', 'blocks filled')
            server.send(f'setblock 5 200 {z} rail ["rail_direction"=1]', 'Block placed')
            for granted in (False, True):
                if granted:
                    owner.send('/ct TestGuest', 'Granted TestGuest')
                    server.send(f'setblock 7 199 {z} stone', 'Block placed')
                server.send(f'tp @e[type={kind}] 7.5 200 {z + .5}', 'Teleported')
                time.sleep(.35)
                opened(guest, cart, 7, z, '0 5')
                server.send(f'setblock 7 199 {z} redstone_block', 'Block placed')
                time.sleep(1)
                if not granted:
                    disconnected(server, guest)
                    opened(owner, cart, 5, z, '0 5')
                    owner.send('close', 'CLOSE')
                    guest = join('TestGuest')
                    position(server, guest, 5.5)
                    denied(guest, cart)
                    log('PASS', kind, 'entry into the claim ended access and retained 5 diamonds')
                else:
                    # Verify the same crossing while the guest keeps the original window.
                    opened(owner, cart, 5, z, '0 5')
                    owner.send('close', 'CLOSE')
                    guest.send('take 1', 'RESULT 0 ')
                    server.send('clear TestGuest diamond 0 0', 'TestGuest has 5 items')
                    guest.send('close', 'CLOSE')
                    owner.send('/ut TestGuest', 'Revoked TestGuest')
                    server.send('clear TestGuest diamond', 'Cleared')
                    log('PASS', kind, 'trusted transfer after crossing delivered 5 diamonds')


if __name__ == '__main__':
    if {i for _, i in socket.if_nameindex()} != {'lo', 'local0'}:
        sys.exit('Expected the isolated network namespace')
    exercise(sys.argv[1], False)
    exercise(sys.argv[1], True)
