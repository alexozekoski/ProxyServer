/*
 * Calls to the admin server of the proxy (same origin). The login is a token
 * the server keeps in memory and sends as an HttpOnly cookie: nothing is
 * stored by the panel, and after a restart of the proxy every call answers
 * 401, which sends the panel back to the login.
 */
import { session } from './session'

export interface SessionInfo {
  authenticated: boolean
  login_configured: boolean
  username?: string
}

export interface StatusApp {
  name: string
  domains: string[]
  path: string
  balancer: string
  sticky_cookie: string | null
  ssl: boolean
  backends: string[]
  folder?: string
  fallback?: string | null
  cache_max_age?: number
  cache_html_max_age?: number
  cache_immutable?: boolean
  cache_memory?: number
}

export interface Backend {
  name: string
  host: string
  port: number
  tls: boolean
  protocol: string
  weight: number
  max_connections: number
  available: boolean
  healthy: boolean
  health_error: string | null
  draining: boolean
  active_connections: number
  idle_connections: number
  total_connections: number
  total_failures: number
  total_reused: number
}

export interface Certificate {
  domain: string
  names: string[]
  managed: boolean
  key_store: string | null
  redirect_http: boolean
  loaded: boolean
  expires_at?: number
  days_left?: number
  issuer?: string
  last_renewal: number
  error: string | null
}

export interface Status {
  running: boolean
  port: number
  https_port: number
  started_at: number
  uptime_ms: number
  active_exchanges: number
  queued: number
  open_client_connections: number
  trusted_client_connections: number
  idle_client_connections: number
  total_requests: number
  total_websockets: number
  total_bad_gateway: number
  total_gateway_timeout: number
  total_no_backend: number
  total_queued: number
  total_queue_timeouts: number
  total_retries: number
  total_trusted: number
  total_reloads: number
  total_no_app: number
  total_redirects: number
  health_check_rounds: number
  apps: StatusApp[]
  certificates: Certificate[]
  backends: Backend[]
}

export type StatusClass = 's1xx' | 's2xx' | 's3xx' | 's4xx' | 's5xx' | 'none'

export interface MetricBucket {
  t: number
  count: number
  none: number
  s1xx: number
  s2xx: number
  s3xx: number
  s4xx: number
  s5xx: number
  avg_ms: number
  p95_ms: number
  max_ms: number
  bytes_in: number
  bytes_out: number
  websockets: number
  /** Requests by protocol: HTTP/1.x, HTTP/2 and HTTP/3 (absent from a proxy before HTTP/3). */
  http1?: number
  http2?: number
  http3?: number
}

export interface Metrics {
  minutes: number
  now: number
  buckets: MetricBucket[]
  /** Only the last minutes are in buckets (the live data between two full lists); the totals cover the whole range. */
  tail?: boolean
  totals: {
    count: number
    none: number
    s1xx: number
    s2xx: number
    s3xx: number
    s4xx: number
    s5xx: number
    avg_ms: number
    bytes_in: number
    bytes_out: number
    http1?: number
    http2?: number
    http3?: number
  }
  apps: Record<string, number>
}

/** Where an IP is, from the cache of the IP locations (no lookup on the way). */
export interface Place {
  flag?: string
  country_code?: string
  country?: string
  city?: string
}

/** A line of the IP locations cache: what ipwho.is answered, and when. */
export interface IpLocationEntry {
  ip: string
  time: number
  date?: string
  success: boolean
  message?: string
  type?: string
  continent?: string
  continent_code?: string
  country?: string
  country_code?: string
  region?: string
  region_code?: string
  city?: string
  postal?: string
  latitude?: number
  longitude?: number
  flag?: string
  isp?: string
  org?: string
  domain?: string
  asn?: number | string
  timezone?: string
  utc?: string
}

/**
 * found: in the cache (stale: older than max_age_days, looked up again);
 * pending: waiting for the lookup; private: a private or reserved address;
 * invalid: not an IP; off: IP locations are turned off; unknown: not in the
 * cache and not queued.
 */
/** The IP locations service: its settings, cache and lookups. */
export interface IpLocationsState {
  enabled: boolean
  file: string
  max_age_days: number
  daily_limit: number
  loaded: boolean
  entries: number
  queued: number
  lookups_today: number
  total_lookups: number
  total_failures: number
  paused_until: number
  error: string | null
}

export interface IpLocation {
  ip: string
  status: 'found' | 'pending' | 'private' | 'invalid' | 'off' | 'unknown'
  stale?: boolean
  location?: IpLocationEntry
  queued?: number
  paused_until?: number
  error?: string | null
}

export interface Exchange {
  id: number
  time: number
  client_ip: string
  method: string
  target: string
  host: string | null
  app: string | null
  backend: string | null
  status: number
  duration_ms: number
  bytes_from_client: number
  bytes_to_client: number
  websocket: boolean
  attempts: number
  error: string | null
  protocol?: string | null
  tls?: boolean
  place?: Place
}

