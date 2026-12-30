import { ensureAnonToken } from './http'

function dispatchFrame(frame, onEvent) {
  const lines = frame.split('\n')
  let eventName = 'message'
  const dataLines = []
  for (const rawLine of lines) {
    const line = rawLine.endsWith('\r') ? rawLine.slice(0, -1) : rawLine
    if (!line || line.startsWith(':')) {
      continue
    }
    if (line.startsWith('event:')) {
      eventName = line.slice(6).trim()
    } else if (line.startsWith('data:')) {
      dataLines.push(line.slice(5).trimStart())
    }
  }
  if (!dataLines.length) {
    return
  }
  const rawData = dataLines.join('\n')
  let data = rawData
  try {
    data = JSON.parse(rawData)
  } catch (e) {
    // 非 JSON 数据原样透传
  }
  onEvent(eventName, data)
}

function parseSseText(text, onEvent) {
  const normalized = text.replace(/\r\n/g, '\n')
  const frames = normalized.split('\n\n')
  for (const frame of frames) {
    if (frame.trim()) {
      dispatchFrame(frame, onEvent)
    }
  }
}

async function parseErrorResponse(res) {
  let payload = null
  try {
    payload = await res.json()
  } catch (e) {
    payload = null
  }
  const err = new Error(payload?.message || `请求失败（HTTP ${res.status}）`)
  err.code = payload?.code || `HTTP_${res.status}`
  err.status = res.status
  return err
}

/**
 * POST /api/chat/messages 并以 SSE 流式解析事件。
 * 事件：message.delta / message.status / build.status / version.created / error
 * 说明：EventSource 不支持 POST，故用 fetch + ReadableStream 手动解析。
 */
export async function streamChat({ projectId, content, signal, onEvent }) {
  let token = await ensureAnonToken()
  for (let attempt = 0; attempt < 2; attempt++) {
    let res
    try {
      res = await fetch('/api/chat/messages', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          Accept: 'text/event-stream, application/json',
          'X-Anon-Token': token,
        },
        body: JSON.stringify({ projectId, content }),
        signal,
      })
    } catch (e) {
      if (e?.name === 'AbortError') {
        throw e
      }
      const err = new Error('网络异常，请检查服务是否可用')
      err.code = 'NETWORK_ERROR'
      throw err
    }
    if (res.status === 401 && attempt === 0) {
      token = await ensureAnonToken(true)
      continue
    }
    if (!res.ok) {
      throw await parseErrorResponse(res)
    }
    const contentType = res.headers.get('content-type') || ''
    if (contentType.includes('application/json')) {
      // 业务异常（如 409 生成中 / 429 配额超限）以 JSON 返回
      const payload = await res.json().catch(() => null)
      const err = new Error(payload?.message || '请求失败')
      err.code = payload?.code || 'CHAT_REQUEST_FAILED'
      throw err
    }
    if (!res.body) {
      parseSseText(await res.text(), onEvent)
      return
    }
    const reader = res.body.getReader()
    const decoder = new TextDecoder('utf-8')
    let buffer = ''
    try {
      while (true) {
        const { done, value } = await reader.read()
        if (done) {
          break
        }
        buffer += decoder.decode(value, { stream: true })
        buffer = buffer.replace(/\r\n/g, '\n')
        let idx
        while ((idx = buffer.indexOf('\n\n')) >= 0) {
          const frame = buffer.slice(0, idx)
          buffer = buffer.slice(idx + 2)
          dispatchFrame(frame, onEvent)
        }
      }
      buffer += decoder.decode()
      if (buffer.trim()) {
        parseSseText(buffer, onEvent)
      }
    } finally {
      try {
        reader.releaseLock()
      } catch (e) {
        // ignore
      }
    }
    return
  }
}
