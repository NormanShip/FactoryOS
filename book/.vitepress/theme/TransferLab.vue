<script setup lang="ts">
import { computed, ref } from 'vue'
import lab from '../../../fixtures/transfer-lab.json'

const pieces = ref(3)
const reserveFirst = ref(true)
const step = ref(0)
const trial = computed(() => lab.trials.find(t =>
  t.pieces === pieces.value && t.reserveFirst === reserveFirst.value)!)
const initial = { main: 10, free: 8, held: 0, east: 0 }
const stock = computed(() => trial.value.steps[step.value - 1] ?? initial)
const actions = computed(() => trial.value.steps.map(s => ({
  ...s,
  label: s.command.startsWith('transfer') ? `调拨 ${pieces.value} 块` : '任务 A 预留 6 块',
  passed: s.result.startsWith('OK ')
})))
const feedback = computed(() => {
  if (!step.value) return '先预测哪一笔会被拒绝，再逐笔执行。'
  const action = actions.value[step.value - 1]
  if (!action.passed) return `主仓只剩 ${action.free} 块可分配。这次申请被拒绝，两仓余额不变。`
  if (action.east && action.held) return '两笔都成功。预留仍在主仓，东仓可以使用调来的木板。'
  return action.east ? '调拨已过账。两仓实物合计仍为 10 块。' : '任务 A 已占用 6 块。木板还在主仓。'
})
const script = computed(() => [...lab.seed, ...trial.value.steps.slice(0, step.value).map(s => s.command),
  'stock detail WOOD', 'stock detail WOOD at EAST', 'stock total WOOD'].join('\n'))

function chooseOrder(first: boolean) {
  reserveFirst.value = first
  step.value = 0
}
</script>

<template>
  <section class="transfer-lab" aria-label="跨仓调拨与预留实验">
    <div class="top">
      <strong>两个仓库 · 10 块木板</strong>
      <button type="button" class="plain" @click="pieces = 3; chooseOrder(true)">重置</button>
    </div>
    <label class="amount">
      东仓申请
      <input type="range" v-model.number="pieces" min="1" max="10" step="1"
             aria-label="东仓申请件数" @input="step = 0">
      <b>{{ pieces }} 块</b>
    </label>
    <div class="order" role="group" aria-label="请求顺序">
      <button type="button" :aria-pressed="reserveFirst" @click="chooseOrder(true)">先预留</button>
      <button type="button" :aria-pressed="!reserveFirst" @click="chooseOrder(false)">先调拨</button>
    </div>
    <div class="shelves">
      <div class="shelf">
        <div class="line"><strong>主仓 MAIN</strong><b>{{ stock.main }} 块</b></div>
        <div class="blocks" aria-hidden="true">
          <i v-for="n in 10" :key="n"
             :class="n <= 2 ? 'safety' : n <= 2 + stock.held ? 'held' : n <= stock.main ? 'free' : ''" />
        </div>
        <div class="legend">
          <span><i class="safety" />下限 2</span>
          <span><i class="held" />预留 {{ stock.held }}</span>
          <span><i class="free" />可用 {{ stock.free }}</span>
        </div>
      </div>
      <div class="shelf">
        <div class="line"><strong>东仓 EAST</strong><b>{{ stock.east }} 块</b></div>
        <div class="blocks" aria-hidden="true">
          <i v-for="n in 10" :key="n" :class="{ free: n <= stock.east }" />
        </div>
        <div class="legend"><span><i class="free" />可用 {{ stock.east }}</span></div>
      </div>
    </div>
    <div v-for="(action, index) in actions" :key="action.command" class="line request">
      <span>{{ index + 1 }} · {{ action.label }}</span>
      <b v-if="step <= index">待执行</b>
      <b v-else :class="action.passed ? 'yes' : 'no'">{{ action.passed ? '成功' : '拒绝' }}</b>
    </div>
    <div class="feedback" role="status">{{ feedback }}</div>
    <div class="controls">
      <button type="button" :disabled="step === 0" @click="step--">上一步</button>
      <button v-if="step < 2" class="primary" type="button" @click="step++">执行第 {{ step + 1 }} 笔</button>
      <button v-else class="primary" type="button" @click="chooseOrder(!reserveFirst)">交换顺序再试</button>
    </div>
    <details>
      <summary>查看当前步骤的 CLI 命令</summary>
      <pre tabindex="0">{{ script }}</pre>
    </details>
  </section>
</template>

<style scoped>
.transfer-lab {
  font-size: .94rem;
  line-height: 1.55;
  margin: 1.5rem 0;
  background: var(--vp-c-bg-soft);
  border: 1px solid var(--vp-c-divider);
  padding: clamp(12px, 3vw, 22px);
  border-radius: 16px;
  font-variant-numeric: tabular-nums;
}
.top, .line, .amount, .legend, .controls, .order {
  display: flex;
  align-items: center;
  gap: 8px;
}
.top, .line { justify-content: space-between; }
.top strong { font-size: 1.06rem; }
.amount { margin: 12px 0; }
.amount input { flex: 1; min-width: 0; height: 30px; accent-color: var(--vp-c-brand-1); }
.amount b { min-width: 3em; text-align: right; }
button {
  flex: 1;
  background: var(--vp-c-bg);
  border: 1px solid var(--vp-c-divider);
  min-height: 42px;
  border-radius: 9px;
  font-weight: 600;
}
button:disabled { opacity: .5; cursor: default; }
button:focus-visible, summary:focus-visible, input:focus-visible { outline: 3px solid var(--vp-c-brand-1); outline-offset: 2px; }
button.plain { flex: none; color: var(--vp-c-brand-1); background: none; border: 0; padding: 0 6px; }
button[aria-pressed=true] { color: var(--vp-c-brand-1); border-color: currentColor; background: var(--vp-c-brand-soft); }
button.primary { background: var(--vp-c-brand-1); color: var(--vp-c-bg); flex: 1.6; }
.shelves { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 232px), 1fr)); gap: 10px; margin: 16px 0; }
.shelf { padding: 12px; border-radius: 10px; background: var(--vp-c-bg); }
.blocks { display: grid; grid-template-columns: repeat(10, 1fr); gap: 4px; margin: 12px 0; }
i { display: inline-block; border-radius: 3px; }
.blocks i { height: 32px; background-color: var(--vp-c-default-soft); }
i.held { background-color: #4d79d8; }
i.safety { background-color: #d68a21; }
i.free { background-color: #11947c; }
.legend { flex-wrap: wrap; font-size: .8rem; color: var(--vp-c-text-2); }
.legend i { height: 10px; width: 10px; margin-right: 4px; }
.request { padding: 6px 0; border-bottom: 1px solid var(--vp-c-divider); }
.request b { font-size: .86rem; color: var(--vp-c-text-2); }
.request b.yes { color: var(--vp-c-green-1); }
.request b.no { color: var(--vp-c-red-1); }
.feedback { padding: 14px 0; min-height: 4.9em; }
details { margin-top: 16px; }
summary { color: var(--vp-c-brand-1); font-size: .88rem; }
pre { background: var(--vp-c-bg); padding: 12px; white-space: pre; overflow-x: auto; font-size: .78rem; }
</style>
