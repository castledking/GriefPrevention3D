// Two valid edits start from the same claim. The owner's east extension must
// survive a later confirmation of the staff member's stale south extension.
const assert = require('node:assert/strict')

module.exports = async function resize({ owner, guest, commands, logged, until, open, restart, regions }) {
  const radius = 2048
  const edge = 100 + radius
  const east = edge + 1 - 102
  const control = east + 2
  // Position packets can arrive before both players are visible to a console command.
  await until('both players registered', () => [owner, guest].every(p => logged(p.username + ' joined the game')))
  if (!restart) {
    commands('tp GpLandOwner 100.5 100 100.5 -90 0', 'tp GpGuestTest 2147.5 100 100.5 0 0')
    await until('both editors positioned', () => owner.pos.x === 100.5 && guest.pos.x === 2147.5)
    commands('fill 98 99 98 102 99 102 minecraft:stone', 'fill 2145 99 98 2153 99 102 minecraft:stone',
      'give GpLandOwner golden_shovel 1', 'adjustbonusclaimblocks GpLandOwner 20000000',
      'op GpGuestTest', 'setblock 2149 100 100 minecraft:chest', 'setblock 2151 100 100 minecraft:chest')
    await until('owner has shovel and chests ready', () => owner.held &&
      [2149, 2151].every(x => logged('Changed the block at ' + x + ', 100, 100')))
    await regions.verify(false)
    await owner.expect('/claim create ' + radius, 'Claim created!')
    await open(guest, east, 0)
    await guest.expect('/ignoreclaims', 'Now ignoring claims')
    commands('gp3dregions shared-resize resize')
    await until('resize observer ready', () => logged('[RegionProbe] shared-resize armed resize'))
    guest.messages.length = 0
    guest.chat('/extendclaim 1')
    await owner.expect('/extendclaim 1', 'Claim resized')
    await until('two concurrent editors on one claim', () => [owner, guest].every(player =>
      logged('[RegionProbe] shared-resize ' + player.username + ' threads=2 claims=1')))
    await until('owner finished while staff edit pending', () =>
      logged('[RegionProbe] shared-resize owner resize returned before staff'))
    await until('staff resize decision', () => guest.messages.some(s => s.includes('Claim resized') ||
      s.includes('claim changed')))
    const stale = guest.messages.some(s => s.includes('Claim resized'))
    await guest.expect('/ignoreclaims', 'Now respecting claims')
    commands('deop GpGuestTest')
    await until('guest de-opped', () => logged('Made GpGuestTest no longer a server operator'))
    assert(!stale, 'Staff overwrote an already committed owner extension')
  }
  await regions.verify(false)
  const prior = guest.windows
  await guest.expect(() => guest.chest(east, 0), 'permission to use that')
  assert.equal(guest.windows, prior)
  await open(guest, control, 0)
  if (restart) {
    await owner.expect('/abandonclaim', 'available claim blocks')
    await open(guest, east, 0)
  }
}
