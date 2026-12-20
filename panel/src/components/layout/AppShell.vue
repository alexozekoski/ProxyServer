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
        <!-- only when something is wrong: the numbers are on the screens -->
        <div v-if="error" class="down" :title="error">
          <span class="dot" aria-hidden="true" />
          <span>Proxy not answering</span>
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

const route = useRoute()
const router = useRouter()
const navOpen = ref(false)
const title = computed(() => String(route.meta.title || ''))

// the numbers come over the WebSocket of the panel; plain requests only while it reconnects
live.start()
onBeforeUnmount(() => live.stop())
const connected = live.connected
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

.down {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: var(--text-sm);
  color: var(--bad-text);
  font-weight: 600;
}

.dot {
  width: 9px;
  height: 9px;
  border-radius: 50%;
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
  /* the cards use the whole width of the window */
  width: 100%;
  min-width: 0;
}

.scrim {
  display: none;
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
