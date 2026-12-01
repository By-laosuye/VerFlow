import http, { SILENT_LOADING_HEADER } from '@/api/http'

/** 看板核心指标。 */
export interface DashboardMetrics {
  todayBuildCount: number
  todayReleaseCount: number
  runningTaskCount: number
  pendingTaskCount: number
  todayFailedCount: number
  enabledHostCount: number
}

/** 应用在某个环境的最近成功发布版本,一行代表一个实际部署组合。 */
export interface DashboardApplicationVersion {
  applicationId: number
  applicationName: string
  environmentId: number
  environmentName: string
  versionNo: string
  lastReleaseTime: string
  behindLatest: boolean
}

/** 按应用分组后的版本矩阵行。 */
export interface DashboardApplicationGroup {
  applicationId: number
  applicationName: string
  environments: DashboardApplicationVersion[]
}

/** 近 7 天单日打包与发布数量。 */
export interface DashboardTrendDay {
  statDate: string
  buildCount: number
  releaseCount: number
}

/** 近 7 天趋势与发布成功率。 */
export interface DashboardTrendStats {
  days: DashboardTrendDay[]
  successRate: number | null
  finishedReleaseCount: number
  successReleaseCount: number
}

/** 看板任务行,打包与发布共用。 */
export interface DashboardRecentTask {
  taskType: 'BUILD' | 'DEPLOY' | 'ROLLBACK'
  refId: number
  identifier: string
  applicationName: string
  environmentName: string
  status: string
  createTime: string
  durationSeconds: number | null
  failureReason: string | null
  rollbackFromVersion: string | null
  /** 说明:打包为构建分支,发布为发布内容。 */
  remark: string | null
}

/** 首页看板聚合响应。 */
export interface DashboardOverview {
  metrics: DashboardMetrics
  applications: DashboardApplicationVersion[]
  trend: DashboardTrendStats
  tasks: DashboardRecentTask[]
  taskTotal: number
  pageNo: number
  pageSize: number
}

/** 看板查询参数。 */
export interface DashboardQuery {
  pageNo: number
  pageSize: number
  onlyFailed: boolean
}

/**
 * 查询首页看板全部数据。
 * 轮询调用时传 silent=true 跳过全局遮罩,避免常驻页面反复闪烁并锁住点击。
 */
export async function fetchDashboardOverview(query: DashboardQuery, silent = false): Promise<DashboardOverview> {
  const response = await http.get<{ code: number; data: DashboardOverview }>('/dashboard/overview', {
    params: { pageNo: query.pageNo, pageSize: query.pageSize, onlyFailed: query.onlyFailed },
    headers: silent ? { [SILENT_LOADING_HEADER]: 'true' } : undefined,
  })
  return response.data.data
}
