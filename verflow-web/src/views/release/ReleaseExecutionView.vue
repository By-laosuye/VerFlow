<script setup lang="ts">
import { computed, nextTick, onActivated, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter, onBeforeRouteLeave } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  ArrowLeft,
  CopyDocument,
  Delete,
  Document,
  Download,
  Loading,
  MagicStick,
  WarningFilled,
} from '@element-plus/icons-vue'
import DbScriptLogDrawer from '@/views/database/DbScriptLogDrawer.vue'
import { fetchDbScriptExecutionsByRelease } from '@/api/database'
import type { DbScriptExecution } from '@/api/database'
import {
  cancelReleaseApplication,
  downloadReleaseExecutionLog,
  downloadReleasePackage,
  executeReleaseApplication,
  fetchReleaseAiDiagnosis,
  fetchReleaseExecution,
  fetchReleaseExecutionLogs,
  rollbackReleaseApplication,
  streamReleaseExecution,
} from '@/api/release'
import type {
  ReleaseAiDiagnosis,
  ReleaseApplication,
  ReleaseExecution,
  ReleaseExecutionHost,
  ReleaseExecutionLog,
  ReleaseExecutionStep,
} from '@/api/release'
import { Sparkles } from '@lucide/vue'
import { getRequestErrorMessage } from '@/api/http'
import { useBreadcrumbStore } from '@/stores/breadcrumb'
import { getBreadcrumbLabelKey } from '@/utils/breadcrumb'
import { formatDateTime, shortVersion } from '@/utils/format'

/**
 * 发布执行进度页。
 * 优先订阅 SSE 实时事件流接收进度与日志增量；实时通道不可用时自动退化为轮询，
 * 轮询在终态且日志读取完成后停止。执行中的全局步骤与主机会展示旋转加载图标。
 *
 * @author laosuye
 */
const route = useRoute()
const router = useRouter()
const releaseApplicationId = Number(route.params.id)
const breadcrumbStore = useBreadcrumbStore()
const breadcrumbKey = getBreadcrumbLabelKey(route) ?? ''

/** 退化为轮询时的刷新间隔毫秒。 */
const POLL_INTERVAL = 1500
/** 轮询连续成功达到该次数后，尝试换回实时通道。 */
const POLL_UPGRADE_AFTER = 6
/** 轮询失败时的退避间隔。 */
const RETRY_DELAYS = [1000, 2000, 5000, 10000]
/** 本地保留的日志最大字符数,避免长时间运行占满内存。 */
const MAX_LOG_CHARS = 400_000
/** 单块日志的最大字符数;日志按块渲染,新增内容只追加节点,避免整段文本反复重排。 */
const LOG_CHUNK_CHARS = 16_000
/** 实时流异常后的重连间隔。 */
const RECONNECT_DELAY = 1500
/** 连接活动看门狗的检查间隔。 */
const ACTIVITY_CHECK_MILLIS = 10_000
/**
 * 超过该时长收不到任何事件（含服务端 15s 心跳）即判定连接失效。
 * 取 45s 是为了容忍推送稀疏：执行卡在长步骤时只有心跳，不能被误判成断线。
 */
const ACTIVITY_TIMEOUT_MILLIS = 45_000
/** 单次进入页面追平历史日志的字节上限，避免长日志把首屏拖久。 */
const MAX_CATCH_UP_BYTES = 1_500_000
/** 执行中超过该秒数没有新日志时，在日志区提示正在等待进程输出。 */
const LOG_SILENCE_HINT_SECONDS = 10

/** 日志分块,用于增量渲染与按块裁剪。 */
interface LogChunk {
  id: number
  text: string
}

const execution = ref<ReleaseExecution | null>(null)
const loading = ref(false)
const cancelling = ref(false)
/** 日志按块保存,逐块渲染;追加时只新增节点,不再替换整段文本。 */
const logChunks = ref<LogChunk[]>([])
/** 当前已保留的日志字符总数,用于按块裁剪。 */
let logChars = 0
/** 日志块自增编号,作为渲染 key,裁剪首块时不影响其余块复用。 */
let chunkSeq = 0
/** 滚动到日志底部的帧回调句柄,用于合并高频滚动请求。 */
let scrollFrame = 0
const logBox = ref<HTMLElement | null>(null)
const autoScroll = ref(true)
/** 本次发布触发的数据库脚本执行记录。 */
const dbScriptExecutions = ref<DbScriptExecution[]>([])
/** 已加载的脚本执行记录数，用于实时进度变化时按需刷新明细。 */
let dbScriptLoadedCount = -1
/** 数据库脚本日志抽屉状态。 */
const dbLogVisible = ref(false)
const dbLogExecution = ref<DbScriptExecution | null>(null)
const connectionIssue = ref(false)
/** 智能诊断进行中，按钮自身 loading，不锁全局页面。 */
const diagnosing = ref(false)
/** 诊断结果，页面内缓存：点过一次后重复点击直接复用，不再调用模型。 */
const diagnosis = ref<ReleaseAiDiagnosis | null>(null)
/** 诊断失败提示，失败时原失败原因与日志仍可正常查看。 */
const diagnosisError = ref('')
const logFinished = ref(false)
const logOffset = ref(0)
/** 实时通道是否处于连接状态。 */
const streaming = ref(false)
/** 是否已退化为轮询模式。 */
const pollMode = ref(false)

let timer: ReturnType<typeof setTimeout> | null = null
let reconnectTimer: ReturnType<typeof setTimeout> | null = null
let retryIndex = 0
/** 轮询连续成功次数，达到阈值后尝试换回实时通道。 */
let pollSuccessCount = 0
let stopped = false
let streamAbort: AbortController | null = null
let pendingLog = ''
let logFlushScheduled = false
/** 首次启动链路是否已执行,用于区分首次挂载与 keep-alive 复活。 */
let bootstrapped = false
/** 是否已经历过一次激活:首次激活由 onMounted 负责启动,不能重复 bootstrap。 */
let activatedOnce = false
/** 最近一次收到服务端事件的时间戳,含心跳注释。 */
let lastActivityAt = 0
/** 最近一次收到日志内容的时间，SSE 心跳不算日志输出。 */
const lastLogAt = ref(0)
/** 当前时间，执行中每秒更新一次，用于运行时长和日志静默提示。 */
const now = ref(Date.now())
/** 执行中任务状态条的秒级刷新定时器。 */
let statusTimer: number | undefined
/** 连接活动看门狗定时器。 */
let activityTimer: number | undefined
/** 本轮追平历史日志已读取的字节数,用于控制首屏读取预算。 */
let caughtUpBytes = 0

/** 申请是否已进入终态。 */
const terminal = computed(() => ['成功', '失败', '已取消', '超时'].includes(execution.value?.status ?? ''))

/** 是否处于执行中，用于控制实时状态条与定时刷新。 */
const running = computed(() => Boolean(execution.value) && !terminal.value)

/** 执行耗时按开始时间实时计算，终态后使用结束时间。 */
const liveElapsedSeconds = computed(() => {
  const current = execution.value
  if (!current?.startTime) return current?.durationSeconds ?? 0
  const start = new Date(current.startTime).getTime()
  if (!Number.isFinite(start)) return current.durationSeconds ?? 0
  const end = terminal.value && current.endTime ? new Date(current.endTime).getTime() : now.value
  return Number.isFinite(end) ? Math.max(0, Math.floor((end - start) / 1000)) : 0
})

/** 距离最近一次收到日志内容的秒数，尚未收到日志时从任务开始时间算起。 */
const logSilentSeconds = computed(() => {
  if (!running.value) return 0
  const start = execution.value?.startTime ? new Date(execution.value.startTime).getTime() : NaN
  const baseline = lastLogAt.value || (Number.isFinite(start) ? start : now.value)
  return Math.max(0, Math.floor((now.value - baseline) / 1000))
})

const logSilentTooLong = computed(() => running.value && logSilentSeconds.value >= LOG_SILENCE_HINT_SECONDS)

/** 仅失败或超时的发布提供智能诊断入口，成功与执行中不打扰。 */
const canDiagnose = computed(() => ['失败', '超时'].includes(execution.value?.status ?? ''))

