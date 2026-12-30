import { request, RequestError } from './http.js'

export const categories = {
  MATERIAL_ADD: '新增物料', WAREHOUSE_ADD: '新建仓库', STOCK_SAFETY: '调整安全下限', TRANSFER_POST: '调拨过账',
  PURCHASE_CREATE: '新建采购单', PURCHASE_APPROVE: '批准采购', PURCHASE_RECEIVE: '采购收货', PURCHASE_CANCEL: '取消采购',
  PRODUCTION_CREATE: '新建生产任务', PRODUCTION_APPROVE: '批准生产', PRODUCTION_RESERVE: '原料预留',
  PRODUCTION_RELEASE: '释放预留', PRODUCTION_ISSUE: '生产领料', PRODUCTION_QUALITY: '质检', PRODUCTION_REWORK: '返工',
  PRODUCTION_CANCEL: '取消生产', PRODUCTION_COMPLETE: '生产完工'
}

const sequence = value => typeof value === 'string' && /^[1-9]\d{0,18}$/.test(value)
export async function historyPage(kind, after, token) {
  const query = new URLSearchParams({ kind, after, limit:'20' })
  const page = await request('/history?' + query, { token })
  // BIGINT 在接口中使用十进制字符串。分页时始终原样传回服务端。
  if (!Array.isArray(page?.entries) || !page.entries.every(row =>
    sequence(row.sequence) && row.kind === kind && typeof row.command === 'string') ||
    !(page.nextAfter === null || (sequence(page.nextAfter) && page.entries.at(-1)?.sequence === page.nextAfter))) {
    throw new RequestError('PROTOCOL','历史响应格式不正确，请检查服务版本。')
  }
  return page
}
