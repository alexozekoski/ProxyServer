/*
 * The live numbers of the panel over one WebSocket (/api/panel/live) while
 * someone is signed in, instead of one request per screen every few seconds:
 * the status of the proxy every 2 seconds and, while a screen asks for them
 * (setMinutes), the metrics of a time range (the whole range when the range
 * or the minute changes, the last minutes in between).
 *
 * A ping every 25 seconds keeps the connection open through proxies and
 * routers. When the connection drops it comes back by itself (after 1, 2,
 * 4... up to 30 seconds), and the screens ask with plain requests meanwhile.
 * While the tab is hidden the server only pings. When the login ends the
 * server sends {"type":"expired"} and the panel goes back to the login.
 */
import { ref, shallowRef, watch } from 'vue'
import { Metrics, Status } from './api'
import { session } from './session'

/** Time between two pings of the page. */
const PING = 25_000

/** Without a message for this long (one comes every 2 seconds), the connection is dead. */
const SILENCE_VISIBLE = 12_000

/** While the tab is hidden only the answers to the pings come. */
const SILENCE_HIDDEN = 180_000

const connected = ref(false)
const status = shallowRef<Status | null>(null)
const metrics = shallowRef<Metrics | null>(null)
/** The range of `metrics`, in minutes. */
const metricsMinutes = ref(0)

let socket: WebSocket | null = null
let wanted = false
let minutes = 0
let attempts = 0
let retryTimer: number | undefined
let watchTimer: number | undefined
let lastMessage = 0
let lastPing = 0

function address(): string {
  const scheme = window.location.protocol === 'https:' ? 'wss:' : 'ws:'
  return `${scheme}//${window.location.host}/api/panel/live?minutes=${minutes}`
}

function visible(): boolean {
  return document.visibilityState === 'visible'
}

function send(message: Record<string, unknown>) {
  if (socket && socket.readyState === WebSocket.OPEN) {
    socket.send(JSON.stringify(message))
  }
}

function open() {
  window.clearTimeout(retryTimer)
  if (!wanted || socket || !session.authenticated) {
    return
  }
  let ws: WebSocket
  try {
    ws = new WebSocket(address())
  } catch (e) {
    retryLater()
    return
  }
  socket = ws
  const asked = minutes
  ws.onopen = () => {
    if (socket !== ws) return
    attempts = 0
    lastMessage = lastPing = Date.now()
    if (minutes !== asked) {
      send({ type: 'range', minutes }) // changed while connecting
    }
    if (!visible()) {
      send({ type: 'visible', visible: false })
    }
  }
  ws.onmessage = event => {
    if (socket !== ws) return
    lastMessage = Date.now()
    receive(String(event.data))
  }
  ws.onclose = () => {
    if (socket !== ws) return
    socket = null
    connected.value = false
    retryLater()
  }
  // an error is followed by close
}

function retryLater() {
  window.clearTimeout(retryTimer)
  if (!wanted) return
  const delay = Math.min(30_000, 1000 * 2 ** Math.min(attempts, 5))
  attempts++
  retryTimer = window.setTimeout(open, delay)
}

function receive(text: string) {
  let message: { type?: string; status?: Status; minutes?: number; metrics?: Metrics }
  try {
    message = JSON.parse(text)
  } catch (e) {
    return
  }
  if (message.type === 'live') {
    connected.value = true
    if (message.status) {
      status.value = message.status
    }
    if (message.metrics && message.minutes === minutes && minutes > 0) {
      takeMetrics(message.metrics, message.minutes)
    }
  } else if (message.type === 'expired') {
    stop()
    session.expire()
  }
}

function takeMetrics(next: Metrics, range: number) {
  const base = metrics.value
  if (!next.tail) {
    metrics.value = next
    metricsMinutes.value = range
  } else if (base && metricsMinutes.value === range) {
    metrics.value = merge(base, next)
  } else {
    // the last minutes without the rest: ask for the whole range
    send({ type: 'range', minutes: range })
  }
}

/** The whole range with its last minutes replaced by the new ones; the totals are the new ones. */
function merge(base: Metrics, tail: Metrics): Metrics {
  const buckets = base.buckets.slice()
  for (const bucket of tail.buckets) {
    let index = -1
    for (let i = buckets.length - 1; i >= 0 && i >= buckets.length - 5; i--) {
      if (buckets[i].t === bucket.t) {
        index = i
        break
      }
    }
    if (index >= 0) {
      buckets[index] = bucket
    } else if (!buckets.length || bucket.t > buckets[buckets.length - 1].t) {
      buckets.push(bucket)
      buckets.shift() // the range keeps its length
    }
  }
  return { ...tail, buckets, tail: false }
}

/** Closes a connection that went quiet and pings the server. */
function checkSilence() {
  const now = Date.now()
  if (socket && socket.readyState === WebSocket.OPEN) {
    if (now - lastMessage > (visible() ? SILENCE_VISIBLE : SILENCE_HIDDEN)) {
      const dead = socket
      socket = null
      connected.value = false
      dead.close()
      attempts = 0
      open()
      return
    }
    if (now - lastPing >= PING) {
      lastPing = now
      send({ type: 'ping' })
    }
  }
}

function onVisibility() {
  if (visible() && !socket) {
    attempts = 0
    open()
    return
  }
  // the page waits for the numbers it had: no silence check until they come
  lastMessage = Date.now()
  send({ type: 'visible', visible: visible() })
}

function onOnline() {
  if (!socket) {
    attempts = 0
    open()
  }
}

/** Opens the connection (the screens of a signed-in user). */
function start() {
  if (wanted) return
  wanted = true
  attempts = 0
  document.addEventListener('visibilitychange', onVisibility)
  window.addEventListener('online', onOnline)
  watchTimer = window.setInterval(checkSilence, 4000)
  open()
}

/** Closes the connection (sign out, login screen). */
function stop() {
  wanted = false
  window.clearTimeout(retryTimer)
  window.clearInterval(watchTimer)
  document.removeEventListener('visibilitychange', onVisibility)
  window.removeEventListener('online', onOnline)
  if (socket) {
    const ws = socket
    socket = null
    ws.close(1000)
  }
  connected.value = false
  status.value = null
  metrics.value = null
  metricsMinutes.value = 0
}

// after a reload the panel opens before the server confirms the login: connect when it does
watch(
  () => session.authenticated,
  authenticated => {
    if (authenticated && wanted && !socket) {
      attempts = 0
      open()
    }
  }
)

/** The range of metrics the screen shows, in minutes; 0 when it shows none. */
function setMinutes(value: number) {
  if (value === minutes) return
  minutes = value
  send({ type: 'range', minutes: value })
}

export const live = { connected, status, metrics, metricsMinutes, start, stop, setMinutes }
