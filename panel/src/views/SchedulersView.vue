<template>
  <div class="stack">
    <div class="toolbar">
      <SegmentedControl v-model="view" :options="viewOptions" label="Running or finished" />
      <input v-model="search" class="input grow" type="search" placeholder="Search name or running task" aria-label="Search" />
      <label class="auto"><input v-model="onlyBusy" type="checkbox" /><span>Only busy</span></label>
      <label class="auto"><input v-model="live" type="checkbox" /><span>Live</span></label>
    </div>

    <p v-if="error" class="problem">{{ error }}</p>

    <PanelCard flush>
      <div class="table-wrap">
        <table class="data">
          <thead>
            <tr>
              <th>Scheduler</th>
              <th>Doing now</th>
              <th class="num">Executors</th>
              <th class="num">Queued</th>
              <th class="num">Completed</th>
              <th class="num">Canceled</th>
              <th class="num">Busy time</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="item in paged" :key="item.id" class="clickable" tabindex="0" @click="open(item.id)" @keydown.enter="open(item.id)">
              <td>
                <strong>{{ item.name || 'Unnamed' }}</strong>
                <div class="muted small">
                  #{{ item.id }}
                  <span v-if="item.virtual_thread" class="tag">virtual threads</span>
                  <span v-if="item.is_dynamic" class="tag">dynamic</span>
                </div>
              </td>
              <td>
                <template v-if="item.running_tasks.length">
                  <span v-for="(task, i) in item.running_tasks.slice(0, 2)" :key="i" class="task">{{ task }}</span>
                  <span v-if="item.running_tasks.length > 2" class="muted small">+{{ item.running_tasks.length - 2 }}</span>
                </template>
                <span v-else class="muted">{{ item.alive ? 'Idle' : 'Finished' }}</span>
              </td>
              <td class="num">
                <span class="busy" :class="{ on: item.busy_executors > 0 }">{{ item.busy_executors }}</span>/{{ item.executors }}
              </td>
              <td class="num">{{ num(item.queued_tasks) }}</td>
              <td class="num">{{ num(item.total_tasks_completed) }}</td>
              <td class="num">{{ num(item.total_tasks_canceled) }}</td>
              <td class="num nowrap">{{ millis(item.total_task_execution_time) }}</td>
            </tr>
          </tbody>
        </table>
        <EmptyState
          v-if="filtered.length === 0"
          :title="view === 'alive' ? 'No running schedulers match' : 'No finished schedulers yet'"
          :text="view === 'finished' ? `The panel keeps the last ${data?.finished_kept ?? 50} schedulers that finished.` : undefined"
        />
      </div>
      <PaginationBar v-model:page="pageNumber" v-model:size="size" :total="filtered.length" />
    </PanelCard>

    <SideDrawer :open="selectedId !== null" :title="detail?.name || 'Scheduler'" :subtitle="detailSubtitle" width="720px" @close="close">
      <p v-if="detailError" class="problem">{{ detailError }}</p>
      <template v-if="detail">
        <dl class="facts">
          <div><dt>State</dt><dd>{{ detail.alive ? 'Running' : 'Finished' }}</dd></div>
          <div><dt>Executors</dt><dd>{{ (detail.executors || []).length }} <span class="muted">peak {{ detail.peak_executors ?? '–' }}</span></dd></div>
          <div><dt>Completed</dt><dd>{{ num(detail.total_tasks_completed) }}</dd></div>
          <div><dt>Scheduled</dt><dd>{{ num(detail.total_tasks_scheduled) }}</dd></div>
          <div><dt>Canceled</dt><dd>{{ num(detail.total_tasks_canceled) }}</dd></div>
          <div><dt>Busy time</dt><dd>{{ millis(detail.total_task_execution_time) }}</dd></div>
        </dl>

        <h3 class="section">Executors</h3>
        <div v-if="(detail.executors || []).length === 0" class="muted">No executor threads.</div>
        <div v-for="executor in detail.executors || []" :key="executor.id" class="executor">
          <div class="executor-head">
            <span class="dot" :class="{ on: !!executor.task }" aria-hidden="true" />
            <strong>{{ executor.name }}</strong>
            <span class="muted small">thread {{ executor.id }}</span>
            <span v-if="executor.is_temporary" class="tag">temporary</span>
            <span v-if="executor.is_retiring" class="tag">retiring</span>
          </div>
          <div v-if="executor.task" class="executor-task">
            Running <strong>{{ executor.task.name || 'a task' }}</strong>
            <span class="muted">since {{ executor.task.start || '–' }}</span>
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

        <h3 class="section">Queued tasks <span class="muted">{{ (detail.tasks || []).length }}</span></h3>
        <TaskTable :tasks="detail.tasks || []" empty="Nothing waiting." />

        <h3 class="section">Last completed tasks <span class="muted">{{ (detail.tasks_completed || []).length }}</span></h3>
        <TaskTable
          :tasks="[...(detail.tasks_completed || [])].reverse()"
          :empty="detail.log_size > 0 ? 'No task completed since the log was turned on.' : 'The task log is off for this scheduler.'"
        />
      </template>
    </SideDrawer>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import PanelCard from '@/components/ui/PanelCard.vue'
