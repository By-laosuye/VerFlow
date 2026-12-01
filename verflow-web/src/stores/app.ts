import { defineStore } from 'pinia'

/**
 * 全局界面状态，后续用于维护登录用户与导航折叠状态。
 *
 * @author laosuye
 */
export const useAppStore = defineStore('app', {
  state: () => ({
    sidebarCollapsed: false,
  }),
  actions: {
    toggleSidebar(): void {
      this.sidebarCollapsed = !this.sidebarCollapsed
    },
  },
})
