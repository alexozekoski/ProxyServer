<template>
  <div class="stack">
    <!-- now -->
    <PanelCard title="Now" :subtitle="live ? 'Updated every 3 seconds' : 'Paused'">
      <template #actions>
        <label class="auto"><input v-model="live" type="checkbox" /><span>Live</span></label>
      </template>
      <div class="now">
        <div class="figure">
          <strong>{{ num(alive.length) }}</strong>
          <span>schedulers running</span>
          <small class="muted">{{ num(data?.finished.length ?? 0) }} finished kept</small>
        </div>
        <div class="figure">
          <strong>{{ num(busyExecutors) }}<span class="of">/{{ num(totalExecutors) }}</span></strong>
          <span>threads busy</span>
          <div class="meter"><span class="fill" :style="{ width: `${totalExecutors ? (busyExecutors / totalExecutors) * 100 : 0}%` }" /></div>
        </div>
        <div class="figure" :class="{ warn: waiting > 0 }">
          <strong>{{ num(waiting) }}</strong>
          <span>tasks waiting</span>
          <small class="muted">{{ num(scheduledSoon) }} schedulers with a queue</small>
        </div>
        <div class="figure activity">
          <div class="activity-head">
            <span><strong>{{ rateText(totalRate) }}</strong> tasks per second</span>
            <small class="muted">last {{ Math.round((HISTORY - 1) * INTERVAL / 1000 / 60 * 10) / 10 }} min</small>
          </div>
          <Sparkline :points="totalSeries" :height="54" area />
        </div>
      </div>
    </PanelCard>

    <div class="toolbar">
      <SegmentedControl v-model="view" :options="viewOptions" label="Running or finished" />
    </div>

    <p v-if="error" class="problem">{{ error }}</p>

    <div class="cards">
      <article
        v-for="item in paged"
        :key="item.id"
        class="card"
        :class="[stateOf(item), { queued: item.queued_tasks > 0 }]"
        tabindex="0"
        role="button"
        :aria-label="`Open ${item.name || 'scheduler'}`"
        @click="open(item.id)"
        @keydown.enter="open(item.id)"
      >
        <header class="card-head">
          <div class="card-title">
            <strong :title="item.name">{{ item.name || 'Unnamed' }}</strong>
            <div class="card-tags">
              <span class="id">#{{ item.id }}</span>
              <span v-if="item.virtual_thread" class="tag">virtual threads</span>
              <span v-if="item.is_dynamic" class="tag">dynamic</span>
              <span v-if="isConnection(item)" class="tag">connection</span>
            </div>
          </div>
          <span class="state" :class="stateOf(item)"><span class="dot" aria-hidden="true" />{{ stateLabel(item) }}</span>
        </header>

        <div class="card-body">
          <div v-if="item.alive" class="threads">
            <div class="threads-label">
              <span>Threads</span>
              <span><strong>{{ item.busy_executors }}</strong> of {{ item.executors }} busy</span>
            </div>
            <div v-if="item.executors > 0" class="rail" :aria-label="`${item.busy_executors} of ${item.executors} threads busy`">
              <span v-for="n in railSize(item)" :key="n" class="seg" :class="{ on: n <= railOn(item) }" />
            </div>
            <span v-else class="muted small">No threads yet</span>
          </div>

          <div class="doing">
            <template v-if="item.running_tasks.length">
              <span v-for="(task, i) in item.running_tasks.slice(0, 3)" :key="i" class="chip">{{ task }}</span>
              <span v-if="item.running_tasks.length > 3" class="more">+{{ item.running_tasks.length - 3 }}</span>
            </template>
            <span v-else class="muted small">{{ item.alive ? 'Idle' : 'Finished' }}</span>
          </div>

          <Sparkline v-if="item.alive" class="card-spark" :points="seriesOf(item.id)" :height="34" area />
        </div>

        <dl class="mini">
          <div><dt>Done</dt><dd :class="countClass(item.total_tasks_completed, 't-ok')">{{ num(item.total_tasks_completed) }}</dd></div>
          <div><dt>Waiting</dt><dd :class="countClass(item.queued_tasks, 't-warn')">{{ num(item.queued_tasks) }}</dd></div>
          <div><dt>Busy time</dt><dd>{{ millis(item.total_task_execution_time) }}</dd></div>
          <div><dt>Per task</dt><dd>{{ average(item) }}</dd></div>
        </dl>
      </article>
    </div>
    <SkeletonBlock v-if="!data && !error" height="260px" />
    <EmptyState
      v-if="data && filtered.length === 0"
      :title="view === 'alive' ? 'No running schedulers match' : 'No finished schedulers yet'"
      :text="view === 'finished' ? `The panel keeps the last ${data?.finished_kept ?? 50} schedulers that finished.` : undefined"
    />
    <PanelCard v-if="filtered.length > 12" flush>
      <PaginationBar v-model:page="pageNumber" v-model:size="size" :total="filtered.length" :sizes="[12, 24, 48, 96]" />
    </PanelCard>

    <SideDrawer :open="selectedId !== null" :title="detail?.name || 'Scheduler'" :subtitle="detailSubtitle" width="760px" @close="close">
      <p v-if="detailError" class="problem">{{ detailError }}</p>
      <p v-else-if="!detail" class="drawer-loading"><span class="spin" aria-hidden="true" /> Loading the scheduler…</p>
      <template v-if="detail">
        <div class="tiles">
          <div><span>State</span><strong :class="detail.alive && busyIn(detail) > 0 ? 't-info' : 't-muted'">{{ detail.alive ? (busyIn(detail) > 0 ? 'Busy' : 'Idle') : 'Finished' }}</strong></div>
          <div><span>Threads busy</span><strong :class="countClass(busyIn(detail), 't-info')">{{ busyIn(detail) }}/{{ (detail.executors || []).length }}</strong><small class="muted">peak {{ detail.peak_executors ?? '–' }}</small></div>
          <div><span>Done</span><strong :class="countClass(detail.total_tasks_completed, 't-ok')">{{ num(detail.total_tasks_completed) }}</strong><small class="muted">{{ num(detail.total_tasks_scheduled) }} scheduled</small></div>
          <div><span>Canceled</span><strong :class="countClass(detail.total_tasks_canceled, 't-warn')">{{ num(detail.total_tasks_canceled) }}</strong></div>
          <div><span>Busy time</span><strong class="t-info">{{ millis(detail.total_task_execution_time) }}</strong></div>
          <div><span>Per task</span><strong class="t-info">{{ average(detail) }}</strong></div>
        </div>

        <h3 class="section">Threads</h3>
        <div v-if="(detail.executors || []).length === 0" class="muted">No threads.</div>
        <div class="executors">
          <div v-for="executor in detail.executors || []" :key="executor.id" class="executor" :class="{ on: !!executor.task }">
            <div class="executor-head">
              <span class="dot" aria-hidden="true" />
              <strong>{{ executor.name }}</strong>
              <span class="muted small">thread {{ executor.id }}</span>
              <span v-if="executor.is_temporary" class="tag">temporary</span>
              <span v-if="executor.is_retiring" class="tag">retiring</span>
            </div>
            <div v-if="executor.task" class="executor-task">
              <span class="chip">{{ executor.task.name || 'a task' }}</span>
              <span class="muted small">for {{ runningFor(executor.task.start) }}</span>
            </div>
            <div v-else class="muted small">Waiting for a task</div>
            <details v-if="executor.stack_tracer && executor.stack_tracer.length" class="stack-trace">
              <summary>Stack ({{ executor.stack_tracer.length }} frames)</summary>
              <ol>
                <li v-for="(frame, i) in executor.stack_tracer" :key="i" class="mono">
                  {{ frame.class }}.{{ frame.method }}<span class="muted">({{ frame.file }}:{{ frame.line }})</span>
                </li>
              </ol>
            </details>
          </div>
        </div>

        <h3 class="section">Waiting <span class="muted">{{ (detail.tasks || []).length }}</span></h3>
        <ul v-if="(detail.tasks || []).length" class="queue">
          <li v-for="(task, i) in detail.tasks" :key="`${task.id}-${i}`">
            <span class="chip">{{ task.name || 'Unnamed' }}</span>
            <span class="muted small">{{ startsIn(task.start) }}</span>
            <span class="muted small push">{{ task.interval > 0 ? `every ${millis(task.interval)}` : 'once' }}<template v-if="task.executions">, ran {{ num(task.executions) }} times</template></span>
          </li>
        </ul>
        <p v-else class="muted">Nothing waiting.</p>

        <h3 class="section">Last tasks done <span class="muted">{{ completed.length }}</span></h3>
        <p v-if="completed.length === 0" class="muted">
          {{ detail.log_size > 0 ? 'No task finished yet. The tasks are recorded from the first time this scheduler is opened here.' : detail.alive ? 'Recording starts now: the tasks show up as they finish.' : 'This scheduler kept no record of its tasks.' }}
        </p>
        <ul v-else class="bars">
          <li v-for="(task, i) in completed" :key="`${task.id}-${i}`">
            <span class="bar-name" :title="task.name">{{ task.name || 'Unnamed' }}</span>
            <span class="bar-track"><span class="bar-fill" :class="speedOf(task.execution_time)" :style="{ width: barWidth(task.execution_time) }" /></span>
            <span class="bar-value" :class="speedOf(task.execution_time)">{{ task.execution_time === null || task.execution_time === undefined ? '–' : millis(task.execution_time) }}</span>
            <span class="bar-time muted small">{{ timeOf(task.start) }}</span>
          </li>
        </ul>
      </template>
    </SideDrawer>
  </div>
