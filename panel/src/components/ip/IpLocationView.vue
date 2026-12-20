<template>
  <div class="ip-location" :class="{ compact }">
    <div v-if="hasMap" class="map-wrap">
      <div ref="mapBox" class="map" :style="{ height: mapHeight }" role="img" :aria-label="`Map around ${whereText || ip}`" />
      <!-- a small map opens big in the middle of the screen -->
      <button v-if="expandable" type="button" class="expand" title="Open the map bigger" aria-label="Open the map bigger" @click="expand">
        <svg viewBox="0 0 24 24" width="18" height="18" aria-hidden="true">
          <path d="M14 4h6v6M10 20H4v-6M20 4l-7 7M4 20l7-7" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" />
        </svg>
      </button>
    </div>

    <div v-else class="state" :class="stateTone">
      <span v-if="waiting" class="spin" aria-hidden="true" />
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
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import type { Map as LeafletMap, TileLayerOptions } from './leaflet'
import { api, IpLocation, IpLocationEntry } from '@/api'
import { clock, dateTime } from '@/format'
import { ipMap } from '@/ipMap'

/**
 * Where an IP is: the map (Leaflet and OpenStreetMap), the details and when
 * it was looked up; while the background lookup runs it asks again every
 * 2.5 seconds. In the IP window and in the details of a request.
 */
const props = withDefaults(
  defineProps<{
    ip: string
    mapHeight?: string
    compact?: boolean
    /** a button on the map opens it big, in the IP window */
    expandable?: boolean
    /** the mouse wheel zooms the map (in the window; not in a page that scrolls) */
    wheelZoom?: boolean
    /** what is already known about the IP: drawn at once, without asking again */
    initial?: IpLocation | null
  }>(),
  { mapHeight: '320px', compact: false, expandable: false, wheelZoom: false, initial: null }
)
const emit = defineEmits<{ (e: 'entry', value: IpLocationEntry | null): void }>()

const result = ref<IpLocation | null>(null)
const error = ref<string | null>(null)
const mapBox = ref<HTMLElement | null>(null)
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
      return `The proxy asks ipwho.is in the background, one IP at a time${others ? `; ${others} other${others === 1 ? '' : 's'} first` : ''}. This fills in by itself.`
    }
  }
})

function zoomOf(): number {
  const e = entry.value
  if (!e) return 3
  return e.city ? 10 : e.region ? 7 : 5
}

async function load() {
  const asked = props.ip
  if (!asked) return
  try {
    const answer = await api.ipLocation(asked)
    if (props.ip !== asked) return
    result.value = answer
    error.value = null
  } catch (e) {
    if (props.ip !== asked) return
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
  map = L.map(box, { scrollWheelZoom: props.wheelZoom, attributionControl: true }).setView(center, zoomOf())
  L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
    maxZoom: 18,
    // the panel sends no referrer; the OpenStreetMap tiles want to know the site that asks
    referrerPolicy: 'origin',
    attribution: '&copy; <a href="https://www.openstreetmap.org/copyright" target="_blank" rel="noopener noreferrer">OpenStreetMap</a>'
  } as TileLayerOptions).addTo(map)
  // the area the location stands for, then the point
  L.circleMarker(center, { radius: 26, stroke: false, fillColor: '#1d5fc0', fillOpacity: 0.14, interactive: false }).addTo(map)
  L.circleMarker(center, { radius: 8, color: '#ffffff', weight: 3, fillColor: '#1d5fc0', fillOpacity: 1 })
    .bindTooltip(whereText.value || props.ip, { direction: 'top', offset: [0, -8] })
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
  () => props.ip,
  value => {
    window.clearTimeout(timer)
    removeMap()
    result.value = null
    error.value = null
    tries = 0
    if (!value) return
    const known = props.initial
    if (known && known.ip === value && known.status === 'found' && !known.stale) {
      result.value = known // nothing to ask: the map draws now
    } else {
      load()
    }
  },
  { immediate: true }
)

function expand() {
  ipMap.show(props.ip, mapBox.value ? mapBox.value.getBoundingClientRect() : null, result.value)
}

watch(entry, value => emit('entry', value), { immediate: true })

// draw when the coordinates arrive (at once from the cache, or after the lookup)
watch(
  () => (hasMap.value && entry.value ? `${entry.value.ip}:${entry.value.latitude}:${entry.value.longitude}` : ''),
  key => {
    if (key) drawMap()
    else removeMap()
  },
  { immediate: true }
)

onBeforeUnmount(() => {
  window.clearTimeout(timer)
  removeMap()
})
</script>

<style scoped>
.ip-location {
  display: grid;
  gap: 16px;
}

.map-wrap {
  position: relative;
}

.expand {
  position: absolute;
  top: 10px;
  right: 10px;
  z-index: 1;
  display: grid;
  place-items: center;
  width: 34px;
  height: 34px;
  border: 0;
  border-radius: 8px;
  background: var(--surface);
  color: var(--ink);
  box-shadow: 0 2px 8px rgba(22, 32, 58, 0.25);
  cursor: pointer;
}

.expand:hover {
  background: var(--sign);
  color: var(--sign-text);
}

.expand:focus-visible {
  outline: none;
  box-shadow: var(--focus);
}

.map {
  border-radius: 12px;
  border: 1px solid var(--line);
  overflow: hidden;
  background: var(--surface-2);
  /* the map draws above nothing else of the page */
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

.state .spin {
  margin-top: 2px;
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

.details {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px 18px;
  margin: 0;
}

.compact .details {
  grid-template-columns: repeat(2, minmax(0, 1fr));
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

.compact .foot {
  flex-direction: column;
  align-items: flex-start;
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
