<template>
  <div class="dashboard">
    <header class="db-top">
      <div class="db-brand">
        <div class="db-logo">◈</div>
        <div>
          <div class="db-name">Atoms Demo</div>
          <div class="db-tag muted">对话式 AI 应用生成 · 匿名即用，无需注册</div>
        </div>
      </div>
      <button class="btn btn-primary" type="button" @click="openCreate">＋ 新建项目</button>
    </header>

    <main class="db-main">
      <div v-if="error" class="db-error err-text">
        {{ error }}
        <button class="btn btn-sm btn-ghost" type="button" @click="loadProjects">重试</button>
      </div>

      <div v-if="loading" class="db-state">
        <span class="spinner"></span> 正在加载项目列表…
      </div>

      <div v-else-if="!projects.length && !error" class="db-empty">
        <div class="db-empty-icon">✦</div>
        <div class="db-empty-title">还没有项目</div>
        <p class="db-empty-desc">
          创建一个项目，用一句话描述你想做的应用，系统会生成 React 代码并在服务端沙箱构建后直接预览，还支持追问修改、版本回滚、AI 修复、发布与导出源码。
        </p>
        <button class="btn btn-primary" type="button" @click="openCreate">创建第一个项目</button>
      </div>

      <div v-else class="db-grid">
        <article v-for="p in projects" :key="p.id" class="db-card">
          <div class="db-card-head">
            <div class="db-card-name" :title="p.name">{{ p.name || '未命名项目' }}</div>
            <span class="badge" :class="statusBadge(p).cls">{{ statusBadge(p).label }}</span>
          </div>
          <div class="db-card-meta">
            <span>更新于 {{ formatTime(p.updatedAt) }}</span>
            <span v-if="p.latestBuildStatus && !p.published" class="badge" :class="buildBadge(p.latestBuildStatus).cls">
              {{ buildBadge(p.latestBuildStatus).label }}
            </span>
          </div>
          <div v-if="p.published && p.publishSlug" class="db-card-slug mono">/p/{{ p.publishSlug }}</div>
          <div class="db-card-actions">
            <button class="btn btn-sm btn-primary" type="button" @click="openProject(p)">打开</button>
            <button class="btn btn-sm btn-ghost" type="button" @click="openRename(p)">重命名</button>
            <button class="btn btn-sm btn-danger" type="button" :disabled="deletingId === p.id" @click="onDelete(p)">
              <span v-if="deletingId === p.id" class="spinner"></span>
              {{ deletingId === p.id ? '删除中…' : '删除' }}
            </button>
          </div>
        </article>
      </div>
    </main>

    <!-- 新建 / 重命名弹窗 -->
    <div v-if="dialog.open" class="modal-mask" @click.self="closeDialog">
      <div class="modal db-dialog">
        <div class="modal-title">{{ dialog.mode === 'create' ? '新建项目' : '重命名项目' }}</div>
        <p class="modal-desc">
          {{
            dialog.mode === 'create'
              ? '给项目起个名字，留空将由系统自动命名。创建后可立即开始对话生成。'
              : '输入新的项目名称（最长 50 字）。'
          }}
        </p>
        <input
          ref="nameInputRef"
          v-model="dialog.name"
          class="input"
          type="text"
          maxlength="50"
          :placeholder="dialog.mode === 'create' ? '例如：待办事项应用（可留空）' : '请输入新名称'"
          @keyup.enter="submitDialog"
        />
        <div v-if="dialog.error" class="err-text db-dialog-err">{{ dialog.error }}</div>
        <div v-if="dialog.mode === 'create' && debugFramework" class="muted db-dialog-hint">
          调试框架：{{ debugFramework }}
        </div>
        <div class="modal-actions">
          <button class="btn btn-ghost btn-sm" type="button" :disabled="dialog.busy" @click="closeDialog">取消</button>
          <button class="btn btn-primary btn-sm" type="button" :disabled="dialog.busy" @click="submitDialog">
            <span v-if="dialog.busy" class="spinner"></span>
            {{ dialog.busy ? '处理中…' : dialog.mode === 'create' ? '创建' : '保存' }}
          </button>
        </div>
      </div>
    </div>

    <transition name="toast">
      <div v-if="toast.text" class="db-toast" :class="{ error: toast.error }">{{ toast.text }}</div>
    </transition>
  </div>
</template>

