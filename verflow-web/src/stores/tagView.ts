import { defineStore } from 'pinia'
import type { RouteLocationNormalizedLoaded } from 'vue-router'

/** 多标签页节点，同一记录只保留一个标签，key 由路由名与记录 ID 组成。 */
export interface TagViewItem {
  /** 唯一键：路由名 + 记录 ID。 */
  key: string
  /** 跳转地址，保留最后一次访问时的 query，用于切回时恢复筛选。 */
  path: string
  /** 路由名称。 */
  name: string
  /** 显示标题。 */
  title: string
  /** 是否固定（首页不可关闭）。 */
  affix: boolean
}

/** 生成标签唯一键，参数变化会生成新标签，同一记录的 query 变化仍复用旧标签。 */
export function getTagKey(route: RouteLocationNormalizedLoaded): string {
  return `${String(route.name)}:${String(route.params.id ?? '')}`
}

/**
 * 多标签页导航状态：记录已打开的页面，支持切换与关闭，首页固定保留。
 *
 * @author laosuye
 */
export const useTagViewStore = defineStore('tagView', {
  state: () => ({
    tags: [] as TagViewItem[],
    /** 各标签的刷新版本号，递增后强制重建对应 keep-alive 组件；不持久化，登出清空。 */
    refreshVersions: {} as Record<string, number>,
  }),
  actions: {
    /** 路由变化时添加标签；重复进入同一记录时更新地址以保留最新筛选条件。 */
    addTag(route: RouteLocationNormalizedLoaded): void {
      if (!route.name) {
        return
      }
      const key = getTagKey(route)
      const existing = this.tags.find((item) => item.key === key)
      if (existing) {
        existing.path = route.fullPath
        return
      }
      const isHome = route.name === 'dashboard'
      const tag: TagViewItem = {
        key,
        path: route.fullPath,
        name: String(route.name),
        title: isHome ? '系统首页' : (route.meta.breadcrumb?.title ?? route.meta.title ?? '未命名'),
        affix: isHome,
      }
      if (isHome) {
        this.tags.unshift(tag)
      } else {
        this.tags.push(tag)
      }
    },
    /** 关闭标签并返回关闭后应激活的相邻标签；固定标签不可关闭。 */
    closeTag(key: string): TagViewItem | null {
      const index = this.tags.findIndex((item) => item.key === key)
      if (index < 0 || this.tags[index].affix) {
        return null
      }
      this.tags.splice(index, 1)
      this.pruneRefreshVersions()
      return this.tags[index] ?? this.tags[index - 1] ?? null
    },
    /** 关闭除指定标签外的其他非固定标签。 */
    closeOthers(key: string): void {
      this.tags = this.tags.filter((item) => item.affix || item.key === key)
      this.pruneRefreshVersions()
    },
    /** 关闭指定标签左侧的非固定标签，固定首页始终保留。 */
    closeLeft(key: string): void {
      const index = this.tags.findIndex((item) => item.key === key)
      if (index < 0) {
        return
      }
      this.tags = this.tags.filter((item, i) => item.affix || i >= index)
      this.pruneRefreshVersions()
    },
    /** 关闭指定标签右侧的非固定标签，固定首页始终保留。 */
    closeRight(key: string): void {
      const index = this.tags.findIndex((item) => item.key === key)
      if (index < 0) {
        return
      }
      this.tags = this.tags.filter((item, i) => item.affix || i <= index)
      this.pruneRefreshVersions()
    },
    /** 关闭全部非固定标签，返回固定首页。 */
    closeAll(): TagViewItem | null {
      this.tags = this.tags.filter((item) => item.affix)
      this.pruneRefreshVersions()
      return this.tags[0] ?? null
    },
    /** 刷新指定标签：递增版本号，触发对应页面组件重建以重新加载数据。 */
    refreshTag(key: string): void {
      this.refreshVersions[key] = (this.refreshVersions[key] ?? 0) + 1
    },
    /** 清理已关闭标签的刷新版本号，避免状态无界增长。 */
    pruneRefreshVersions(): void {
      const activeKeys = new Set(this.tags.map((item) => item.key))
      Object.keys(this.refreshVersions).forEach((key) => {
        if (!activeKeys.has(key)) {
          Reflect.deleteProperty(this.refreshVersions, key)
        }
      })
    },
    /** 登出时清空所有标签及刷新版本号。 */
    clearAll(): void {
      this.tags = []
      this.refreshVersions = {}
    },
  },
})
