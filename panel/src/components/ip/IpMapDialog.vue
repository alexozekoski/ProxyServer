<template>
  <teleport to="body">
    <div v-if="ip" class="layer" @keydown.esc="ipMap.close()">
      <div class="scrim" @click="ipMap.close()" />
      <section class="dialog" role="dialog" aria-modal="true" aria-labelledby="ip-map-title">
        <header class="head">
          <div class="who">
            <h2 id="ip-map-title">
              <span v-if="entry && entry.country_code" class="cc">{{ entry.country_code }}</span>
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

        <div v-if="hasMap" ref="mapBox" class="map" role="img" :aria-label="`Map around ${whereText || ip}`" />

        <div v-else class="state" :class="stateTone">
          <span v-if="waiting" class="spinner" aria-hidden="true" />
          <div>
            <strong>{{ stateTitle }}</strong>
            <p>{{ stateText }}</p>
          </div>
        </div>

        <dl v-if="entry && entry.success" class="details">
          <div><dt>Country</dt><dd>{{ entry.country || '–' }}<span v-if="entry.continent" class="muted">, {{ entry.continent }}</span></dd></div>
          <div><dt>Region</dt><dd>{{ entry.region || '–' }}</dd></div>
          <div><dt>City</dt><dd>{{ entry.city || '–' }} <span v-if="entry.postal" class="muted">{{ entry.postal }}</span></dd></div>
          <div><dt>Provider</dt><dd class="t-info">{{ entry.isp || '–' }}</dd></div>
          <div><dt>Organization</dt><dd>{{ entry.org || '–' }}</dd></div>
          <div><dt>Network</dt><dd>{{ entry.asn ? `AS${entry.asn}` : '–' }} <span v-if="entry.domain" class="muted">{{ entry.domain }}</span></dd></div>
          <div><dt>Time zone</dt><dd>{{ entry.timezone || '–' }}<span v-if="entry.utc" class="muted"> UTC{{ entry.utc }}</span></dd></div>
          <div><dt>Coordinates</dt><dd class="mono small">{{ coordinates }}</dd></div>
          <div><dt>Address type</dt><dd>{{ entry.type || '–' }}</dd></div>
        </dl>

        <footer v-if="entry" class="foot">
          <span class="muted small">
            Looked up on ipwho.is {{ dateTime(entry.time) }}<template v-if="result && result.stale">, looking it up again</template>.
            <template v-if="entry.success"> The country of an IP is reliable; the city is often where the provider is.</template>
          </span>
          <a v-if="osmLink" class="btn btn-quiet" :href="osmLink" target="_blank" rel="noopener noreferrer">Open in OpenStreetMap</a>
        </footer>
      </section>
    </div>
  </teleport>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import type { Map as LeafletMap, TileLayerOptions } from './leaflet'
import { api, IpLocation } from '@/api'
import { ipMap } from '@/ipMap'
import { clock, dateTime } from '@/format'

const ip = ipMap.ip
const result = ref<IpLocation | null>(null)
const error = ref<string | null>(null)
const mapBox = ref<HTMLElement | null>(null)
const closeButton = ref<HTMLButtonElement | null>(null)
let map: LeafletMap | null = null
let timer: number | undefined
let tries = 0

const entry = computed(() => result.value?.location || null)
const hasMap = computed(() => !!entry.value && entry.value.success && typeof entry.value.latitude === 'number' && typeof entry.value.longitude === 'number')
const waiting = computed(() => !error.value && (!result.value || result.value.status === 'pending' || result.value.status === 'unknown'))

const whereText = computed(() => {
  const e = entry.value
  if (e && e.success) {
    return [e.city, e.region, e.country].filter(Boolean).join(', ')
  }
  return ''
})

const coordinates = computed(() => {
  const e = entry.value
  return e && typeof e.latitude === 'number' && typeof e.longitude === 'number' ? `${e.latitude.toFixed(4)}, ${e.longitude.toFixed(4)}` : '–'
})

const osmLink = computed(() => {
  const e = entry.value
  if (!e || !e.success || typeof e.latitude !== 'number' || typeof e.longitude !== 'number') return ''
  return `https://www.openstreetmap.org/?mlat=${e.latitude}&mlon=${e.longitude}#map=${zoomOf()}/${e.latitude}/${e.longitude}`
})

const stateTone = computed(() => {
  if (error.value) return 'bad'
  const r = result.value
  if (!r || r.status === 'pending' || r.status === 'unknown') return 'info'
  return 'quiet'
})

const stateTitle = computed(() => {
  if (error.value) return 'Could not ask the proxy'
  const r = result.value
  if (!r) return 'Looking for this IP…'
  switch (r.status) {
    case 'private':
      return 'A private or reserved address'
    case 'invalid':
      return 'Not an IP address'
    case 'off':
      return 'IP locations are off'
    case 'found':
      return 'ipwho.is could not place this IP'
    default:
      return 'Looking it up…'
  }
})

