<template>
  <ChartCanvas type="bar" :data="data" :options="options" :height="height" label="Requests per interval, stacked by HTTP version" />
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { ChartData, ChartOptions, TooltipItem } from 'chart.js'
import ChartCanvas from './ChartCanvas.vue'
import { tooltipStyle } from './setup'
import { MetricBucket } from '@/api'
import { compact, hourMinute, num, PROTOCOLS, ProtocolKey } from '@/format'

const props = withDefaults(defineProps<{ buckets: MetricBucket[]; hidden: ProtocolKey[]; height?: string; step: number }>(), {
  height: '260px'
})

const data = computed<ChartData<'bar'>>(() => ({
  labels: props.buckets.map(b => hourMinute(b.t)),
  datasets: PROTOCOLS.filter(p => !props.hidden.includes(p.key)).map(p => ({
    label: p.label,
    data: props.buckets.map(b => b[p.key] || 0),
    backgroundColor: p.color,
    hoverBackgroundColor: p.color,
    // 2px surface gap between stacked segments
    borderColor: '#ffffff',
    borderWidth: { top: 2, right: 0, bottom: 0, left: 0 },
    borderSkipped: false,
    borderRadius: 3,
    barPercentage: 0.82,
    categoryPercentage: 0.92,
    stack: 'protocol'
  }))
}))

const options = computed<ChartOptions<'bar'>>(() => ({
  interaction: { mode: 'index', intersect: false },
  plugins: {
    legend: { display: false },
    tooltip: {
      ...tooltipStyle,
      filter: (item: TooltipItem<'bar'>) => (item.raw as number) > 0,
      callbacks: {
        title: items => {
          const bucket = props.buckets[items[0].dataIndex]
          const end = bucket.t + props.step * 60_000
          return props.step > 1 ? `${hourMinute(bucket.t)} – ${hourMinute(end)}` : hourMinute(bucket.t)
        },
        label: item => {
          const bucket = props.buckets[item.dataIndex]
          const value = item.raw as number
          const share = bucket.count > 0 ? ` (${Math.round((value / bucket.count) * 100)}%)` : ''
          return ` ${item.dataset.label}: ${num(value)}${share}`
        },
        footer: items => `${num(props.buckets[items[0].dataIndex].count)} requests`
      }
    }
  },
  scales: {
    x: {
      stacked: true,
      grid: { display: false },
      ticks: { maxRotation: 0, autoSkip: true, autoSkipPadding: 18 }
    },
    y: {
      stacked: true,
      beginAtZero: true,
      border: { display: false },
      ticks: { precision: 0, callback: value => compact(Number(value)) }
    }
  }
}))
</script>
