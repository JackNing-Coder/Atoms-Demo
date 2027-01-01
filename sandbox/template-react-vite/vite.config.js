import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

// 固定模板配置：base './' 保证在 /preview/{projectId}/{versionId}/ 与 /p/{slug}/ 子路径下资源可加载；
// cacheDir 指向 /tmp，配合沙箱容器只读根文件系统与挂载的只读 node_modules；
// chunkSizeWarningLimit 调大：antd 体积易触发 chunk 体积警告，污染构建日志与失败摘要提取。
export default defineConfig({
  base: './',
  plugins: [react()],
  cacheDir: '/tmp/vite-cache',
  build: {
    outDir: 'dist',
    emptyOutDir: true,
    chunkSizeWarningLimit: 2000
  }
})
