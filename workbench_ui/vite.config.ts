import { fileURLToPath, URL } from 'node:url'
import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url))
    }
  },
  server: {
    host: '0.0.0.0',
    port: 5173,
    proxy: {
      '/stage2-materials': {
        target: 'http://127.0.0.1:8081',
        changeOrigin: true
      },
      '/api': {
        target: 'http://127.0.0.1:8081',
        changeOrigin: true,
        proxyTimeout: 65 * 60 * 1000,
        timeout: 65 * 60 * 1000
      },
      '/data': {
        target: 'http://127.0.0.1:8081',
        changeOrigin: true
      },
      '/rag-assets': {
        target: 'http://127.0.0.1:8081',
        changeOrigin: true
      }
    }
  }
})