</template>

<script setup lang="ts">
import { computed, defineComponent, h, onBeforeUnmount, ref, VNode, watch } from 'vue'
import PanelCard from '@/components/ui/PanelCard.vue'
import PaginationBar from '@/components/ui/PaginationBar.vue'
import SegmentedControl from '@/components/ui/SegmentedControl.vue'
import EmptyState from '@/components/ui/EmptyState.vue'
import SkeletonBlock from '@/components/ui/SkeletonBlock.vue'
import SideDrawer from '@/components/ui/SideDrawer.vue'
import { api, SchedulerDetail, Schedulers, SchedulerSummary } from '@/api'
import { usePolling } from '@/composables/usePolling'
import { countClass, millis, num } from '@/format'

const INTERVAL = 3000
const HISTORY = 41 // samples kept: 40 intervals = 2 minutes
const SEATS = 24 // segments of the thread rail; with more threads each segment stands for several

/** A small line (or area) of the last values, scaled to its own maximum. */
const Sparkline = defineComponent({
  props: {
    points: { type: Array as () => number[], required: true },
    height: { type: Number, default: 30 },
    area: { type: Boolean, default: false }
  },
  setup(props) {
    return () => {
      const width = 240
      const values = props.points.length ? props.points : [0]
      const max = Math.max(1, ...values)
      const step = values.length > 1 ? width / (values.length - 1) : width
      const y = (v: number) => props.height - 2 - (v / max) * (props.height - 4)
      const line = values.map((v, i) => `${(i * step).toFixed(1)},${y(v).toFixed(1)}`).join(' ')
      const children: VNode[] = []
      if (props.area) {
        children.push(h('polygon', { points: `0,${props.height} ${line} ${((values.length - 1) * step).toFixed(1)},${props.height}`, class: 'spark-area' }))
      }
      children.push(h('polyline', { points: line, class: 'spark-line' }))
      return h('svg', { class: 'spark', viewBox: `0 0 ${width} ${props.height}`, preserveAspectRatio: 'none', 'aria-hidden': 'true', style: { height: `${props.height}px` } }, children)
    }
  }
})

