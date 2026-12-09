<template>
  <nav class="sidenav" aria-label="Panel">
    <router-link to="/" class="brand" @click="emit('navigate')">
      <StarMark :size="34" bare />
      <span>Star</span>
    </router-link>

    <ul class="items">
      <li v-for="item in items" :key="item.to">
        <router-link :to="item.to" class="item" active-class="" exact-active-class="active" @click="emit('navigate')">
          <svg viewBox="0 0 24 24" width="20" height="20" aria-hidden="true" v-html="item.icon" />
          <span>{{ item.label }}</span>
          <span v-if="item.badge" class="badge">{{ item.badge }}</span>
        </router-link>
      </li>
    </ul>

    <div v-if="status" class="ports">
      <div><span>HTTP</span><strong>{{ status.port }}</strong></div>
      <div v-if="status.https_port"><span>HTTPS</span><strong>{{ status.https_port }}</strong></div>
      <div><span>Apps</span><strong>{{ status.apps.length }}</strong></div>
    </div>
  </nav>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { Status } from '@/api'
import StarMark from './StarMark.vue'

const props = defineProps<{ status: Status | null }>()
const emit = defineEmits<{ (e: 'navigate'): void }>()

const stroke = 'fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"'

const items = computed(() => {
  const unhealthy = props.status ? props.status.backends.filter(b => !b.available).length : 0
  const expiring = props.status ? props.status.certificates.filter(c => c.days_left !== undefined && c.days_left < 15).length : 0
  return [
    { to: '/', label: 'Home', icon: `<path ${stroke} d="M4 11.5 12 5l8 6.5V19a1 1 0 0 1-1 1h-4.5v-5h-5v5H5a1 1 0 0 1-1-1z"/>` },
    {
      to: '/routes',
      label: 'Routes',
      badge: unhealthy ? String(unhealthy) : '',
      icon: `<path ${stroke} d="M12 21V9m0 0 3.5-3.5M12 9 8.5 5.5M5 3h4M15 3h4"/><path ${stroke} d="M6 21h12"/>`
    },
    { to: '/requests', label: 'Requests', icon: `<path ${stroke} d="M5 7h14M5 12h14M5 17h9"/>` },
    {
      to: '/connections',
      label: 'Connections',
      icon: `<path ${stroke} d="M8 7a4 4 0 1 0 0 8M16 9a4 4 0 1 1 0 8M8 11h8"/>`
    },
    {
      to: '/server',
      label: 'Server',
      icon: `<rect ${stroke} x="4" y="4" width="16" height="7" rx="1.5"/><rect ${stroke} x="4" y="13" width="16" height="7" rx="1.5"/><path ${stroke} d="M8 7.5h.01M8 16.5h.01M12 7.5h5M12 16.5h5"/>`
    },
    {
      to: '/java',
      label: 'Java',
      icon: `<rect ${stroke} x="7" y="7" width="10" height="10" rx="1.5"/><path ${stroke} d="M10 3v4M14 3v4M10 17v4M14 17v4M3 10h4M3 14h4M17 10h4M17 14h4"/>`
    },
    {
      to: '/threads',
      label: 'Threads',
      icon: `<path ${stroke} d="M4 6c4 0 4 4 8 4s4-4 8-4M4 12h16M4 18c4 0 4-4 8-4s4 4 8 4"/>`
    },
    {
      to: '/schedulers',
      label: 'Schedulers',
      icon: `<circle ${stroke} cx="12" cy="12" r="8"/><path ${stroke} d="M12 8v4l3 2"/>`
    },
    {
      to: '/certificates',
      label: 'Certificates',
      badge: expiring ? String(expiring) : '',
      icon: `<rect ${stroke} x="5" y="10" width="14" height="10" rx="2"/><path ${stroke} d="M8 10V7a4 4 0 0 1 8 0v3"/>`
    },
    {
      to: '/terminal',
      label: 'Terminal',
      icon: `<rect ${stroke} x="3.5" y="5" width="17" height="14" rx="2"/><path ${stroke} d="m7.5 10 2.5 2-2.5 2M12.5 15h4"/>`
    },
    {
      to: '/log-files',
      label: 'Log files',
      icon: `<path ${stroke} d="M7 3h7l4 4v14H7z"/><path ${stroke} d="M14 3v4h4M10 12h5M10 16h5"/>`
    },
    {
      to: '/settings',
      label: 'Settings',
      icon: `<path ${stroke} d="M4 7h10M18 7h2M4 17h4M12 17h8"/><circle ${stroke} cx="16" cy="7" r="2"/><circle ${stroke} cx="10" cy="17" r="2"/>`
    }
  ]
})
</script>

<style scoped>
.sidenav {
  position: sticky;
  top: 0;
  height: 100vh;
  display: flex;
  flex-direction: column;
  background: var(--sign);
  color: var(--sign-text);
  padding: 18px 14px;
  z-index: 20;
}

.brand {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 6px 10px 22px;
  color: var(--sign-text);
  text-decoration: none;
  font-family: var(--font-display);
  font-weight: 700;
  font-size: 24px;
  letter-spacing: 0.01em;
}

.items {
  list-style: none;
  margin: 0;
  padding: 0;
  display: grid;
  gap: 2px;
}

.item {
  position: relative;
  display: flex;
  align-items: center;
  gap: 12px;
  height: 42px;
  padding: 0 12px;
  border-radius: 10px;
  color: var(--sign-muted);
  text-decoration: none;
  font-weight: 500;
  font-size: 15.5px;
}

.item:hover {
  color: var(--sign-text);
  background: var(--sign-faint);
}

.item.active {
  color: var(--sign-text);
  background: var(--sign-raised);
  box-shadow: inset 0 0 0 1.5px rgba(255, 255, 255, 0.55);
}

.badge {
  margin-left: auto;
  min-width: 20px;
  height: 20px;
  padding: 0 6px;
  border-radius: var(--radius-pill);
  background: var(--signal);
  color: var(--sign);
  font-size: 12px;
  font-weight: 700;
  display: grid;
  place-items: center;
}

.ports {
  margin-top: auto;
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 6px;
  padding: 12px 10px 4px;
  border-top: 1px solid var(--sign-faint);
}

.ports div {
  display: grid;
  gap: 1px;
}

.ports span {
  font-size: 12px;
  color: var(--sign-muted);
}

.ports strong {
  font-family: var(--font-display);
  font-size: 18px;
  font-weight: 600;
  color: var(--signal);
}

@media (max-width: 860px) {
  .sidenav {
    position: fixed;
    left: 0;
    top: 0;
    width: 260px;
    transform: translateX(-100%);
    transition: transform 0.2s ease;
  }

  :global(.nav-open) .sidenav {
    transform: none;
  }
}
</style>
