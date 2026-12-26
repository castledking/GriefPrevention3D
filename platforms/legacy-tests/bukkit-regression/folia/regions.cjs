const { execFileSync } = require('node:child_process')
const fs = require('node:fs')
const { delimiter, dirname, join, resolve } = require('node:path')

function installProbe(dir, java, libraries) {
  const bin = dirname(resolve(java))
  const classes = join(dir, 'probe')
  const jars = fs.readdirSync(libraries, { recursive: true })
    .filter(name => name.endsWith('.jar')).map(name => join(libraries, name))
  jars.push(join(dir, 'plugins', 'gp3d.jar'))
  fs.mkdirSync(classes)
  execFileSync(join(bin, 'javac'), ['-proc:none', '-classpath', jars.join(delimiter), '-d', classes,
    join(__dirname, 'RegionProbe.java')], { stdio: 'inherit' })
  execFileSync(join(bin, 'jar'), ['--create', '--file', join(dir, 'plugins', 'RegionProbe.jar'),
    '-C', classes, '.', '-C', __dirname, 'plugin.yml'], { stdio: 'inherit' })
}

function scenario({ owner, guest, restart, commands, logged, until, open }) {
  const remote = 8192
  let sample = 0
  let remoteReady = restart
  const verify = async together => {
    const tag = 'sample-' + (++sample)
    commands('gp3dregions ' + tag)
    await until(tag + (together ? ' shared Folia region' : ' separate Folia regions'), () =>
      [owner, guest].every(player =>
        logged('[RegionProbe] ' + tag + ' ' + player.username + ' self=true other=' + together)))
  }
  const move = async (player, offset) => {
    const x = 100.5 + offset
    const z = (player === guest ? 101.5 : 100.5) + offset
    commands(`tp ${player.username} ${x} 100 ${z}`)
    await until(player.username + ' teleported', () => player.pos.x === x && player.pos.z === z)
    await verify(offset === 0)
  }
  const leave = async player => {
    await move(player, remote)
    player.stand = player.helmet = undefined // Require a fresh entity spawn on return.
    if (!remoteReady) {
      const x = 102 + remote
      const z = 100 + remote
      commands(`fill ${x - 4} 99 ${z - 4} ${x + 4} 99 ${z + 4} minecraft:stone`,
        `setblock ${x} 100 ${z} minecraft:chest`)
      await until('remote chest ready', () => logged(`Changed the block at ${x}, 100, ${z}`))
      remoteReady = true
    }
    await open(player, remote)
  }
  const returnHome = async player => {
    await move(player, 0)
    await until(player.username + ' sees armor stand again', () => player.stand !== undefined)
  }
  const resume = async () => {
    await verify(false)
    await open(guest, remote)
    await returnHome(guest)
  }
  return { verify, leave, returnHome, resume }
}

module.exports = { installProbe, scenario }
