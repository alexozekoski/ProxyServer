<template>
  <div class="stack">
    <div class="filebar">
      <div>
        <span class="muted small">Settings file</span>
        <div class="mono path">{{ view?.file || '…' }}</div>
        <div v-if="view && view.exists === false" class="small new-file">
          Not created yet: only the panel is running. Edit the settings below, fill in admin.username and admin.password, and save to create it.
        </div>
      </div>
      <div class="toolbar">
        <span v-if="notice" class="notice" :class="{ warn: noticeWarn }">{{ notice }}</span>
        <button v-if="!editing" class="btn btn-primary" :disabled="!view" @click="startEdit">Edit settings</button>
        <template v-else>
          <button class="btn" @click="editing = false">Cancel</button>
          <button class="btn btn-primary" :disabled="!!parseError" @click="confirming = true">Save…</button>
        </template>
      </div>
    </div>

    <p v-if="loadError" class="problem">{{ loadError }}</p>

    <!-- editor -->
    <PanelCard
      v-if="editing"
      title="Edit as JSON"
      :subtitle="view && view.exists === false
        ? 'Example settings for the new file. admin.username and admin.password are the login of the panel from the next start.'
        : 'Passwords show as ******** and stay as they are unless you replace them. The admin user and password can only be changed in the file.'"
    >
      <div class="editor" :class="{ invalid: parseError }">
        <div ref="gutter" class="gutter" aria-hidden="true">
          <span v-for="n in lineCount" :key="n">{{ n }}</span>
        </div>
        <textarea v-model="text" spellcheck="false" aria-label="Settings JSON" @keydown.tab.prevent="indent" @scroll="syncGutter" />
      </div>
      <p v-if="parseError" class="problem">{{ parseError }}</p>
      <p v-else class="muted small">Valid JSON. The proxy checks the settings again when you save.</p>
    </PanelCard>

    <!-- read-only map -->
    <SkeletonBlock v-if="!view && !loadError" height="420px" />
    <template v-if="config && !editing">
      <PanelCard title="Ports" subtitle="Where the proxy listens">
        <div class="ports">
          <div class="port">
            <span class="label">HTTP</span>
            <strong>{{ config.port ?? 8080 }}</strong>
            <span class="muted small">Every app without HTTPS{{ anySsl ? ', and the redirects to HTTPS' : '' }}</span>
          </div>
          <div class="port" :class="{ off: !anySsl }">
            <span class="label">HTTPS</span>
            <strong>{{ anySsl ? config.https_port ?? 443 : 'off' }}</strong>
            <span class="muted small">{{ anySsl ? `Apps with ssl: ${sslApps.join(', ')}` : 'Opens when an app has ssl' }}</span>
          </div>
          <div class="port" :class="{ off: !anySsl || !http3On }">
            <span class="label">HTTP/3</span>
            <strong>{{ anySsl && http3On ? `UDP ${config.https_port ?? 443}` : 'off' }}</strong>
            <span class="muted small">{{ !anySsl ? 'With HTTPS' : http3On ? 'QUIC on the HTTPS port number: let UDP in on the firewall' : '"http3": false in the file' }}</span>
          </div>
          <div class="port" :class="{ off: !panelHost }">
            <span class="label">Panel</span>
            <strong class="host">{{ panelHost ? `${panelHost}.*` : 'off' }}</strong>
            <span class="muted small">{{ panelHost ? `On the HTTP port, for hosts like ${panelHost}.${location}` : 'Set admin.host to open it on the HTTP port' }}</span>
          </div>
          <div v-if="adminPort" class="port">
            <span class="label">Panel on its own port</span>
            <strong>{{ adminPort }}</strong>
            <span class="muted small">admin.port</span>
          </div>
        </div>
      </PanelCard>

      <PanelCard title="Apps" subtitle="Checked in this order: the first app that matches the host and path takes the request" flush>
        <div class="table-wrap">
          <table class="data apps">
            <thead>
              <tr>
                <th>App</th>
                <th>Answers</th>
                <th>Goes to</th>
                <th>Serving</th>
                <th>Changes</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="(app, i) in apps" :key="i">
                <td>
                  <strong class="app-name">{{ app.name || `app-${i + 1}` }}</strong>
                  <div v-if="app.ssl" class="small https">HTTPS {{ app.ssl === true || !app.ssl.key_store ? '(certbot)' : '(own keystore)' }}</div>
                </td>
                <td>
                  <div v-for="domain in domainsOf(app)" :key="domain" class="domain">{{ domain }}</div>
                  <div v-if="!domainsOf(app).length" class="muted">Any host</div>
                  <div v-if="app.path && app.path !== '/'" class="mono small path-prefix">path {{ app.path }}</div>
                </td>
                <td v-if="app.folder">
                  <div class="backend">
                    <span class="arrow" aria-hidden="true">→</span>
                    <span class="mono">folder {{ app.folder }}</span>
                  </div>
                  <div class="muted small">index {{ app.index || 'index.html' }}<template v-if="app.fallback">, fallback {{ app.fallback }}</template></div>
                </td>
                <td v-else>
                  <div v-for="(backend, j) in app.backends || []" :key="j" class="backend">
                    <span class="arrow" aria-hidden="true">→</span>
                    <span class="mono">{{ backend.tls ? 'https' : 'http' }}://{{ backend.host }}:{{ backend.port }}</span>
                    <span v-if="backend.protocol === 'h2'" class="tag">HTTP/2</span>
                    <span v-if="backend.weight && backend.weight !== 1" class="tag">weight {{ backend.weight }}</span>
                    <span v-if="backend.max_connections" class="tag">max {{ backend.max_connections }}</span>
                  </div>
                </td>
                <td v-if="app.folder" class="small">
                  Static files
                  <div class="muted">{{ cacheText(app.cache) }}</div>
                </td>
                <td v-else class="small">
                  {{ balancerName(app.balancer) }}
                  <div v-if="app.sticky_cookie" class="muted">sticky cookie {{ app.sticky_cookie }}</div>
                </td>
                <td class="small">
                  <div v-if="app.strip_prefix">Removes {{ app.path }} from the path</div>
                  <div v-if="app.rewrite_prefix">Adds {{ app.rewrite_prefix }} to the path</div>
                  <div v-for="(value, key) in app.set_request_headers || {}" :key="`rq-${key}`">Request header {{ key }}: {{ value }}</div>
                  <div v-for="key in app.remove_request_headers || []" :key="`rqr-${key}`">Removes request header {{ key }}</div>
                  <div v-for="(value, key) in app.set_response_headers || {}" :key="`rs-${key}`">Response header {{ key }}: {{ value }}</div>
                  <div v-for="key in app.remove_response_headers || []" :key="`rsr-${key}`">Removes response header {{ key }}</div>
                  <span v-if="!hasChanges(app)" class="muted">None</span>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </PanelCard>

      <div class="pair">
        <PanelCard title="Timeouts and limits" subtitle="Times in milliseconds; blank means the default">
          <dl class="kv">
            <div v-for="item in limits" :key="item.key">
              <dt>{{ item.label }}</dt>
              <dd :class="{ muted: config[item.key] === undefined }">{{ config[item.key] === undefined ? `default (${item.fallback})` : formatValue(config[item.key]) }}</dd>
            </div>
          </dl>
        </PanelCard>

        <div class="stack">
          <PanelCard title="Panel access" subtitle="The user and password are only in the file">
            <dl class="kv">
              <div><dt>Address</dt><dd :class="panelHost ? 't-info' : 't-muted'">{{ panelHost ? `${panelHost}.<IP or domain>` : 'off' }}</dd></div>
              <div v-if="adminPort"><dt>Own port</dt><dd>{{ adminPort }}</dd></div>
              <div><dt>Allowed addresses</dt><dd>{{ allowList.length ? allowList.join(', ') : 'Any address' }}</dd></div>
              <div v-if="config.admin && config.admin.session_timeout"><dt>Login lasts</dt><dd>{{ duration(config.admin.session_timeout) }}</dd></div>
            </dl>
          </PanelCard>
          <PanelCard title="Health check">
            <dl v-if="config.health_check && config.health_check.path" class="kv">
              <div><dt>Path</dt><dd class="mono">{{ config.health_check.path }}</dd></div>
              <div><dt>Every</dt><dd>{{ millis(config.health_check.interval ?? 5000) }}</dd></div>
              <div><dt>Out after</dt><dd>{{ config.health_check.unhealthy_after ?? 2 }} failures</dd></div>
              <div><dt>Back after</dt><dd>{{ config.health_check.healthy_after ?? 1 }} passes</dd></div>
            </dl>
            <p v-else class="muted small">Off: a backend is taken out only when it refuses connections.</p>
          </PanelCard>
          <PanelCard title="Log files">
            <dl class="kv">
              <div><dt>State</dt><dd :class="logFilesOn ? 't-ok' : 't-muted'">{{ logFilesOn ? 'On' : 'Off' }}</dd></div>
              <div><dt>Folder</dt><dd class="mono">{{ (config.log_files && config.log_files.folder) || 'logs' }}</dd></div>
              <div><dt>Kept for</dt><dd>{{ keepDaysText }}</dd></div>
            </dl>
          </PanelCard>
          <PanelCard title="IP locations" subtitle="Where the clients are, from ipwho.is; click an IP in Requests or Connections">
            <dl class="kv">
              <div><dt>State</dt><dd :class="ipSettings.enabled ? 't-ok' : 't-muted'">{{ ipSettings.enabled ? 'On' : 'Off' }}</dd></div>
              <div><dt>Cache file</dt><dd class="mono">{{ ipSettings.folder }}/ip-locations.jsonl</dd></div>
              <div><dt>Looked up again after</dt><dd>{{ ipSettings.maxAgeDays }} days</dd></div>
              <div><dt>Lookups a day, at most</dt><dd>{{ ipSettings.dailyLimit > 0 ? num(ipSettings.dailyLimit) : 'No limit' }}</dd></div>
              <template v-if="ipState">
                <div><dt>IPs in the cache</dt><dd class="t-info">{{ num(ipState.entries) }}</dd></div>
                <div>
                  <dt>Lookups today</dt>
                  <dd>{{ num(ipState.lookups_today) }}<span v-if="ipState.queued" class="muted">, {{ num(ipState.queued) }} waiting</span></dd>
                </div>
                <div v-if="ipState.error"><dt>Last error</dt><dd class="t-bad small">{{ ipState.error }}</dd></div>
              </template>
            </dl>
          </PanelCard>
          <PanelCard title="Connection limits" subtitle="&quot;server&quot; in the file, for each port; blank means the default">
            <dl class="kv">
              <div v-for="item in serverLimits" :key="item.key">
                <dt>{{ item.label }}</dt>
                <dd :class="serverValue(item.key) === undefined ? 'muted' : 't-info'">{{ serverValue(item.key) === undefined ? `default (${item.fallback})` : formatValue(serverValue(item.key)) }}</dd>
              </div>
            </dl>
          </PanelCard>
        </div>
      </div>
    </template>

    <PasswordDialog :open="confirming" :busy="saving" :error="saveError" @confirm="save" @cancel="confirming = false" />
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import PanelCard from '@/components/ui/PanelCard.vue'
import SkeletonBlock from '@/components/ui/SkeletonBlock.vue'
import PasswordDialog from '@/components/ui/PasswordDialog.vue'
import { api, ConfigView, IpLocationsState, JsonObject } from '@/api'
import { duration, millis, num } from '@/format'

