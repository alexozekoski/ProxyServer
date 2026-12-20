<template>
  <div class="stack">
    <PanelCard flush>
      <div class="filters">
        <div class="toolbar">
          <input v-model="search" class="input grow" type="search" placeholder="Search path, host, client IP, app, backend or error" aria-label="Search" />
          <select v-model="app" class="select" aria-label="App">
            <option value="">All apps</option>
            <option v-for="name in page?.apps || []" :key="name" :value="name">{{ name }}</option>
          </select>
          <select v-model="method" class="select" aria-label="Method">
            <option value="">All methods</option>
            <option v-for="name in page?.methods || []" :key="name" :value="name">{{ name }}</option>
          </select>
          <select v-model="protocol" class="select" aria-label="Protocol">
            <option value="">All protocols</option>
            <option v-for="name in page?.protocols || []" :key="name" :value="name">{{ name }}</option>
            <option value="websocket">WebSocket</option>
            <option value="https">HTTPS only</option>
            <option value="http">Plain HTTP only</option>
          </select>
          <label class="auto">
            <input v-model="live" type="checkbox" />
            <span>Live</span>
          </label>
        </div>
        <SegmentedControl v-model="status" :options="statusOptions" label="Status" />
      </div>

      <p v-if="error" class="problem">{{ error }}</p>

      <div class="table-wrap" :class="{ busy: pending && page }">
        <table class="data">
          <thead>
            <tr>
              <th>Time</th>
              <th>Status</th>
              <th>Request</th>
              <th>Protocol</th>
              <th>Route</th>
              <th class="num">Time taken</th>
              <th class="num">Sent</th>
              <th>Client</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="item in page?.items || []" :key="item.id" class="clickable" tabindex="0" @click="selected = item" @keydown.enter="selected = item">
              <td class="nowrap muted">{{ clock(item.time) }}</td>
              <td><StatusPill :status="item.status" /></td>
              <td>
                <div class="request">
                  <span class="method" :class="verbClass(item.method)">{{ item.method }}</span>
                  <span class="truncate" :title="item.target">{{ item.target }}</span>
                  <span v-if="item.websocket" class="tag">WebSocket</span>
                </div>
                <div v-if="item.host" class="muted small">{{ item.host }}</div>
              </td>
              <td class="nowrap">
                <span v-if="item.protocol" class="proto" :class="{ h2: item.protocol === 'HTTP/2', h3: item.protocol === 'HTTP/3' }">{{ item.protocol }}</span>
                <span v-else class="muted">–</span>
                <span v-if="item.tls" class="lock" title="HTTPS">
                  <svg viewBox="0 0 24 24" width="13" height="13" aria-hidden="true"><rect x="5" y="10.5" width="14" height="9.5" rx="2" fill="none" stroke="currentColor" stroke-width="2"/><path d="M8.5 10.5V8a3.5 3.5 0 0 1 7 0v2.5" fill="none" stroke="currentColor" stroke-width="2"/></svg>
                  <span class="visually-hidden">HTTPS</span>
                </span>
              </td>
              <td class="nowrap">
                <span v-if="item.app" class="app">{{ item.app }}</span><span v-else class="muted">–</span>
                <span v-if="item.backend" class="muted"> → {{ item.backend }}</span>
                <div v-if="item.error" class="err small truncate" :title="item.error">{{ item.error }}</div>
              </td>
              <td class="num nowrap strong" :class="item.websocket ? 't-violet' : timeClass(item.duration_ms)">{{ millis(item.duration_ms) }}</td>
              <td class="num nowrap">{{ bytes(item.bytes_to_client) }}</td>
              <td class="nowrap small"><IpAddress :ip="item.client_ip" :place="item.place" /></td>
            </tr>
          </tbody>
        </table>
        <div v-if="!page && !error" class="skeleton-pad"><SkeletonBlock kind="rows" :count="10" height="380px" /></div>
        <EmptyState
          v-if="page && page.items.length === 0"
          title="No requests match"
          :text="filtered ? 'Change the filters to see more.' : 'Requests appear here as they reach the proxy.'"
        />
      </div>

      <PaginationBar v-if="page" v-model:page="pageNumber" v-model:size="size" :total="page.total" />
      <p v-if="page" class="kept">The panel keeps the last {{ num(page.capacity) }} requests in memory; the request log files keep them all.</p>
    </PanelCard>

    <SideDrawer :open="!!selected" :title="selected ? `${selected.method} ${selected.target}` : ''" :subtitle="selected ? dateTime(selected.time) : ''" @close="selected = null">
      <dl v-if="selected" class="details">
        <div><dt>Status</dt><dd><StatusPill :status="selected.status" /></dd></div>
        <div><dt>Host</dt><dd>{{ selected.host || '–' }}</dd></div>
        <div><dt>App</dt><dd :class="selected.app ? 'app' : 't-muted'">{{ selected.app || 'none matched' }}</dd></div>
        <div><dt>Backend</dt><dd>{{ selected.backend || '–' }}</dd></div>
        <div>
          <dt>Client IP</dt>
          <dd>
            <IpAddress :ip="selected.client_ip" :place="selected.place" />
            <div v-if="selected.place" class="muted small">{{ [selected.place.city, selected.place.country].filter(Boolean).join(', ') }}</div>
          </dd>
        </div>
        <div><dt>Time taken</dt><dd class="strong" :class="selected.websocket ? 't-violet' : timeClass(selected.duration_ms)">{{ millis(selected.duration_ms) }}</dd></div>
        <div><dt>Received from client</dt><dd>{{ bytes(selected.bytes_from_client) }}</dd></div>
        <div><dt>Sent to client</dt><dd>{{ bytes(selected.bytes_to_client) }}</dd></div>
        <div><dt>Attempts</dt><dd :class="{ 't-warn': selected.attempts > 1 }">{{ selected.attempts }}</dd></div>
        <div><dt>Protocol</dt><dd :class="{ 't-info': selected.protocol === 'HTTP/2', 't-teal': selected.protocol === 'HTTP/3' }">{{ selected.protocol || '–' }}</dd></div>
        <div><dt>Connection</dt><dd :class="selected.tls ? 't-ok' : 't-muted'">{{ selected.tls ? 'HTTPS' : 'Plain HTTP' }}</dd></div>
        <div><dt>WebSocket</dt><dd :class="selected.websocket ? 't-violet' : 't-muted'">{{ selected.websocket ? 'yes' : 'no' }}</dd></div>
        <div v-if="selected.error" class="wide"><dt>Error</dt><dd class="err">{{ selected.error }}</dd></div>
        <div class="wide"><dt>Path</dt><dd class="mono break">{{ selected.target }}</dd></div>
      </dl>
      <!-- the IP is in the cache of the IP locations: the map and its details right here -->
      <section v-if="selected && selected.place" class="where">
        <h3 class="where-title">
          <img v-if="flagUrl(selected.place.country_code)" class="flag" :src="flagUrl(selected.place.country_code) || ''" alt="" width="22" height="15" />
          Where the client is
        </h3>
        <IpLocationView :key="selected.client_ip" :ip="selected.client_ip" map-height="240px" compact expandable />
      </section>
    </SideDrawer>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import PanelCard from '@/components/ui/PanelCard.vue'
