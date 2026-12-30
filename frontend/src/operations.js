// 按服务端状态安排可见的动作。动作是否真正允许由 Java 在提交时判定。
const manage = new Set(['approve', 'cancel', 'reserve', 'release'])
const routes = {
  purchase: { OPEN: ['receive'], DRAFT: ['approve','cancel'], APPROVED: ['receive','cancel'] },
  production: {
    OPEN: ['complete'], DRAFT: ['approve','cancel'], APPROVED: ['reserve','issue','cancel'],
    RESERVED: ['issue','release','cancel'], ISSUED: ['pass','fail'],
    QUALITY_FAILED: ['rework'], QUALITY_PASSED: ['complete']
  }
}
export const labels = {
  material: '新增物料', warehouse: '新建仓库', safety: '设置安全下限', purchase: '新建采购单',
  production: '新建生产任务', transfer: '新建调拨单', receive: '收货', approve: '批准', cancel: '取消单据',
  reserve: '预留', release: '释放', issue: '领料', pass: '质检通过', fail: '质检不通过',
  rework: '返工', complete: '完工'
}
export const notes = {
  material: '物料定义在全厂共享。每个仓库单独核算余额。',
  warehouse: '新仓立即可使用全厂物料目录，初始库存为零。',
  safety: '安全下限只影响新的分配，原来已确认的预留继续有效。',
  purchase: '指定收货仓库，建单后不能临时换仓。',
  production: '原料领用和成品入库使用同一个仓库。',
  transfer: '一次过账完成两仓实物移动。已预留的原料不能调走。',
  approve: '批准本身不会收货、预留或领料。',
  cancel: '取消后不能恢复。任务已有的预留会同时释放。',
  reserve: '为这张任务单锁定原料，实物仍在仓内。',
  release: '释放预留后，其他任务可以使用这批原料。',
  receive: '确认实物已到达指定仓库。收货后不能取消单据。',
  issue: '领料会立即扣除原料并核销预留。领料后不能取消任务。',
  pass: '整批记录为合格，完工时才会增加成品。',
  fail: '整批记录为不合格，后续需要返工和重新质检。',
  rework: '进入待质检状态，已领原料不会重复扣减。',
  complete: '确认完工后成品入库，简化流程同时扣除原料。'
}
export function actions(type, status, role) {
  return (routes[type]?.[status] ?? []).filter(action =>
    role === 'MANAGER' || role === 'LOCAL_TEACHING' || (role === 'OPERATOR' && !manage.has(action)))
}

const identifier = value => /^[A-Z][A-Z0-9-]{0,39}$/.test(value ?? '')
const quantity = (value, min = 1) => /^\d+$/.test(value) && Number(value) >= min && Number(value) <= 2147483647
export function buildCommand(spec, v, local) {
  const { kind, type, action, document } = spec
  if (action) {
    if (!identifier(document.id) || !actions(type, document.status, 'LOCAL_TEACHING').includes(action)) return ''
    if (action === 'pass' || action === 'fail') return `production quality ${document.id} ${action.toUpperCase()}`
    return `${type} ${action} ${document.id}`
  }
  if (kind === 'safety') {
    return identifier(v.code) && identifier(v.warehouse) && quantity(v.pieces, 0)
      ? `stock safety ${v.code} ${Number(v.pieces)} at ${v.warehouse}` : ''
  }
  if (!identifier(v.id)) return ''
  if (kind === 'warehouse') return `warehouse add ${v.id}`
  if (kind === 'material') return ['RAW','PRODUCT'].includes(v.kind) ? `material add ${v.id} ${v.kind}` : ''
  if (!identifier(v.code) || !quantity(v.pieces)) return ''
  if (kind === 'transfer') {
    return identifier(v.from) && identifier(v.to) && v.from !== v.to
      ? `transfer post ${v.id} ${v.code} ${v.from} ${v.to} ${Number(v.pieces)}` : ''
  }
  if (!identifier(v.warehouse)) return ''
  const suffix = (local && !v.controlled ? '' : ' controlled') + ' at ' + v.warehouse
  if (kind === 'purchase') return `purchase create ${v.id} ${v.code} ${Number(v.pieces)}` + suffix
  if (kind === 'production' && identifier(v.product) && quantity(v.perProduct)) {
    return `production create ${v.id} ${v.product} ${v.code} ${Number(v.pieces)} ${Number(v.perProduct)}` + suffix
  }
  return ''
}

export function problem(error) {
  return ({
    DUPLICATE_ID: '编号已存在，请核对原单或更换编号。',
    INVALID_INPUT: '命令格式不正确，请检查编号和件数。',
    NOT_FOUND: '找不到对应的物料、仓库或单据，请刷新核对。',
    WRONG_KIND: '物料类型与操作不匹配。',
    FORBIDDEN: '当前身份无权执行此操作。',
    UNAUTHENTICATED: '凭据失效，请重新连接工厂。',
    STATE_CONFLICT: '单据状态或请求键冲突，请刷新核对。',
    INSUFFICIENT_STOCK: '可分配库存不足，请检查所在仓库的安全下限与预留。',
    QUANTITY_OVERFLOW: '操作后件数超出范围，请核对数量。'
  })[error.code] ?? '未能确认操作结果，请检查连接和最新单据。'
}
