<template>
  <svg class="star-mark" :width="size" :height="size" viewBox="0 0 64 64" role="img" aria-label="Star">
    <rect v-if="!bare" width="64" height="64" rx="14" fill="#0F1E4A" />
    <circle cx="24" cy="38" r="13" fill="#7DD3FC" fill-opacity="0.18" />
    <path d="M24 38 L46 15 M24 38 L52 34 M24 38 L42 52 M24 38 L14 16" fill="none" stroke="#7DD3FC" stroke-width="2" stroke-linecap="round" />
    <circle cx="46" cy="15" r="3.4" fill="#FFFFFF" />
    <circle cx="52" cy="34" r="3.4" fill="#FFFFFF" />
    <circle cx="42" cy="52" r="3.4" fill="#FFFFFF" />
    <circle cx="14" cy="16" r="2.4" fill="#BAE6FD" />
    <path d="M24 27 L27.2 34.8 L35 38 L27.2 41.2 L24 49 L20.8 41.2 L13 38 L20.8 34.8 Z" fill="#FFFFFF" />
  </svg>
</template>

<script setup lang="ts">
// The Star logo: one bright star (the proxy) linked to the others (its backends).
withDefaults(defineProps<{ size?: number; bare?: boolean }>(), { size: 32, bare: false })
</script>

<style scoped>
.star-mark {
  flex: none;
  display: block;
}
</style>
