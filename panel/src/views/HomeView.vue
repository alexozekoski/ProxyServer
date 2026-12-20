<template>
  <div class="home stack">
    <PanelCard title="Traffic" :subtitle="trafficSubtitle">
      <template #actions>
        <SegmentedControl v-model="range" :options="ranges" label="Time range" />
      </template>

      <div class="legend" :class="{ loading: switching }" role="group" aria-label="Show or hide a status class">
        <button
          v-for="item in legend"
          :key="item.key"
          type="button"
          class="chip"
          :class="{ off: hidden.includes(item.key) }"
          :aria-pressed="!hidden.includes(item.key)"
          :title="item.name"
          @click="toggle(item.key)"
        >
          <span class="swatch" :style="{ background: item.color }" aria-hidden="true" />
          <span class="chip-label">{{ item.label }}</span>
          <span class="chip-value" :class="`code-${item.key}`">{{ num(item.value) }}</span>
          <span class="chip-share">{{ item.share }}</span>
        </button>
      </div>

      <p v-if="metricsError" class="problem">{{ metricsError }}</p>
      <TrafficChart v-if="buckets.length && !switching" :buckets="buckets" :hidden="hidden" :step="step" />
      <SkeletonBlock v-else kind="bars" height="300px" :count="30" />
    </PanelCard>

    <PanelCard title="HTTP versions" :subtitle="protocolSubtitle">
      <div class="legend" :class="{ loading: switching }" role="group" aria-label="Show or hide an HTTP version">
        <button
          v-for="item in protocolLegend"
          :key="item.key"
          type="button"
          class="chip"
          :class="{ off: hiddenProtocols.includes(item.key) }"
          :aria-pressed="!hiddenProtocols.includes(item.key)"
          :title="item.name"
          @click="toggleProtocol(item.key)"
        >
          <span class="swatch" :style="{ background: item.color }" aria-hidden="true" />
          <span class="chip-label">{{ item.label }}</span>
          <span class="chip-value" :class="item.text">{{ num(item.value) }}</span>
          <span class="chip-share">{{ item.share }}</span>
        </button>
      </div>
      <ProtocolChart v-if="buckets.length && !switching" :buckets="buckets" :hidden="hiddenProtocols" :step="step" />
      <SkeletonBlock v-else kind="bars" height="260px" :count="30" />
    </PanelCard>

    <div class="pair">
      <PanelCard title="Response time" subtitle="Average and 95th percentile per interval">
        <template #actions>
          <div class="line-legend">
            <span><i class="line avg" aria-hidden="true" />Average <strong :class="timeClass(metrics?.totals.avg_ms)">{{ millis(metrics?.totals.avg_ms) }}</strong></span>
            <span><i class="line p95" aria-hidden="true" />95th percentile</span>
          </div>
        </template>
        <LatencyChart v-if="buckets.length && !switching" :buckets="buckets" />
        <SkeletonBlock v-else height="220px" />
      </PanelCard>

      <PanelCard title="Busiest apps" :subtitle="`Requests in the last ${shownLabel}`">
        <AppsChart v-if="metrics && !switching && Object.keys(metrics.apps).length" :apps="metrics.apps" />
        <SkeletonBlock v-else-if="!metrics || switching" kind="rows" :count="4" height="156px" />
        <EmptyState v-else title="No requests yet" text="Requests appear here as they reach the proxy." />
      </PanelCard>
    </div>

    <PanelCard title="Where traffic goes" subtitle="Each app, the hosts it answers and the backends it sends to">
      <template #actions>
        <router-link to="/routes" class="btn btn-quiet">Open routes</router-link>
      </template>
      <div v-if="status && status.apps.length" class="signs">
        <RouteSign
          v-for="app in status.apps"
          :key="app.name"
          :app="app"
          :backends="backendsOf(app.backends)"
          :requests="metrics?.apps[app.name] || 0"
          compact
        />
      </div>
      <SkeletonBlock v-else-if="!status" height="120px" />
      <EmptyState v-else title="No apps" text="Add apps to the settings file to route traffic." />
    </PanelCard>

    <PanelCard title="Since the proxy started" :subtitle="status ? `Up ${duration(status.uptime_ms)}, started ${dateTime(status.started_at)}` : ''">
      <SkeletonBlock v-if="!status" kind="rows" :count="3" height="120px" />
      <dl v-else class="facts">
        <div><dt>Requests</dt><dd class="t-info">{{ num(status.total_requests) }}</dd></div>
        <div><dt>WebSockets</dt><dd :class="countClass(status.total_websockets, 't-info')">{{ num(status.total_websockets) }}</dd></div>
        <div><dt>Bad gateway (502)</dt><dd :class="countClass(status.total_bad_gateway)">{{ num(status.total_bad_gateway) }}</dd></div>
        <div><dt>No backend (503)</dt><dd :class="countClass(status.total_no_backend)">{{ num(status.total_no_backend) }}</dd></div>
        <div><dt>Timeouts (504)</dt><dd :class="countClass(status.total_gateway_timeout)">{{ num(status.total_gateway_timeout) }}</dd></div>
        <div><dt>No app for the host</dt><dd :class="countClass(status.total_no_app, 't-warn')">{{ num(status.total_no_app) }}</dd></div>
        <div><dt>Retries</dt><dd :class="countClass(status.total_retries, 't-warn')">{{ num(status.total_retries) }}</dd></div>
        <div><dt>Queued</dt><dd :class="countClass(status.total_queued, 't-warn')">{{ num(status.total_queued) }}</dd></div>
        <div><dt>Queue timeouts</dt><dd :class="countClass(status.total_queue_timeouts)">{{ num(status.total_queue_timeouts) }}</dd></div>
        <div><dt>Redirects to HTTPS</dt><dd :class="countClass(status.total_redirects, 't-info')">{{ num(status.total_redirects) }}</dd></div>
        <div><dt>Settings reloads</dt><dd :class="countClass(status.total_reloads, 't-info')">{{ num(status.total_reloads) }}</dd></div>
        <div><dt>Trusted clients</dt><dd :class="countClass(status.total_trusted, 't-ok')">{{ num(status.total_trusted) }}</dd></div>
      </dl>
    </PanelCard>
  </div>
