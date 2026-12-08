<template>
  <div class="stack">
    <div class="toolbar">
      <span class="muted small grow">
        <template v-if="data">Updated {{ clock(updatedAt) }}</template>
      </span>
      <label class="auto"><input v-model="live" type="checkbox" /><span>Live</span></label>
    </div>

    <p v-if="error" class="problem">{{ error }}</p>

    <!-- the ports -->
    <div class="ports">
      <PanelCard v-for="server in servers" :key="server.kind" :title="`${server.kind === 'https' ? 'HTTPS' : 'HTTP'} port ${server.port}`" :subtitle="serverSubtitle(server)">
        <template #actions>
          <span class="state" :class="server.running ? 'up' : 'down'">
            <span class="dot" aria-hidden="true" />{{ server.running ? 'Listening' : 'Stopped' }}
          </span>
        </template>

        <div class="counters">
          <div><strong>{{ num(server.http_clients) }}</strong><span>HTTP open</span></div>
          <div><strong>{{ num(server.websocket_clients) }}</strong><span>WebSocket</span></div>
          <div><strong>{{ num(server.http2_connections) }}</strong><span>HTTP/2</span></div>
          <div><strong>{{ num(server.idle_connections) }}</strong><span>Idle keep-alive</span></div>
          <div><strong>{{ num(server.trusted_connections) }}</strong><span>Trusted</span></div>
          <div :class="{ warn: server.queued_http_clients > 0 }"><strong>{{ num(server.queued_http_clients) }}</strong><span>Waiting</span></div>
        </div>

        <div class="tags">
          <span class="tag">{{ server.http2 ? 'HTTP/2 on' : 'HTTP/2 off' }}</span>
          <span class="tag">{{ server.keep_alive ? 'Keep-alive on' : 'Keep-alive off' }}</span>
          <span v-if="server.virtual_thread" class="tag">Virtual threads</span>
          <template v-if="server.tls">
            <span v-for="protocol in server.tls_protocols || []" :key="protocol" class="tag">{{ protocol }}</span>
            <span class="tag">{{ server.tls_cipher_suites }} cipher suites</span>
          </template>
        </div>

        <div class="groups">
          <section>
            <h3>Since the start</h3>
            <dl class="kv">
              <div><dt>Connections accepted</dt><dd>{{ num(server.connections) }}</dd></div>
              <div><dt>HTTP connections</dt><dd>{{ num(server.total_http_clients) }}</dd></div>
              <div><dt>WebSockets</dt><dd>{{ num(server.total_websocket_clients) }}</dd></div>
              <div><dt>Refused (limits)</dt><dd :class="{ bad: refused(server) > 0 }">{{ num(refused(server)) }}</dd></div>
              <div><dt>Had to wait</dt><dd>{{ num(server.total_queued_connections + server.total_queued_http_clients) }}</dd></div>
              <div><dt>Write timeouts</dt><dd>{{ num(server.total_write_timeouts) }}</dd></div>
              <div><dt>Closed for being too slow</dt><dd>{{ num(server.total_min_rate_closes) }}</dd></div>
            </dl>
          </section>
          <section>
            <h3>Limits</h3>
            <dl class="kv">
              <div><dt>Connections</dt><dd>{{ num(server.max_http_clients) }} HTTP, {{ num(server.max_websocket_clients) }} WebSocket</dd></div>
              <div><dt>Per IP</dt><dd>{{ limit(server.max_connections_per_ip) }} <span class="muted">+{{ num(server.max_queued_connections_per_ip) }} waiting</span></dd></div>
              <div><dt>Waiting, at most</dt><dd>{{ num(server.max_queued_http_clients) }}</dd></div>
              <div><dt>Header size</dt><dd>{{ bytes(server.max_header_length) }}</dd></div>
              <div><dt>Body size</dt><dd>{{ bytes(server.max_body_length) }}</dd></div>
              <div><dt>Addresses being counted</dt><dd>{{ num(server.tracked_ips) }}</dd></div>
              <div><dt>Trusted proxies</dt><dd>{{ server.trusted_proxies.length ? server.trusted_proxies.join(', ') : 'None' }}</dd></div>
            </dl>
          </section>
          <section>
            <h3>Timeouts</h3>
            <dl class="kv">
              <div><dt>Request header</dt><dd>{{ time(server.header_timeout) }}</dd></div>
              <div><dt>Request body</dt><dd>{{ time(server.body_timeout) }}</dd></div>
              <div><dt>Keep-alive</dt><dd>{{ time(server.keep_alive_timeout) }} <span class="muted">up to {{ num(server.max_keep_alive_requests) }} requests</span></dd></div>
              <div><dt>Write</dt><dd>{{ time(server.write_timeout) }}</dd></div>
              <div><dt>WebSocket write</dt><dd>{{ time(server.websocket_write_timeout) }}</dd></div>
              <div><dt>Slowest client allowed</dt><dd>{{ rate(server) }}</dd></div>
            </dl>
          </section>
        </div>
      </PanelCard>

      <PanelCard v-if="data && !hasHttps" title="HTTPS" subtitle="Off: the HTTPS port opens when an app has ssl">
        <EmptyState title="No HTTPS port" text="Add &quot;ssl&quot; to an app in the settings to open it (with certbot or a keystore of your own)." />
      </PanelCard>
    </div>

    <!-- the machine -->
    <PanelCard v-if="system" title="Machine and Java" :subtitle="`${system.host ? system.host + ', ' : ''}${system.os} (${system.arch}), ${system.cores} cores`">
      <div class="machine">
        <div class="meters">
          <div v-if="system.cpu_system !== undefined" class="meter-row">
            <div class="meter-label"><span>CPU of the machine</span><strong>{{ percent(system.cpu_system) }}</strong></div>
            <Meter :value="system.cpu_system" />
          </div>
          <div v-if="system.cpu_process !== undefined" class="meter-row">
            <div class="meter-label"><span>CPU of this program</span><strong>{{ percent(system.cpu_process) }}</strong></div>
            <Meter :value="system.cpu_process" />
          </div>
          <div v-if="system.memory" class="meter-row">
            <div class="meter-label">
              <span>Memory of the machine</span>
              <strong>{{ bytes(system.memory.total - system.memory.free) }} <span class="muted">of {{ bytes(system.memory.total) }}</span></strong>
            </div>
            <Meter :value="(system.memory.total - system.memory.free) / system.memory.total" />
          </div>
          <div class="meter-row">
            <div class="meter-label">
              <span>Java memory (heap)</span>
              <strong>{{ bytes(system.java_memory.heap_used) }} <span class="muted">of {{ bytes(system.java_memory.heap_max) }}</span></strong>
            </div>
            <Meter :value="system.java_memory.heap_max > 0 ? system.java_memory.heap_used / system.java_memory.heap_max : 0" />
          </div>
          <div v-if="system.memory && system.memory.swap_total > 0" class="meter-row">
            <div class="meter-label">
              <span>Swap</span>
              <strong>{{ bytes(system.memory.swap_total - system.memory.swap_free) }} <span class="muted">of {{ bytes(system.memory.swap_total) }}</span></strong>
            </div>
            <Meter :value="(system.memory.swap_total - system.memory.swap_free) / system.memory.swap_total" />
          </div>
          <div v-for="disk in system.disks" :key="disk.path" class="meter-row">
            <div class="meter-label">
              <span>Disk <span class="mono">{{ disk.path }}</span></span>
              <strong>{{ bytes(disk.total - disk.free) }} <span class="muted">of {{ bytes(disk.total) }}</span></strong>
            </div>
            <Meter :value="(disk.total - disk.free) / disk.total" />
          </div>
        </div>

        <dl class="kv facts">
          <div><dt>Running for</dt><dd>{{ duration(system.uptime_ms) }} <span class="muted">since {{ dateTime(system.started_at) }}</span></dd></div>
          <div><dt>Java</dt><dd>{{ system.java }}</dd></div>
          <div><dt>Process</dt><dd>PID {{ system.pid }}</dd></div>
          <div><dt>Load average</dt><dd>{{ system.load_average >= 0 ? system.load_average.toFixed(2) : '–' }}</dd></div>
          <div v-if="system.cpu_time_ms !== undefined"><dt>CPU time used</dt><dd>{{ duration(system.cpu_time_ms) }}</dd></div>
          <div><dt>Java memory outside the heap</dt><dd>{{ bytes(system.java_memory.non_heap_used) }}</dd></div>
          <div v-for="gc in system.gc" :key="gc.name">
            <dt>Garbage collector {{ gc.name }}</dt>
            <dd>{{ num(gc.count) }} runs <span class="muted">{{ millis(gc.time_ms) }} in all</span></dd>
          </div>
        </dl>
      </div>
    </PanelCard>

    <!-- the threads -->
    <PanelCard flush title="Threads" :subtitle="threadsSubtitle">
      <div class="thread-tools">
        <SegmentedControl v-model="state" :options="stateOptions" label="Thread state" />
        <input v-model="search" class="input grow" type="search" placeholder="Search thread name" aria-label="Search thread name" />
        <select v-model="sort" class="select" aria-label="Order">
          <option value="cpu">Most CPU first</option>
          <option value="name">By name</option>
        </select>
      </div>
      <p v-if="threadsError" class="problem pad">{{ threadsError }}</p>
      <div class="table-wrap">
        <table class="data">
          <thead>
            <tr>
              <th>Thread</th>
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
              <td><span class="thread-state" :class="stateClass(item.state)"><span class="dot" aria-hidden="true" />{{ stateName(item.state) }}</span></td>
              <td class="num nowrap">{{ item.cpu_ms >= 0 ? millis(item.cpu_ms) : '–' }}</td>
              <td class="num">{{ num(item.blocked_count) }}</td>
              <td class="num">{{ num(item.waited_count) }}</td>
              <td class="mono small lock" :title="item.lock || ''">{{ shortLock(item.lock) }}</td>
            </tr>
          </tbody>
        </table>
        <EmptyState v-if="threads && threads.items.length === 0" title="No thread matches" />
      </div>
      <PaginationBar v-model:page="pageNumber" v-model:size="size" :total="threads?.total || 0" />
      <p class="muted small pad">
        Requests run on virtual threads, which the JVM does not list: they run on the ForkJoinPool workers shown here.
      </p>
    </PanelCard>

    <SideDrawer :open="selectedId !== null" :title="detail?.name || 'Thread'" :subtitle="detail ? `Thread #${detail.id}` : ''" width="760px" @close="close">
      <p v-if="detailError" class="problem">{{ detailError }}</p>
      <template v-if="detail">
        <dl class="drawer-facts">
          <div><dt>State</dt><dd><span class="thread-state" :class="stateClass(detail.state)"><span class="dot" aria-hidden="true" />{{ stateName(detail.state) }}</span></dd></div>
          <div><dt>CPU time</dt><dd>{{ detail.cpu_ms >= 0 ? millis(detail.cpu_ms) : '–' }} <span v-if="detail.user_ms >= 0" class="muted">{{ millis(detail.user_ms) }} user</span></dd></div>
          <div><dt>Blocked</dt><dd>{{ num(detail.blocked_count) }} times</dd></div>
          <div><dt>Waited</dt><dd>{{ num(detail.waited_count) }} times</dd></div>
          <div><dt>Kind</dt><dd>{{ detail.daemon ? 'Daemon' : 'Normal' }}, priority {{ detail.priority }}</dd></div>
          <div><dt>Running native code</dt><dd>{{ detail.in_native ? 'Yes' : 'No' }}</dd></div>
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
import { computed, defineComponent, h, onBeforeUnmount, ref, watch } from 'vue'
import PanelCard from '@/components/ui/PanelCard.vue'
import PaginationBar from '@/components/ui/PaginationBar.vue'
import SegmentedControl from '@/components/ui/SegmentedControl.vue'
import EmptyState from '@/components/ui/EmptyState.vue'
import SideDrawer from '@/components/ui/SideDrawer.vue'
import { api, ServerInfo, ServerOverview, ThreadDetail, ThreadsPage } from '@/api'
import { usePolling } from '@/composables/usePolling'
import { bytes, clock, dateTime, duration, millis, num } from '@/format'

