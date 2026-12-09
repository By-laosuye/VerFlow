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
      return this.tags[index] ?? this.tags[index - 1] ?? null
    },
    /** 关闭除指定标签外的其他非固定标签。 */
    closeOthers(key: string): void {
      this.tags = this.tags.filter((item) => item.affix || item.key === key)
    },
    /** 关闭全部非固定标签，返回固定首页。 */
    closeAll(): TagViewItem | null {
      this.tags = this.tags.filter((item) => item.affix)
      return this.tags[0] ?? null
    },
    /** 登出时清空所有标签。 */
    clearAll(): void {
      this.tags = []
    },
  },
})
