const assert = require('node:assert/strict')

let winner // The second boot must preserve the exact owner from the first boot.

module.exports = async function concurrent({ owner, guest, commands, logged, until, open, restart, regions }) {
  const players = [owner, guest]
  const radius = 2048
  const offset = radius * 2
  const corner = 100 + radius
  const pair = async (tag, action, claimCount, work) => {
    commands(`gp3dregions ${tag} ${action}`)
    await until(tag + ' armed', () => logged(`[RegionProbe] ${tag} armed ${action}`))
    await Promise.all(players.map(work))
    await until(tag + ' concurrent on two region threads', () => players.every(player =>
      logged(`[RegionProbe] ${tag} ${player.username} threads=2 claims=${claimCount}`)))
  }
  const move = async (player, delta) => {
    const pos = 100.5 + delta
    commands(`tp ${player.username} ${pos} 100 ${pos}`)
    await until(player.username + ' arrived at ' + pos, () => player.pos.x === pos && player.pos.z === pos)
  }
  if (!restart) {
    for (const [player, delta] of [[owner, 0], [guest, offset]]) {
      await move(player, delta)
      const x = 100 + delta
      commands(`fill ${x - 3} 99 ${x - 3} ${x + 6} 99 ${x + 6} minecraft:stone`,
        `setblock ${x + 2} 100 ${x} minecraft:chest`,
        `adjustbonusclaimblocks ${player.username} 20000000`)
      await until(player.username + ' chest ready', () => logged(`Changed the block at ${x + 2}, 100, ${x}`))
      await open(player, delta)
    }
    await regions.verify(false)
    await pair('small', '/claim', 0, player => player.expect('/claim create 5', 'Claim created!'))
    await pair('grant', 'grant', 2, (player, i) =>
      player.expect('/containertrust ' + players[1 - i].username, 'permission to access containers'))
    await pair('revoke', 'revoke', 2, (player, i) =>
      player.expect('/untrust ' + players[1 - i].username, 'Revoked'))
    await pair('abandon', '/abandonclaim', 0, player => player.expect('/abandonclaim', 'available claim blocks'))
    await pair('overlap', '/claim', 0, player => {
      player.messages.length = 0
      player.chat(`/claim create ${radius}`)
    })
    const count = text => players.filter(player => player.messages.some(line => line.includes(text))).length
    await until('overlap decisions', () => count('Claim created!') + count('overlaps an existing claim') === 2)
    assert.equal(count('Claim created!'), 1)
    assert.equal(count('overlaps an existing claim'), 1)
    winner = players.findIndex(player => player.messages.some(line => line.includes('Claim created!')))

    // The two squares share exactly one block column at their common corner.
    for (const player of players) {
      commands(`tp ${player.username} ${corner - 1.5} 100 ${corner + 0.5}`)
      await until(player.username + ' at shared corner', () => player.pos.x === corner - 1.5 && player.pos.z === corner + 0.5)
    }
    commands(`fill ${corner - 4} 99 ${corner - 2} ${corner + 2} 99 ${corner + 2} minecraft:stone`,
      `setblock ${corner} 100 ${corner} minecraft:chest`)
    await until('shared corner chest ready', () => logged(`Changed the block at ${corner}, 100, ${corner}`))
  }
  await regions.verify(true)
  const landlord = players[winner]
  const rejected = players[1 - winner]
  const denied = async () => {
    const prior = rejected.windows
    rejected.messages.length = 0
    rejected.chest(radius - 2, radius)
    await until('shared chest decision', () => rejected.windows !== prior ||
      rejected.messages.some(line => line.includes('permission to use that')))
    assert.equal(rejected.windows, prior, 'untrusted player opened shared chest')
  }
  await open(landlord, radius - 2, radius)
  await denied()
  if (restart) {
    // /abandonclaim uses the player's feet. Stand inside the winning square.
    await move(landlord, winner ? radius + 1 : radius - 1)
    await landlord.expect('/trustlist', '>public')
    assert(!landlord.messages.some(line => line.includes('>' + rejected.username)))
    await landlord.expect('/abandonclaim', 'available claim blocks')
    await open(rejected, radius - 2, radius)
  } else {
    // One claim now spans two regions. A manager starts a container grant
    // while the owner removes that same manager's trust.
    await move(rejected, winner ? radius + 1 : radius - 1)
    await move(landlord, winner * offset)
    await regions.verify(false)
    await landlord.expect('/managetrust ' + rejected.username, 'permission to manage permissions')
    await open(rejected, radius - 2, radius)
    await pair('shared-grants', 'grant', 1, player => player === landlord
      ? player.expect('/accesstrust public', 'permission to use buttons and levers')
      : player.expect('/containertrust ' + rejected.username, 'permission to access containers'))
    await landlord.expect('/trustlist', '>public')
    // The manager and container entries must both be present. Public
    // access to buttons survives demotion without granting chest access.
    assert.equal(landlord.messages.filter(line => line.includes('>' + rejected.username)).length, 2)
    await pair('demotion', 'revoke-first', 1, player => player === landlord
      ? player.expect('/untrust ' + rejected.username, 'Revoked')
      : player.expect('/containertrust ' + rejected.username, 'permission to'))
    await until('owner revocation completed first', () => logged('[RegionProbe] demotion revoke returned before grant'))
    const prior = rejected.windows
    const grantDenied = rejected.messages.some(line => line.includes('permission to manage permissions here'))
    rejected.chest(radius - 2, radius)
    // The repeated chest denial is rate limited. A reply to the next
    // command on this connection confirms that the click was processed.
    await rejected.expect('/containertrust public', 'permission to manage permissions here')
    assert.equal(rejected.windows, prior, 'demoted manager opened shared chest')
    assert(grantDenied, 'pending grant succeeded after manager revocation')
    await move(landlord, winner ? radius - 1 : radius + 1)
    await regions.verify(true)
  }
}
