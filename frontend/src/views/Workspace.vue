<template>
  <div class="workspace">
    <!-- 项目不存在 -->
    <div v-if="notFound" class="ws-missing">
      <div class="ws-missing-icon">◌</div>
      <div class="ws-missing-title">项目不存在或无权访问</div>
      <p class="ws-missing-desc">
        该项目可能已被删除，或不属于当前匿名身份。匿名身份保存在当前浏览器中，更换浏览器或清除本地存储后将无法再访问原项目数据。
      </p>
      <button class="btn btn-primary" type="button" @click="goDashboard">返回项目列表</button>
    </div>

    <template v-else>
      <!-- 顶部操作栏 -->
      <header class="ws-top">
        <div class="ws-top-left">
          <button class="btn btn-ghost btn-sm" type="button" @click="goDashboard">← 工作台</button>
          <div class="ws-name" :title="project?.name || ''">{{ project?.name || '加载中…' }}</div>
          <span v-if="selectedVersion" class="badge badge-accent ws-ver-badge">
            {{ selectedVersion.name || `版本 ${selectedVersion.seq}` }}
          </span>
          <span v-if="project?.activeBuildJobId" class="badge badge-warn ws-building">
            <span class="spinner"></span> 构建中
          </span>
        </div>
        <div class="ws-top-right">
          <span v-if="loading" class="spinner"></span>
          <button
            class="btn btn-sm"
            :class="{ 'btn-primary': showVersions }"
            type="button"
            @click="showVersions = !showVersions"
          >
            版本 ({{ versions.length }})
          </button>
          <button class="btn btn-sm" type="button" :disabled="exporting" @click="onExport">
            <span v-if="exporting" class="spinner"></span>
            {{ exporting ? '导出中…' : '导出 ZIP' }}
          </button>
          <button class="btn btn-sm btn-primary" type="button" @click="showPublish = true">发布</button>
        </div>
      </header>

      <div v-if="pageError" class="ws-page-error">
        <span class="err-text">{{ pageError }}</span>
        <button class="btn btn-sm btn-ghost" type="button" @click="pageError = ''">知道了</button>
      </div>

      <!-- 主区：左对话 右预览 -->
      <main class="ws-main">
        <ChatPanel
          ref="chatRef"
          class="ws-chat"
          :project-id="projectId"
          :versions="versions"
          :active-version-id="selectedVersionId"
          @version-created="handleVersionCreated"
          @sync-failure="onSyncFailure"
          @select-version="selectVersion"
        />

        <section class="ws-right">
          <div class="ws-pane">
            <IssueReport
              v-if="failedBuild"
              :issue="failedBuild"
              :log-view="buildLog"
              :log-loading="buildLogLoading"
              :repairing="repairing"
              :retrying="retrying"
              :repair-message="repairMessage"
              :repair-failed="repairFailed"
              :limit-reached="repairLimitReached"
              @repair="onRepair"
              @retry="onRetry"
              @load-log="onLoadFailureLog"
            />
            <PreviewPane
              class="ws-preview"
              :project-id="projectId"
              :version="selectedVersion"
              :active-tab="rightTab"
              :files="codeFiles"
              :files-loading="codeLoading"
              :log-view="buildLog"
              :log-loading="buildLogLoading"
              @update:active-tab="onTabChange"
              @refresh-log="refreshLog"
            />
          </div>

          <VersionList
            v-if="showVersions"
            :versions="versions"
            :current-version-id="project?.currentVersionId"
            :selected-version-id="selectedVersionId"
            :rollback-busy-id="rollbackBusyId"
            @select="selectVersion"
            @rollback="onRollback"
          />
        </section>
      </main>

      <PublishDialog
        v-model="showPublish"
        :project-id="projectId"
        :has-version="versions.length > 0"
        @changed="onPublishChanged"
      />

      <transition name="toast">
        <div v-if="toast.text" class="ws-toast" :class="{ error: toast.error }">{{ toast.text }}</div>
      </transition>
    </template>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import ChatPanel from '../components/ChatPanel.vue'