const view = ref<ConfigView | null>(null)
const loadError = ref<string | null>(null)
const config = computed(() => view.value?.config || null)

const ipState = ref<IpLocationsState | null>(null)

async function load() {
  try {
    view.value = await api.config()
    loadError.value = null
  } catch (e) {
    loadError.value = e instanceof Error ? e.message : String(e)
  }
  try {
    ipState.value = await api.ipLocations()
  } catch (e) {
    ipState.value = null // a proxy without IP locations
  }
}
load()

const apps = computed<JsonObject[]>(() => (Array.isArray(config.value?.apps) ? config.value?.apps : []) as JsonObject[])
const sslApps = computed(() => apps.value.filter(a => !!a.ssl).map((a, i) => a.name || `app-${i + 1}`))
const anySsl = computed(() => sslApps.value.length > 0)
const adminPort = computed(() => (config.value?.admin && config.value.admin.port) || 0)
const panelHost = computed<string>(() => (config.value?.admin && config.value.admin.host) || '')
// what comes after the prefix in the address bar now, as an example
const location = computed(() => {
  const host = window.location.hostname
  const prefix = panelHost.value
  return prefix && host.startsWith(prefix + '.') ? host.slice(prefix.length + 1) : '173.212.246.69'
})
const allowList = computed<string[]>(() => (config.value?.admin && Array.isArray(config.value.admin.allow) ? config.value.admin.allow : []))
const http3On = computed(() => config.value?.http3 !== false)
// the request log files are on unless "log_files": {"enabled": false}
const logFilesOn = computed(() => config.value?.log_files?.enabled !== false)

