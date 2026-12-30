<template>
  <div class="issue-report">
    <div class="ir-head">
      <div class="ir-title">
        <span class="ir-icon">!</span>
        <div>
          <div class="ir-heading">Issue Report · 构建失败</div>
          <div class="ir-summary">{{ issue.summary || '构建未通过，请查看日志或使用 AI 修复' }}</div>
        </div>
      </div>
      <div class="ir-actions">
        <button class="btn btn-sm btn-ghost" type="button" @click="toggleLog">
          {{ expanded ? '收起日志' : '展开错误日志' }}
        </button>
        <button
          v-if="logView && logView.status === 'FAILED'"
          class="btn btn-sm"
          type="button"
          :disabled="retrying"
          @click="$emit('retry')"
        >
          <span v-if="retrying" class="spinner"></span>
          重试构建
        </button>
        <button
          class="btn btn-sm btn-primary"
          type="button"
          :disabled="repairing || limitReached"
          @click="$emit('repair')"
        >
          <span v-if="repairing" class="spinner"></span>
          {{ repairing ? 'AI 修复中…' : 'AI 修复' }}
        </button>
      </div>
    </div>

    <div v-if="repairMessage" class="ir-note" :class="{ error: repairFailed }">
      {{ repairMessage }}
    </div>
    <div v-if="limitReached && !repairMessage" class="ir-note error">
      已达到 AI 修复次数上限，请在左侧对话中补充说明问题后继续修改。
    </div>

    <div v-if="expanded" class="ir-log">
      <div v-if="logLoading" class="ir-log-loading">
        <span class="spinner"></span> 正在加载构建日志…
      </div>
      <template v-else-if="logView">
        <div class="ir-log-meta">
          <span class="badge" :class="statusClass(logView.status)">{{ statusLabel(logView.status) }}</span>
          <span v-if="logView.errorSummary" class="ir-log-err">{{ logView.errorSummary }}</span>
        </div>
        <pre class="ir-log-pre mono">{{ logView.log || '（暂无日志）' }}</pre>
      </template>
      <div v-else class="ir-log-loading">暂无日志，点击"展开错误日志"重新加载。</div>
    </div>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import { BUILD_STATUS_LABELS } from '../utils/format'

const props = defineProps({
  issue: { type: Object, required: true },
  logView: { type: Object, default: null },
  logLoading: { type: Boolean, default: false },
  repairing: { type: Boolean, default: false },
  retrying: { type: Boolean, default: false },
  repairMessage: { type: String, default: '' },
  repairFailed: { type: Boolean, default: false },
  limitReached: { type: Boolean, default: false },
})

const emit = defineEmits(['repair', 'retry', 'load-log'])

const expanded = ref(false)

function toggleLog() {
  expanded.value = !expanded.value
  if (expanded.value) {
    emit('load-log')
  }
}

function statusLabel(status) {
  return BUILD_STATUS_LABELS[status] || status || '未知'
}

function statusClass(status) {
  if (status === 'FAILED' || status === 'CANCELLED') return 'badge-danger'
  if (status === 'BUILT') return 'badge-success'
  if (status === 'BUILDING' || status === 'QUEUED') return 'badge-warn'
  return 'badge-neutral'
}
</script>

<style scoped>
.issue-report {
  border: 1px solid rgba(248, 113, 113, 0.35);
  background: linear-gradient(180deg, rgba(248, 113, 113, 0.12), rgba(20, 24, 34, 0.92));
  border-radius: 12px;
  padding: 13px 15px;
  margin-bottom: 12px;
}

.ir-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.ir-title {
  display: flex;
  gap: 10px;
  min-width: 220px;
  flex: 1;
}

.ir-icon {
  width: 22px;
  height: 22px;
  flex: none;
  border-radius: 50%;
  background: var(--danger);
  color: #1b0505;
  font-weight: 800;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  margin-top: 1px;
}

.ir-heading {
  font-weight: 600;
  color: #fecaca;
}

.ir-summary {
  color: var(--text-dim);
  font-size: 13px;
  margin-top: 3px;
  word-break: break-word;
}

.ir-actions {
  display: flex;
  gap: 8px;
  align-items: center;
  flex-wrap: wrap;
}

.ir-note {
  margin-top: 10px;
  font-size: 12.5px;
  padding: 7px 10px;
  border-radius: 8px;
  background: rgba(52, 211, 153, 0.12);
  color: #6ee7b7;
}

.ir-note.error {
  background: rgba(248, 113, 113, 0.14);
  color: #fca5a5;
}

.ir-log {
  margin-top: 12px;
  border-top: 1px solid rgba(248, 113, 113, 0.22);
  padding-top: 10px;
}

.ir-log-loading {
  color: var(--text-dim);
  font-size: 12.5px;
  display: flex;
  align-items: center;
  gap: 8px;
}

.ir-log-meta {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 8px;
  flex-wrap: wrap;
}

.ir-log-err {
  color: #fca5a5;
  font-size: 12.5px;
}

.ir-log-pre {
  margin: 0;
  padding: 10px 12px;
  max-height: 240px;
  overflow: auto;
  background: #0a0c11;
  border: 1px solid var(--border);
  border-radius: 8px;
  font-size: 12px;
  line-height: 1.5;
  color: #cbd5e1;
  white-space: pre-wrap;
  word-break: break-all;
}
</style>
