/**
 * 阅读主题状态：全站默认「深夜工作室」暗色皮肤，
 * 进入笔记详情页时可按用户偏好切换为浅色阅读模式（默认浅色，偏好持久化到 localStorage）。
 * 主题通过 <html data-theme="dark|light"> 驱动 CSS 变量切换，路由变化时由 router.afterEach 调用 setReadingRoute。
 */
import { ref, watch } from 'vue'

const STORAGE_KEY = 'noteup:reading-theme'

function readStoredTheme() {
  try {
    // 默认采用浅色阅读模式，只有用户显式选择过深夜阅读才用暗色
    return localStorage.getItem(STORAGE_KEY) === 'dark' ? 'dark' : 'light'
  } catch {
    return 'light'
  }
}

export const readingTheme = ref(readStoredTheme())

// 当前是否处于阅读类页面（笔记详情）；只有阅读页才会应用浅色主题
let readingRouteActive = false

function applyTheme() {
  const light = readingRouteActive && readingTheme.value === 'light'
  document.documentElement.dataset.theme = light ? 'light' : 'dark'
  document.documentElement.style.colorScheme = light ? 'light' : 'dark'
}

/** 路由切换时告知当前是否为阅读页，决定是否启用浅色阅读主题 */
export function setReadingRoute(active) {
  readingRouteActive = Boolean(active)
  applyTheme()
}

/** 手动切换阅读主题（浅色阅读 / 深夜阅读），并写入本地偏好 */
export function setReadingTheme(value) {
  readingTheme.value = value === 'dark' ? 'dark' : 'light'
  try {
    localStorage.setItem(STORAGE_KEY, readingTheme.value)
  } catch {
    // 隐私模式下 localStorage 可能不可用，忽略持久化失败
  }
}

watch(readingTheme, applyTheme, { flush: 'sync' })
