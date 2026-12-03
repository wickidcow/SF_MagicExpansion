'use strict'
const { createRequire } = require('node:module')
const path = require('node:path')
const readline = require('node:readline')
const [portText, version, dependencies] = process.argv.slice(2)
const port = Number(portText)
if (!Number.isInteger(port) || port < 1024 || port > 65535) throw new Error('Invalid disposable port')
if (!['1.21.11', '26.1'].includes(version)) throw new Error('Unreviewed wire protocol')
const load = createRequire(path.resolve(dependencies, 'package.json'))
if (load('minecraft-protocol/package.json').version !== '1.68.0') throw new Error('Unexpected protocol dependency')
const protocol = load('minecraft-protocol')
let client
let sequence = 0
let yaw = 0
let pitch = 12
let failed = false
const closing = new Set()

function connect () {
  client = protocol.createClient({ host: '127.0.0.1', port, username: 'WaterCloudProbe',
    auth: 'offline', version, disableChatSigning: true,
    clientSettings: { viewDistance: 2, enableServerListing: false } })
  const owned = client
  let loaded = false
  owned.on('login', () => console.log('WATER_CLOUD_CLIENT_LOGIN'))
  owned.on('respawn', () => { loaded = false })
  owned.on('position', packet => {
    owned.write('teleport_confirm', { teleportId: packet.teleportId })
    if (!loaded) {
      loaded = true
      owned.write('player_loaded', {})
      console.log('WATER_CLOUD_CLIENT_LOADED')
    }
  })
  owned.on('chunk_batch_finished', () => owned.write('chunk_batch_received', { chunksPerTick: 10 }))
  owned.on('system_chat', packet => console.log('WATER_CLOUD_CLIENT_MESSAGE', JSON.stringify(packet)))
  const ticking = setInterval(() => {
    if (loaded && owned.state === protocol.states.PLAY && !closing.has(owned)) owned.write('tick_end', {})
  }, 50)
  owned.on('error', error => { failed = true; console.error(error) })
  owned.on('kick_disconnect', packet => { failed = true; console.error('Kicked:', JSON.stringify(packet)) })
  owned.on('end', reason => {
    clearInterval(ticking)
    if (!closing.has(owned)) { failed = true; console.error('Unexpected disconnect:', reason) }
    console.log('WATER_CLOUD_CLIENT_END')
  })
}

function close () { if (client && !closing.has(client)) { closing.add(client); client.end('Disposable fixture complete') } }
function look (nextYaw, nextPitch = pitch) {
  yaw = nextYaw; pitch = nextPitch
  client.write('look', { yaw, pitch, flags: { onGround: true, hasHorizontalCollision: false } })
}

const input = readline.createInterface({ input: process.stdin })
input.on('line', line => {
  try {
    const command = JSON.parse(line)
    console.log('WATER_CLOUD_CLIENT_ACTION', command.action)
    switch (command.action) {
      case 'connect': connect(); break
      case 'look': look(command.yaw, command.pitch); break
      case 'use':
        if (command.yaw !== undefined) look(command.yaw, command.pitch)
        client.write('use_item', { hand: 0, sequence: ++sequence, rotation: { x: yaw, y: pitch } })
        break
      case 'slot': client.write('held_item_slot', { slotId: command.slot }); break
      case 'respawn': client.write('client_command', { actionId: 'perform_respawn' }); break
      case 'disconnect': close(); break
      case 'stop': close(); setTimeout(() => process.exit(failed ? 1 : 0), 500); break
      default: throw new Error('Unknown client action')
    }
  } catch (error) { failed = true; console.error(error); close(); process.exitCode = 1 }
})
input.on('close', () => { close(); setTimeout(() => process.exit(failed ? 1 : 0), 500) })
console.log('WATER_CLOUD_CLIENT_READY')
