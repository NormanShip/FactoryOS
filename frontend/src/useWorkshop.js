import { computed, ref, shallowRef } from 'vue'
import { request, RequestError } from './http.js'

export const tour = import.meta.env.MODE === 'tour'
export function useWorkshop() {
  const state = shallowRef(null)
  const frames = shallowRef([])
  const step = ref(0)
  const token = ref('')
  const error = ref(''), auth = ref(false), busy = ref(false), updated = ref('')
  const canWork = computed(() => !tour && ['LOCAL_TEACHING','OPERATOR','MANAGER'].includes(state.value?.role))
  const canManage = computed(() => canWork.value && state.value.role !== 'OPERATOR')
  async function refresh() {
    if (busy.value) return
    busy.value = true
    error.value = ''
    try {
      if (tour) {
        frames.value = (await import('../../fixtures/workshop-tour.json')).default
        seek(0)
      } else {
        const data = await request('/workbench', { token: token.value })
        if (!data?.snapshot?.warehouses?.includes('MAIN')) throw new RequestError('PROTOCOL', '工作台数据格式不正确。')
        state.value = data
        updated.value = new Date().toLocaleTimeString('zh-CN', { hour12: false })
      }
      auth.value = false
    } catch (e) {
      if (e.status === 401) {
        auth.value = true
        state.value = null
        if (token.value) error.value = '凭据无效，请重新输入。'
        token.value = ''
      } else {
        error.value = '暂时无法读取工厂数据，请检查 Spring Boot 服务后刷新。'
      }
    } finally {
      busy.value = false
    }
  }
  function seek(index) {
    step.value = index
    state.value = { mode: 'tour', role: 'VIEWER', snapshot: frames.value[index].snapshot }
  }
  function logout() {
    token.value = ''
    auth.value = true
    state.value = null
  }
  return { state, canWork, canManage, refresh, frames, step, seek, auth, token, error, busy, updated, logout }
}
