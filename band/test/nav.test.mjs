import test from 'node:test'
import assert from 'node:assert/strict'
import { arrowSrc, vibCount, fmtDist, fmtTime, parseMessage, describeRaw } from '../src/common/nav.js'

const U = { m: 'm', km: 'km', h: 'h', min: 'min' }

test('arrow images', () => {
  assert.equal(arrowSrc('left'), '/common/arrows/left.png')
  assert.equal(arrowSrc('ramp_right'), '/common/arrows/slight_right.png')
  assert.equal(arrowSrc('bogus'), '/common/arrows/straight.png')
  assert.equal(arrowSrc(undefined), '/common/arrows/straight.png')
})

test('distance', () => {
  assert.equal(fmtDist(184, U), '180 m')
  assert.equal(fmtDist(1240, U), '1.2 km')
  assert.equal(fmtDist(12400, U), '12 km')
  assert.equal(fmtDist(undefined, U), '')
})

test('time', () => {
  assert.equal(fmtTime(780, U), '13 min')
  assert.equal(fmtTime(3900, U), '1 h 05 min')
  assert.equal(fmtTime(-1, U), '')
})

test('messages', () => {
  assert.equal(parseMessage('{"v":1,"type":"nav","dist":5}').dist, 5)
  assert.equal(parseMessage('{"v":2,"type":"nav"}').type, 'too_new')
  assert.equal(parseMessage('{"v":1,"type":"hello"}'), null)
  assert.equal(parseMessage('not json'), null)
  assert.equal(vibCount('cam2'), 4)
  assert.equal(vibCount(undefined), 0)
})

test('messages as bytes, as Gadgetbridge may deliver them', () => {
  const json = '{"v":1,"type":"nav","street":"Đường Láng ✓","dist":5}'
  const bytes = new TextEncoder().encode(json)
  assert.equal(parseMessage(bytes).street, 'Đường Láng ✓')
  assert.equal(parseMessage(bytes.buffer).dist, 5)
  assert.equal(parseMessage(Array.from(bytes)).type, 'nav')
  assert.equal(parseMessage({ data: json }).dist, 5)
  assert.equal(parseMessage({ data: { v: 1, type: 'end' } }).type, 'end')
  assert.equal(parseMessage({ v: 1, type: 'end' }).type, 'end')
  assert.equal(parseMessage(new Uint8Array([1, 2, 3])), null)
  assert.match(describeRaw(new Uint8Array([123])), /^Uint8Array /)
})
