import { computed, ref, shallowRef } from 'vue'
import { prepareRequest, sendRequest } from './session.js'
import { problem } from './operations.js'
import { request, RequestError } from './http.js'

export const tour = import.meta.env.MODE === 'tour'
export function useWorkshop() {
  const state = shallowRef(null)
  const frames = shallowRef([])
  const step = ref(0)
  const token = ref('')
  const error = ref(''), auth = ref(false), busy = ref(false), updated = ref('')
  const editor = shallowRef(null), pending = shallowRef(null)
  const rejection = ref(''), message = ref(''), activity = ref([])
  let toast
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
        if (token.value) error.value = '凭据无效，请重新输入。'
        logout()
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
  function open(spec) {
    if (canWork.value && !busy.value && !error.value) editor.value = spec
  }
  function close() {
    editor.value = null
    rejection.value = ''
    pending.value = null
  }
  function record(text, result) {
    activity.value = [{ text, result, time: new Date().toLocaleTimeString('zh-CN', { hour12: false }) },
      ...activity.value.slice(0, 99)]
  }
  async function submit(text) {
    if (!editor.value || busy.value || !canWork.value || (pending.value && !pending.value.key)) return
    const transaction = pending.value ?? prepareRequest(state.value.mode, text)
    busy.value = true
    rejection.value = ''
    try {
      const result = await sendRequest(transaction, token.value)
      record(transaction.text, result)
      close()
      message.value = '操作成功 · ' + result
      clearTimeout(toast)
      toast = setTimeout(() => { message.value = '' }, 3500)
    } catch (failure) {
      if (failure.status === 401) {
        logout()
        error.value = problem(failure)
      } else {
        record(transaction.text, failure.code)
        pending.value = failure.uncertain ? transaction : null
        rejection.value = problem(failure) + '　' + failure.code
      }
      return
    } finally {
      busy.value = false
    }
    // 提交已确认。下面的读取即使失败，也不能再次提交原命令。
    await refresh()
  }
  function dismiss() {
    if (busy.value) return
    const uncertain = !!pending.value
    close()
    if (uncertain) refresh()
  }
  function logout() {
    close()
    activity.value = []
    message.value = ''
    token.value = ''
    auth.value = true
    state.value = null
  }
  return { editor, pending, rejection, message, activity, open, dismiss, submit, state, canWork, canManage, refresh, frames, step, seek, auth, token, error, busy, updated, logout }
}
