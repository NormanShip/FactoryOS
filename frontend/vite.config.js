import { defineConfig } from 'vite'
import { fileURLToPath } from 'node:url'

const root = fileURLToPath(new URL('.', import.meta.url))
export default defineConfig({
  root, base: './',
  server: {
    host: '127.0.0.1', cors: false,
    proxy: { '^/commands$': 'http://127.0.0.1:8080' }
  },
  build: {
    outDir: '../target/ui', emptyOutDir: true,
    rollupOptions: { input: [root + 'worksheet.html', root + 'terminal.html'] }
  }
})
