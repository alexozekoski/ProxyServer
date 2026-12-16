import { onBeforeUnmount, onMounted, ref, Ref } from 'vue'
import { ApiError } from '@/api'

/**
 * Calls `load` now and every `interval` ms while the screen is open, the tab
 * is visible and `enabled` is true. Keeps the last error for the screen to
 * show.
 */
export function usePolling<T>(load: () => Promise<T>, interval: number, enabled: { readonly value: boolean } = ref(true)) {
  const data = ref<T | null>(null) as Ref<T | null>
  const error = ref<string | null>(null)
  const loading = ref(false)
  const updatedAt = ref<number | null>(null)
  let timer: number | undefined
  let stopped = false

  async function refresh() {
    if (loading.value) {
      return
    }
    loading.value = true
    try {
      data.value = await load()
      error.value = null
      updatedAt.value = Date.now()
    } catch (e) {
      error.value = e instanceof ApiError || e instanceof Error ? e.message : String(e)
    } finally {
      loading.value = false
    }
  }

  function schedule() {
    window.clearTimeout(timer)
    if (stopped) {
      return
    }
    timer = window.setTimeout(async () => {
      if (enabled.value && document.visibilityState === 'visible') {
        await refresh()
      }
      schedule()
    }, interval)
  }

  function onVisible() {
    if (document.visibilityState === 'visible' && enabled.value) {
      refresh()
    }
  }

  onMounted(() => {
    if (enabled.value) {
      refresh()
    }
    schedule()
    document.addEventListener('visibilitychange', onVisible)
  })

  onBeforeUnmount(() => {
    stopped = true
    window.clearTimeout(timer)
    document.removeEventListener('visibilitychange', onVisible)
  })

  return { data, error, loading, updatedAt, refresh }
}
