<template>
  <div class="stack">
    <div class="toolbar">
      <SegmentedControl v-model="view" :options="viewOptions" label="Open or closed" />
      <SegmentedControl v-model="kind" :options="kindOptions" label="Protocol" />
      <input v-model="search" class="input grow" type="search" placeholder="Search IP, path or host" aria-label="Search" />
      <select v-model="port" class="select" aria-label="Port">
        <option value="">All ports</option>
        <option v-for="p in ports" :key="p" :value="String(p)">Port {{ p }}</option>
      </select>
      <label class="auto"><input v-model="live" type="checkbox" /><span>Live</span></label>
    </div>

    <p v-if="error" class="problem">{{ error }}</p>

    <PanelCard flush>
      <div class="table-wrap">
        <table v-if="view === 'open'" class="data">
          <thead>
            <tr>
              <th>Protocol</th>
              <th>Client</th>
              <th>Current request</th>
              <th class="num">Port</th>
              <th class="num">Open for</th>
              <th class="num">Requests</th>
              <th class="num">Last status</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="item in pagedOpen" :key="`${item.server_port}-${item.id}`">
              <td><span class="kind" :class="item.kind">{{ kindLabel(item.kind) }}</span><span v-if="item.tls" class="tls">TLS</span></td>
              <td class="small nowrap"><IpAddress :ip="item.ip" :place="item.place" /></td>
              <td>
                <div v-if="item.path" class="truncate"><strong :class="verbClass(item.method)">{{ item.method }}</strong> {{ item.path }}</div>
                <div v-else class="muted">Waiting for a request</div>
                <div v-if="item.host" class="muted small">{{ item.host }}</div>
              </td>
              <td class="num">{{ item.server_port }}</td>
              <td class="num nowrap t-info">{{ duration(item.duration_ms) }}</td>
              <td class="num">{{ num(item.requests) }}</td>
              <td class="num strong" :class="codeClass(item.status)">{{ item.status > 0 ? item.status : '–' }}</td>
            </tr>
          </tbody>
        </table>

        <table v-else class="data">
          <thead>
            <tr>
              <th>Protocol</th>
              <th>Client</th>
              <th>Last request</th>
              <th>Ended</th>
              <th class="num">Lasted</th>
              <th class="num">Requests</th>
              <th>How it ended</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="item in pagedClosed" :key="`${item.server_port}-${item.id}`">
              <td><span class="kind" :class="item.kind">{{ kindLabel(item.kind) }}</span><span v-if="item.tls" class="tls">TLS</span></td>
              <td class="small nowrap"><IpAddress :ip="item.address" :place="item.place" /></td>
              <td>
                <div v-if="item.path" class="truncate"><strong :class="verbClass(item.method)">{{ item.method }}</strong> {{ item.path }} <strong v-if="item.status > 0" :class="codeClass(item.status)">{{ item.status }}</strong></div>
                <div v-else class="muted">No request</div>
              </td>
              <td class="nowrap muted">{{ clock(item.closed_at) }}</td>
              <td class="num nowrap t-info">{{ duration(item.duration) }}</td>
              <td class="num">{{ num(item.requests) }}</td>
              <td class="strong" :class="outcomeClass(item.outcome)">{{ outcomeLabel(item.outcome) }}</td>
            </tr>
          </tbody>
        </table>

        <div v-if="!data && !error" class="skeleton-pad"><SkeletonBlock kind="rows" :count="8" height="300px" /></div>
        <EmptyState
          v-if="data && (view === 'open' ? openFiltered : closedFiltered).length === 0"
          :title="view === 'open' ? 'No open connections match' : 'No closed connections match'"
          :text="view === 'closed' ? 'Each port keeps its last 500 closed connections.' : undefined"
        />
      </div>
      <PaginationBar v-model:page="pageNumber" v-model:size="size" :total="(view === 'open' ? openFiltered : closedFiltered).length" />
    </PanelCard>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import PanelCard from '@/components/ui/PanelCard.vue'
import PaginationBar from '@/components/ui/PaginationBar.vue'
import SegmentedControl from '@/components/ui/SegmentedControl.vue'
import EmptyState from '@/components/ui/EmptyState.vue'
import SkeletonBlock from '@/components/ui/SkeletonBlock.vue'
import IpAddress from '@/components/ip/IpAddress.vue'
import { api, ConnectionKind, Connections } from '@/api'
import { usePolling } from '@/composables/usePolling'
import { clock, codeClass, duration, num, verbClass } from '@/format'