import IssueReport from '../components/IssueReport.vue'
import PreviewPane from '../components/PreviewPane.vue'
import PublishDialog from '../components/PublishDialog.vue'
import VersionList from '../components/VersionList.vue'
import {
  exportProject,
  getBuildLog,
  getProject,
  getVersionFiles,
  listVersions,
  repairBuild,
  retryBuild,
  rollbackVersion,
} from '../api/projects'

const props = defineProps({
  id: { type: String, default: '' },
})

const route = useRoute()
const router = useRouter()

const projectId = computed(() => props.id || route.params.id || '')

const project = ref(null)
const versions = ref([])
const loading = ref(true)
const notFound = ref(false)
const pageError = ref('')

const selectedVersionId = ref(null)
const rightTab = ref('preview')
const showVersions = ref(true)
const showPublish = ref(false)

const codeFiles = ref([])
const codeLoading = ref(false)
const codeLoadedVersionId = ref(null)

const failedBuild = ref(null)
const buildLog = ref(null)
const buildLogLoading = ref(false)

const repairing = ref(false)
const retrying = ref(false)
const rollbackBusyId = ref('')
const exporting = ref(false)
const repairMessage = ref('')
const repairFailed = ref(false)
const repairLimitReached = ref(false)

const chatRef = ref(null)

const toast = reactive({ text: '', error: false })
let toastTimer = null

const selectedVersion = computed(() => {
  if (!selectedVersionId.value) return null
  return versions.value.find((v) => v.id === selectedVersionId.value) || null
})

function showToast(text, isError = false) {
  toast.text = text
  toast.error = isError
  if (toastTimer) clearTimeout(toastTimer)
  toastTimer = setTimeout(() => {
    toast.text = ''
  }, 3600)
}

function goDashboard() {
  router.push('/')
}

function clearRepairState(keepMessage = false) {
  repairing.value = false
  repairFailed.value = false
  repairLimitReached.value = false
  if (!keepMessage) {
    repairMessage.value = ''
  }
}

function resetState() {
  project.value = null
  versions.value = []
  notFound.value = false
  pageError.value = ''
  selectedVersionId.value = null
  rightTab.value = 'preview'
  showVersions.value = true
  showPublish.value = false
  codeFiles.value = []
  codeLoading.value = false
  codeLoadedVersionId.value = null
  failedBuild.value = null
  buildLog.value = null
  buildLogLoading.value = false
  rollbackBusyId.value = ''
  exporting.value = false
  clearRepairState()
}

async function loadAll() {
  resetState()
  if (!projectId.value) {
    notFound.value = true
    loading.value = false
    return
  }
  loading.value = true
  try {
    const [p, vs] = await Promise.all([getProject(projectId.value), listVersions(projectId.value)])
    project.value = p
    versions.value = vs || []
    const preferred = [p.previewVersionId, p.currentVersionId].find(
      (vid) => vid && versions.value.some((v) => v.id === vid)
    )
    selectedVersionId.value = preferred || versions.value[0]?.id || null
  } catch (e) {
    if (e?.status === 404 || e?.code === 'PROJECT_NOT_FOUND') {
      notFound.value = true
    } else {
      pageError.value = e?.message || '加载项目失败，请刷新重试'
    }
  } finally {
    loading.value = false
  }
}

async function refreshProjectAndVersions() {
  try {
    const [p, vs] = await Promise.all([getProject(projectId.value), listVersions(projectId.value)])
    project.value = p
    versions.value = vs || []
  } catch (e) {
    // 刷新失败保留旧数据，由后续交互重试
  }
}

function selectVersion(v) {
  if (!v || !v.id) return
  selectedVersionId.value = v.id
  rightTab.value = 'preview'
}

/** 构建成功统一入口（对话流 version.created 或轮询完成触发） */
async function handleVersionCreated(v) {
  if (!v) return
  await refreshProjectAndVersions()
  const targetId = v.id && versions.value.some((x) => x.id === v.id) ? v.id : versions.value[0]?.id || null
  selectedVersionId.value = targetId
  rightTab.value = 'preview'
  failedBuild.value = null
  buildLog.value = null
  clearRepairState()
  codeLoadedVersionId.value = null
  const ver = versions.value.find((x) => x.id === v.id)
  showToast(`${ver?.name || v.name || '新版本'} 构建成功，预览已更新`)
}