const view = ref('alive')
const live = ref(true)
const pageNumber = ref(1)
const size = ref(24)

const { data, error } = usePolling<Schedulers>(() => api.schedulers(), INTERVAL, live)

// tasks done per interval, per scheduler, from the totals of each refresh
const totals = new Map<number, number[]>()
const totalSeries = ref<number[]>([])
const lastRate = new Map<number, number>()

watch(data, value => {
  if (!value) return
  let sum = 0
  const seen = new Set<number>()
  for (const item of value.alive) {
    seen.add(item.id)
    const list = totals.get(item.id) || []
    list.push(item.total_tasks_completed ?? 0)
    if (list.length > HISTORY) list.shift()
    totals.set(item.id, list)
    const n = list.length
    const delta = n > 1 ? Math.max(0, list[n - 1] - list[n - 2]) : 0
    lastRate.set(item.id, delta)
    sum += delta
  }
  for (const id of [...totals.keys()]) {
    if (!seen.has(id)) {
      totals.delete(id)
      lastRate.delete(id)
    }
  }
  const series = [...totalSeries.value, sum]
  totalSeries.value = series.length > HISTORY - 1 ? series.slice(series.length - (HISTORY - 1)) : series
})

function seriesOf(id: number): number[] {
  const list = totals.get(id) || []
  const deltas: number[] = []
  for (let i = 1; i < list.length; i++) deltas.push(Math.max(0, list[i] - list[i - 1]))
  return deltas
}