/** A thin bar for a share between 0 and 1; amber above 75%, red above 90%. */
const Meter = defineComponent({
  props: { value: { type: Number, required: true } },
  setup(props) {
    return () => {
      const share = Math.max(0, Math.min(1, Number.isFinite(props.value) ? props.value : 0))
      const level = share >= 0.9 ? 'bad' : share >= 0.75 ? 'warn' : ''
      return h('div', { class: 'meter', role: 'presentation' }, [h('span', { class: ['fill', level], style: { width: `${share * 100}%` } })])
    }
  }
})

const live = ref(true)
const { data, error, updatedAt } = usePolling<ServerOverview>(() => api.server(), 4000, live)

const servers = computed(() => data.value?.servers || [])
const hasHttps = computed(() => servers.value.some(s => s.kind === 'https'))
const system = computed(() => data.value?.system || null)

function serverSubtitle(server: ServerInfo): string {
  const where = server.address && server.address !== '0.0.0.0' && server.address !== '::' ? `on ${server.address}` : 'on every address'
  return `Listening ${where}${server.state ? `, accept thread ${server.state.toLowerCase().replace('_', ' ')}` : ''}`
}

function refused(server: ServerInfo): number {
  return server.total_rejected_connections + server.total_rejected_http_clients
}

function limit(value: number): string {
  return value > 0 ? num(value) : 'No limit'
}

