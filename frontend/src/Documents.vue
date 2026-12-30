<script setup>
import { computed, ref } from 'vue'
import { Search, ChevronDown, ArrowRight, ClipboardList } from '@lucide/vue'
import { materialName, warehouseName, qty, statuses } from './stock.js'
import { actions, labels } from './operations.js'
import MaterialArt from './MaterialArt.vue'

const props = defineProps({ type: String, rows: Array, role: String, busy: Boolean })
defineEmits(['create'])
const state = ref(''), query = ref('')
const status = doc => doc.status ?? 'POSTED'
const options = computed(() => [...new Set(props.rows.map(status))])
const shown = computed(() => props.rows.filter(d => {
  if (state.value && status(d) !== state.value) return false
  const keys = [d.id,d.code,d.product,d.raw,d.from,d.to,d.warehouse].filter(Boolean)
  return keys.some(key => (key + warehouseName(key) + materialName(key)).includes(query.value.toUpperCase().trim()))
}).reverse())
const style = s => ['RECEIVED','POSTED','COMPLETED','QUALITY_PASSED'].includes(s)
  ? 'positive' : ['DRAFT','QUALITY_FAILED'].includes(s) ? 'warning' : s === 'CANCELLED' ? 'neutral' : ''
const isProduction = props.type === 'production'
const isTransfer = props.type === 'transfer'
</script>

<template>
  <section class="panel listing">
    <div class="toolbar row spread">
      <div class="row"><h2>{{ isProduction ? '任务列表' : '单据列表' }}</h2><span class="count">{{ shown.length }}</span></div>
      <div class="row filters">
        <label class="input-wrap search"><Search/><input type="search" v-model="query" aria-label="搜索单据" placeholder="搜索编号、物料或仓库"></label>
        <label v-if="!isTransfer" class="input-wrap">
          <select v-model="state" aria-label="状态筛选">
            <option value="">全部状态</option>
            <option v-for="s in options" :key="s" :value="s">{{ statuses[s] }}</option>
          </select><ChevronDown/>
        </label>
      </div>
    </div>
    <div class="scroll">
      <table class="documents">
        <thead><tr><th>编号</th><th>{{ isProduction ? '成品' : '物料' }}</th>
          <th>数量</th><th v-if="isProduction">单件用料</th><th>{{ isTransfer ? '调拨方向' : '仓库' }}</th>
          <th>状态</th><th v-if="role !== 'VIEWER' && !isTransfer">可用操作</th></tr></thead>
        <tbody><tr v-for="doc in shown" :key="doc.id">
          <td class="strong">{{ doc.id }}</td>
          <td><div class="row material"><MaterialArt :code="doc.code ?? doc.product"/>
            <span>{{ materialName(doc.code ?? doc.product) }}<small>{{ doc.code ?? doc.product }}</small></span></div></td>
          <td data-label="数量">{{ qty(doc.pieces) }} 件</td>
          <td v-if="isProduction" data-label="单件用料">{{ materialName(doc.raw) }} × {{ qty(doc.perProduct) }}</td>
          <td data-label="仓库">
            <span class="row" v-if="isTransfer">{{ warehouseName(doc.from) }}<ArrowRight/>{{ warehouseName(doc.to) }}</span>
            <span v-else>{{ warehouseName(doc.warehouse) }}</span>
          </td>
          <td><span class="badge" :class="style(status(doc))">{{ statuses[status(doc)] }}</span></td>
          <td v-if="role !== 'VIEWER' && !isTransfer">
            <div class="row actions">
              <button v-for="action in actions(type,doc.status,role)" :key="action" :disabled="busy" class="link"
                      @click="$emit('create',{ type, action, document:doc })">{{ labels[action] }}</button>
              <span v-if="!actions(type,doc.status,role).length" class="muted">—</span>
            </div>
          </td>
        </tr></tbody>
      </table>
    </div>
    <div v-if="!shown.length" class="empty"><ClipboardList/>{{ rows.length ? '没有符合条件的记录' : '还没有单据' }}</div>
  </section>
</template>
