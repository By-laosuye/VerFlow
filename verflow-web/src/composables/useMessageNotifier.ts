import { ElNotification } from 'element-plus'
import { useRoute, useRouter } from 'vue-router'
import { markMessageRead, type MessageListItem } from '@/api/message'
import { canJumpToMessageTarget } from '@/utils/messageLink'
import { useMessageStore } from '@/stores/message'

/**
 * 新消息右下角提醒。
 *
 * 只负责「怎么提示」，取数与高水位线维护在消息状态仓库里，两者职责分开便于单独调试。
 * 三条边界：
 * 1. 首轮基线在仓库里建立，登录后不会把历史未读一次性弹出来；
 * 2. 标签页隐藏期间不打扰，但也不丢弃，切回可见后合并补发；
 * 3. 用户已经在消息中心页时直接丢弃，列表里本来就看得到。
 *
 * @author laosuye
 */

/** 单次最多单独弹出的条数，超过后合并成一条汇总，避免一次轮询把右侧屏占满。 */
const MAX_SINGLE_TOASTS = 3
/** 错误消息停留更久，成功与取消类停留短一些，减少对右侧区域的占用。 */
const DURATION_ERROR = 8_000
const DURATION_NORMAL = 5_000
/** 隐藏期间积压的提醒上限，防止长时间挂后台导致缓冲区无限增长。 */
const MAX_PENDING = 20

/** 通知实例句柄，用于点击任意一条时收起同批其他卡片，避免离开页面后仍遮盖右下角。 */
type ToastHandle = ReturnType<typeof ElNotification>

/** 消息等级到 Element Plus 通知类型的映射：错误用红色，警告用橙色，其余用灰色信息。 */
function noticeType(level: string): 'error' | 'warning' | 'info' {
  if (level === 'ERROR') return 'error'
  if (level === 'WARN') return 'warning'
  return 'info'
}

export function useMessageNotifier() {
  const router = useRouter()
  const route = useRoute()
  const messageStore = useMessageStore()

  /** 已收到但还没提示的消息，标签页隐藏期间在此累积。 */
  const pending: MessageListItem[] = []
  /** 当前仍在屏幕上的提醒，点击任意一条时统一收起。 */
  const handles: ToastHandle[] = []

  /** 收起全部未关闭的提醒。 */
  function closeAll(): void {
    handles.splice(0, handles.length).forEach(handle => handle.close())
  }

  /** 登记新提醒并返回句柄，关闭时自动从列表中移除，避免句柄数组无限增长。 */
  function track(title: string, message: string, type: 'error' | 'warning' | 'info',
    duration: number, onClick: () => void): void {
    const handle = ElNotification({
      title,
      message,
      type,
      position: 'bottom-right',
      duration,
      showClose: true,
      customClass: 'message-toast',
      onClick,
      onClose: () => {
        const index = handles.indexOf(handle)
        if (index >= 0) handles.splice(index, 1)
      },
    })
    handles.push(handle)
  }

  /**
   * 点击提醒后的动作：收起其余提醒 → 置已读 → 扣减红点 → 跳转故障位置。
   * 置已读失败不阻断跳转，用户进消息中心后仍可再次标记。
   */
  async function openTarget(item: MessageListItem): Promise<void> {
    closeAll()
    try {
      await markMessageRead(item.id)
      messageStore.decreaseUnread(1)
    } catch {
      // 静默忽略：不影响用户去看故障现场
    }
    const target = item.linkPath && canJumpToMessageTarget(item.linkPath)
      ? item.linkPath
      : { name: 'message-center' }
    try {
      await router.push(target)
    } catch {
      // 重复导航或路由被取消属于正常情况，不向用户抛错
    }
  }

  /** 单条提醒：标题用消息标题，正文只放等级、类型与业务编号，摘要塞进来会挤成一团。 */
  function showSingle(item: MessageListItem): void {
    const meta = `${item.levelLabel} · ${item.typeLabel}`
    track(
      item.title,
      item.businessNo ? `${meta} · ${item.businessNo}` : meta,
      noticeType(item.level),
      item.level === 'ERROR' ? DURATION_ERROR : DURATION_NORMAL,
      () => void openTarget(item),
    )
  }

  /** 多条提醒合并成一张汇总卡片，点击进入消息中心，不逐条刷屏。 */
  function showSummary(items: MessageListItem[]): void {
    const latest = items[items.length - 1]
    track(
      `收到 ${items.length} 条新消息`,
      latest ? `最新：${latest.title}` : '点击查看消息中心',
      'info',
      DURATION_ERROR,
      () => {
        closeAll()
        void router.push({ name: 'message-center' }).catch(() => undefined)
      },
    )
  }

  /** 按数量分档展示：少量逐条弹，超过阈值合并成汇总。 */
  function present(items: MessageListItem[]): void {
    if (items.length === 0) return
    if (items.length <= MAX_SINGLE_TOASTS) {
      items.forEach(showSingle)
      return
    }
    showSummary(items)
  }

  /** 把缓冲区里的消息提示出来。窗口不可见或用户已在消息中心页时不弹。 */
  function flush(): void {
    if (pending.length === 0) return
    // 标签页不可见时不打扰，留着等切回可见再提示，期间一条都不丢
    if (document.visibilityState !== 'visible') return
    // 用户已经在看消息列表，弹窗纯属多余，直接丢弃
    if (route.name === 'message-center') {
      pending.length = 0
      return
    }
    present(pending.splice(0, pending.length))
  }

  /**
   * 接收一次轮询的新增消息并触发提醒。
   * 即使本次没有新增，也要走一遍 flush，把隐藏期间积压的消息在切回可见时补发出去。
   */
  function notifyNewMessages(items: MessageListItem[]): void {
    if (items.length > 0) {
      pending.push(...items)
      if (pending.length > MAX_PENDING) {
        pending.splice(0, pending.length - MAX_PENDING)
      }
    }
    flush()
  }

  return { notifyNewMessages, flush }
}
