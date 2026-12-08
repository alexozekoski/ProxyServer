<template>
  <div class="stack">
    <p v-if="!status" class="muted">Loading the routes…</p>

    <template v-else>
      <div class="summary">
        <span><strong>{{ status.apps.length }}</strong> apps</span>
        <span><strong>{{ status.backends.length }}</strong> backends</span>
        <span :class="{ bad: down > 0 }"><strong>{{ down }}</strong> out of service</span>
        <span><strong>{{ num(activeTotal) }}</strong> connections to backends</span>
      </div>

      <div class="signs">
        <RouteSign v-for="app in status.apps" :key="app.name" :app="app" :backends="backendsOf(app.backends)" />
      </div>

      <PanelCard title="Backends" subtitle="A backend is an address: two apps with the same host and port share it" flush>
        <div class="table-wrap">
          <table class="data">
            <thead>
              <tr>
                <th>Backend</th>
                <th>Health</th>
                <th>Apps</th>
                <th class="num">Active</th>
                <th class="num">Idle in pool</th>
                <th class="num">Limit</th>
                <th class="num">Connections</th>
                <th class="num">Reused</th>
                <th class="num">Failures</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="backend in status.backends" :key="backend.name">
                <td class="nowrap">
                  <strong>{{ backend.host }}:{{ backend.port }}</strong>
                  <span v-if="backend.tls" class="tag">TLS</span>
                  <span v-if="backend.protocol === 'h2'" class="tag">HTTP/2</span>
                  <div class="muted small">{{ backend.name }}</div>
                </td>
                <td><HealthLight :backend="backend" show-label /></td>
                <td>{{ appsUsing(backend.name).join(', ') || '–' }}</td>
                <td class="num">{{ num(backend.active_connections) }}</td>
                <td class="num">{{ num(backend.idle_connections) }}</td>
                <td class="num">{{ backend.max_connections || 'none' }}</td>
                <td class="num">{{ num(backend.total_connections) }}</td>
                <td class="num">{{ num(backend.total_reused) }}</td>
                <td class="num" :class="{ bad: backend.total_failures > 0 }">{{ num(backend.total_failures) }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </PanelCard>
    </template>
  </div>
</template>

<script setup lang="ts">
import { computed, inject, Ref, ref } from 'vue'
import PanelCard from '@/components/ui/PanelCard.vue'
import HealthLight from '@/components/ui/HealthLight.vue'
import RouteSign from '@/components/routes/RouteSign.vue'
import { Backend, Status } from '@/api'
import { num } from '@/format'

const status = inject<Ref<Status | null>>('status', ref(null))

const down = computed(() => (status.value ? status.value.backends.filter(b => !b.available || !b.healthy).length : 0))
const activeTotal = computed(() => (status.value ? status.value.backends.reduce((n, b) => n + b.active_connections, 0) : 0))

function backendsOf(names: string[]): Backend[] {
  const all = status.value?.backends || []
  return names.map(name => all.find(b => b.name === name)).filter((b): b is Backend => !!b)
}

function appsUsing(name: string): string[] {
  return (status.value?.apps || []).filter(app => app.backends.includes(name)).map(app => app.name)
}
</script>

<style scoped>
.summary {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 26px;
  color: var(--ink-2);
}

.summary strong {
  font-family: var(--font-display);
  font-size: 22px;
  color: var(--ink);
  margin-right: 4px;
}

.summary .bad strong {
  color: var(--bad);
}

.signs {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(460px, 1fr));
  gap: 16px;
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

.small {
  font-size: var(--text-xs);
}

td.bad {
  color: var(--bad);
  font-weight: 600;
}

@media (max-width: 1100px) {
  .signs {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
