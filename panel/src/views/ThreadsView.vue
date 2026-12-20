<template>
  <div class="stack">
    <p v-if="threadsError" class="problem">{{ threadsError }}</p>

    <PanelCard flush title="Threads" :subtitle="threadsSubtitle">
      <div class="thread-tools">
        <SegmentedControl v-model="state" :options="stateOptions" label="Thread state" />
        <label class="auto push"><input v-model="live" type="checkbox" /><span>Live</span></label>
      </div>
      <div class="table-wrap" :class="{ busy: threadsPending && threads }">
        <table class="data">
          <thead>
            <tr>
              <th>Thread</th>
              <th>Origin</th>
              <th>State</th>
              <th class="num">CPU time</th>
              <th class="num">Blocked</th>
              <th class="num">Waited</th>
              <th>Waiting on</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="item in threads?.items || []" :key="item.id" class="clickable" tabindex="0" @click="open(item.id)" @keydown.enter="open(item.id)">
              <td>
                <strong class="thread-name">{{ item.name }}</strong>
                <div class="muted small">
                  #{{ item.id }}<span v-if="item.daemon" class="tag light">daemon</span><span v-if="item.priority !== 5" class="tag light">priority {{ item.priority }}</span>
                </div>
              </td>
              <td>
                <span v-if="item.origin" class="origin" :class="item.origin" :title="originHint(item)">{{ originName(item.origin) }}</span>
              </td>
              <td><span class="thread-state" :class="stateClass(item.state)"><span class="dot" aria-hidden="true" />{{ stateName(item.state) }}</span></td>
              <td class="num nowrap strong t-info">{{ item.cpu_ms >= 0 ? millis(item.cpu_ms) : '–' }}</td>
              <td class="num" :class="countClass(item.blocked_count, 't-warn')">{{ num(item.blocked_count) }}</td>
              <td class="num">{{ num(item.waited_count) }}</td>
              <td class="mono small lock" :title="item.lock || ''">{{ shortLock(item.lock) }}</td>
            </tr>
          </tbody>
        </table>
        <div v-if="!threads && !threadsError" class="skeleton-pad"><SkeletonBlock kind="rows" :count="10" height="380px" /></div>
        <EmptyState v-if="threads && threads.items.length === 0" title="No thread in this state" />
      </div>
      <PaginationBar v-model:page="pageNumber" v-model:size="size" :total="threads?.total || 0" />
      <p class="muted small pad">
        Native: a thread the JVM creates by itself (references, signals, the I/O pollers such as MasterPoller, the ForkJoinPool workers
        that carry the virtual threads). Requests run on virtual threads, which the JVM does not list: they run on those workers.
      </p>
    </PanelCard>

    <SideDrawer :open="selectedId !== null" :title="detail?.name || 'Thread'" :subtitle="detail ? `Thread #${detail.id}` : ''" width="760px" @close="close">
      <p v-if="detailError" class="problem">{{ detailError }}</p>
      <p v-else-if="!detail" class="drawer-loading"><span class="spin" aria-hidden="true" /> Loading the thread…</p>
      <template v-if="detail">
        <dl class="drawer-facts">
          <div><dt>State</dt><dd><span class="thread-state" :class="stateClass(detail.state)"><span class="dot" aria-hidden="true" />{{ stateName(detail.state) }}</span></dd></div>
          <div><dt>CPU time</dt><dd class="t-info">{{ detail.cpu_ms >= 0 ? millis(detail.cpu_ms) : '–' }} <span v-if="detail.user_ms >= 0" class="muted">{{ millis(detail.user_ms) }} user</span></dd></div>
          <div><dt>Blocked</dt><dd :class="countClass(detail.blocked_count, 't-warn')">{{ num(detail.blocked_count) }} times</dd></div>
          <div><dt>Waited</dt><dd>{{ num(detail.waited_count) }} times</dd></div>
          <div><dt>Kind</dt><dd>{{ detail.daemon ? 'Daemon' : 'Normal' }}, priority {{ detail.priority }}</dd></div>
          <div><dt>Running native code</dt><dd>{{ detail.in_native ? 'Yes' : 'No' }}</dd></div>
          <div v-if="detail.origin">
            <dt>Created by</dt>
            <dd><span class="origin" :class="detail.origin" :title="originHint(detail)">{{ originName(detail.origin) }}</span> <span class="muted small">{{ detail.origin === 'jvm' ? 'the JVM' : 'Star' }}, group {{ detail.group || '–' }}</span></dd>
          </div>
        </dl>
        <p v-if="detail.lock" class="lock-line">
          Waiting on <span class="mono">{{ detail.lock }}</span>
          <template v-if="detail.lock_owner">, held by <a href="#" @click.prevent="detail.lock_owner_id !== null && open(detail.lock_owner_id)">{{ detail.lock_owner }}</a></template>
        </p>
        <h3 class="section">Stack <span class="muted">{{ detail.stack.length }} frames<template v-if="detail.stack_cut"> (the first ones)</template></span></h3>
        <ol class="frames">
          <li v-for="(frame, i) in detail.stack" :key="i" class="mono" :class="{ own: isOwn(frame.class) }">
            {{ frame.class }}.{{ frame.method }}<span class="muted">({{ frame.native ? 'native' : `${frame.file || '?'}:${frame.line}` }})</span>
          </li>
        </ol>
        <p v-if="detail.stack.length === 0" class="muted">No stack (the thread is not running Java code).</p>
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
import SkeletonBlock from '@/components/ui/SkeletonBlock.vue'
import { api, ThreadDetail, ThreadsPage } from '@/api'
import { countClass, millis, num } from '@/format'