</template>

<script setup lang="ts">
import { computed, inject, onBeforeUnmount, Ref, ref, watch } from 'vue'
import PanelCard from '@/components/ui/PanelCard.vue'
import SegmentedControl from '@/components/ui/SegmentedControl.vue'
import EmptyState from '@/components/ui/EmptyState.vue'
import SkeletonBlock from '@/components/ui/SkeletonBlock.vue'
import TrafficChart from '@/components/charts/TrafficChart.vue'
import ProtocolChart from '@/components/charts/ProtocolChart.vue'
import LatencyChart from '@/components/charts/LatencyChart.vue'
import AppsChart from '@/components/charts/AppsChart.vue'
import RouteSign from '@/components/routes/RouteSign.vue'
import { aggregate } from '@/components/charts/setup'
import { api, Backend, Metrics, Status } from '@/api'
import { live } from '@/live'
import { usePolling } from '@/composables/usePolling'
import { countClass, dateTime, duration, millis, num, PROTOCOLS, ProtocolKey, STATUS_CLASSES, StatusKey, timeClass } from '@/format'

const status = inject<Ref<Status | null>>('status', ref(null))

const ranges = [
  { value: '60', label: 'Last hour' },
  { value: '360', label: '6 hours' },
  { value: '1440', label: '24 hours' }
]
const range = ref('60')
const minutes = computed(() => Number(range.value))

// the metrics come over the live WebSocket of the panel; plain requests only while it reconnects
const polling = computed(() => !live.connected.value)
const { data: polled, error: pollError, refresh } = usePolling<Metrics>(() => api.metrics(minutes.value), 5000, polling)
live.setMinutes(minutes.value)
onBeforeUnmount(() => live.setMinutes(0))
watch(minutes, value => {
  live.setMinutes(value)
  if (polling.value) refresh()
})
watch(polling, on => {
  if (on) refresh()
})

const fresh = computed<Metrics | null>(() => {
  const own = live.metrics.value
  if (live.connected.value && own && live.metricsMinutes.value === minutes.value) return own
  return polled.value && polled.value.minutes === minutes.value ? polled.value : null
})
// the charts keep the last range until the new one arrives
const metrics = ref<Metrics | null>(null)
watch(fresh, value => {
  if (value) metrics.value = value
}, { immediate: true })
const metricsError = computed(() => (live.connected.value ? null : pollError.value))

// another range was chosen and its numbers are on the way: the charts show their skeletons,
// for a moment at least, so a fast answer does not just blink
const holding = ref(false)
let holdTimer: number | undefined
watch(minutes, () => {
  holding.value = true
  window.clearTimeout(holdTimer)
  holdTimer = window.setTimeout(() => (holding.value = false), 350)
})
onBeforeUnmount(() => window.clearTimeout(holdTimer))
const switching = computed(() => holding.value || (!!metrics.value && metrics.value.minutes !== minutes.value))

const shownMinutes = computed(() => metrics.value?.minutes ?? minutes.value)
// bars: 1 minute for an hour, 5 for 6 hours, 15 for a day
const step = computed(() => (shownMinutes.value <= 60 ? 1 : shownMinutes.value <= 360 ? 5 : 15))
const shownLabel = computed(() => (shownMinutes.value === 60 ? 'hour' : shownMinutes.value === 360 ? '6 hours' : '24 hours'))
const perStep = computed(() => (step.value === 1 ? 'per minute' : `per ${step.value} minutes`))

