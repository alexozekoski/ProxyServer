<template>
  <div class="chart" :style="{ height }">
    <canvas ref="canvas" role="img" :aria-label="label" />
  </div>
</template>

<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, shallowRef, watch } from 'vue'
import type { ChartData, ChartOptions, ChartType } from 'chart.js'
import { Chart } from './setup'

/** A Chart.js chart that follows its data: the chart is created once and updated in place. */
const props = withDefaults(
  defineProps<{
    type: ChartType
    data: ChartData
    options?: ChartOptions
    height?: string
    label: string
  }>(),
  { height: '260px', options: () => ({}) }
)

const canvas = ref<HTMLCanvasElement | null>(null)
const chart = shallowRef<Chart | null>(null)

onMounted(() => {
  if (!canvas.value) return
  chart.value = new Chart(canvas.value, {
    type: props.type,
    data: props.data,
    options: { responsive: true, maintainAspectRatio: false, ...props.options }
  })
})

watch(
  () => props.data,
  data => {
    if (chart.value) {
      chart.value.data = data
      chart.value.update('none')
    }
  }
)

watch(
  () => props.options,
  options => {
    if (chart.value) {
      chart.value.options = { responsive: true, maintainAspectRatio: false, ...options }
      chart.value.update('none')
    }
  }
)

onBeforeUnmount(() => {
  chart.value?.destroy()
  chart.value = null
})
</script>

<style scoped>
.chart {
  position: relative;
  width: 100%;
}
</style>
