import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { fileURLToPath } from 'node:url'

const root = fileURLToPath(new URL('.', import.meta.url))
export default defineConfig(({ mode }) => {
  const tour = mode === 'tour'
  return {
    root, base: './', plugins: [vue()],
    server: {
      host: '127.0.0.1', cors: false,
      proxy: { '^/(commands|workbench|history)(\\?|$)': 'http://127.0.0.1:8080' }
    },
    build: {
      outDir: tour ? '../book/.vitepress/dist/workshop' : '../target/ui', emptyOutDir: true,
      rollupOptions: {
        input: ['index', 'worksheet', ...(tour ? [] : ['terminal'])].map(page => root + page + '.html')
      }
    }
  }
})
