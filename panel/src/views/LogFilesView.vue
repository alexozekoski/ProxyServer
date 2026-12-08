<template>
  <div class="stack">
    <p v-if="error" class="problem">{{ error }}</p>

    <PanelCard title="Log files" subtitle="One file per day with every request, written by the log service">
      <template #actions>
        <span class="state" :class="{ on: state?.enabled }">{{ state?.enabled ? 'On' : 'Off' }}</span>
      </template>

      <form class="settings" @submit.prevent="askPassword">
        <label class="switch">
          <input v-model="form.enabled" type="checkbox" />
          <span>Write log files</span>
        </label>
        <label class="field">
          <span>Keep files for</span>
          <span class="with-unit">
            <input v-model.number="form.keep_days" class="input" type="number" min="0" step="1" />
            <span class="muted">days</span>
          </span>
          <small class="muted">0 keeps them all. Older files are deleted once a day.</small>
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
      <p v-if="state" class="muted small">{{ num(state.lines_written) }} lines written since the proxy started.</p>
    </PanelCard>

    <PanelCard title="Files" :subtitle="state ? `${state.files.length} files in ${state.folder}` : ''" flush>
      <div class="table-wrap">
        <table v-if="state && state.files.length" class="data">
          <thead>
            <tr>
              <th>File</th>
              <th class="num">Size</th>
              <th>Last written</th>
              <th />
            </tr>
          </thead>
          <tbody>
            <tr v-for="file in state.files" :key="file.name">
              <td>
                <strong class="mono">{{ file.name }}</strong>
                <span v-if="file.current" class="today">today</span>
              </td>
              <td class="num">{{ bytes(file.size) }}</td>
              <td class="muted">{{ dateTime(file.modified) }}</td>
              <td class="num actions">
                <button class="btn btn-quiet" @click="openFile(file.name)">View</button>
                <a class="btn btn-quiet" :href="api.logDownloadUrl(file.name)" download>Download</a>
              </td>
            </tr>
          </tbody>
        </table>
        <EmptyState
          v-else-if="state"
          title="No log files"
          :text="state.enabled ? 'The first file appears with the next request.' : 'Turn on log files above to start writing them.'"
        />
      </div>
    </PanelCard>

    <SideDrawer :open="!!viewing" :title="viewing || ''" :subtitle="lines ? `${num(lines.total)} lines${lineSearch ? ' match' : ''}` : ''" width="min(1000px, 96vw)" @close="viewing = null">
      <div class="viewer-tools">
        <input v-model="lineSearch" class="input grow" type="search" placeholder="Show only lines that contain…" aria-label="Filter lines" />
        <button class="btn" @click="loadLines">Refresh</button>
      </div>
      <p v-if="linesError" class="problem">{{ linesError }}</p>
      <pre v-if="lines" class="lines"><code v-for="(line, i) in lines.lines" :key="i" :class="lineClass(line)">{{ line }}
</code></pre>
      <div v-if="lines && lines.pages > 1" class="viewer-pages">
        <button class="btn" :disabled="lines.page >= lines.pages" @click="linePage = lines.page + 1">Older</button>
        <span class="muted">Page {{ lines.page }} of {{ lines.pages }} (page 1 is the end of the file)</span>
        <button class="btn" :disabled="lines.page <= 1" @click="linePage = lines.page - 1">Newer</button>
      </div>
    </SideDrawer>

    <PasswordDialog :open="confirming" :busy="saving" :error="saveError" @confirm="save" @cancel="confirming = false" />
  </div>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import PanelCard from '@/components/ui/PanelCard.vue'
import EmptyState from '@/components/ui/EmptyState.vue'
import SideDrawer from '@/components/ui/SideDrawer.vue'
import PasswordDialog from '@/components/ui/PasswordDialog.vue'
import { api, LogFilesState, LogLines } from '@/api'
import { usePolling } from '@/composables/usePolling'
import { bytes, dateTime, num } from '@/format'

const { data: state, error, refresh } = usePolling<LogFilesState>(() => api.logFiles(), 5000)

// the form starts from the settings and keeps what the user typed
const form = reactive({ enabled: false, keep_days: 30, folder: 'logs' })
const original = reactive({ enabled: false, keep_days: 30, folder: 'logs' })
let loaded = false

async function loadSettings() {
  const view = await api.config()
  const section = view.config.log_files || {}
  original.enabled = !!section.enabled
  original.keep_days = typeof section.keep_days === 'number' ? section.keep_days : 30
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
    saveError.value = null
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
    config.log_files = { ...(config.log_files || {}), enabled: form.enabled, keep_days: form.keep_days, folder: form.folder.trim() || 'logs' }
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

// viewer
const viewing = ref<string | null>(null)
const lines = ref<LogLines | null>(null)
const linesError = ref<string | null>(null)
const linePage = ref(1)
const lineSearch = ref('')

async function loadLines() {
  if (!viewing.value) return
  try {
    lines.value = await api.logLines(viewing.value, linePage.value, 300, lineSearch.value || undefined)
    linesError.value = null
  } catch (e) {
    linesError.value = e instanceof Error ? e.message : String(e)
  }
}

function openFile(name: string) {
  viewing.value = name
  linePage.value = 1
  lineSearch.value = ''
  lines.value = null
  loadLines()
}

let searchTimer: number | undefined
watch(lineSearch, () => {
  window.clearTimeout(searchTimer)
  searchTimer = window.setTimeout(() => {
    linePage.value = 1
    loadLines()
  }, 300)
})
watch(linePage, () => loadLines())

function lineClass(line: string): string {
  const match = /" (\d{3}) /.exec(line)
  if (!match) return ''
  const code = Number(match[1])
  return code >= 500 ? 's5' : code >= 400 ? 's4' : ''
}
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
  color: #1f7a51;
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
  color: var(--ok);
  font-weight: 600;
}

.small {
  font-size: var(--text-xs);
}

.problem {
  color: var(--bad);
  font-size: var(--text-sm);
}

.today {
  margin-left: 8px;
  font-size: 11px;
  font-weight: 700;
  color: var(--sign);
}

.actions {
  white-space: nowrap;
}

.actions .btn {
  height: 30px;
  text-decoration: none;
  color: var(--ink);
}

.viewer-tools {
  display: flex;
  gap: 8px;
  margin-bottom: 12px;
}

.viewer-tools .grow {
  flex: 1;
}

.lines {
  margin: 0;
  padding: 12px 14px;
  background: #0d1630;
  color: #d8e1f2;
  border-radius: 10px;
  font-family: var(--font-mono);
  font-size: 12.5px;
  line-height: 1.6;
  overflow-x: auto;
  white-space: pre;
}

.lines code {
  display: block;
}

.lines .s4 {
  color: #f0b45a;
}

.lines .s5 {
  color: #ff8a80;
}

.viewer-pages {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-top: 12px;
  font-size: var(--text-sm);
}
</style>