<script setup>
import { nextTick, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  createProject,
  deleteProject,
  listProjects,
  renameProject,
} from '../api/projects'
import {
  BUILD_STATUS_LABELS,
  PROJECT_STATUS_LABELS,
  formatTime,
} from '../utils/format'

const router = useRouter()
const route = useRoute()

// 隐藏调试入口：仅当 query 中 framework 为合法值（REACT/VUE）时带入创建请求，非法值忽略
function resolveDebugFramework() {
  const raw = route.query?.framework
  const value = (Array.isArray(raw) ? raw[0] : raw)
  const normalized = typeof value === 'string' ? value.trim().toUpperCase() : ''
  return normalized === 'REACT' || normalized === 'VUE' ? normalized : ''
}
const debugFramework = resolveDebugFramework()

const projects = ref([])
const loading = ref(true)
const error = ref('')
const deletingId = ref('')
const nameInputRef = ref(null)

const dialog = reactive({
  open: false,
  mode: 'create',
  targetId: '',
  name: '',
  busy: false,
  error: '',
})

const toast = reactive({ text: '', error: false })
let toastTimer = null

function showToast(text, isError = false) {
  toast.text = text
  toast.error = isError
  if (toastTimer) clearTimeout(toastTimer)
  toastTimer = setTimeout(() => {
    toast.text = ''
  }, 3200)
}

function buildBadge(status) {
  const label = BUILD_STATUS_LABELS[status] || status
  if (status === 'FAILED' || status === 'CANCELLED') return { label, cls: 'badge-danger' }
  if (status === 'BUILT') return { label, cls: 'badge-success' }
  if (status === 'BUILDING' || status === 'QUEUED') return { label, cls: 'badge-warn' }
  return { label, cls: 'badge-neutral' }
}

function statusBadge(p) {
  if (p.published) {
    return { label: '已发布', cls: 'badge-success' }
  }
  const b = buildBadge(p.latestBuildStatus)
  if (p.latestBuildStatus) return b
  return {
    label: PROJECT_STATUS_LABELS[p.status] || p.status || '草稿',
    cls: p.status === 'READY' ? 'badge-accent' : 'badge-neutral',
  }
}

async function loadProjects() {
  loading.value = true
  error.value = ''
  try {
    const list = await listProjects()
    projects.value = list || []
  } catch (e) {
    error.value = e?.message || '加载项目列表失败'
  } finally {
    loading.value = false
  }
}

function openProject(p) {
  router.push(`/projects/${p.id}`)
}

function openCreate() {
  dialog.open = true
  dialog.mode = 'create'
  dialog.targetId = ''
  dialog.name = ''
  dialog.error = ''
  dialog.busy = false
  nextTick(() => nameInputRef.value?.focus())
}

function openRename(p) {
  dialog.open = true
  dialog.mode = 'rename'
  dialog.targetId = p.id
  dialog.name = p.name || ''
  dialog.error = ''
  dialog.busy = false
  nextTick(() => nameInputRef.value?.focus())
}

function closeDialog() {
  if (dialog.busy) return
  dialog.open = false
}

async function submitDialog() {
  if (dialog.busy) return
  const name = dialog.name.trim()
  if (dialog.mode === 'rename' && !name) {
    dialog.error = '项目名称不能为空'
    return
  }
  dialog.busy = true
  dialog.error = ''
  try {
    if (dialog.mode === 'create') {
      await createProject(name || undefined, debugFramework || undefined)
      dialog.open = false
      showToast('项目已创建')
    } else {
      await renameProject(dialog.targetId, name)
      dialog.open = false
      showToast('项目已重命名')
    }
    await loadProjects()
  } catch (e) {
    dialog.error = e?.message || '操作失败，请稍后重试'
  } finally {
    dialog.busy = false
  }
}

async function onDelete(p) {
  if (deletingId.value) return
  const ok = window.confirm(
    `确定删除项目「${p.name || '未命名项目'}」吗？\n将删除该项目的文件、消息、版本与发布配置，且不可恢复。`
  )
  if (!ok) return
  deletingId.value = p.id
  try {
    await deleteProject(p.id)
    showToast('项目已删除')
    await loadProjects()
  } catch (e) {
    showToast(e?.message || '删除失败，请稍后重试', true)
  } finally {
    deletingId.value = ''
  }
}

onMounted(() => {
  loadProjects()
})

