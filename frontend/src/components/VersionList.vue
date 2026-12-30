<template>
  <aside class="version-list">
    <div class="vl-head">
      <div class="vl-title">历史版本</div>
      <div class="muted vl-count">{{ versions.length }} 个版本</div>
    </div>
    <div class="vl-body">
      <div v-if="!versions.length" class="vl-empty">
        尚无成功构建的版本。每次构建成功都会生成一个可回滚的版本快照。
      </div>
      <div
        v-for="v in versions"
        :key="v.id"
        class="vl-item"
        :class="{ active: v.id === selectedVersionId }"
      >
        <div class="vl-item-head">
          <span class="vl-item-name">{{ v.name || `版本 ${v.seq}` }}</span>
          <span v-if="v.id === currentVersionId" class="badge badge-accent">当前</span>
        </div>
        <p v-if="v.summary" class="vl-summary">{{ v.summary }}</p>
        <div class="vl-meta">
          <span v-if="v.model" class="mono">{{ v.model }}</span>
          <span>{{ formatTime(v.createdAt) }}</span>
        </div>
        <div class="vl-item-foot">
          <span class="badge" :class="v.artifactAvailable === false ? 'badge-neutral' : 'badge-success'">
            {{ v.artifactAvailable === false ? '产物已清理' : '产物可用' }}
          </span>
          <span v-if="v.id === selectedVersionId" class="vl-viewing">预览中</span>
          <div class="vl-btns">
            <button class="btn btn-sm btn-ghost" type="button" @click="$emit('select', v)">查看</button>
            <button
              class="btn btn-sm"
              type="button"
              :disabled="rollbackBusyId === v.id || !!rollbackBusyId"
              @click="confirmRollback(v)"
            >
              <span v-if="rollbackBusyId === v.id" class="spinner"></span>
              {{ rollbackBusyId === v.id ? '回滚中…' : '回滚' }}
            </button>
          </div>
        </div>
      </div>
    </div>
  </aside>
</template>

<script setup>
import { formatTime } from '../utils/format'

const props = defineProps({
  versions: { type: Array, default: () => [] },
  currentVersionId: { type: String, default: null },
  selectedVersionId: { type: String, default: null },
  rollbackBusyId: { type: String, default: '' },
})

const emit = defineEmits(['select', 'rollback'])

function confirmRollback(version) {
  if (props.rollbackBusyId) return
  const ok = window.confirm(
    `确定回滚到「${version.name || `版本 ${version.seq}`}」吗？\n将以该版本的文件快照覆盖当前工作文件树并发起新的构建，成功后生成递增的新版本，历史版本不会被删除。`
  )
  if (ok) {
    emit('rollback', version)
  }
}
</script>

<style scoped>
.version-list {
  width: 280px;
  flex: none;
  height: 100%;
  display: flex;
  flex-direction: column;
  background: var(--panel);
  border: 1px solid var(--border);
  border-radius: 14px;
  overflow: hidden;
}

.vl-head {
  padding: 12px 14px;
  border-bottom: 1px solid var(--border);
  display: flex;
  align-items: baseline;
  justify-content: space-between;
}

.vl-title {
  font-weight: 600;
}

.vl-count {
  font-size: 12px;
}

.vl-body {
  flex: 1;
  overflow: auto;
  padding: 10px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.vl-empty {
  color: var(--text-dim);
  font-size: 12.5px;
  padding: 14px 6px;
  line-height: 1.6;
}

.vl-item {
  border: 1px solid var(--border);
  background: var(--bg-soft);
  border-radius: 10px;
  padding: 10px 11px;
  transition: border-color 0.16s ease;
}

.vl-item.active {
  border-color: var(--accent-2);
  box-shadow: 0 0 0 1px rgba(34, 211, 238, 0.25) inset;
}

.vl-item-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.vl-item-name {
  font-weight: 600;
}

.vl-summary {
  margin: 6px 0 0;
  font-size: 12.5px;
  color: var(--text-dim);
  word-break: break-word;
}

.vl-meta {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
  font-size: 11.5px;
  color: var(--muted);
  margin-top: 6px;
}

.vl-item-foot {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  margin-top: 8px;
}

.vl-viewing {
  font-size: 11.5px;
  color: var(--accent-2);
}

.vl-btns {
  margin-left: auto;
  display: flex;
  gap: 6px;
}
</style>
