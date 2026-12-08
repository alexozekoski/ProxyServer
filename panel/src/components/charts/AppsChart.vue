<template>
  <ChartCanvas type="bar" :data="data" :options="options" :height="height" label="Requests per app in the selected range" />
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { ChartData, ChartOptions } from 'chart.js'
import ChartCanvas from './ChartCanvas.vue'
import { tooltipStyle } from './setup'
import { compact, num } from '@/format'

const props = defineProps<{ apps: Record<string, number> }>()

// the 8 busiest; the rest is folded into "Other"
const rows = computed(() => {
  const sorted = Object.entries(props.apps).sort((a, b) => b[1] - a[1])
  const top = sorted.slice(0, 8)
  const rest = sorted.slice(8).reduce((n, [, v]) => n + v, 0)
  if (rest > 0) top.push(['Other', rest])
  return top
})

const height = computed(() => `${Math.max(120, rows.value.length * 34 + 36)}px`)

const data = computed<ChartData<'bar'>>(() => ({
  labels: rows.value.map(([name]) => name),
  datasets: [
    {
      label: 'Requests',
      data: rows.value.map(([, value]) => value),
      backgroundColor: '#1b2d63',
      hoverBackgroundColor: '#0f1e4a',
      borderRadius: 4,
      borderSkipped: 'start',
      barPercentage: 0.7,
      categoryPercentage: 0.9
    }
  ]
}))

const options = computed<ChartOptions<'bar'>>(() => ({
  indexAxis: 'y',
  plugins: {
    legend: { display: false },
    tooltip: { ...tooltipStyle, callbacks: { label: item => ` ${num(item.raw as number)} requests` } }
  },
  scales: {
    x: { beginAtZero: true, border: { display: false }, ticks: { precision: 0, callback: value => compact(Number(value)) } },
    y: { grid: { display: false }, ticks: { color: '#16203a', font: { size: 13, weight: 500 } } }
  }
}))
</script>
