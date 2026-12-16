<template>
  <button type="button" class="ip-link" :title="hint" @click.stop="ipMap.show(ip)" @keydown.enter.stop>
    <span v-if="place && place.country_code" class="cc" aria-hidden="true">{{ place.country_code }}</span>
    <span class="mono">{{ ip }}</span>
  </button>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { Place } from '@/api'
import { ipMap } from '@/ipMap'

const props = defineProps<{ ip: string; place?: Place | null }>()

const hint = computed(() => {
  const where = props.place ? [props.place.city, props.place.country].filter(Boolean).join(', ') : ''
  return where ? `${where}: show on the map` : 'Show where this IP is on the map'
})
</script>

<style scoped>
.ip-link {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 1px 4px;
  margin: -1px -4px;
  border: 0;
  border-radius: 6px;
  background: none;
  color: var(--ink-2);
  font: inherit;
  cursor: pointer;
  text-align: left;
}

.ip-link:hover {
  background: rgba(29, 95, 192, 0.08);
  color: var(--info-text);
}

.ip-link:hover .mono {
  text-decoration: underline;
  text-underline-offset: 3px;
}

.ip-link:focus-visible {
  outline: none;
  box-shadow: var(--focus);
}

.cc {
  font-family: var(--font);
  font-size: 10.5px;
  font-weight: 700;
  letter-spacing: 0.02em;
  line-height: 1;
  padding: 3px 4px;
  border-radius: 4px;
  background: var(--surface-2);
  border: 1px solid var(--line);
  color: var(--ink-2);
}
</style>