import PaginationBar from '@/components/ui/PaginationBar.vue'
import SegmentedControl from '@/components/ui/SegmentedControl.vue'
import EmptyState from '@/components/ui/EmptyState.vue'
import SideDrawer from '@/components/ui/SideDrawer.vue'
import TaskTable from '@/components/ui/TaskTable.vue'
import { api, SchedulerDetail, Schedulers } from '@/api'
import { usePolling } from '@/composables/usePolling'
import { millis, num } from '@/format'

const view = ref('alive')
const search = ref('')
const onlyBusy = ref(false)
const live = ref(true)
const pageNumber = ref(1)
const size = ref(25)

const { data, error } = usePolling<Schedulers>(() => api.schedulers(), 3000, live)

const viewOptions = computed(() => [
  { value: 'alive', label: 'Running', count: data.value?.alive.length ?? 0 },
  { value: 'finished', label: 'Recently finished', count: data.value?.finished.length ?? 0 }
])

const filtered = computed(() => {
  const list = (view.value === 'alive' ? data.value?.alive : data.value?.finished) || []
  const needle = search.value.trim().toLowerCase()
  return list.filter(
    s =>
      (!onlyBusy.value || s.busy_executors > 0) &&
      (!needle || (s.name || '').toLowerCase().includes(needle) || s.running_tasks.some(t => t.toLowerCase().includes(needle)))
  )
})

const paged = computed(() => filtered.value.slice((pageNumber.value - 1) * size.value, pageNumber.value * size.value))
watch([view, search, onlyBusy, size], () => (pageNumber.value = 1))

// details, refreshed while open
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

.tag {
  margin-left: 6px;
  font-size: 11px;
  font-weight: 600;
  padding: 1px 6px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--line-strong);
  color: var(--ink-2);
}

.task {
  display: inline-block;
  margin: 1px 6px 1px 0;
  padding: 2px 8px;
  border-radius: 6px;
  background: rgba(15, 30, 74, 0.07);
  color: var(--sign);
  font-weight: 500;
  font-size: var(--text-sm);
}

.busy.on {
  color: var(--sign);
  font-weight: 700;
}

.problem {
  color: var(--bad);
  font-size: var(--text-sm);
  margin: 0;
}

.facts {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 12px;
  margin: 0 0 6px;
}

.facts dt {
  font-size: var(--text-xs);
  color: var(--ink-3);
}

.facts dd {
  margin: 2px 0 0;
  font-family: var(--font-display);
  font-weight: 600;
  font-size: 19px;
}

.section {
  font-size: var(--text-lg);
  margin: 22px 0 10px;
}

.executor {
  border: 1px solid var(--line);
  border-radius: 10px;
  padding: 10px 12px;
  margin-bottom: 8px;
}

.executor-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.executor-task {
  margin-top: 4px;
  font-size: var(--text-sm);
}

.dot {
  width: 9px;
  height: 9px;
  border-radius: 50%;
  background: var(--line-strong);
}

.dot.on {
  background: var(--ok);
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
</style>
