<template>
  <div class="viewer">
    <div class="viewer-tools">
      <input v-model="search" class="input grow" type="search" placeholder="Show only lines that contain…" aria-label="Filter lines" />
      <button v-if="!followable" class="btn" type="button" @click="ask">Refresh</button>
    </div>
    <p v-if="error" class="problem">{{ error }}</p>
    <div class="lines-wrap" :class="{ busy: asked && data }">
    <pre ref="box" class="lines" :style="{ height }" @scroll="onScroll"><code v-for="(line, i) in data?.lines || []" :key="i" :class="lineClass(line)"><span v-for="(part, j) in parts(line)" :key="j" :class="part.c" :role="part.ip ? 'button' : undefined" :tabindex="part.ip ? 0 : undefined" :title="part.ip ? 'Show where this IP is on the map' : undefined" @click="part.ip && ipMap.show(part.t)" @keydown.enter="part.ip && ipMap.show(part.t)">{{ part.t }}</span>
</code><span v-if="!data && !error" class="empty-lines"><span class="spin" aria-hidden="true" /> Loading the lines…</span><span v-if="data && data.lines.length === 0" class="empty-lines">{{ search ? 'No line contains this text.' : 'No lines yet.' }}</span></pre>
    <!-- scrolled up (or on an older page): the new lines wait until this is clicked -->
    <button v-if="followable && !follow" class="resume" type="button" @click="resume">
      <svg viewBox="0 0 24 24" width="16" height="16" aria-hidden="true"><path d="M12 5v13M6 12l6 6 6-6" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" /></svg>
      Follow new lines
    </button>
    </div>
    <div v-if="data" class="viewer-foot">
      <span class="muted small">{{ num(data.total) }} lines{{ search ? ' match' : '' }}</span>
      <div v-if="data.pages > 1" class="pages">
        <button class="btn" type="button" :disabled="data.page >= data.pages" @click="page = data.page + 1">Older</button>
        <span class="muted small">Page {{ data.page }} of {{ data.pages }} (page 1 is the end)</span>
        <button class="btn" type="button" :disabled="data.page <= 1" @click="page = data.page - 1">Newer</button>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { LogLines } from '@/api'
import { num, statusClass } from '@/format'
import { ipMap } from '@/ipMap'

const props = withDefaults(
  defineProps<{
    name: string
    load: (name: string, page: number, size: number, q?: string) => Promise<LogLines>
    /** the file of today: it follows its end (the new lines every 2 seconds) until the user scrolls up */
    followable?: boolean
    height?: string
    size?: number
  }>(),
  { followable: false, height: '60vh', size: 300 }
)

const data = ref<LogLines | null>(null)
const error = ref<string | null>(null)
const page = ref(1)
const search = ref('')
const follow = ref(props.followable)
const box = ref<HTMLElement | null>(null)
// a load the user asked for (another file, page or search): the lines show that they are loading
const asked = ref(false)
let busy = false
let again = false

async function load() {
  if (!props.name) return
  if (busy) {
    again = asked.value // the answer on the way is for the old question: ask once more after it
    return
  }
  busy = true
  try {
    data.value = await props.load(props.name, page.value, props.size, search.value.trim() || undefined)
    error.value = null
    if (follow.value && page.value === 1) {
      await nextTick()
      toEnd()
    }
  } catch (e) {
    error.value = e instanceof Error ? e.message : String(e)
  } finally {
    busy = false
    if (again) {
      again = false
      load()
    } else {
      asked.value = false
    }
  }
}

/** A load the user asked for. */
function ask() {
  asked.value = true
  load()
}

watch(
  () => props.name,
  () => {
    page.value = 1
    search.value = ''
    data.value = null
    ask()
  },
  { immediate: true }
)

let searchTimer: number | undefined
watch(search, () => {
  window.clearTimeout(searchTimer)
  searchTimer = window.setTimeout(() => {
    if (page.value !== 1) page.value = 1
    else ask()
  }, 300)
})
watch(page, value => {
  if (value !== 1) follow.value = false // an older page: no following
  ask()
})

/** Distance from the end, in pixels, that still counts as "at the end". */
const AT_END = 24

function atEnd(): boolean {
  const el = box.value
  return !el || el.scrollHeight - el.scrollTop - el.clientHeight <= AT_END
}

function toEnd() {
  if (box.value) box.value.scrollTop = box.value.scrollHeight
}

/** Scrolling up stops the following; scrolling back to the end of page 1 starts it again. */
function onScroll() {
  if (!props.followable) return
  if (follow.value && !atEnd()) {
    follow.value = false
  } else if (!follow.value && page.value === 1 && atEnd()) {
    follow.value = true
    load()
  }
}

function resume() {
  follow.value = true
  if (page.value !== 1) {
    page.value = 1 // its watcher loads
  } else {
    load()
  }
  toEnd()
}

// following: the end of the file every 2 seconds, while the tab is visible
const timer = window.setInterval(() => {
  if (follow.value && page.value === 1 && document.visibilityState === 'visible') load()
}, 2000)

onBeforeUnmount(() => {
  window.clearInterval(timer)
  window.clearTimeout(searchTimer)
})

interface Part {
  t: string
  c?: string
  /** the client IP: opens the map */
  ip?: boolean
}

const TIME = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d+)?(?:[+-]\d{2}:\d{2}|Z)?/
// 189.6.234.15 "GET /login HTTP/2" 200 2790 7ms whatsapp -> 127.0.0.1:8000 (error)
const ACCESS = /^(\S+) "([A-Z]+) (\S+)(?: ([^"]+))?" (-?\d+) (\d+) (\d+ms)(?: ([^\s(]+))?(?: -> (\S+))?(?: \((.*)\))?$/

