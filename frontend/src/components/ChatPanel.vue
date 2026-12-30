<template>
  <section class="chat-panel">
    <header class="cp-head">
      <div class="cp-title">对话生成</div>
      <div class="cp-sub muted">描述你想做的应用或追问修改，系统会生成代码并在服务端沙箱构建后自动预览</div>
    </header>

    <div ref="listRef" class="cp-list">
      <div v-if="loadingHistory" class="cp-state">
        <span class="spinner"></span> 正在加载对话历史…
      </div>
      <div v-else-if="historyError && !messages.length" class="cp-state err-text">
        {{ historyError }}
      </div>
      <div v-else-if="!messages.length" class="cp-empty">
        <div class="cp-empty-icon">✦</div>
        <div class="cp-empty-title">从一个想法开始</div>
        <p class="cp-empty-desc">
          例如："做一个待办事项应用，支持添加、完成和筛选"、"做一个销售数据看板，展示趋势和分类占比"。
        </p>
        <p class="cp-empty-desc muted">
          首轮会生成一套完整页面；之后的追问会以补丁方式增量修改当前文件树。
        </p>
      </div>
      <template v-else>
        <div
          v-for="msg in messages"
          :key="msg.id"
          class="cp-msg"
          :class="msg.role === 'USER' ? 'is-user' : 'is-assistant'"
        >
          <template v-if="msg.role === 'USER'">
            <div class="cp-bubble cp-bubble-user">{{ msg.content }}</div>
          </template>
          <template v-else>
            <div class="cp-bubble cp-bubble-assistant">
              <div class="cp-meta">
                <span class="badge badge-neutral">{{ msgTypeLabel(msg.msgType) }}</span>
                <span class="badge" :class="msgStatusClass(msg.status)">{{ msgStatusLabel(msg.status) }}</span>
                <span v-if="msg.model" class="mono cp-model">{{ msg.model }}</span>
              </div>
              <div v-if="msg.content" class="cp-content">{{ msg.content }}</div>
              <div v-else-if="msg.status === 'STREAMING'" class="cp-typing">
                <span class="dot"></span><span class="dot"></span><span class="dot"></span>
                <span>生成中…</span>
              </div>
              <div v-if="msg.__error" class="err-text cp-err">{{ msg.__error }}</div>
            </div>
            <VersionCard
              v-if="versionOf(msg)"
              class="cp-version"
              :version="versionOf(msg)"
              :active="versionOf(msg).id === activeVersionId"
              @select="$emit('select-version', $event)"
            />
          </template>
        </div>
      </template>
    </div>

    <footer class="cp-composer">
      <div v-if="composerError" class="err-text cp-composer-err">{{ composerError }}</div>
      <textarea
        v-model="input"
        class="cp-textarea"
        rows="3"
        placeholder="描述你的应用或要修改的内容…（Enter 发送，Shift+Enter 换行）"
        :disabled="sending"
        @keydown.enter.exact.prevent="onEnter"
      ></textarea>
      <div class="cp-composer-foot">
        <span class="muted cp-hint">
          {{ sending ? '当前任务进行中，请等待完成…' : `Enter 发送 · ${input.length}/${MAX_INPUT}` }}
        </span>
        <button class="btn btn-primary" type="button" :disabled="sending || !input.trim()" @click="send">
          <span v-if="sending" class="spinner"></span>
          {{ sending ? '生成中…' : '发送' }}
        </button>
      </div>
    </footer>
  </section>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { getBuildJob, listMessages } from '../api/projects'
import { streamChat } from '../api/chatStream'
import { MESSAGE_STATUS_LABELS, MSG_TYPE_LABELS } from '../utils/format'
import VersionCard from './VersionCard.vue'

const props = defineProps({
  projectId: { type: String, required: true },
  versions: { type: Array, default: () => [] },
  activeVersionId: { type: String, default: null },
})

const emit = defineEmits(['version-created', 'sync-failure', 'select-version'])

const MAX_INPUT = 4000
const POLL_INTERVAL = 1500
const POLL_TIMEOUT = 240000

const messages = ref([])
const input = ref('')
const sending = ref(false)
const composerError = ref('')
const loadingHistory = ref(false)
const historyError = ref('')
const listRef = ref(null)

const pollingJobs = new Set()
let alive = true

const versionMap = computed(() => {
  const map = {}
  for (const v of props.versions || []) {
    map[v.id] = v
  }
  return map
})

function versionOf(msg) {
  if (!msg.versionId) return null
  return versionMap.value[msg.versionId] || null
}

function msgTypeLabel(type) {
  return MSG_TYPE_LABELS[type] || type || '对话'
}

