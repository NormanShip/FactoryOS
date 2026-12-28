<script setup lang="ts">
import { computed, ref } from 'vue'
import { data } from './history.data'

const position = ref(2)
const metric = ref<'rows' | 'p50' | 'p95'>('rows')
const page = computed(() => data[position.value])
const maximum = computed(() => Math.max(...page.value.cases.map(row => row[metric.value])))
const count = new Intl.NumberFormat('zh-CN')
const format = (value: number) =>
  metric.value === 'rows' ? count.format(value) + ' 行' : value.toFixed(2) + ' ms'
</script>

<template>
  <section v-if="data.length" class="history" aria-label="E08 历史查询实测对照">
    <div class="controls">
      <div role="group" aria-label="查询位置">
        <button v-for="(label, i) in ['首页', '中间页', '深页']" :key="label"
          type="button" :aria-pressed="position === i" @click="position = i">{{ label }}</button>
      </div>
      <label>比较
        <select v-model="metric">
          <option value="rows">扫描行数</option>
          <option value="p50">p50 耗时</option>
          <option value="p95">p95 耗时</option>
        </select>
      </label>
    </div>
    <div aria-live="polite" aria-atomic="true" :key="page.name">
      <p>跳过 {{ count.format(page.offset) }} 笔收货，取序号 {{ count.format(page.first) }} 至
        {{ count.format(page.last) }} 的 100 笔。</p>
      <details v-for="item in page.cases" :key="item.label">
        <summary>
          <span class="line"><span>{{ item.label }}</span><strong>{{ format(item[metric]) }}</strong></span>
          <span class="track" aria-hidden="true">
            <span :style="{ width: (item[metric] / maximum * 100) + '%' }" />
          </span>
          <span class="index">实际索引 {{ item.index }} · 查看执行计划</span>
        </summary>
        <pre tabindex="0">{{ item.plan.trim() }}</pre>
      </details>
    </div>
    <small>每页最长的条形代表该页最大值。行数来自扫描节点，耗时取自每组 30 次查询。</small>
  </section>
</template>

<style scoped>
.history {
  margin: 24px 0;
  padding: 18px;
  border: 1px solid var(--vp-c-divider);
  border-radius: 12px;
  font-size: 14px;
  font-variant-numeric: tabular-nums;
}
.controls, .line {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
}
.controls > div, select {
  background: var(--vp-c-bg-soft);
  border-radius: 6px;
  padding: 3px;
}
button, select { padding: 5px 10px; cursor: pointer; }
select { color: inherit; appearance: auto; }
button[aria-pressed="true"] {
  background: var(--vp-c-brand-1);
  color: var(--vp-c-bg);
  border-radius: 4px;
}
.history p { margin: 14px 0 6px; }
.history summary { cursor: pointer; margin: 0; padding: 8px 0; list-style: none; }
summary:hover .index, details[open] .index { color: var(--vp-c-brand-1); }
.track, .track span { display: block; height: 7px; border-radius: 4px; }
.track { background: var(--vp-c-default-soft); margin: 5px 0; }
.track span { background: var(--vp-c-brand-1); }
.index, small { color: var(--vp-c-text-2); font-size: 12px; }
small { display: block; margin-top: 8px; line-height: 1.6; }
pre {
  padding: 12px;
  background: var(--vp-c-bg-soft);
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  font-size: 12px;
  line-height: 1.6;
}
</style>
