const assert = require('node:assert/strict')

let winner // The second boot must preserve the exact owner from the first boot.

module.exports = async function concurrent({ owner, guest, commands, logged, until, open, restart, regions }) {
  const players = [owner, guest]
  const offset = 2048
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
        `adjustbonusclaimblocks ${player.username} 5000000`)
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
      player.chat('/claim create 1024')
    })
    const count = text => players.filter(player => player.messages.some(line => line.includes(text))).length
    await until('overlap decisions', () => count('Claim created!') + count('overlaps an existing claim') === 2)
    assert.equal(count('Claim created!'), 1)
    assert.equal(count('overlaps an existing claim'), 1)
    winner = players.findIndex(player => player.messages.some(line => line.includes('Claim created!')))

    // The two 2049x2049 squares share exactly one block column, (1124,1124).
    for (const player of players) {
      commands(`tp ${player.username} 1122.5 100 1124.5`)
      await until(player.username + ' at shared corner', () => player.pos.x === 1122.5 && player.pos.z === 1124.5)
    }
    commands('fill 1120 99 1122 1126 99 1126 minecraft:stone', 'setblock 1124 100 1124 minecraft:chest')
    await until('shared corner chest ready', () => logged('Changed the block at 1124, 100, 1124'))
  }
  await regions.verify(true)
  const rejected = players[1 - winner]
  await open(players[winner], 1022, 1024)
  const prior = rejected.windows
  await rejected.expect(() => rejected.chest(1022, 1024), 'permission to use that')
  assert.equal(rejected.windows, prior)
  if (restart) {
    // /abandonclaim uses the player's feet. Stand inside the winning square.
    await move(players[winner], winner ? 1025 : 1023)
    await players[winner].expect('/abandonclaim', 'available claim blocks')
    await open(rejected, 1022, 1024)
  }
}
