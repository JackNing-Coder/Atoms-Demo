import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

// 固定模板配置：base './' 保证在 /preview/{projectId}/{versionId}/ 与 /p/{slug}/ 子路径下资源可加载；
// cacheDir 指向 /tmp，配合沙箱容器只读根文件系统与挂载的只读 node_modules。
export default defineConfig({
  base: './',
  plugins: [vue()],
  cacheDir: '/tmp/vite-cache',
  build: {
    outDir: 'dist',
    emptyOutDir: true
  }
})