function msgStatusLabel(status) {
  return MESSAGE_STATUS_LABELS[status] || status || '—'
}

function msgStatusClass(status) {
  if (status === 'DONE') return 'badge-success'
  if (status === 'FAILED') return 'badge-danger'
  if (status === 'STREAMING' || status === 'BUILDING') return 'badge-warn'
  return 'badge-neutral'
}

function scrollToBottom() {
  nextTick(() => {
    const el = listRef.value
    if (el) {
      el.scrollTop = el.scrollHeight
    }
  })
}

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms))
}

function findMessageByJob(jobId) {
  for (let i = messages.value.length - 1; i >= 0; i--) {
    const m = messages.value[i]
    if (m.role === 'ASSISTANT' && m.buildJobId === jobId) {
      return m
    }
  }
  return null
}

/** 加载服务端消息真源，并根据最后一条助手消息恢复失败提示 / 构建轮询 */
async function loadMessages() {
  if (!alive || !props.projectId) return
  if (!messages.value.length) {
    loadingHistory.value = true
  }
  historyError.value = ''
  try {
    const list = await listMessages(props.projectId)
    if (!alive) return
    messages.value = (list || []).map((m) => ({ ...m, __error: '', __local: false }))
    scrollToBottom()
    syncLatestState()
  } catch (e) {
    if (!alive) return
    historyError.value = e?.message ? `加载对话历史失败：${e.message}` : '加载对话历史失败'
  } finally {
    loadingHistory.value = false
  }
}

function syncLatestState() {
  const list = messages.value
  let last = null
  for (let i = list.length - 1; i >= 0; i--) {
    if (list[i].role === 'ASSISTANT') {
      last = list[i]
      break
    }
  }
  if (!last) {
    emit('sync-failure', null)
    return
  }
  if (last.buildJobId && (last.status === 'STREAMING' || last.status === 'BUILDING')) {
    // 刷新/重连时存在进行中的构建，恢复轮询
    emit('sync-failure', null)
    if (!pollingJobs.has(last.buildJobId)) {
      pollBuildJob(last.buildJobId)
    }
    return
  }
  if (last.status === 'FAILED' && last.buildJobId) {
    emit('sync-failure', {
      buildJobId: last.buildJobId,
      messageId: last.id,
      summary: last.__error || '构建失败，请查看错误日志',
    })
    // 刷新恢复时消息列表不带错误摘要，异步补齐失败任务的真实 errorSummary
    if (!last.__error) {
      const jobId = last.buildJobId
      getBuildJob(jobId)
        .then((job) => {
          if (!alive || !job || !job.errorSummary) return
          last.__error = job.errorSummary
          // 响应返回时该消息可能已被新消息替代或状态已变（如已修复成功），仅在仍为最后失败消息时回写
          if (!messages.value.includes(last) || last.status !== 'FAILED') return
          emit('sync-failure', { buildJobId: jobId, messageId: last.id, summary: job.errorSummary })
        })
        .catch(() => {})
    }
    return
  }
  emit('sync-failure', null)
}

async function pollBuildJob(jobId) {
  if (!jobId || pollingJobs.has(jobId)) return
  pollingJobs.add(jobId)
  try {
    const startedAt = Date.now()
    while (alive && Date.now() - startedAt < POLL_TIMEOUT) {
      await sleep(POLL_INTERVAL)
      if (!alive) return
      let job = null
      try {
        job = await getBuildJob(jobId)
      } catch (e) {
        if (e?.status === 404) {
          return
        }
        continue
      }
      if (!job) continue
      const status = job.status
      if (status === 'BUILT') {
        const target = findMessageByJob(jobId)
        if (target) {
          target.status = 'DONE'
          if (job.versionId) target.versionId = job.versionId
          target.__error = ''
        }
        emit('version-created', {
          id: job.versionId,
          projectId: props.projectId,
          seq: job.versionSeq,
          name: job.versionName,
          summary: '',
          model: target?.model || null,
          buildJobId: jobId,
          artifactAvailable: true,
        })
        await loadMessages()
        return
      }
      if (status === 'FAILED' || status === 'CANCELLED') {
        const target = findMessageByJob(jobId)
        const summary =
          job.errorSummary || (status === 'CANCELLED' ? '构建已取消' : '构建失败，请查看错误日志')
        if (target) {
          target.status = 'FAILED'
          target.__error = summary
        }
        emit('sync-failure', { buildJobId: jobId, messageId: target?.id || null, summary })
        return
      }
      // QUEUED / BUILDING：仅在本地仍为 STREAMING 时平滑过渡为构建中
      const target = findMessageByJob(jobId)
      if (target && target.status === 'STREAMING') {
        target.status = 'BUILDING'
      }
    }
  } finally {
    pollingJobs.delete(jobId)
  }
}

