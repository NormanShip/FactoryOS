import test from 'node:test'
import assert from 'node:assert/strict'
import { actions, buildCommand } from '../src/operations.js'
import { prepareRequest, sendRequest } from '../src/session.js'

test('治理建单始终经过审批，单据绑定仓库，编号不能夹带命令', () => {
  const values = { id: 'P', code: 'WOOD', warehouse: 'EAST', pieces: 30, controlled: false }
  const purchase = { kind: 'purchase' }
  assert.equal(buildCommand(purchase, values, true), 'purchase create P WOOD 30 at EAST')
  assert.equal(buildCommand(purchase, values, false), 'purchase create P WOOD 30 controlled at EAST')
  assert.equal(buildCommand(purchase, { ...values, id: 'P WOOD 1' }, true), '')
  assert.equal(buildCommand(purchase, { ...values, pieces: 2147483648 }, false), '')
  assert.equal(buildCommand({ kind: 'transfer' }, { ...values, from:'MAIN', to:'MAIN' }), '')
  assert.equal(buildCommand({ kind: 'safety' }, { ...values, pieces:0 }), 'stock safety WOOD 0 at EAST')
})

test('保留任务所有者的动作，查看者没有写入入口', () => {
  assert.deepEqual(actions('production', 'RESERVED', 'OPERATOR'), ['issue'])
  assert.deepEqual(actions('production', 'RESERVED', 'MANAGER'), ['issue','release','cancel'])
  assert.deepEqual(actions('purchase', 'APPROVED', 'VIEWER'), [])
  assert.deepEqual(actions('production', 'ISSUED', 'OPERATOR'), ['pass','fail'])
  assert.deepEqual(actions('production', 'COMPLETED', 'MANAGER'), [])
  assert.equal(buildCommand({ type:'production', action:'fail', document:{ id:'T',status:'ISSUED' } }), 'production quality T FAIL')
})

test('只有可靠模式发送请求键，原键重试保存原命令', async t => {
  for (const mode of ['memory','file','mysql']) assert.equal(prepareRequest(mode,'test').key,undefined)
  for (const mode of ['reliable-mysql','governed-mysql']) assert.ok(prepareRequest(mode,'test').key)
  const intent = prepareRequest('reliable-mysql','production issue A')
  const sent = []
  t.mock.method(globalThis, 'fetch', async (_,options) => {
    sent.push([options.body, options.headers['Idempotency-Key']])
    if (sent.length === 1) throw new Error()
    return Response.json({ result:'OK production A ISSUED',code:null,message:null })
  })
  await assert.rejects(sendRequest(intent), { uncertain:true })
  assert.equal(await sendRequest(intent), 'OK production A ISSUED')
  assert.deepEqual(sent[1], sent[0])
  assert.notEqual(intent.key, prepareRequest('reliable-mysql', intent.text).key)
})
