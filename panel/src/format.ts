/* Formatting shared by every screen. */

const numberFormat = new Intl.NumberFormat('en-US')

export function num(value: number | null | undefined): string {
  return value === null || value === undefined || Number.isNaN(value) ? '–' : numberFormat.format(value)
}

export function compact(value: number): string {
  if (Math.abs(value) < 1000) {
    return String(Math.round(value))
  }
  return new Intl.NumberFormat('en-US', { notation: 'compact', maximumFractionDigits: 1 }).format(value)
}

export function bytes(value: number | null | undefined): string {
  if (value === null || value === undefined || value < 0) {
    return '–'
  }
  const units = ['B', 'KB', 'MB', 'GB', 'TB']
  let n = value
  let unit = 0
  while (n >= 1024 && unit < units.length - 1) {
    n /= 1024
    unit++
  }
  return `${n >= 100 || unit === 0 ? Math.round(n) : n.toFixed(1)} ${units[unit]}`
}

export function millis(value: number | null | undefined): string {
  if (value === null || value === undefined || value < 0) {
    return '–'
  }
  if (value < 1000) {
    return `${Math.round(value)} ms`
  }
  if (value < 60_000) {
    return `${(value / 1000).toFixed(value < 10_000 ? 2 : 1)} s`
  }
  return duration(value)
}

export function duration(ms: number | null | undefined): string {
  if (ms === null || ms === undefined || ms < 0) {
    return '–'
  }
  const s = Math.floor(ms / 1000)
  const d = Math.floor(s / 86400)
  const h = Math.floor((s % 86400) / 3600)
  const m = Math.floor((s % 3600) / 60)
  const sec = s % 60
  if (d > 0) {
    return `${d}d ${h}h`
  }
  if (h > 0) {
    return `${h}h ${m}m`
  }
  if (m > 0) {
    return `${m}m ${sec}s`
  }
  return `${sec}s`
}

export function clock(time: number | null | undefined): string {
  if (!time) {
    return '–'
  }
  return new Date(time).toLocaleTimeString('en-GB', { hour: '2-digit', minute: '2-digit', second: '2-digit' })
}

export function hourMinute(time: number): string {
  return new Date(time).toLocaleTimeString('en-GB', { hour: '2-digit', minute: '2-digit' })
}

export function dateTime(time: number | null | undefined): string {
  if (!time) {
    return '–'
  }
  return new Date(time).toLocaleString('en-GB', {
    year: 'numeric',
    month: 'short',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit'
  })
}

export function ago(time: number | null | undefined, now = Date.now()): string {
  if (!time) {
    return '–'
  }
  const diff = Math.max(0, now - time)
  if (diff < 5000) {
    return 'just now'
  }
  return `${duration(diff)} ago`
}

export function statusClass(status: number): 's1xx' | 's2xx' | 's3xx' | 's4xx' | 's5xx' | 'none' {
  if (status >= 100 && status < 200) return 's1xx'
  if (status >= 200 && status < 300) return 's2xx'
  if (status >= 300 && status < 400) return 's3xx'
  if (status >= 400 && status < 500) return 's4xx'
  if (status >= 500 && status < 600) return 's5xx'
  return 'none'
}

export const STATUS_CLASSES = [
  { key: 's1xx', label: '1xx', name: 'Upgrades (WebSocket)', color: '#a35fc9' },
  { key: 's2xx', label: '2xx', name: 'Success', color: '#2e9c6a' },
  { key: 's3xx', label: '3xx', name: 'Redirects', color: '#2f78d6' },
  { key: 's4xx', label: '4xx', name: 'Client errors', color: '#d98e1c' },
  { key: 's5xx', label: '5xx', name: 'Server errors', color: '#cf3f3f' },
  { key: 'none', label: 'None', name: 'No response', color: '#8c989d' }
] as const

export type StatusKey = typeof STATUS_CLASSES[number]['key']
