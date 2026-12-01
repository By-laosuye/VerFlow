import { fileURLToPath, URL } from 'node:url'
import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

/**
 * Vite 开发配置。
 *
 * @author laosuye
 */
export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  server: {
    port: 8008,
    proxy: {
      '/verflow': {
        target: 'http://127.0.0.1:8099',
        changeOrigin: true,
      },
    },
  },
})
