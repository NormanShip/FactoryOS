<script setup lang="ts">
import { computed, ref } from 'vue'
import lab from '../../../fixtures/reservation-lab.json'

const tasks = [
  { id: 'A', key: 'a', pieces: 6 },
  { id: 'B', key: 'b', pieces: 4 }
] as const
const actions = { reserve: '预留', release: '释放', issue: '领料', cancel: '取消' }
const statuses: Record<string, string> = {
  APPROVED: '已批准', RESERVED: '已预留', ISSUED: '已领料', CANCELLED: '已取消'
}
type Move = { command: string, index: number, error: string, label: string }
const moves = ref<Move[]>([])
const recent = computed(() => moves.value.at(-1))
const current = computed(() => lab.states[recent.value?.index ?? 0])
const stock = computed(() => current.value.stock)
const replay = computed(() => [...lab.seed, 'stock detail WOOD',
  ...moves.value.flatMap(m => [m.command, 'stock detail WOOD'])].join('\n'))

// 成功时跳到 Java 验证过的下一行。拒绝时保留原行，仍可在记录中比较前后操作。
function run(command: string, label: string) {
  const next: Record<string, string | number> = current.value.next
  const target = next[command]
  if (target === undefined) throw new Error('未收录的实验动作 ' + command)
  moves.value.push({
    command, label,
    index: typeof target === 'number' ? target : (recent.value?.index ?? 0),
    error: typeof target === 'string' ? target : ''
  })
}

const feedback = computed(() => {
  const move = recent.value
  if (!move) return '试试先让 A 预留，再让 B 领料。B 还能拿到 4 块吗？'
  const [, action, id] = move.command.split(' ')
  if (move.error === 'INSUFFICIENT_STOCK') {
    return '任务 ' + id + ' 需要 ' + (id === 'A' ? 6 : 4) + ' 块，目前可分配 ' + stock.value.free + ' 块。余额和任务状态保持原样。'
  }
  if (move.error) {
    const status = stock.value[id === 'A' ? 'a' : 'b']
    if (status === 'CANCELLED') return '任务已取消，不能继续操作。可以退回上一步，试试另一条路径。'
    if (status === 'ISSUED') return '木板已发往车间。此时不能再领、释放或取消，退料需要独立的业务记录。'
    return status === 'RESERVED' ? '已经预留过了，同一批原料只能占用一次。' : '任务尚未预留，没有可释放的份额。'
  }
  switch (action) {
    case 'safety': return '下限只约束接下来的新分配。已预留的任务仍可按原承诺领料。'
    case 'reserve': return '预留锁定了分配权，木板还在仓库。'
    case 'release': return '释放后任务仍获批准。其他任务现在可以申请这批木板。'
    case 'cancel': return '任务结束。如果之前预留过，份额也会同时释放。'
    case 'issue': return '木板已经发出。若任务有预留，领取时同时核销这份预留。'
  }
})

// 色块只解释快照，按用途排列，不能用来识别某块实体木板。
const blocks = computed(() => {
  const s = stock.value
  return [
    ...Array(s.free).fill('可用'),
    ...tasks.flatMap(t => s[t.key] === 'RESERVED' ? Array(t.pieces).fill(t.id) : []),
    ...Array(s.onHand - s.reserved - s.free).fill('保留'),
    ...Array(10 - s.onHand).fill('已领')
  ]
})
</script>