/** 执行进度百分比:按已完成步骤估算,执行中步骤计半格,避免主机完成前进度条长期为空。 */
const progressPercentage = computed(() => {
  const current = execution.value
  const steps = current?.steps ?? []
  if (!current || steps.length === 0) return 0
  if (current.status === '成功') return 100
  let done = 0
  let running = 0
  for (const step of steps) {
    if (step.status === '成功' || step.status === '跳过') done += 1
    else if (step.status === '执行中') running = 1
  }
  return Math.min(100, Math.round(((done + running * 0.5) / steps.length) * 100))
})

/** 进度条配色:执行中蓝色带流动条纹,成功绿色,失败与取消分别用红、灰。 */
const progressTone = computed(() => {
  const status = execution.value?.status
  if (status === '成功') return 'is-success'
  if (status === '失败' || status === '超时') return 'is-failed'
  if (status === '已取消') return 'is-cancelled'
  return 'is-running'
})

const completedStepCount = computed(() =>
  (execution.value?.steps ?? []).filter((step) => step.status === '成功' || step.status === '跳过').length,
)

/** 蛇形步骤项:序号、列位置与向右连接的进度带配色。 */
interface SnakeStepItem {
  step: ReleaseExecutionStep
  number: number
  column: number
  /** 连接到右侧相邻节点的进度带配色;最右侧节点没有连接段时为 null。 */
  linkTone: SnakeTone | null
}

/**
 * 步骤行拆分:6 步以内单行展示;超过 6 步按实际步骤数两行平均拆分,
 * 避免固定 6 步导致上行挤满、下行只剩两三步的失衡观感(10 步时为 5+5)。
 */
const SNAKE_SINGLE_ROW_MAX = 6
const snakeFirstRowCount = computed(() => {
  const total = execution.value?.steps.length ?? 0
  if (total <= SNAKE_SINGLE_ROW_MAX) return Math.max(total, 1)
  return Math.ceil(total / 2)
})

/**
 * 连接段配色看“进入的下一步”：红色只画到失败步骤的入口，
 * 失败之后尚未执行的步骤之间的连线保持灰色，避免出现
 * “红色箭头指向灰色待执行节点”“灰色节点被红色带子连到红色结果汇总”的矛盾。
 */
function linkToneBetween(previous: ReleaseExecutionStep, next: ReleaseExecutionStep): SnakeTone {
  const prevTone = snakeTone(previous)
  const nextTone = snakeTone(next)
  if (nextTone === 'error') return 'error'
  if (nextTone === 'process') return 'process'
  if (nextTone === 'dbwarning') return 'dbwarning'
  if (prevTone === 'error') return 'wait'
  if (prevTone === 'dbwarning') return 'dbwarning'
  if (prevTone === 'process') return 'process'
  if (prevTone === 'success' && nextTone === 'success') return 'success'
  return 'wait'
}

/** 第一行从左到右递增,第二行从右到左继续递增,右端用弯道连接。 */
const row1Items = computed<SnakeStepItem[]>(() => {
  const steps = (execution.value?.steps ?? []).slice(0, snakeFirstRowCount.value)
  return steps.map((step, index) => ({
    step,
    number: index + 1,
    column: index + 1,
    linkTone: index < steps.length - 1 ? linkToneBetween(step, steps[index + 1]) : null,
  }))
})
const row2Items = computed<SnakeStepItem[]>(() => {
  const total = execution.value?.steps.length ?? 0
  const rest = (execution.value?.steps ?? []).slice(snakeFirstRowCount.value, total)
  return rest
    .map((step, index) => ({
      step,
      number: snakeFirstRowCount.value + index + 1,
      column: snakeFirstRowCount.value - index,
      linkTone: index > 0 ? linkToneBetween(rest[index - 1], step) : null,
    }))
    .reverse()
})

/** 列数跟随第一行步骤数,两行保持同一栅格宽度,步骤少时节点不会被拉得过散。 */
const snakeGridStyle = computed<Record<string, string>>(() => ({
  '--snake-cols': String(snakeFirstRowCount.value),
}))
/**
 * 弯道贴着最后一列节点右边缘下行。
 * 100% 是 padding box 宽度,容器左内边距 16px、右内边距 64px,节点半径 15px,
 * 因此节点中心 = 16 + ratio * (100% - 80px),弯道从节点右边缘起算再加 14px。
 */
const snakeTurnStyle = computed<Record<string, string>>(() => {
  const ratio = (snakeFirstRowCount.value - 0.5) / snakeFirstRowCount.value
  return { left: `calc((100% - 80px) * ${ratio.toFixed(5)} + 30px)` }
})

/** 右侧弯道沿用最后一列节点到下一行首节点的连接配色。 */
const turnTone = computed<SnakeTone>(() => {
  const last = row1Items.value[row1Items.value.length - 1]?.step
  const first = row2Items.value[row2Items.value.length - 1]?.step
  if (!last || !first) return 'wait'
  return linkToneBetween(last, first)
})

onMounted(() => {
  if (!Number.isSafeInteger(releaseApplicationId) || releaseApplicationId <= 0) {
    ElMessage.error('发布申请编号不合法')
    return
  }
  bootstrapped = true
  void bootstrap()
})

/**
 * keep-alive 复活时重新建立进度链路。
 * 布局层用 keep-alive 缓存页面,离开时 teardown() 已把 stopped 置为 true,
 * 组件不会重新挂载,onMounted 也不会再跑,若不在这里复位并重启,
 * 进度与日志会永久停在离开那一刻。
 */
onActivated(() => {
  // 首次激活紧跟在 onMounted 之后,链路已由 onMounted 启动,这里直接跳过
  if (!activatedOnce) {
    activatedOnce = true
    return
  }
  if (!bootstrapped) return
  if (terminal.value && logFinished.value) return
  void resume()
})

onBeforeUnmount(() => {
  teardown()
})

/**
 * 离开本页前立即停止实时流与定时器。
 * 导航确认后日志与进度如果仍在推送,会持续触发渲染,拖慢目标页面的首屏渲染,
 * 表现为"点了没反应",因此在路由离开阶段就断开。
 */
onBeforeRouteLeave(() => {
  teardown()
})

/** 统一释放实时连接、定时器与滚动帧回调。 */
function teardown(): void {
  stopped = true
  stopStream()
  clearTimer()
  stopStatusTimer()
  if (scrollFrame) {
    window.cancelAnimationFrame(scrollFrame)
    scrollFrame = 0
  }
}

/** 按执行状态启停秒级刷新，任务结束后不继续空转。 */
function syncStatusTimer(): void {
  if (!running.value) {
    stopStatusTimer()
    return
  }
  now.value = Date.now()
  if (statusTimer !== undefined) return
  statusTimer = window.setInterval(() => {
    now.value = Date.now()
    if (!running.value) stopStatusTimer()
  }, 1000)
}

/** 释放执行状态刷新定时器。 */
function stopStatusTimer(): void {
  if (statusTimer === undefined) return
  window.clearInterval(statusTimer)
  statusTimer = undefined
}

/** 首次加载:先取一次完整快照,再建立实时连接。 */
async function bootstrap(): Promise<void> {
  const ok = await refresh()
  if (stopped) return
  if (terminal.value && logFinished.value) return
  if (!ok) {
    startPolling()
    return
  }
  openStream()
}

/**
 * 从 keep-alive 缓存复活:清掉旧连接与脏状态后按首次加载的流程重启。
 * 必须走 bootstrap 而不是直接 openStream,否则断线期间错过的步骤变化要等下次推送才会体现。
 */
async function resume(): Promise<void> {
  stopped = false
  stopStream()
  clearTimer()
  // 复活后允许重新尝试实时通道,不能因为上次退化过就永远停在轮询
  pollMode.value = false
  retryIndex = 0
  pollSuccessCount = 0
  await bootstrap()
}

/** 建立 SSE 实时连接,失败或结束后按需重连/退化为轮询。 */
function openStream(): void {
  if (stopped || pollMode.value) return
  stopStream()
  const controller = new AbortController()
  streamAbort = controller
  streaming.value = true
  startActivityWatchdog()
  void streamReleaseExecution(
    releaseApplicationId,
    logOffset.value,
    {
      onProgress: (value) => {
        execution.value = value
        syncStatusTimer()
        connectionIssue.value = false
        const scriptCount = value.dbScripts?.total ?? 0
        if (scriptCount !== dbScriptLoadedCount) void loadDbScriptExecutions()
      },
      onLog: (chunk) => applyLog(chunk),
      // 心跳与任意事件都算连接活动,看门狗据此区分「空闲」与「半死」
      onActivity: () => {
        lastActivityAt = Date.now()
        // 只要还收得到事件，就说明链路已恢复，把中断提示收掉
        if (connectionIssue.value) connectionIssue.value = false
      },
      onDone: () => {
        logFinished.value = true
      },
    },
    controller.signal,
  )
    .then(() => {
      streaming.value = false
      // 流已结束(含终态正常收尾),继续监控只会把「已结束」误判成「半死」
      stopActivityWatchdog()
      if (stopped) return
      if (terminal.value && logFinished.value) return
      // 服务端主动结束连接(例如达到最长推送时长)时自动重连,继续接收增量
      scheduleReconnect()
    })
    .catch(() => {
      streaming.value = false
      stopActivityWatchdog()
      if (stopped || controller.signal.aborted) return
      connectionIssue.value = true
      startPolling()
    })
}

