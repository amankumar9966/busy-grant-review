import { useEffect, useState } from 'react'
import { api } from './api.js'

export function useJson(path, revision = 0) {
  const [result, setResult] = useState(null)

  useEffect(() => {
    if (!path) return
    const controller = new AbortController()
    api(path, { signal: controller.signal })
      .then((data) => {
        if (!controller.signal.aborted) setResult({ path, revision, data })
      })
      .catch((error) => {
        if (!controller.signal.aborted) setResult({ path, revision, error: error.message, status: error.status })
      })
    return () => controller.abort()
  }, [path, revision])

  if (!path) return {}
  if (result?.path !== path || result?.revision !== revision) return { loading: true }
  return result
}