const totalRate = computed(() => {
  const series = totalSeries.value
  return series.length ? series[series.length - 1] / (INTERVAL / 1000) : 0
})

function rateText(value: number): string {
  return value >= 10 ? num(Math.round(value)) : value.toFixed(1)
}

const alive = computed(() => data.value?.alive || [])
const busyExecutors = computed(() => alive.value.reduce((n, s) => n + s.busy_executors, 0))
const totalExecutors = computed(() => alive.value.reduce((n, s) => n + s.executors, 0))
const waiting = computed(() => alive.value.reduce((n, s) => n + s.queued_tasks, 0))
const scheduledSoon = computed(() => alive.value.filter(s => s.queued_tasks > 0).length)

const viewOptions = computed(() => [
  { value: 'alive', label: 'Running', count: data.value?.alive.length ?? 0 },
  { value: 'finished', label: 'Recently finished', count: data.value?.finished.length ?? 0 }
])

function isConnection(item: SchedulerSummary): boolean {
  return /^HTTP \d+ /.test(item.name || '')
}

// the busiest first: busy threads, then tasks done in the last interval, then the queue
const filtered = computed(() => {
  const list = (view.value === 'alive' ? data.value?.alive : data.value?.finished) || []
  return [...list].sort(
    (a, b) =>
      b.busy_executors - a.busy_executors ||
      (lastRate.get(b.id) ?? 0) - (lastRate.get(a.id) ?? 0) ||
      b.queued_tasks - a.queued_tasks ||
      (b.total_tasks_completed ?? 0) - (a.total_tasks_completed ?? 0)
  )
})

const paged = computed(() => filtered.value.slice((pageNumber.value - 1) * size.value, pageNumber.value * size.value))
watch([view, size], () => (pageNumber.value = 1))

function stateOf(item: SchedulerSummary): string {
  if (!item.alive) return 'done'
  return item.busy_executors > 0 ? 'busy' : 'idle'
}

const STATE_LABELS: Record<string, string> = { done: 'Finished', busy: 'Busy', idle: 'Idle' }

function stateLabel(item: SchedulerSummary): string {
  return STATE_LABELS[stateOf(item)] || ''
}

/** Segments of the thread rail: one per thread, up to {@link SEATS}. */
function railSize(item: SchedulerSummary): number {
  return Math.min(item.executors, SEATS)
}

/** Lit segments: the busy threads, scaled when there are more threads than segments. */
function railOn(item: SchedulerSummary): number {
  if (item.executors <= SEATS) return item.busy_executors
  return item.busy_executors > 0 ? Math.max(1, Math.round((item.busy_executors / item.executors) * SEATS)) : 0
}

// eslint-disable-next-line @typescript-eslint/no-explicit-any
function average(item: Record<string, any>): string {
  const done = Number(item.total_tasks_completed || 0)
  return done > 0 ? millis(Number(item.total_task_execution_time || 0) / done) : '–'
}

// one scheduler, refreshed while open
const selectedId = ref<number | null>(null)
const detail = ref<SchedulerDetail | null>(null)
const detailError = ref<string | null>(null)
let detailTimer: number | undefined