/** "ip_locations" of the file, with the defaults of the proxy. */
const ipSettings = computed(() => {
  const section = (config.value?.ip_locations || {}) as JsonObject
  return {
    enabled: section.enabled !== false,
    folder: String(section.folder || 'logs'),
    maxAgeDays: Number(section.max_age_days ?? 7),
    dailyLimit: Number(section.daily_limit ?? 900)
  }
})

const keepDaysText = computed(() => {
  const days = config.value?.log_files?.keep_days
  if (days === 0) return 'Forever'
  return `${days ?? 30} days`
})

const limits = [
  { key: 'connect_timeout', label: 'Connect to a backend', fallback: '5000' },
  { key: 'read_timeout', label: 'Wait for a response', fallback: '60000' },
  { key: 'idle_timeout', label: 'Body without data', fallback: '60000' },
  { key: 'websocket_idle_timeout', label: 'Idle WebSocket', fallback: 'no limit' },
  { key: 'retries', label: 'Retries on another backend', fallback: '1' },
  { key: 'max_fails', label: 'Failures to take a backend out', fallback: '1' },
  { key: 'fail_timeout', label: 'Time out of service', fallback: '10000' },
  { key: 'queue_timeout', label: 'Wait in the queue', fallback: '10000' },
  { key: 'max_queued', label: 'Requests in the queue', fallback: '1000' },
  { key: 'backend_keep_alive', label: 'Reuse backend connections', fallback: 'true' },
  { key: 'backend_max_idle', label: 'Idle connections per backend', fallback: '16' },
  { key: 'drain_timeout', label: 'Drain when stopping', fallback: '10000' },
  { key: 'watch_config', label: 'Apply file changes by itself', fallback: 'false' }
]

