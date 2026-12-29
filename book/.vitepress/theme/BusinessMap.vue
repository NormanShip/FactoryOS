<script setup lang="ts">
import { computed, ref } from 'vue'
import graph from '../../../fixtures/domain-map.json'

type Module = keyof typeof graph
const modules = Object.keys(graph) as Module[]
const notes: Record<Module, [string, string]> = {
  assembly: ['工厂装配', '管理单据编号，把每张单据连接到指定仓库提供的操作。'],
  purchasing: ['采购', '决定采购单能否收货。收货时使用建单时绑定的原料入库操作。'],
  production: ['生产', '管理任务从审批到完工的流程，按任务状态申请预留、领料和成品入库。'],
  stock: ['库存', '维护每个仓库的余额、下限和预留。一次调拨由库存同时检查两端。'],
  catalog: ['物料定义', '定义全厂通用的物料标识和种类。各仓使用同一个物料定义。'],
  shared: ['通用规则', '规定标识符、件数范围和业务错误。无需知道采购单、任务或仓库。']
}
const selected = ref<Module>('stock')
const usedBy = computed(() => modules.filter(m => Object.hasOwn(graph[m].uses, selected.value)))
const uses = computed(() => Object.keys(graph[selected.value].uses) as Module[])
const lanes = computed(() => [
  { label: '谁直接依赖它', modules: usedBy.value },
  { label: '它直接依赖谁', modules: uses.value }
])
function evidence(from: Module, to: Module) {
  const types: Partial<Record<Module, string[]>> = graph[from].uses
  return types[to]?.join('、')
}
</script>

<template>
  <section class="business-map" aria-label="领域模块直接依赖图">
    <div class="picker" role="group" aria-label="选择一个模块">
      <button v-for="m in modules" :key="m" type="button" :aria-pressed="selected === m"
              @click="selected = m">{{ notes[m][0] }}</button>
    </div>
    <div class="focus" aria-live="polite">
      <strong>{{ notes[selected][0] }}</strong>
      <div>{{ notes[selected][1] }}</div>
    </div>
    <div class="connections">
      <div v-for="(lane, index) in lanes" :key="lane.label" class="lane">
        <span class="caption">{{ lane.label }}</span>
        <button v-for="m in lane.modules" :key="m" type="button" @click="selected = m"
                :aria-label="'切换到' + notes[m][0]">
          <span>{{ notes[index ? selected : m][0] }}</span>
          <span aria-hidden="true"> → </span>
          <span>{{ notes[index ? m : selected][0] }}</span>
        </button>
        <div v-if="lane.modules.length === 0" class="empty">领域范围内没有直接依赖</div>
      </div>
    </div>
    <details>
      <summary>查看编译结果中的类型</summary>
      <div>本模块包含 {{ graph[selected].types.join('、') }}</div>
      <div v-for="m in usedBy" :key="m">{{ notes[m][0] }}引用了 {{ evidence(m, selected) }}</div>
      <div v-for="m in uses" :key="m">本模块引用了{{ notes[m][0] }}的 {{ evidence(selected, m) }}</div>
    </details>
  </section>
</template>

<style scoped>
.business-map {
  margin: 1.5rem 0;
  padding: clamp(12px, 3vw, 22px);
  border: 1px solid var(--vp-c-divider);
  border-radius: 16px;
  font-size: .94rem;
  line-height: 1.65;
  background: var(--vp-c-bg-soft);
}
.picker, .connections { display: grid; gap: 8px; }
.picker { grid-template-columns: repeat(3, minmax(0, 1fr)); }
button {
  font-weight: 550;
  border-radius: 8px;
  min-height: 42px;
  padding: 6px;
  background: var(--vp-c-bg);
  border: 1px solid var(--vp-c-divider);
}
button:focus-visible, summary:focus-visible { outline: 3px solid var(--vp-c-brand-1); outline-offset: 2px; }
button[aria-pressed=true], button:hover {
  color: var(--vp-c-brand-1);
  background: var(--vp-c-brand-soft);
  border-color: currentColor;
}
.focus { margin: 18px 0; border-left: 3px solid var(--vp-c-brand-1); padding-left: 12px; }
.focus strong { font-size: 1.08rem; }
.focus div { margin-top: 4px; }
.connections { grid-template-columns: repeat(auto-fit, minmax(min(100%, 194px), 1fr)); }
.lane { display: flex; flex-direction: column; gap: 6px; }
.lane button { text-align: left; padding: 8px 12px; }
.lane button span:nth-child(2) { color: var(--vp-c-brand-1); margin: 0 4px; }
.caption, .empty { font-size: .87rem; color: var(--vp-c-text-2); }
.empty { padding: 10px; }
details { margin-top: 16px; font-size: .86rem; overflow-wrap: anywhere; }
details div { padding-top: 8px; }
summary { color: var(--vp-c-brand-1); }
</style>