import PaginationBar from '@/components/ui/PaginationBar.vue'
import SegmentedControl from '@/components/ui/SegmentedControl.vue'
import StatusPill from '@/components/ui/StatusPill.vue'
import EmptyState from '@/components/ui/EmptyState.vue'
import SideDrawer from '@/components/ui/SideDrawer.vue'
import SkeletonBlock from '@/components/ui/SkeletonBlock.vue'
import IpAddress from '@/components/ip/IpAddress.vue'
import IpLocationView from '@/components/ip/IpLocationView.vue'
import { flagUrl } from '@/components/ip/flags'
import { api, Exchange, RequestsPage } from '@/api'
import { usePolling } from '@/composables/usePolling'
import { bytes, clock, dateTime, millis, num, timeClass, verbClass } from '@/format'

const search = ref('')
const debounced = ref('')
const status = ref('')
const app = ref('')
const method = ref('')
const protocol = ref('')
const pageNumber = ref(1)
const size = ref(25)
const live = ref(true)
const selected = ref<Exchange | null>(null)

let timer: number | undefined
watch(search, value => {
  window.clearTimeout(timer)
  timer = window.setTimeout(() => (debounced.value = value), 300)
})

const statusOptions = [
  { value: '', label: 'All' },
  { value: '2xx', label: '2xx', color: '#2e9c6a' },
  { value: '3xx', label: '3xx', color: '#2f78d6' },
  { value: '4xx', label: '4xx', color: '#d98e1c' },
  { value: '5xx', label: '5xx', color: '#cf3f3f' },
  { value: '1xx', label: '1xx', color: '#a35fc9' },
  { value: 'error', label: 'With error' }
]

