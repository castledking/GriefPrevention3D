// Two protocol clients, with an optional Folia region observer. See README.md.
const assert = require('node:assert/strict')
const { spawn } = require('node:child_process')
const { once } = require('node:events')
const fs = require('node:fs')
const net = require('node:net')
const { tmpdir } = require('node:os')
const { join, resolve } = require('node:path')
const { setTimeout: sleep } = require('node:timers/promises')
const mc = require('minecraft-protocol')

const [version, server, plugin, eula, java, ...options] = process.argv.slice(2)
const old = version === '1.8.8'
const [mode, libraries] = options
const volumes = mode === '--player-3d' && options.length === 1
const concurrent = mode === '--folia-concurrent'
const resize = mode === '--folia-resize'
const regionTest = !old && options.length === 2 && (mode === '--folia-regions' || concurrent || resize) && libraries
assert((old || version === '1.21.11') && java && (options.length === 0 || volumes || regionTest),
  'Usage: node smoke.cjs <1.8.8|1.21.11> <server.jar> <plugin.jar> <accepted eula.txt> <java> [--player-3d | --folia-regions|--folia-concurrent|--folia-resize <libraries>]')
const folia = regionTest && require('./folia/regions.cjs')
const host = '127.0.0.1'
const accepted = fs.readFileSync(eula, 'utf8').split(/\r?\n/).map(s => s.trim()).filter(s => s && !s.startsWith('#'))
assert.deepEqual(accepted, ['eula=true'], 'Supply your existing accepted eula.txt')
const dir = fs.mkdtempSync(join(tmpdir(), 'gp3d-bukkit-'))
console.log('Temporary world and test logs:', dir)
fs.mkdirSync(join(dir, 'plugins'))
fs.copyFileSync(plugin, join(dir, 'plugins', 'gp3d.jar'))
fs.copyFileSync(eula, join(dir, 'eula.txt'))
if (volumes) {
  const data = join(dir, 'plugins', 'GriefPreventionData')
  fs.mkdirSync(data)
  fs.writeFileSync(join(data, 'config.yml'), 'GriefPrevention:\n  Claims:\n    Allow3DClaims: true\n')
}
if (folia) folia.installProbe(dir, java, libraries)
const record = line => fs.appendFileSync(join(dir, 'clients.log'), line + '\n')
let failure, child
const fail = error => { failure ??= error }
for (const signal of ['SIGINT', 'SIGTERM']) process.on(signal, () => fail(Error(signal)))

async function until(label, check, timeout = 12000) {
  const deadline = Date.now() + timeout
  while (!check()) {
    if (failure) throw failure
    if (child.exitCode !== null || child.signalCode || Date.now() > deadline) throw Error('Failed: ' + label)
    await sleep(50)
  }
  console.log('PASS', label)
}

