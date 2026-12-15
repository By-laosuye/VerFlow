import { defineStore } from 'pinia'
import { fetchUnreadCount, fetchUnreadPreview, type MessageListItem } from '@/api/message'

/**
 * 站内消息未读状态。
 * 顶部铃铛、消息中心页与右下角弹窗提醒共用同一份计数：页面内标记已读后立即扣减，
 * 不必等下一次轮询，也不会出现红点比列表慢一拍的情况。
 *
 * @author laosuye
 */
export const useMessageStore = defineStore('message', {
  state: () => ({
    unreadCount: 0,
    /** 是否已成功拉取过未读数，用于区分「确实没有未读」与「还没拉到」。 */
    loaded: false,
    /**
     * 已经提示过的最大消息主键（高水位线）。
     * 主键自增且与创建时间同序，比时间戳可靠：同一秒内产生的多条消息也不会被误判成一条。
     */
    seenMaxId: 0,
    /** 是否已建立提醒基线；首轮拉取只记基线、不弹窗，避免登录后把历史未读全部弹出来。 */
    baselineReady: false,
    /** 轮询防重入标记：页面切回可见时可能与定时器同时触发。 */
    polling: false,
    /**
     * 实时推送版本号，每收到一条推送自增。
     * 列表页据此判断是否需要在原地刷新，而不必监听整份未读计数（已读操作也会改它）。
     */
    pushVersion: 0,
  }),
  actions: {
    /**
     * 拉取未读总数。
     * 未读数属于辅助信息，拉取失败不弹提示、保留上一次的值，等下一轮轮询重试即可。
     * 该动作不参与弹窗提醒，消息中心页内的即时刷新走这里。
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

    /**
     * 轮询最新未读消息，返回本次新增的消息（按产生时间正序，可能为空）。
     *
     * 只负责取数与维护高水位线，不做任何界面提示：是否弹窗、怎么弹由调用方决定，
     * 这样状态仓库不依赖 Element Plus，也便于单独调试。
     */
    async pollNewMessages(): Promise<MessageListItem[]> {
      if (this.polling) return []
      this.polling = true
      try {
        const page = await fetchUnreadPreview()
        this.unreadCount = page.total
        this.loaded = true

        const newest = page.records
        // 首轮只建立基线：此刻列表里的未读都是历史消息，不能当成「刚收到」提醒用户
        if (!this.baselineReady) {
          this.baselineReady = true
          this.seenMaxId = newest.length > 0 ? newest[0].id : 0
          return []
        }

        const fresh = newest.filter(item => item.id > this.seenMaxId)
        if (newest.length > 0 && newest[0].id > this.seenMaxId) {
          this.seenMaxId = newest[0].id
        }
        // 接口按创建时间倒序返回，反转后与用户感知的产生顺序一致
        return fresh.reverse()
      } catch {
        // 后台轮询失败不打扰用户，保留上一次的计数，等下一轮重试
        return []
      } finally {
        this.polling = false
      }
    },

    /**
     * 接收实时推送的消息，返回本次需要提示的新增项。
     *
     * 推送同样要推进高水位线：断线重连后会按高水位线补齐，已推送过的消息不会被重复弹窗。
     * 未读数做本地递增而不是整取，实时通道下不必为每条消息回查一次统计接口；
     * 与补齐请求并发时可能短暂差一条，下一次推送到达即自我修正。
     */
    acceptPushed(items: MessageListItem[]): MessageListItem[] {
      if (items.length === 0) return []
      const fresh = items.filter(item => item.id > this.seenMaxId)
      for (const item of items) {
        if (item.id > this.seenMaxId) this.seenMaxId = item.id
      }
      this.unreadCount += fresh.length
      // 只有真正新增的消息才推进版本号，重连补齐时已提示过的不会再触发列表刷新
      if (fresh.length > 0) this.pushVersion += 1
      // 推送时间与创建时间同序，升序返回与用户感知的产生顺序一致
      return fresh.sort((left, right) => left.id - right.id)
    },

    /** 本地先行扣减未读数，避免标记已读后红点还要等一次请求才更新。 */
    decreaseUnread(count = 1): void {
      this.unreadCount = Math.max(0, this.unreadCount - count)
    },

    /** 登出时清空，避免下一个账号沿用上一个账号的红点与提示基线。 */
    reset(): void {
      this.unreadCount = 0
      this.loaded = false
      this.seenMaxId = 0
      this.baselineReady = false
      this.polling = false
      this.pushVersion = 0
    },
  },
})