async function loadDetail() {
  if (selectedId.value === null) return
  try {
    detail.value = await api.scheduler(selectedId.value)
    detailError.value = null
  } catch (e) {
    detailError.value = e instanceof Error ? e.message : String(e)
  }
}

function open(id: number) {
  selectedId.value = id
  detail.value = null
  loadDetail()
  window.clearInterval(detailTimer)
  detailTimer = window.setInterval(() => {
    if (live.value) loadDetail()
  }, 2000)
}

function close() {
  selectedId.value = null
  window.clearInterval(detailTimer)
}

onBeforeUnmount(() => window.clearInterval(detailTimer))

const detailSubtitle = computed(() => (detail.value ? `Scheduler #${detail.value.id}` : ''))

// eslint-disable-next-line @typescript-eslint/no-explicit-any
function busyIn(value: Record<string, any>): number {
  return (value.executors || []).filter((e: { task?: unknown }) => !!e.task).length
}

// eslint-disable-next-line @typescript-eslint/no-explicit-any
const completed = computed<Record<string, any>[]>(() => [...(detail.value?.tasks_completed || [])].reverse())
const slowest = computed(() => Math.max(1, ...completed.value.map(t => Number(t.execution_time || 0))))

function barWidth(value: number | null | undefined): string {
  if (value === null || value === undefined) return '0%'
  return `${Math.max(1.5, (value / slowest.value) * 100)}%`
}

function speedOf(value: number | null | undefined): string {
  const v = Number(value || 0)
  return v >= 1000 ? 'slow' : v >= 100 ? 'medium' : 'fast'
}

/** Task times come in the server's local time, without a zone: compared with the server's own clock. */
function parse(value: unknown): number | null {
  if (typeof value !== 'string') return null
  const time = new Date(value).getTime()
  return Number.isNaN(time) ? null : time
}

function runningFor(start: unknown): string {
  const begin = parse(start)
  const now = parse(detail.value?.now)
  return begin !== null && now !== null ? millis(Math.max(0, now - begin)) : '–'
}

function startsIn(start: unknown): string {
  const begin = parse(start)
  const now = parse(detail.value?.now)
  if (begin === null || now === null) return ''
  const wait = begin - now
  return wait > 0 ? `starts in ${millis(wait)}` : 'due now'
}

function timeOf(start: unknown): string {
  return typeof start === 'string' ? start.slice(11, 19) : ''
}
</script>

<style scoped>
.auto {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: var(--text-sm);
  font-weight: 500;
  color: var(--ink-2);
}

.small {
  font-size: var(--text-xs);
}

.problem {
  color: var(--bad-text);
  font-size: var(--text-sm);
  margin: 0;
}

/* now */
.now {
  display: grid;
  grid-template-columns: repeat(3, minmax(140px, 1fr)) minmax(260px, 2fr);
  gap: 22px;
  align-items: start;
}

.figure {
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.figure strong {
  font-family: var(--font-display);
  font-weight: 600;
  font-size: var(--text-2xl);
  line-height: 1;
  color: var(--info-text);
}

.figure .of {
  font-size: var(--text-lg);
  color: var(--ink-3);
  font-weight: 500;
}

.figure > span {
  font-size: var(--text-sm);
  font-weight: 500;
  color: var(--ink-2);
}

.figure.warn strong {
  color: var(--warn-text);
}

.meter {
  margin-top: 6px;
  height: 7px;
  border-radius: 4px;
  background: var(--surface-2);
  box-shadow: inset 0 0 0 1px var(--line);
  overflow: hidden;
}

.meter .fill {
  display: block;
  height: 100%;
  background: var(--sign-raised);
  border-radius: 4px;
  transition: width 0.4s ease;
}

.activity-head {
  display: flex;
  justify-content: space-between;
  align-items: baseline;
  gap: 10px;
  font-size: var(--text-sm);
  color: var(--ink-2);
  margin-bottom: 4px;
}

.activity-head strong {
  font-size: var(--text-xl);
}

:deep(.spark) {
  display: block;
  width: 100%;
}

:deep(.spark-line) {
  fill: none;
  stroke: var(--sign-raised);
  stroke-width: 2;
  vector-effect: non-scaling-stroke;
  stroke-linejoin: round;
}

:deep(.spark-area) {
  fill: rgba(27, 45, 99, 0.16);
}

/* cards */
.cards {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(310px, 1fr));
  gap: 16px;
}