const serverLimits = [
  { key: 'max_http_clients', label: 'Requests at the same time', fallback: '1000' },
  { key: 'max_queued_http_clients', label: 'Requests waiting', fallback: '1000' },
  { key: 'max_websocket_clients', label: 'WebSockets', fallback: '1000' },
  { key: 'max_connections_per_ip', label: 'Connections per IP', fallback: '64' },
  { key: 'max_queued_connections_per_ip', label: 'Waiting per IP', fallback: '64' },
  { key: 'http2_max_concurrent_streams', label: 'HTTP/2 requests per connection', fallback: '100' }
]

/** A value of "server" in the file, or undefined when it is not there. */
function serverValue(key: string): unknown {
  const section = config.value?.server
  return section && typeof section === 'object' ? (section as JsonObject)[key] : undefined
}

function domainsOf(app: JsonObject): string[] {
  if (Array.isArray(app.domains)) return app.domains
  return app.domains ? [String(app.domains)] : []
}

function hasChanges(app: JsonObject): boolean {
  return !!(
    app.strip_prefix ||
    app.rewrite_prefix ||
    Object.keys(app.set_request_headers || {}).length ||
    (app.remove_request_headers || []).length ||
    Object.keys(app.set_response_headers || {}).length ||
    (app.remove_response_headers || []).length
  )
}

function cacheText(cache: JsonObject | undefined): string {
  const files = Number(cache?.max_age || 0)
  const pages = Number(cache?.html_max_age || 0)
  const memory = Number(cache?.memory || 0)
  const parts = [
    files > 0 ? `browser cache ${duration(files)}${cache?.immutable ? ' (immutable)' : ''}` : 'browsers check every time',
    pages > 0 ? `pages ${duration(pages)}` : 'pages checked on every visit',
  ]
  if (memory > 0) {
    parts.push(`in memory ${duration(memory)}`)
  }
  return parts.join(', ')
}

function balancerName(value: string | undefined): string {
  switch (value) {
    case 'round_robin':
      return 'Round robin'
    case 'weighted_round_robin':
      return 'Weighted round robin'
    case 'ip_hash':
      return 'Same backend per client IP'
    default:
      return 'Least connections'
  }
}

function formatValue(value: unknown): string {
  return typeof value === 'object' ? JSON.stringify(value) : String(value)
}

// editing
const editing = ref(false)
const gutter = ref<HTMLElement | null>(null)
function syncGutter(event: Event) {
  if (gutter.value) gutter.value.scrollTop = (event.target as HTMLTextAreaElement).scrollTop
}
const text = ref('')
const lineCount = computed(() => Math.max(1, text.value.split('\n').length))
const parseError = computed(() => {
  if (!editing.value) return null
  try {
    const parsed = JSON.parse(text.value)
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) return 'The settings must be a JSON object.'
    return null
  } catch (e) {
    return `Invalid JSON: ${e instanceof Error ? e.message : String(e)}`
  }
})

function startEdit() {
  if (!view.value) return
  text.value = JSON.stringify(view.value.config, null, 2)
  editing.value = true
  notice.value = ''
}

