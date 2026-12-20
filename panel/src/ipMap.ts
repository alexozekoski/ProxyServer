/*
 * The IP whose place the map window shows (one window for every screen,
 * in AppShell): any list of IPs opens it with ipMap.show(ip). A small map
 * that grows into the window passes where it is on the screen (from) and
 * what it already knows (known), so the window starts there, already drawn.
 */
import { ref, shallowRef } from 'vue'
import { IpLocation } from '@/api'

const ip = ref<string | null>(null)
const from = shallowRef<DOMRect | null>(null)
const known = shallowRef<IpLocation | null>(null)

export const ipMap = {
  ip,
  from,
  known,
  show(value: string, origin: DOMRect | null = null, location: IpLocation | null = null) {
    from.value = origin
    known.value = location
    ip.value = value
  },
  close() {
    ip.value = null
    from.value = null
    known.value = null
  }
}
