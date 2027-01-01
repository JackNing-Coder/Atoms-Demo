<template>
  <div class="preview-pane">
    <div class="pp-toolbar">
      <div class="pp-tabs">
        <button
          v-for="tab in tabs"
          :key="tab.key"
          type="button"
          class="pp-tab"
          :class="{ active: activeTab === tab.key }"
          @click="$emit('update:activeTab', tab.key)"
        >
          {{ tab.label }}
        </button>
      </div>
      <div class="pp-info">
        <template v-if="version">
          <span class="badge badge-accent">{{ version.name || `版本 ${version.seq}` }}</span>
          <span v-if="activeTab === 'preview'" class="muted pp-url mono">{{ previewSrc }}</span>
          <button
            v-if="activeTab === 'preview' && version.artifactAvailable !== false"
            class="btn btn-sm btn-ghost pp-copy"
            type="button"
            :title="copyState === 'failed' ? '复制失败，请手动选择链接复制' : '复制预览链接'"
            @click="copyPreviewUrl"
          >
            {{ copyLabel }}
          </button>
          <button
            v-if="activeTab === 'preview' && version.artifactAvailable !== false"
            class="btn btn-sm btn-ghost pp-refresh"
            type="button"
            title="重新加载预览"
            @click="reloadKey++"
          >
            ⟳ 刷新
          </button>
        </template>
        <button
          v-if="activeTab === 'log'"
          class="btn btn-sm btn-ghost"
          type="button"
          :disabled="logLoading"
          @click="$emit('refresh-log')"
        >
          ⟳ 刷新日志
        </button>
      </div>
    </div>

    <div class="pp-body">
      <!-- 预览视图 -->
      <template v-if="activeTab === 'preview'">
        <div v-if="!version" class="pp-empty">
          <div class="pp-empty-icon">◈</div>
          <div class="pp-empty-title">还没有可预览的版本</div>
          <p class="pp-empty-desc">
            在左侧描述你想做的应用（例如"做一个待办事项应用"），系统会生成代码并在沙箱中构建，成功后自动在此展示预览。
          </p>
        </div>
        <div v-else-if="version.artifactAvailable === false" class="pp-empty">
          <div class="pp-empty-icon">◌</div>
          <div class="pp-empty-title">{{ version.name || `版本 ${version.seq}` }} 的产物不可用</div>
          <p class="pp-empty-desc">
            该版本的静态产物已被清理（默认仅保留最近 5 个版本的产物）或构建失败。你仍可在"代码"视图中查看该版本源码，或对该版本执行回滚重新构建。
          </p>
        </div>
        <iframe
          v-else
          :key="`${version.id}-${reloadKey}`"
          class="pp-iframe"
          :src="previewSrc"
          sandbox="allow-scripts allow-same-origin allow-forms"
          allow="clipboard-read; clipboard-write"
          title="应用预览"
        ></iframe>
      </template>

      <!-- 代码视图 -->
      <CodeView
        v-else-if="activeTab === 'code'"
        :files="files"
        :loading="filesLoading"
      />

      <!-- 构建日志视图 -->
      <div v-else class="pp-log">
        <div v-if="logLoading" class="pp-log-state">
          <span class="spinner"></span> 正在加载构建日志…
        </div>
        <div v-else-if="!logView" class="pp-log-state">
          暂无构建日志。完成一次构建后可在此查看完整输出。
        </div>
        <template v-else>
          <div class="pp-log-meta">
            <span class="badge" :class="logBadgeClass(logView.status)">
              {{ BUILD_STATUS_LABELS[logView.status] || logView.status || '未知状态' }}
            </span>
            <span class="muted mono pp-log-id">任务 {{ logView.id }}</span>
            <span v-if="logView.errorSummary" class="pp-log-err">{{ logView.errorSummary }}</span>
          </div>
          <pre class="pp-log-pre mono">{{ logView.log || '（暂无日志输出）' }}</pre>
        </template>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import CodeView from './CodeView.vue'
import { BUILD_STATUS_LABELS, copyText, previewUrl } from '../utils/format'

