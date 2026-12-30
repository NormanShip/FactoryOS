import assert from 'node:assert/strict'
import test from 'node:test'
import { readFileSync } from 'node:fs'
import { categories, historyPage } from '../src/history.js'

test('筛选器列出每个已发布的后端变更类别', () => {
  const source = readFileSync(new URL('../../src/main/java/factoryos/history/CommandKind.java', import.meta.url),'utf8')
  const names = Array.from(source.matchAll(/case "[^"]+" -> ([A-Z_]+);/g), m => m[1])
  assert.deepEqual(Object.keys(categories).sort(),names.sort())
})

test('游标超过 JS 安全整数也必须原样往返', async t => {
  const sequence = '9007199254740993'
  const mock = t.mock.method(globalThis,'fetch', async url => {
    assert.equal(url,'/history?kind=WAREHOUSE_ADD&after='+sequence+'&limit=20')
    return Response.json({entries:[{sequence:'9007199254740995',kind:'WAREHOUSE_ADD',command:'warehouse add EAST'}],
      nextAfter:'9007199254740995'})
  })
  assert.equal((await historyPage('WAREHOUSE_ADD',sequence)).nextAfter,'9007199254740995')
  mock.mock.mockImplementation(async () => Response.json({entries:[],nextAfter:42}))
  await assert.rejects(historyPage('WAREHOUSE_ADD','0'), { code:'PROTOCOL' })
})
