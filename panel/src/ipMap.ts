/*
 * The IP whose place the map window shows (one window for every screen,
 * in AppShell): any list of IPs opens it with ipMap.show(ip).
 */
import { ref } from 'vue'

const ip = ref<string | null>(null)

export const ipMap = {
  ip,
  show(value: string) {
    ip.value = value
  },
  close() {
    ip.value = null
  }
}
