<template>
  <div class="empty">
    <p class="title">{{ title }}</p>
    <p v-if="text" class="text">{{ text }}</p>
    <slot />
  </div>
</template>

<script setup lang="ts">
defineProps<{ title: string; text?: string }>()
</script>

<style scoped>
.empty {
  padding: 36px 20px;
  text-align: center;
  color: var(--ink-2);
}

.title {
  margin: 0;
  font-weight: 600;
  color: var(--ink);
}

.text {
  margin: 4px auto 0;
  max-width: 52ch;
  font-size: var(--text-sm);
}
</style>
