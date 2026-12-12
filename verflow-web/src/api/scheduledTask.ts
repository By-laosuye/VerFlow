import http from '@/api/http'
import type { PageResponse } from '@/api/application'

/**
 * 跳过全局加载遮罩的请求配置：轮询与局部刷新由页面自身 loading 承接。
 * 值必须与 http.ts 的 SILENT_LOADING_HEADER 保持一致。
 */
const SILENT_LOADING_CONFIG = { headers: { 'X-Silent-Loading': 'true' } } as const

/** 定时任务类型编码,与后端处理器 supports 声明保持一致。 */
export type ScheduledTaskTypeCode = 'RELEASE_PUBLISH' | 'RELEASE_DELETE'

/** 定时任务列表与详情。调度状态与业务状态分列,前端不自行推导。 */
export interface ScheduledTask {
  id: number
  taskNo: string
  taskType: string
  taskTypeLabel: string
  title: string
  /** 历史单次任务字段,V3 周期任务为空。 */
  bizType: string | null
  bizId: number | null
  scheduledTime: string | null
  /** Cron 时间表达式,Spring 6 位格式。 */
  cronExpression: string
  nextFireTime: string | null
  lastFireTime: string | null
  scopeType: string | null
  scopeId: number | null
  status: string
  statusLabel: string
  /** 是否启用，停用后不参与到期扫描。 */
  enabled: boolean
  bizStatusLabel: string | null
  retryCount: number | null
  maxRetry: number | null
  nextRetryTime: string | null
  lastExecuteTime: string | null
  finishTime: string | null
  executionNo: string | null
  resultJson: string | null
  lastError: string | null
  creatorName: string | null
  createTime: string
  remark: string | null
}

/** 执行日志。每次触发都有一条,覆盖成功、重试、跳过、失败与未注册。 */
export interface ScheduledTaskLog {
  id: number
  taskId: number
  taskNo: string
  taskType: string
  triggerTime: string
  targetSummary: string | null
  result: 'SUCCESS' | 'RETRY' | 'SKIPPED' | 'FAILED' | 'UNREGISTERED'
  resultLabel: string
  failureReason: string | null
  durationMs: number
  detailJson: string | null
}

/** 定时删除任务执行结果中的单条明细。 */
export interface ScheduledTaskResultItem {
  id: number
  versionNo: string | null
  success: boolean
  message: string
}

/** 定时删除任务执行结果汇总,由后端 result_json 反序列化而来。 */
export interface ScheduledTaskDeleteResult {
  current: number
  keepCount: number
  deleteCount: number
  successCount: number
  failedCount: number
  items: ScheduledTaskResultItem[]
  pendingIds: number[]
}

/** 定时发布任务执行结果汇总。 */
export interface ScheduledTaskPublishResult {
  releaseApplicationId: number | null
  versionNo: string | null
  executionNo: string | null
  hostCount: number
}

/** Cron 星期缩写对应的中文，与新增表单的周期选择器保持一致。 */
const CRON_WEEK_LABELS: Record<string, string> = {
  MON: '一', TUE: '二', WED: '三', THU: '四', FRI: '五', SAT: '六', SUN: '日',
}

/**
 * 把 6 位 Spring Cron 反解析为自然语言，供列表与详情展示，避免暴露用户看不懂的裸表达式。
 * 规则与新增表单的选择器完全对应；无法识别的历史复杂表达式回退为原值展示。
 */
export function describeCron(cron: string | null | undefined): string {
  if (!cron) return '—'
  const parts = cron.trim().split(/\s+/)
  if (parts.length !== 6) return cron
  const [sec, min, hour, day, , week] = parts
  const time = `${hour.padStart(2, '0')}:${min.padStart(2, '0')}`
  if (sec === '*' && /^\*\/\d+$/.test(min)) return `每 ${min.slice(2)} 秒执行一次`
  if (sec === '0' && /^\*\/\d+$/.test(min)) return `每 ${min.slice(2)} 分钟执行一次`
  if (sec === '0' && /^\d+$/.test(min) && hour === '*') return `每小时第 ${Number(min)} 分钟执行`
  if (sec === '0' && /^[\d,]+$/.test(day)) {
    const days = day.split(',').filter(Boolean).sort((a, b) => Number(a) - Number(b)).join('、')
    return `每月 ${days} 日 ${time} 自动执行`
  }
  if (sec === '0' && week && week !== '*' && week !== '?') {
    const days = week.split(',').map((value) => CRON_WEEK_LABELS[value] ?? value).join('、')
    return `每周 ${days} ${time} 自动执行`
  }
  if (sec === '0' && day === '*' && (week === '?' || week === '*')) {
    return `每天 ${time} 自动执行`
  }
  return cron
}

