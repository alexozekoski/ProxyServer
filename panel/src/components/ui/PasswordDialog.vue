<template>
  <teleport to="body">
    <div v-if="open" class="layer">
      <div class="scrim" @click="cancel" />
      <form class="dialog" role="dialog" aria-modal="true" aria-labelledby="password-title" @submit.prevent="confirm" @keydown.esc="cancel">
        <h2 id="password-title">{{ title }}</h2>
        <p class="text">{{ text }}</p>
        <label class="field">
          <span>Admin password</span>
          <input ref="input" v-model="password" class="input" type="password" autocomplete="current-password" required />
        </label>
        <p v-if="error" class="error" role="alert">{{ error }}</p>
        <div class="buttons">
          <button type="button" class="btn" :disabled="busy" @click="cancel">Cancel</button>
          <button type="submit" class="btn btn-primary" :disabled="busy || !password">{{ busy ? 'Saving…' : confirmLabel }}</button>
        </div>
      </form>
    </div>
  </teleport>
</template>

<script setup lang="ts">
import { nextTick, ref, watch } from 'vue'

const props = withDefaults(
  defineProps<{ open: boolean; title?: string; text?: string; confirmLabel?: string; busy?: boolean; error?: string | null }>(),
  {
    title: 'Confirm with your password',
    text: 'Saving changes the settings file of the proxy. Type the admin password again to save.',
    confirmLabel: 'Save settings',
    busy: false,
    error: null
  }
)
const emit = defineEmits<{ (e: 'confirm', password: string): void; (e: 'cancel'): void }>()
const password = ref('')
const input = ref<HTMLInputElement | null>(null)

watch(
  () => props.open,
  async open => {
    password.value = ''
    if (open) {
      await nextTick()
      input.value?.focus()
    }
  }
)

function confirm() {
  if (password.value) {
    emit('confirm', password.value)
  }
}

function cancel() {
  if (!props.busy) {
    emit('cancel')
  }
}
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
  width: min(420px, 100%);
  background: var(--surface);
  border-radius: var(--radius-panel);
  padding: 24px;
  box-shadow: 0 24px 60px rgba(22, 32, 58, 0.28);
  display: grid;
  gap: 14px;
}

.dialog h2 {
  font-size: var(--text-xl);
}

.text {
  margin: 0;
  color: var(--ink-2);
  font-size: var(--text-sm);
}

.field {
  display: grid;
  gap: 6px;
  font-weight: 500;
  font-size: var(--text-sm);
}

.error {
  margin: 0;
  color: var(--bad-text);
  font-size: var(--text-sm);
  font-weight: 500;
}

.buttons {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}
</style>
