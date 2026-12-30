<template>
  <div v-if="modelValue" class="modal-mask" @click.self="close">
    <div class="modal publish-modal">
      <h3 class="modal-title">发布与分享</h3>
      <p class="modal-desc">
        将项目当前成功构建的版本发布到公开链接（无需匿名 Token 即可访问），重新发布会复用同一链接并替换内容。
      </p>

      <div v-if="loading" class="pd-loading">
        <span class="spinner"></span> 正在加载发布状态…
      </div>
      <template v-else>
        <div class="pd-status">
          <span class="badge" :class="active ? 'badge-success' : 'badge-neutral'">
            {{ active ? '已发布' : view && view.published ? '已下线' : '未发布' }}
          </span>
          <span v-if="active && view.versionId" class="muted pd-meta">
            发布版本 ID：<span class="mono">{{ shortId(view.versionId) }}</span>
          </span>
        </div>

        <div v-if="active && fullUrl" class="pd-url">
          <input ref="urlInput" class="input mono pd-url-input" :value="fullUrl" readonly @focus="selectUrl" />
          <button class="btn btn-sm" type="button" @click="copy">{{ copied ? '已复制' : '复制链接' }}</button>
        </div>
        <div v-if="copyFallback" class="pd-hint">
          当前环境无法自动写入剪贴板，已选中链接文本框，请按 Ctrl+C（或 ⌘+C）手动复制。
        </div>
        <div v-if="active" class="pd-hint">
          外链固定指向 18081 端口（与工作台跨源隔离）。公网需在安全组放行 18081。
        </div>
        <div v-if="active" class="pd-dates muted">
          首次发布：{{ formatTime(view.publishedAt) }} · 最近更新：{{ formatTime(view.updatedAt) }}
        </div>

        <div v-if="!active && !hasVersion" class="pd-hint warn">
          项目尚无成功构建的版本，请先在左侧对话生成并等待构建成功后再发布。
        </div>

        <div v-if="errorMessage" class="err-text pd-err">{{ errorMessage }}</div>

        <div class="modal-actions">
          <button class="btn btn-ghost" type="button" @click="close">关闭</button>
          <button
            v-if="active"
            class="btn btn-danger"
            type="button"
            :disabled="busy"
            @click="unpublish"
          >
            <span v-if="busy" class="spinner"></span>
            取消发布
          </button>
          <button
            class="btn btn-primary"
            type="button"
            :disabled="busy || !hasVersion"
            @click="publish"
          >
            <span v-if="busy" class="spinner"></span>
            {{ active ? '更新发布到当前版本' : '一键发布' }}
          </button>
        </div>
      </template>
    </div>
  </div>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { getPublish, publishProject, unpublishProject } from '../api/projects'
import { copyText, formatTime, publishedUrl } from '../utils/format'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  projectId: { type: String, required: true },
  hasVersion: { type: Boolean, default: false },
})

const emit = defineEmits(['update:modelValue', 'changed'])

const view = ref(null)
const loading = ref(false)
const busy = ref(false)
const errorMessage = ref('')
const copied = ref(false)
const copyFallback = ref(false)
const urlInput = ref(null)

const active = computed(() => !!(view.value && view.value.published && view.value.active))
const fullUrl = computed(() => (view.value && view.value.url ? publishedUrl(view.value.url) : ''))

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      errorMessage.value = ''
      copied.value = false
      copyFallback.value = false
      loadStatus()
    }
  }
)

async function loadStatus() {
  loading.value = true
  try {
    view.value = await getPublish(props.projectId)
  } catch (e) {
    errorMessage.value = e.message || '加载发布状态失败'
  } finally {
    loading.value = false
  }
}

async function publish() {
  busy.value = true
  errorMessage.value = ''
  try {
    view.value = await publishProject(props.projectId)
    copied.value = false
    copyFallback.value = false
    emit('changed')
  } catch (e) {
    errorMessage.value = e.message || '发布失败'
  } finally {
    busy.value = false
  }
}

async function unpublish() {
  busy.value = true
  errorMessage.value = ''
  try {
    view.value = await unpublishProject(props.projectId)
    copied.value = false
    copyFallback.value = false
    emit('changed')
  } catch (e) {
    errorMessage.value = e.message || '取消发布失败'
  } finally {
    busy.value = false
  }
}

function selectUrl() {
  if (urlInput.value) {
    urlInput.value.select()
  }
}

async function copy() {
  const ok = await copyText(fullUrl.value)
  copied.value = ok
  copyFallback.value = !ok
  if (!ok) {
    selectUrl()
  }
}

function close() {
  emit('update:modelValue', false)
}

function shortId(id) {
  return id ? String(id).slice(0, 8) : ''
}
</script>

<style scoped>
.publish-modal {
  width: min(560px, 100%);
}

.pd-loading {
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--text-dim);
  padding: 10px 0;
}

.pd-status {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 12px;
}

.pd-meta {
  font-size: 12.5px;
}

.pd-url {
  display: flex;
  gap: 8px;
  margin-bottom: 8px;
}

.pd-url-input {
  font-size: 12.5px;
}

.pd-hint {
  font-size: 12.5px;
  color: var(--text-dim);
  margin-top: 6px;
}

.pd-hint.warn {
  padding: 9px 11px;
  border-radius: 8px;
  background: var(--warn-soft);
  color: #fcd34d;
  margin-top: 12px;
}

.pd-dates {
  font-size: 12px;
  margin-top: 8px;
}

.pd-err {
  margin-top: 10px;
}
</style>
