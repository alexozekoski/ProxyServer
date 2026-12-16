<template>
  <div class="shell" :class="{ 'nav-open': navOpen }">
    <SideNav :status="status" @navigate="navOpen = false" />
    <div class="scrim" @click="navOpen = false" />
    <div class="main">
      <header class="topbar">
        <button class="menu btn btn-quiet" aria-label="Open the menu" @click="navOpen = !navOpen">
          <svg viewBox="0 0 24 24" width="20" height="20" aria-hidden="true">
            <path d="M4 7h16M4 12h16M4 17h16" stroke="currentColor" stroke-width="2" stroke-linecap="round" />
          </svg>
        </button>
        <h1>{{ title }}</h1>
        <div class="live" :class="{ down: error, polling: !error && !connected && !settling }" :title="error || (connected ? 'Live: the proxy sends these numbers every 2 seconds' : 'Reconnecting; updated every 5 seconds meanwhile')">
          <span class="dot" aria-hidden="true" />
          <span v-if="error">Proxy not answering</span>
          <span v-else-if="status">
            <template v-if="connected || !settling">
              <span class="mode">{{ connected ? 'Live' : 'Every 5 s' }}</span>
              <span class="sep" aria-hidden="true" />
            </template>
            <strong>{{ num(status.active_exchanges) }}</strong> in progress
            <span class="sep" aria-hidden="true" />
            <strong>{{ num(status.open_client_connections) }}</strong> open connections
            <span class="sep" aria-hidden="true" />
            up {{ duration(status.uptime_ms) }}
          </span>
        </div>
        <div class="user">
          <span class="who">{{ session.username }}</span>
          <button class="btn btn-quiet" @click="signOut">Sign out</button>
        </div>
      </header>
      <main class="content">
        <slot />
      </main>
    </div>
    <IpMapDialog />
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, provide, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import SideNav from './SideNav.vue'
import IpMapDialog from '@/components/ip/IpMapDialog.vue'
import { api, Status } from '@/api'
import { session } from '@/session'
import { live } from '@/live'
import { usePolling } from '@/composables/usePolling'
import { duration, num } from '@/format'

const route = useRoute()
const router = useRouter()
const navOpen = ref(false)
const title = computed(() => String(route.meta.title || ''))

// the numbers come over the WebSocket of the panel; plain requests only while it reconnects
live.start()
onBeforeUnmount(() => live.stop())
const connected = live.connected
// the first seconds: the WebSocket is still opening, no need to say it is not there
const settling = ref(true)
window.setTimeout(() => (settling.value = false), 3000)
const polling = computed(() => !connected.value)
const { data: polled, error: pollError, refresh } = usePolling<Status>(() => api.status(), 5000, polling)
watch(polling, on => {
  if (on) refresh()
})

const status = computed<Status | null>(() => (connected.value ? live.status.value : null) || polled.value || live.status.value)
const error = computed(() => (connected.value ? null : pollError.value))
// every screen can read the live status without asking again
provide('status', status)

async function signOut() {
  try {
    await api.logout()
  } catch (e) {
    // signed out anyway
  }
  session.signOut()
  router.replace({ name: 'login' })
}
</script>

<style scoped>
.shell {
  min-height: 100vh;
  display: grid;
  grid-template-columns: var(--sidebar) minmax(0, 1fr);
}

.main {
  min-width: 0;
  display: flex;
  flex-direction: column;
}

.topbar {
  position: sticky;
  top: 0;
  z-index: 5;
  display: flex;
  align-items: center;
  gap: 18px;
  height: 64px;
  padding: 0 28px;
  background: rgba(238, 241, 247, 0.92);
  backdrop-filter: blur(8px);
  border-bottom: 1px solid var(--line);
}

.topbar h1 {
  font-size: var(--text-xl);
  font-weight: 700;
  margin-right: auto;
}

.menu {
  display: none;
  padding: 0 8px;
}

.live {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: var(--text-sm);
  color: var(--ink-2);
}

.live strong {
  color: var(--info-text);
  font-weight: 700;
}

.live .mode {
  font-weight: 600;
  color: var(--ok-text);
}

.live.polling .mode {
  color: var(--warn-text);
}

.live.down {
  color: var(--bad-text);
  font-weight: 600;
}

.live .sep {
  display: inline-block;
  vertical-align: -2px;
  width: 1px;
  height: 14px;
  margin: 0 8px;
  background: var(--line-strong);
}

.dot {
  width: 9px;
  height: 9px;
  border-radius: 50%;
  background: var(--ok);
  box-shadow: 0 0 0 4px rgba(46, 156, 106, 0.18);
}

.live.polling .dot {
  background: var(--warn);
  box-shadow: 0 0 0 4px rgba(217, 142, 28, 0.2);
}

.live.down .dot {
  background: var(--bad);
  box-shadow: 0 0 0 4px rgba(207, 63, 63, 0.18);
}

.user {
  display: flex;
  align-items: center;
  gap: 6px;
}

.who {
  font-weight: 600;
  font-size: var(--text-sm);
}

.content {
  padding: 28px;
  max-width: 1480px;
  width: 100%;
}

.scrim {
  display: none;
}

@media (max-width: 1100px) {
  .live {
    display: none;
  }
}

@media (max-width: 860px) {
  .shell {
    grid-template-columns: minmax(0, 1fr);
  }

  .menu {
    display: inline-flex;
  }

  .topbar {
    padding: 0 16px;
  }

  .content {
    padding: 18px 16px;
  }

  .who {
    display: none;
  }

  .nav-open .scrim {
    display: block;
    position: fixed;
    inset: 0;
    background: rgba(22, 32, 58, 0.4);
    z-index: 19;
  }
}
</style>
