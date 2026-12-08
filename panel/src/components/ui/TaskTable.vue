<template>
  <div class="table-wrap tasks">
    <table v-if="tasks.length" class="data">
      <thead>
        <tr>
          <th>Task</th>
          <th>Started</th>
          <th class="num">Took</th>
          <th class="num">Runs</th>
          <th>Repeats</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="(task, i) in tasks" :key="`${task.id}-${i}`">
          <td>
            <strong>{{ task.name || 'Unnamed' }}</strong>
            <span class="muted small"> #{{ task.id }}</span>
            <span v-if="task.in_excution" class="running">running</span>
          </td>
          <td class="nowrap muted small">{{ formatStart(task.start) }}</td>
          <td class="num nowrap">{{ task.execution_time === null || task.execution_time === undefined ? '–' : millis(task.execution_time) }}</td>
          <td class="num">{{ task.executions ?? '–' }}</td>
          <td class="small">{{ task.interval > 0 ? `every ${millis(task.interval)}` : 'once' }}</td>
        </tr>
      </tbody>
    </table>
    <p v-else class="muted empty">{{ empty }}</p>
  </div>
</template>

<script setup lang="ts">
import { millis } from '@/format'

// tasks as the Scheduler library writes them (Task.toJson)
// eslint-disable-next-line @typescript-eslint/no-explicit-any
defineProps<{ tasks: Record<string, any>[]; empty: string }>()

function formatStart(value: unknown): string {
  if (typeof value === 'string') {
    return value.replace('T', ' ').slice(0, 23)
  }
  if (typeof value === 'number') {
    return new Date(value).toLocaleString('en-GB')
  }
  return '–'
}
</script>

<style scoped>
.tasks {
  border: 1px solid var(--line);
  border-radius: 10px;
  max-height: 340px;
  overflow: auto;
}

.small {
  font-size: var(--text-xs);
}

.running {
  margin-left: 6px;
  font-size: 11px;
  font-weight: 600;
  color: var(--sign);
}

.empty {
  margin: 0;
  padding: 12px 14px;
  font-size: var(--text-sm);
}
</style>
