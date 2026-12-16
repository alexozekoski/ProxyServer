import {
  BarController,
  BarElement,
  CategoryScale,
  Chart,
  Filler,
  LinearScale,
  LineController,
  LineElement,
  PointElement,
  Tooltip
} from 'chart.js'
import { MetricBucket } from '@/api'

Chart.register(BarController, BarElement, LineController, LineElement, PointElement, CategoryScale, LinearScale, Tooltip, Filler)

// recessive axes and grid, the panel's type
Chart.defaults.font.family = "'Roboto', 'Segoe UI', system-ui, sans-serif"
Chart.defaults.font.size = 12
Chart.defaults.color = '#56627c'
Chart.defaults.borderColor = '#e7ebf3'
Chart.defaults.animation = false

/** Response-time lines: identity also carried by the dash and the legend. */
export const LATENCY_COLORS = { avg: '#3b82c4', p95: '#16203a' }

export const tooltipStyle = {
  backgroundColor: '#16203a',
  titleColor: '#ffffff',
  bodyColor: '#e9efed',
  titleFont: { family: "'Roboto', sans-serif", size: 13, weight: 500 as const },
  bodyFont: { family: "'Roboto', sans-serif", size: 12.5 },
  padding: 10,
  cornerRadius: 8,
  boxPadding: 4,
  usePointStyle: true
}

/**
 * Groups the minutes into bars of `size` minutes (sums; the average is
 * weighted by the requests; p95 and max keep the highest of the group).
 */
export function aggregate(buckets: MetricBucket[], size: number): MetricBucket[] {
  if (size <= 1) {
    return buckets
  }
  const out: MetricBucket[] = []
  for (let i = 0; i < buckets.length; i += size) {
    const group = buckets.slice(i, i + size)
    const count = group.reduce((n, b) => n + b.count, 0)
    out.push({
      t: group[0].t,
      count,
      none: group.reduce((n, b) => n + b.none, 0),
      s1xx: group.reduce((n, b) => n + b.s1xx, 0),
      s2xx: group.reduce((n, b) => n + b.s2xx, 0),
      s3xx: group.reduce((n, b) => n + b.s3xx, 0),
      s4xx: group.reduce((n, b) => n + b.s4xx, 0),
      s5xx: group.reduce((n, b) => n + b.s5xx, 0),
      avg_ms: count ? Math.round(group.reduce((n, b) => n + b.avg_ms * b.count, 0) / count) : 0,
      p95_ms: Math.max(...group.map(b => b.p95_ms)),
      max_ms: Math.max(...group.map(b => b.max_ms)),
      bytes_in: group.reduce((n, b) => n + b.bytes_in, 0),
      bytes_out: group.reduce((n, b) => n + b.bytes_out, 0),
      websockets: group.reduce((n, b) => n + b.websockets, 0),
      http1: group.reduce((n, b) => n + (b.http1 || 0), 0),
      http2: group.reduce((n, b) => n + (b.http2 || 0), 0),
      http3: group.reduce((n, b) => n + (b.http3 || 0), 0)
    })
  }
  return out
}

export { Chart }
