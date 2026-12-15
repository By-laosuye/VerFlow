import http, { getAccessToken, SILENT_LOADING_HEADER } from '@/api/http'
import { readSseStream } from '@/utils/sse'

/**
 * 站内消息中心接口封装。
 * 消息由任务终态自动产生，前端只负责查看、置已读与删除，没有任何发送入口。
 *
 * @author laosuye
 */

interface ApiResponse<T> {
  code: number
  message: string
  data: T
}

export interface PageResponse<T> {
  records: T[]
  total: number
  pageNo: number
  pageSize: number
}

/** 消息已读筛选：默认只看未读。 */
export type MessageReadStatus = 'UNREAD' | 'READ' | 'ALL'

/** 消息列表项，摘要最多 120 字，正文全文在详情接口返回。 */
export interface MessageListItem {
  id: number
  messageType: string
  typeLabel: string
  level: string
  levelLabel: string
  title: string
  summary: string
  businessType: string
  businessNo: string | null
  linkPath: string | null
  readFlag: number
  readTime: string | null
  createTime: string
}

/** 消息详情，含正文全文与业务主键。 */
export interface MessageDetail extends Omit<MessageListItem, 'summary'> {
  content: string
  businessTypeLabel: string
  businessId: number | null
  receiverName: string | null
}

/** 单个事件类型的未读数量。 */
export interface MessageTypeUnread {
  messageType: string
  typeLabel: string
  count: number
}

/** 未读统计，total 用于顶部铃铛红点。 */
export interface MessageUnreadCount {
  total: number
  byType: MessageTypeUnread[]
}

/** 消息分页查询条件。 */
export interface MessageQuery {
  status?: MessageReadStatus
  messageType?: string
  level?: string
  keyword?: string
  pageNo?: number
  pageSize?: number
}

/** 分页查询当前用户的消息。 */
export async function fetchMessages(query: MessageQuery = {}): Promise<PageResponse<MessageListItem>> {
  const response = await http.get<ApiResponse<PageResponse<MessageListItem>>>('/messages', {
    params: {
      status: query.status || undefined,
      messageType: query.messageType || undefined,
      level: query.level || undefined,
      keyword: query.keyword || undefined,
      pageNo: query.pageNo ?? 1,
      pageSize: query.pageSize ?? 20,
    },
  })
  return response.data.data
}

/**
 * 查询未读统计。
 * 铃铛轮询必须走静默加载，否则每次轮询都会闪一次全局遮罩。
 */
export async function fetchUnreadCount(): Promise<MessageUnreadCount> {
  const response = await http.get<ApiResponse<MessageUnreadCount>>('/messages/unread-count', {
    headers: { [SILENT_LOADING_HEADER]: 'true' },
  })
  return response.data.data
}

/**
 * 拉取最新的未读消息，供顶栏轮询与右下角弹窗提醒使用。
 *
 * 与未读统计接口相比多带了标题、等级与跳转地址，而 PageResponse.total 同样等于未读总数，
 * 因此一次请求就能同时更新红点与弹窗内容，不必再多调一次统计接口。
 * 该请求属于后台轮询，必须静默，否则每半分钟会闪一次全屏遮罩。
 *
 * @param limit 最多返回几条最新未读；默认 10 条，足以覆盖一次轮询内的突发消息，也便于弹窗统计条数
 */
export async function fetchUnreadPreview(limit = 10): Promise<PageResponse<MessageListItem>> {
  const response = await http.get<ApiResponse<PageResponse<MessageListItem>>>('/messages', {
    params: { status: 'UNREAD', pageNo: 1, pageSize: limit },
    headers: { [SILENT_LOADING_HEADER]: 'true' },
  })
  return response.data.data
}

/** 实时推送连接的回调集合。 */
export interface MessageStreamHandlers {
  /** 收到任意事件或心跳，用于确认连接可用。 */
  onActivity?: () => void
  /** 通道就绪，可以停掉轮询兜底。 */
  onReady: () => void
  /** 收到一条新消息，结构与列表项一致。 */
  onMessage: (item: MessageListItem) => void
}

/**
 * 订阅当前用户的实时消息流。
 *
 * 服务端推送的事件：ready 通道就绪、message 一条新消息；心跳是注释行，不产生业务事件。
 * 本函数在服务端结束响应或网络中断时返回/抛出，重连与退避由调用方控制。
 *
 * @param handlers 事件回调
 * @param signal 中止信号，页面卸载或登出时用于断开连接
 */
export async function streamMessages(handlers: MessageStreamHandlers, signal: AbortSignal): Promise<void> {
  const token = getAccessToken()
  const headers: Record<string, string> = { Accept: 'text/event-stream' }
  if (token) headers.Authorization = `Bearer ${token}`
  const response = await fetch('/verflow/api/messages/stream', {
    method: 'GET',
    headers,
    signal,
    cache: 'no-store',
  })
  if (!response.ok) throw new Error(`消息通道连接失败（HTTP ${response.status}）`)
  await readSseStream(response, {
    onComment: () => handlers.onActivity?.(),
    onFrame: (event, data) => {
      handlers.onActivity?.()
      if (event === 'ready') {
        handlers.onReady()
        return
      }
      if (event !== 'message') return
      try {
        handlers.onMessage(JSON.parse(data) as MessageListItem)
      } catch {
        // 单帧格式异常不能拖垮整条连接，丢这一条即可
      }
    },
  })
}

/** 查询单条消息详情。 */
export async function fetchMessageDetail(id: number): Promise<MessageDetail> {
  const response = await http.get<ApiResponse<MessageDetail>>(`/messages/${id}`)
  return response.data.data
}

/** 单条置为已读，接口幂等，重复调用不会改写首次已读时间。 */
export async function markMessageRead(id: number): Promise<void> {
  await http.post<ApiResponse<null>>(`/messages/${id}/read`)
}

/** 将未读消息批量置为已读，可按事件类型与等级限定范围。 */
export async function markAllMessagesRead(params: {
  messageType?: string
  level?: string
} = {}): Promise<{ affected: number }> {
  const response = await http.post<ApiResponse<{ affected: number }>>('/messages/read-all', null, {
    params: {
      messageType: params.messageType || undefined,
      level: params.level || undefined,
    },
  })
  return response.data.data
}

/** 删除自己的这条消息，只影响本人视图。 */
export async function deleteMessage(id: number): Promise<void> {
  await http.delete<ApiResponse<null>>(`/messages/${id}`)
}
