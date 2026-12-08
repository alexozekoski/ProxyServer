<template>
  <router-view v-if="route.meta.public" />
  <AppShell v-else>
    <router-view :key="route.path" />
  </AppShell>
</template>

<script setup lang="ts">
import { useRoute } from 'vue-router'
import AppShell from '@/components/layout/AppShell.vue'

const route = useRoute()
</script>
