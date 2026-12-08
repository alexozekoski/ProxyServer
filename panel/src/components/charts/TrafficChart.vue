<template>
  <ChartCanvas type="bar" :data="data" :options="options" :height="height" label="Requests per interval, stacked by HTTP status class" />
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { ChartData, ChartOptions, TooltipItem } from 'chart.js'
import ChartCanvas from './ChartCanvas.vue'
import { tooltipStyle } from './setup'
import { MetricBucket } from '@/api'
import { compact, hourMinute, num, STATUS_CLASSES, StatusKey } from '@/format'

const props = withDefaults(defineProps<{ buckets: MetricBucket[]; hidden: StatusKey[]; height?: string; step: number }>(), {
  height: '300px'
})

const data = computed<ChartData<'bar'>>(() => ({
  labels: props.buckets.map(b => hourMinute(b.t)),
  datasets: STATUS_CLASSES.filter(c => !props.hidden.includes(c.key)).map(c => ({
    label: `${c.label} ${c.name.toLowerCase()}`,
    data: props.buckets.map(b => b[c.key]),
    backgroundColor: c.color,
    hoverBackgroundColor: c.color,
    // 2px surface gap between stacked segments
    borderColor: '#ffffff',
    borderWidth: { top: 2, right: 0, bottom: 0, left: 0 },
    borderSkipped: false,
    borderRadius: 3,
    barPercentage: 0.82,
    categoryPercentage: 0.92,
    stack: 'status'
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
        label: item => ` ${item.dataset.label}: ${num(item.raw as number)}`,
        footer: items => {
          const bucket = props.buckets[items[0].dataIndex]
          return `${num(bucket.count)} requests · avg ${num(bucket.avg_ms)} ms`
        }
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