const props = defineProps({
  projectId: { type: String, required: true },
  version: { type: Object, default: null },
  activeTab: { type: String, default: 'preview' },
  files: { type: Array, default: () => [] },
  filesLoading: { type: Boolean, default: false },
  logView: { type: Object, default: null },
  logLoading: { type: Boolean, default: false },
})

defineEmits(['update:activeTab', 'refresh-log'])

const tabs = [
  { key: 'preview', label: '预览' },
  { key: 'code', label: '代码' },
  { key: 'log', label: '日志' },
]

const reloadKey = ref(0)
const copyState = ref('idle')
let copyTimer = null

const previewSrc = computed(() => {
  if (!props.version) return ''
  return previewUrl(props.projectId, props.version.id)
})

const copyLabel = computed(() => {
  if (copyState.value === 'copied') return '已复制'
  if (copyState.value === 'failed') return '复制失败'
  return '复制链接'
})

async function copyPreviewUrl() {
  const ok = await copyText(previewSrc.value)
  copyState.value = ok ? 'copied' : 'failed'
  if (copyTimer) clearTimeout(copyTimer)
  copyTimer = setTimeout(() => {
    copyState.value = 'idle'
    copyTimer = null
  }, 1600)
}

onBeforeUnmount(() => {
  if (copyTimer) clearTimeout(copyTimer)
})

watch(
  () => props.version && props.version.id,
  () => {
    reloadKey.value = 0
    copyState.value = 'idle'
  }
)

function logBadgeClass(status) {
  if (status === 'FAILED' || status === 'CANCELLED') return 'badge-danger'
  if (status === 'BUILT') return 'badge-success'
  if (status === 'BUILDING' || status === 'QUEUED') return 'badge-warn'
  return 'badge-neutral'
}
</script>

<style scoped>
.preview-pane {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  background: var(--panel);
  border: 1px solid var(--border);
  border-radius: 14px;
  overflow: hidden;
}

.pp-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 8px 12px;
  border-bottom: 1px solid var(--border);
  background: rgba(15, 18, 26, 0.85);
  flex-wrap: wrap;
}

.pp-tabs {
  display: inline-flex;
  background: #0d1016;
  border: 1px solid var(--border);
  border-radius: 9px;
  padding: 3px;
  gap: 2px;
}

.pp-tab {
  border: none;
  background: transparent;
  color: var(--text-dim);
  padding: 5px 14px;
  border-radius: 6px;
  font-size: 13px;
  font-weight: 500;
  transition: all 0.15s ease;
}

.pp-tab:hover {
  color: var(--text);
}

.pp-tab.active {
  background: var(--accent-soft);
  color: #c7c0ff;
}

.pp-info {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 10px;
  flex: 1 1 240px;
  min-width: 0;
}

.pp-info .badge,
.pp-info .btn {
  flex-shrink: 0;
}

.pp-url {
  font-size: 12px;
  line-height: 1.45;
  min-width: 0;
  white-space: normal;
  overflow-wrap: anywhere;
  word-break: break-all;
}

.pp-body {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}

.pp-iframe {
  flex: 1;
  width: 100%;
  border: none;
  background: #fff;
  min-height: 360px;
}

.pp-empty {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  text-align: center;
  padding: 30px;
  gap: 8px;
}

.pp-empty-icon {
  font-size: 34px;
  color: var(--accent);
  opacity: 0.8;
}

.pp-empty-title {
  font-size: 16px;
  font-weight: 600;
}

.pp-empty-desc {
  max-width: 420px;
  color: var(--text-dim);
  margin: 0;
  font-size: 13px;
}

.pp-log {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  padding: 12px 14px;
}

.pp-log-state {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  color: var(--text-dim);
}

.pp-log-meta {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 10px;
  flex-wrap: wrap;
}

.pp-log-id {
  font-size: 12px;
  color: var(--muted);
}

.pp-log-err {
  color: #fca5a5;
  font-size: 12.5px;
}

.pp-log-pre {
  flex: 1;
  margin: 0;
  padding: 12px;
  background: #0a0c11;
  border: 1px solid var(--border);
  border-radius: 10px;
  overflow: auto;
  font-size: 12px;
  line-height: 1.55;
  color: #cbd5e1;
  white-space: pre-wrap;
  word-break: break-all;
}
</style>