/** 与 ChatPanel 同步构建状态：恢复/清除 Issue Report */
function onSyncFailure(payload) {
  if (!payload) {
    if (failedBuild.value) {
      failedBuild.value = null
      buildLog.value = null
    }
    repairFailed.value = false
    repairLimitReached.value = false
    return
  }
  if (failedBuild.value && failedBuild.value.buildJobId === payload.buildJobId) {
    failedBuild.value = { ...failedBuild.value, ...payload }
    return
  }
  clearRepairState()
  buildLog.value = null
  failedBuild.value = {
    buildJobId: payload.buildJobId,
    messageId: payload.messageId || null,
    summary: payload.summary || '构建失败，请查看错误日志',
  }
}

async function fetchLog(jobId, force = false) {
  if (!jobId) return
  if (!force && buildLog.value && buildLog.value.id === jobId) return
  buildLogLoading.value = true
  try {
    buildLog.value = await getBuildLog(jobId)
  } catch (e) {
    showToast(e?.message || '加载构建日志失败', true)
  } finally {
    buildLogLoading.value = false
  }
}

function onLoadFailureLog() {
  if (!failedBuild.value) return
  fetchLog(failedBuild.value.buildJobId)
}

function refreshLog() {
  const jobId =
    failedBuild.value?.buildJobId ||
    project.value?.activeBuildJobId ||
    selectedVersion.value?.buildJobId
  if (!jobId) {
    showToast('暂无可查看的构建日志，请先发起一次生成或构建')
    return
  }
  fetchLog(jobId, true)
}

function onTabChange(tab) {
  rightTab.value = tab
  if (tab === 'code') {
    ensureCodeLoaded()
  } else if (tab === 'log') {
    refreshLog()
  }
}

async function ensureCodeLoaded() {
  const vid = selectedVersionId.value
  if (!vid || codeLoadedVersionId.value === vid) return
  codeLoading.value = true
  try {
    const files = await getVersionFiles(projectId.value, vid)
    if (selectedVersionId.value === vid) {
      codeFiles.value = files || []
      codeLoadedVersionId.value = vid
    }
  } catch (e) {
    showToast(e?.message || '加载版本代码失败', true)
  } finally {
    codeLoading.value = false
  }
}

async function onRepair() {
  if (!failedBuild.value || repairing.value) return
  repairing.value = true
  repairFailed.value = false
  repairMessage.value = ''
  try {
    const res = await repairBuild(failedBuild.value.buildJobId)
    if (res?.ignored) {
      repairMessage.value = res.message || 'AI 修复进行中，请稍候'
      return
    }
    repairLimitReached.value = false
    showToast(`AI 修复已应用${res?.summary ? `：${res.summary}` : ''}，正在重新构建…`)
    await refreshProjectAndVersions()
    if (chatRef.value?.refresh) {
      await chatRef.value.refresh()
    }
  } catch (e) {
    repairFailed.value = true
    repairMessage.value = e?.message || 'AI 修复失败，请稍后重试'
    if (e?.code === 'REPAIR_LIMIT_REACHED') {
      repairLimitReached.value = true
    }
  } finally {
    repairing.value = false
  }
}

async function onRetry() {
  if (!failedBuild.value || retrying.value) return
  retrying.value = true
  repairFailed.value = false
  repairMessage.value = ''
  try {
    await retryBuild(failedBuild.value.buildJobId)
    showToast('已重新发起构建，正在等待结果…')
    await refreshProjectAndVersions()
    if (chatRef.value?.refresh) {
      await chatRef.value.refresh()
    }
  } catch (e) {
    repairFailed.value = true
    repairMessage.value = e?.message || '重试失败，请稍后重试'
  } finally {
    retrying.value = false
  }
}

async function onRollback(v) {
  if (!v || rollbackBusyId.value) return
  rollbackBusyId.value = v.id
  pageError.value = ''
  try {
    await rollbackVersion(projectId.value, v.id)
    showToast(`已发起回滚到「${v.name || `版本 ${v.seq}`}」，正在重新构建…`)
    await refreshProjectAndVersions()
    if (chatRef.value?.refresh) {
      await chatRef.value.refresh()
    }
  } catch (e) {
    showToast(e?.message || '回滚失败，请稍后重试', true)
  } finally {
    rollbackBusyId.value = ''
  }
}

