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
}

export interface Metrics {
  minutes: number
  now: number
  buckets: MetricBucket[]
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
  }
  apps: Record<string, number>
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
}

export type ConnectionKind = 'http' | 'http2' | 'websocket'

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

export interface LogFilesState {
  enabled: boolean
  folder: string
  keep_days: number
  lines_written: number
  error: string | null
  files: LogFile[]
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
  config: JsonObject
}

export interface SaveResult {
  saved: boolean
  warning: string | null
  config: JsonObject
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
  requests: (params: { page: number; size: number; q?: string; status?: string; app?: string; method?: string }) =>
    call<RequestsPage>('GET', `/api/panel/requests${query(params)}`),
  connections: () => call<Connections>('GET', '/api/panel/connections'),
  schedulers: () => call<Schedulers>('GET', '/api/panel/schedulers'),
  scheduler: (id: number) => call<SchedulerDetail>('GET', `/api/panel/schedulers/${id}`),
  config: () => call<ConfigView>('GET', '/api/panel/config'),
  saveConfig: (password: string, config: JsonObject) => call<SaveResult>('POST', '/api/panel/config', { password, config }),
  logFiles: () => call<LogFilesState>('GET', '/api/panel/log-files'),
  logLines: (name: string, page: number, size: number, q?: string) =>
    call<LogLines>('GET', `/api/panel/log-files/${encodeURIComponent(name)}${query({ page, size, q })}`),
  logDownloadUrl: (name: string) => `/api/panel/log-files/${encodeURIComponent(name)}/download`
}
