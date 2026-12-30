export function formatTime(value) {
  if (!value) return '—'
  const d = new Date(value)
  if (Number.isNaN(d.getTime())) return String(value)
  const pad = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`
}

export function formatClock(value) {
  if (!value) return '—'
  const d = new Date(value)
  if (Number.isNaN(d.getTime())) return String(value)
  const pad = (n) => String(n).padStart(2, '0')
  return `${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`
}

export const BUILD_STATUS_LABELS = {
  QUEUED: '排队中',
  BUILDING: '构建中',
  BUILT: '构建成功',
  FAILED: '构建失败',
  CANCELLED: '已取消',
}

export const MESSAGE_STATUS_LABELS = {
  STREAMING: '生成中',
  BUILDING: '构建中',
  DONE: '完成',
  FAILED: '失败',
}

export const MSG_TYPE_LABELS = {
  CHAT: '对话',
  GEN: '生成',
  PATCH: '修改',
  REPAIR: 'AI 修复',
  ROLLBACK: '回滚',
}

export const PROJECT_STATUS_LABELS = {
  DRAFT: '未构建',
  READY: '已就绪',
}

export function previewBaseUrl() {
  // 预览与发布托管在 18081（与 80 端口控制台跨源隔离），协议跟随当前页面
  const protocol = window.location.protocol === 'https:' ? 'https:' : 'http:'
  return `${protocol}//${window.location.hostname}:18081`
}

export function previewUrl(projectId, versionId) {
  return `${previewBaseUrl()}/preview/${projectId}/${versionId}/`
}

export function publishedUrl(path) {
  if (!path) return ''
  return `${previewBaseUrl()}${path}`
}

export async function copyText(text) {
  // navigator.clipboard 在非 HTTPS（IP 直连 HTTP）下不可用，降级 execCommand 并返回最终结果
  if (navigator.clipboard && window.isSecureContext) {
    try {
      await navigator.clipboard.writeText(text)
      return true
    } catch (e) {
      // fall through to fallback
    }
  }
  try {
    const textarea = document.createElement('textarea')
    textarea.value = text
    textarea.setAttribute('readonly', '')
    textarea.style.position = 'fixed'
    textarea.style.top = '-1000px'
    textarea.style.opacity = '0'
    document.body.appendChild(textarea)
    textarea.focus()
    textarea.select()
    const ok = document.execCommand('copy')
    document.body.removeChild(textarea)
    return ok
  } catch (e) {
    return false
  }
}
