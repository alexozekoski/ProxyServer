<template>
  <div class="stack">
    <p v-if="error" class="problem">{{ error }}</p>

    <!-- the terminal of today, live -->
    <PanelCard v-if="kind.live" title="Today" :subtitle="todayFile ? `${todayFile.name}, ${bytes(todayFile.size)}` : 'What the program prints, as it prints it'">
      <LogViewer v-if="todayFile" :name="todayFile.name" :load="kind.lines" followable following height="52vh" :size="500" />
      <EmptyState
        v-else-if="state"
        title="Nothing saved today yet"
        :text="state.enabled ? 'The file of today appears with the next line the program prints.' : 'Turn on saving the terminal output below.'"
      />
    </PanelCard>

    <PanelCard :title="kind.title" :subtitle="kind.subtitle">
      <template #actions>
        <span class="state" :class="{ on: state?.enabled }">{{ state?.enabled ? 'On' : 'Off' }}</span>
      </template>

      <form class="settings" @submit.prevent="askPassword">
        <label class="switch">
          <input v-model="form.enabled" type="checkbox" />
          <span>{{ kind.switchLabel }}</span>
        </label>
        <label class="field">
          <span>Keep files for</span>
          <span class="with-unit">
            <input v-model.number="form.keep_days" class="input" type="number" min="0" step="1" />
            <span class="muted">days</span>
          </span>
          <small class="muted">0 keeps them all. Default {{ kind.defaultDays }}.</small>
        </label>
        <label class="field grow">
          <span>Folder</span>
          <input v-model="form.folder" class="input" placeholder="logs" />
          <small class="muted">Relative to the settings file. Now: <code>{{ state?.folder }}</code></small>
        </label>
        <div class="save">
          <button class="btn btn-primary" type="submit" :disabled="!changed">Save</button>
          <span v-if="saved" class="ok">Saved</span>
        </div>
      </form>
      <p v-if="state?.error" class="problem">Last error: {{ state.error }}</p>
      <p v-if="state" class="muted small">
        {{ num(state.lines_written) }} lines written since the start<template v-if="state.lines_dropped">, {{ num(state.lines_dropped) }} lost (the disk could not keep up)</template>.
      </p>
      <p v-if="cleanup" class="cleanup small">
        <span class="dot" aria-hidden="true" />
        <span>
          The <strong>Log cleanup</strong> service deletes the files older than {{ state?.keep_days ? `${state.keep_days} days` : '… (off: 0 keeps them all)' }}.
          It checks every {{ Math.round(cleanup.interval / 60000) }} minute{{ cleanup.interval === 60000 ? '' : 's' }}<template v-if="cleanup.last_run">; last cleanup at {{ clock(cleanup.last_run) }}, {{ cleanup.last_deleted }} file{{ cleanup.last_deleted === 1 ? '' : 's' }} deleted ({{ num(cleanup.total_deleted) }} since the start)</template>.
          <span v-if="cleanup.error" class="problem">{{ cleanup.error }}</span>
        </span>
      </p>
    </PanelCard>

    <PanelCard title="Files" :subtitle="state ? `${state.files.length} files in ${state.folder}` : ''" flush>
      <div class="table-wrap">
        <table v-if="state && state.files.length" class="data">
          <thead>
            <tr>
              <th>File</th>
              <th class="num">Size</th>
              <th>Last written</th>
              <th>Deleted on</th>
              <th />
            </tr>
          </thead>
          <tbody>
            <tr v-for="file in state.files" :key="file.name">
              <td>
                <strong class="mono">{{ file.name }}</strong>
                <span v-if="file.current" class="today">today</span>
              </td>
              <td class="num t-info">{{ bytes(file.size) }}</td>
              <td class="muted">{{ dateTime(file.modified) }}</td>
              <td class="muted small">{{ deletedOn(file.name) }}</td>
              <td class="num actions">
                <button class="btn btn-quiet" type="button" @click="viewing = file.name">View</button>
                <a class="btn btn-quiet" :href="kind.download(file.name)" download>Download</a>
              </td>
            </tr>
          </tbody>
        </table>
        <EmptyState v-else-if="state" title="No files yet" :text="state.enabled ? kind.emptyOn : kind.emptyOff" />
      </div>
    </PanelCard>

    <SideDrawer :open="!!viewing" :title="viewing || ''" width="min(1000px, 96vw)" @close="viewing = null">
      <LogViewer v-if="viewing" :name="viewing" :load="kind.lines" :followable="isToday(viewing)" />
    </SideDrawer>

    <PasswordDialog :open="confirming" :busy="saving" :error="saveError" @confirm="save" @cancel="confirming = false" />
  </div>
</template>

<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import PanelCard from '@/components/ui/PanelCard.vue'
import EmptyState from '@/components/ui/EmptyState.vue'
import SideDrawer from '@/components/ui/SideDrawer.vue'
import PasswordDialog from '@/components/ui/PasswordDialog.vue'
import LogViewer from '@/components/ui/LogViewer.vue'
import { api, LogFilesState, LogLines } from '@/api'
import { usePolling } from '@/composables/usePolling'
import { bytes, clock, dateTime, num } from '@/format'

interface Kind {
  key: string
  title: string
  subtitle: string
  switchLabel: string
  defaultEnabled: boolean
  defaultDays: number
  live: boolean
  emptyOn: string
  emptyOff: string
  state: () => Promise<LogFilesState>
  lines: (name: string, page: number, size: number, q?: string) => Promise<LogLines>
  download: (name: string) => string
}