const filtered = computed(() => !!(debounced.value || status.value || app.value || method.value || protocol.value))

const { data: page, error, pending, refresh } = usePolling<RequestsPage>(
  () =>
    api.requests({
      page: pageNumber.value,
      size: size.value,
      q: debounced.value,
      status: status.value,
      app: app.value,
      method: method.value,
      protocol: protocol.value
    }),
  3000,
  live
)

watch([debounced, status, app, method, protocol, size], () => {
  pageNumber.value = 1
  refresh()
})
watch(pageNumber, () => refresh())
</script>

<style scoped>
.filters {
  display: grid;
  gap: 12px;
  padding: 4px 20px 14px;
}

.auto {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: var(--text-sm);
  font-weight: 500;
  color: var(--ink-2);
}

.request {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.proto {
  font-size: 11.5px;
  font-weight: 600;
  padding: 1px 7px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--line-strong);
  color: var(--ink-2);
}

.proto.h2 {
  border-color: rgba(29, 95, 192, 0.4);
  background: rgba(29, 95, 192, 0.07);
  color: var(--info-text);
}

.proto.h3 {
  border-color: rgba(15, 118, 110, 0.4);
  background: rgba(15, 118, 110, 0.08);
  color: var(--teal-text);
}

.lock {
  display: inline-flex;
  vertical-align: middle;
  margin-left: 5px;
  color: var(--ok-text);
}

.method {
  min-width: 34px;
}

.app {
  color: var(--teal-text);
  font-weight: 600;
}

.strong {
  font-weight: 600;
}

.tag {
  font-size: 11px;
  font-weight: 600;
  padding: 1px 6px;
  border-radius: var(--radius-pill);
  background: rgba(122, 59, 176, 0.1);
  color: var(--violet-text);
}

.small {
  font-size: var(--text-xs);
}

.err {
  color: var(--bad-text);
}

.problem {
  color: var(--bad-text);
  padding: 0 20px;
  font-size: var(--text-sm);
}

.kept {
  margin: 0;
  padding: 0 20px 14px;
  font-size: var(--text-xs);
  color: var(--ink-3);
}

.where {
  margin-top: 22px;
  padding-top: 18px;
  border-top: 1px solid var(--line);
}

.where-title {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: var(--text-lg);
  margin: 0 0 12px;
}

.where-title .flag {
  border-radius: 2px;
  box-shadow: 0 0 0 1px rgba(22, 32, 58, 0.18);
  object-fit: cover;
}

.details {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 14px 18px;
  margin: 0;
}

.details .wide {
  grid-column: 1 / -1;
}

.details dt {
  font-size: var(--text-xs);
  color: var(--ink-3);
  font-weight: 500;
}

.details dd {
  margin: 2px 0 0;
  font-weight: 500;
}

.break {
  word-break: break-all;
}
</style>
