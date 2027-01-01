<template>
  <main class="app">
    <h1>{{ title }}</h1>
    <p>{{ subtitle }}</p>
  </main>
</template>

<script setup>
import { ref } from 'vue'

const title = ref('Atoms Demo')
const subtitle = ref('通过对话描述你的想法，生成可运行、可预览的应用。')
</script>
