import { onBeforeUnmount, onMounted, ref, Ref } from 'vue'
import { ApiError } from '@/api'

/**
 * Calls `load` now and every `interval` ms while the screen is open, the tab
 * is visible and `enabled` is true. Keeps the last error for the screen to
 * show.
 *
 * `loading` is true while any load runs; `pending` only while a load the
 * screen asked for with `refresh()` runs (a new page, filter or search), so
 * the screen can show that it is loading without blinking on every refresh
 * of the background. Only the answer to the last load is kept.
 */
export function usePolling<T>(load: () => Promise<T>, interval: number, enabled: { readonly value: boolean } = ref(true)) {
  const data = ref<T | null>(null) as Ref<T | null>
  const error = ref<string | null>(null)
  const loading = ref(false)
  const pending = ref(false)
  const updatedAt = ref<number | null>(null)
  let timer: number | undefined
  let stopped = false
  let last = 0

  async function run(asked: boolean) {
    if (!asked && loading.value) {
      return // the background waits for the load in progress
    }
    const mine = ++last
    loading.value = true
    if (asked) {
      pending.value = true
    }
    try {
      const value = await load()
      if (mine === last) {
        data.value = value
        error.value = null
        updatedAt.value = Date.now()
      }
    } catch (e) {
      if (mine === last) {
        error.value = e instanceof ApiError || e instanceof Error ? e.message : String(e)
      }
    } finally {
      if (mine === last) {
        loading.value = false
        pending.value = false
      }
    }
  }

  /** Loads now (a new page, filter or search): `pending` until it answers. */
  function refresh() {
    return run(true)
  }

  function schedule() {
    window.clearTimeout(timer)
    if (stopped) {
      return
    }
    timer = window.setTimeout(async () => {
      if (enabled.value && document.visibilityState === 'visible') {
        await run(false)
      }
      schedule()
    }, interval)
  }

  function onVisible() {
    if (document.visibilityState === 'visible' && enabled.value) {
      run(false)
    }
  }

  onMounted(() => {
    if (enabled.value) {
      run(false)
    }
    schedule()
    document.addEventListener('visibilitychange', onVisible)
  })

  onBeforeUnmount(() => {
    stopped = true
    window.clearTimeout(timer)
    document.removeEventListener('visibilitychange', onVisible)
  })

  return { data, error, loading, pending, updatedAt, refresh }
}
