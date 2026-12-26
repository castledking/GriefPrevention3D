// Vanilla pre-1.17 click transactions. Both clients connect to the disposable server in smoke.py.
const assert = require('node:assert/strict')
const { once } = require('node:events')
const protocol = require('minecraft-protocol')
const [version, port, phase] = process.argv.slice(2)
const diamond = require('minecraft-data')(version).itemsByName.diamond.id
const timeout = setTimeout(() => { console.error('Menu test timed out during', phase); process.exit(1) }, 30000)

async function join (username) {
  const client = protocol.createClient({ username, version, port: Number(port), host: '127.0.0.1', auth: 'offline' })
  client.on('position', packet => {
    client.write('teleport_confirm', { teleportId: packet.teleportId })
    client.write('position_look', { ...packet, onGround: true })
  })
  const [spawn] = await once(client, 'position')
  assert(Math.abs(spawn.x - 100.5) < 2 && Math.abs(spawn.z - 100.5) < 2 && Math.abs(spawn.y - 4) < 2,
    'Unexpected spawn ' + JSON.stringify(spawn))
  client.command = async (command, expected) => {
    client.chat('/' + command)
    while (true) {
      const [chat] = await once(client, 'chat')
      if (chat.message.includes(expected)) return
    }
  }
  client.open = async () => {
    const items = new Promise(resolve => {
      function read (packet) {
        if (!packet.windowId || packet.items.length !== 63) return
        client.off('window_items', read)
        resolve(packet)
      }
      client.on('window_items', read)
    })
    client.write('block_place', { hand: 0, location: { x: 102, y: 4, z: 100 }, direction: 4,
      cursorX: 0, cursorY: 0.5, cursorZ: 0.5, insideBlock: false })
    return items
  }
  return client
}

async function test () {
  const owner = await join('LegacyQA')
  const guest = await join('LegacyGuest')
  if (phase === 'create') {
    await owner.command('claim create 5', 'Claim created')
    await owner.command('containertrust LegacyGuest', 'permission to access containers')
  } else {
    const { windowId, items } = await guest.open()
    const count = item => item.present && item.itemId === diamond ? item.itemCount : 0
    assert.deepEqual(items.slice(0, 2).map(count), [3, 5])
    const take = slot => guest.write('window_click', {
      windowId, slot, action: slot + 1, mouseButton: 0, mode: 1, item: { present: false }
    })
    take(0)
    const [transaction] = await once(guest, 'transaction')
    assert.equal(transaction.windowId, windowId)
    assert.equal(transaction.accepted, true)
    await owner.command('untrust LegacyGuest', 'Revoked')
    take(1)
    const [closed] = await once(guest, 'close_window')
    assert.equal(closed.windowId, windowId)
    const check = await owner.open()
    assert.deepEqual(check.items.slice(0, 2).map(count), [0, 5])
    owner.write('close_window', { windowId: check.windowId })
    await owner.command('abandonclaim', '1000 available claim blocks')
    const after = await guest.open()
    assert.equal(after.items.slice(27).reduce((n, item) => n + count(item), 0), 3)
    guest.write('close_window', { windowId: after.windowId })
  }
  owner.end()
  guest.end()
  console.log('Verified ' + phase + ' menu ' + version)
  clearTimeout(timeout)
}

test().catch(error => { console.error(error); process.exit(1) })
