import type { ApiErrorCode, ApiMode, ApiResponse } from '../types/api'

const MODE_OVERRIDE_KEY = 'atlastransit_api_mode'
const TOKEN_STORAGE_KEY = 'atlastransit_token'

export class ApiError extends Error {
  status: number
  code: ApiErrorCode
  retryAfter?: number

  constructor(status: number, code: ApiErrorCode, message: string, retryAfter?: number) {
    super(message)
    this.name = 'ApiError'
    this.status = status
    this.code = code
    this.retryAfter = retryAfter
  }
}

export function getApiMode(): ApiMode {
  const override = sessionStorage.getItem(MODE_OVERRIDE_KEY)
  if (override === 'mock' || override === 'real') return override
  const envMode = import.meta.env.VITE_API_MODE
  return envMode === 'real' ? 'real' : 'mock'
}

export function setApiMode(mode: ApiMode): void {
  sessionStorage.setItem(MODE_OVERRIDE_KEY, mode)
}

export function getStoredToken(): string | null {
  return localStorage.getItem(TOKEN_STORAGE_KEY)
}

export function setStoredToken(token: string | null): void {
  if (token) {
    localStorage.setItem(TOKEN_STORAGE_KEY, token)
  } else {
    localStorage.removeItem(TOKEN_STORAGE_KEY)
  }
}

let unauthorizedHandler: (() => void) | null = null

export function registerUnauthorizedHandler(handler: () => void): void {
  unauthorizedHandler = handler
}

export function notifyUnauthorized(): void {
  setStoredToken(null)
  unauthorizedHandler?.()
}

export interface RequestOptions {
  method?: 'GET' | 'POST' | 'DELETE' | 'PUT'
  body?: unknown
  headers?: Record<string, string>
  auth?: boolean
}

export async function httpRequest<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const headers: Record<string, string> = {
    Accept: 'application/json',
    ...options.headers,
  }

  if (options.body !== undefined) {
    headers['Content-Type'] = 'application/json'
  }

  const token = getStoredToken()
  if (token && options.auth !== false) {
    headers.Authorization = `Bearer ${token}`
  }

  const response = await fetch(path, {
    method: options.method ?? 'GET',
    headers,
    body: options.body !== undefined ? JSON.stringify(options.body) : undefined,
  })

  if (response.status === 401 && token) {
    notifyUnauthorized()
  }

  const retryAfterRaw = response.headers.get('Retry-After')
  const retryAfter = retryAfterRaw ? Number(retryAfterRaw) : undefined

  let payload: ApiResponse<T> | null = null
  try {
    payload = (await response.json()) as ApiResponse<T>
  } catch {
    payload = null
  }

  if (!response.ok) {
    const code = payload?.code ?? (response.status === 429 ? 'RATE_LIMITED' : 'INTERNAL_ERROR')
    const baseMsg = payload?.message || `请求失败 (${response.status})`
    const msg =
      response.status === 429 && retryAfter
        ? `${baseMsg}，请在 ${retryAfter}s 后重试`
        : baseMsg
    throw new ApiError(response.status, code, msg, retryAfter)
  }

  if (!payload || payload.code !== 'OK') {
    throw new ApiError(
      response.status,
      payload?.code ?? 'INTERNAL_ERROR',
      payload?.message ?? '服务端返回异常响应',
      retryAfter,
    )
  }

  return payload.data
}

export function createIdempotencyKey(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID()
  }
  return `idem-${Date.now()}-${Math.random().toString(16).slice(2, 10)}`
}

export function triggerBlobDownload(blob: Blob, filename: string): void {
  const url = URL.createObjectURL(blob)
  const anchor = document.createElement('a')
  anchor.href = url
  anchor.download = filename
  document.body.appendChild(anchor)
  anchor.click()
  anchor.remove()
  window.setTimeout(() => URL.revokeObjectURL(url), 1000)
}