/**
 * 从任务结果 JSON 中取出业务摘要。
 * 后端 writeResultJson 序列化整个 ScheduledTaskResult，业务摘要嵌在 resultData 字段；
 * 历史数据可能是扁平结构，这里统一兼容，避免详情页解析不到而只显示占位文案。
 */
function unwrapResultData(resultJson: string | null): Record<string, unknown> | null {
  if (!resultJson) return null
  try {
    const parsed = JSON.parse(resultJson) as Record<string, unknown>
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) return null
    const data = parsed.resultData
    if (data && typeof data === 'object' && !Array.isArray(data)) {
      return data as Record<string, unknown>
    }
    return parsed
  } catch {
    return null
  }
}

/** 解析任务结果 JSON；格式异常或空结果返回 null,详情页展示占位即可。 */
export function parseDeleteResult(resultJson: string | null): ScheduledTaskDeleteResult | null {
  const parsed = unwrapResultData(resultJson)
  if (!parsed || !Array.isArray(parsed.items)) return null
  const items = parsed.items as ScheduledTaskResultItem[]
  return {
    current: typeof parsed.current === 'number' ? parsed.current : items.length,
    keepCount: typeof parsed.keepCount === 'number' ? parsed.keepCount : 0,
    deleteCount: typeof parsed.deleteCount === 'number' ? parsed.deleteCount : items.length,
    successCount: typeof parsed.successCount === 'number' ? parsed.successCount : 0,
    failedCount: typeof parsed.failedCount === 'number' ? parsed.failedCount : 0,
    items,
    pendingIds: Array.isArray(parsed.pendingIds) ? (parsed.pendingIds as number[]) : [],
  }
}

/** 解析定时发布结果中的发布申请主键,供详情页跳转执行页。 */
export function parsePublishResult(resultJson: string | null): ScheduledTaskPublishResult | null {
  const parsed = unwrapResultData(resultJson)
  if (!parsed) return null
  return {
    releaseApplicationId: typeof parsed.releaseApplicationId === 'number' ? parsed.releaseApplicationId : null,
    versionNo: typeof parsed.versionNo === 'string' ? parsed.versionNo : null,
    executionNo: typeof parsed.executionNo === 'string' ? parsed.executionNo : null,
    hostCount: typeof parsed.hostCount === 'number' ? parsed.hostCount : 0,
  }
}

/** 分页查询条件。taskNo 用于消息中心跳转后精确定位。 */
export interface ScheduledTaskQuery {
  taskNo?: string | null
  taskType?: string | null
  status?: string | null
  scopeId?: number | null
  creatorUserId?: number | null
  pageNo: number
  pageSize: number
}

/** 通用创建请求。快捷入口也转换为本请求后走同一套校验。 */
export interface ScheduledTaskCreatePayload {
  requestId: string
  taskType: string
  cronExpression: string
  scopeType?: string | null
  scopeId?: number | null
  title?: string | null
  payloadJson?: string | null
  remark?: string | null
  enabled?: boolean
}

/** 定时发布创建请求：发布配置 + 打包配置 + 分支 + Cron。 */
export interface ScheduledTaskPublishPayload {
  requestId: string
  deploymentConfigId: number
  buildConfigId: number
  branchName: string
  hostIds: number[]
  cronExpression: string
  content?: string | null
  description?: string | null
  title?: string | null
  remark?: string | null
  enabled?: boolean
}

/** 定时删除创建请求：发布配置 + 保留份数 + Cron。 */
export interface ScheduledTaskDeletePayload {
  requestId: string
  deploymentConfigId: number
  keepCount: number
  cronExpression: string
  title?: string | null
  remark?: string | null
  enabled?: boolean
}

/** 修改请求：仅待执行任务允许修改 Cron、标题与备注。 */
export interface ScheduledTaskUpdatePayload {
  cronExpression: string
  title: string
  remark?: string | null
  enabled?: boolean
}