.card {
  position: relative;
  display: flex;
  flex-direction: column;
  min-width: 0;
  background: var(--surface);
  border: 1px solid var(--line);
  border-radius: 12px;
  box-shadow: var(--shadow-card);
  overflow: hidden;
  cursor: pointer;
  transition: border-color 0.15s ease, box-shadow 0.15s ease, transform 0.15s ease;
}

/* the band on top tells the state at a glance: navy busy, amber with tasks waiting */
.card::before {
  content: '';
  position: absolute;
  inset: 0 0 auto;
  height: 3px;
  background: transparent;
}

.card.busy::before {
  background: var(--sign);
}

.card.queued::before {
  background: var(--warn);
}

.card:hover {
  border-color: var(--line-strong);
  box-shadow: 0 2px 4px rgba(15, 30, 74, 0.12), 0 12px 28px rgba(15, 30, 74, 0.14);
}

@media (prefers-reduced-motion: no-preference) {
  .card:hover {
    transform: translateY(-1px);
  }
}

.card:focus-visible {
  outline: none;
  box-shadow: var(--focus), var(--shadow-card);
}

.card-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
  padding: 16px 16px 0;
}

.card-title {
  min-width: 0;
}

.card-title strong {
  display: block;
  font-size: 16px;
  font-weight: 700;
  color: var(--ink);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.card.done .card-title strong {
  color: var(--ink-2);
}

.card-tags {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin-top: 5px;
}

.id {
  font-size: var(--text-xs);
  font-weight: 500;
  color: var(--ink-3);
  font-variant-numeric: tabular-nums;
}

.tag {
  font-size: 11.5px;
  font-weight: 500;
  padding: 1px 7px;
  border-radius: 5px;
  background: var(--surface-2);
  box-shadow: inset 0 0 0 1px var(--line);
  color: var(--ink-2);
}

.state {
  flex: none;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 4px 10px 4px 8px;
  border-radius: var(--radius-pill);
  background: var(--surface-2);
  box-shadow: inset 0 0 0 1px var(--line);
  color: var(--ink-3);
  font-size: var(--text-xs);
  font-weight: 700;
}

.state .dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: var(--s-none);
}

.state.busy {
  background: var(--sign);
  box-shadow: none;
  color: var(--sign-text);
}

.state.busy .dot {
  background: var(--signal);
  box-shadow: 0 0 0 3px rgba(125, 211, 252, 0.3);
}

.state.done {
  background: transparent;
  box-shadow: inset 0 0 0 1px var(--line-strong);
}

.state.done .dot {
  background: transparent;
  box-shadow: inset 0 0 0 1.5px var(--ink-3);
}

.card-body {
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 14px 16px 12px;
}

.threads-label {
  display: flex;
  justify-content: space-between;
  align-items: baseline;
  gap: 10px;
  margin-bottom: 6px;
  font-size: var(--text-xs);
  font-weight: 500;
  color: var(--ink-3);
}

.threads-label strong {
  font-size: 14px;
  font-weight: 700;
  color: var(--info-text);
}

.rail {
  display: flex;
  gap: 3px;
  height: 10px;
}

.seg {
  flex: 1;
  border-radius: 2px;
  background: #e1e6ef;
}

.seg:first-child {
  border-radius: 5px 2px 2px 5px;
}

.seg:last-child {
  border-radius: 2px 5px 5px 2px;
}

.seg.on {
  background: var(--sign);
}

.doing {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  min-height: 26px;
  align-items: center;
}

