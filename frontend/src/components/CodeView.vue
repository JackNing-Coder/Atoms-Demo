<template>
  <div class="code-view">
    <div v-if="loading" class="cv-state">
      <span class="spinner"></span> 正在加载文件树…
    </div>
    <div v-else-if="!files || !files.length" class="cv-state">
      当前版本暂无文件
    </div>
    <template v-else>
      <aside class="cv-tree">
        <div class="cv-tree-head">文件树（{{ files.length }}）</div>
        <div class="cv-tree-list">
          <button
            v-for="file in sortedFiles"
            :key="file.path"
            type="button"
            class="cv-file"
            :class="{ active: file.path === selectedPath }"
            :title="file.path"
            @click="selectedPath = file.path"
          >
            <span class="cv-file-icon">{{ iconOf(file.path) }}</span>
            <span class="cv-file-path">{{ file.path }}</span>
          </button>
        </div>
      </aside>
      <section class="cv-editor-wrap">
        <div class="cv-editor-head">
          <span class="mono">{{ selectedPath || '—' }}</span>
          <span class="muted cv-lines">{{ lineCount }} 行</span>
        </div>
        <div ref="editorEl" class="cv-editor"></div>
      </section>
    </template>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import * as monaco from 'monaco-editor'
import editorWorker from 'monaco-editor/esm/vs/editor/editor.worker?worker'
import jsonWorker from 'monaco-editor/esm/vs/language/json/json.worker?worker'
import cssWorker from 'monaco-editor/esm/vs/language/css/css.worker?worker'
import htmlWorker from 'monaco-editor/esm/vs/language/html/html.worker?worker'
import tsWorker from 'monaco-editor/esm/vs/language/typescript/ts.worker?worker'

// Monaco Web Worker 配置（Vite 以 ?worker 方式打包）
self.MonacoEnvironment = {
  getWorker(_, label) {
    if (label === 'json') return new jsonWorker()
    if (label === 'css' || label === 'scss' || label === 'less') return new cssWorker()
    if (label === 'html' || label === 'handlebars' || label === 'razor') return new htmlWorker()
    if (label === 'typescript' || label === 'javascript') return new tsWorker()
    return new editorWorker()
  },
}

const props = defineProps({
  files: { type: Array, default: () => [] },
  loading: { type: Boolean, default: false },
})

const selectedPath = ref('')
const editorEl = ref(null)
let editor = null
let model = null

const sortedFiles = computed(() => {
  const list = [...(props.files || [])]
  list.sort((a, b) => a.path.localeCompare(b.path))
  return list
})

const currentFile = computed(() => {
  const list = props.files || []
  return list.find((f) => f.path === selectedPath.value) || list[0] || null
})

const lineCount = computed(() => {
  const content = currentFile.value?.content || ''
  return content ? content.split('\n').length : 0
})

function languageOf(path) {
  const lower = String(path || '').toLowerCase()
  if (lower.endsWith('.vue') || lower.endsWith('.html')) return 'html'
  if (lower.endsWith('.js') || lower.endsWith('.mjs')) return 'javascript'
  if (lower.endsWith('.css')) return 'css'
  if (lower.endsWith('.json')) return 'json'
  if (lower.endsWith('.svg')) return 'xml'
  return 'plaintext'
}

function iconOf(path) {
  const lower = String(path || '').toLowerCase()
  if (lower.endsWith('.vue')) return 'V'
  if (lower.endsWith('.js')) return 'JS'
  if (lower.endsWith('.css')) return '#'
  if (lower.endsWith('.json')) return '{}'
  if (lower.endsWith('.html')) return '<>'
  if (lower.endsWith('.svg')) return 'SVG'
  return '·'
}

function syncEditor() {
  if (!model) return
  const file = currentFile.value
  if (!file) {
    model.setValue('')
    monaco.editor.setModelLanguage(model, 'plaintext')
    return
  }
  const lang = languageOf(file.path)
  if (model.getLanguageId() !== lang) {
    monaco.editor.setModelLanguage(model, lang)
  }
  if (model.getValue() !== (file.content || '')) {
    model.setValue(file.content || '')
  }
  editor?.layout()
}

function initEditor() {
  if (editor || !editorEl.value) return
  model = monaco.editor.createModel('', 'plaintext')
  editor = monaco.editor.create(editorEl.value, {
    model,
    theme: 'vs-dark',
    readOnly: true,
    automaticLayout: true,
    minimap: { enabled: false },
    fontSize: 13,
    lineHeight: 20,
    scrollBeyondLastLine: false,
    smoothScrolling: true,
    padding: { top: 10 },
    renderWhitespace: 'none',
    fontFamily: "'JetBrains Mono', Consolas, 'Courier New', monospace",
  })
  syncEditor()
}

function disposeEditor() {
  editor?.dispose()
  model?.dispose()
  editor = null
  model = null
}

// 首次切换代码视图时文件仍在加载（loading 态不渲染 .cv-editor），
// 需等编辑容器真正挂载后再创建 Monaco 实例
watch(editorEl, (el) => {
  if (el) {
    initEditor()
  } else {
    disposeEditor()
  }
})

onMounted(() => {
  // 首次渲染时若文件已就绪则默认选中第一个
  if (!selectedPath.value && props.files?.length) {
    selectedPath.value = [...props.files].sort((a, b) => a.path.localeCompare(b.path))[0].path
  }
  initEditor()
})

watch(
  () => props.files,
  (files) => {
    if (!files || !files.length) {
      selectedPath.value = ''
      syncEditor()
      return
    }
    if (!files.some((f) => f.path === selectedPath.value)) {
      selectedPath.value = [...files].sort((a, b) => a.path.localeCompare(b.path))[0].path
    }
    syncEditor()
  }
)

watch(selectedPath, () => {
  syncEditor()
})

onBeforeUnmount(() => {
  disposeEditor()
})
</script>

<style scoped>
.code-view {
  display: flex;
  height: 100%;
  min-height: 0;
  background: #0e1117;
}

.cv-state {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  color: var(--text-dim);
}

.cv-tree {
  width: 220px;
  flex: none;
  border-right: 1px solid var(--border);
  background: #0b0e14;
  display: flex;
  flex-direction: column;
  min-height: 0;
}

.cv-tree-head {
  padding: 10px 12px;
  font-size: 12px;
  color: var(--muted);
  border-bottom: 1px solid var(--border);
  letter-spacing: 0.04em;
}

.cv-tree-list {
  flex: 1;
  overflow: auto;
  padding: 6px;
}

.cv-file {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 6px 8px;
  border: none;
  background: transparent;
  color: var(--text-dim);
  border-radius: 6px;
  text-align: left;
  font-size: 12.5px;
  overflow: hidden;
}

.cv-file:hover {
  background: rgba(255, 255, 255, 0.05);
  color: var(--text);
}

.cv-file.active {
  background: var(--accent-soft);
  color: #c7c0ff;
}

.cv-file-icon {
  flex: none;
  width: 22px;
  font-size: 10px;
  font-family: var(--mono);
  color: var(--muted);
  text-align: center;
}

.cv-file-path {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  direction: rtl;
  text-align: left;
}

.cv-editor-wrap {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  min-height: 0;
}

.cv-editor-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 8px 12px;
  font-size: 12.5px;
  border-bottom: 1px solid var(--border);
  background: #0f1219;
  color: var(--text-dim);
}

.cv-lines {
  font-size: 12px;
}

.cv-editor {
  flex: 1;
  min-height: 240px;
}
</style>
