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
    <div v-if="!data && !error" class="ports">
      <SkeletonBlock height="300px" />
      <SkeletonBlock height="300px" />
    </div>
    <div class="ports">
      <PanelCard v-for="server in servers" :key="server.kind" :title="`${server.kind === 'https' ? 'HTTPS' : 'HTTP'} port ${server.port}`" :subtitle="serverSubtitle(server)">
        <template #actions>
          <span class="state" :class="server.running ? 'up' : 'down'">
            <span class="dot" aria-hidden="true" />{{ server.running ? 'Listening' : 'Stopped' }}
          </span>
        </template>

        <div class="counters">
          <div><strong :class="countClass(server.http_clients, 't-info')">{{ num(server.http_clients) }}</strong><span>HTTP open</span></div>
          <div><strong :class="countClass(server.websocket_clients, 't-violet')">{{ num(server.websocket_clients) }}</strong><span>WebSocket</span></div>
          <div><strong :class="countClass(server.http2_connections, 't-info')">{{ num(server.http2_connections) }}</strong><span>HTTP/2</span></div>
          <div v-if="server.http3_running"><strong :class="countClass(server.http3_connections || 0, 't-teal')">{{ num(server.http3_connections || 0) }}</strong><span>HTTP/3</span></div>
          <div><strong :class="countClass(server.idle_connections, 't-teal')">{{ num(server.idle_connections) }}</strong><span>Idle keep-alive</span></div>
          <div><strong :class="countClass(server.trusted_connections, 't-ok')">{{ num(server.trusted_connections) }}</strong><span>Trusted</span></div>
          <div><strong :class="countClass(server.queued_http_clients, 't-warn')">{{ num(server.queued_http_clients) }}</strong><span>Waiting</span></div>
        </div>

        <div class="tags">
          <span class="tag" :class="server.http2 ? 'on' : 'off'">{{ server.http2 ? 'HTTP/2 on' : 'HTTP/2 off' }}</span>
          <span v-if="server.http3 !== undefined" class="tag" :class="http3Tone(server)" :title="http3Hint(server)">{{ http3Text(server) }}</span>
          <span class="tag" :class="server.keep_alive ? 'on' : 'off'">{{ server.keep_alive ? 'Keep-alive on' : 'Keep-alive off' }}</span>
          <span v-if="server.virtual_thread" class="tag on">Virtual threads</span>
          <template v-if="server.tls">
            <span v-for="protocol in server.tls_protocols || []" :key="protocol" class="tag tls">{{ protocol }}</span>
            <span class="tag tls">{{ server.tls_cipher_suites }} cipher suites</span>
          </template>
        </div>

        <div class="groups">
          <section>
            <h3>Since the start</h3>
            <dl class="kv">
              <div><dt>Connections accepted</dt><dd class="t-info">{{ num(server.connections) }}</dd></div>
              <div><dt>HTTP connections</dt><dd class="t-info">{{ num(server.total_http_clients) }}</dd></div>
              <div><dt>WebSockets</dt><dd :class="countClass(server.total_websocket_clients, 't-violet')">{{ num(server.total_websocket_clients) }}</dd></div>
              <div><dt>Refused (limits)</dt><dd :class="countClass(refused(server))">{{ num(refused(server)) }}</dd></div>
              <div><dt>Had to wait</dt><dd :class="countClass(server.total_queued_connections + server.total_queued_http_clients, 't-warn')">{{ num(server.total_queued_connections + server.total_queued_http_clients) }}</dd></div>
              <div><dt>Write timeouts</dt><dd :class="countClass(server.total_write_timeouts, 't-warn')">{{ num(server.total_write_timeouts) }}</dd></div>
              <div><dt>Closed for being too slow</dt><dd :class="countClass(server.total_min_rate_closes, 't-warn')">{{ num(server.total_min_rate_closes) }}</dd></div>
            </dl>
          </section>
          <section>
            <h3>Limits</h3>
            <dl class="kv">
              <div><dt>Requests at the same time</dt><dd class="t-info">{{ num(server.max_http_clients) }}</dd></div>
              <div><dt>Requests waiting, at most</dt><dd>{{ num(server.max_queued_http_clients) }}</dd></div>
              <div><dt>WebSockets</dt><dd class="t-violet">{{ num(server.max_websocket_clients) }}</dd></div>
              <div><dt>Per IP</dt><dd>{{ limit(server.max_connections_per_ip) }} <span class="muted">+{{ num(server.max_queued_connections_per_ip) }} waiting</span></dd></div>
              <div v-if="server.http2_max_concurrent_streams"><dt>HTTP/2 requests per connection</dt><dd>{{ num(server.http2_max_concurrent_streams) }}</dd></div>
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
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import PanelCard from '@/components/ui/PanelCard.vue'
import EmptyState from '@/components/ui/EmptyState.vue'
import SkeletonBlock from '@/components/ui/SkeletonBlock.vue'
import { api, ServerInfo, ServerOverview } from '@/api'
import { usePolling } from '@/composables/usePolling'
import { bytes, clock, countClass, num } from '@/format'

const live = ref(true)
const { data, error, updatedAt } = usePolling<ServerOverview>(() => api.server(), 4000, live)

const servers = computed(() => data.value?.servers || [])
const hasHttps = computed(() => servers.value.some(s => s.kind === 'https'))

function serverSubtitle(server: ServerInfo): string {
  const where = server.address && server.address !== '0.0.0.0' && server.address !== '::' ? `on ${server.address}` : 'on every address'
  return `Listening ${where}${server.state ? `, accept thread ${server.state.toLowerCase().replace('_', ' ')}` : ''}`
}

/** HTTP/3: on and answering on its UDP port, on but waiting for a certificate, or off. */
function http3Text(server: ServerInfo): string {
  if (server.http3_running) return `HTTP/3 on (UDP ${server.http3_port})`
  return server.http3 ? 'HTTP/3 starting' : 'HTTP/3 off'
}

function http3Tone(server: ServerInfo): string {
  if (server.http3_running) return 'on'
  return server.http3 ? 'wait' : 'off'
}

function http3Hint(server: ServerInfo): string {
  if (server.http3_running) return `Browsers learn it from the Alt-Svc header: ${server.http3_alt_svc || ''}`
  return server.http3 ? 'On in the settings: it opens when the first certificate is loaded' : '"http3": false in the settings'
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
  color: var(--bad-text);
}

.state.down .dot {
  background: var(--bad);
}

.counters {
  display: grid;
  /* one row, whatever the number of counters (HTTP/3 only on the HTTPS port) */
  grid-auto-flow: column;
  grid-auto-columns: minmax(0, 1fr);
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
}

.counters span {
  font-size: var(--text-xs);
  color: var(--ink-3);
}

.state.up {
  color: var(--ok-text);
}

.tag.on {
  color: var(--ok-text);
  border-color: rgba(26, 127, 80, 0.35);
  background: rgba(26, 127, 80, 0.07);
}

.tag.off {
  color: var(--ink-3);
}

.tag.wait {
  color: var(--warn-text);
  border-color: rgba(160, 90, 0, 0.35);
  background: rgba(217, 142, 28, 0.08);
}

.tag.tls {
  color: var(--info-text);
  border-color: rgba(29, 95, 192, 0.35);
  background: rgba(29, 95, 192, 0.06);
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
  color: var(--bad-text);
}

@media (max-width: 1100px) {
  .counters {
    grid-auto-flow: row;
    grid-template-columns: repeat(3, minmax(0, 1fr));
    row-gap: 12px;
  }
}

@media (max-width: 560px) {
  .ports {
    grid-template-columns: 1fr;
  }
}
</style>
