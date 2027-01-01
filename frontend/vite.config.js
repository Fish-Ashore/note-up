import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

const target = process.env.VITE_PROXY_TARGET || 'http://localhost:8080'

// 开发 / 预览代理等价于同源部署：移除浏览器带来的 Origin 请求头，
// 防止 Vite 因端口被占用自动切换（如 5174）时被后端 CORS 白名单拦截而返回 403。
function apiProxy() {
  return {
    target,
    changeOrigin: true,
    configure(proxy) {
      proxy.on('proxyReq', (proxyReq) => {
        proxyReq.removeHeader('origin')
      })
    }
  }
}

export default defineConfig({
  plugins: [vue()],
  server: {
    port: 5173,
    proxy: {
      '/api': apiProxy()
    }
  },
  preview: {
    port: 4173,
    proxy: {
      '/api': apiProxy()
    }
  },
  build: {
    outDir: 'dist',
    sourcemap: false
  }
})