/** 分页查询定时任务。silent 用于定时轮询,跳过全局遮罩。 */
export async function fetchScheduledTasks(
  query: ScheduledTaskQuery,
  silent = false,
): Promise<PageResponse<ScheduledTask>> {
  const response = await http.get<{ code: number; message: string; data: PageResponse<ScheduledTask> }>(
    '/scheduled-tasks',
    { params: query, ...(silent ? SILENT_LOADING_CONFIG : {}) },
  )
  return response.data.data
}

/** 查询任务详情。silent 用于抽屉内 refresh,避免整页闪烁。 */
export async function fetchScheduledTask(id: number, silent = false): Promise<ScheduledTask> {
  const response = await http.get<{ code: number; message: string; data: ScheduledTask }>(
    `/scheduled-tasks/${id}`,
    silent ? SILENT_LOADING_CONFIG : undefined,
  )
  return response.data.data
}

/** 按任务分页查询执行日志。 */
export async function fetchScheduledTaskLogs(
  taskId: number,
  pageNo = 1,
  pageSize = 10,
  silent = false,
): Promise<PageResponse<ScheduledTaskLog>> {
  const response = await http.get<{ code: number; message: string; data: PageResponse<ScheduledTaskLog> }>(
    `/scheduled-tasks/${taskId}/logs`,
    { params: { pageNo, pageSize }, ...(silent ? SILENT_LOADING_CONFIG : {}) },
  )
  return response.data.data
}

/** 通用创建定时任务。 */
export async function createScheduledTask(payload: ScheduledTaskCreatePayload): Promise<ScheduledTask> {
  const response = await http.post<{ code: number; message: string; data: ScheduledTask }>(
    '/scheduled-tasks',
    payload,
  )
  return response.data.data
}

/** 创建定时发布任务。 */
export async function createScheduledPublishTask(payload: ScheduledTaskPublishPayload): Promise<ScheduledTask> {
  const response = await http.post<{ code: number; message: string; data: ScheduledTask }>(
    '/scheduled-tasks/release-publish',
    payload,
  )
  return response.data.data
}

/** 创建定时删除发布记录任务。 */
export async function createScheduledDeleteTask(payload: ScheduledTaskDeletePayload): Promise<ScheduledTask> {
  const response = await http.post<{ code: number; message: string; data: ScheduledTask }>(
    '/scheduled-tasks/release-delete',
    payload,
  )
  return response.data.data
}

/** 修改待执行任务。 */
export async function updateScheduledTask(id: number, payload: ScheduledTaskUpdatePayload): Promise<ScheduledTask> {
  const response = await http.put<{ code: number; message: string; data: ScheduledTask }>(
    `/scheduled-tasks/${id}`,
    payload,
  )
  return response.data.data
}

/** 切换任务启用状态。停用后不再参与到期扫描，启用后按原规则继续。 */
export async function setScheduledTaskEnabled(id: number, enabled: boolean): Promise<ScheduledTask> {
  const response = await http.post<{ code: number; message: string; data: ScheduledTask }>(
    `/scheduled-tasks/${id}/enabled`,
    undefined,
    { params: { enabled } },
  )
  return response.data.data
}

/** 取消待执行任务。按钮自带 loading,跳过全局遮罩。 */
export async function cancelScheduledTask(id: number): Promise<void> {
  await http.post(`/scheduled-tasks/${id}/cancel`, undefined, SILENT_LOADING_CONFIG)
}

/** 手动重试失败任务,重置重试计数并重新排队。 */
export async function retryScheduledTask(id: number): Promise<ScheduledTask> {
  const response = await http.post<{ code: number; message: string; data: ScheduledTask }>(
    `/scheduled-tasks/${id}/retry`,
    undefined,
    SILENT_LOADING_CONFIG,
  )
  return response.data.data
}

/** 手动立即执行一次,不等待 Cron 触发;执行是异步的,前端需自行刷新日志与状态。 */
export async function runScheduledTaskOnce(id: number): Promise<void> {
  await http.post(`/scheduled-tasks/${id}/run`, undefined, SILENT_LOADING_CONFIG)
}

/** 删除定时任务记录本身,不影响业务记录。 */
export async function deleteScheduledTask(id: number): Promise<void> {
  await http.delete(`/scheduled-tasks/${id}`)
}
