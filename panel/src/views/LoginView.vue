<template>
  <div class="login">
    <div class="sky" aria-hidden="true" />
    <form class="card" @submit.prevent="submit">
      <div class="brand">
        <StarMark :size="38" />
        <span>Star</span>
      </div>
      <h1>Sign in to Star</h1>

      <p v-if="expired" class="note">Your login ended: the proxy restarted or the login timed out. Sign in again.</p>
      <p v-if="!session.loginConfigured" class="note warn">
        Sign-in is off. Set <code>admin.username</code> and <code>admin.password</code> in the settings file and restart the proxy.
      </p>

      <label class="field">
        <span>User</span>
        <input v-model="username" class="input" autocomplete="username" required :disabled="busy" autofocus />
      </label>
      <label class="field">
        <span>Password</span>
        <input v-model="password" class="input" type="password" autocomplete="current-password" required :disabled="busy" />
      </label>

      <p v-if="error" class="error" role="alert">{{ error }}</p>

      <button class="btn btn-primary submit" type="submit" :disabled="busy || !username || !password">
        {{ busy ? 'Signing in…' : 'Sign in' }}
      </button>
      <p class="hint">The user, password and allowed addresses are in the <code>admin</code> block of the settings file.</p>
    </form>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api, ApiError } from '@/api'
import { session } from '@/session'
import StarMark from '@/components/layout/StarMark.vue'

const route = useRoute()
const router = useRouter()
const username = ref('')
const password = ref('')
const busy = ref(false)
const error = ref<string | null>(null)
const expired = computed(() => route.query.expired === '1')

async function submit() {
  busy.value = true
  error.value = null
  try {
    const info = await api.login(username.value.trim(), password.value)
    session.signIn(info.username || username.value.trim())
    const next = typeof route.query.next === 'string' && route.query.next.startsWith('/') ? route.query.next : '/'
    router.replace(next)
  } catch (e) {
    if (e instanceof ApiError) {
      error.value = e.status === 403 && /address/i.test(e.message) ? 'This address is not in admin.allow of the settings file.' : e.message
    } else {
      error.value = String(e)
    }
    password.value = ''
  } finally {
    busy.value = false
  }
}
</script>

<style scoped>
.login {
  position: relative;
  min-height: 100vh;
  display: grid;
  place-items: center;
  padding: 24px;
  background: var(--sign);
  overflow: hidden;
}

/* a quiet field of stars */
.sky {
  position: absolute;
  inset: 0;
  background-image: radial-gradient(circle, rgba(255, 255, 255, 0.55) 1px, transparent 1.6px),
    radial-gradient(circle, rgba(125, 211, 252, 0.45) 1px, transparent 1.6px),
    radial-gradient(circle, rgba(255, 255, 255, 0.25) 0.8px, transparent 1.3px);
  background-size: 170px 170px, 230px 230px, 90px 90px;
  background-position: 20px 30px, 120px 80px, 50px 10px;
}

.card {
  position: relative;
  width: min(400px, 100%);
  display: grid;
  gap: 16px;
  padding: 30px 30px 26px;
  background: var(--surface);
  border-radius: 16px;
  box-shadow: 0 0 0 5px rgba(255, 255, 255, 0.14), 0 30px 60px rgba(5, 10, 30, 0.45);
}

.brand {
  display: flex;
  align-items: center;
  gap: 10px;
  font-family: var(--font-display);
  font-weight: 700;
  font-size: 24px;
  color: var(--sign);
}

h1 {
  font-size: var(--text-2xl);
  font-weight: 700;
  line-height: 1.1;
  margin-bottom: 4px;
}

.field {
  display: grid;
  gap: 6px;
  font-weight: 500;
  font-size: var(--text-sm);
}

.field .input {
  height: 42px;
}

.submit {
  height: 44px;
  justify-content: center;
  font-size: var(--text-md);
}

.note {
  margin: 0;
  padding: 10px 12px;
  border-radius: var(--radius-control);
  background: var(--surface-2);
  border: 1px solid var(--line);
  font-size: var(--text-sm);
  color: var(--ink-2);
}

.note.warn {
  border-color: rgba(217, 142, 28, 0.5);
  background: rgba(217, 142, 28, 0.08);
}

.error {
  margin: 0;
  color: var(--bad-text);
  font-weight: 500;
  font-size: var(--text-sm);
}

.hint {
  margin: 0;
  font-size: var(--text-xs);
  color: var(--ink-3);
}
</style>
