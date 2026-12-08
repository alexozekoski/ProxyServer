<template>
  <teleport to="body">
    <transition name="drawer">
      <div v-if="open" class="layer" @keydown.esc="emit('close')">
        <div class="scrim" @click="emit('close')" />
        <aside ref="panel" class="drawer" role="dialog" aria-modal="true" :aria-label="title" tabindex="-1" :style="{ width }">
          <header>
            <div>
              <h2>{{ title }}</h2>
              <p v-if="subtitle" class="subtitle">{{ subtitle }}</p>
            </div>
            <button class="btn btn-quiet" aria-label="Close" @click="emit('close')">
              <svg viewBox="0 0 24 24" width="18" height="18" aria-hidden="true"><path d="M6 6l12 12M18 6 6 18" stroke="currentColor" stroke-width="2" stroke-linecap="round" /></svg>
            </button>
          </header>
          <div class="body">
            <slot />
          </div>
        </aside>
      </div>
    </transition>
  </teleport>
</template>

<script setup lang="ts">
import { nextTick, ref, watch } from 'vue'

const props = withDefaults(defineProps<{ open: boolean; title: string; subtitle?: string; width?: string }>(), {
  width: '560px'
})
const emit = defineEmits<{ (e: 'close'): void }>()
const panel = ref<HTMLElement | null>(null)

watch(
  () => props.open,
  async open => {
    if (open) {
      await nextTick()
      panel.value?.focus()
    }
  }
)
</script>

<style scoped>
.layer {
  position: fixed;
  inset: 0;
  z-index: 50;
}

.scrim {
  position: absolute;
  inset: 0;
  background: rgba(22, 32, 58, 0.32);
}

.drawer {
  position: absolute;
  top: 0;
  right: 0;
  height: 100%;
  max-width: 100vw;
  background: var(--surface);
  display: flex;
  flex-direction: column;
  box-shadow: -12px 0 32px rgba(22, 32, 58, 0.16);
}

.drawer:focus {
  outline: none;
}

header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  padding: 20px 22px 14px;
  border-bottom: 1px solid var(--line);
}

header h2 {
  font-size: var(--text-xl);
  word-break: break-all;
}

.subtitle {
  margin: 2px 0 0;
  color: var(--ink-3);
  font-size: var(--text-sm);
}

.body {
  overflow-y: auto;
  padding: 18px 22px 28px;
}

.drawer-enter-active,
.drawer-leave-active {
  transition: opacity 0.18s ease;
}

.drawer-enter-active .drawer,
.drawer-leave-active .drawer {
  transition: transform 0.22s ease;
}

.drawer-enter-from,
.drawer-leave-to {
  opacity: 0;
}

.drawer-enter-from .drawer,
.drawer-leave-to .drawer {
  transform: translateX(24px);
}
</style>