function time(ms: number): string {
  if (!ms || ms <= 0) return 'No limit'
  if (ms >= 60_000 && ms % 60_000 === 0) return `${ms / 60_000} min`
  if (ms % 1000 === 0) return `${ms / 1000} s`
  return `${ms} ms`
}

function rate(server: ServerInfo): string {
  if (server.min_read_rate <= 0 && server.min_write_rate <= 0) return 'No minimum'
  return `${bytes(server.min_read_rate)}/s in, ${bytes(server.min_write_rate)}/s out, after ${time(server.min_data_rate_grace_period)}`
}

function percent(value: number | undefined): string {
  return value === undefined || value < 0 ? '–' : `${Math.round(value * 100)}%`
}

// threads
const state = ref('')
const search = ref('')
const sort = ref('cpu')
const pageNumber = ref(1)
const size = ref(50)
const threads = ref<ThreadsPage | null>(null)
const threadsError = ref<string | null>(null)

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
  const summary = threads.value?.summary || data.value?.threads
  if (!summary) return 'Threads of the JVM'
  return `${num(summary.live)} live, ${num(summary.daemon)} daemon, peak ${num(summary.peak)}, ${num(summary.started)} started since the start`
})

async function loadThreads() {
  try {
    threads.value = await api.threads({ page: pageNumber.value, size: size.value, q: search.value.trim(), state: state.value, sort: sort.value })
    threadsError.value = null
  } catch (e) {
    threadsError.value = e instanceof Error ? e.message : String(e)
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

let searchTimer: number | undefined
watch([state, sort, size], firstPage)
watch(search, () => {
  window.clearTimeout(searchTimer)
  searchTimer = window.setTimeout(firstPage, 250)
})
watch(pageNumber, () => loadThreads())
// the threads follow the same refresh as the rest of the screen
watch(updatedAt, () => loadThreads(), { immediate: true })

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
  window.clearTimeout(searchTimer)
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
  color: var(--bad);
  font-size: var(--text-sm);
  margin: 0;
}

.pad {
  padding: 0 18px 14px;
}

.ports {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(460px, 1fr));
  gap: 18px;
}

