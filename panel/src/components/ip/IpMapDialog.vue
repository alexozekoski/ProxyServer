<template>
  <teleport to="body">
    <div v-if="ip" class="layer" @keydown.esc="ipMap.close()">
      <div ref="scrim" class="scrim" @click="ipMap.close()" />
      <section ref="dialog" class="dialog" role="dialog" aria-modal="true" aria-labelledby="ip-map-title">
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

        <IpLocationView :key="ip" :ip="ip" :initial="ipMap.known.value" map-height="min(58vh, 560px)" wheel-zoom @entry="entry = $event" />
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
const entry = ref<IpLocationEntry | null>(ipMap.known.value?.location || null)
const closeButton = ref<HTMLButtonElement | null>(null)
const dialog = ref<HTMLElement | null>(null)
const scrim = ref<HTMLElement | null>(null)

/**
 * The window grows out of the small map it was opened from (or out of the
 * middle of the screen): it starts with the size and place of the map and
 * goes to its own, while the page behind darkens.
 */
function grow() {
  const box = dialog.value
  if (!box || window.matchMedia('(prefers-reduced-motion: reduce)').matches) return
  const to = box.getBoundingClientRect()
  const from = ipMap.from.value
  let start = 'scale(0.94)'
  if (from && to.width > 0 && to.height > 0) {
    const dx = from.left + from.width / 2 - (to.left + to.width / 2)
    const dy = from.top + from.height / 2 - (to.top + to.height / 2)
    start = `translate(${dx}px, ${dy}px) scale(${from.width / to.width}, ${from.height / to.height})`
  }
  box.animate(
    [
      { transform: start, opacity: from ? 0.85 : 0, borderRadius: '12px' },
      { transform: 'none', opacity: 1 }
    ],
    { duration: from ? 380 : 220, easing: 'cubic-bezier(0.22, 1, 0.36, 1)' }
  )
  scrim.value?.animate([{ opacity: 0 }, { opacity: 1 }], { duration: 260, easing: 'ease-out' })
}

const flag = computed(() => flagUrl(entry.value?.country_code))
const whereText = computed(() => {
  const e = entry.value
  return e && e.success ? [e.city, e.region, e.country].filter(Boolean).join(', ') : ''
})

watch(
  ip,
  async value => {
    entry.value = ipMap.known.value?.location || null
    if (value) {
      await nextTick()
      grow()
      closeButton.value?.focus({ preventScroll: true })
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
  width: min(1100px, 100%);
  transform-origin: center;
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
