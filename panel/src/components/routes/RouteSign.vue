<template>
  <article class="sign" :class="{ compact }">
    <header class="top">
      <span class="shield">{{ app.name }}</span>
      <div class="where">
        <span v-if="app.domains.length === 0" class="domain any">Any host</span>
        <span v-for="domain in shownDomains" :key="domain" class="domain">{{ domain }}</span>
        <span v-if="moreDomains" class="domain more">+{{ moreDomains }}</span>
        <span v-if="app.path !== '/'" class="path">{{ app.path }}</span>
      </div>
      <span v-if="requests !== undefined" class="count" :title="`${num(requests)} requests in the range shown`">{{ short(requests) }}</span>
    </header>

    <ul v-if="app.folder" class="exits">
      <li class="exit">
        <svg class="arrow" viewBox="0 0 24 24" aria-hidden="true">
          <path d="M3.5 7.5a2 2 0 0 1 2-2h4l2 2.2h7a2 2 0 0 1 2 2v7.8a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2Z" fill="none" stroke="currentColor" stroke-width="2" stroke-linejoin="round" />
        </svg>
        <span class="target folder" :title="app.folder">{{ app.folder }}</span>
      </li>
    </ul>

    <ul v-else class="exits">
      <li v-for="backend in backends" :key="backend.name" class="exit">
        <svg class="arrow" viewBox="0 0 24 24" aria-hidden="true">
          <path d="M7 17 17 7m0 0H9m8 0v8" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round" />
        </svg>
        <span class="target">{{ backend.host }}<span class="port">:{{ backend.port }}</span></span>
        <span v-if="backend.tls" class="tag">TLS</span>
        <span v-if="backend.protocol === 'h2'" class="tag">HTTP/2</span>
        <span v-if="backend.weight !== 1 && app.balancer === 'weighted_round_robin'" class="tag">weight {{ backend.weight }}</span>
        <span class="load" :title="loadTitle(backend)">
          <span class="bar"><span class="fill" :style="{ width: loadWidth(backend) }" /></span>
          <span class="active">{{ backend.active_connections }}<template v-if="backend.max_connections">/{{ backend.max_connections }}</template></span>
        </span>
        <HealthLight :backend="backend" class="health" />
      </li>
      <li v-if="backends.length === 0" class="exit none">No backends</li>
    </ul>

    <footer v-if="!compact && app.folder" class="foot">
      <span class="tag light">Static files</span>
      <span v-if="app.fallback" class="tag light">Fallback {{ app.fallback }}</span>
      <span class="tag light" :title="cacheTitle">{{ cacheLabel }}</span>
      <span v-if="app.cache_memory" class="tag light">In memory {{ duration(app.cache_memory) }}</span>
      <span v-if="app.ssl" class="tag light">HTTPS</span>
    </footer>
    <footer v-else-if="!compact" class="foot">
      <span class="tag light">{{ balancerName }}</span>
      <span v-if="app.sticky_cookie" class="tag light">Sticky cookie {{ app.sticky_cookie }}</span>
      <span v-if="app.ssl" class="tag light">HTTPS</span>
    </footer>
  </article>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import HealthLight from '@/components/ui/HealthLight.vue'
import { Backend, StatusApp } from '@/api'
import { compact as short, duration, num } from '@/format'

const props = defineProps<{ app: StatusApp; backends: Backend[]; requests?: number; compact?: boolean }>()

const shownDomains = computed(() => props.app.domains.slice(0, 3))
const moreDomains = computed(() => Math.max(0, props.app.domains.length - 3))

const balancerName = computed(() => {
  switch (props.app.balancer) {
    case 'least_connections':
      return 'Least connections'
    case 'round_robin':
      return 'Round robin'
    case 'weighted_round_robin':
      return 'Weighted round robin'
    case 'ip_hash':
      return 'Same backend per client IP'
    default:
      return props.app.balancer
  }
})

const cacheLabel = computed(() => {
  const files = props.app.cache_max_age || 0
  if (files <= 0) {
    return 'Browsers check every time'
  }
  return `Browser cache ${duration(files)}${props.app.cache_immutable ? ', immutable' : ''}`
})