<template>
  <section class="room" aria-label="两张生产单的库存分配实验">
    <div class="toolbar">
      <strong>木板仓 · 第 {{ moves.length }} 步</strong>
      <div>
        <button :disabled="!moves.length" @click="moves.pop()">上一步</button>
        <button :disabled="!moves.length" @click="moves = []">重置</button>
      </div>
    </div>
    <div class="metrics">
      <div>在库<b>{{ stock.onHand }}</b></div>
      <div>已预留<b>{{ stock.reserved }}</b></div>
      <div>安全下限<b>{{ stock.safety }}</b></div>
      <div class="free">可分配<b>{{ stock.free }}</b></div>
    </div>
    <div class="blocks" aria-hidden="true">
      <span v-for="(block, i) in blocks" :key="i" :data-use="block">{{ block }}</span>
    </div>
    <div class="setting" role="group" aria-label="设置安全下限">
      <span>安全下限</span>
      <button v-for="n in [0, 2, 5]" :key="n" :aria-pressed="stock.safety === n"
        @click="run('stock safety WOOD ' + n, '下限调至 ' + n + ' 块')">{{ n }} 块</button>
    </div>
    <div class="task" v-for="t in tasks" :key="t.id" role="group" :aria-label="'任务 ' + t.id">
      <div><strong>任务 {{ t.id }} · {{ t.pieces }} 块</strong>
        <span>{{ statuses[stock[t.key]] }}</span></div>
      <div class="buttons">
        <button v-for="(label, action) in actions" :key="action"
          :aria-label="'任务 ' + t.id + ' ' + label"
          @click="run('production ' + action + ' ' + t.id, t.id + ' ' + label)">{{ label }}</button>
      </div>
    </div>
    <div class="notice" role="status" aria-atomic="true" :class="{ refused: recent?.error }">
      <strong v-if="recent">{{ recent.label }} · {{ recent.error ? '拒绝' : '成功' }}</strong>
      {{ feedback }}
      <small v-if="recent?.error">{{ recent.error }}</small>
    </div>
    <details v-if="moves.length">
      <summary>查看 {{ moves.length }} 步操作和可复现的命令</summary>
      <ol>
        <li v-for="(m, i) in moves" :key="i">
          {{ m.label }} · {{ m.error ? '拒绝' : '成功' }} · 可分配 {{ lab.states[m.index].stock.free }} 块
        </li>
      </ol>
      <p>复制到全新内存进程可复现这条路径。包含拒绝的脚本会以状态码 1 退出。</p>
      <pre tabindex="0">{{ replay }}</pre>
    </details>
  </section>
</template>

<style scoped>
.room {
  margin: 22px 0;
  padding: clamp(12px, 3vw, 22px);
  border: 1px solid var(--vp-c-divider);
  border-radius: 14px;
  font-size: 14px;
  font-variant-numeric: tabular-nums;
}
.toolbar, .setting, .task, .task > div:first-child {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
  flex-wrap: wrap;
}
button {
  min-height: 40px;
  border-radius: 7px;
  font-size: 14px;
  padding: 5px 9px;
  background: var(--vp-c-bg-soft);
}
button:hover:not(:disabled), button:focus-visible { box-shadow: inset 0 0 0 2px var(--vp-c-brand-1); }
button:disabled { opacity: .55; cursor: default; }
.toolbar button { background: none; color: var(--vp-c-brand-1); }
.metrics, .buttons { display: grid; grid-template-columns: repeat(4, 1fr); gap: 5px; }
.metrics { margin: 12px 0; text-align: center; font-size: 13px; }
.metrics div { padding: 10px 0; background: var(--vp-c-bg-soft); border-radius: 7px; }
.metrics b { display: block; margin-top: 6px; font-size: 24px; line-height: 1.2; }
.metrics .free { background: var(--vp-c-brand-soft); color: var(--vp-c-brand-1); }
.blocks { display: grid; grid-template-columns: repeat(10, 1fr); gap: 4px; }
.blocks span {
  display: grid;
  place-items: center;
  background: var(--vp-c-default-soft);
  border-radius: 5px;
  min-height: 34px;
  font-size: 12px;
  color: var(--vp-c-text-2);
}
.blocks [data-use="可用"] { background: #d1fae5; color: #065f46; }
.blocks [data-use="A"], .blocks [data-use="B"] { background: #dbeafe; color: #1e40af; font-weight: bold; }
.blocks [data-use="保留"] { background: #fef3c7; color: #92400e; }
.setting { justify-content: flex-end; margin: 14px 0; }
.setting span { margin-right: auto; }
button[aria-pressed="true"] { color: var(--vp-c-bg); background: var(--vp-c-brand-1); font-weight: bold; }
.task { border-top: 1px solid var(--vp-c-divider); padding: 12px 0; }
.task > div:first-child { flex: 1 1 170px; }
.task span { color: var(--vp-c-text-2); margin-right: 8px; }
.buttons { flex: 1 1 280px; }
.buttons button:first-child { color: var(--vp-c-brand-1); background: var(--vp-c-brand-soft); }
.notice { padding: 12px; margin-top: 4px; border-left: 3px solid var(--vp-c-brand-1); background: var(--vp-c-bg-soft); }
.notice strong, .notice small { display: block; }
.refused { border-color: var(--vp-c-danger-1); }
.refused strong, .refused small { color: var(--vp-c-danger-1); }
summary { cursor: pointer; margin-top: 16px; color: var(--vp-c-brand-1); }
pre { background: var(--vp-c-bg-soft); padding: 12px; overflow-x: auto; font-size: 12px; }
@media (max-width: 640px) {
  .blocks { grid-template-columns: repeat(5, 1fr); }
  .buttons, .task > div:first-child { flex-basis: 100%; }
  .task span { margin-right: 0; }
}
</style>
