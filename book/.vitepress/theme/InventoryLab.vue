<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import traces from '../../../fixtures/inventory-traces.json'

const flows = { open: '简化完工', controlled: '受控完工' }
const capacities = { room: '容量充足', full: '成品已满' }
const flow = ref<keyof typeof flows>('open')
const capacity = ref<keyof typeof capacities>('full')
const prediction = ref<number | null>(null)
const steps = computed(() => traces[flow.value][capacity.value])
const result = computed(() => steps.value[steps.value.length - 1])
const count = new Intl.NumberFormat('zh-CN')

watch([flow, capacity], () => { prediction.value = null })

const explanation = computed(() => {
  if (flow.value === 'open') {
    return result.value.error
      ? '扣料和入库属于同一次完工。成品放不下，原料也一块没扣。'
      : '完工时同时扣掉 8 块木板、增加 4 件货架。'
  }
  return result.value.error
    ? '领料时已扣掉 8 块木板。完工被拒，任务仍处于质检通过状态，已领的木板不会自动退回。'
    : '领料时已扣掉 8 块木板。完工只增加 4 件货架，原料不会再扣一次。'
})
</script>

<template>
  <section class="lab" aria-label="库存变更预测实验">
    <div class="settings">
      <div role="group" aria-label="生产流程">
        <button v-for="(label, key) in flows" :key="key" type="button"
          :aria-pressed="flow === key" @click="flow = key">{{ label }}</button>
      </div>
      <div role="group" aria-label="成品库存">
        <button v-for="(label, key) in capacities" :key="key" type="button"
          :aria-pressed="capacity === key" @click="capacity = key">{{ label }}</button>
      </div>
    </div>
    <p>任务 T 要做 4 件货架，每件用 2 块木板。初始有 {{ steps[0].raw }} 块木板、
      {{ count.format(steps[0].product) }} 件货架。<template v-if="flow === 'controlled'">任务会先获批、领料并通过质检。</template></p>
    <strong>尝试完工后，仓库里还剩几块木板？</strong>
    <div class="answers" role="group" aria-label="预测剩余木板，选择后查看结果">
      <button v-for="n in [2, 10]" :key="n" type="button" :aria-pressed="prediction === n"
        @click="prediction = n">{{ n }} 块</button>
    </div>
    <div role="status" aria-atomic="true">
      <p v-if="prediction !== null" class="feedback">
        <strong>{{ prediction === result.raw ? '判断正确' : '再看扣料时点' }}，剩 {{ result.raw }} 块。</strong>
        {{ explanation }}
      </p>
    </div>
    <template v-if="prediction !== null">
      <ol aria-label="任务与库存变化记录">
        <li v-for="(step, i) in steps" :key="i">
          <div>
            <strong>{{ step.action }}</strong>
            <span class="status">{{ step.status }}</span>
          </div>
          <div class="balances">
            <span>木板 <b>{{ step.raw }}</b></span>
            <span>货架 <b>{{ count.format(step.product) }}</b></span>
          </div>
          <span v-if="step.error" class="error">入库被拒 · {{ step.error }}</span>
        </li>
      </ol>
      <button type="button" class="reset" @click="prediction = null">重新预测</button>
    </template>
  </section>
</template>

<style scoped>
.lab {
  margin: 24px 0;
  padding: clamp(14px, 3vw, 22px);
  border: 1px solid var(--vp-c-divider);
  border-radius: 12px;
  font-size: 14px;
  font-variant-numeric: tabular-nums;
}
.settings, .balances, .answers, .lab li {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px 16px;
}
.settings, .lab li { justify-content: space-between; }
.settings > div {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  flex: 1 1 190px;
  padding: 3px;
  background: var(--vp-c-bg-soft);
  border-radius: 8px;
}
button {
  padding: 8px;
  min-height: 44px;
  border-radius: 6px;
  cursor: pointer;
}
button:hover { background: var(--vp-c-brand-soft); }
button:focus-visible { outline: 2px solid var(--vp-c-brand-1); outline-offset: 2px; }
button[aria-pressed="true"] {
  background: var(--vp-c-brand-1);
  color: var(--vp-c-bg);
  font-weight: 600;
}
.answers { margin-top: 10px; }
.answers button {
  flex: 1;
  border: 1px solid var(--vp-c-brand-1);
  font-size: 16px;
}
.lab .feedback {
  padding: 12px;
  border-radius: 6px;
  background: var(--vp-c-brand-soft);
}
.lab ol { list-style: none; margin: 0 0 0 5px; padding: 0; }
.lab li { position: relative; margin: 0; padding: 8px 0 8px 20px; }
.lab li:not(:last-child)::before {
  position: absolute;
  content: '';
  left: 0;
  top: 20px;
  height: 100%;
  border-left: 1px solid var(--vp-c-divider);
}
.lab li::after {
  position: absolute;
  content: '';
  left: -4px;
  top: 16px;
  width: 9px;
  height: 9px;
  border-radius: 50%;
  background: var(--vp-c-brand-1);
}
.status {
  margin-left: 8px;
  font: 12px var(--vp-font-family-mono);
  color: var(--vp-c-text-2);
}
.error { flex-basis: 100%; color: var(--vp-c-danger-1); overflow-wrap: anywhere; }
.reset { margin-top: 8px; color: var(--vp-c-brand-1); }
</style>
