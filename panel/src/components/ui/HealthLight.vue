<template>
  <span class="light" :class="state" :title="label">
    <span class="lamp" aria-hidden="true" />
    <span v-if="showLabel" class="label">{{ label }}</span>
    <span v-else class="visually-hidden">{{ label }}</span>
  </span>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { Backend } from '@/api'

const props = defineProps<{ backend: Backend; showLabel?: boolean }>()

const state = computed(() => {
  const b = props.backend
  if (b.draining) return 'draining'
  if (!b.available || !b.healthy) return 'down'
  if (b.max_connections > 0 && b.active_connections >= b.max_connections) return 'full'
  return 'up'
})

const label = computed(() => {
  switch (state.value) {
    case 'draining':
      return 'Draining'
    case 'down':
      return props.backend.health_error ? `Out: ${props.backend.health_error}` : 'Out'
    case 'full':
      return 'Full'
    default:
      return 'Healthy'
  }
})
</script>

<style scoped>
.light {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  font-size: var(--text-sm);
  font-weight: 500;
}

.lamp {
  width: 10px;
  height: 10px;
  border-radius: 50%;
  flex: none;
}

.up .lamp {
  background: var(--ok);
  box-shadow: 0 0 0 3px rgba(46, 156, 106, 0.2);
}

.full .lamp,
.draining .lamp {
  background: var(--warn);
  box-shadow: 0 0 0 3px rgba(217, 142, 28, 0.22);
}

.down .lamp {
  background: var(--bad);
  box-shadow: 0 0 0 3px rgba(207, 63, 63, 0.22);
}

.up .label {
  color: var(--ok-text);
}

.full .label,
.draining .label {
  color: var(--warn-text);
}

.down .label {
  color: var(--bad-text);
}

.label {
  font-weight: 600;
  max-width: 260px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
</style>
