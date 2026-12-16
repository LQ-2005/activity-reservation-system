import { accessToken, clearSession } from './session'

function newIdempotencyKey() {
  if (typeof crypto !== 'undefined' && 'randomUUID' in crypto) {
    return crypto.randomUUID()
  }
  return `${Date.now()}-${Math.random().toString(16).slice(2)}`
}

async function fetchWithRetry(path: string, options: RequestInit, canRetry: boolean) {
  try {
    return await fetch(path, options)
  } catch (error) {
    if (!canRetry) throw error
    await new Promise((resolve) => window.setTimeout(resolve, 200))
    return fetch(path, options)
  }
}

async function request<T>(
  path: string,
  options: RequestInit = {},
  canRetry = false,
): Promise<T> {
  const headers = new Headers(options.headers)
  headers.set('Accept', 'application/json')
  if (options.body) {
    headers.set('Content-Type', 'application/json')
  }
  if (accessToken.value) {
    headers.set('Authorization', `Bearer ${accessToken.value}`)
  }
  const response = await fetchWithRetry(
    `/api${path}`,
    { ...options, headers },
    canRetry,
  )
  if ([502, 503, 504].includes(response.status) && canRetry) {
    await new Promise((resolve) => window.setTimeout(resolve, 200))
    return request<T>(path, options, false)
  }
  const contentType = response.headers.get('content-type') ?? ''
  const payload = contentType.includes('application/json') ? await response.json() : null
  if (!response.ok) {
    if (response.status === 401) {
      clearSession()
    }
    throw new Error(payload?.message ?? `请求失败（${response.status}）`)
  }
  return payload as T
}

export const api = {
  get<T>(path: string) {
    return request<T>(path)
  },
  post<T>(path: string, body?: unknown) {
    const headers = new Headers()
    headers.set('Idempotency-Key', newIdempotencyKey())
    return request<T>(path, {
      method: 'POST',
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
    }, true)
  },
  put<T>(path: string, body: unknown) {
    const headers = new Headers()
    headers.set('Idempotency-Key', newIdempotencyKey())
    return request<T>(path, {
      method: 'PUT',
      headers,
      body: JSON.stringify(body),
    }, true)
  },
  delete<T>(path: string) {
    const headers = new Headers()
    headers.set('Idempotency-Key', newIdempotencyKey())
    return request<T>(path, {
      method: 'DELETE',
      headers,
    }, true)
  },
}