function handleEvent(eventName, data, assistant, ensureId) {
  switch (eventName) {
    case 'message.delta': {
      ensureId(data.messageId)
      if (data.reset) assistant.content = ''
      if (data.delta) assistant.content += data.delta
      scrollToBottom()
      break
    }
    case 'message.status': {
      ensureId(data.messageId)
      if (data.status) assistant.status = data.status
      if (data.content != null) assistant.content = data.content
      if (data.model) assistant.model = data.model
      if (data.versionId) assistant.versionId = data.versionId
      if (data.buildJobId) assistant.buildJobId = data.buildJobId
      if (data.status === 'FAILED') {
        if (!assistant.__error) assistant.__error = '生成或构建失败，请查看日志或重试'
        if (assistant.buildJobId) {
          emit('sync-failure', {
            buildJobId: assistant.buildJobId,
            messageId: assistant.id,
            summary: assistant.__error,
          })
        }
      }
      scrollToBottom()
      break
    }
    case 'build.status': {
      if (data.buildJobId) assistant.buildJobId = data.buildJobId
      if (data.status === 'QUEUED' || data.status === 'BUILDING') {
        if (assistant.status !== 'DONE' && assistant.status !== 'FAILED') {
          assistant.status = 'BUILDING'
        }
      }
      scrollToBottom()
      break
    }
    case 'version.created': {
      const version = data.version || data
      if (data.messageId) ensureId(data.messageId)
      if (version && version.id) assistant.versionId = version.id
      if (version && version.buildJobId) assistant.buildJobId = version.buildJobId
      assistant.status = 'DONE'
      assistant.__error = ''
      scrollToBottom()
      emit('version-created', version)
      break
    }
    case 'error': {
      if (data.messageId) ensureId(data.messageId)
      const message = data.message || '生成失败，请稍后重试'
      assistant.__error = message
      if (data.code === 'BUILD_FAILED' && (assistant.buildJobId || data.buildJobId)) {
        assistant.status = 'FAILED'
        emit('sync-failure', {
          buildJobId: assistant.buildJobId || data.buildJobId,
          messageId: assistant.id,
          summary: message,
        })
      } else if (assistant.status === 'STREAMING') {
        assistant.status = 'FAILED'
      }
      scrollToBottom()
      break
    }
    default:
      break
  }
}

function onEnter() {
  if (!sending.value) {
    send()
  }
}

async function send() {
  if (sending.value) {
    composerError.value = '当前生成任务尚未完成，请稍候再发送'
    return
  }
  const content = input.value.trim()
  if (!content) return
  if (content.length > MAX_INPUT) {
    composerError.value = `单条消息不超过 ${MAX_INPUT} 字，请精简后发送`
    return
  }
  composerError.value = ''
  sending.value = true
  input.value = ''

  const stamp = Date.now()
  const userLocalId = `local-user-${stamp}`
  const assistantLocalId = `local-assistant-${stamp}`
  const nowIso = new Date().toISOString()
  messages.value.push({
    id: userLocalId,
    projectId: props.projectId,
    role: 'USER',
    content,
    status: 'DONE',
    model: null,
    msgType: 'CHAT',
    versionId: null,
    buildJobId: null,
    createdAt: nowIso,
    __error: '',
    __local: true,
  })
  messages.value.push({
    id: assistantLocalId,
    projectId: props.projectId,
    role: 'ASSISTANT',
    content: '',
    status: 'STREAMING',
    model: null,
    msgType: 'GEN',
    versionId: null,
    buildJobId: null,
    createdAt: nowIso,
    __error: '',
    __local: true,
  })
  // 必须操作响应式代理（数组读取返回的代理对象），直接改原始对象不会触发视图更新
  const assistant = messages.value[messages.value.length - 1]
  scrollToBottom()

  let receivedAny = false
  let preStreamError = false
  const ensureId = (messageId) => {
    if (messageId && assistant.__local) {
      assistant.id = messageId
      assistant.__local = false
    }
  }

  try {
    await streamChat({
      projectId: props.projectId,
      content,
      onEvent: (eventName, data) => {
        receivedAny = true
        handleEvent(eventName, data || {}, assistant, ensureId)
      },
    })
    assistant.__local = false
  } catch (e) {
    if (!receivedAny) {
      // 预流失败（如 409 生成中 / 429 配额超限 / 404）：撤回占位并恢复输入
      preStreamError = true
      messages.value = messages.value.filter(
        (m) => m.id !== userLocalId && m.id !== assistantLocalId
      )
      input.value = content
      composerError.value = e?.message || '发送失败，请稍后重试'
    } else {
      assistant.__local = false
      assistant.__error = e?.message || '生成中断，请稍后重试'
      if (assistant.status === 'STREAMING') {
        assistant.status = 'FAILED'
      }
      if (assistant.buildJobId && assistant.status === 'FAILED') {
        emit('sync-failure', {
          buildJobId: assistant.buildJobId,
          messageId: assistant.id,
          summary: assistant.__error,
        })
      }
    }
  } finally {
    sending.value = false
    if (!preStreamError) {
      // 以服务端消息真源为准做一次校准，并恢复进行中构建的轮询
      await loadMessages()
    }
  }
}

