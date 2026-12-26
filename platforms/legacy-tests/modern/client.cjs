// A vanilla client with no mods. The server must answer the command, not just send a login packet.
const protocol = require('minecraft-protocol')
const [version, port, phase] = process.argv.slice(2)
// minecraft-data falls back to a different protocol for these patch releases.
// Request the matching wire format. 1.14.2 uses the 1.14.1 play packets exercised here.
const codec = { '1.14.2': '1.14.1', '1.19.1': '1.19.2', '1.21.2': '1.21.3', '1.21.7': '1.21.8' }
const options = {
  host: '127.0.0.1', port: Number(port), username: 'LegacyQA', auth: 'offline', version: codec[version] || version
}
const client = protocol.createClient(options)
if (version === '1.14.2') options.protocolVersion = 485
const timeout = setTimeout(() => {
  console.error('No verified response during ' + phase)
  process.exit(1)
}, 30000)
let joined = false
client.on('error', error => { console.error(error); process.exit(1) })
client.on('ping', packet => client.write('pong', packet))
client.on('position', packet => {
  client.write('teleport_confirm', { teleportId: packet.teleportId })
  if (joined) return
  joined = true
  setTimeout(() => client.chat(phase === 'create' ? '/claim create 5' : '/claimslist'), 500)
})
client.on('chat', packet => verify(packet.message))
client.on('systemChat', verify)
function verify(message) {
  const text = JSON.stringify(message.formattedMessage || message)
  console.log(text)
  if (!joined || !(phase === 'create' ? /claim created/i : /879 blocks/i).test(text)) return
  clearTimeout(timeout)
  client.end()
  console.log('Verified ' + phase)
}
