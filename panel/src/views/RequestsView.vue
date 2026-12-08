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
          <label class="auto">
            <input v-model="live" type="checkbox" />
            <span>Live</span>
          </label>
        </div>
        <SegmentedControl v-model="status" :options="statusOptions" label="Status" />
      </div>

      <p v-if="error" class="problem">{{ error }}</p>

      <div class="table-wrap">
        <table class="data">
          <thead>
            <tr>
              <th>Time</th>
              <th>Status</th>
              <th>Request</th>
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
                  <span class="method">{{ item.method }}</span>
                  <span class="truncate" :title="item.target">{{ item.target }}</span>
                  <span v-if="item.websocket" class="tag">WebSocket</span>
                </div>
                <div v-if="item.host" class="muted small">{{ item.host }}</div>
              </td>
              <td class="nowrap">
                {{ item.app || '–' }}
                <span v-if="item.backend" class="muted"> → {{ item.backend }}</span>
                <div v-if="item.error" class="err small truncate" :title="item.error">{{ item.error }}</div>
              </td>
              <td class="num nowrap">{{ millis(item.duration_ms) }}</td>
              <td class="num nowrap">{{ bytes(item.bytes_to_client) }}</td>
              <td class="nowrap mono small">{{ item.client_ip }}</td>
            </tr>
          </tbody>
        </table>
        <EmptyState
          v-if="page && page.items.length === 0"
          title="No requests match"
          :text="filtered ? 'Change the filters to see more.' : 'Requests appear here as they reach the proxy.'"
        />
      </div>

      <PaginationBar v-if="page" v-model:page="pageNumber" v-model:size="size" :total="page.total" />
      <p v-if="page" class="kept">The panel keeps the last {{ num(page.capacity) }} requests in memory; turn on log files to keep them all.</p>
    </PanelCard>

    <SideDrawer :open="!!selected" :title="selected ? `${selected.method} ${selected.target}` : ''" :subtitle="selected ? dateTime(selected.time) : ''" @close="selected = null">
      <dl v-if="selected" class="details">
        <div><dt>Status</dt><dd><StatusPill :status="selected.status" /></dd></div>
        <div><dt>Host</dt><dd>{{ selected.host || '–' }}</dd></div>
        <div><dt>App</dt><dd>{{ selected.app || 'none matched' }}</dd></div>
        <div><dt>Backend</dt><dd>{{ selected.backend || '–' }}</dd></div>
        <div><dt>Client IP</dt><dd class="mono">{{ selected.client_ip }}</dd></div>
        <div><dt>Time taken</dt><dd>{{ millis(selected.duration_ms) }}</dd></div>
        <div><dt>Received from client</dt><dd>{{ bytes(selected.bytes_from_client) }}</dd></div>
        <div><dt>Sent to client</dt><dd>{{ bytes(selected.bytes_to_client) }}</dd></div>
        <div><dt>Attempts</dt><dd>{{ selected.attempts }}</dd></div>
        <div><dt>WebSocket</dt><dd>{{ selected.websocket ? 'yes' : 'no' }}</dd></div>
        <div v-if="selected.error" class="wide"><dt>Error</dt><dd class="err">{{ selected.error }}</dd></div>
        <div class="wide"><dt>Path</dt><dd class="mono break">{{ selected.target }}</dd></div>
      </dl>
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
import { api, Exchange, RequestsPage } from '@/api'
import { usePolling } from '@/composables/usePolling'
import { bytes, clock, dateTime, millis, num } from '@/format'

const search = ref('')
const debounced = ref('')
const status = ref('')
const app = ref('')
const method = ref('')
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

const filtered = computed(() => !!(debounced.value || status.value || app.value || method.value))

const { data: page, error, refresh } = usePolling<RequestsPage>(
  () =>
    api.requests({
      page: pageNumber.value,
      size: size.value,
      q: debounced.value,
      status: status.value,
      app: app.value,
      method: method.value
    }),
  3000,
  live
)

watch([debounced, status, app, method, size], () => {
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

.method {
  font-weight: 700;
  font-size: var(--text-xs);
  color: var(--ink-2);
  min-width: 34px;
}

.tag {
  font-size: 11px;
  font-weight: 600;
  padding: 1px 6px;
  border-radius: var(--radius-pill);
  background: rgba(163, 95, 201, 0.12);
  color: #7d3fa3;
}

.small {
  font-size: var(--text-xs);
}

.err {
  color: var(--bad);
}

.problem {
  color: var(--bad);
  padding: 0 20px;
  font-size: var(--text-sm);
}

.kept {
  margin: 0;
  padding: 0 20px 14px;
  font-size: var(--text-xs);
  color: var(--ink-3);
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
