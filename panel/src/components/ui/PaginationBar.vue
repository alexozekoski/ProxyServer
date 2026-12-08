<template>
  <div class="pager">
    <span class="range">
      <template v-if="total > 0">{{ num(first) }}–{{ num(last) }} of {{ num(total) }}</template>
      <template v-else>Nothing to show</template>
    </span>
    <label class="size">
      <span>Rows</span>
      <select class="select" :value="size" @change="emit('update:size', Number(($event.target as HTMLSelectElement).value))">
        <option v-for="option in sizes" :key="option" :value="option">{{ option }}</option>
      </select>
    </label>
    <nav class="pages" aria-label="Pages">
      <button class="btn btn-quiet" :disabled="page <= 1" aria-label="Previous page" @click="go(page - 1)">
        <svg viewBox="0 0 24 24" width="16" height="16" aria-hidden="true"><path d="m14 6-6 6 6 6" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" /></svg>
      </button>
      <template v-for="(item, index) in items" :key="index">
        <span v-if="item === 0" class="gap" aria-hidden="true">…</span>
        <button v-else class="btn btn-quiet num" :class="{ current: item === page }" :aria-current="item === page ? 'page' : undefined" @click="go(item)">
          {{ item }}
        </button>
      </template>
      <button class="btn btn-quiet" :disabled="page >= pages" aria-label="Next page" @click="go(page + 1)">
        <svg viewBox="0 0 24 24" width="16" height="16" aria-hidden="true"><path d="m10 6 6 6-6 6" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" /></svg>
      </button>
    </nav>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { num } from '@/format'

const props = withDefaults(defineProps<{ page: number; size: number; total: number; sizes?: number[] }>(), {
  sizes: () => [25, 50, 100]
})
const emit = defineEmits<{ (e: 'update:page', value: number): void; (e: 'update:size', value: number): void }>()

const pages = computed(() => Math.max(1, Math.ceil(props.total / props.size)))
const first = computed(() => (props.total === 0 ? 0 : (props.page - 1) * props.size + 1))
const last = computed(() => Math.min(props.total, props.page * props.size))

// 1 … 4 5 [6] 7 8 … 20   (0 = gap)
const items = computed(() => {
  const total = pages.value
  const current = props.page
  if (total <= 7) {
    return Array.from({ length: total }, (_, i) => i + 1)
  }
  const list: number[] = [1]
  const from = Math.max(2, current - 1)
  const to = Math.min(total - 1, current + 1)
  if (from > 2) list.push(0)
  for (let i = from; i <= to; i++) list.push(i)
  if (to < total - 1) list.push(0)
  list.push(total)
  return list
})

function go(page: number) {
  emit('update:page', Math.max(1, Math.min(pages.value, page)))
}
</script>

<style scoped>
.pager {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 14px;
  padding: 12px 20px;
  border-top: 1px solid var(--line);
  font-size: var(--text-sm);
  color: var(--ink-2);
}

.range {
  margin-right: auto;
}

.size {
  display: flex;
  align-items: center;
  gap: 8px;
}

.size .select {
  height: 32px;
}

.pages {
  display: flex;
  align-items: center;
  gap: 2px;
}

.pages .btn {
  height: 32px;
  min-width: 32px;
  padding: 0 8px;
  justify-content: center;
}

.num.current {
  background: var(--sign);
  border-color: var(--sign);
  color: var(--sign-text);
}

.gap {
  padding: 0 4px;
  color: var(--ink-3);
}
</style>
