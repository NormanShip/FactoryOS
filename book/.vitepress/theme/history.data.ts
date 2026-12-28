import { spawnSync } from 'node:child_process'
import { defineLoader } from 'vitepress'

const source = 'refs/tags/era-08:reports/E08/query-measurements.json'
const variants = {
  'primary-only-offset': '仅主键 · 偏移',
  'composite-index-offset': '有复合索引 · 偏移',
  'primary-only-keyset': '仅主键 · 游标',
  'composite-index-keyset': '有复合索引 · 游标'
}

type Case = { page: string, variant: string }
type Report = {
  pages: { name: string, offset: number, firstSequence: number, lastSequence: number,
           expectedPageSha256: string }[]
  plans: (Case & { explainAnalyzeTree: string })[]
  samples: (Case & { elapsedNanos: number, returnedRows: number, pageSha256: string })[]
  statistics: (Case & { p50Nanos: number, p95Nanos: number })[]
}

// Build once from the tagged measurements. The browser only needs 12 summaries.
function load() {
  const result = spawnSync('git', ['show', source], { encoding: 'utf8' })
  if (result.status !== 0) {
    if (process.env.CI) throw new Error('Missing E08 measurements. Fetch the era-08 tag.')
    console.warn('Missing era-08 tag. Showing the static E08 tables only.')
    return []
  }
  const report: Report = JSON.parse(result.stdout)
  return ['first', 'middle', 'late'].map(name => {
    const page = report.pages.find(p => p.name === name)!
    const cases = Object.entries(variants).map(([variant, label]) => {
      const matches = (item: Case) => item.page === name && item.variant === variant
      const samples = report.samples.filter(matches)
      const stats = report.statistics.find(matches)
      const times = samples.map(s => s.elapsedNanos).sort((a, b) => a - b)
      if (samples.length !== 30 || samples.some(s =>
        s.returnedRows !== 100 || s.pageSha256 !== page.expectedPageSha256
      ) || !stats || times[14] !== stats.p50Nanos || times[28] !== stats.p95Nanos) {
        throw new Error(`Inconsistent E08 samples for ${name}/${variant}`)
      }

      // Read the actual index and row count, not the table name or cost estimate.
      const plan = report.plans.find(matches)!.explainAnalyzeTree
      const scan = plan.match(/-> Index .*? using (\w+) .*?\(actual time=[^)]* rows=(\d+) loops=1\)/)
      if (!scan) throw new Error(`Unexpected E08 plan for ${name}/${variant}`)
      return { label, plan, index: scan[1], rows: Number(scan[2]),
        p50: stats.p50Nanos / 1e6, p95: stats.p95Nanos / 1e6 }
    })
    return { name, offset: page.offset, first: page.firstSequence, last: page.lastSequence, cases }
  })
}

export declare const data: ReturnType<typeof load>
export default defineLoader({ load })
