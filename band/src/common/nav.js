// Pure helpers for the nav page (no Vela APIs here, so they run under `node --test`).

export const PROTOCOL_VERSION = 1

const ARROW_IMAGE = {
  fork_left: 'slight_left', ramp_left: 'slight_left',
  fork_right: 'slight_right', ramp_right: 'slight_right',
  unknown: 'straight'
}
const IMAGES = ['straight', 'left', 'right', 'slight_left', 'slight_right', 'sharp_left', 'sharp_right',
  'uturn_left', 'uturn_right', 'merge', 'roundabout', 'arrive']

// protocol.md `vib` → number of long vibrations
const VIB_COUNT = { turn1: 1, turn2: 2, cam1: 3, cam2: 4 }

export function arrowSrc(arrow) {
  const name = ARROW_IMAGE[arrow] || (IMAGES.indexOf(arrow) >= 0 ? arrow : 'straight')
  return '/common/arrows/' + name + '.png'
}

export function vibCount(vib) {
  return VIB_COUNT[vib] || 0
}

// u = {m, km}; 850 → "850 m", 1240 → "1.2 km", 12400 → "12 km"
export function fmtDist(m, u) {
  if (typeof m !== 'number' || m < 0) return ''
  if (m < 1000) return Math.round(m / 10) * 10 + ' ' + u.m
  const km = m / 1000
  return (km < 10 ? km.toFixed(1) : String(Math.round(km))) + ' ' + u.km
}

// u = {h, min}; 780 → "13 min", 3900 → "1 h 05 min"
export function fmtTime(s, u) {
  if (typeof s !== 'number' || s < 0) return ''
  const min = Math.round(s / 60)
  if (min < 60) return min + ' ' + u.min
  const rest = min % 60
  return Math.floor(min / 60) + ' ' + u.h + ' ' + (rest < 10 ? '0' : '') + rest + ' ' + u.min
}

// Returns the message object, or null for garbage/unknown types.
// A message from a newer protocol returns {type: 'too_new'}.
export function parseMessage(raw) {
  let msg
  try {
    msg = typeof raw === 'string' ? JSON.parse(raw) : raw
  } catch (e) {
    return null
  }
  if (!msg || typeof msg !== 'object') return null
  if (msg.v > PROTOCOL_VERSION) return { type: 'too_new' }
  if (msg.type !== 'nav' && msg.type !== 'end') return null
  return msg
}