.chip {
  display: inline-block;
  max-width: 100%;
  padding: 3px 9px;
  border-radius: 6px;
  background: rgba(125, 211, 252, 0.24);
  box-shadow: inset 0 0 0 1px rgba(47, 120, 214, 0.2);
  color: var(--sign);
  font-size: 12.5px;
  font-weight: 500;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.more {
  font-size: var(--text-xs);
  font-weight: 700;
  color: var(--ink-2);
}

/* the activity of the last 2 minutes runs edge to edge, sitting on the totals */
.card-spark {
  margin: auto -16px -12px;
  width: calc(100% + 32px);
}

.card-spark :deep(.spark-area) {
  fill: rgba(125, 211, 252, 0.3);
}

.mini {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  margin: 0;
  padding: 10px 16px 12px;
  background: var(--surface-2);
  border-top: 1px solid var(--line);
}

.mini div {
  display: flex;
  flex-direction: column-reverse;
  justify-content: flex-end;
  gap: 1px;
  min-width: 0;
  padding-left: 10px;
  border-left: 1px solid var(--line);
}

.mini div:first-child {
  padding-left: 0;
  border-left: none;
}

.mini dt {
  font-size: 11.5px;
  font-weight: 500;
  color: var(--ink-3);
}

.mini dd {
  margin: 0;
  font-size: 15.5px;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}


/* drawer */
.tiles {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 10px;
}

.tiles div {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 10px 12px;
  border: 1px solid var(--line);
  border-radius: 10px;
}

.tiles span {
  font-size: var(--text-xs);
  color: var(--ink-3);
}

.tiles strong {
  font-family: var(--font-display);
  font-weight: 600;
  font-size: 20px;
}

.section {
  font-size: var(--text-lg);
  margin: 22px 0 10px;
}

.executors {
  display: grid;
  gap: 8px;
}

.executor {
  border: 1px solid var(--line);
  border-radius: 10px;
  padding: 10px 12px;
}

.executor.on {
  border-color: var(--sign-raised);
}

.executor-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.executor-task {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 6px;
}

.dot {
  width: 9px;
  height: 9px;
  border-radius: 50%;
  background: var(--line-strong);
}

.executor.on .dot {
  background: var(--ok);
  box-shadow: 0 0 0 3px rgba(46, 156, 106, 0.18);
}

.stack-trace {
  margin-top: 6px;
  font-size: var(--text-xs);
}

.stack-trace summary {
  cursor: pointer;
  color: var(--ink-2);
  font-weight: 500;
}

.stack-trace ol {
  margin: 6px 0 0;
  padding-left: 22px;
  max-height: 240px;
  overflow: auto;
}

.queue {
  list-style: none;
  margin: 0;
  padding: 0;
  display: grid;
  gap: 6px;
}

.queue li {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.push {
  margin-left: auto;
}

.bars {
  list-style: none;
  margin: 0;
  padding: 0;
  display: grid;
  gap: 5px;
}

.bars li {
  display: grid;
  grid-template-columns: minmax(0, 170px) minmax(0, 1fr) 64px 58px;
  align-items: center;
  gap: 10px;
  font-size: var(--text-sm);
}

.bar-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-weight: 500;
}

.bar-track {
  height: 10px;
  border-radius: 5px;
  background: var(--surface-2);
  overflow: hidden;
}

.bar-fill {
  display: block;
  height: 100%;
  border-radius: 5px;
  background: var(--sign-raised);
}

.bar-fill.medium {
  background: var(--warn);
}

.bar-fill.slow {
  background: var(--bad);
}

.bar-value {
  text-align: right;
  font-weight: 600;
  white-space: nowrap;
  color: var(--ok-text);
}

.bar-value.medium {
  color: var(--warn-text);
}

.bar-value.slow {
  color: var(--bad-text);
}

.bar-time {
  text-align: right;
  font-family: var(--font-mono);
}

@media (max-width: 1100px) {
  .now {
    grid-template-columns: repeat(3, 1fr);
  }

  .activity {
    grid-column: 1 / -1;
  }
}

@media (max-width: 620px) {
  .now,
  .tiles {
    grid-template-columns: repeat(2, 1fr);
  }

  .bars li {
    grid-template-columns: minmax(0, 1fr) 70px 56px;
  }

  .bar-time {
    display: none;
  }
}
</style>