function connect(username, port) {
  const c = mc.createClient({ host, port, username, version, auth: 'offline' })
  c.on('error', fail)
  c.on('end', reason => { if (!c.closing) fail(Error(username + ' disconnected: ' + reason)) })
  c.on('ping', p => c.write('pong', p))
  c.on('cookie_request', p => c.write('cookie_response', { key: p.key }))
  c.on('position', p => {
    if (!old) {
      c.write('teleport_confirm', { teleportId: p.teleportId })
      if (!c.pos) c.write('player_loaded', {})
    }
    c.write('position_look', { ...p, onGround: true, flags: { onGround: true, hasHorizontalCollision: false } })
    c.pos = p
  })
  c.windows = 0
  c.on('set_slot', p => {
    if (p.windowId === 0 && p.slot === 36) c.held = old ? p.item.blockId : p.item.itemId
    if (p.windowId === c.menu?.id) {
      c.menu.state = p.stateId
      if (c.menu.items) c.menu.items[p.slot] = p.item
    }
  })
  c.on('window_items', p => {
    if (p.windowId === 0) c.held = old ? p.items[36]?.blockId : p.items[36]?.itemId
    if (p.windowId !== c.menu?.id) return
    c.menu.items = p.items
    c.menu.state = p.stateId
  })
  c.on('transaction', p => {
    if (p.windowId !== c.menu?.id) return
    if (!p.accepted) c.write('transaction', { ...p, accepted: true })
    c.menu.transaction = p
  })
  c.on('open_window', p => {
    const title = JSON.stringify(p.windowTitle)
    record(username + ' opened ' + title)
    if (folia && !title.includes('container.chest')) fail(Error('Unexpected window ' + title))
    c.windows++
    if (c.keepOpen) c.menu = { id: p.windowId }
    else c.write('close_window', { windowId: p.windowId })
  })
  for (const type of ['spawn_entity', 'spawn_entity_living']) c.on(type, p => {
    if (old ? p.type === 78 || p.type === 30 : p.type === 5) c.stand = p.entityId
  })
  c.on('entity_equipment', p => {
    if (p.entityId !== c.stand) return
    const head = old ? (p.slot === 4 && p.item) : p.equipments.find(e => e.slot === 5)?.item
    if (head) {
      c.helmet = old ? head.blockId === 306 : head.itemCount > 0
      record(username + ' stand helmet=' + c.helmet)
    }
  })
  c.messages = []
  c.on(old ? 'chat' : 'systemChat', p => {
    const text = JSON.stringify(old ? JSON.parse(p.message) : p.formattedMessage)
    c.messages.push(text)
    record(username + ' ' + text)
  })
  c.expect = async (action, reply) => {
    c.messages.length = 0
    if (typeof action === 'string') c.chat(action)
    else action()
    await until(username + ' received ' + reply, () => c.messages.some(s => s.includes(reply)))
  }
  let sequence = 0
  c.chest = (offset = 0, zOffset = offset) => c.write('block_place', {
    location: { x: 102 + offset, y: 100, z: 100 + zOffset }, direction: 4, hand: 0, heldItem: { blockId: -1 },
    cursorX: 0, cursorY: old ? 8 : 0.5, cursorZ: old ? 8 : 0.5, insideBlock: false,
    worldBorderHit: false, sequence: ++sequence
  })
  c.interact = () => c.write('use_entity', {
    target: c.stand, mouse: 2, x: 0, y: 1.8, z: 0, hand: 0, sneaking: false
  })
  return c
}

