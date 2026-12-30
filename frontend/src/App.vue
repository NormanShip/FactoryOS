<script setup>
import { onMounted, onUnmounted, ref, computed } from 'vue'
import { History, Plus, Warehouse, ShoppingCart, Factory, ArrowLeftRight, CircleCheck, LayoutGrid, RefreshCw, ChevronDown, Sun, Moon, BookOpen, Terminal, LogOut, LockKeyhole, HardHat, CircleAlert } from '@lucide/vue'
import { useWorkshop, tour } from './useWorkshop.js'
import { roles, modes } from './stock.js'
import { labels } from './operations.js'
import HistoryPanel from './History.vue'
import Documents from './Documents.vue'
import Operation from './Operation.vue'
import Inventory from './Inventory.vue'
import logo from './logo.svg'

const { editor, pending, rejection, message, activity, open, dismiss, submit, canWork, canManage, state, refresh, frames, step, seek, auth, token, error, busy, updated, logout } = useWorkshop()
const dark = ref(window.matchMedia('(prefers-color-scheme: dark)').matches)
const menu = ref(null)
const steps = ['已批准','预留原料','领料','质检通过','完工']
const explanations = [
  '东仓有 80 块木板。批准生产 12 件木凳后，库存会变吗？',
  '预留 24 块木板，东仓仍有 80 块实物，可分配量降到 56 块。',
  '领料核销预留。东仓木板实物剩 56 块，木凳还未入库。',
  '整批质检通过。查看生产任务，确认 T-104 已可完工。',
  '东仓新增 12 件木凳。完工没有再次扣除原料。'
]
const tabs = [
  ['stock','库存总览',LayoutGrid], ['purchase','采购订单',ShoppingCart],
  ['production','生产任务',Factory], ['transfer','库存调拨',ArrowLeftRight], ['history','操作记录',History]
]
const route = ref(location.hash.slice(1))
const tab = computed(() => tabs.find(t => t[0] === route.value) ?? tabs[0])
const page = computed(() => tab.value[0])
const kind = computed(() => page.value === 'stock' ? 'material' : page.value)
const rows = computed(() => state.value.snapshot[page.value + 's'] ?? [])
const feed = computed(() => tour
  ? frames.value.slice(1,step.value+1).map((frame, i) => ({ time:steps[i+1], text:frame.command, result:frame.result }))
  : activity.value)
const summary = computed(() => page.value === 'history'
  ? (state.value.mode.includes('mysql') ? '按变更类型查询' : feed.value.length + ' 条记录')
  : page.value === 'stock'
  ? state.value.snapshot.warehouses.length + ' 个仓库　·　' + state.value.snapshot.materials.length + ' 种物料'
  : rows.value.length + ' 条记录')
function navigate() {
  route.value = location.hash.slice(1)
  menu.value?.removeAttribute('open')
  window.scrollTo(0, 0)
}
onMounted(() => {
  window.addEventListener('hashchange', navigate)
  refresh()
})
onUnmounted(() => window.removeEventListener('hashchange', navigate))
</script>

<template>
  <div class="app" :class="{ dark }" @click="!menu?.contains($event.target) && menu?.removeAttribute('open')" @keydown.esc="menu?.removeAttribute('open')">
    <header class="top">
      <div class="wrap row">
        <a class="brand row" href="#stock"><img :src="logo" alt="">FactoryOS</a>
        <nav class="row" aria-label="工厂业务">
          <a class="row" v-for="[id,title,icon] in tabs" :key="id" :class="{ current: page===id }"
            :aria-current="page===id ? 'page' : undefined" :href="'#'+id"><component :is="icon"/>{{ title }}</a>
        </nav>
        <div class="row tools">
          <button class="icon" :title="dark ? '浅色模式' : '深色模式'" @click="dark = !dark"><Sun v-if="dark"/><Moon v-else/></button>
          <details ref="menu" class="account">
            <summary class="row"><span class="avatar"><HardHat/></span>
              <span>{{ tour ? '教学回放' : state?.sample ? '教学工厂' : modes[state?.mode] ?? '工厂服务' }}</span><ChevronDown/></summary>
            <div class="popover panel">
              <p v-if="state">{{ tour ? '静态快照 · 只读' : roles[state.role] + ' · ' + modes[state.mode] }}</p>
              <a href="./worksheet.html"><BookOpen/>命令工作单</a>
              <a v-if="!tour && state?.role === 'LOCAL_TEACHING'" href="./terminal.html"><Terminal/>单步命令</a>
              <button v-if="state?.mode === 'governed-mysql'" :disabled="busy" @click="logout"><LogOut/>退出当前身份</button>
            </div>
          </details>
        </div>
      </div>
    </header>
    <main class="wrap">
      <form v-if="auth" class="panel auth" @submit.prevent="refresh">
        <LockKeyhole class="accent"/><h1>连接治理工厂</h1>
        <p>输入服务端签发的令牌。凭据只在当前页面使用。</p>
        <input v-model.trim="token" :disabled="busy" aria-label="访问令牌" type="password" required autocomplete="off" placeholder="访问令牌">
        <button class="btn primary" :disabled="busy">连接工厂</button>
      </form>
      <div v-if="error" role="alert" class="notice row"><CircleAlert/>{{ error }}
        <button v-if="!auth" class="link" :disabled="busy" @click="refresh">重新连接</button>
      </div>
      <div v-if="busy && !state && !auth" class="empty">正在读取工厂数据…</div>
      <template v-if="state">
        <div v-if="tour" class="tour row" aria-label="教学步骤">
          <strong>任务 T-104</strong>
          <button v-for="(name,i) in steps" :key="name" :aria-pressed="step===i" @click="seek(i)">{{ i+1 }}　{{ name }}</button>
          <span class="tour-explain" aria-live="polite">{{ explanations[step] }}</span>
        </div>
        <div class="title row spread">
          <div><h1>{{ tab[1] }}</h1>
            <div class="subtitle">{{ summary }}　·　{{ tour ? '东仓生产 12 件木凳 · 只读回放' : '更新于 ' + updated }}</div>
          </div>
          <div class="row buttons">
            <button v-if="!tour" class="btn" :disabled="busy" @click="refresh"><RefreshCw :class="{ spin: busy }"/>刷新</button>
            <button v-if="page==='stock' && canManage" class="btn" :disabled="!!error || busy" @click="open({ kind:'warehouse' })"><Warehouse/>新建仓库</button>
            <button v-if="page!=='history' && (page==='transfer' ? canManage : canWork)" class="btn primary" :disabled="!!error || busy"
                    @click="open({kind})"><Plus/>{{ labels[kind] }}</button>
          </div>
        </div>
        <Inventory v-if="page==='stock'" :snapshot="state.snapshot" :can-manage="canManage && !busy && !error" @create="open"/>
        <HistoryPanel v-else-if="page==='history'" :activity="feed" :token="token" :mode="state.mode"
                      :snapshot="state.snapshot" @expired="logout"/>
        <Documents v-else :key="page" :rows="rows" :type="page" :role="state.role" :busy="busy || !!error" @create="open"/>
        <Operation v-if="editor" :spec="editor" :local="state.role==='LOCAL_TEACHING'" :snapshot="state.snapshot"
                   :busy="busy" :pending="pending" :rejection="rejection" @send="submit" @close="dismiss" @clear="rejection=''"/>
        <div class="toast row" v-if="message" role="status"><CircleCheck/>{{ message }}</div>
      </template>
    </main>
  </div>
</template>