watch(
  () => props.projectId,
  (id) => {
    if (!id) return
    pollingJobs.clear()
    messages.value = []
    input.value = ''
    composerError.value = ''
    historyError.value = ''
    loadMessages()
  }
)

onMounted(() => {
  alive = true
  loadMessages()
})

onBeforeUnmount(() => {
  alive = false
})

defineExpose({ refresh: loadMessages })
</script>

<style scoped>
.chat-panel {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  background: var(--panel);
  border: 1px solid var(--border);
  border-radius: 14px;
  overflow: hidden;
}

.cp-head {
  padding: 12px 14px;
  border-bottom: 1px solid var(--border);
  background: rgba(15, 18, 26, 0.85);
}

.cp-title {
  font-weight: 600;
  font-size: 15px;
}

.cp-sub {
  font-size: 12px;
  margin-top: 3px;
  line-height: 1.5;
}

.cp-list {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 14px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.cp-state {
  color: var(--text-dim);
  font-size: 13px;
  display: flex;
  align-items: center;
  gap: 8px;
  justify-content: center;
  padding: 24px 8px;
}

.cp-empty {
  margin: auto 0;
  padding: 18px 8px;
  text-align: center;
  display: flex;
  flex-direction: column;
  gap: 8px;
  align-items: center;
}

.cp-empty-icon {
  font-size: 30px;
  color: var(--accent);
  opacity: 0.85;
}

.cp-empty-title {
  font-weight: 600;
  font-size: 15px;
}

.cp-empty-desc {
  margin: 0;
  font-size: 13px;
  color: var(--text-dim);
  line-height: 1.6;
  max-width: 320px;
}

.cp-msg {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.cp-msg.is-user {
  align-items: flex-end;
}

.cp-msg.is-assistant {
  align-items: stretch;
}

.cp-bubble {
  max-width: 100%;
  border-radius: 12px;
  padding: 9px 12px;
  font-size: 13.5px;
  line-height: 1.6;
  word-break: break-word;
}

.cp-bubble-user {
  max-width: 88%;
  background: linear-gradient(135deg, var(--accent), #5b8cff);
  color: #fff;
  white-space: pre-wrap;
  border-bottom-right-radius: 4px;
}

.cp-bubble-assistant {
  background: var(--bg-soft);
  border: 1px solid var(--border);
  border-bottom-left-radius: 4px;
}

.cp-meta {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  margin-bottom: 6px;
}

.cp-model {
  font-size: 11px;
  color: var(--muted);
}

.cp-content {
  white-space: pre-wrap;
  color: var(--text);
}

.cp-typing {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  color: var(--text-dim);
  font-size: 12.5px;
}

.cp-typing .dot {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: var(--accent-2);
  animation: cp-blink 1.2s infinite ease-in-out;
}

.cp-typing .dot:nth-child(2) {
  animation-delay: 0.2s;
}

.cp-typing .dot:nth-child(3) {
  animation-delay: 0.4s;
}

@keyframes cp-blink {
  0%,
  80%,
  100% {
    opacity: 0.25;
  }
  40% {
    opacity: 1;
  }
}

.cp-err {
  margin-top: 6px;
  font-size: 12.5px;
}

.cp-version {
  margin-top: 2px;
}

.cp-composer {
  border-top: 1px solid var(--border);
  padding: 10px 12px 12px;
  background: rgba(15, 18, 26, 0.85);
}

.cp-composer-err {
  font-size: 12.5px;
  margin-bottom: 6px;
}

.cp-textarea {
  width: 100%;
  resize: vertical;
  min-height: 70px;
  max-height: 200px;
  background: #0d1016;
  border: 1px solid var(--border);
  border-radius: 10px;
  color: var(--text);
  padding: 9px 11px;
  font-size: 13.5px;
  line-height: 1.55;
  font-family: inherit;
  outline: none;
  transition: border-color 0.15s ease;
}

.cp-textarea:focus {
  border-color: var(--accent);
}

.cp-textarea:disabled {
  opacity: 0.6;
}

.cp-composer-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-top: 8px;
}

.cp-hint {
  font-size: 11.5px;
}
</style>
