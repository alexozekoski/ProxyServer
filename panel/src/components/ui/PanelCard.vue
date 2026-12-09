<template>
  <section class="panel" :class="{ flush }">
    <header v-if="title || $slots.actions" class="head">
      <div class="titles">
        <h2 v-if="title">{{ title }}</h2>
        <p v-if="subtitle" class="subtitle">{{ subtitle }}</p>
      </div>
      <div v-if="$slots.actions" class="actions">
        <slot name="actions" />
      </div>
    </header>
    <div class="body">
      <slot />
    </div>
  </section>
</template>

<script setup lang="ts">
defineProps<{ title?: string; subtitle?: string; flush?: boolean }>()
</script>

<style scoped>
.panel {
  background: var(--surface);
  border: 1px solid var(--line);
  border-radius: var(--radius-panel);
  box-shadow: var(--shadow-card);
  min-width: 0;
}

.head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
  padding: 18px 20px 0;
}

.head h2 {
  font-size: var(--text-lg);
}

.subtitle {
  margin: 2px 0 0;
  color: var(--ink-3);
  font-size: var(--text-sm);
}

.actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.body {
  padding: 16px 20px 20px;
}

.flush .body {
  padding: 12px 0 4px;
}
</style>