function indent(event: KeyboardEvent) {
  const area = event.target as HTMLTextAreaElement
  const start = area.selectionStart
  const end = area.selectionEnd
  text.value = `${text.value.slice(0, start)}  ${text.value.slice(end)}`
  requestAnimationFrame(() => {
    area.selectionStart = area.selectionEnd = start + 2
  })
}

const confirming = ref(false)
const saving = ref(false)
const saveError = ref<string | null>(null)
const notice = ref('')
const noticeWarn = ref(false)

async function save(password: string) {
  saving.value = true
  saveError.value = null
  try {
    const result = await api.saveConfig(password, JSON.parse(text.value))
    confirming.value = false
    editing.value = false
    view.value = { file: view.value?.file || '', exists: true, config: result.config }
    noticeWarn.value = !!result.warning
    notice.value = result.warning || 'Saved and applied'
  } catch (e) {
    saveError.value = e instanceof Error ? e.message : String(e)
  } finally {
    saving.value = false
  }
}
</script>

<style scoped>
.filebar {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
}

.new-file {
  margin-top: 6px;
  max-width: 60ch;
  color: var(--ink-2);
}

.path {
  font-size: var(--text-sm);
  word-break: break-all;
}

.small {
  font-size: var(--text-xs);
}

.notice {
  font-weight: 600;
  font-size: var(--text-sm);
  color: var(--ok-text);
}

.notice.warn {
  color: var(--warn-text);
}

.problem {
  color: var(--bad-text);
  font-size: var(--text-sm);
}

.ports {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(220px, 1fr));
  gap: 12px;
}

.port {
  display: grid;
  gap: 2px;
  padding: 14px 16px;
  border-radius: 12px;
  background: var(--sign);
  color: var(--sign-text);
  box-shadow: inset 0 0 0 3px var(--sign), inset 0 0 0 4.5px rgba(255, 255, 255, 0.85);
}

.port .label {
  font-weight: 600;
  font-size: var(--text-sm);
  color: var(--sign-muted);
}

.port strong {
  font-family: var(--font-display);
  font-size: var(--text-2xl);
  line-height: 1.1;
}

.port strong.host {
  font-size: var(--text-xl);
  padding: 4px 0 2px;
  overflow-wrap: anywhere;
}

.port .muted {
  color: var(--sign-muted);
}

.port.off {
  background: var(--surface-2);
  color: var(--ink-3);
  box-shadow: inset 0 0 0 1px var(--line);
}

.port.off .label,
.port.off .muted {
  color: var(--ink-3);
}

.apps td {
  vertical-align: top;
}

.domain {
  font-weight: 600;
  color: var(--info-text);
}

.app-name {
  color: var(--teal-text);
}

.path-prefix {
  color: var(--ink-2);
}

.https {
  color: var(--ok-text);
  font-weight: 600;
}

.backend {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 2px;
}

.arrow {
  color: var(--info-text);
  font-weight: 700;
}

.tag {
  font-size: 11px;
  font-weight: 600;
  padding: 1px 6px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--line-strong);
  color: var(--ink-2);
}

.pair {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1fr);
  gap: 20px;
  align-items: start;
}

.kv {
  display: grid;
  gap: 8px;
  margin: 0;
}

.kv div {
  display: flex;
  justify-content: space-between;
  gap: 16px;
  border-bottom: 1px dashed var(--line);
  padding-bottom: 6px;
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
  font-weight: 600;
  text-align: right;
  overflow-wrap: anywhere;
}

.editor {
  display: grid;
  grid-template-columns: auto 1fr;
  border: 1px solid var(--line-strong);
  border-radius: 10px;
  overflow: hidden;
  height: min(70vh, 720px);
  background: #0d1630;
}

.editor.invalid {
  border-color: var(--bad);
}

.gutter {
  display: flex;
  flex-direction: column;
  padding: 12px 8px;
  text-align: right;
  color: #5e6c93;
  font-family: var(--font-mono);
  font-size: 13px;
  line-height: 1.6;
  user-select: none;
  overflow: hidden;
  background: #0a1228;
}

.editor textarea {
  border: none;
  resize: none;
  padding: 12px 14px;
  background: transparent;
  color: #e3e9f5;
  font-family: var(--font-mono);
  font-size: 13px;
  line-height: 1.6;
  white-space: pre;
  overflow: auto;
  tab-size: 2;
}

.editor textarea:focus {
  box-shadow: none;
}

@media (max-width: 1100px) {
  .pair {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
