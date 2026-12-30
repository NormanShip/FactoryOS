import test from 'node:test'
import assert from 'node:assert/strict'
import { inventory } from '../src/stock.js'

test('各仓独立核算，汇总保留缺料提醒，未发生收发的仓库余额为零', () => {
  const { items, warehouses } = inventory({
    materials: [{ code: 'WOOD', kind: 'RAW' }], warehouses: ['MAIN', 'EAST', 'WEST'],
    positions: [
      { code: 'WOOD', warehouse: 'MAIN', onHand: 4, safety: 8, free: 0, reserved: 0 },
      { code: 'WOOD', warehouse: 'EAST', onHand: 6, safety: 1, free: 2, reserved: 3 }
    ]
  })
  assert.equal(items[0].onHand, 10)
  assert.equal(items[0].free, 2)
  assert.equal(items[0].low, true)
  assert.equal(warehouses[2].free, 0)
  assert.equal(items[0].local[2].onHand, 0)
})
