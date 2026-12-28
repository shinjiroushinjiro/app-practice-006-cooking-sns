import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

export default defineConfig({
  plugins: [react()],
  server: {
    // このパソコンからだけ開けるようにする。ポートは変えない
    host: '127.0.0.1',
    port: 5173,
    strictPort: true,
    // /api で始まる呼び出しは、API（8080）へ中継する
    proxy: { '/api': 'http://127.0.0.1:8080' },
  },
})
