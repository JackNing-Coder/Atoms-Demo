import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

// 控制台前端：构建产物输出 dist，由 Nginx 80 端口托管；/api 经 Nginx 反代到 Gateway。
// 本地开发时通过代理转发 /api 到 gateway（默认 8080）。
export default defineConfig({
  plugins: [vue()],
  server: {
    port: 5173,
    proxy: {
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: true,
      },
    },
  },
  build: {
    outDir: 'dist',
    emptyOutDir: true,
    chunkSizeWarningLimit: 4096,
    rollupOptions: {
      output: {
        manualChunks: {
          monaco: ['monaco-editor'],
        },
      },
    },
  },
})