export interface RequestsPage {
  page: number
  size: number
  total: number
  kept: number
  capacity: number
  items: Exchange[]
  apps: string[]
  methods: string[]
  protocols?: string[]
}

export type ConnectionKind = 'http' | 'http2' | 'http3' | 'websocket'

export interface ActiveConnection {
  id: number
  kind: ConnectionKind
  protocol: string
  ip: string
  server_port: number
  tls: boolean
  started_at: number
  duration_ms: number
  requests: number
  status: number
  blocked: boolean
  method: string | null
  path: string | null
  host: string | null
  place?: Place
}

export interface ClosedConnection {
  id: number
  kind: ConnectionKind
  address: string
  port: number
  local_port: number
  server_port: number
  protocol: string
  connected_at: number | null
  closed_at: number | null
  duration: number
  requests: number
  method: string | null
  path: string | null
  status: number
  outcome: string
  tls: string | null
  place?: Place
}

export interface Connections {
  active: ActiveConnection[]
  closed: ClosedConnection[]
}

export interface SchedulerSummary {
  id: number
  name: string
  alive: boolean
  virtual_thread: boolean
  is_dynamic?: boolean
  is_daemon?: boolean
  max_executor?: number
  peak_executors?: number
  total_tasks_completed?: number
  total_tasks_scheduled?: number
  total_tasks_canceled?: number
  total_task_execution_time?: number
  executors: number
  busy_executors: number
  running_tasks: string[]
  queued_tasks: number
  log_size: number
}

export interface Schedulers {
  alive: SchedulerSummary[]
  finished: SchedulerSummary[]
  finished_kept: number
}

// The full JSON of a scheduler: its keys depend on the Scheduler library
// eslint-disable-next-line @typescript-eslint/no-explicit-any
export type SchedulerDetail = Record<string, any>

export interface LogFile {
  name: string
  size: number
  modified: number
  current: boolean
}

export interface CleanupState {
  last_run: number
  interval: number
  last_deleted: number
  total_deleted: number
  error: string | null
  kinds: { prefix: string; folder: string; keep_days: number }[]
}

export interface LogFilesState {
  enabled: boolean
  folder: string
  keep_days: number
  lines_written: number
  lines_dropped?: number
  error: string | null
  files: LogFile[]
  cleanup?: CleanupState
}

export interface LogLines {
  name: string
  page: number
  size: number
  total: number
  pages: number
  lines: string[]
}

// eslint-disable-next-line @typescript-eslint/no-explicit-any
export type JsonObject = Record<string, any>

export interface ConfigView {
  file: string
  exists?: boolean
  config: JsonObject
}

export interface SaveResult {
  saved: boolean
  warning: string | null
  config: JsonObject
}

export interface ServerInfo {
  kind: 'http' | 'https'
  port: number
  address?: string
  running: boolean
  state: string | null
  tls: boolean
  tls_protocols?: string[]
  tls_cipher_suites?: number
  http2: boolean
  /** HTTP/3 (QUIC on the UDP port of the same number), on the HTTPS port only. */
  http3?: boolean
  http3_running?: boolean
  http3_port?: number
  http3_connections?: number
  http3_alt_svc?: string | null
  keep_alive: boolean
  virtual_thread: boolean
  backlog: number
  http_clients: number
  websocket_clients: number
  http2_connections: number
  idle_connections: number
  trusted_connections: number
  queued_http_clients: number
  tracked_ips: number
  connections: number
  total_http_clients: number
  total_websocket_clients: number
  total_rejected_connections: number
  total_rejected_http_clients: number
  total_queued_connections: number
  total_queued_http_clients: number
  total_write_timeouts: number
  total_min_rate_closes: number
  max_http_clients: number
  max_websocket_clients: number
  http2_max_concurrent_streams?: number
  max_connections_per_ip: number
  max_queued_connections_per_ip: number
  max_queued_http_clients: number
  max_header_length: number
  max_body_length: number
  header_timeout: number
  body_timeout: number
  keep_alive_timeout: number
  max_keep_alive_requests: number
  write_timeout: number
  websocket_write_timeout: number
  min_read_rate: number
  min_write_rate: number
  min_data_rate_grace_period: number
  trusted_proxies: string[]
  cpu_ms: number | null
}

export interface SystemInfo {
  os: string
  arch: string
  cores: number
  load_average: number
  java: string
  java_vendor: string
  pid: number
  host?: string
  started_at: number
  uptime_ms: number
  cpu_system?: number
  cpu_process?: number
  cpu_time_ms?: number
  memory?: { total: number; free: number; swap_total: number; swap_free: number }
  java_memory: { heap_used: number; heap_committed: number; heap_max: number; non_heap_used: number }
  gc: { name: string; count: number; time_ms: number }[]
  disks: { path: string; total: number; free: number }[]
}

export interface ThreadSummary {
  live: number
  peak: number
  daemon: number
  started: number
}

export interface ServerOverview {
  servers: ServerInfo[]
  system: SystemInfo
  threads: ThreadSummary
}