const buckets = computed(() => (metrics.value ? aggregate(metrics.value.buckets, step.value) : []))

const hidden = ref<StatusKey[]>([])
function toggle(key: StatusKey) {
  hidden.value = hidden.value.includes(key) ? hidden.value.filter(k => k !== key) : [...hidden.value, key]
}

const legend = computed(() => {
  const totals = metrics.value?.totals
  const all = totals ? totals.count : 0
  return STATUS_CLASSES.map(c => {
    const value = totals ? totals[c.key] : 0
    return {
      ...c,
      value,
      share: all > 0 ? `${((value / all) * 100).toFixed(value / all < 0.1 && value > 0 ? 1 : 0)}%` : '–'
    }
  }).filter(c => c.value > 0 || c.key === 's2xx' || c.key === 's4xx' || c.key === 's5xx')
})

const trafficSubtitle = computed(() => {
  if (!metrics.value) return 'Requests per minute, by status'
  const t = metrics.value.totals
  return `${num(t.count)} requests in the last ${shownLabel.value}, ${perStep.value}`
})

const hiddenProtocols = ref<ProtocolKey[]>([])
function toggleProtocol(key: ProtocolKey) {
  hiddenProtocols.value = hiddenProtocols.value.includes(key) ? hiddenProtocols.value.filter(k => k !== key) : [...hiddenProtocols.value, key]
}

const protocolLegend = computed(() => {
  const totals = metrics.value?.totals
  const all = totals ? (totals.http1 || 0) + (totals.http2 || 0) + (totals.http3 || 0) : 0
  return PROTOCOLS.map(p => {
    const value = totals ? totals[p.key] || 0 : 0
    return {
      ...p,
      value,
      share: all > 0 ? `${((value / all) * 100).toFixed(value / all < 0.1 && value > 0 ? 1 : 0)}%` : '–'
    }
  })
})

const protocolSubtitle = computed(() => `Requests by HTTP version in the last ${shownLabel.value}, ${perStep.value}`)

function backendsOf(names: string[]): Backend[] {
  const all = status.value?.backends || []
  return names.map(name => all.find(b => b.name === name)).filter((b): b is Backend => !!b)
}
</script>

<style scoped>
.legend {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 14px;
  transition: opacity 0.15s;
}

/* the numbers of the previous range, while the new one loads */
.legend.loading {
  opacity: 0.45;
}

.chip {
  display: inline-flex;
  align-items: baseline;
  gap: 8px;
  padding: 8px 12px;
  border-radius: 10px;
  border: 1px solid var(--line);
  background: var(--surface);
  cursor: pointer;
  text-align: left;
}

.chip:hover {
  border-color: var(--line-strong);
}

.chip .swatch {
  align-self: center;
  width: 11px;
  height: 11px;
  border-radius: 3px;
}

.chip-label {
  font-weight: 600;
  color: var(--ink-2);
  font-size: var(--text-sm);
}

.chip-value {
  font-family: var(--font-display);
  font-weight: 600;
  font-size: 20px;
  line-height: 1;
}

.chip-share {
  color: var(--ink-3);
  font-size: var(--text-xs);
}

.chip.off {
  background: var(--surface-2);
}

.chip.off .swatch {
  background: transparent !important;
  box-shadow: inset 0 0 0 1.5px var(--ink-3);
}

.chip.off .chip-value,
.chip.off .chip-label {
  color: var(--ink-3);
  text-decoration: line-through;
}

.problem {
  color: var(--bad-text);
  font-size: var(--text-sm);
}

.pair {
  display: grid;
  grid-template-columns: minmax(0, 3fr) minmax(0, 2fr);
  gap: 20px;
}

.line-legend {
  display: flex;
  gap: 16px;
  font-size: var(--text-sm);
  color: var(--ink-2);
}

.line-legend span {
  display: inline-flex;
  align-items: center;
  gap: 7px;
}

.line {
  display: inline-block;
  width: 20px;
  height: 0;
  border-top: 2px solid #3b82c4;
}

.line.p95 {
  border-top: 2px dashed #16203a;
}

.signs {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(420px, 1fr));
  gap: 16px;
}

.facts {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(170px, 1fr));
  gap: 1px;
  margin: 0;
  background: var(--line);
  border: 1px solid var(--line);
  border-radius: 10px;
  overflow: hidden;
}

.facts div {
  background: var(--surface);
  padding: 12px 14px;
}

.facts dt {
  font-size: var(--text-xs);
  color: var(--ink-3);
  font-weight: 500;
}

.facts dd {
  margin: 2px 0 0;
  font-family: var(--font-display);
  font-weight: 600;
  font-size: 22px;
}


@media (max-width: 1100px) {
  .pair {
    grid-template-columns: minmax(0, 1fr);
  }

  .signs {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