const stateText = computed(() => {
  if (error.value) return error.value
  const r = result.value
  if (!r) return ''
  switch (r.status) {
    case 'private':
      return 'It belongs to a local network (or to this machine), so it has no place on the map.'
    case 'invalid':
      return 'The text in this field is not an IPv4 or IPv6 address.'
    case 'off':
      return 'Turn on "ip_locations" in the settings file to look up where the clients are.'
    case 'found':
      return r.location?.message ? `It answered: ${r.location.message}.` : 'It had no location for it.'
    default: {
      if (r.paused_until) {
        return `The lookups wait until ${clock(r.paused_until)} after an error${r.error ? ` (${r.error})` : ''}.`
      }
      const others = Math.max(0, (r.queued || 0) - 1)
      return `The proxy asks ipwho.is in the background, one IP at a time${others ? `; ${others} other${others === 1 ? '' : 's'} first` : ''}. This window fills in by itself.`
    }
  }
})

function zoomOf(): number {
  const e = entry.value
  if (!e) return 3
  return e.city ? 10 : e.region ? 7 : 5
}

async function load() {
  const asked = ip.value
  if (!asked) return
  try {
    const answer = await api.ipLocation(asked)
    if (ip.value !== asked) return
    result.value = answer
    error.value = null
  } catch (e) {
    if (ip.value !== asked) return
    error.value = e instanceof Error ? e.message : String(e)
  }
  const r = result.value
  if (!error.value && r && (r.status === 'pending' || r.status === 'unknown') && tries < 60) {
    tries++
    timer = window.setTimeout(load, 2500)
  }
}

async function drawMap() {
  removeMap()
  await nextTick()
  const e = entry.value
  const box = mapBox.value
  if (!box || !e || typeof e.latitude !== 'number' || typeof e.longitude !== 'number') return
  const L = await import(/* webpackChunkName: "map" */ './leaflet')
  if (mapBox.value !== box || !box.isConnected) return
  const center: [number, number] = [e.latitude, e.longitude]
  map = L.map(box, { scrollWheelZoom: false, attributionControl: true }).setView(center, zoomOf())
  L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
    maxZoom: 18,
    // the panel sends no referrer; the OpenStreetMap tiles want to know the site that asks
    referrerPolicy: 'origin',
    attribution: '&copy; <a href="https://www.openstreetmap.org/copyright" target="_blank" rel="noopener noreferrer">OpenStreetMap</a>'
  } as TileLayerOptions).addTo(map)
  // the area the location stands for, then the point
  L.circleMarker(center, { radius: 26, stroke: false, fillColor: '#1d5fc0', fillOpacity: 0.14, interactive: false }).addTo(map)
  L.circleMarker(center, { radius: 8, color: '#ffffff', weight: 3, fillColor: '#1d5fc0', fillOpacity: 1 })
    .bindTooltip(whereText.value || String(ip.value), { direction: 'top', offset: [0, -8] })
    .addTo(map)
  window.setTimeout(() => map?.invalidateSize(), 50)
}

function removeMap() {
  if (map) {
    map.remove()
    map = null
  }
}

watch(
  ip,
  async value => {
    window.clearTimeout(timer)
    removeMap()
    result.value = null
    error.value = null
    tries = 0
    if (value) {
      load()
      await nextTick()
      closeButton.value?.focus()
    }
  },
  { immediate: true }
)

// draw when the coordinates arrive (at once from the cache, or after the lookup)
watch(
  () => (hasMap.value && entry.value ? `${entry.value.ip}:${entry.value.latitude}:${entry.value.longitude}` : ''),
  key => {
    if (key) drawMap()
    else removeMap()
  }
)

onBeforeUnmount(() => {
  window.clearTimeout(timer)
  removeMap()
})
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

.cc {
  font-size: 12px;
  font-weight: 700;
  letter-spacing: 0.02em;
  padding: 4px 6px;
  border-radius: 6px;
  background: var(--sign);
  color: var(--sign-text);
}

.map {
  height: 320px;
  border-radius: 12px;
  border: 1px solid var(--line);
  overflow: hidden;
  background: var(--surface-2);
  /* the map draws above nothing else of the dialog */
  z-index: 0;
  position: relative;
}

.state {
  display: flex;
  align-items: flex-start;
  gap: 14px;
  padding: 18px;
  border-radius: 12px;
  border: 1px solid var(--line);
  background: var(--surface-2);
}

.state strong {
  display: block;
  font-size: var(--text-md);
}

.state p {
  margin: 4px 0 0;
  color: var(--ink-2);
  font-size: var(--text-sm);
}

.state.info strong {
  color: var(--info-text);
}

.state.bad strong {
  color: var(--bad-text);
}

.spinner {
  flex: none;
  width: 18px;
  height: 18px;
  margin-top: 2px;
  border-radius: 50%;
  border: 2.5px solid rgba(29, 95, 192, 0.2);
  border-top-color: var(--info-text);
  animation: spin 0.9s linear infinite;
}

@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}

@media (prefers-reduced-motion: reduce) {
  .spinner {
    animation: none;
  }
}

.details {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px 18px;
  margin: 0;
}

.details dt {
  font-size: var(--text-xs);
  color: var(--ink-3);
  font-weight: 500;
}

.details dd {
  margin: 2px 0 0;
  font-weight: 500;
  overflow-wrap: anywhere;
}

.small {
  font-size: var(--text-xs);
}

.foot {
  display: flex;
  align-items: center;
  gap: 12px;
  justify-content: space-between;
  border-top: 1px solid var(--line);
  padding-top: 12px;
}

@media (max-width: 640px) {
  .details {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .foot {
    flex-direction: column;
    align-items: flex-start;
  }
}
</style>
