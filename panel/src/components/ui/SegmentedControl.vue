<template>
  <div class="segmented" role="radiogroup" :aria-label="label">
    <button
      v-for="option in options"
      :key="option.value"
      type="button"
      role="radio"
      :aria-checked="option.value === modelValue"
      :class="{ on: option.value === modelValue }"
      @click="emit('update:modelValue', option.value)"
    >
      <span v-if="option.color" class="swatch" :style="{ background: option.color }" aria-hidden="true" />
      {{ option.label }}
      <span v-if="option.count !== undefined" class="count">{{ option.count }}</span>
    </button>
  </div>
</template>

<script setup lang="ts">
export interface SegmentOption {
  value: string
  label: string
  count?: number | string
  color?: string
}

defineProps<{ modelValue: string; options: SegmentOption[]; label?: string }>()
const emit = defineEmits<{ (e: 'update:modelValue', value: string): void }>()
</script>

<style scoped>
.segmented {
  display: inline-flex;
  flex-wrap: wrap;
  gap: 2px;
  padding: 3px;
  border-radius: 10px;
  background: var(--surface-2);
  border: 1px solid var(--line);
}

button {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  height: 30px;
  padding: 0 12px;
  border: none;
  border-radius: 7px;
  background: transparent;
  color: var(--ink-2);
  font-weight: 500;
  font-size: var(--text-sm);
  cursor: pointer;
}

button:hover {
  color: var(--ink);
}

button.on {
  background: var(--surface);
  color: var(--ink);
  box-shadow: 0 1px 2px rgba(22, 32, 58, 0.12), 0 0 0 1px var(--line);
}

.swatch {
  width: 9px;
  height: 9px;
  border-radius: 3px;
}

.count {
  color: var(--ink-3);
  font-weight: 500;
}
</style>