const view = ref('open')
const kind = ref('')
const search = ref('')
const port = ref('')
const live = ref(true)
const pageNumber = ref(1)
const size = ref(25)

const { data, error } = usePolling<Connections>(() => api.connections(), 3000, live)

const ports = computed(() => {
  const set = new Set<number>()
  data.value?.active.forEach(c => set.add(c.server_port))
  data.value?.closed.forEach(c => set.add(c.server_port))
  return Array.from(set).sort((a, b) => a - b)
})

function kindLabel(value: ConnectionKind): string {
  return value === 'http2' ? 'HTTP/2' : value === 'http3' ? 'HTTP/3' : value === 'websocket' ? 'WebSocket' : 'HTTP/1.1'
}

function outcomeLabel(value: string): string {
  const text = (value || '').toLowerCase().replace(/_/g, ' ')
  return text ? text.charAt(0).toUpperCase() + text.slice(1) : '–'
}

/** Served and closed in green, refused by a limit in amber, refused because the server was busy in red. */
function outcomeClass(value: string): string {
  if (value === 'CLOSED') return 't-ok'
  if (value === 'BUSY') return 't-bad'
  return value ? 't-warn' : 't-muted'
}

function count(list: { kind: ConnectionKind }[], k: string) {
  return k ? list.filter(c => c.kind === k).length : list.length
}

const source = computed(() => (view.value === 'open' ? data.value?.active || [] : data.value?.closed || []))

const kindOptions = computed(() => [
  { value: '', label: 'All', count: count(source.value, '') },
  { value: 'http', label: 'HTTP/1.1', count: count(source.value, 'http') },
  { value: 'http2', label: 'HTTP/2', count: count(source.value, 'http2') },
  { value: 'http3', label: 'HTTP/3', count: count(source.value, 'http3') },
  { value: 'websocket', label: 'WebSocket', count: count(source.value, 'websocket') }
])

const viewOptions = computed(() => [
  { value: 'open', label: 'Open now', count: data.value?.active.length ?? 0 },
  { value: 'closed', label: 'Recently closed', count: data.value?.closed.length ?? 0 }
])

function matches(text: (string | null | undefined)[]) {
  const needle = search.value.trim().toLowerCase()
  return !needle || text.some(t => t && t.toLowerCase().includes(needle))
}

const openFiltered = computed(() =>
  (data.value?.active || []).filter(
    c => (!kind.value || c.kind === kind.value) && (!port.value || String(c.server_port) === port.value) && matches([c.ip, c.path, c.host])
  )
)

const closedFiltered = computed(() =>
  (data.value?.closed || []).filter(
    c => (!kind.value || c.kind === kind.value) && (!port.value || String(c.server_port) === port.value) && matches([c.address, c.path])
  )
)

const pagedOpen = computed(() => openFiltered.value.slice((pageNumber.value - 1) * size.value, pageNumber.value * size.value))
const pagedClosed = computed(() => closedFiltered.value.slice((pageNumber.value - 1) * size.value, pageNumber.value * size.value))

watch([view, kind, search, port, size], () => (pageNumber.value = 1))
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

.kind {
  display: inline-block;
  font-size: 12px;
  font-weight: 600;
  padding: 2px 8px;
  border-radius: var(--radius-pill);
  background: var(--surface-2);
  border: 1px solid var(--line);
  white-space: nowrap;
}

.kind.http2 {
  border-color: rgba(29, 95, 192, 0.4);
  background: rgba(29, 95, 192, 0.07);
  color: var(--info-text);
}

.kind.http3 {
  border-color: rgba(15, 118, 110, 0.4);
  background: rgba(15, 118, 110, 0.08);
  color: var(--teal-text);
}

.kind.websocket {
  border-color: rgba(122, 59, 176, 0.4);
  background: rgba(122, 59, 176, 0.08);
  color: var(--violet-text);
}

.tls {
  margin-left: 6px;
  font-size: 11px;
  color: var(--ok-text);
  font-weight: 700;
}

.strong {
  font-weight: 600;
}

.small {
  font-size: var(--text-xs);
}

.problem {
  color: var(--bad-text);
  font-size: var(--text-sm);
  margin: 0;
}
</style>
