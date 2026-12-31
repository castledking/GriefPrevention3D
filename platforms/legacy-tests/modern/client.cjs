// A vanilla client with no mods. The server must answer the command, not just send a login packet.
const protocol = require('minecraft-protocol')
const [version, port, phase, mode] = process.argv.slice(2)
const commands = phase === 'create' ? [['/claim create 5', /claim created/i]] : [['/claimslist', /879 blocks/i]]
if (mode === '--player-3d') {
  commands.length = 0
  if (phase === 'create') {
    commands.push(['/claim mode basic3d', /3d basic claims mode active/i],
      ['/3dc', /3d basic claims mode active/i], ['/claim create 5 5 4', /at least 5 blocks/i],
      ['/claim create 5 5 5', /claim created/i], ['/claimslist', /975 blocks/i])
  } else {
    commands.push(['/claimslist', /975 blocks/i], ['/claim create 10 10', /overlap/i],
      ['/abandonclaim', /1000 available/i], ['/claim create 12 10', /claim created/i], ['/claimslist', /880 blocks/i])
  }
}
if (mode === '--claim-kit') {
  if (phase === 'create') commands.push(['/claimkit', /you received your claim kit/i])
  commands.push(['/claim kit', /you can claim another kit in /i])
}
// minecraft-data falls back to a different protocol for these patch releases.
// Request the matching wire format. 1.14.2 uses the 1.14.1 play packets exercised here.
const codec = { '1.14.2': '1.14.1', '1.19.1': '1.19.2', '1.21.2': '1.21.3', '1.21.7': '1.21.8' }
const options = {
  host: '127.0.0.1', port: Number(port), username: 'LegacyQA', auth: 'offline', version: codec[version] || version
}
const checkRecipes = ['1.20.5', '1.20.6', '1.21', '1.21.1'].includes(version)
if (checkRecipes) {
  // In protocols 766 and 767, minecraft-data 3.120.0 includes a stale banner
  // serializer. It decodes the decorated pot (22) as a smithing trim. Correct
  // the table in this one-client process before minecraft-protocol compiles it.
  const types = require('minecraft-data')(version).protocol.play.toClient.types
  const recipe = types.packet_declare_recipes[1][0].type[1].type
  const ids = recipe[1].find(field => field.name === 'type').type[1].mappings
  if (ids[11] === 'minecraft:crafting_special_banneraddpattern' && ids[23] === 'minecraft:crafting_decorated_pot') {
    for (let i = 11; i < 23; i++) ids[i] = ids[i + 1]
    delete ids[23]
  }
}
const client = protocol.createClient(options)
if (version === '1.14.2') options.protocolVersion = 485
const timeout = setTimeout(() => {
  console.error('No verified response during ' + phase)
  process.exit(1)
}, 30000)
let joined = false
let recipesVerified = !checkRecipes
if (checkRecipes) client.on('packet', (packet, meta, buffer, fullBuffer) => {
  if (meta.name !== 'declare_recipes') return
  if (meta.size !== fullBuffer.length || !packet.recipes.some(recipe =>
    recipe.name === 'minecraft:decorated_pot' && recipe.type === 'minecraft:crafting_decorated_pot')) {
    throw new Error('Incomplete or incorrectly decoded recipe list')
  }
  recipesVerified = true
  console.log('Verified ' + packet.recipes.length + ' recipes in ' + meta.size + ' bytes')
})
client.on('error', error => { console.error(error); process.exit(1) })
client.on('ping', packet => client.write('pong', packet))
client.on('position', packet => {
  client.write('teleport_confirm', { teleportId: packet.teleportId })
  if (joined) return
  joined = true
  setTimeout(() => client.chat(commands[0][0]), 500)
})
client.on('chat', packet => verify(packet.message))
client.on('systemChat', verify)
function verify(message) {
  const text = JSON.stringify(message.formattedMessage || message)
  console.log(text)
  if (!joined || !commands.length || !commands[0][1].test(text)) return
  commands.shift()
  if (commands.length) {
    client.chat(commands[0][0])
    return
  }
  if (!recipesVerified) throw new Error('Missing decoded recipe list during ' + phase)
  clearTimeout(timeout)
  client.end()
  console.log('Verified ' + phase)
}
