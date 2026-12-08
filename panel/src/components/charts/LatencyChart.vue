<template>
  <ChartCanvas type="line" :data="data" :options="options" height="220px" label="Response time per interval: average and 95th percentile" />
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { ChartData, ChartOptions } from 'chart.js'
import ChartCanvas from './ChartCanvas.vue'
import { LATENCY_COLORS, tooltipStyle } from './setup'
import { MetricBucket } from '@/api'
import { hourMinute, millis } from '@/format'

const props = defineProps<{ buckets: MetricBucket[] }>()

const data = computed<ChartData<'line'>>(() => {
  // minutes without requests are gaps, not zeros
  const value = (b: MetricBucket, v: number) => (b.count > 0 ? v : null)
  return {
    labels: props.buckets.map(b => hourMinute(b.t)),
    datasets: [
      {
        label: '95th percentile',
        data: props.buckets.map(b => value(b, b.p95_ms)),
        borderColor: LATENCY_COLORS.p95,
        borderWidth: 2,
        borderDash: [5, 4],
        pointRadius: 0,
        pointHoverRadius: 5,
        pointHoverBorderColor: '#ffffff',
        pointHoverBorderWidth: 2,
        pointBackgroundColor: LATENCY_COLORS.p95,
        tension: 0.25,
        spanGaps: false
      },
      {
        label: 'Average',
        data: props.buckets.map(b => value(b, b.avg_ms)),
        borderColor: LATENCY_COLORS.avg,
        backgroundColor: 'rgba(59, 130, 196, 0.10)',
        fill: 'origin',
        borderWidth: 2,
        pointRadius: 0,
        pointHoverRadius: 5,
        pointHoverBorderColor: '#ffffff',
        pointHoverBorderWidth: 2,
        pointBackgroundColor: LATENCY_COLORS.avg,
        tension: 0.25,
        spanGaps: false
      }
    ]
  }
})

const options = computed<ChartOptions<'line'>>(() => ({
  interaction: { mode: 'index', intersect: false },
  plugins: {
    legend: { display: false },
    tooltip: {
      ...tooltipStyle,
      callbacks: {
        label: item => ` ${item.dataset.label}: ${millis(item.raw as number)}`
      }
    }
  },
  scales: {
    x: { grid: { display: false }, ticks: { maxRotation: 0, autoSkip: true, autoSkipPadding: 22 } },
    y: {
      beginAtZero: true,
      border: { display: false },
      ticks: { callback: value => millis(Number(value)) }
    }
  }
}))
</script>