async function exercise(owner, guest, restart, logged) {
  const commands = (...lines) => child.stdin.write(lines.join('\n') + '\n')
  const open = async (player = guest, offset = 0, zOffset = offset) => {
    const prior = player.windows
    player.chest(offset, zOffset)
    await until(player.username + ' opened ' + (offset ? 'remote' : 'home') + ' chest', () => player.windows === prior + 1)
  }
  const regions = folia && folia.scenario({ owner, guest, restart, commands, logged, until, open })
  const inspectChest = async player => {
    player.keepOpen = true
    await open(player)
    await until('chest contents received', () => player.menu?.items?.length === 63)
    return player.menu.items
  }
  const closeChest = player => {
    player.write('close_window', { windowId: player.menu.id })
    player.keepOpen = false
    player.menu = null
  }
  const shiftClick = slot => {
    const { id, state, items } = guest.menu
    guest.write('window_click', {
      windowId: id, slot, mouseButton: 0, mode: 1,
      ...(old ? { action: slot + 1, item: items[slot] } : { stateId: state, changedSlots: [], cursorItem: null })
    })
  }
  const diamonds = item => (old ? item.blockId === 264 : item.itemId === 898) ? item.itemCount : 0
  const stock = regions ? '' : old
    ? ' 0 replace {Items:[{Slot:0b,id:"minecraft:diamond",Count:3b},{Slot:1b,id:"minecraft:diamond",Count:5b}]}'
    : '{Items:[{Slot:0b,id:"minecraft:diamond",count:3},{Slot:1b,id:"minecraft:diamond",count:5}]}'
  // The control runs the same game actions without moving the other player.
  const apart = async (other, action) => {
    if (regions) await regions.leave(other)
    await action()
    if (regions) await regions.returnHome(other)
  }
  const denied = async () => {
    const prior = guest.windows
    await guest.expect(guest.interact, 'permission to build here')
    await guest.expect(guest.chest, 'permission to use that')
    assert.equal(guest.windows, prior)
    assert(!guest.helmet)
  }
  // Folia can send positions and announce a join before console commands can
  // address both players. Wait for both login completions before the first probe.
  await until('two clients joined', () => [owner, guest].every(player =>
    player.pos && logged(player.username + '[/127.0.0.1:')))
  if (resize || concurrent) {
    return require(resize ? './folia/resize.cjs' : './folia/concurrent.cjs')({ owner, guest, commands, logged, until, open, restart, regions })
  }
  if (!restart) {
    commands('tp GpLandOwner 100.5 100 100.5', 'tp GpGuestTest 100.5 100 101.5')
    await until('teleports', () => owner.pos.y === 100 && guest.pos.y === 100)
    // The teleport guarantees only the destination chunk. A fill that also touches
    // unloaded neighbors can fail silently and leave both clients floating at Y 100.
    commands('fill 96 99 96 108 99 108 minecraft:stone')
    await until('home floor placed', () => logged(old ? '169 blocks filled' : 'Successfully filled 169 block(s)'))
    commands('setblock 102 100 100 minecraft:chest' + stock,
      'give GpGuestTest iron_helmet 1', 'adjustbonusclaimblocks GpLandOwner 500',
      'summon ' + (old ? 'ArmorStand' : 'minecraft:armor_stand') + ' 100.5 100 102.5 {NoGravity:1b}')
    await until('armor stand visible', () => guest.stand !== undefined)
    if (!regions) {
      // The initial teleport loads the chunks. A player can fall into the
      // floor before the fill command runs, saving an invalid Y on restart.
      owner.pos = guest.pos = undefined
      commands('tp GpLandOwner 100.5 100 100.5', 'tp GpGuestTest 100.5 100 101.5')
      await until('both players on completed floor', () => owner.pos?.y === 100 && guest.pos?.y === 100)
    }
    if (regions) await regions.verify(true)
    if (volumes) {
      await owner.expect('/3dc', '3D basic claims mode active')
      await owner.expect('/claim create 11 11 5', 'Claim created!')
      await guest.expect('/claim create 5 5 5', 'overlap')
      commands('fill 98 104 98 102 104 102 minecraft:stone', 'tp GpGuestTest 100.5 105 101.5')
      await until('standing above the first owner', () => guest.pos?.y === 105)
      await guest.expect('/claim create 5 5 5', 'Claim created!')
      await guest.expect('/claimslist', '75 blocks')
      commands('tp GpGuestTest 100.5 100 101.5')
      await until('returned to the lower claim', () => guest.pos?.y === 100)
    } else {
      await owner.expect('/claim create 5', 'Claim created!')
    }
    await apart(owner, denied)
    await apart(guest, () => owner.expect('/containertrust GpGuestTest', 'permission to access containers'))
    await apart(owner, async () => {
      guest.interact() // A repeated denial may be rate limited. Confirm the stand stays empty.
      await open()
      assert(!guest.helmet)
    })
    await apart(guest, () => owner.expect('/trust GpGuestTest', 'permission to build in this claim'))
    await apart(owner, async () => {
      guest.interact()
      await until('build trust permits equipping stand', () => guest.helmet)
    })
    await until('owner sees equipped stand', () => owner.helmet)
    if (regions) await regions.leave(guest)
  } else {
    if (regions) await regions.resume()
    await until('helmet persisted', () => guest.helmet && owner.helmet)
    await open()
    guest.interact()
    await until('persisted trust permits removing helmet', () => !guest.helmet && !owner.helmet)
    if (!regions) {
      const items = await inspectChest(guest)
      assert.deepEqual(items.slice(0, 2).map(diamonds), [3, 5])
      shiftClick(0)
      await until('trusted guest took first stack', () => old
        ? guest.menu.transaction?.accepted : diamonds(guest.menu.items[0]) === 0)
    }
    await apart(guest, () => owner.expect('/untrust GpGuestTest', 'Revoked'))
    if (!regions) {
      shiftClick(1)
      closeChest(guest)
      // The next denied interaction also confirms the preceding click was processed.
    }
    await apart(owner, denied)
    if (!regions) {
      assert.deepEqual((await inspectChest(owner)).slice(0, 2).map(diamonds), [0, 5])
      closeChest(owner)
      // Order the console give after the server handles the chest close.
      await owner.expect('/claimslist', '600 total')
    }
    commands('give GpLandOwner golden_shovel 1')
    await until('golden shovel delivered', () => owner.held === (old ? 284 : 927))
    await owner.expect('/extendclaim 2', '457 available claim blocks')
    commands('clear GpLandOwner', 'give GpLandOwner stick 1')
    await until('stick delivered', () => owner.held === (old ? 280 : 946))
    await owner.expect(owner.chest, 'claimed by GpLandOwner')
    await owner.expect('/abandonclaim', '600 available claim blocks')
    if (volumes) await guest.expect('/claimslist', '75 blocks')
    if (regions) await open()
    else {
      const items = await inspectChest(guest)
      assert.equal(items.slice(27).reduce((total, item) => total + diamonds(item), 0), 3)
      closeChest(guest)
      console.log('PASS open chest revocation preserved both item counts')
    }
  }
}

