// 快照中不含从未使用的余额。可分配量由服务端提供，尤其不能把不同仓库的安全下限相互抵销。
export function inventory(snapshot) {
  const index = new Map(snapshot.warehouses.map(id => [id, new Map()]))
  for (const p of snapshot.positions) index.get(p.warehouse).set(p.code, p)
  const items = snapshot.materials.map(material => {
    const local = snapshot.warehouses.map(warehouse => {
      const balance = index.get(warehouse).get(material.code)
      return balance ?? { warehouse, code: material.code, onHand: 0, safety: 0, reserved: 0, free: 0 }
    })
    return { ...material, local, ...summary(local) }
  })
  const warehouses = snapshot.warehouses.map(id => ({ id, ...summary([...index.get(id).values()]) }))
  return { items, warehouses }
}

export function summary(rows) {
  const sum = { onHand: 0, free: 0, reserved: 0, safety: 0, low: false }
  for (const row of rows) {
    for (const field of ['onHand', 'free', 'reserved', 'safety']) sum[field] += row[field]
    if (row.onHand < row.safety) sum.low = true
  }
  return sum
}

export const qty = n => n.toLocaleString('zh-CN')
export function warehouseName(id) {
  return ({ MAIN: '主仓', EAST: '东仓', WEST: '西仓' })[id] ?? id
}
export const names = {
  'WOOD-BOARD': '原木板', WOOD: '木板', STEEL: '钢材', SCREW: '螺丝', PAINT: '油漆',
  SHELF: '货架', DESK: '工作台', PACKING: '包装箱', STOOL: '木凳'
}
export const materialName = code => names[code] ?? code
export const statuses = {
  OPEN: '待执行', DRAFT: '待审批', APPROVED: '已批准', RESERVED: '已预留', ISSUED: '待质检',
  QUALITY_FAILED: '质检未过', QUALITY_PASSED: '质检通过', COMPLETED: '已完工', CANCELLED: '已取消',
  RECEIVED: '已收货', POSTED: '已过账'
}
export const modes = {
  memory: '内存工厂', file: '文件工厂', mysql: 'MySQL 工厂',
  'reliable-mysql': '可靠工厂', 'governed-mysql': '治理工厂'
}
export const roles = { LOCAL_TEACHING: '本地教学', VIEWER: '查看者', OPERATOR: '操作员', MANAGER: '经理' }
