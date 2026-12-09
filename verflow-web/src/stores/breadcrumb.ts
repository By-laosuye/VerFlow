import { defineStore } from 'pinia'
import { useAuthStore } from '@/stores/auth'
import type { BreadcrumbSource } from '@/types/breadcrumb'

const LABEL_KEY = 'verflow.breadcrumb.labels'
const SOURCE_KEY = 'verflow.breadcrumb.sources'
const SCROLL_KEY = 'verflow.breadcrumb.scrolls'

/** 读取会话存储中的 JSON 对象，格式异常时返回空对象。 */
function readSessionMap<T>(key: string): Record<string, T> {
  try {
    const raw = window.sessionStorage.getItem(key)
    if (!raw) {
      return {}
    }
    const parsed: unknown = JSON.parse(raw)
    return parsed && typeof parsed === 'object' && !Array.isArray(parsed)
      ? (parsed as Record<string, T>)
      : {}
  } catch {
    return {}
  }
}

/** 写入会话存储，浏览器禁用存储时降级为内存状态。 */
function writeSessionMap<T>(key: string, value: Record<string, T>): void {
  try {
    window.sessionStorage.setItem(key, JSON.stringify(value))
  } catch {
    // 浏览器禁用本地存储时仅保留 Pinia 内存状态。
  }
}

/**
 * 面包屑导航状态：维护末级动态标签、进入详情页的来源地址与列表滚动位置。
 * 所有键按当前用户 ID 隔离，登出时统一清理，避免导航痕迹跨用户残留。
 *
 * @author laosuye
 */
export const useBreadcrumbStore = defineStore('breadcrumb', {
  state: () => ({
    labels: {} as Record<string, string>,
    sources: {} as Record<string, BreadcrumbSource>,
    scrolls: {} as Record<string, number>,
  }),
  actions: {
    /** 按用户隔离的存储键前缀。 */
    scope(): string {
      return String(useAuthStore().userId || 'anonymous')
    },
    /** 从会话存储恢复一类状态，页面刷新后由组件统一调用。 */
    hydrate(): void {
      Object.assign(this.labels, readSessionMap<string>(`${LABEL_KEY}:${this.scope()}`))
      Object.assign(this.sources, readSessionMap<BreadcrumbSource>(`${SOURCE_KEY}:${this.scope()}`))
      Object.assign(this.scrolls, readSessionMap<number>(`${SCROLL_KEY}:${this.scope()}`))
    },
    /** 读取动态标签，仅取内存状态； hydrate 已在组件初始化时补齐会话数据。 */
    getLabel(key: string): string | undefined {
      return this.labels[key]
    },
    /** 注册或更新动态标签，页面加载实体成功后调用。 */
    setLabel(key: string, value: string): void {
      this.labels[key] = value
      writeSessionMap(`${LABEL_KEY}:${this.scope()}`, this.labels)
    },
    /** 实体不存在或加载失败时清除失效标签。 */
    clearLabel(key: string): void {
      delete this.labels[key]
      writeSessionMap(`${LABEL_KEY}:${this.scope()}`, this.labels)
    },
    /** 记录进入详情页的来源列表地址。 */
    setSource(key: string, source: BreadcrumbSource): void {
      this.sources[key] = source
      writeSessionMap(`${SOURCE_KEY}:${this.scope()}`, this.sources)
    },
    /** 读取来源地址；来源路由与期望父级不一致时忽略，避免跳错页面。 */
    getSource(key: string, expectedParent?: string): BreadcrumbSource | undefined {
      const source = this.sources[key]
      return source && (!expectedParent || source.name === expectedParent) ? source : undefined
    },
    /** 保存列表滚动位置。 */
    setScroll(key: string, top: number): void {
      this.scrolls[key] = top
      writeSessionMap(`${SCROLL_KEY}:${this.scope()}`, this.scrolls)
    },
    /** 读取列表滚动位置。 */
    getScroll(key: string): number | undefined {
      return this.scrolls[key]
    },
    /** 登出时清理本地会话状态，须在清空登录用户之前调用。 */
    clearAll(): void {
      this.labels = {}
      this.sources = {}
      this.scrolls = {}
      ;[LABEL_KEY, SOURCE_KEY, SCROLL_KEY].forEach((key) => {
        try {
          window.sessionStorage.removeItem(`${key}:${this.scope()}`)
        } catch {
          // 浏览器禁用本地存储时无需处理。
        }
      })
    },
  },
})