const live = ref(true)

// threads
const state = ref('')
const pageNumber = ref(1)
const size = ref(50)
const threads = ref<ThreadsPage | null>(null)
const threadsError = ref<string | null>(null)
// a load the screen asked for (state, page, size): the list shows that it is loading
const threadsPending = ref(false)
let lastLoad = 0

const STATE_NAMES: Record<string, string> = {
  RUNNABLE: 'Running',
  BLOCKED: 'Blocked',
  WAITING: 'Waiting',
  TIMED_WAITING: 'Sleeping',
  NEW: 'New',
  TERMINATED: 'Ended'
}

function stateName(value: string): string {
  return STATE_NAMES[value] || value
}

function stateClass(value: string): string {
  return value === 'RUNNABLE' ? 'run' : value === 'BLOCKED' ? 'blocked' : 'idle'
}

const stateOptions = computed(() => {
  const counts: Record<string, number> = threads.value?.states || {}
  const all = Object.values(counts).reduce((n, c) => n + c, 0)
  return [
    { value: '', label: 'All', count: all },
    { value: 'RUNNABLE', label: 'Running', count: counts.RUNNABLE ?? 0 },
    { value: 'BLOCKED', label: 'Blocked', count: counts.BLOCKED ?? 0 },
    { value: 'WAITING', label: 'Waiting', count: counts.WAITING ?? 0 },
    { value: 'TIMED_WAITING', label: 'Sleeping', count: counts.TIMED_WAITING ?? 0 }
  ]
})

const threadsSubtitle = computed(() => {
  const summary = threads.value?.summary
  if (!summary) return 'Threads of the JVM'
  const origins = threads.value?.origins
  const split = origins ? ` (${num(origins.jvm)} native, ${num(origins.app)} of Star)` : ''
  return `${num(summary.live)} live${split}, ${num(summary.daemon)} daemon, peak ${num(summary.peak)}, ${num(summary.started)} started since the start`
})

function originName(origin: string): string {
  return origin === 'jvm' ? 'Native' : 'Star'
}

function originHint(item: { origin?: string | null; group?: string | null }): string {
  const group = item.group ? ` (group ${item.group})` : ''
  return item.origin === 'jvm' ? `Native: created by the JVM itself, not by Star${group}` : `Created by Star${group}`
}

async function loadThreads(asked = true) {
  const mine = ++lastLoad
  if (asked) threadsPending.value = true
  try {
    const answer = await api.threads({ page: pageNumber.value, size: size.value, state: state.value, sort: 'cpu' })
    if (mine !== lastLoad) return // a newer load was asked
    threads.value = answer
    threadsError.value = null
  } catch (e) {
    if (mine === lastLoad) threadsError.value = e instanceof Error ? e.message : String(e)
  } finally {
    if (mine === lastLoad) threadsPending.value = false
  }
}

