import assert from 'node:assert/strict'
import test from 'node:test'
import { command } from '../src/http.js'

test('只把命令放进 JSON，认证和请求键进入各自的请求头', async t => {
  t.mock.method(globalThis, 'fetch', async (path, options) => {
    assert.equal(path, '/commands')
    assert.equal(options.method, 'POST')
    assert.equal(options.headers.Authorization, 'Bearer demo')
    assert.equal(options.headers['Idempotency-Key'], 'K-1')
    assert.equal(options.mode, 'same-origin')
    assert.deepEqual(JSON.parse(options.body), { command: 'stock WOOD' })
    return Response.json({ result: 'STOCK WOOD 2', code: null, message: null })
  })
  assert.equal(await command('stock WOOD', { token: 'demo', key: 'K-1' }), 'STOCK WOOD 2')
})

test('明确拒绝与结果未知要分别处理，禁止隐式重试', async t => {
  const fetch = t.mock.method(globalThis, 'fetch', async () => {
    throw new Error('offline')
  })
  await assert.rejects(command('purchase receive P'), { code: 'NETWORK', uncertain: true })
  fetch.mock.mockImplementation(async () => Response.json({ code: 'STATE_CONFLICT', message: 'refused' }, { status: 409 }))
  await assert.rejects(command('purchase receive P'), { code: 'STATE_CONFLICT', uncertain: false })
  fetch.mock.mockImplementation(async () => Response.json({}))
  await assert.rejects(command('purchase receive P'), { code: 'PROTOCOL', uncertain: true })
  assert.equal(fetch.mock.callCount(), 3)
})