onBeforeUnmount(() => {
  if (toastTimer) clearTimeout(toastTimer)
})
</script>

<style scoped>
.dashboard {
  min-height: 100vh;
  display: flex;
  flex-direction: column;
  background: radial-gradient(1200px 500px at 20% -10%, rgba(124, 108, 255, 0.16), transparent 60%),
    radial-gradient(900px 420px at 90% 0%, rgba(34, 211, 238, 0.1), transparent 55%), var(--bg);
}

.db-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 18px 28px;
  border-bottom: 1px solid var(--border);
  background: rgba(11, 13, 18, 0.72);
  backdrop-filter: blur(8px);
  position: sticky;
  top: 0;
  z-index: 10;
}

.db-brand {
  display: flex;
  align-items: center;
  gap: 12px;
}

.db-logo {
  width: 38px;
  height: 38px;
  border-radius: 11px;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 20px;
  font-weight: 700;
  color: #fff;
  background: linear-gradient(135deg, var(--accent), var(--accent-2));
  box-shadow: 0 6px 18px rgba(124, 108, 255, 0.35);
}

.db-name {
  font-size: 17px;
  font-weight: 700;
  letter-spacing: 0.2px;
}

.db-tag {
  font-size: 12px;
  margin-top: 2px;
}

.db-main {
  flex: 1;
  width: 100%;
  max-width: 1180px;
  margin: 0 auto;
  padding: 26px 28px 48px;
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.db-error {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 13px;
}

.db-state {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  color: var(--text-dim);
  padding: 80px 0;
  font-size: 14px;
}

.db-empty {
  margin: 40px auto 0;
  max-width: 480px;
  text-align: center;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 12px;
  padding: 40px 24px;
  border: 1px dashed var(--border-strong);
  border-radius: 18px;
  background: rgba(20, 24, 34, 0.55);
}

.db-empty-icon {
  font-size: 36px;
  color: var(--accent);
}

.db-empty-title {
  font-size: 18px;
  font-weight: 600;
}

.db-empty-desc {
  margin: 0 0 6px;
  font-size: 13.5px;
  line-height: 1.7;
  color: var(--text-dim);
}

.db-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(280px, 1fr));
  gap: 14px;
}

.db-card {
  display: flex;
  flex-direction: column;
  gap: 8px;
  background: var(--panel);
  border: 1px solid var(--border);
  border-radius: 14px;
  padding: 15px 16px;
  transition: border-color 0.16s ease, transform 0.16s ease, box-shadow 0.16s ease;
}

.db-card:hover {
  border-color: rgba(124, 108, 255, 0.45);
  transform: translateY(-1px);
  box-shadow: 0 10px 26px rgba(0, 0, 0, 0.35);
}

.db-card-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
}

.db-card-name {
  font-size: 15px;
  font-weight: 600;
  line-height: 1.4;
  overflow: hidden;
  text-overflow: ellipsis;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  word-break: break-word;
}

.db-card-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  font-size: 12px;
  color: var(--muted);
}

.db-card-slug {
  font-size: 11.5px;
  color: var(--accent-2);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.db-card-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 6px;
  flex-wrap: wrap;
}

.db-card-actions .btn-danger {
  margin-left: auto;
}

.db-dialog {
  width: 100%;
  max-width: 420px;
}

.db-dialog .input {
  width: 100%;
  margin-top: 4px;
}

.db-dialog-err {
  margin-top: 8px;
  font-size: 12.5px;
}

.db-dialog-hint {
  margin-top: 8px;
  font-size: 12px;
}

.db-toast {
  position: fixed;
  left: 50%;
  bottom: 28px;
  transform: translateX(-50%);
  background: rgba(20, 24, 34, 0.96);
  border: 1px solid var(--border-strong);
  color: var(--text);
  padding: 9px 16px;
  border-radius: 10px;
  font-size: 13px;
  box-shadow: var(--shadow);
  z-index: 60;
  max-width: 80vw;
  text-align: center;
}

.db-toast.error {
  border-color: rgba(248, 113, 113, 0.5);
  color: #fca5a5;
}

.toast-enter-active,
.toast-leave-active {
  transition: opacity 0.2s ease, transform 0.2s ease;
}

.toast-enter-from,
.toast-leave-to {
  opacity: 0;
  transform: translate(-50%, 8px);
}
</style>