async function onExport() {
  if (exporting.value) return
  exporting.value = true
  pageError.value = ''
  try {
    const versionId = selectedVersionId.value || project.value?.currentVersionId || undefined
    const filename = await exportProject(projectId.value, versionId)
    showToast(`已开始下载：${filename}`)
  } catch (e) {
    pageError.value = e?.message || '导出失败，请稍后重试'
  } finally {
    exporting.value = false
  }
}

function onPublishChanged() {
  refreshProjectAndVersions()
}

watch(
  () => [selectedVersionId.value, rightTab.value],
  () => {
    if (rightTab.value === 'code') {
      ensureCodeLoaded()
    }
  }
)

watch(
  () => props.id || route.params.id,
  (newId, oldId) => {
    if (newId && newId !== oldId) {
      loadAll()
    }
  }
)

onMounted(() => {
  loadAll()
})

onBeforeUnmount(() => {
  if (toastTimer) clearTimeout(toastTimer)
})
</script>

<style scoped>
.workspace {
  height: 100vh;
  display: flex;
  flex-direction: column;
  background: radial-gradient(1000px 420px at 15% -10%, rgba(124, 108, 255, 0.14), transparent 60%),
    var(--bg);
  overflow: hidden;
}

.ws-missing {
  margin: auto;
  max-width: 480px;
  text-align: center;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 12px;
  padding: 40px 24px;
}

.ws-missing-icon {
  font-size: 40px;
  color: var(--accent);
}

.ws-missing-title {
  font-size: 18px;
  font-weight: 600;
}

.ws-missing-desc {
  margin: 0 0 8px;
  font-size: 13.5px;
  line-height: 1.7;
  color: var(--text-dim);
}

.ws-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  padding: 10px 16px;
  border-bottom: 1px solid var(--border);
  background: rgba(11, 13, 18, 0.75);
  backdrop-filter: blur(8px);
  flex-wrap: wrap;
}

.ws-top-left {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
  flex: 1;
}

.ws-name {
  font-size: 15px;
  font-weight: 600;
  max-width: 320px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ws-ver-badge {
  flex: none;
}

.ws-building {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  flex: none;
}

.ws-top-right {
  display: flex;
  align-items: center;
  gap: 8px;
  flex: none;
}

.ws-page-error {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 8px 16px;
  border-bottom: 1px solid rgba(248, 113, 113, 0.3);
  background: rgba(248, 113, 113, 0.1);
  font-size: 13px;
}

.ws-main {
  flex: 1;
  min-height: 0;
  display: flex;
  gap: 12px;
  padding: 12px 16px 16px;
}

.ws-chat {
  flex: 0 0 400px;
  min-width: 320px;
  min-height: 0;
}

.ws-right {
  flex: 1;
  min-width: 0;
  min-height: 0;
  display: flex;
  gap: 12px;
}

.ws-pane {
  flex: 1;
  min-width: 0;
  min-height: 0;
  display: flex;
  flex-direction: column;
}

.ws-preview {
  flex: 1;
  min-height: 0;
}

.ws-toast {
  position: fixed;
  left: 50%;
  bottom: 26px;
  transform: translateX(-50%);
  background: rgba(20, 24, 34, 0.96);
  border: 1px solid var(--border-strong);
  color: var(--text);
  padding: 9px 16px;
  border-radius: 10px;
  font-size: 13px;
  box-shadow: var(--shadow);
  z-index: 60;
  max-width: 72vw;
  text-align: center;
}

.ws-toast.error {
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

@media (max-width: 1080px) {
  .ws-main {
    flex-direction: column;
    overflow-y: auto;
  }

  .ws-chat {
    flex: none;
    height: 480px;
    min-width: 0;
  }

  .ws-right {
    flex: none;
    flex-direction: column;
  }

  .ws-pane {
    flex: none;
  }

  .ws-preview {
    min-height: 460px;
  }

  .ws-right :deep(.version-list) {
    width: auto;
    height: auto;
    max-height: 420px;
  }
}
</style>
