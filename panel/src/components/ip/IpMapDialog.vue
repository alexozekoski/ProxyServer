<template>
  <teleport to="body">
    <div v-if="ip" class="layer" @keydown.esc="ipMap.close()">
      <div class="scrim" @click="ipMap.close()" />
      <section class="dialog" role="dialog" aria-modal="true" aria-labelledby="ip-map-title">
        <header class="head">
          <div class="who">
            <h2 id="ip-map-title">
              <img v-if="flag" class="flag" :src="flag" :alt="entry?.country || ''" width="30" height="20" />
              <span v-else-if="entry && entry.country_code" class="cc">{{ entry.country_code }}</span>
              <span class="mono">{{ ip }}</span>
            </h2>
            <p v-if="whereText" class="where">{{ whereText }}</p>
          </div>
          <button ref="closeButton" type="button" class="btn btn-quiet close" aria-label="Close" @click="ipMap.close()">
            <svg viewBox="0 0 24 24" width="18" height="18" aria-hidden="true">
              <path d="M6 6l12 12M18 6L6 18" stroke="currentColor" stroke-width="2" stroke-linecap="round" />
            </svg>
          </button>
        </header>

        <IpLocationView :key="ip" :ip="ip" @entry="entry = $event" />
      </section>
    </div>
  </teleport>
</template>

<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import IpLocationView from './IpLocationView.vue'
import { IpLocationEntry } from '@/api'
import { ipMap } from '@/ipMap'
import { flagUrl } from './flags'

const ip = ipMap.ip
const entry = ref<IpLocationEntry | null>(null)
const closeButton = ref<HTMLButtonElement | null>(null)

const flag = computed(() => flagUrl(entry.value?.country_code))
const whereText = computed(() => {
  const e = entry.value
  return e && e.success ? [e.city, e.region, e.country].filter(Boolean).join(', ') : ''
})

watch(
  ip,
  async value => {
    entry.value = null
    if (value) {
      await nextTick()
      closeButton.value?.focus()
    }
  },
  { immediate: true }
)
</script>

<style scoped>
.layer {
  position: fixed;
  inset: 0;
  z-index: 60;
  display: grid;
  place-items: center;
  padding: 16px;
}

.scrim {
  position: absolute;
  inset: 0;
  background: rgba(22, 32, 58, 0.45);
}

.dialog {
  position: relative;
  width: min(760px, 100%);
  max-height: calc(100vh - 32px);
  overflow: auto;
  background: var(--surface);
  border-radius: var(--radius-panel);
  padding: 20px 22px 18px;
  box-shadow: 0 24px 60px rgba(22, 32, 58, 0.28);
  display: grid;
  gap: 16px;
}

.head {
  display: flex;
  align-items: flex-start;
  gap: 12px;
}

.who {
  flex: 1;
  min-width: 0;
}

.who h2 {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: var(--text-xl);
  font-weight: 700;
  word-break: break-all;
}

.who h2 .mono {
  font-size: 21px;
}

.where {
  margin: 4px 0 0;
  color: var(--ink-2);
  font-weight: 500;
}

.close {
  padding: 0 8px;
}

.flag {
  flex: none;
  width: 30px;
  height: 20px;
  border-radius: 3px;
  box-shadow: 0 0 0 1px rgba(22, 32, 58, 0.18);
  object-fit: cover;
}

.cc {
  font-size: 12px;
  font-weight: 700;
  letter-spacing: 0.02em;
  padding: 4px 6px;
  border-radius: 6px;
  background: var(--sign);
  color: var(--sign-text);
}
</style>
