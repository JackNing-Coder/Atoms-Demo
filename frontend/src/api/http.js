import axios from 'axios'

const TOKEN_KEY = 'atomsAnonToken'

export function getToken() {
  return localStorage.getItem(TOKEN_KEY) || ''
}

export function setToken(token) {
  if (token) {
    localStorage.setItem(TOKEN_KEY, token)
  } else {
    localStorage.removeItem(TOKEN_KEY)
  }
}

let sessionPromise = null

async function requestSession() {
  const candidate = getToken()
  const res = await axios.post(
    '/api/anonymous/session',
    { token: candidate },
    { headers: { 'Content-Type': 'application/json', 'X-Anon-Token': candidate }, timeout: 15000 }
  )
  const token = res?.data?.data?.token
  if (token) {
    setToken(token)
  }
  return token || ''
}

/**
 * 确保本地已有匿名 Token：没有则调用 POST /api/anonymous/session 签发并持久化。
 * forceNew=true 时仍会携带当前 token 请求服务端复用/重签（无效 token 会被服务端换新）。
 */
export async function ensureAnonToken(forceNew = false) {
  const existing = getToken()
  if (existing && !forceNew) {
    return existing
  }
  if (!sessionPromise) {
    sessionPromise = requestSession().finally(() => {
      sessionPromise = null
    })
  }
  return sessionPromise
}

async function extractError(error) {
  let payload = error?.response?.data
  if (payload instanceof Blob) {
    try {
      payload = JSON.parse(await payload.text())
    } catch (e) {
      payload = null
    }
  }
  const status = error?.response?.status || 0
  const code = payload?.code || (status ? `HTTP_${status}` : 'NETWORK_ERROR')
  const message =
    payload?.message ||
    (status ? `请求失败（HTTP ${status}）` : '网络异常，请检查服务是否可用')
  const err = new Error(message)
  err.code = code
  err.status = status
  return err
}

function unwrap(response) {
  if (response.config?.responseType === 'blob') {
    return response
  }
  const body = response.data
  if (body && typeof body === 'object' && 'code' in body) {
    if (body.code === 'OK') {
      return body.data
    }
    const err = new Error(body.message || '请求失败')
    err.code = body.code
    throw err
  }
  return body
}

const http = axios.create({
  baseURL: '',
  timeout: 60000,
})

// 自动注入 X-Anon-Token（本地无 token 时先签发）
http.interceptors.request.use(async (config) => {
  const token = await ensureAnonToken()
  if (token) {
    config.headers = config.headers || {}
    config.headers['X-Anon-Token'] = token
  }
  return config
})

// 401 时重新 session 并重试一次
http.interceptors.response.use(
  (response) => unwrap(response),
  async (error) => {
    const config = error?.config || {}
    const status = error?.response?.status
    if (status === 401 && !config.__retried && !String(config.url || '').includes('/api/anonymous/session')) {
      config.__retried = true
      try {
        const token = await ensureAnonToken(true)
        config.headers = config.headers || {}
        if (token) {
          config.headers['X-Anon-Token'] = token
        }
        return http(config)
      } catch (e) {
        // 重试失败则返回原始错误
      }
    }
    throw await extractError(error)
  }
)

export { http }
export default http