async function run(port, restart) {
  const file = join(dir, restart ? 'restart.log' : 'initial.log')
  child = spawn(resolve(java), ['-XX:ActiveProcessorCount=3', '-Xmx1200M', '-Dterminal.jline=false',
    '-Dterminal.ansi=false', '-jar', resolve(server), 'nogui'], { cwd: dir })
  child.on('error', fail)
  child.stdin.on('error', fail)
  let log = ''
  for (const stream of [child.stdout, child.stderr]) stream.on('data', data => {
    log += data
    fs.appendFileSync(file, data)
  })
  const clients = []
  try {
    await until('dedicated server ready', () => log.includes('Done ('), 180000)
    assert(log.includes('Starting Minecraft server on ' + host + ':' + port))
    assert(log.includes('Claims Loaded: ' + (restart ? (volumes ? 2 : 1) : 0)))
    clients.push(connect('GpLandOwner', port))
    clients.push(connect('GpGuestTest', port))
    await exercise(...clients, restart, line => log.includes(line))
  } finally {
    for (const client of clients) {
      client.closing = true
      client.end()
    }
    if (child.pid && child.exitCode === null && !child.signalCode) {
      const kill = setTimeout(() => child.kill('SIGKILL'), 30000)
      child.stdin.write('stop\n')
      try { await once(child, 'close') } finally { clearTimeout(kill) }
    }
  }
  if (failure) throw failure
  assert.equal(child.exitCode, 0)
  assert(!/NoSuch(Method|Field)Error|NoClassDefFoundError|Could not pass event|\bERROR\]/.test(log), 'See ' + file)
}

async function main() {
  const socket = net.createServer().listen(0, host)
  await once(socket, 'listening')
  const { port } = socket.address()
  socket.close()
  const properties = ['server-ip=' + host, 'server-port=' + port, 'online-mode=false', 'enforce-secure-profile=false',
    'spawn-protection=0', 'allow-nether=false', 'view-distance=3', 'simulation-distance=3', 'level-type=flat',
    'level-seed=1337442', 'generate-structures=false', 'difficulty=peaceful', 'spawn-animals=false']
  if (!old) properties.push('generator-settings={"layers":[{"block":"minecraft:stone","height":4}],"biome":"minecraft:plains"}')
  fs.writeFileSync(join(dir, 'server.properties'), properties.join('\n') + '\n')
  await run(port, false)
  await run(port, true)
  console.log('PASS Bukkit ' + version + (volumes ? ' player volumes' : resize ? ' Folia concurrent resizes' : concurrent ? ' Folia concurrent claims' : folia ? ' Folia regions' : ''))
}

main().catch(error => { console.error(error); process.exitCode = 1 })