function verbTone(method: string): string {
  return method === 'GET' ? 'v-get' : method === 'POST' ? 'v-post' : method === 'PUT' || method === 'PATCH' ? 'v-put' : method === 'DELETE' ? 'v-delete' : 'v-other'
}

/**
 * The pieces of a line, each with its color: the time, [err], and in the
 * request lines the client, method, path, protocol, status, size, time taken,
 * app and backend.
 */
function parts(line: string): Part[] {
  const out: Part[] = []
  let rest = line
  const time = TIME.exec(rest)
  if (time) {
    out.push({ t: time[0], c: 'p-time' })
    rest = rest.slice(time[0].length)
  }
  if (rest.startsWith(' [err] ')) {
    out.push({ t: ' ' }, { t: '[err]', c: 'p-err' }, { t: ' ' })
    out.push({ t: rest.slice(7) })
    return out
  }
  const space = rest.startsWith(' ') ? ' ' : ''
  const body = rest.slice(space.length)
  const m = ACCESS.exec(body)
  if (!m) {
    out.push({ t: rest })
    return out
  }
  const [, ip, method, target, protocol, status, size, took, app, backend, error] = m
  const ms = parseInt(took, 10)
  if (space) out.push({ t: space })
  out.push({ t: ip, c: 'p-ip', ip: true }, { t: ' "' }, { t: method, c: `p-verb ${verbTone(method)}` }, { t: ' ' }, { t: target, c: 'p-path' })
  if (protocol) out.push({ t: ' ' }, { t: protocol, c: 'p-proto' })
  out.push({ t: '" ' }, { t: status, c: `p-status p-${statusClass(Number(status))}` }, { t: ' ' }, { t: size, c: 'p-dim' }, { t: ' ' })
  out.push({ t: took, c: ms > 2000 ? 'p-slow' : ms > 500 ? 'p-medium' : 'p-fast' })
  if (app) out.push({ t: ' ' }, { t: app, c: 'p-app' })
  if (backend) out.push({ t: ' -> ', c: 'p-dim' }, { t: backend, c: 'p-backend' })
  if (error) out.push({ t: ` (${error})`, c: 'p-error-text' })
  return out
}

/** Errors in red and warnings in amber; the request lines are colored piece by piece. */
function lineClass(line: string): string {
  if (line.includes(' [err] ') || /Exception|Error:/.test(line)) return 'bad'
  if (/" -?\d+ \d+ \d+ms/.test(line)) return '' // a request line: its pieces have their own colors
  return /\bWARN|Warning/i.test(line) ? 'warn' : ''
}

defineExpose({ load })
</script>

<style scoped>
.viewer-tools {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 10px;
}

.viewer-tools .grow {
  flex: 1;
}

.auto {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: var(--text-sm);
  font-weight: 500;
  color: var(--ink-2);
}

.problem {
  color: var(--bad-text);
  font-size: var(--text-sm);
}

.lines-wrap {
  position: relative;
}

.resume {
  position: absolute;
  right: 18px;
  bottom: 16px;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 7px 12px;
  border: 0;
  border-radius: var(--radius-pill);
  background: #2f78d6;
  color: #ffffff;
  font: inherit;
  font-size: var(--text-sm);
  font-weight: 600;
  box-shadow: 0 6px 18px rgba(0, 0, 0, 0.35);
  cursor: pointer;
}

.resume:hover {
  background: #1d5fc0;
}

.resume:focus-visible {
  outline: none;
  box-shadow: var(--focus);
}

.lines {
  margin: 0;
  padding: 12px 14px;
  background: #0d1630;
  color: #d8e1f2;
  border-radius: 10px;
  font-family: var(--font-mono);
  font-size: 12.5px;
  line-height: 1.6;
  overflow: auto;
  white-space: pre;
}

.lines code {
  display: block;
}

.lines .warn {
  color: #f0b45a;
}

.lines .bad {
  color: #ff8a80;
}

/* the pieces of a line (on the dark background) */
.p-time {
  color: #7f8fb5;
}

.p-err {
  color: #ff8a80;
  font-weight: 700;
}

.p-ip {
  color: #8fd3ff;
  cursor: pointer;
  border-radius: 3px;
}

.p-ip:hover {
  text-decoration: underline;
  text-underline-offset: 3px;
}

.p-ip:focus-visible {
  outline: none;
  box-shadow: var(--focus);
}

.p-verb {
  font-weight: 700;
}

.v-get {
  color: #7cb7ff;
}

.v-post {
  color: #6fdc9f;
}

.v-put {
  color: #f0b45a;
}

.v-delete {
  color: #ff8a80;
}

.v-other {
  color: #c9a2f0;
}

.p-path {
  color: #eef3fc;
}

.p-proto,
.p-dim {
  color: #8d9bbd;
}

.p-status {
  font-weight: 700;
}

.p-s1xx {
  color: #c9a2f0;
}

.p-s2xx {
  color: #6fdc9f;
}

.p-s3xx {
  color: #7cb7ff;
}

.p-s4xx {
  color: #f0b45a;
}

.p-s5xx,
.p-none {
  color: #ff8a80;
}

.p-fast {
  color: #6fdc9f;
}

.p-medium {
  color: #f0b45a;
}

.p-slow {
  color: #ff8a80;
}

.p-app {
  color: #5fd4c4;
  font-weight: 600;
}

.p-backend {
  color: #b9c6e4;
}

.p-error-text {
  color: #ff8a80;
}

.empty-lines {
  color: #8d9bbd;
  font-style: italic;
}

.viewer-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px;
  margin-top: 10px;
}

.pages {
  display: flex;
  align-items: center;
  gap: 10px;
}

.small {
  font-size: var(--text-xs);
}
</style>
