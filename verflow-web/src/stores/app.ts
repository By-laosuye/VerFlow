import { defineStore } from 'pinia'

/** 菜单分组的展示方式：平铺或可折叠。 */
export type MenuDisplayMode = 'flat' | 'collapsed'

/** 菜单展示模式在 localStorage 中的存储键。 */
const MENU_DISPLAY_MODE_KEY = 'verflow.menu-display-mode'

/** 读取已保存的展示模式；读取失败或值非法时回退默认值，避免脏配置阻断菜单渲染。 */
function loadMenuDisplayMode(): MenuDisplayMode {
  try {
    const saved = localStorage.getItem(MENU_DISPLAY_MODE_KEY)
    return saved === 'flat' || saved === 'collapsed' ? saved : 'flat'
  } catch {
    return 'flat'
  }
}

/**
 * 全局界面状态，维护导航折叠状态与菜单展示模式。
 *
 * @author laosuye
 */
export const useAppStore = defineStore('app', {
  state: () => ({
    sidebarCollapsed: false,
    menuDisplayMode: loadMenuDisplayMode(),
  }),
  actions: {
    toggleSidebar(): void {
      this.sidebarCollapsed = !this.sidebarCollapsed
    },
    /** 切换菜单展示模式并持久化；写入失败时仅保留内存态，不影响本次会话。 */
    toggleMenuDisplayMode(): void {
      this.menuDisplayMode = this.menuDisplayMode === 'flat' ? 'collapsed' : 'flat'
      try {
        localStorage.setItem(MENU_DISPLAY_MODE_KEY, this.menuDisplayMode)
      } catch {
        // 隐私模式或存储配额耗尽时忽略，保持当前会话内生效。
      }
    },
  },
})
