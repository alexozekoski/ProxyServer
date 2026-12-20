<template>
  <div class="stack">
    <SkeletonBlock v-if="!status" height="220px" />
    <PanelCard v-else-if="status.certificates.length === 0" title="No HTTPS">
      <EmptyState
        title="No app has HTTPS"
        text="Add &quot;ssl&quot; to an app in the settings: true for a certificate from certbot, or a key_store of your own."
      />
    </PanelCard>
    <div v-else class="certs">
      <PanelCard v-for="cert in status.certificates" :key="cert.domain" :title="cert.domain" :subtitle="cert.names.join(', ')">
        <template #actions>
          <span class="source" :class="{ managed: cert.managed }">{{ cert.managed ? 'certbot' : 'own keystore' }}</span>
        </template>
        <div v-if="cert.loaded && cert.days_left !== undefined" class="expiry" :class="level(cert.days_left)">
          <div class="days">
            <strong>{{ cert.days_left }}</strong>
            <span>days left</span>
          </div>
          <div class="meter" role="meter" :aria-valuenow="cert.days_left" aria-valuemin="0" aria-valuemax="90" :aria-label="`${cert.days_left} days left`">
            <span :style="{ width: `${Math.max(2, Math.min(100, (cert.days_left / 90) * 100))}%` }" />
          </div>
          <span class="muted small">Expires {{ dateTime(cert.expires_at) }}</span>
        </div>
        <p v-else class="not-loaded">Not loaded yet{{ cert.managed ? ': certbot has not issued it' : '' }}.</p>
        <dl class="details">
          <div v-if="cert.issuer"><dt>Issuer</dt><dd class="t-info">{{ issuerName(cert.issuer) }}</dd></div>
          <div v-if="cert.key_store"><dt>Keystore</dt><dd class="mono">{{ cert.key_store }}</dd></div>
          <div><dt>HTTP to HTTPS</dt><dd :class="cert.redirect_http ? 't-ok' : 't-warn'">{{ cert.redirect_http ? 'Redirected' : 'Served on HTTP too' }}</dd></div>
          <div v-if="cert.last_renewal"><dt>Last renewal</dt><dd>{{ dateTime(cert.last_renewal) }}</dd></div>
          <div v-if="cert.error" class="wide"><dt>Error</dt><dd class="err">{{ cert.error }}</dd></div>
        </dl>
      </PanelCard>
    </div>
  </div>
</template>

<script setup lang="ts">
import { inject, Ref, ref } from 'vue'
import PanelCard from '@/components/ui/PanelCard.vue'
import EmptyState from '@/components/ui/EmptyState.vue'
import SkeletonBlock from '@/components/ui/SkeletonBlock.vue'
import { Status } from '@/api'
import { dateTime } from '@/format'

const status = inject<Ref<Status | null>>('status', ref(null))

function level(days: number): string {
  return days < 7 ? 'bad' : days < 21 ? 'warn' : 'ok'
}

function issuerName(issuer: string): string {
  const match = /CN=([^,]+)/.exec(issuer)
  return match ? match[1] : issuer
}
</script>

<style scoped>
.certs {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(380px, 1fr));
  gap: 16px;
}

.source {
  font-size: var(--text-xs);
  font-weight: 600;
  padding: 3px 9px;
  border-radius: var(--radius-pill);
  background: var(--surface-2);
  border: 1px solid var(--line);
  color: var(--ink-2);
}

.source.managed {
  color: var(--info-text);
  border-color: rgba(29, 95, 192, 0.35);
  background: rgba(29, 95, 192, 0.06);
}

.expiry {
  display: grid;
  gap: 8px;
  margin-bottom: 14px;
}

.days {
  display: flex;
  align-items: baseline;
  gap: 8px;
}

.days strong {
  font-family: var(--font-display);
  font-size: var(--text-2xl);
  line-height: 1;
}

.days span {
  color: var(--ink-2);
}

.meter {
  height: 8px;
  border-radius: 4px;
  background: var(--surface-2);
  border: 1px solid var(--line);
  overflow: hidden;
}

.meter span {
  display: block;
  height: 100%;
  border-radius: 4px;
  background: var(--ok);
}

.warn .meter span {
  background: var(--warn);
}

.bad .meter span {
  background: var(--bad);
}

.ok .days strong {
  color: var(--ok-text);
}

.warn .days strong {
  color: var(--warn-text);
}

.bad .days strong {
  color: var(--bad-text);
}

.not-loaded {
  color: var(--warn-text);
  font-weight: 500;
  margin-top: 0;
}

.details {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px 16px;
  margin: 0;
}

.details .wide {
  grid-column: 1 / -1;
}

.details dt {
  font-size: var(--text-xs);
  color: var(--ink-3);
}

.details dd {
  margin: 2px 0 0;
  font-weight: 500;
  overflow-wrap: anywhere;
}

.small {
  font-size: var(--text-xs);
}

.err {
  color: var(--bad-text);
}
</style>
