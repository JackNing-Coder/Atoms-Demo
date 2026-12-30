<template>
  <button class="version-card" :class="{ active }" type="button" @click="$emit('select', version)">
    <div class="vc-head">
      <span class="vc-title">
        <span class="vc-dot"></span>
        {{ version.name || `版本 ${version.seq}` }}
      </span>
      <span class="badge" :class="version.artifactAvailable === false ? 'badge-neutral' : 'badge-success'">
        {{ version.artifactAvailable === false ? '产物已清理' : '可预览' }}
      </span>
    </div>
    <p v-if="version.summary" class="vc-summary">{{ version.summary }}</p>
    <div class="vc-meta">
      <span v-if="version.model" class="mono">{{ version.model }}</span>
      <span>{{ formatTime(version.createdAt) }}</span>
      <span v-if="active" class="vc-active-tip">正在预览</span>
    </div>
  </button>
</template>

<script setup>
import { formatTime } from '../utils/format'

defineProps({
  version: { type: Object, required: true },
  active: { type: Boolean, default: false },
})

defineEmits(['select'])
</script>

<style scoped>
.version-card {
  display: block;
  width: 100%;
  text-align: left;
  padding: 12px 14px;
  border-radius: 12px;
  border: 1px solid var(--border-strong);
  background: linear-gradient(180deg, rgba(124, 108, 255, 0.08), rgba(20, 24, 34, 0.9));
  color: var(--text);
  transition: all 0.18s ease;
  margin-top: 10px;
}

.version-card:hover {
  border-color: var(--accent);
  transform: translateY(-1px);
  box-shadow: 0 10px 26px rgba(0, 0, 0, 0.35);
}

.version-card.active {
  border-color: var(--accent-2);
  box-shadow: 0 0 0 1px rgba(34, 211, 238, 0.35) inset;
}

.vc-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.vc-title {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  font-weight: 600;
}

.vc-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: linear-gradient(135deg, var(--accent), var(--accent-2));
}

.vc-summary {
  margin: 8px 0 0;
  color: var(--text-dim);
  font-size: 13px;
  word-break: break-word;
}

.vc-meta {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 8px;
  font-size: 12px;
  color: var(--muted);
}

.vc-active-tip {
  margin-left: auto;
  color: var(--accent-2);
}
</style>
