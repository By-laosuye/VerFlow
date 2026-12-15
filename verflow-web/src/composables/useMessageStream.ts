import { onBeforeUnmount, onMounted, ref } from 'vue'
import { streamMessages, type MessageListItem } from '@/api/message'
import { useMessageStore } from '@/stores/message'

/**
 * 消息实时通道（SSE）。
 *
 * 职责边界：只维护「连接是否可用、断了怎么重连、重连后怎么补齐」，弹窗样式在提醒模块，
 * 取数与高水位线在消息仓库，三者互不感知。
 * 三条关键策略：
 * 1. 首连由页面初始化拉一次未读建立基线，避免登录后把历史未读全部弹出来；
 * 2. 重连成功先按高水位线补齐断线期间的消息，再继续接收推送，防止漏提醒；
 * 3. 断线期间由调用方恢复轮询兜底，退避上限 30 秒，避免后端故障时前端高频重试。
 *
 * @author laosuye
 */

/** 首次重连等待时间，之后按 2 的幂增长。 */
const RECONNECT_BASE_DELAY = 1_000
/** 退避上限，断线时间较长时保持半分钟一次的重试频率即可。 */
const RECONNECT_MAX_DELAY = 30_000

export interface MessageStreamOptions {
  /** 通道可用性变化回调，调用方据此启停轮询兜底。 */
  onChannelChange?: (connected: boolean) => void
  /** 收到需要提示的消息（已去重并按时间升序），怎么弹由调用方决定。 */
  onItems?: (items: MessageListItem[]) => void
}

export function useMessageStream(options: MessageStreamOptions = {}) {
  const messageStore = useMessageStore()

  /** 通道当前是否就绪，仅用于界面与兜底判断。 */
  const connected = ref(false)

  /** 当前连接的中止句柄，为空表示没有活连接。 */
  let controller: AbortController | undefined
  let reconnectTimer: number | undefined
  /** 连续重连次数，用于计算退避时长。 */
  let retryCount = 0
  /** 组件是否仍在使用通道；卸载或登出后置为 false，阻止继续重连。 */
  let active = false

  /** 同步未读数并补发断线期间漏掉的提醒。 */
  async function syncGap(): Promise<void> {
    const missed = await messageStore.pollNewMessages()
    options.onItems?.(missed)
  }

  /** 更新可用状态并通知调用方启停兜底轮询。 */
  function markDisconnected(): void {
    if (!connected.value) return
    connected.value = false
    options.onChannelChange?.(false)
  }

  /** 按指数退避安排下一次重连。 */
  function scheduleReconnect(): void {
    if (!active || reconnectTimer) return
    const delay = Math.min(RECONNECT_BASE_DELAY * 2 ** retryCount, RECONNECT_MAX_DELAY)
    retryCount += 1
    reconnectTimer = window.setTimeout(() => {
      reconnectTimer = undefined
      connect()
    }, delay)
  }

  /** 建立一条连接；已有连接时直接忽略，避免重复订阅。 */
  function connect(): void {
    if (!active || controller) return
    const current = new AbortController()
    controller = current
    void streamMessages(
      {
        // 有数据往来说明链路正常，重置退避，下次断线仍从最短间隔开始
        onActivity: () => {
          retryCount = 0
        },
        onReady: () => {
          retryCount = 0
          if (!connected.value) {
            connected.value = true
            options.onChannelChange?.(true)
          }
          // 首次就绪时页面初始化已在拉取未读，不必重复请求；重连就绪才需要补齐空档
          if (messageStore.baselineReady) void syncGap()
        },
        onMessage: item => {
          options.onItems?.(messageStore.acceptPushed([item]))
        },
      },
      current.signal,
    )
      .catch(() => undefined)
      .finally(() => {
        // 主动断开时 controller 已被置空，这里只处理非预期结束
        if (controller === current) controller = undefined
        markDisconnected()
        scheduleReconnect()
      })
  }

  /** 断开连接并取消待执行的重连，登出与卸载时调用。 */
  function disconnect(): void {
    active = false
    if (reconnectTimer) {
      window.clearTimeout(reconnectTimer)
      reconnectTimer = undefined
    }
    controller?.abort()
    controller = undefined
    markDisconnected()
  }

  onMounted(() => {
    active = true
    retryCount = 0
    connect()
  })

  onBeforeUnmount(disconnect)

  return { connected, reconnect: connect, disconnect }
}
