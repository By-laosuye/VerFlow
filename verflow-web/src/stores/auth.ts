import { defineStore } from 'pinia'
import http, { clearAccessToken, setAccessToken } from '@/api/http'
import { clearStoredLoginState, readStoredLoginState, saveStoredLoginState } from '@/stores/authStorage'

interface ApiResponse<T> {
  code: number
  message: string
  data: T
}

interface LoginResponse {
  accessToken: string
  expiresAt: string
  userId: number
  displayName: string
}

interface UserProfileResponse {
  userId: number
  displayName: string
}

/**
 * 密码登录状态。JWT 持久化在浏览器本地存储，刷新后仍须由服务端校验 Redis 会话。
 *
 * @author laosuye
 */
export const useAuthStore = defineStore('auth', {
  state: () => ({
    authenticated: false,
    userId: 0,
    displayName: '',
    accessToken: '',
    expiresAt: '',
    initialized: false,
  }),
  actions: {
    /** 从本地存储恢复登录态，并调用服务端校验 JWT 与 Redis 会话。 */
    async checkLoginStatus(): Promise<void> {
      const stored = readStoredLoginState()
      if (!stored || Number.isNaN(Date.parse(stored.expiresAt)) || Date.parse(stored.expiresAt) <= Date.now()) {
        this.clearLoginState()
        return
      }
      setAccessToken(stored.accessToken)
      try {
        const response = await http.get<ApiResponse<UserProfileResponse>>('/auth/me')
        this.authenticated = true
        this.userId = response.data.data.userId
        this.displayName = response.data.data.displayName
        this.accessToken = stored.accessToken
        this.expiresAt = stored.expiresAt
      } catch {
        this.clearLoginState()
      } finally {
        this.initialized = true
      }
    },
    /** 提交用户名与密码并保存服务端签发的 JWT 与过期时间。 */
    async login(username: string, password: string): Promise<void> {
      const response = await http.post<ApiResponse<LoginResponse>>('/auth/login', { username, password })
      setAccessToken(response.data.data.accessToken)
      saveStoredLoginState({
        accessToken: response.data.data.accessToken,
        expiresAt: response.data.data.expiresAt,
      })
      this.authenticated = true
      this.userId = response.data.data.userId
      this.displayName = response.data.data.displayName
      this.accessToken = response.data.data.accessToken
      this.expiresAt = response.data.data.expiresAt
      this.initialized = true
    },
    /** 通知服务端删除 Redis 会话，并始终清理当前页面的本地状态。 */
    async logout(): Promise<void> {
      try {
        await http.post('/auth/logout')
      } finally {
        clearAccessToken()
        clearStoredLoginState()
        this.authenticated = false
        this.userId = 0
        this.displayName = ''
        this.accessToken = ''
        this.expiresAt = ''
        this.initialized = true
      }
    },
    /** 清理内存登录态，供后续需要主动失效页面状态的场景复用。 */
    clearLoginState(): void {
      clearAccessToken()
      clearStoredLoginState()
      this.authenticated = false
      this.userId = 0
      this.displayName = ''
      this.accessToken = ''
      this.expiresAt = ''
      this.initialized = true
    },
  },
})