.state {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  font-weight: 600;
  font-size: var(--text-sm);
}

.state .dot,
.thread-state .dot {
  width: 9px;
  height: 9px;
  border-radius: 50%;
  background: var(--s-none);
}

.state.up .dot {
  background: var(--ok);
  box-shadow: 0 0 0 3px rgba(46, 156, 106, 0.18);
}

.state.down {
  color: var(--bad);
}

.state.down .dot {
  background: var(--bad);
}

.counters {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: 8px;
  padding: 4px 0 12px;
  border-bottom: 1px solid var(--line);
}

.counters div {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.counters strong {
  font-family: var(--font-display);
  font-weight: 600;
  font-size: var(--text-xl);
  line-height: 1.1;
  color: var(--sign);
}

.counters span {
  font-size: var(--text-xs);
  color: var(--ink-3);
}

.counters .warn strong {
  color: var(--warn);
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

.groups {
  display: grid;
  grid-template-columns: 1fr;
  gap: 4px;
}

.groups h3 {
  font-size: var(--text-md);
  margin: 14px 0 4px;
}

.kv {
  margin: 0;
}

.kv div {
  display: flex;
  justify-content: space-between;
  gap: 16px;
  padding: 6px 0;
  border-bottom: 1px dashed var(--line);
}

.kv div:last-child {
  border-bottom: none;
}

.kv dt {
  color: var(--ink-2);
  font-size: var(--text-sm);
}

.kv dd {
  margin: 0;
  text-align: right;
  font-weight: 600;
  font-size: var(--text-sm);
  overflow-wrap: anywhere;
}

.kv dd.bad {
  color: var(--bad);
}

.machine {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1fr);
  gap: 28px;
}

.meters {
  display: grid;
  gap: 14px;
  align-content: start;
}

.meter-label {
  display: flex;
  justify-content: space-between;
  gap: 12px;
  font-size: var(--text-sm);
  color: var(--ink-2);
  margin-bottom: 6px;
}

.meter-label strong {
  color: var(--ink);
  font-weight: 600;
}

.meter-label .muted {
  font-weight: 500;
}

:deep(.meter) {
  height: 8px;
  border-radius: 4px;
  background: var(--surface-2);
  box-shadow: inset 0 0 0 1px var(--line);
  overflow: hidden;
}

:deep(.meter .fill) {
  display: block;
  height: 100%;
  border-radius: 4px;
  background: var(--sign-raised);
  transition: width 0.4s ease;
}

:deep(.meter .fill.warn) {
  background: var(--warn);
}

:deep(.meter .fill.bad) {
  background: var(--bad);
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

.thread-state {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  font-weight: 600;
  font-size: var(--text-sm);
  white-space: nowrap;
}

.thread-state.run .dot {
  background: var(--ok);
}

.thread-state.blocked {
  color: var(--bad);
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
  color: var(--sign);
  font-weight: 600;
}

@media (max-width: 1100px) {
  .machine {
    grid-template-columns: 1fr;
  }

  .counters {
    grid-template-columns: repeat(3, minmax(0, 1fr));
    row-gap: 12px;
  }
}

@media (max-width: 560px) {
  .ports {
    grid-template-columns: 1fr;
  }

  .drawer-facts {
    grid-template-columns: repeat(2, 1fr);
  }
}
</style>