/**
 * 启动连接活动看门狗。
 * 代理静默掐断、容器重启后,fetch 流可能既不报错也不再来数据,
 * 此时既不会进 catch 也不会进 then,只能靠「长时间没有任何事件」把连接判死。
 */
function startActivityWatchdog(): void {
  stopActivityWatchdog()
  lastActivityAt = Date.now()
  activityTimer = window.setInterval(() => {
    if (stopped || pollMode.value) return
    if (Date.now() - lastActivityAt < ACTIVITY_TIMEOUT_MILLIS) return
    // 连接未报错却长期静默:主动断开并退化轮询,由轮询兜住后续进度
    connectionIssue.value = true
    startPolling()
  }, ACTIVITY_CHECK_MILLIS)
}

/** 停止连接活动看门狗。 */
function stopActivityWatchdog(): void {
  if (activityTimer !== undefined) {
    window.clearInterval(activityTimer)
    activityTimer = undefined
  }
}

/** 安排一次实时流重连。 */
function scheduleReconnect(): void {
  if (reconnectTimer) clearTimeout(reconnectTimer)
  reconnectTimer = setTimeout(() => {
    reconnectTimer = null
    openStream()
  }, RECONNECT_DELAY)
}

/** 关闭当前实时连接与重连定时器。 */
function stopStream(): void {
  streamAbort?.abort()
  streamAbort = null
  streaming.value = false
  stopActivityWatchdog()
  if (reconnectTimer) {
    clearTimeout(reconnectTimer)
    reconnectTimer = null
  }
}

/** 退化为轮询模式。 */
function startPolling(): void {
  if (pollMode.value || stopped) return
  stopStream()
  pollMode.value = true
  retryIndex = 0
  pollSuccessCount = 0
  void tick()
}

/** 轮询:执行一次刷新并在结束后按状态安排下一次。 */
async function tick(): Promise<void> {
  const ok = await refresh()
  if (stopped) return
  if (terminal.value && logFinished.value) return
  if (!ok) {
    pollSuccessCount = 0
    const delay = RETRY_DELAYS[Math.min(retryIndex, RETRY_DELAYS.length - 1)]
    retryIndex += 1
    schedule(delay)
    return
  }
  retryIndex = 0
  pollSuccessCount += 1
  // 轮询持续成功说明网络已恢复，主动尝试唤回实时通道，
  // 否则一次抖动就会让整个任务期间都停留在轮询上
  if (pollSuccessCount >= POLL_UPGRADE_AFTER) {
    pollSuccessCount = 0
    tryUpgradeStream()
    return
  }
  schedule(POLL_INTERVAL)
}

/**
 * 尝试从轮询切回实时通道。
 * 成功由 SSE 接管后续推送；失败会在 openStream 的 catch 里重新启动轮询，
 * 不会让页面失去继续刷新的能力。
 */
function tryUpgradeStream(): void {
  if (stopped || terminal.value) return
  pollMode.value = false
  openStream()
}

/** 安排下一次轮询。 */
function schedule(delay: number): void {
  clearTimer()
  if (stopped) return
  timer = setTimeout(() => void tick(), delay)
}

/** 清理轮询定时器。 */
function clearTimer(): void {
  if (timer) {
    clearTimeout(timer)
    timer = null
  }
}

/** 同时刷新执行详情与日志增量,返回本次是否成功。 */
async function refresh(): Promise<boolean> {
  if (loading.value) return true
  loading.value = true
  // 追平预算按「每次刷新」重新计算：轮询模式下日志只能靠这里补，
  // 若沿用页面生命周期累计值，预算一旦耗尽日志就再也不更新。
  caughtUpBytes = 0
  try {
    execution.value = await fetchReleaseExecution(releaseApplicationId, true)
    syncStatusTimer()
    if (execution.value?.versionNo) {
      breadcrumbStore.setLabel(breadcrumbKey, execution.value.versionNo)
    }
    connectionIssue.value = false
    // 状态不再是失败/超时时清空诊断缓存，避免成功任务残留旧诊断
    if (!canDiagnose.value) {
      diagnosis.value = null
      diagnosisError.value = ''
    }
    await loadDbScriptExecutions()
    await loadLogs()
    // 数据与 DOM 就绪后按消息跳转参数定位，仅首次生效
    void applyFocus()
    return true
  } catch (error) {
    connectionIssue.value = true
    if (!execution.value) {
      breadcrumbStore.clearLabel(breadcrumbKey)
      ElMessage.error(getRequestErrorMessage(error, '加载发布执行进度失败'))
    }
    return false
  } finally {
    loading.value = false
  }
}

/** 消息跳转定位是否已执行，避免轮询刷新反复滚动打断用户查看。 */
let focusApplied = false
/** 命中的失败主机主键，用于主机表格行高亮。 */
const highlightedHostId = ref<number | null>(null)
/** 失败原因区与数据库脚本面板的 DOM 引用，供跳转定位滚动使用。 */
const failureBlock = ref<HTMLElement | null>(null)
const dbScriptPanel = ref<HTMLElement | null>(null)

/** 消息跳转带来的定位类型，只接受 failure 与 db 两种。 */
const focusTarget = computed(() => {
  const raw = route.query.focus
  return typeof raw === 'string' ? raw : ''
})

/** 消息跳转带来的失败主机主键，非纯数字一律忽略。 */
const focusHostId = computed(() => {
  const raw = route.query.hostId
  return typeof raw === 'string' && /^\d+$/.test(raw) ? Number(raw) : null
})

/**
 * 按消息跳转参数定位到故障位置。
 * 失败消息滚动到失败原因区并高亮对应主机行，脚本消息滚动到数据库脚本面板。
 * 只执行一次：后续轮询刷新不再滚动，否则用户正在看日志时页面会被反复拉走。
 */
async function applyFocus(): Promise<void> {
  if (focusApplied) return
  const target = focusTarget.value
  if (target !== 'failure' && target !== 'db') return
  focusApplied = true
  await nextTick()
  if (target === 'failure') {
    highlightedHostId.value = focusHostId.value
    failureBlock.value?.scrollIntoView({ behavior: 'smooth', block: 'center' })
    return
  }
  dbScriptPanel.value?.scrollIntoView({ behavior: 'smooth', block: 'start' })
}

/** 命中消息定位的失败主机行高亮，其余行保持默认样式。 */
function hostRowClass({ row }: { row: ReleaseExecutionHost }): string {
  return highlightedHostId.value !== null && row.hostId === highlightedHostId.value ? 'host-row-focus' : ''
}

/**
 * keep-alive 复用组件时，再次从消息中心跳到同一条执行记录只会改变 query，
 * 这里重新应用定位参数，避免用户点开新消息却停在上一次的滚动位置。
 */
watch(
  () => `${route.query.focus ?? ''}:${route.query.hostId ?? ''}`,
  () => {
    focusApplied = false
    highlightedHostId.value = null
    void applyFocus()
  },
)

/** 加载本次发布触发的数据库脚本执行记录，供明细区与日志抽屉使用。 */
async function loadDbScriptExecutions(): Promise<void> {
  try {
    dbScriptExecutions.value = await fetchDbScriptExecutionsByRelease(releaseApplicationId)
    dbScriptLoadedCount = dbScriptExecutions.value.length
  } catch {
    // 脚本记录加载失败不影响发布进度展示
    dbScriptExecutions.value = []
    dbScriptLoadedCount = 0
  }
}

/** 打开数据库脚本执行日志抽屉。 */
function openDbScriptLog(execution: DbScriptExecution): void {
  dbLogExecution.value = execution
  dbLogVisible.value = true
}

