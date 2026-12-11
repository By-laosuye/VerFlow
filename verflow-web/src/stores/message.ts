import { defineStore } from 'pinia'
import { fetchUnreadCount } from '@/api/message'

/**
 * 站内消息未读状态。
 * 顶部铃铛与消息中心页共用同一份计数：页面内标记已读后立即扣减，
 * 不必等下一次轮询，也不会出现红点比列表慢一拍的情况。
 *
 * @author laosuye
 */
export const useMessageStore = defineStore('message', {
  state: () => ({
    unreadCount: 0,
    /** 是否已成功拉取过未读数，用于区分「确实没有未读」与「还没拉到」。 */
    loaded: false,
  }),
  actions: {
    /**
     * 拉取未读总数。
     * 未读数属于辅助信息，拉取失败不弹提示、保留上一次的值，等下一轮轮询重试即可。
     */
    async refreshUnreadCount(): Promise<void> {
      try {
        const result = await fetchUnreadCount()
        this.unreadCount = result.total
        this.loaded = true
      } catch {
        // 轮询静默失败属正常情况，不打扰用户
      }
    },
    /** 本地先行扣减未读数，避免标记已读后红点还要等一次请求才更新。 */
    decreaseUnread(count = 1): void {
      this.unreadCount = Math.max(0, this.unreadCount - count)
    },
    /** 登出时清空，避免下一个账号沿用上一个账号的红点。 */
    reset(): void {
      this.unreadCount = 0
      this.loaded = false
    },
  },
})
