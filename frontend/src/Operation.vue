<script setup>
import { computed, reactive, watch } from 'vue'
import { Terminal } from '@lucide/vue'
import { buildCommand, labels, notes } from './operations.js'
import { materialName, warehouseName, qty, statuses } from './stock.js'
import Modal from './Modal.vue'

const props = defineProps({ spec: Object, snapshot: Object, local: Boolean, busy: Boolean, rejection: String, pending: Object })
const emit = defineEmits(['close','send','clear'])
const { kind, action, document: doc, values } = props.spec
const { warehouses, materials } = props.snapshot
const options = materials.filter(m => kind === 'transfer' || m.kind === 'RAW')
const products = materials.filter(m => m.kind === 'PRODUCT')
const form = reactive({
  id:'', code: options[0]?.code ?? '', kind:'RAW', product:products[0]?.code ?? '',
  warehouse:'MAIN', controlled:true, pieces:1, perProduct:1, from:'MAIN', ...values
})
if (kind === 'transfer') {
  form.pieces = 1
  watch(() => form.from, () => { form.to = warehouses.find(id => id !== form.from) ?? '' }, { immediate: true })
}
const code = computed(() => buildCommand(props.spec, form, props.local))
const title = labels[kind ?? action]
const max = 2147483647
const documentKind = ['purchase','production'].includes(kind)
const free = computed(() => props.snapshot.positions.find(p => p.code === form.code && p.warehouse === form.from)?.free ?? 0)
const needs = computed(() => {
  if (kind === 'transfer' && warehouses.length < 2) return '请先在库存总览中新增另一个仓库。'
  if (kind === 'transfer' && !materials.length) return '请先在库存总览中新增物料。'
  if (documentKind && !options.length) return '请先在库存总览中新增原料。'
  if (kind === 'production' && !products.length) return '请先在库存总览中新增成品。'
  return ''
})
watch(form, () => emit('clear'))
function send() {
  if (!props.busy && code.value) emit('send', code.value)
}
</script>

<template>
  <Modal :title="title" :busy="busy" @close="$emit('close')">
    <p class="hint" v-if="needs">{{ needs }}</p>
    <form v-else @submit.prevent="send">
      <p class="muted">{{ notes[kind ?? action] }}</p>
      <fieldset :disabled="busy || !!pending">
        <div v-if="doc" class="confirmation">
          <b>{{ doc.id }} · {{ statuses[doc.status] }}</b>
          <p>{{ warehouseName(doc.warehouse) }}　{{ materialName(doc.code ?? doc.product) }} × {{ qty(doc.pieces) }}</p>
          <p v-if="doc.raw">单件用料　{{ materialName(doc.raw) }} × {{ qty(doc.perProduct) }}</p>
        </div>
        <label v-if="kind && kind !== 'safety'">
          {{ kind === 'warehouse' ? '仓库编码' : kind === 'material' ? '物料编码' : '单据编号' }}
          <input name="id" v-model="form.id" required maxlength="40" pattern="[A-Z][A-Z0-9\-]{0,39}" autocomplete="off"
                 placeholder="大写字母开头，可含数字和连字符" @input="form.id = $event.target.value.toUpperCase()">
        </label>
        <label v-if="kind === 'material'">物料类型
          <select name="kind" v-model="form.kind"><option value="RAW">原料</option><option value="PRODUCT">成品</option></select>
        </label>
        <label v-if="kind === 'production'">成品
          <select name="product" required v-model="form.product"><option v-for="m in products" :key="m.code" :value="m.code">{{ materialName(m.code) }} · {{ m.code }}</option></select>
        </label>
        <label v-if="documentKind || kind === 'transfer'">{{ kind === 'transfer' ? '调拨物料' : '原料' }}
          <select name="code" required v-model="form.code"><option v-for="m in options" :key="m.code" :value="m.code">{{ materialName(m.code) }} · {{ m.code }}</option></select>
        </label>
        <p v-if="kind === 'safety'" class="strong">{{ warehouseName(form.warehouse) }} · {{ materialName(form.code) }}</p>
        <div v-if="kind === 'transfer'" class="pair">
          <label>调出仓<select name="from" v-model="form.from"><option v-for="w in warehouses" :key="w" :value="w">{{ warehouseName(w) }}</option></select></label>
          <label>调入仓<select name="to" v-model="form.to"><option v-for="w in warehouses.filter(w=>w!==form.from)" :key="w" :value="w">{{ warehouseName(w) }}</option></select></label>
        </div>
        <label v-if="documentKind">仓库
          <select name="warehouse" v-model="form.warehouse"><option v-for="w in warehouses" :key="w" :value="w">{{ warehouseName(w) }}</option></select>
        </label>
        <div class="pair" v-if="documentKind || kind === 'transfer' || kind === 'safety'">
          <label>{{ kind === 'safety' ? '安全下限' : kind === 'production' ? '成品数量' : '数量' }}
            <input name="pieces" v-model="form.pieces" type="number" required :min="kind==='safety'?0:1" :max="max">
          </label>
          <label v-if="kind === 'production'">单件用料<input name="perProduct" v-model="form.perProduct" type="number" required min="1" :max="max"></label>
          <span v-if="kind === 'transfer'" class="muted">调出仓可分配 {{ qty(free) }} 件</span>
        </div>
        <label v-if="documentKind && local" class="row switch"><input v-model="form.controlled" type="checkbox">启用审批流程</label>
      </fieldset>
      <div class="command row" v-if="code"><Terminal/><code>{{ code }}</code></div>
      <div v-if="rejection" role="alert" class="notice">{{ rejection }}</div>
      <p class="hint" v-if="pending">
        {{ pending.key ? '原请求键仍在当前窗口。重试会使用同一条命令和同一个键。' : '当前存储不支持请求去重，请先关闭窗口并刷新核对。' }}
      </p>
      <div class="row submit">
        <button class="btn" type="button" :disabled="busy" @click="$emit('close')">{{ pending ? '关闭并核对' : '返回' }}</button>
        <button v-if="!pending || pending.key" class="btn primary" :disabled="!code || busy">
          {{ busy ? '正在提交…' : pending ? '原键重试' : action ? '确认' + title : title }}
        </button>
      </div>
    </form>
  </Modal>
</template>