/** Back to the first page (whose watcher loads), or loads again when already there. */
function firstPage() {
  if (pageNumber.value !== 1) {
    pageNumber.value = 1
  } else {
    loadThreads()
  }
}

watch([state, size], firstPage)
watch(pageNumber, () => loadThreads())
// refreshed every 4 seconds while Live is on and the tab is visible
loadThreads()
const timer = window.setInterval(() => {
  if (live.value && document.visibilityState === 'visible' && !threadsPending.value) loadThreads(false)
}, 4000)

function shortLock(lock: string | null): string {
  if (!lock) return ''
  const at = lock.indexOf('@')
  const name = at > 0 ? lock.slice(0, at) : lock
  return name.slice(name.lastIndexOf('.') + 1)
}

function isOwn(className: string): boolean {
  return className.startsWith('github.alexoz') || className.startsWith('proxyserver.')
}

// one thread, refreshed while open
const selectedId = ref<number | null>(null)
const detail = ref<ThreadDetail | null>(null)
const detailError = ref<string | null>(null)
let detailTimer: number | undefined

async function loadDetail() {
  if (selectedId.value === null) return
  try {
    detail.value = await api.thread(selectedId.value)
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

onBeforeUnmount(() => {
  window.clearInterval(detailTimer)
  window.clearInterval(timer)
})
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

.pad {
  padding: 0 18px 14px;
}

.tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  padding: 12px 0 4px;
}

.tag {
  font-size: 11.5px;
  font-weight: 600;
  padding: 2px 8px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--line-strong);
  color: var(--ink-2);
  white-space: nowrap;
}

.tag.light {
  margin-left: 6px;
  border-color: transparent;
  background: var(--surface-2);
  font-weight: 500;
}

.thread-tools {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: center;
  padding: 0 18px 14px;
}

.thread-tools .grow {
  flex: 1;
  min-width: 180px;
}

.thread-name {
  overflow-wrap: anywhere;
}

.origin {
  display: inline-block;
  font-size: 11.5px;
  font-weight: 600;
  line-height: 1;
  padding: 4px 8px;
  border-radius: var(--radius-pill);
  white-space: nowrap;
}

/* the JVM's own threads stand out */
.origin.jvm {
  background: var(--sign);
  color: var(--sign-text);
}

.origin.app {
  border: 1px solid var(--line-strong);
  color: var(--ink-2);
  padding: 3px 7px;
}

.thread-state {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  font-weight: 600;
  font-size: var(--text-sm);
  white-space: nowrap;
}

.thread-state.run {
  color: var(--ok-text);
}

.thread-state.run .dot {
  background: var(--ok);
}

.thread-state.blocked {
  color: var(--bad-text);
}

.thread-state.blocked .dot {
  background: var(--bad);
}

.thread-state.idle {
  color: var(--ink-2);
  font-weight: 500;
}

.lock {
  max-width: 220px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--ink-2);
}

.drawer-facts {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 14px;
  margin: 0 0 12px;
}

.drawer-facts dt {
  font-size: var(--text-xs);
  color: var(--ink-3);
}

.drawer-facts dd {
  margin: 3px 0 0;
  font-weight: 600;
}

.lock-line {
  font-size: var(--text-sm);
  background: var(--surface-2);
  border: 1px solid var(--line);
  border-radius: 8px;
  padding: 8px 10px;
  overflow-wrap: anywhere;
}

.section {
  font-size: var(--text-lg);
  margin: 18px 0 8px;
}

.frames {
  margin: 0;
  padding-left: 30px;
  font-size: 12.5px;
  line-height: 1.65;
}

.frames li {
  overflow-wrap: anywhere;
  color: var(--ink-2);
}

.frames li.own {
  color: var(--info-text);
  font-weight: 600;
}

.thread-state .dot {
  width: 9px;
  height: 9px;
  border-radius: 50%;
  background: var(--s-none);
}

.push {
  margin-left: auto;
}

.strong {
  font-weight: 600;
}

@media (max-width: 560px) {
  .drawer-facts {
    grid-template-columns: repeat(2, 1fr);
  }
}
</style>
