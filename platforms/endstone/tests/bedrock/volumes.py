"""Player-owned 3D main claims on two adjacent floors of a disposable world."""
import socket
import sys
from pathlib import Path

from smoke import chest, exercise, log


def stacked(server, lower, upper, move, boot):
    if boot == 1:
        server.send('fill -6 199 -10 6 199 10 stone', 'blocks filled')
        server.send('fill -6 203 -5 6 203 5 stone', 'blocks filled')
    move(lower, .5, 200)
    move(upper, 1.5, 204)
    if boot == 1:
        lower.send('/3dc', '3D player claims are disabled')
        lower.send('/claim create 5 5 5', '3D player claims are disabled')
        lower.send('/claim create 5 20', 'Claim created')
        lower.send('/claimslist', '= 0 blocks left')
        lower.send('/abandonclaim', 'Claim abandoned.*100 available')
        log('PASS default-off setting, 5 by 20 column and full refund')
        return

    if boot == 2:
        for size in ('4 5 5', '5 4 5', '5 5 4'):
            lower.send('/claim create ' + size, '3D claims must be at least 5')
        lower.send('/claim create 5 5 5', 'Claim created')
        upper.send('/claim create 5 5 5', 'overlap')
        for mode in ('claim mode basic3d', 'basicclaims3d', '3dbasicclaims', '3dclaims', '3dc'):
            upper.send('/' + mode, '3D basic claims mode active')
        server.send('give TestGuest golden_shovel 1')
        upper.wait(r'SLOT \d+ 1')
        for x, y, z, response in ((-2, 205, -2, '3D claim corner set'), (2, 209, 2, 'Claim created')):
            move(upper, x + .5, 204, z + 1.5)
            pos = f'{x} {y} {z}'
            server.send(f'setblock {pos} dirt', 'Block placed')
            upper.wait(r'BLOCK \[' + pos + r'\]')
            upper.send('click ' + pos, response)
        upper.send('/bc', 'basic claim creation mode')
        server.send('clear TestGuest', 'Cleared the inventory of TestGuest')
        upper.wait('SLOT 0 0')
        log('PASS all aliases, minimum dimensions, overlap denial and shovel claim directly above')
    else:
        lower.send('/3dc', '3D player claims are disabled')
    for y in (204, 205):
        # The probe caches runtime IDs from block updates, not chunk palettes.
        if boot == 3:
            server.send(f'testforblock 0 {y} 2 chest', f'Successfully found the block at 0,{y},2')
            server.send(f'setblock 0 {y} 2 air', 'Block placed')
        server.send(f'setblock 0 {y} 2 chest', 'Block placed')
    for player in (lower, upper):
        player.send('/claimslist', '= 75 blocks left')
    move(lower, .5, 204)
    move(upper, 1.5, 204)
    low, high = '0 204 2', '0 205 2'
    chest(lower, True, pos=low)
    lower.send('close', 'CLOSE')
    if boot == 2:
        chest(upper, False, pos=low)
        lower.send('/ct TestGuest', 'Granted TestGuest')
    chest(upper, True, pos=low)
    upper.send('close', 'CLOSE')
    chest(upper, True, pos=high)
    upper.send('close', 'CLOSE')
    server.send('setblock 0 204 0 stone', 'Block placed')
    move(lower, .5, 205)
    chest(lower, False, pos=high, owner='TestGuest')
    server.send('setblock 0 204 0 air', 'Block placed')
    move(lower, .5, 204)
    if boot == 2:
        log('PASS separate chest permissions and two 25-block charges')
        return
    lower.send('/ut TestGuest', 'Revoked TestGuest')
    chest(upper, False, pos=low)
    lower.send('/abandonclaim', 'Claim abandoned.*100 available')
    upper.send('/claimslist', '= 75 blocks left')
    server.send('setblock 1 204 0 stone', 'Block placed')
    move(upper, 1.5, 205)
    upper.send('/abandonclaim', 'Claim abandoned.*100 available')
    log('PASS trust and both floors survived restart with creation off, revocation and independent refunds')


if __name__ == '__main__':
    if {i for _, i in socket.if_nameindex()} != {'lo', 'local0'}:
        sys.exit('Expected the isolated network namespace')
    folder = Path(sys.argv[1])
    config = folder / 'plugins' / 'GriefPreventionData' / 'config.yml'
    exercise(folder, 1, stacked)
    defaults = config.read_text()
    if defaults.count('Allow3DClaims: false') != 1:
        raise AssertionError('Missing default player claim setting')
    config.write_text(defaults.replace('Allow3DClaims: false', 'Allow3DClaims: true'))
    exercise(folder, 2, stacked)
    config.write_text(defaults)
    exercise(folder, 3, stacked)
