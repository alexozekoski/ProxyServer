<template>
  <!-- the place of what is loading, at its final size, so nothing jumps when it arrives -->
  <div class="skeleton" :class="kind" :style="{ height }" role="status" aria-label="Loading">
    <template v-if="kind === 'bars'">
      <span v-for="(h, i) in bars" :key="i" class="bar" :style="{ height: `${h}%` }" />
    </template>
    <template v-else-if="kind === 'rows'">
      <span v-for="i in rows" :key="i" class="row" :style="{ width: `${92 - ((i * 17) % 45)}%` }" />
    </template>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'

const props = withDefaults(defineProps<{ height?: string; kind?: 'bars' | 'rows' | 'block'; count?: number }>(), {
  height: '260px',
  kind: 'block',
  count: 24
})

// a calm, fixed outline of a chart (the same every time, not random)
const bars = computed(() => Array.from({ length: props.count }, (_, i) => 28 + ((i * 37) % 50)))
const rows = computed(() => props.count)
</script>

<style scoped>
.skeleton {
  position: relative;
  width: 100%;
  border-radius: 10px;
  overflow: hidden;
}

.skeleton.block {
  background: var(--surface-2);
}

.skeleton.bars {
  display: flex;
  align-items: flex-end;
  gap: 6px;
  padding: 12px 8px 22px;
  border-bottom: 1px solid var(--line);
  border-radius: 0;
}

.bar {
  flex: 1;
  border-radius: 4px 4px 0 0;
  background: var(--surface-2);
}

.skeleton.rows {
  display: grid;
  align-content: start;
  gap: 14px;
  padding: 6px 0;
}

.row {
  height: 14px;
  border-radius: 6px;
  background: var(--surface-2);
}

/* a slow light passing over the placeholders */
.skeleton::after {
  content: '';
  position: absolute;
  inset: 0;
  background: linear-gradient(100deg, transparent 20%, rgba(255, 255, 255, 0.55) 50%, transparent 80%);
  transform: translateX(-100%);
  animation: pass 1.6s ease-in-out infinite;
}

@keyframes pass {
  to {
    transform: translateX(100%);
  }
}

@media (prefers-reduced-motion: reduce) {
  .skeleton::after {
    animation: none;
    display: none;
  }
}
</style>