export interface ThreadItem {
  id: number
  name: string
  state: string
  daemon: boolean
  priority: number
  cpu_ms: number
  blocked_count: number
  waited_count: number
  lock: string | null
  /** jvm: a native thread, created by the JVM itself; app: created by Star (null: it ended meanwhile). */
  origin?: 'jvm' | 'app' | null
  /** Its thread group: system, InnocuousThreadGroup, CarrierThreads, main, VirtualThreads... */
  group?: string | null
}

export interface ThreadsPage {
  page: number
  size: number
  total: number
  cpu_time: boolean
  states: Record<string, number>
  /** How many threads are native (of the JVM) and how many are Star's. */
  origins?: { jvm: number; app: number }
  summary: ThreadSummary
  items: ThreadItem[]
}

export interface ThreadDetail extends ThreadItem {
  user_ms: number
  blocked_ms: number
  waited_ms: number
  in_native: boolean
  suspended: boolean
  lock_owner: string | null
  lock_owner_id: number | null
  stack: { class: string; method: string; file: string | null; line: number; native: boolean }[]
  stack_cut: boolean
}

export class ApiError extends Error {
  constructor(public status: number, message: string) {
    super(message)
  }
}

async function call<T>(method: 'GET' | 'POST', path: string, body?: unknown): Promise<T> {
  let response: Response
  try {
    response = await fetch(path, {
      method,
      credentials: 'same-origin',
      cache: 'no-store',
      headers: body === undefined ? undefined : { 'Content-Type': 'application/json' },
      body: body === undefined ? undefined : JSON.stringify(body)
    })
  } catch (e) {
    throw new ApiError(0, 'The proxy did not answer. Is it running?')
  }
  let data: unknown = null
  const text = await response.text()
  if (text) {
    try {
      data = JSON.parse(text)
    } catch (e) {
      data = null
    }
  }
  if (!response.ok) {
    const message = data && typeof data === 'object' && 'error' in data ? String((data as { error: unknown }).error) : `HTTP ${response.status}`
    if (response.status === 401 && path !== '/api/login') {
      session.expire()
    }
    throw new ApiError(response.status, message)
  }
  return data as T
}

function query(params: Record<string, string | number | undefined | null>): string {
  const parts: string[] = []
  for (const [key, value] of Object.entries(params)) {
    if (value !== undefined && value !== null && value !== '') {
      parts.push(`${encodeURIComponent(key)}=${encodeURIComponent(String(value))}`)
    }
  }
  return parts.length ? `?${parts.join('&')}` : ''
}

export const api = {
  session: () => call<SessionInfo>('GET', '/api/session'),
  login: (username: string, password: string) => call<SessionInfo>('POST', '/api/login', { username, password }),
  logout: () => call<SessionInfo>('POST', '/api/logout'),
  status: () => call<Status>('GET', '/api/status'),
  metrics: (minutes: number) => call<Metrics>('GET', `/api/panel/metrics${query({ minutes })}`),
  requests: (params: { page: number; size: number; q?: string; status?: string; app?: string; method?: string; protocol?: string }) =>
    call<RequestsPage>('GET', `/api/panel/requests${query(params)}`),
  connections: () => call<Connections>('GET', '/api/panel/connections'),
  server: () => call<ServerOverview>('GET', '/api/panel/server'),
  threads: (params: { page: number; size: number; q?: string; state?: string; sort?: string }) =>
    call<ThreadsPage>('GET', `/api/panel/threads${query(params)}`),
  thread: (id: number) => call<ThreadDetail>('GET', `/api/panel/threads/${id}`),
  schedulers: () => call<Schedulers>('GET', '/api/panel/schedulers'),
  scheduler: (id: number) => call<SchedulerDetail>('GET', `/api/panel/schedulers/${id}`),
  config: () => call<ConfigView>('GET', '/api/panel/config'),
  saveConfig: (password: string, config: JsonObject) => call<SaveResult>('POST', '/api/panel/config', { password, config }),
  logFiles: () => call<LogFilesState>('GET', '/api/panel/log-files'),
  logLines: (name: string, page: number, size: number, q?: string) =>
    call<LogLines>('GET', `/api/panel/log-files/${encodeURIComponent(name)}${query({ page, size, q })}`),
  logDownloadUrl: (name: string) => `/api/panel/log-files/${encodeURIComponent(name)}/download`,
  consoleFiles: () => call<LogFilesState>('GET', '/api/panel/console-files'),
  consoleLines: (name: string, page: number, size: number, q?: string) =>
    call<LogLines>('GET', `/api/panel/console-files/${encodeURIComponent(name)}${query({ page, size, q })}`),
  consoleDownloadUrl: (name: string) => `/api/panel/console-files/${encodeURIComponent(name)}/download`,
  ipLocation: (ip: string) => call<IpLocation>('GET', `/api/panel/ip-location${query({ ip })}`),
  ipLocations: () => call<IpLocationsState>('GET', '/api/panel/ip-locations')
}
