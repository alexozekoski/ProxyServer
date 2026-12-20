<template>
  <div class="stack">
    <div class="toolbar">
      <span class="muted small grow">
        <template v-if="data">Updated {{ clock(updatedAt) }}</template>
      </span>
      <label class="auto"><input v-model="live" type="checkbox" /><span>Live</span></label>
    </div>

    <p v-if="error" class="problem">{{ error }}</p>

    <SkeletonBlock v-if="!data && !error" height="360px" />
    <PanelCard v-if="system" title="Machine and Java" :subtitle="`${system.host ? system.host + ', ' : ''}${system.os} (${system.arch}), ${system.cores} cores`">
      <div class="machine">
        <div class="meters">
          <div v-if="system.cpu_system !== undefined" class="meter-row">
            <div class="meter-label"><span>CPU of the machine</span><strong :class="shareClass(system.cpu_system)">{{ percent(system.cpu_system) }}</strong></div>
            <Meter :value="system.cpu_system" />
          </div>
          <div v-if="system.cpu_process !== undefined" class="meter-row">
            <div class="meter-label"><span>CPU of this program</span><strong :class="shareClass(system.cpu_process)">{{ percent(system.cpu_process) }}</strong></div>
            <Meter :value="system.cpu_process" />
          </div>
          <div v-if="system.memory" class="meter-row">
            <div class="meter-label">
              <span>Memory of the machine</span>
              <strong :class="shareClass((system.memory.total - system.memory.free) / system.memory.total)">{{ bytes(system.memory.total - system.memory.free) }} <span class="muted">of {{ bytes(system.memory.total) }}</span></strong>
            </div>
            <Meter :value="(system.memory.total - system.memory.free) / system.memory.total" />
          </div>
          <div class="meter-row">
            <div class="meter-label">
              <span>Java memory (heap)</span>
              <strong :class="shareClass(system.java_memory.heap_max > 0 ? system.java_memory.heap_used / system.java_memory.heap_max : undefined)">{{ bytes(system.java_memory.heap_used) }} <span class="muted">of {{ bytes(system.java_memory.heap_max) }}</span></strong>
            </div>
            <Meter :value="system.java_memory.heap_max > 0 ? system.java_memory.heap_used / system.java_memory.heap_max : 0" />
          </div>
          <div v-if="system.memory && system.memory.swap_total > 0" class="meter-row">
            <div class="meter-label">
              <span>Swap</span>
              <strong :class="shareClass((system.memory.swap_total - system.memory.swap_free) / system.memory.swap_total)">{{ bytes(system.memory.swap_total - system.memory.swap_free) }} <span class="muted">of {{ bytes(system.memory.swap_total) }}</span></strong>
            </div>
            <Meter :value="(system.memory.swap_total - system.memory.swap_free) / system.memory.swap_total" />
          </div>
          <div v-for="disk in system.disks" :key="disk.path" class="meter-row">
            <div class="meter-label">
              <span>Disk <span class="mono">{{ disk.path }}</span></span>
              <strong :class="shareClass((disk.total - disk.free) / disk.total)">{{ bytes(disk.total - disk.free) }} <span class="muted">of {{ bytes(disk.total) }}</span></strong>
            </div>
            <Meter :value="(disk.total - disk.free) / disk.total" />
          </div>
        </div>

        <dl class="kv facts">
          <div><dt>Running for</dt><dd class="t-info">{{ duration(system.uptime_ms) }} <span class="muted">since {{ dateTime(system.started_at) }}</span></dd></div>
          <div><dt>Java</dt><dd class="t-info">{{ system.java }}</dd></div>
          <div><dt>Process</dt><dd>PID {{ system.pid }}</dd></div>
          <div><dt>Load average</dt><dd :class="system.load_average >= 0 ? shareClass(system.load_average / Math.max(1, system.cores)) : 't-muted'">{{ system.load_average >= 0 ? system.load_average.toFixed(2) : '–' }}</dd></div>
          <div v-if="system.cpu_time_ms !== undefined"><dt>CPU time used</dt><dd>{{ duration(system.cpu_time_ms) }}</dd></div>
          <div><dt>Java memory outside the heap</dt><dd>{{ bytes(system.java_memory.non_heap_used) }}</dd></div>
          <div v-for="gc in system.gc" :key="gc.name">
            <dt>Garbage collector {{ gc.name }}</dt>
            <dd class="t-info">{{ num(gc.count) }} runs <span class="muted">{{ millis(gc.time_ms) }} in all</span></dd>
          </div>
        </dl>
      </div>
    </PanelCard>

    <PanelCard v-if="data" title="Threads" subtitle="Threads of the JVM now and since the start">
      <template #actions>
        <router-link to="/threads" class="btn btn-quiet">See the threads</router-link>
      </template>
      <div class="figures">
        <div><strong class="t-info">{{ num(data.threads.live) }}</strong><span>live</span></div>
        <div><strong>{{ num(data.threads.daemon) }}</strong><span>daemon</span></div>
        <div><strong>{{ num(data.threads.peak) }}</strong><span>peak</span></div>
        <div><strong>{{ num(data.threads.started) }}</strong><span>started since the start</span></div>
      </div>
    </PanelCard>
  </div>
</template>

<script setup lang="ts">
import { computed, defineComponent, h, ref } from 'vue'
import PanelCard from '@/components/ui/PanelCard.vue'
import SkeletonBlock from '@/components/ui/SkeletonBlock.vue'
import { api, ServerOverview } from '@/api'
import { usePolling } from '@/composables/usePolling'
import { bytes, clock, dateTime, duration, millis, num, shareClass } from '@/format'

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
const system = computed(() => data.value?.system || null)

function percent(value: number | undefined): string {
  return value === undefined || value < 0 ? '–' : `${Math.round(value * 100)}%`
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
  color: var(--bad-text);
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
  font-weight: 700;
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

.figures {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
}

.figures div {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.figures strong {
  font-family: var(--font-display);
  font-size: var(--text-xl);
  font-weight: 600;
  line-height: 1.1;
}

.figures span {
  font-size: var(--text-xs);
  color: var(--ink-3);
}

@media (max-width: 1100px) {
  .machine {
    grid-template-columns: 1fr;
  }
}
</style>
