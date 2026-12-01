/**
 * 浏览器本地登录态存储，令牌有效性仍以服务端 JWT 与 Redis 会话校验为准。
 *
 * @author laosuye
 */

const AUTH_STORAGE_KEY = 'verflow.auth'

/** 已持久化的最小登录态。 */
export interface StoredLoginState {
  accessToken: string
  expiresAt: string
}

/** 读取本地登录态；格式异常时主动清除，避免无效数据阻塞登录。 */
export function readStoredLoginState(): StoredLoginState | null {
  try {
    const value = window.localStorage.getItem(AUTH_STORAGE_KEY)
    if (!value) {
      return null
    }
    const stored = JSON.parse(value) as Partial<StoredLoginState>
    if (typeof stored.accessToken !== 'string' || typeof stored.expiresAt !== 'string') {
      clearStoredLoginState()
      return null
    }
    return { accessToken: stored.accessToken, expiresAt: stored.expiresAt }
  } catch {
    clearStoredLoginState()
    return null
  }
}

/** 持久化当前登录令牌与服务端签发的过期时间。 */
export function saveStoredLoginState(state: StoredLoginState): void {
  try {
    window.localStorage.setItem(AUTH_STORAGE_KEY, JSON.stringify(state))
  } catch {
    // 浏览器禁用本地存储时降级为当前页面内存登录态。
  }
}

/** 清除已过期、登出或服务端拒绝后的本地登录态。 */
export function clearStoredLoginState(): void {
  try {
    window.localStorage.removeItem(AUTH_STORAGE_KEY)
  } catch {
    // 浏览器禁用本地存储时无需额外处理。
  }
}
