import axios, { isAxiosError, type InternalAxiosRequestConfig } from 'axios'
import { ElLoading, type LoadingInstance } from 'element-plus'
import { clearStoredLoginState } from '@/stores/authStorage'

interface ApiResponse<T> {
  code: number
  message: string
  data: T
}

/**
 * 后端接口的统一请求实例。登录态通过 Authorization 请求头传递 JWT。
 *
 * @author laosuye
 */
const http = axios.create({
  baseURL: '/verflow/api',
  timeout: 15_000,
})

/** 当前页面内存中的 JWT；刷新时由认证状态仓库从本地存储恢复。 */
let accessToken = ''
let redirectingToLogin = false
let pendingRequestCount = 0
let loadingTimer: number | undefined
let loadingInstance: LoadingInstance | undefined
let loadingMaxTimer: number | undefined

/** 全局遮罩最长展示时长,请求异常挂起时兜底释放,避免整页长期无法点击。 */
const MAX_LOADING_MILLIS = 60_000

/** 静默加载标记请求头；轮询类请求带上它可跳过全局遮罩，避免页面反复闪烁。 */
export const SILENT_LOADING_HEADER = 'X-Silent-Loading'

/**
 * 判断当前请求是否跳过全局加载遮罩。
 * AxiosHeaders 可能保留原始大小写,也可能被规范化为小写,两种形式都要兼容,
 * 否则静默标记会被忽略,长耗时请求会弹出全屏遮罩并锁住整页点击。
 */
function isSilentLoading(config?: InternalAxiosRequestConfig): boolean {
  const headers = config?.headers as unknown as
    | { get?: (name: string) => unknown; [key: string]: unknown }
    | undefined
  if (!headers) return false
  const fromGetter = typeof headers.get === 'function' ? headers.get(SILENT_LOADING_HEADER) : undefined
  const value = fromGetter ?? headers[SILENT_LOADING_HEADER] ?? headers[SILENT_LOADING_HEADER.toLowerCase()]
  return String(value ?? '') === 'true'
}

/** 请求超过短暂阈值才展示全局遮罩，避免快速查询与日志轮询造成页面闪烁。 */
function beginGlobalLoading(): void {
  pendingRequestCount += 1
  if (loadingTimer || loadingInstance) return
  loadingTimer = window.setTimeout(() => {
    loadingTimer = undefined
    if (pendingRequestCount <= 0) return
    loadingInstance = ElLoading.service({ lock: true, text: '正在处理，请稍候...', background: 'rgba(255, 255, 255, 0.45)' })
    // 遮罩会覆盖整个视口并拦截点击,请求长时间不返回时必须兜底释放
    loadingMaxTimer = window.setTimeout(() => resetGlobalLoading(), MAX_LOADING_MILLIS)
  }, 200)
}

/** 仅在全部并发请求结束后关闭遮罩，避免后完成请求提前解除等待状态。 */
function endGlobalLoading(): void {
  pendingRequestCount = Math.max(0, pendingRequestCount - 1)
  if (pendingRequestCount > 0) return
  if (loadingTimer) window.clearTimeout(loadingTimer)
  loadingTimer = undefined
  if (loadingMaxTimer) window.clearTimeout(loadingMaxTimer)
  loadingMaxTimer = undefined
  loadingInstance?.close()
  loadingInstance = undefined
}

/**
 * 强制关闭全局遮罩并清零计数。
 * 用于路由切换等场景兜底:任何原因导致计数未归零时,残留遮罩会拦截整页点击,
 * 只有刷新页面才能恢复。此处不做状态判断,直接释放并清理挂载类。
 */
export function resetGlobalLoading(): void {
  pendingRequestCount = 0
  if (loadingTimer) {
    window.clearTimeout(loadingTimer)
    loadingTimer = undefined
  }
  if (loadingMaxTimer) {
    window.clearTimeout(loadingMaxTimer)
    loadingMaxTimer = undefined
  }
  loadingInstance?.close()
  loadingInstance = undefined
  // 全屏遮罩的 lock 会锁定 body 滚动,异常退出时需要一并解除
  document.body.classList.remove('el-loading-parent--hidden')
}

/** 从统一接口响应中提取可展示的错误信息。 */
export function getRequestErrorMessage(error: unknown, fallback: string): string {
  if (isAxiosError<ApiResponse<unknown>>(error)) {
    const message = error.response?.data?.message
    if (message) return message
    // 浏览器抛出的原始文案（如 timeout of 15000ms exceeded）对运维人员没有意义，换成可理解的提示
    if (error.code === 'ECONNABORTED' || error.code === 'ETIMEDOUT') {
      return '请求超时，服务端处理时间较长，请稍后重试'
    }
  }
  return error instanceof Error && error.message ? error.message : fallback
}

/** 写入当前页面 JWT，仅由登录状态仓库调用。 */
export function setAccessToken(token: string): void {
  accessToken = token
}

/** 读取当前页面 JWT，供 SSE 等非 axios 请求复用同一个认证头。 */
export function getAccessToken(): string {
  return accessToken
}

/** 清除当前页面 JWT，仅由登录状态仓库或 401 处理调用。 */
export function clearAccessToken(): void {
  accessToken = ''
}

/** 清除失效令牌并跳转登录页。 */
function redirectToLogin(): void {
  if (redirectingToLogin || window.location.pathname === '/login') {
    return
  }
  redirectingToLogin = true
  clearAccessToken()
  clearStoredLoginState()
  window.location.assign('/login')
}

/** 对受保护请求附带 Bearer JWT。 */
http.interceptors.request.use((config: InternalAxiosRequestConfig) => {
  // 轮询请求不参与全局遮罩计数，避免执行进度页每秒闪烁加载层
  if (!isSilentLoading(config)) beginGlobalLoading()
  if (accessToken) {
    config.headers.Authorization = `Bearer ${accessToken}`
  }
  return config
})

http.interceptors.response.use(
  (response) => {
    if (!isSilentLoading(response.config)) endGlobalLoading()
    return response
  },
  async (error) => {
    if (!isSilentLoading(error.config)) endGlobalLoading()
    const status = error.response?.status as number | undefined
    const requestUrl = String(error.config?.url ?? '')
    const isLoginRequest = requestUrl.includes('/auth/login')
    if (status === 401 && !isLoginRequest) {
      redirectToLogin()
    }
    return Promise.reject(error)
  },
)

export default http
