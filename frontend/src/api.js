export class ApiError extends Error {
  constructor(status, message) {
    super(message)
    this.status = status
  }
}

export async function api(path, { method = 'GET', body, signal } = {}) {
  const headers = { Accept: 'application/json' }

  if (method !== 'GET') {
    const csrf = await api('/api/csrf', { signal })
    headers[csrf.headerName] = csrf.token
  }

  if (body !== undefined && !(body instanceof URLSearchParams)) {
    headers['Content-Type'] = 'application/json'
    body = JSON.stringify(body)
  }

  const response = await fetch(path, { method, headers, body, signal, credentials: 'same-origin' })
  const text = await response.text()
  const data = text && response.headers.get('content-type')?.includes('json')
    ? JSON.parse(text)
    : text

  if (!response.ok) {
    throw new ApiError(response.status,
      data?.detail || data?.message || `Request failed (HTTP ${response.status}).`)
  }

  return data || null
}