/**
 * 从上次偏移量继续读取日志。
 * 刷新或首次进入时 offset 从 0 开始,长任务的历史日志可能很大,
 * 因此按累计字节预算追平,超出部分交给实时流继续补,避免首屏长时间空白。
 */
async function loadLogs(): Promise<void> {
  while (!logFinished.value && caughtUpBytes < MAX_CATCH_UP_BYTES) {
    const result = await fetchReleaseExecutionLogs(releaseApplicationId, logOffset.value, true)
    applyLog(result)
    caughtUpBytes += result.content.length
    if (!result.content) return
  }
}

/** 接收一段日志增量并更新读取偏移。 */
function applyLog(chunk: ReleaseExecutionLog): void {
  logOffset.value = chunk.nextOffset
  if (chunk.finished) logFinished.value = true
  if (chunk.content) {
    lastLogAt.value = Date.now()
    appendLog(chunk.content)
  }
}

/** 批量合并日志片段,合并到下一帧再写入视图,避免高频推送造成频繁重排。 */
function appendLog(content: string): void {
  pendingLog += content
  if (logFlushScheduled) return
  logFlushScheduled = true
  void nextTick(() => {
    logFlushScheduled = false
    if (!pendingLog) return
    pushLogChunks(pendingLog)
    pendingLog = ''
    scheduleScroll()
  })
}

/**
 * 追加日志块:按固定大小切块后只新增节点,并从最早的块开始裁剪。
 * 旧块文本保持不变,Vue 会跳过其 patch,避免每次推送都重建整段日志文本。
 */
function pushLogChunks(text: string): void {
  for (let start = 0; start < text.length; start += LOG_CHUNK_CHARS) {
    chunkSeq += 1
    const slice = text.slice(start, start + LOG_CHUNK_CHARS)
    logChunks.value.push({ id: chunkSeq, text: slice })
    logChars += slice.length
  }
  while (logChars > MAX_LOG_CHARS && logChunks.value.length > 1) {
    const removed = logChunks.value.shift()
    if (!removed) break
    logChars -= removed.text.length
  }
}

/** 合并同一帧内的多次滚动请求,避免高频 scrollHeight 读取触发强制布局。 */
function scheduleScroll(): void {
  if (!autoScroll.value || scrollFrame) return
  scrollFrame = window.requestAnimationFrame(() => {
    scrollFrame = 0
    const box = logBox.value
    if (box) box.scrollTop = box.scrollHeight
  })
}

/** 日志区域滚动到底部,仅在开启自动滚动时执行。 */
function scrollToBottom(): void {
  if (!autoScroll.value) return
  void nextTick(() => scheduleScroll())
}

/** 重新对齐服务端快照并恢复实时连接：取消执行后与用户手动兜底时复用。 */
async function manualRefresh(): Promise<void> {
  stopStream()
  clearTimer()
  pollMode.value = false
  retryIndex = 0
  pollSuccessCount = 0
  const ok = await refresh()
  if (stopped) return
  if (terminal.value && logFinished.value) return
  if (ok) openStream()
  else startPolling()
}

/** 请求取消发布,取消结果由后端状态推送确认。 */
async function cancel(): Promise<void> {
  try {
    await ElMessageBox.confirm(
      '取消后未开始的主机不再执行，正在执行的受控步骤会在当前步骤结束后停止。是否继续？',
      '确认取消发布',
      { type: 'warning', confirmButtonText: '确认取消', cancelButtonText: '继续发布' },
    )
  } catch {
    return
  }
  cancelling.value = true
  try {
    await cancelReleaseApplication(releaseApplicationId)
    ElMessage.success('已提交取消请求，执行器会在下一个检查点停止')
    await manualRefresh()
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '取消发布失败'))
  } finally {
    cancelling.value = false
  }
}

/** 复制当前日志到剪贴板。 */
async function copyLog(): Promise<void> {
  const text = logChunks.value.map((chunk) => chunk.text).join('')
  if (!text) {
    ElMessage.info('暂无可复制的日志')
    return
  }
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success('日志已复制')
  } catch {
    ElMessage.error('浏览器未授权剪贴板访问，请手动选择日志内容')
  }
}

/** 清空本地日志视图,不删除服务器日志,后续仍按当前偏移量续读。 */
function clearLogView(): void {
  logChunks.value = []
  logChars = 0
  ElMessage.success('已清空本地日志视图')
}

/** 下载本次执行的完整日志文件,便于本地留档或提交问题排查。 */
async function downloadLog(): Promise<void> {
  try {
    const blob = await downloadReleaseExecutionLog(releaseApplicationId, 'release')
    const url = URL.createObjectURL(blob)
    const anchor = document.createElement('a')
    anchor.href = url
    anchor.download = `${execution.value?.executionNo ?? `release-${releaseApplicationId}`}-release.log`
    document.body.appendChild(anchor)
    anchor.click()
    anchor.remove()
    URL.revokeObjectURL(url)
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '下载执行日志失败'))
  }
}

/** 正在下载发布包的主机,用于只在该行显示加载状态。 */
const downloadingHostId = ref<number | null>(null)

/** 下载本次发布实际使用的发布包,按主机逐台提供入口便于核对下发内容。 */
async function downloadPackage(hostId: number): Promise<void> {
  if (downloadingHostId.value !== null) return
  downloadingHostId.value = hostId
  try {
    const blob = await downloadReleasePackage(releaseApplicationId)
    const current = execution.value
    const name = [current?.versionNo, current?.packageName].filter(Boolean).join('-')
      || `release-${releaseApplicationId}`
    const url = URL.createObjectURL(blob)
    const anchor = document.createElement('a')
    anchor.href = url
    anchor.download = name
    document.body.appendChild(anchor)
    anchor.click()
    anchor.remove()
    URL.revokeObjectURL(url)
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '下载发布包失败'))
  } finally {
    downloadingHostId.value = null
  }
}

/** 正在发起回滚,避免重复点击生成多条回滚记录。 */
const rollingBack = ref(false)

/**
 * 回滚到当前记录:重新部署该版本使用的发布包。
 * 回滚会生成一条新的发布记录并立即执行,成功后跳转到新记录的执行进度页。
 */
