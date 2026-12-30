<script setup>
import { computed, ref, watch, onUnmounted } from 'vue'
import { History, ChevronDown } from '@lucide/vue'
import { categories, historyPage } from './history.js'

const props = defineProps({ mode:String, activity:Array, token:String, snapshot:Object })
const emit = defineEmits(['expired'])
const server = computed(() => props.mode.includes('mysql'))
const kind = ref('MATERIAL_ADD')
const page = ref({ entries:[], nextAfter:null })
const cursors = ref(['0'])
const busy = ref(false), error = ref('')
let version = 0
async function load(path) {
  if (!server.value) return
  const id = ++version
  busy.value = true
  error.value = ''
  try {
    const result = await historyPage(kind.value, path.at(-1), props.token)
    if (id !== version) return
    page.value = result
    cursors.value = path
  } catch (e) {
    if (id !== version) return
    if (e.status === 401) emit('expired')
    else error.value = '读取历史失败，请检查服务状态后刷新。'
  } finally {
    if (id === version) busy.value = false
  }
}
watch([kind, () => props.snapshot], () => {
  page.value = { entries:[], nextAfter:null }
  cursors.value = ['0']
  load(['0'])
}, { immediate:true })
onUnmounted(() => { version++ })
</script>

<template>
  <section class="panel listing">
    <div class="toolbar row spread">
      <h2>{{ server ? '已提交的变更' : mode==='tour' ? '任务回放记录' : '当前页面的操作' }}</h2>
      <label v-if="server" class="input-wrap">
        <select aria-label="变更类型" v-model="kind">
          <option v-for="(name,value) in categories" :key="value" :value="value">{{ name }}</option>
        </select><ChevronDown/>
      </label>
    </div>
    <div v-if="error" role="alert" class="notice">{{ error }}</div>
    <div v-if="busy" class="empty">正在读取历史…</div>
    <div v-else-if="!(server ? page.entries : activity).length && !error" class="empty">
      <History/>{{ server ? '没有这类变更' : mode==='tour' ? '点击顶部步骤查看每次确认的命令' : '还没有在此页面提交过操作' }}
    </div>
    <table v-else-if="!error" class="history">
      <thead><tr><th>{{ server ? '序号' : '时间 / 步骤' }}</th><th>命令</th><th>{{ server ? '变更类型' : '响应' }}</th></tr></thead>
      <tbody>
        <tr v-for="(row,index) in (server ? page.entries : activity)" :key="row.sequence ?? index">
          <td>{{ row.sequence ?? row.time }}</td>
          <td><code>{{ row.command ?? row.text }}</code></td><td>{{ server ? categories[row.kind] : row.result }}</td>
        </tr>
      </tbody>
    </table>
    <div v-if="server" class="footer row spread">
      <span>按序号升序，每页最多 20 条</span>
      <div class="row">
        <button class="btn" :disabled="busy || cursors.length===1" @click="load(cursors.slice(0,-1))">上一页</button>
        {{ cursors.length }}
        <button class="btn" :disabled="busy || !page.nextAfter" @click="load([...cursors,page.nextAfter])">下一页</button>
      </div>
    </div>
    <div v-else class="footer">{{ mode==='tour' ? '由 Java 验证的任务步骤，仅供回放。' : '此模式没有服务端历史页。这里保留本页最近 100 次提交和响应，刷新浏览器后清空。' }}</div>
  </section>
</template>
