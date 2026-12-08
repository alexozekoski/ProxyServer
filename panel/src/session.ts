/*
 * Who is signed in, in memory only. Reloading the page asks the server again
 * (GET /api/session); a restart of the proxy ends every login.
 */
import { reactive } from 'vue'

type ExpireListener = () => void

const listeners: ExpireListener[] = []

export const session = reactive({
  checked: false,
  authenticated: false,
  loginConfigured: true,
  username: '' as string,

  signIn(username: string) {
    this.authenticated = true
    this.username = username
    this.checked = true
  },

  signOut() {
    this.authenticated = false
    this.username = ''
  },

  /** The server no longer knows the login (restart, timeout): back to the login screen. */
  expire() {
    if (this.authenticated) {
      this.signOut()
      listeners.forEach(listener => listener())
    }
  },

  onExpire(listener: ExpireListener) {
    listeners.push(listener)
  }
})
