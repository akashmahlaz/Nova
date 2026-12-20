import { API_BASE, getStoredSession } from './api'

export type AdminWsEvent =
  | {
      type: 'support_ticket'
      ticket_id: string
      user_id?: string
      subject?: string
      category?: string
    }
  | {
      type: 'support_message'
      ticket_id: string
      id: string
      sender_role: 'user' | 'support'
      body: string
      created_at: string
    }
  | {
      type: 'support_status'
      ticket_id: string
      status: 'open' | 'resolved' | 'closed'
    }
  | {
      type: 'sos'
      incident_id?: string
      role?: string
      ride_id?: string
    }
  | {
      type: 'sos_safe'
      incident_id?: string
      ride_id?: string
    }
  | {
      type: string
      [key: string]: unknown
    }

type Listener = (ev: AdminWsEvent) => void

class AdminSocket {
  private ws: WebSocket | null = null
  private listeners = new Set<Listener>()
  private retryTimer: number | null = null
  private backoffMs = 2000
  private closedByClient = false

  subscribe(listener: Listener): () => void {
    this.listeners.add(listener)
    this.closedByClient = false
    this.ensureConnected()
    return () => {
      this.listeners.delete(listener)
      if (this.listeners.size === 0) {
        this.disconnect()
      }
    }
  }

  private wsUrl(): string {
    const base = API_BASE.replace(/^https:\/\//i, 'wss://').replace(/^http:\/\//i, 'ws://')
    return `${base}/v1/ws`
  }

  private ensureConnected() {
    if (typeof window === 'undefined') return
    if (this.ws && (this.ws.readyState === WebSocket.OPEN || this.ws.readyState === WebSocket.CONNECTING)) {
      return
    }
    const session = getStoredSession()
    if (!session?.access_token) return

    try {
      // Pass JWT via Sec-WebSocket-Protocol so it never leaks into URL logs or browser history.
      const ws = new WebSocket(this.wsUrl(), [`nova.auth.${session.access_token}`])
      this.ws = ws

      ws.onopen = () => {
        this.backoffMs = 2000
      }

      ws.onmessage = (event) => {
        if (typeof event.data !== 'string') return
        try {
          const parsed = JSON.parse(event.data) as AdminWsEvent
          if (!parsed || typeof parsed.type !== 'string') return
          for (const listener of this.listeners) {
            listener(parsed)
          }
        } catch {
          // Ignore malformed frames.
        }
      }

      ws.onclose = () => {
        this.ws = null
        if (!this.closedByClient && this.listeners.size > 0) {
          this.scheduleReconnect()
        }
      }

      ws.onerror = () => {
        // onclose will handle reconnect
      }
    } catch {
      this.scheduleReconnect()
    }
  }

  private scheduleReconnect() {
    if (typeof window === 'undefined' || this.retryTimer !== null) return
    const delay = this.backoffMs
    this.backoffMs = Math.min(this.backoffMs * 2, 30_000)
    this.retryTimer = window.setTimeout(() => {
      this.retryTimer = null
      if (!this.closedByClient && this.listeners.size > 0) {
        this.ensureConnected()
      }
    }, delay)
  }

  disconnect() {
    this.closedByClient = true
    if (this.retryTimer !== null) {
      window.clearTimeout(this.retryTimer)
      this.retryTimer = null
    }
    if (this.ws) {
      try {
        this.ws.close(1000, 'idle')
      } catch {
        // Ignore close errors.
      }
      this.ws = null
    }
  }
}

const sharedSocket = new AdminSocket()

export function subscribeAdminEvents(listener: Listener): () => void {
  return sharedSocket.subscribe(listener)
}