const KINDS: Record<string, Kind> = {
  requests: {
    key: 'log_files',
    title: 'Request log files',
    subtitle: 'One file per day with every request, written by the log service',
    switchLabel: 'Write request log files',
    defaultEnabled: false,
    defaultDays: 30,
    live: false,
    emptyOn: 'The first file appears with the next request.',
    emptyOff: 'Turn on request log files above to start writing them.',
    state: api.logFiles,
    lines: api.logLines,
    download: api.logDownloadUrl
  },
  console: {
    key: 'console_files',
    title: 'Saving the terminal',
    subtitle: 'Everything the program prints (and its errors), one file per day',
    switchLabel: 'Save the terminal output',
    defaultEnabled: true,
    defaultDays: 7,
    live: true,
    emptyOn: 'The first file appears with the next line the program prints.',
    emptyOff: 'Turn on saving the terminal output above.',
    state: api.consoleFiles,
    lines: api.consoleLines,
    download: api.consoleDownloadUrl
  }
}

const props = withDefaults(defineProps<{ kind?: 'requests' | 'console' }>(), { kind: 'requests' })
// the route gives the kind (the screen is created again for each route)
const kind = computed<Kind>(() => KINDS[props.kind] || KINDS.requests)

const { data: state, error, refresh } = usePolling<LogFilesState>(() => kind.value.state(), 5000)
const cleanup = computed(() => state.value?.cleanup || null)
const todayFile = computed(() => state.value?.files.find(f => f.current) || null)

function isToday(name: string): boolean {
  return todayFile.value?.name === name
}

/** The day the cleanup deletes a file: its day plus the days kept. */
function deletedOn(name: string): string {
  const days = state.value?.keep_days || 0
  const match = /(\d{4})-(\d{2})-(\d{2})\.log$/.exec(name)
  if (!days || !match) return 'Kept'
  const day = new Date(Number(match[1]), Number(match[2]) - 1, Number(match[3]) + days)
  return day.toLocaleDateString('en-GB', { day: '2-digit', month: 'short', year: 'numeric' })
}

// the form starts from the settings and keeps what the user typed
const form = reactive({ enabled: kind.value.defaultEnabled, keep_days: kind.value.defaultDays, folder: 'logs' })
const original = reactive({ enabled: kind.value.defaultEnabled, keep_days: kind.value.defaultDays, folder: 'logs' })
let loaded = false

async function loadSettings() {
  const view = await api.config()
  const section = view.config[kind.value.key] || {}
  original.enabled = typeof section.enabled === 'boolean' ? section.enabled : kind.value.defaultEnabled
  original.keep_days = typeof section.keep_days === 'number' ? section.keep_days : kind.value.defaultDays
  original.folder = section.folder || 'logs'
  Object.assign(form, original)
  loaded = true
}
loadSettings().catch(() => undefined)

const changed = computed(
  () => loaded && (form.enabled !== original.enabled || form.keep_days !== original.keep_days || form.folder.trim() !== original.folder)
)

const confirming = ref(false)
const saving = ref(false)
const saveError = ref<string | null>(null)
const saved = ref(false)

function askPassword() {
  if (!Number.isInteger(form.keep_days) || form.keep_days < 0) {
    return
  }
  saveError.value = null
  confirming.value = true
}

async function save(password: string) {
  saving.value = true
  saveError.value = null
  try {
    const view = await api.config()
    const config = view.config
    const key = kind.value.key
    config[key] = { ...(config[key] || {}), enabled: form.enabled, keep_days: form.keep_days, folder: form.folder.trim() || 'logs' }
    await api.saveConfig(password, config)
    confirming.value = false
    saved.value = true
    window.setTimeout(() => (saved.value = false), 3000)
    await loadSettings()
    await refresh()
  } catch (e) {
    saveError.value = e instanceof Error ? e.message : String(e)
  } finally {
    saving.value = false
  }
}

const viewing = ref<string | null>(null)
</script>

<style scoped>
.state {
  font-weight: 700;
  font-size: var(--text-sm);
  padding: 4px 12px;
  border-radius: var(--radius-pill);
  background: var(--surface-2);
  border: 1px solid var(--line);
  color: var(--ink-3);
}

.state.on {
  background: rgba(46, 156, 106, 0.12);
  border-color: rgba(46, 156, 106, 0.4);
  color: var(--ok-text);
}

.settings {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  gap: 18px 28px;
}

.switch {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  font-weight: 600;
  height: 36px;
  margin-top: 22px;
}

.switch input {
  width: 18px;
  height: 18px;
  accent-color: var(--sign);
}

.field {
  display: grid;
  gap: 6px;
  font-weight: 500;
  font-size: var(--text-sm);
}

.field.grow {
  flex: 1 1 260px;
}

.with-unit {
  display: flex;
  align-items: center;
  gap: 8px;
}

.with-unit .input {
  width: 100px;
}

.save {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 22px;
}

.ok {
  color: var(--ok-text);
  font-weight: 600;
}

.small {
  font-size: var(--text-xs);
}

.problem {
  color: var(--bad-text);
  font-size: var(--text-sm);
}

.cleanup {
  display: flex;
  gap: 10px;
  align-items: baseline;
  margin: 12px 0 0;
  padding: 10px 12px;
  border-radius: 10px;
  background: var(--surface-2);
  border: 1px solid var(--line);
  color: var(--ink-2);
  line-height: 1.5;
}

.cleanup .dot {
  flex: none;
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: var(--ok);
  transform: translateY(-1px);
}

.today {
  margin-left: 8px;
  padding: 1px 7px;
  border-radius: var(--radius-pill);
  background: rgba(26, 127, 80, 0.1);
  font-size: 11px;
  font-weight: 700;
  color: var(--ok-text);
}

.actions {
  white-space: nowrap;
}

.actions .btn {
  height: 30px;
  text-decoration: none;
  color: var(--info-text);
}
</style>