const cacheTitle = computed(() => {
  const pages = props.app.cache_html_max_age || 0
  return pages > 0 ? `HTML pages: ${duration(pages)}` : 'HTML pages are checked on every visit'
})

function loadWidth(backend: Backend): string {
  if (backend.max_connections > 0) {
    return `${Math.min(100, (backend.active_connections / backend.max_connections) * 100)}%`
  }
  // without a limit, a soft scale: 50 connections fill the bar
  return `${Math.min(100, (backend.active_connections / 50) * 100)}%`
}

function loadTitle(backend: Backend): string {
  return backend.max_connections > 0
    ? `${backend.active_connections} of ${backend.max_connections} connections in use`
    : `${backend.active_connections} connections in use (no limit)`
}
</script>

<style scoped>
.sign {
  position: relative;
  background: var(--sign);
  color: var(--sign-text);
  border-radius: 12px;
  padding: 16px 18px 14px;
  /* the white inner border of a road sign */
  box-shadow: inset 0 0 0 3px var(--sign), inset 0 0 0 5px rgba(255, 255, 255, 0.92);
  min-width: 0;
}

.top {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 2px 4px 12px;
  border-bottom: 1.5px solid rgba(255, 255, 255, 0.35);
}

.shield {
  flex: none;
  background: var(--sign-text);
  color: var(--sign);
  font-family: var(--font-display);
  font-weight: 700;
  font-size: 17px;
  line-height: 1;
  padding: 7px 11px 6px;
  border-radius: 8px;
  max-width: 45%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.where {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 4px 14px;
  min-width: 0;
  flex: 1;
}

.domain {
  font-family: var(--font-display);
  font-weight: 600;
  font-size: 18px;
  overflow-wrap: anywhere;
}

.domain.any {
  color: var(--sign-muted);
  font-style: italic;
}

.domain.more {
  color: var(--sign-muted);
}

.path {
  font-family: var(--font-mono);
  font-size: 14px;
  color: var(--signal);
}

.count {
  flex: none;
  font-family: var(--font-display);
  font-weight: 600;
  font-size: 15px;
  color: var(--sign-muted);
}

.exits {
  list-style: none;
  margin: 0;
  padding: 10px 4px 4px;
  display: grid;
  gap: 6px;
}

.exit {
  display: flex;
  align-items: center;
  gap: 10px;
  min-height: 30px;
  flex-wrap: wrap;
}

.exit.none {
  color: var(--sign-muted);
  font-style: italic;
}

.arrow {
  width: 20px;
  height: 20px;
  flex: none;
  color: var(--signal);
}

.target {
  font-family: var(--font-display);
  font-weight: 600;
  font-size: 17px;
}

.target.folder {
  font-family: var(--font-mono);
  font-weight: 500;
  font-size: 14.5px;
  overflow-wrap: anywhere;
}

.port {
  color: var(--sign-muted);
  font-weight: 500;
}

.tag {
  font-size: 11.5px;
  font-weight: 600;
  padding: 2px 7px;
  border-radius: var(--radius-pill);
  border: 1px solid rgba(255, 255, 255, 0.5);
  color: var(--sign-text);
  white-space: nowrap;
}

.tag.light {
  border-color: transparent;
  background: rgba(255, 255, 255, 0.14);
  font-weight: 500;
}

.load {
  margin-left: auto;
  display: inline-flex;
  align-items: center;
  gap: 8px;
}

.bar {
  width: 64px;
  height: 6px;
  border-radius: 3px;
  background: rgba(255, 255, 255, 0.22);
  overflow: hidden;
}

.fill {
  display: block;
  height: 100%;
  border-radius: 3px;
  background: var(--sign-text);
}

.active {
  min-width: 42px;
  text-align: right;
  font-weight: 600;
  font-size: 13px;
}

.health {
  color: var(--sign-text);
}

.health :deep(.label) {
  display: none;
}

.foot {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  padding: 8px 4px 0;
}

.compact .domain,
.compact .target {
  font-size: 16px;
}
</style>