async function rollback(): Promise<void> {
  const current = execution.value
  if (!current || rollingBack.value) return
  try {
    await ElMessageBox.confirm(
      `将把 ${current.versionNo} 使用的发布包重新部署到 ${current.environmentName} 环境。\n`
        + '回滚会执行一次完整发布流程：先备份当前版本，再替换文件、重启并做健康检查。',
      `确认回滚至 ${current.versionNo}`,
      { type: 'warning', confirmButtonText: '开始回滚', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  rollingBack.value = true
  let created: ReleaseApplication | null = null
  try {
    created = await rollbackReleaseApplication(releaseApplicationId)
    await executeReleaseApplication(created.id)
    ElMessage.success(`已发起回滚，新版本 ${created.versionNo}`)
    void router.push({ name: 'release-application-execution', params: { id: created.id } })
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '回滚失败'))
    // 记录已生成但执行未发起时,跳转到该记录,避免回滚记录在页面上无处可寻
    if (created) void router.push({ name: 'release-application-execution', params: { id: created.id } })
    else await refresh()
  } finally {
    rollingBack.value = false
  }
}

/**
 * 生成智能诊断。结果在页面内缓存：已有结果时直接复用，避免重复调用模型浪费资源；
 * 传 force=true 时清除旧结果重新诊断，供用户主动刷新。
 */
async function diagnose(force = false): Promise<void> {
  if (diagnosing.value) return
  if (diagnosis.value && !force) return
  diagnosing.value = true
  diagnosisError.value = ''
  diagnosis.value = null
  try {
    diagnosis.value = await fetchReleaseAiDiagnosis(releaseApplicationId)
  } catch (error) {
    diagnosisError.value = getRequestErrorMessage(error, '智能诊断失败，请稍后重试')
  } finally {
    diagnosing.value = false
  }
}

/** 返回发布申请列表;优先回到进入时的来源列表,导航异常时给出明确提示。 */
function goBack(): void {
  const parent = route.meta.breadcrumb?.parent
  if (!parent) {
    return
  }
  const source = breadcrumbStore.getSource(breadcrumbKey, parent)
  void router.push(source ? { name: source.name, query: source.query } : { name: parent }).catch(() => {
    ElMessage.error('返回发布申请失败，请刷新页面后重试')
  })
}

/** 步骤条状态映射。 */
function stepStatus(status: string): 'success' | 'process' | 'error' | 'wait' {
  if (status === '成功' || status === '跳过') return 'success'
  if (status === '执行中') return 'process'
  if (status === '失败' || status === '超时' || status === '已取消') return 'error'
  return 'wait'
}

/** 步骤是否处于失败类终态。 */
function isStepFailed(status: string): boolean {
  return status === '失败' || status === '超时' || status === '已取消'
}

/** 数据库脚本失败但不阻断主机部署，按蓝色提示，不按红色错误处理。 */
function isDbNonBlockingFailure(step: ReleaseExecutionStep): boolean {
  return step.code === 'DB_MIGRATION' && (execution.value?.dbScripts?.failedCount ?? 0) > 0
}

/** 蛇形步骤条专用配色：待执行灰、成功绿、执行中蓝、失败红、数据库脚本失败蓝。 */
type SnakeTone = 'success' | 'process' | 'error' | 'wait' | 'dbwarning'
function snakeTone(step: ReleaseExecutionStep): SnakeTone {
  if (isDbNonBlockingFailure(step)) return 'dbwarning'
  return stepStatus(step.status)
}

/** 步骤状态展示文案：数据库脚本失败但不阻断时给出更准确的说明。 */
function snakeStatusText(step: ReleaseExecutionStep): string {
  return isDbNonBlockingFailure(step) ? '脚本失败' : step.status
}

/** 状态标签类型。 */
function tagType(status: string): 'success' | 'warning' | 'danger' | 'info' | 'primary' {
  if (status === '成功') return 'success'
  if (status === '失败' || status === '超时') return 'danger'
  if (status === '执行中') return 'primary'
  if (status === '待排队') return 'warning'
  if (status === '未执行') return 'info'
  return 'info'
}

/**
 * 主机状态展示：发布已进入终态但主机仍停在「待排队」的历史记录统一显示为「未执行」。
 * 发布在打包、前检查等前置阶段失败时主机根本没开始部署，既不是失败也不是还在排队；
 * 后端新写入的数据本身已标记为未执行，这里主要兼容改造前的历史记录。
 */
function hostDisplayStatus(status: string): string {
  if (status === '待排队' && terminal.value) return '未执行'
  return status
}

/** 耗时展示。 */
function formatDuration(seconds: number | null | undefined): string {
  if (seconds === null || seconds === undefined) return '-'
  if (seconds < 60) return `${seconds} 秒`
  const minutes = Math.floor(seconds / 60)
  const rest = seconds % 60
  return rest === 0 ? `${minutes} 分` : `${minutes} 分 ${rest} 秒`
}

/** 主机当前步骤展示,兼容历史数据只保存编码的情况。 */
function hostStepText(step: string | null, stepName: string | null): string {
  if (!step) return '-'
  return stepName && stepName !== step ? `${stepName}` : step
}

/** 备份路径的父目录部分,列宽不足时优先让出这段空间,保证目录名可见。 */
function backupPrefix(path: string): string {
  const index = path.lastIndexOf('/')
  return index < 0 ? '' : path.slice(0, index + 1)
}

/** 备份目录名,新记录为发布版本号,历史记录可能仍是执行编号。 */
function backupName(path: string): string {
  const index = path.lastIndexOf('/')
  return index < 0 ? path : path.slice(index + 1)
}

/** 判断备份目录名是否仍在沿用执行编号,用于在提示里说明历史命名。 */
function backupNamedByExecutionNo(path: string): boolean {
  const executionNo = execution.value?.executionNo
  return !!executionNo && backupName(path) === executionNo
}
</script>

<template>
  <main class="execution-page">
    <div class="page-toolbar">
      <el-button :icon="ArrowLeft" text class="back-button" @click="goBack">返回发布申请</el-button>
      <div class="header-actions">
        <el-button v-if="execution && !terminal" type="danger" plain :loading="cancelling" @click="cancel">取消执行</el-button>
        <el-button
          v-if="execution && execution.status === '成功'"
          type="warning"
          :loading="rollingBack"
          @click="rollback"
        >回滚</el-button>
      </div>
    </div>

    <el-alert
      v-if="connectionIssue"
      class="connection-alert"
      type="warning"
      show-icon
      :closable="false"
      title="实时连接已中断，正在用轮询继续同步"
      description="页面会继续以轮询方式刷新进度与日志；若已执行完成，可点击刷新查看最终结果。"
    />

    <el-empty v-if="!execution && !loading" description="暂无执行记录，请先在发布申请列表发起执行" />

    <template v-if="execution">
      <section class="execution-panel">
        <div class="panel-heading">
          <h2>发布摘要</h2>
          <div class="status-area">
            <el-tag v-if="execution.taskType === 'ROLLBACK'" type="warning" effect="plain">回滚发布</el-tag>
            <el-tag :type="tagType(execution.status)">{{ execution.status }}</el-tag>
            <span v-if="execution.currentStepName && !terminal" class="current-step">
              <el-icon class="is-loading"><Loading /></el-icon>
              当前步骤：{{ execution.currentStepName }}
            </span>
          </div>
        </div>
        <div class="progress-block">
          <div class="progress-head">
            <p class="progress-value">
              <strong>{{ progressPercentage }}<small>%</small></strong>
              <span>执行进度</span>
            </p>
            <p class="progress-meta">
              成功 {{ execution.successHostCount }} / {{ execution.hostCount }} 台
              <template v-if="execution.failedHostCount > 0">，失败 {{ execution.failedHostCount }} 台</template>
            </p>
          </div>
          <div class="progress-track">
            <span class="progress-fill" :class="progressTone" :style="{ width: `${progressPercentage}%` }" />
          </div>
        </div>
        <dl class="summary-grid">
          <div>
            <dt>版本</dt>
            <dd>
              {{ execution.versionNo }}
              <span v-if="execution.taskType === 'ROLLBACK'" class="rollback-hint">
                回滚至 {{ shortVersion(execution.rollbackFromVersion, execution.versionNo) }}
              </span>
            </dd>
          </div>
          <div><dt>应用 / 环境</dt><dd>{{ execution.applicationName }} / {{ execution.environmentName }}</dd></div>
          <div><dt>发布配置</dt><dd>{{ execution.deploymentConfigName || '-' }}</dd></div>
          <div><dt>发布包</dt><dd class="ellipsis" :title="execution.packageName || ''">{{ execution.packageName || '在线打包待生成' }}</dd></div>
          <div><dt>发布包来源</dt><dd>{{ execution.packageSourceLabel }}</dd></div>
          <div><dt>执行编号</dt><dd class="ellipsis" :title="execution.executionNo || ''">{{ execution.executionNo || '-' }}</dd></div>
          <div><dt>开始时间</dt><dd>{{ formatDateTime(execution.startTime) }}</dd></div>
          <div><dt>结束时间</dt><dd>{{ formatDateTime(execution.endTime) }}</dd></div>
          <div><dt>耗时</dt><dd>{{ formatDuration(execution.durationSeconds) }}</dd></div>
        </dl>
        <div v-if="execution.failureReason || canDiagnose" ref="failureBlock" class="failure-block">
          <div class="failure-reason">
            <el-icon class="failure-icon"><WarningFilled /></el-icon>
            <span class="failure-text"><strong class="failure-label">失败原因：</strong>{{ execution.failureReason }}</span>
            <el-button
              v-if="canDiagnose"
              class="diagnose-button"
              link
              :loading="diagnosing"
              @click="diagnose(!!diagnosis)"
            >
              <Sparkles class="diagnose-spark" :size="15" :stroke-width="2.2" />
              <span>{{ diagnosis ? '重新诊断' : 'AI 诊断' }}</span>
            </el-button>
          </div>
          <div v-if="diagnosing || diagnosis || diagnosisError" class="diagnosis-result">
            <div v-if="diagnosing" class="diagnosis-loading">
              <el-icon class="is-loading"><Loading /></el-icon>
              <span>正在分析失败原因…</span>
            </div>
            <template v-else-if="diagnosis">
              <div class="diagnosis-title">
                <el-icon><MagicStick /></el-icon>
                <span>诊断结果</span>
              </div>
              <p class="diagnosis-summary">{{ diagnosis.summary }}</p>
              <ol v-if="diagnosis.actions.length" class="diagnosis-actions">
                <li v-for="(action, index) in diagnosis.actions" :key="index">{{ action }}</li>
              </ol>
              <p class="diagnosis-note">AI 生成，仅供参考，请以日志和现场为准</p>
            </template>
            <div v-else-if="diagnosisError" class="diagnosis-error">
              <el-icon><WarningFilled /></el-icon>
              <span>{{ diagnosisError }}</span>
            </div>
          </div>
        </div>
      </section>

      <section class="execution-panel">
        <div class="panel-heading">
          <h2>执行步骤</h2>
          <div class="status-area">
            <span class="step-summary">{{ completedStepCount }}/{{ execution.steps.length }} 步已完成</span>
          </div>
        </div>

        <div class="steps-snake" :style="snakeGridStyle">
          <div class="snake-line snake-line--top">
            <div
              v-for="item in row1Items"
              :key="item.step.code"
              class="snake-step"
              :style="{ gridColumn: item.column }"
            >
              <span v-if="item.linkTone" class="snake-band" :class="`is-${item.linkTone}`" />
              <span class="snake-node" :class="`is-${snakeTone(item.step)}`">
                <el-icon v-if="snakeTone(item.step) === 'process'" class="is-loading snake-node-loading"><Loading /></el-icon>
                <template v-else>{{ item.number }}</template>
              </span>
              <span class="snake-name">{{ item.step.name }}</span>
              <span class="snake-status" :class="`is-${snakeTone(item.step)}`">{{ snakeStatusText(item.step) }}</span>
            </div>
          </div>

          <div v-if="row2Items.length" class="snake-turn" :class="`is-${turnTone}`" :style="snakeTurnStyle">
            <span class="snake-turn-arrow" />
          </div>

          <div v-if="row2Items.length" class="snake-line snake-line--bottom">
            <div
              v-for="item in row2Items"
              :key="item.step.code"
              class="snake-step"
              :style="{ gridColumn: item.column }"
            >
              <span v-if="item.linkTone" class="snake-band" :class="`is-${item.linkTone}`" />
              <span class="snake-node" :class="`is-${snakeTone(item.step)}`">
                <el-icon v-if="snakeTone(item.step) === 'process'" class="is-loading snake-node-loading"><Loading /></el-icon>
                <template v-else>{{ item.number }}</template>
              </span>
              <span class="snake-name">{{ item.step.name }}</span>
              <span class="snake-status" :class="`is-${snakeTone(item.step)}`">{{ snakeStatusText(item.step) }}</span>
            </div>
          </div>
        </div>
      </section>

      <section v-if="execution.dbScripts && execution.dbScripts.total > 0" ref="dbScriptPanel" class="execution-panel">
        <div class="panel-heading">
          <h2>数据库脚本</h2>
          <div class="status-area">
            <el-tag size="small" type="info" effect="plain">共 {{ execution.dbScripts.total }} 条</el-tag>
            <el-tag size="small" type="success" effect="plain">成功 {{ execution.dbScripts.successCount }}</el-tag>
            <el-tag v-if="execution.dbScripts.failedCount > 0" size="small" type="danger" effect="plain">失败 {{ execution.dbScripts.failedCount }}</el-tag>
          </div>
        </div>
        <el-alert
          v-if="execution.dbScripts.failedCount > 0"
          type="warning"
          show-icon
          :closable="false"
          title="数据库脚本执行失败，但主机部署仍会继续"
          description="请到「数据库脚本」菜单修改失败脚本后重新执行；本次发布日志中可查看脚本失败详情。"
        />
        <el-table :data="execution.dbScripts.items" empty-text="暂无脚本执行记录">
          <el-table-column label="脚本日期" min-width="130">
            <template #default="{ row }">{{ row.scriptDate || '-' }}</template>
          </el-table-column>
          <el-table-column label="状态" width="100">
            <template #default="{ row }"><el-tag size="small" :type="row.status === '成功' ? 'success' : 'danger'">{{ row.status }}</el-tag></template>
          </el-table-column>
          <el-table-column prop="resultMessage" label="结果说明" min-width="220" show-overflow-tooltip />
          <el-table-column label="操作" width="110" fixed="right">
            <template #default="{ row }">
              <el-button
                text
                type="primary"
                size="small"
                :icon="Document"
                :disabled="!dbScriptExecutions.find((item) => item.id === row.executionId)"
                @click="openDbScriptLog(dbScriptExecutions.find((item) => item.id === row.executionId)!)"
              >
                查看日志
              </el-button>
            </template>
          </el-table-column>
        </el-table>
      </section>

      <section class="execution-panel">
        <div class="panel-heading">
          <h2>主机进度</h2>
        </div>
        <el-table :data="execution.hosts" empty-text="暂无目标主机" :row-class-name="hostRowClass">
          <el-table-column prop="hostName" label="主机" min-width="130" />
          <el-table-column prop="hostAddress" label="地址" min-width="140" />
          <el-table-column label="状态" width="110">
            <template #default="{ row }">
              <span class="host-status">
                <el-icon v-if="row.status === '执行中'" class="is-loading"><Loading /></el-icon>
                <el-tag size="small" :type="tagType(hostDisplayStatus(row.status))">
                  {{ hostDisplayStatus(row.status) }}
                </el-tag>
              </span>
            </template>
          </el-table-column>
          <el-table-column label="当前步骤" min-width="150">
            <template #default="{ row }">
              <span class="host-status">
                <el-icon v-if="row.status === '执行中' && row.currentStep" class="is-loading">
                  <Loading />
                </el-icon>
                {{ row.status === '成功' ? '已完成' : hostStepText(row.currentStep, row.currentStepName) }}
              </span>
            </template>
          </el-table-column>
          <el-table-column label="耗时" width="110">
            <template #default="{ row }">{{ formatDuration(row.durationSeconds) }}</template>
          </el-table-column>
          <el-table-column label="备份目录" min-width="210">
            <template #header>
              <el-tooltip
                content="备份目录位于部署根目录下的 .verflow-backup 中，目录名取本次发布版本号；版本号命名规则生效前的历史记录保留执行当时的目录名。"
                placement="top"
              >
                <span class="column-hint">备份目录</span>
              </el-tooltip>
            </template>
            <template #default="{ row }">
              <el-tooltip v-if="row.backupPath" placement="top">
                <template #content>
                  <div>{{ row.backupPath }}</div>
                  <div v-if="backupNamedByExecutionNo(row.backupPath)" class="tooltip-note">
                    该记录执行于版本号命名规则之前，目录名按执行编号生成
                  </div>
                </template>
                <span class="backup-path mono">
                  <span class="backup-prefix">{{ backupPrefix(row.backupPath) }}</span>
                  <span class="backup-name">{{ backupName(row.backupPath) }}</span>
                </span>
              </el-tooltip>
              <span v-else class="backup-empty">-</span>
            </template>
          </el-table-column>
          <el-table-column prop="failureReason" label="失败原因" min-width="200" show-overflow-tooltip />
          <el-table-column label="操作" width="110" fixed="right">
            <template #default="{ row }">
              <el-tooltip
                :disabled="!!execution.packageName"
                content="在线打包尚未生成发布包，暂不能下载"
                placement="top"
              >
                <span class="download-cell">
                  <el-button
                    text
                    type="primary"
                    size="small"
                    :icon="Download"
                    :disabled="!execution.packageName"
                    :loading="downloadingHostId === row.hostId"
                    @click="downloadPackage(row.hostId)"
                  >
                    下载包
                  </el-button>
                </span>
              </el-tooltip>
            </template>
          </el-table-column>
        </el-table>
      </section>

      <section class="execution-panel log-panel">
        <div class="panel-heading">
          <h2>执行日志</h2>
          <div class="log-actions">
            <el-checkbox v-model="autoScroll" @change="() => scrollToBottom()">自动滚动</el-checkbox>
            <el-button :icon="CopyDocument" text size="small" @click="copyLog">复制</el-button>
            <el-button :icon="Download" text size="small" @click="downloadLog">下载</el-button>
            <el-button :icon="Delete" text size="small" @click="clearLogView">清空视图</el-button>
          </div>
        </div>
        <div v-if="running" class="log-runtime">
          <span class="log-runtime-dot" />
          <span>正在执行<template v-if="execution?.currentStepName">：{{ execution.currentStepName }}</template></span>
          <span>已运行 {{ formatDuration(liveElapsedSeconds) }}</span>
          <span v-if="logSilentTooLong" class="log-runtime-wait">
            已 {{ logSilentSeconds }} 秒无新日志，任务仍在执行，等待进程输出…
          </span>
          <span v-else-if="lastLogAt > 0">最近收到日志 {{ logSilentSeconds }} 秒前</span>
          <span v-else>等待日志输出…</span>
        </div>
        <div ref="logBox" class="execution-log">
          <pre v-if="logChunks.length"><span v-for="chunk in logChunks" :key="chunk.id">{{ chunk.text }}</span></pre>
          <p v-else class="log-empty">等待日志输出…</p>
        </div>
        <p v-if="terminal && logFinished" class="log-hint">执行已结束，日志读取完成。</p>
      </section>
    </template>

    <DbScriptLogDrawer v-model="dbLogVisible" :execution="dbLogExecution" :script="null" />
  </main>
</template>

<style scoped>
.execution-page { min-height: calc(100vh - 64px); padding: 24px 32px 44px; }
.page-toolbar { display: flex; align-items: center; justify-content: space-between; gap: 16px; width: min(100%, 1240px); margin: 0 auto 12px; }
.back-button { padding: 0 4px; color: #5b6678; font-size: 13px; }
.back-button:hover { color: #2563eb; }
.header-actions { display: flex; align-items: center; gap: 10px; flex-shrink: 0; }
.connection-alert { width: min(100%, 1240px); margin: 0 auto 16px; }
.execution-panel { width: min(100%, 1240px); margin: 0 auto 18px; padding: 22px 28px 26px; border: 1px solid #e5eaf2; border-radius: 8px; background: #fff; }
.panel-heading { display: flex; align-items: center; justify-content: space-between; gap: 16px; margin: 0 0 20px; padding-bottom: 14px; border-bottom: 1px solid #edf0f5; }
.panel-heading h2 { margin: 0; color: #172033; font-size: 18px; font-weight: 600; }
.status-area { display: flex; align-items: center; gap: 10px; }
.current-step { display: inline-flex; align-items: center; gap: 5px; color: #718096; font-size: 12px; }
.current-step .el-icon { color: #409eff; }
.progress-block { margin: 0 0 4px; padding: 14px 16px 16px; border: 1px solid #eef2f7; border-radius: 8px; background: linear-gradient(180deg, #f9fbfd, #f3f7fc); }
.progress-head { display: flex; align-items: center; justify-content: space-between; gap: 16px; margin-bottom: 10px; }
.progress-value { display: flex; align-items: baseline; gap: 8px; margin: 0; }
.progress-value strong { color: #1d4ed8; font-size: 22px; font-weight: 650; line-height: 1; letter-spacing: -0.02em; }
.progress-value small { margin-left: 1px; font-size: 12px; font-weight: 600; }
.progress-value span { color: #94a3b8; font-size: 12px; }
.progress-meta { margin: 0; color: #64748b; font-size: 12px; }
.progress-track { display: flex; height: 8px; overflow: hidden; border-radius: 999px; background: #e3e9f2; box-shadow: inset 0 1px 2px rgba(15, 23, 42, 0.05); }
.progress-fill { display: block; height: 100%; border-radius: 999px; transition: width 0.45s ease; }
.progress-fill.is-running { background-image: repeating-linear-gradient(45deg, rgba(255, 255, 255, 0.28) 0 6px, transparent 6px 12px), linear-gradient(90deg, #60a5fa, #2563eb); background-size: 24px 100%, 100% 100%; animation: progress-stripes 1.1s linear infinite; }
.progress-fill.is-success { background: linear-gradient(90deg, #4ade80, #16a34a); }
.progress-fill.is-failed { background: linear-gradient(90deg, #f87171, #dc2626); }
.progress-fill.is-cancelled { background: linear-gradient(90deg, #cbd5e1, #94a3b8); }
@keyframes progress-stripes { to { background-position: 24px 0, 0 0; } }
.summary-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 16px 28px; margin: 16px 0 0; padding-top: 16px; border-top: 1px solid #f0f3f8; }
.summary-grid dt { color: #8a94a6; font-size: 12px; margin-bottom: 5px; letter-spacing: 0.01em; }
.summary-grid dd { margin: 0; color: #1f2937; font-size: 13px; font-weight: 500; }
.rollback-hint { margin-left: 8px; padding: 1px 6px; border-radius: 4px; background: #fff7e6; color: #d97706; font-size: 12px; font-weight: 500; }
.ellipsis { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.column-hint { border-bottom: 1px dashed #cbd5e1; cursor: help; }
.backup-path { display: inline-flex; align-items: baseline; max-width: 100%; }
.backup-prefix { flex: 0 0 auto; color: #9aa5b5; }
.backup-name { flex: 0 1 auto; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: #1f2937; font-weight: 600; }
.backup-empty { color: #a8b0bd; }
.tooltip-note { margin-top: 4px; color: #cbd5e1; font-size: 12px; }
.failure-block { margin-top: 16px; }
/* 消息跳转定位的失败主机：淡红底 + 左侧红条，便于在长列表里一眼找到。 */
:deep(.host-row-focus > td) { background: #fef2f2; }
:deep(.host-row-focus > td:first-child) { box-shadow: inset 3px 0 0 #ef4444; }
.failure-reason { display: flex; align-items: center; gap: 7px; margin: 0; padding: 10px 12px; border-left: 3px solid #ef4444; border-radius: 4px; background: #f8fafc; color: #334155; font-size: 13px; line-height: 1.5; }
.failure-text { flex: 1; }
.failure-label { color: #dc2626; font-weight: 600; }
.failure-icon { flex-shrink: 0; font-size: 14px; color: #ef4444; }
.diagnose-button { flex-shrink: 0; margin-left: 8px; padding: 4px 6px; height: auto; gap: 8px; font-size: 13px; font-weight: 500; color: #3b82f6; }
.diagnose-spark { color: #3b82f6; margin-right: 2px; }
.diagnosis-loading { display: inline-flex; align-items: center; gap: 6px; color: #2563eb; font-size: 13px; }
.diagnosis-result { margin-top: 12px; padding: 14px 16px; border: 1px solid #dbeafe; border-radius: 8px; background: #f8fbff; }
.diagnosis-title { display: flex; align-items: center; gap: 6px; margin-bottom: 10px; color: #2563eb; font-size: 13px; font-weight: 600; }
.diagnosis-summary { margin: 0 0 10px; color: #1e293b; font-size: 13px; line-height: 1.6; }
.diagnosis-actions { margin: 0; padding-left: 20px; color: #475569; font-size: 13px; line-height: 1.8; }
.diagnosis-note { margin: 12px 0 0; padding-top: 10px; border-top: 1px solid #e2e8f0; color: #94a3b8; font-size: 12px; }
.diagnosis-error { display: flex; align-items: center; gap: 6px; margin-top: 10px; padding: 9px 12px; border: 1px solid #fecaca; border-radius: 6px; background: #fef2f2; color: #b91c1c; font-size: 12px; }
.step-summary { margin-right: 2px; color: #8a94a6; font-size: 12px; }
/* 进度带舞台：极浅底色 + 细描边，右侧留出弯道空间 */
.steps-snake {
  position: relative;
  padding: 18px 64px 16px 16px;
  border: 1px solid #e9eef6;
  border-radius: 16px;
  background: linear-gradient(180deg, #f8fafc 0%, #ffffff 58%);
}
.snake-line { display: grid; grid-template-columns: repeat(var(--snake-cols, 6), minmax(0, 1fr)); }
.snake-line--bottom { margin-top: 36px; }
.snake-step { position: relative; display: flex; flex-direction: column; align-items: center; height: 78px; }
/*
 * 连接段：用 color 定义颜色，方便箭头直接用 currentColor 继承。
 * 带宽在下一个节点前收住（留出 26px 给箭头），箭头尖端正好抵住下一个节点左边缘，
 * 避免出现"带子穿过箭头"的重叠观感。
 */
.snake-band { position: absolute; top: 12px; left: 50%; width: calc(100% - 26px); height: 6px; background: currentColor; color: #dee6f1; }
.snake-band.is-success { color: #22c55e; }
/*
 * 执行中的连接带复用顶部总进度条的流动斜纹：白色斜纹在蓝色渐变底上循环平移，
 * 24px 为一个循环（斜纹周期 12px × 2），与 .progress-fill.is-running 的节奏一致。
 */
.snake-band.is-process {
  color: #60a5fa;
  background-image: repeating-linear-gradient(45deg, rgba(255, 255, 255, 0.32) 0 6px, transparent 6px 12px),
    linear-gradient(90deg, #60a5fa, #2563eb);
  background-size: 24px 100%, 100% 100%;
  animation: snake-stripes 1.1s linear infinite;
}
.snake-band.is-error { color: #f87171; }
.snake-band.is-dbwarning { color: #60a5fa; }
/* 第二行从右往左执行，斜纹与箭头一起反向流动 */
.snake-line--bottom .snake-band.is-process {
  background-image: repeating-linear-gradient(-45deg, rgba(255, 255, 255, 0.32) 0 6px, transparent 6px 12px),
    linear-gradient(270deg, #60a5fa, #2563eb);
  animation-name: snake-stripes-reverse;
}
@keyframes snake-stripes { to { background-position: 24px 0, 0 0; } }
@keyframes snake-stripes-reverse { to { background-position: -24px 0, 0 0; } }
/* 箭头取渐变中段颜色，避免与条纹带子左端颜色不一致 */
.snake-band.is-process::after { color: #3b82f6; }
/* 箭头贴着下一个节点尾部，尺寸比 6px 带子大一圈才看得清方向 */
.snake-band::after {
  content: ''; position: absolute; top: 50%; right: -10px;
  width: 0; height: 0; transform: translateY(-50%);
  border-top: 7px solid transparent;
  border-bottom: 7px solid transparent;
  border-left: 10px solid currentColor;
}
/* 第二行从右向左，箭头改到段首、指向左，同样抵住左侧节点右边缘 */
.snake-line--bottom .snake-band { left: calc(50% + 26px); width: calc(100% - 41px); }
.snake-line--bottom .snake-band::after {
  left: -10px; right: auto;
  border-left: none;
  border-right: 10px solid currentColor;
}
/* 节点：白底 + 状态色描边（不整块填色），在粗色带上形成清晰的白色节点 */
.snake-node {
  position: relative; z-index: 2;
  display: inline-flex; align-items: center; justify-content: center;
  width: 30px; height: 30px; margin-bottom: 9px;
  border: 2.5px solid #dbe3ee; border-radius: 50%;
  background: #fff; color: #a5b0c0;
  font-size: 12px; font-weight: 700; line-height: 1;
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.04);
  transition: border-color 0.2s ease, box-shadow 0.2s ease;
}
.snake-node.is-success { border-color: #22c55e; color: #15803d; }
.snake-node.is-process {
  border-color: #3b82f6; color: #2563eb;
  animation: snake-breathe 2s ease-in-out infinite;
}
.snake-node.is-error { border-color: #ef4444; color: #dc2626; box-shadow: 0 0 0 4px rgba(239, 68, 68, 0.10); }
/* 数据库脚本失败但不阻断部署：仍用蓝色提示，区别于真正的发布失败 */
.snake-node.is-dbwarning { border-color: #3b82f6; color: #2563eb; }
@keyframes snake-breathe {
  0%, 100% { box-shadow: 0 0 0 4px rgba(59, 130, 246, 0.12); }
  50% { box-shadow: 0 0 0 9px rgba(59, 130, 246, 0.02); }
}
/* 执行中直接在圆圈内转圈，不再额外挂右上角图标 */
.snake-node-loading { font-size: 14px; }
.snake-name { color: #334155; font-size: 12.5px; font-weight: 600; line-height: 18px; white-space: nowrap; }
/* 状态文案降低饱和度：成功不再抢绿色，只保留执行中/失败的强调 */
.snake-status { margin-top: 3px; color: #a2abb9; font-size: 11px; line-height: 16px; }
.snake-status.is-success { color: #4f9d73; }
.snake-status.is-process { color: #2563eb; font-weight: 600; }
.snake-status.is-error { color: #dc2626; }
.snake-status.is-dbwarning { color: #2563eb; }
/*
 * 最后一列右端向下绕到下一行首项，形成蛇形链路。
 * 高度按两行节点中心距计算：18(padding-top) + 78(行高) + 36(行距) + 15(半径) = 147，
 * 减去顶部水平段中心 33，再加半个带高 3，得到 120。
 * 弯道拆成上下两段画：底段从箭头底边（12px）才开始，箭头左侧不再有横线穿过，
 * 箭头才是这条带子真正的终点。
 */
.snake-turn {
  position: absolute; top: 30px; width: 64px; height: 120px;
  color: #dee6f1;
}
/* 上半段：顶部横线 + 右上圆角 + 右侧竖线 */
.snake-turn::before {
  content: ''; position: absolute; left: 0; top: 0; width: 100%; height: calc(50% + 6px);
  box-sizing: border-box;
  border-top: 6px solid currentColor;
  border-right: 6px solid currentColor;
  border-top-right-radius: 26px;
}
/* 下半段：右侧竖线 + 右下圆角 + 底部横线，左侧 12px 留给箭头 */
.snake-turn::after {
  content: ''; position: absolute; right: 0; bottom: 0; left: 12px; height: calc(50% + 6px);
  box-sizing: border-box;
  border-right: 6px solid currentColor;
  border-bottom: 6px solid currentColor;
  border-bottom-right-radius: 26px;
}
/*
 * 箭头与上行、下方连接段用同一套尺寸（10×14），尖端抵住下一行首节点右边缘。
 * 垂直方向必须与底部横线同心：箭头高 14px、横线高 6px，下边缘探出 (14-6)/2 = 4px，
 * 因此 bottom: -4px；水平方向 left: 2px 让箭头尾端正好接上 left: 12px 起的横线。
 */
.snake-turn-arrow {
  position: absolute; left: 2px; bottom: -4px;
  width: 0; height: 0;
  border-top: 7px solid transparent;
  border-bottom: 7px solid transparent;
  border-right: 10px solid currentColor;
}
.snake-turn.is-success { color: #22c55e; }
/* 弯道用边框绘制，无法直接挂斜纹；执行中改为轻微明暗呼吸，与流动带子保持同步节奏 */
.snake-turn.is-process { color: #60a5fa; animation: snake-turn-flow 1.1s ease-in-out infinite; }
@keyframes snake-turn-flow {
  0%, 100% { opacity: 1; }
  50% { opacity: 0.55; }
}
.snake-turn.is-error { color: #f87171; }
.snake-turn.is-dbwarning { color: #60a5fa; }
.host-status { display: inline-flex; align-items: center; gap: 6px; color: #4b5563; font-size: 13px; }
.host-status .el-icon { color: #409eff; }
.download-cell { display: inline-flex; }
.log-actions { display: flex; align-items: center; gap: 6px; }
.log-runtime { display: flex; flex-wrap: wrap; align-items: center; gap: 6px 14px; margin: 0 0 10px; color: #64748b; font-size: 12px; }
.log-runtime-dot { width: 7px; height: 7px; flex-shrink: 0; border-radius: 50%; background: #3b82f6; animation: log-runtime-pulse 1.4s ease-in-out infinite; }
.log-runtime-wait { color: #b45309; }
@keyframes log-runtime-pulse { 0%, 100% { opacity: 1; } 50% { opacity: 0.35; } }
.execution-log { max-height: 420px; overflow: auto; padding: 14px; border-radius: 6px; background: #111827; }
.execution-log pre { margin: 0; color: #d1fae5; font: 12px/1.7 Consolas, Monaco, monospace; white-space: pre-wrap; word-break: break-all; }
.log-empty { margin: 0; color: #9ca3af; font-size: 12px; }
.log-hint { margin: 12px 0 0; color: #94a3b8; font-size: 12px; }
.mono { font-family: Consolas, Monaco, monospace; font-size: 12px; color: #4b5563; display: inline-block; max-width: 100%; }
@media (max-width: 1000px) {
  .snake-name { font-size: 11px; }
}
@media (max-width: 900px) {
  .execution-page { padding: 20px 16px 32px; }
  .page-toolbar { flex-direction: column; align-items: flex-start; gap: 10px; }
  .header-actions { flex-wrap: wrap; }
  .execution-panel { padding: 18px 16px 20px; }
  .summary-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  /* 窄屏收窄弯道，避免顶到面板内边距 */
  .snake-turn { width: 56px; }
  .snake-turn::before { border-top-right-radius: 22px; }
  .snake-turn::after { border-bottom-right-radius: 22px; }
}
@media (max-width: 640px) {
  .summary-grid { grid-template-columns: 1fr; }
  .progress-head { flex-direction: column; align-items: flex-start; gap: 6px; }
  .snake-turn { width: 44px; }
  .snake-turn::before { border-top-right-radius: 18px; }
  .snake-turn::after { border-bottom-right-radius: 18px; }
  .snake-name { font-size: 10.5px; }
}
</style>
