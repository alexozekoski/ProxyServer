<template>
  <span class="pill" :style="{ '--c': color }" :title="name">
    <span class="swatch" aria-hidden="true" />{{ label }}
  </span>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { STATUS_CLASSES, statusClass } from '@/format'

const props = defineProps<{ status: number }>()

const info = computed(() => STATUS_CLASSES.find(c => c.key === statusClass(props.status)) || STATUS_CLASSES[5])
const color = computed(() => info.value.color)
const name = computed(() => info.value.name)
const label = computed(() => (props.status > 0 ? String(props.status) : 'none'))
</script>

<style scoped>
.pill {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-weight: 600;
  font-size: var(--text-sm);
  color: var(--ink);
}

.swatch {
  width: 9px;
  height: 9px;
  border-radius: 3px;
  background: var(--c);
}
</style>
