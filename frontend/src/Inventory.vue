<script setup>
import { computed, ref, watch } from 'vue'
import { Search, ChevronDown, ChevronRight, ChevronsUpDown, Warehouse, Check, Boxes } from '@lucide/vue'
import { inventory, qty, warehouseName, materialName } from './stock.js'
import WarehouseArt from './WarehouseArt.vue'
import MaterialArt from './MaterialArt.vue'
import Modal from './Modal.vue'
const props = defineProps({ snapshot: Object, canManage: Boolean })
const emit = defineEmits(['create'])
const catalog = computed(() => inventory(props.snapshot))
const selected = ref(''), category = ref(''), keyword = ref(''), detail = ref('')
const order = ref(''), desc = ref(true), page = ref(0)
const columns = [['onHand','在库数量'],['reserved','已预留'],['free','可分配'],['safety','安全下限']]
const shown = computed(() => {
  const rows = catalog.value.items.filter(m =>
    (!category.value || m.kind === category.value) &&
    (materialName(m.code) + m.code).includes(keyword.value.toUpperCase().trim())
  ).map(m => {
    const p = m.local.find(r => r.warehouse === selected.value)
    return p ? { ...m, ...p, low: p.onHand < p.safety } : m
  })
  return order.value ? rows.sort((a,b) => (a[order.value] - b[order.value]) * (desc.value ? -1 : 1)) : rows
})
watch([selected, category, keyword], () => { page.value = 0 })
watch(catalog, () => {
  if (!props.snapshot.warehouses.includes(selected.value)) selected.value = ''
  page.value = 0
})
const item = computed(() => catalog.value.items.find(m => m.code === detail.value))
function sort(key) {
  desc.value = order.value === key ? !desc.value : true
  order.value = key
}
function create(kind, p) {
  detail.value = ''
  emit('create', { kind, values: { code: p.code, warehouse: p.warehouse, from: p.warehouse, pieces: p.safety } })
}
function percent(p, n) { return p.onHand ? n / p.onHand * 100 + '%' : '0%' }
</script>

<template>
  <div class="depots">
    <button v-for="(w,i) in catalog.warehouses" :key="w.id" class="depot panel"
            :aria-pressed="selected === w.id" @click="selected = selected === w.id ? '' : w.id">
      <WarehouseArt :index="i" />
      <div class="row depot-label">
        <strong>{{ warehouseName(w.id) }}</strong>
        <small v-if="warehouseName(w.id) !== w.id">{{ w.id }}</small>
        <Check v-if="selected === w.id" class="accent"/>
      </div>
      <div class="volume">{{ qty(w.onHand) }}<span>件在库</span></div>
      <div class="bar" aria-hidden="true">
        <i :style="{ width: percent(w, w.free) }"/><i :style="{ width: percent(w, w.reserved) }"/>
      </div>
      <div class="legend row">
        <span>可分配 <b>{{ qty(w.free) }}</b></span>
        <span>预留 <b>{{ qty(w.reserved) }}</b></span>
        <span>保留 <b>{{ qty(w.onHand - w.free - w.reserved) }}</b></span>
      </div>
    </button>
  </div>
  <section class="panel listing">
    <div class="toolbar row spread">
      <div class="row"><h2>物料库存</h2><span class="count">{{ shown.length }}</span></div>
      <div class="row filters">
        <label class="input-wrap search"><Search/><input type="search" v-model="keyword" aria-label="搜索物料" placeholder="搜索物料名称或编码"></label>
        <label class="input-wrap"><Warehouse/><select v-model="selected" aria-label="仓库筛选">
          <option value="">全部仓库</option>
          <option v-for="id in snapshot.warehouses" :key="id" :value="id">{{ warehouseName(id) }}</option>
        </select><ChevronDown/></label>
        <label class="input-wrap"><select v-model="category" aria-label="物料类型">
          <option value="">全部类型</option><option value="RAW">原料</option><option value="PRODUCT">成品</option>
        </select><ChevronDown/></label>
      </div>
    </div>
    <div class="scroll">
      <table class="stock-table">
        <thead><tr>
          <th>物料名称</th><th class="optional">类型</th>
          <th v-for="[key,label] in columns" :key="key" :class="['num',{ optional: ['reserved','safety'].includes(key) }]"
            :aria-sort="order === key ? (desc ? 'descending' : 'ascending') : 'none'">
            <button class="sort" @click="sort(key)">{{ label }} <ChevronsUpDown v-if="order !== key"/><span v-else>{{ desc ? '↓' : '↑' }}</span></button>
          </th>
          <th class="state">库存状态</th><th aria-label="明细"></th>
        </tr></thead>
        <tbody>
          <tr v-for="m in shown.slice(page*10,page*10+10)" :key="m.code" @click="detail = m.code">
            <td><button class="row material" :aria-label="'查看 ' + m.code + ' 明细'">
              <MaterialArt :code="m.code"/>
              <span>{{ materialName(m.code) }}<small v-if="m.code !== materialName(m.code)">{{ m.code }}</small></span>
            </button></td>
            <td class="optional"><span class="tag" :class="{ purple: m.kind === 'PRODUCT' }">{{ m.kind === 'RAW' ? '原料' : '成品' }}</span></td>
            <td class="num strong">{{ qty(m.onHand) }}</td>
            <td class="num optional">{{ qty(m.reserved) }}</td>
            <td class="num strong" :class="m.free ? 'good' : 'muted'">{{ qty(m.free) }}</td>
            <td class="num optional">{{ m.kind === 'RAW' ? qty(m.safety) : '—' }}</td>
            <td class="state">
              <span class="badge" :class="!m.onHand ? 'neutral' : m.low || !m.free ? 'warning' : 'positive'">
                {{ !m.onHand ? '无库存' : m.low ? '低于下限' : !m.free ? '已分配完' : '正常' }}
              </span>
            </td>
            <td><ChevronRight class="muted" /></td>
          </tr>
        </tbody>
      </table>
    </div>
    <div v-if="!shown.length" class="empty"><Boxes/>{{ snapshot.materials.length ? '没有符合条件的物料' : '还没有物料，请先新增原料或成品' }}</div>
    <div v-if="shown.length > 10" class="row footer spread">
      共 {{ shown.length }} 种物料
      <div class="row"><button class="btn" :disabled="page === 0" @click="page--">上一页</button>
        {{ page + 1 }} / {{ Math.ceil(shown.length / 10) }}
        <button class="btn" :disabled="(page+1)*10 >= shown.length" @click="page++">下一页</button></div>
    </div>
  </section>

  <Modal v-if="item" :title="materialName(item.code) + ' · 库存明细'" @close="detail = ''">
    <p class="muted">{{ item.code }}　全厂在库 {{ qty(item.onHand) }} 件，合计可分配 {{ qty(item.free) }} 件。</p>
    <article class="breakdown" v-for="p in item.local" :key="p.warehouse">
      <div class="row spread">
        <strong>{{ warehouseName(p.warehouse) }} <small>{{ p.warehouse }}</small></strong>
        <div v-if="canManage" class="row">
          <button v-if="item.kind === 'RAW'" class="link" @click="create('safety',p)">设置下限</button>
          <button v-if="snapshot.warehouses.length>1" class="link" @click="create('transfer',p)">调拨</button>
        </div>
      </div>
      <div class="values">
        <span v-for="[key,label] in columns" :key="key">{{ label }}<b>{{ qty(p[key]) }}</b></span>
      </div>
    </article>
    <p class="hint">安全下限约束新分配。仓库卡片的保留量是实物中扣除预留和可分配量后的部分。</p>
  </Modal>
</template>
