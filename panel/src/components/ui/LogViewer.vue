<template>
  <div class="viewer">
    <div class="viewer-tools">
      <input v-model="search" class="input grow" type="search" placeholder="Show only lines that contain…" aria-label="Filter lines" />
      <label v-if="followable" class="auto" title="Load the new lines every 2 seconds and stay at the end">
        <input v-model="follow" type="checkbox" /><span>Follow</span>
      </label>
      <button class="btn" type="button" @click="load">Refresh</button>
    </div>
    <p v-if="error" class="problem">{{ error }}</p>
    <pre ref="box" class="lines" :style="{ height }"><code v-for="(line, i) in data?.lines || []" :key="i" :class="lineClass(line)">{{ line }}
</code><span v-if="data && data.lines.length === 0" class="empty-lines">{{ search ? 'No line contains this text.' : 'No lines yet.' }}</span></pre>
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
import { num } from '@/format'

const props = withDefaults(
  defineProps<{
    name: string
    load: (name: string, page: number, size: number, q?: string) => Promise<LogLines>
    followable?: boolean
    following?: boolean
    height?: string
    size?: number
  }>(),
  { followable: false, following: false, height: '60vh', size: 300 }
)

const data = ref<LogLines | null>(null)
const error = ref<string | null>(null)
const page = ref(1)
const search = ref('')
const follow = ref(props.followable && props.following)
const box = ref<HTMLElement | null>(null)
let busy = false

async function load() {
  if (!props.name || busy) return
  busy = true
  try {
    data.value = await props.load(props.name, page.value, props.size, search.value.trim() || undefined)
    error.value = null
    if (follow.value && page.value === 1) {
      await nextTick()
      if (box.value) box.value.scrollTop = box.value.scrollHeight
    }
  } catch (e) {
    error.value = e instanceof Error ? e.message : String(e)
  } finally {
    busy = false
  }
}

watch(
  () => props.name,
  () => {
    page.value = 1
    search.value = ''
    data.value = null
    load()
  },
  { immediate: true }
)

let searchTimer: number | undefined
watch(search, () => {
  window.clearTimeout(searchTimer)
  searchTimer = window.setTimeout(() => {
    if (page.value !== 1) page.value = 1
    else load()
  }, 300)
})
watch(page, () => load())
watch(follow, on => {
  if (on) {
    page.value = 1
    load()
  }
})

// following: the end of the file every 2 seconds, while the tab is visible
const timer = window.setInterval(() => {
  if (follow.value && page.value === 1 && document.visibilityState === 'visible') load()
}, 2000)

onBeforeUnmount(() => {
  window.clearInterval(timer)
  window.clearTimeout(searchTimer)
})

/** Errors in red, client errors and warnings in amber. */
function lineClass(line: string): string {
  if (line.includes(' [err] ') || /Exception|Error:/.test(line)) return 'bad'
  const match = /" (\d{3}) /.exec(line)
  if (match) {
    const code = Number(match[1])
    return code >= 500 ? 'bad' : code >= 400 ? 'warn' : ''
  }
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
  color: var(--bad);
  font-size: var(--text-sm);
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
