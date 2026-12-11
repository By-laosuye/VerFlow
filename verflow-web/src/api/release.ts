import http, { getAccessToken } from '@/api/http'
import type { PageResponse } from '@/api/application'

interface ApiResponse<T> {
  code: number
  message: string
  data: T
}

/**
 * 跳过全局加载遮罩的请求配置：调用方已有局部 loading 时使用,避免全局遮罩与局部转圈同时出现。
 * 值必须与 http.ts 的 SILENT_LOADING_HEADER 保持一致。
 */
const SILENT_LOADING_CONFIG = { headers: { 'X-Silent-Loading': 'true' } } as const

/** 发布包来源类型,与后端 PackageSourceType 编码保持一致。 */
export type ReleasePackageSourceType = 'UPLOAD' | 'BUILD_ARTIFACT' | 'HISTORY' | 'ONLINE_BUILD'

/** 发布申请选定的目标主机快照,不包含任何登录凭证。 */
export interface ReleaseHostSnapshot {
  hostId: number
  hostName: string
  hostAddress: string
  sshPort: number
}

/** 发布任务类型:常规发布或回滚发布。 */
export type ReleaseTaskType = 'DEPLOY' | 'ROLLBACK'

/** 当前线上版本：指定应用与环境最近一次成功发布的版本，无成功记录时字段为空。 */
export interface ReleaseCurrentVersion {
  versionNo: string | null
  taskType: ReleaseTaskType | null
  releaseTime: string | null
}

/** 发布申请列表与保存结果。 */
export interface ReleaseApplication {
  id: number
  versionNo: string
  taskType: ReleaseTaskType
  rollbackFromId: number | null
  rollbackFromVersion: string | null
  applicationId: number
  applicationName: string
  applicationType: 'ZIP' | 'JAR' | 'WAR'
  environmentId: number
  environmentName: string
  deploymentConfigId: number
  deploymentConfigName: string | null
  databaseConfigId: number | null
  databaseConfigName: string | null
  hostCount: number
  hosts: ReleaseHostSnapshot[]
  packageSourceType: ReleasePackageSourceType
  packageSourceLabel: string
  packageName: string | null
  packageSize: number
  packageSha256: string | null
  artifactId: number | null
  buildConfigId: number | null
  branchName: string | null
  commitId: string | null
  commitMessage: string | null
  commitAuthor: string | null
  commitTime: string | null
  status: string
  statusLabel: string
  content: string | null
  description: string | null
  rollbackDescription: string | null
  executionNo: string | null
  hasLog: boolean
  durationSeconds: number | null
  operatorName: string
  createTime: string
}

/** 新建申请可选的发布配置级联数据。 */
export interface ReleaseConfigOption {
  deploymentConfigId: number
  configName: string
  applicationId: number
  applicationName: string
  applicationType: 'ZIP' | 'JAR' | 'WAR'
  environmentId: number
  environmentName: string
  databaseConfigId: number | null
  databaseConfigName: string | null
  enabledHostCount: number
}

/** 可复用的打包产物。 */
export interface ReleaseArtifactOption {
  artifactId: number
  taskNo: string
  artifactName: string
  artifactType: string
  fileSize: number
  sha256: string
  buildTime: string | null
}

/** 可复用的历史发布包。 */
export interface ReleaseHistoryPackage {
  releaseApplicationId: number
  versionNo: string
  packageName: string
  packageSize: number
  packageSha256: string
  packageSourceType: ReleasePackageSourceType
  packageSourceLabel: string
  releaseTime: string
}

/** 上传发布包后返回的受控文件信息。 */
export interface ReleasePackageUpload {
  uploadToken: string
  packageName: string
  packageSize: number
  packageSha256: string
  packageSourceType: ReleasePackageSourceType
}

/** 表单中的发布包选择状态,保存时按来源类型提交对应字段。 */
export interface ReleasePackageSelection {
  sourceType: ReleasePackageSourceType
  uploadToken: string | null
  packageName: string | null
  packageSize: number | null
  packageSha256: string | null
  artifactId: number | null
  historyReleaseApplicationId: number | null
  buildConfigId: number | null
  branchName: string | null
  commitId: string | null
  commitMessage: string | null
  commitAuthor: string | null
  commitTime: string | null
}

/** 分支最新提交信息,仅用于确认在线打包的发布内容。 */
export interface ReleaseBranchCommit {
  commitId: string
  shortCommitId: string
  message: string
  author: string
  commitTime: string
  commitTimeText: string
}

/** 保存发布申请请求体。 */
export interface ReleaseApplicationPayload {
  deploymentConfigId: number
  hostIds: number[]
  packageSourceType: ReleasePackageSourceType
  artifactId?: number | null
  historyReleaseApplicationId?: number | null
  uploadToken?: string | null
  buildConfigId?: number | null
  branchName?: string | null
  commitId?: string | null
  commitMessage?: string | null
  commitAuthor?: string | null
  commitTime?: string | null
  content?: string | null
  description?: string | null
  rollbackDescription?: string | null
}

/** 发布执行全局步骤状态。 */
export interface ReleaseExecutionStep {
  code: string
  name: string
  status: string
}

/** 单台主机的发布进度。 */
export interface ReleaseExecutionHost {
  hostId: number
  hostName: string
  hostAddress: string
  status: string
  currentStep: string | null
  currentStepName: string | null
  backupPath: string | null
  failureReason: string | null
  startTime: string | null
  endTime: string | null
  durationSeconds: number | null
}

/** 发布触发的数据库脚本执行汇总。 */
export interface DbScriptReleaseResult {
  total: number
  successCount: number
  failedCount: number
  items: Array<{
    executionId: number
    scriptId: number
    scriptDate: string | null
    status: string
    resultMessage: string | null
  }>
}

/** 发布执行详情,包含步骤进度、主机进度与结果统计。 */
export interface ReleaseExecution {
  releaseApplicationId: number
  versionNo: string
  taskType: ReleaseTaskType
  rollbackFromVersion: string | null
  applicationName: string
  applicationType: string
  environmentName: string
  deploymentConfigName: string | null
  packageName: string | null
  packageSourceType: ReleasePackageSourceType
  packageSourceLabel: string
  executionNo: string | null
  status: string
  currentStep: string | null
  currentStepName: string | null
  failureReason: string | null
  startTime: string | null
  endTime: string | null
  durationSeconds: number | null
  hostCount: number
  successHostCount: number
  failedHostCount: number
  steps: ReleaseExecutionStep[]
  dbScripts: DbScriptReleaseResult
  hosts: ReleaseExecutionHost[]
}

/** 发布执行增量日志。 */
export interface ReleaseExecutionLog {
  offset: number
  nextOffset: number
  finished: boolean
  content: string
}

/** 按应用、环境、状态分页查询发布申请。 */
export async function fetchReleaseApplications(
  applicationId?: number,
  environmentId?: number,
  status?: string,
  pageNo = 1,
  pageSize = 10,
): Promise<PageResponse<ReleaseApplication>> {
  const response = await http.get<ApiResponse<PageResponse<ReleaseApplication>>>('/release-applications', {
    params: { applicationId, environmentId, status, pageNo, pageSize },
  })
  return response.data.data
}

/** 按主键查询单条发布申请,用于编辑页回显原申请快照。 */
export async function fetchReleaseApplication(id: number): Promise<ReleaseApplication> {
  const response = await http.get<ApiResponse<ReleaseApplication>>(`/release-applications/${id}`)
  return response.data.data
}

/** 保存一条待执行发布申请。 */
export async function createReleaseApplication(payload: ReleaseApplicationPayload): Promise<ReleaseApplication> {
  const response = await http.post<ApiResponse<ReleaseApplication>>('/release-applications', payload)
  return response.data.data
}

/** 修改待执行发布申请请求体；发布配置沿用原快照，发布包字段为空时沿用原包。 */
export interface ReleaseApplicationUpdatePayload {
  hostIds: number[]
  content?: string | null
  description?: string | null
  rollbackDescription?: string | null
  packageSourceType?: ReleasePackageSourceType | null
  artifactId?: number | null
  historyReleaseApplicationId?: number | null
  uploadToken?: string | null
  buildConfigId?: number | null
  branchName?: string | null
  commitId?: string | null
  commitMessage?: string | null
  commitAuthor?: string | null
  commitTime?: string | null
}

/** 修改待执行发布申请的发布范围与说明。 */
export async function updateReleaseApplication(
  id: number,
  payload: ReleaseApplicationUpdatePayload,
): Promise<ReleaseApplication> {
  const response = await http.put<ApiResponse<ReleaseApplication>>(`/release-applications/${id}`, payload)
  return response.data.data
}

/** 发起待执行发布申请的异步执行。 */
export async function executeReleaseApplication(id: number): Promise<ReleaseExecution> {
  const response = await http.post<ApiResponse<ReleaseExecution>>(`/release-applications/${id}/execute`)
  return response.data.data
}

/**
 * 回滚到指定发布记录:重新部署该版本使用的发布包。
 * 返回新建的回滚申请,调用方随后发起执行即可。
 */
export async function rollbackReleaseApplication(id: number): Promise<ReleaseApplication> {
  const response = await http.post<ApiResponse<ReleaseApplication>>(`/release-applications/${id}/rollback`)
  return response.data.data
}

/**
 * 查询发布执行进度。
 * @param silent 轮询调用时传 true,跳过全局加载遮罩
 */
export async function fetchReleaseExecution(id: number, silent = false): Promise<ReleaseExecution> {
  const response = await http.get<ApiResponse<ReleaseExecution>>(`/release-applications/${id}/execution`, {
    headers: silent ? { 'X-Silent-Loading': 'true' } : undefined,
  })
  return response.data.data
}

/**
 * 按偏移量读取发布执行增量日志。
 * @param silent 轮询调用时传 true,跳过全局加载遮罩
 */
export async function fetchReleaseExecutionLogs(
  id: number,
  offset: number,
  silent = false,
): Promise<ReleaseExecutionLog> {
  const response = await http.get<ApiResponse<ReleaseExecutionLog>>(`/release-applications/${id}/execution/logs`, {
    params: { offset },
    headers: silent ? { 'X-Silent-Loading': 'true' } : undefined,
  })
  return response.data.data
}

/**
 * 取消待排队或执行中的发布。
 * 执行页按钮自带 loading,这里跳过全局遮罩:遮罩会锁定整页点击,
 * 取消接口偶发变慢时会让用户以为页面卡死。
 */
export async function cancelReleaseApplication(id: number): Promise<void> {
  await http.post<ApiResponse<null>>(`/release-applications/${id}/cancel`, undefined, SILENT_LOADING_CONFIG)
}

/** 删除发布记录,后端会同时清理执行日志、上传包与在线打包任务。 */
export async function deleteReleaseApplication(id: number): Promise<void> {
  await http.delete<ApiResponse<null>>(`/release-applications/${id}`)
}

/** 批量删除单条明细:失败项带上原因,供页面提示用户重试。 */
export interface ReleaseBatchDeleteItem {
  id: number
  versionNo: string | null
  success: boolean
  message: string
}

/** 批量删除结果汇总。 */
export interface ReleaseBatchDeleteResult {
  total: number
  successCount: number
  failedCount: number
  items: ReleaseBatchDeleteItem[]
}

/**
 * 批量删除发布记录。
 * 后端逐条复用单条删除逻辑,单条失败不会中断其余记录,因此返回结果需要按条消费。
 */
export async function deleteReleaseApplications(ids: number[]): Promise<ReleaseBatchDeleteResult> {
  const response = await http.post<ApiResponse<ReleaseBatchDeleteResult>>('/release-applications/batch-delete', { ids })
  return response.data.data
}

/** 发布执行日志全文。 */
export interface ReleaseLogContent {
  executionNo: string | null
  content: string
  size: number
  truncated: boolean
  buildLogAvailable: boolean
}

/** 读取发布执行日志全文,用于成功或失败后回看日志详情。 */
export async function fetchReleaseExecutionLog(id: number): Promise<ReleaseLogContent> {
  const response = await http.get<ApiResponse<ReleaseLogContent>>(`/release-applications/${id}/execution/log`)
  return response.data.data
}

/**
 * 下载本次发布的执行日志或归档的构建日志。
 * 返回 Blob,调用方自行维护下载状态,因此跳过全局遮罩:大文件下载耗时较长,
 * 全屏遮罩会锁住整页点击,让人误以为页面卡死。
 * @param type release 发布执行日志,build 在线打包原始日志
 */
export async function downloadReleaseExecutionLog(id: number, type: 'release' | 'build'): Promise<Blob> {
  const response = await http.get<Blob>(`/release-applications/${id}/execution/log/download`, {
    params: { type },
    responseType: 'blob',
    timeout: 120_000,
    ...SILENT_LOADING_CONFIG,
  })
  return response.data
}

/**
 * 下载本次发布实际使用的发布包。
 * 执行页按主机逐台下载,便于本地留档或复核包内容;
 * 下载按钮已有行内 loading,同样跳过全局遮罩,避免长耗时下载锁住整页点击。
 */
export async function downloadReleasePackage(id: number): Promise<Blob> {
  const response = await http.get<Blob>(`/release-applications/${id}/package/download`, {
    responseType: 'blob',
    timeout: 300_000,
    ...SILENT_LOADING_CONFIG,
  })
  return response.data
}

/** 发布执行实时事件回调。 */
export interface ReleaseExecutionStreamHandlers {
  /** 收到执行进度快照。 */
  onProgress: (execution: ReleaseExecution) => void
  /** 收到日志增量。 */
  onLog: (chunk: ReleaseExecutionLog) => void
  /** 执行与日志均已结束。 */
  onDone: () => void
  /**
   * 收到任意一帧（含服务端心跳注释）时回调。
   * 用于判定连接是否仍然活着：连接半死时既不报错也不来数据，只能靠心跳超时发现。
   */
  onActivity?: () => void
}

/**
 * 订阅发布执行实时事件流（SSE）。
 * 通过 fetch 读取流式响应，以便携带 Authorization 请求头；
 * 连接失败或服务端结束时 Promise 返回，由页面决定重连还是回退轮询。
 *
 * @param id 发布申请编号
 * @param offset 已读取的日志偏移量
 * @param handlers 事件回调
 * @param signal 中止信号，页面卸载时用于关闭连接
 */
export async function streamReleaseExecution(
  id: number,
  offset: number,
  handlers: ReleaseExecutionStreamHandlers,
  signal: AbortSignal,
): Promise<void> {
  const token = getAccessToken()
  const headers: Record<string, string> = { Accept: 'text/event-stream' }
  if (token) headers.Authorization = `Bearer ${token}`
  const response = await fetch(
    `/verflow/api/release-applications/${id}/execution/stream?offset=${Math.max(0, offset)}`,
    { method: 'GET', headers, signal, cache: 'no-store' },
  )
  if (!response.ok) throw new Error(`实时连接失败（HTTP ${response.status}）`)
  if (!response.body) throw new Error('当前浏览器不支持流式日志')
  const reader = response.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''
  for (;;) {
    const { value, done } = await reader.read()
    if (done) break
    buffer += decoder.decode(value, { stream: true })
    let boundary = buffer.indexOf('\n\n')
    while (boundary >= 0) {
      dispatchStreamFrame(buffer.slice(0, boundary), handlers)
      buffer = buffer.slice(boundary + 2)
      boundary = buffer.indexOf('\n\n')
    }
  }
}

/** 解析单个 SSE 事件帧并分发到对应回调。 */
function dispatchStreamFrame(frame: string, handlers: ReleaseExecutionStreamHandlers): void {
  let event = 'message'
  const data: string[] = []
  for (const line of frame.split('\n')) {
    // 心跳注释不带数据，但同样说明连接还在，先记一次活动再跳过
    if (line.startsWith(':')) {
      handlers.onActivity?.()
      continue
    }
    if (!line) continue
    if (line.startsWith('event:')) {
      event = line.slice(6).trim()
    } else if (line.startsWith('data:')) {
      data.push(line.slice(5).replace(/^ /, ''))
    }
  }
  if (data.length === 0) return
  const payload = data.join('\n')
  handlers.onActivity?.()
  try {
    if (event === 'progress') {
      handlers.onProgress(JSON.parse(payload) as ReleaseExecution)
    } else if (event === 'log') {
      handlers.onLog(JSON.parse(payload) as ReleaseExecutionLog)
    } else if (event === 'done') {
      handlers.onDone()
    }
  } catch {
    // 单个事件解析失败不影响后续日志继续推送
  }
}

/** 查询新建申请的发布配置级联选项；页面初始化已有 v-loading,跳过全局遮罩。 */
export async function fetchReleaseConfigOptions(): Promise<ReleaseConfigOption[]> {
  const response = await http.get<ApiResponse<ReleaseConfigOption[]>>(
    '/release-applications/options/configurations',
    SILENT_LOADING_CONFIG,
  )
  return response.data.data
}

/** 查询发布配置已关联的启用主机,作为默认发布范围；主机下拉自带 loading,跳过全局遮罩。 */
export async function fetchReleaseConfigHosts(deploymentConfigId: number): Promise<ReleaseHostSnapshot[]> {
  const response = await http.get<ApiResponse<ReleaseHostSnapshot[]>>(
    `/release-applications/options/configurations/${deploymentConfigId}/hosts`,
    SILENT_LOADING_CONFIG,
  )
  return response.data.data
}

/** 查询当前应用与环境可复用的打包产物；由选择器下拉的局部 loading 承接,跳过全局遮罩。 */
export async function fetchReleaseArtifactOptions(
  applicationId: number,
  environmentId: number,
): Promise<ReleaseArtifactOption[]> {
  const response = await http.get<ApiResponse<ReleaseArtifactOption[]>>('/release-applications/options/artifacts', {
    ...SILENT_LOADING_CONFIG,
    params: { applicationId, environmentId },
  })
  return response.data.data
}

/** 查询当前应用与环境可复用的历史发布包；由选择器下拉的局部 loading 承接,跳过全局遮罩。 */
export async function fetchReleaseHistoryPackages(
  applicationId: number,
  environmentId: number,
): Promise<ReleaseHistoryPackage[]> {
  const response = await http.get<ApiResponse<ReleaseHistoryPackage[]>>(
    '/release-applications/options/history-packages',
    { ...SILENT_LOADING_CONFIG, params: { applicationId, environmentId } },
  )
  return response.data.data
}

/** 上传发布包到受控目录,返回保存申请时使用的上传令牌。 */
export async function uploadReleasePackage(file: File, applicationType: string): Promise<ReleasePackageUpload> {
  const formData = new FormData()
  formData.append('file', file)
  formData.append('applicationType', applicationType)
  const response = await http.post<ApiResponse<ReleasePackageUpload>>('/release-applications/upload', formData, {
    headers: { 'Content-Type': 'multipart/form-data' },
    timeout: 300_000,
  })
  return response.data.data
}

/**
 * 远程 Git 查询类接口的超时时间。
 * 后端需要临时初始化裸仓库并做一次浅拉取(初始化 30s + 拉取 60s),大仓库单次要 5~10s,
 * 沿用 axios 默认 15s 会在拉取偏慢时被前端先行中断,页面报超时而后端其实已经成功。
 */
const GIT_QUERY_TIMEOUT_MILLIS = 60_000

/** 查询指定构建配置对应的远程分支；由分支下拉的局部 loading 承接,跳过全局遮罩。 */
export async function fetchReleaseBuildConfigBranches(buildConfigId: number): Promise<string[]> {
  const response = await http.get<ApiResponse<string[]>>(
    `/release-applications/options/build-configs/${buildConfigId}/branches`,
    { ...SILENT_LOADING_CONFIG, timeout: GIT_QUERY_TIMEOUT_MILLIS },
  )
  return response.data.data
}

/** 分支上下文：最新提交与提交范围概况，两者由服务端一次仓库拉取同时得出。 */
export interface ReleaseBranchInspect {
  commit: ReleaseBranchCommit
  commitCount: number
  baseCommitId: string | null
  baseResolved: boolean
  warning: string | null
}

/** 查询指定构建配置下分支的上下文；由提交面板的局部 loading 承接,跳过全局遮罩。 */
export async function fetchReleaseBuildConfigBranchContext(
  buildConfigId: number,
  branchName: string,
): Promise<ReleaseBranchInspect> {
  const response = await http.get<ApiResponse<ReleaseBranchInspect>>(
    `/release-applications/options/build-configs/${buildConfigId}/branch-inspect`,
    { ...SILENT_LOADING_CONFIG, params: { branchName }, timeout: GIT_QUERY_TIMEOUT_MILLIS },
  )
  return response.data.data
}

/** 发布说明草稿生成请求。 */
export interface ReleaseNoteDraftPayload {
  buildConfigId: number
  branchName: string
  applicationName?: string | null
  environmentName?: string | null
  hostCount?: number
}

/** 发布说明草稿,只用于回填表单,不随申请保存。 */
export interface ReleaseNoteDraft {
  content: string
  description: string
  rollbackDescription: string
  source: 'RULE' | 'AI'
  sourceLabel: string
  commitCount: number
  baseCommitId: string | null
  warning: string | null
}

/**
 * 生成发布说明草稿的专用超时时间。
 * 后端两段耗时相加才是真实上限：受控 Git 拉取实测 5~10s，模型读超时 60s，
 * 因此前端放到 70s，避免在服务端本可以返回结果时先行中断，把「慢」误判成「失败」。
 * 等待期间页面不阻塞、且提供跳过入口，等久一点不会伤体验；反过来过早切断才是真损失。
 */
const NOTE_DRAFT_TIMEOUT_MILLIS = 70_000

/**
 * 根据提交范围生成发布说明草稿。
 * 生成期间由发布说明区局部状态承接,跳过全局遮罩;
 * 传入 signal 时用户点「跳过」可立即中断请求,不必等到超时。
 */
export async function fetchReleaseNoteDraft(
  payload: ReleaseNoteDraftPayload,
  signal?: AbortSignal,
): Promise<ReleaseNoteDraft> {
  const response = await http.post<ApiResponse<ReleaseNoteDraft>>(
    '/release-applications/release-note-draft',
    payload,
    { ...SILENT_LOADING_CONFIG, timeout: NOTE_DRAFT_TIMEOUT_MILLIS, signal },
  )
  return response.data.data
}

/** 查询指定应用与环境最近一次成功发布的版本，供发布确认弹窗展示当前线上版本。 */
export async function fetchCurrentOnlineVersion(applicationId: number, environmentId: number): Promise<ReleaseCurrentVersion> {
  const response = await http.get<ApiResponse<ReleaseCurrentVersion>>('/release-applications/options/current-version', {
    params: { applicationId, environmentId },
    ...SILENT_LOADING_CONFIG,
  })
  return response.data.data
}

/** 发布配置漂移项：申请快照值与当前配置值的单项差异。 */
export interface ReleaseConfigDriftItem {
  label: string
  snapshotValue: string | null
  currentValue: string | null
}

/** 申请快照与当前发布配置的差异结果；items 为空表示配置未变更。 */
export interface ReleaseConfigDrift {
  releaseApplicationId: number
  configAvailable: boolean
  items: ReleaseConfigDriftItem[]
}

/** 查询发布申请快照与当前发布配置的差异，供执行前确认弹窗提示配置已变更。 */
export async function fetchReleaseConfigDrift(id: number): Promise<ReleaseConfigDrift> {
  const response = await http.get<ApiResponse<ReleaseConfigDrift>>(`/release-applications/${id}/config-drift`, SILENT_LOADING_CONFIG)
  return response.data.data
}

/** 发布失败智能诊断结果。 */
export interface ReleaseAiDiagnosis {
  summary: string
  actions: string[]
  source: string
}

/** 智能诊断专用超时，与发布说明草稿一致，避免模型推理较慢时前端先行中断。 */
const AI_DIAGNOSIS_TIMEOUT_MILLIS = 120_000

/** 对失败或超时的发布执行生成智能诊断，耗时较长，用按钮自身 loading 跳过全局遮罩。 */
export async function fetchReleaseAiDiagnosis(id: number): Promise<ReleaseAiDiagnosis> {
  const response = await http.post<ApiResponse<ReleaseAiDiagnosis>>(
    `/release-applications/${id}/ai-diagnosis`,
    undefined,
    { ...SILENT_LOADING_CONFIG, timeout: AI_DIAGNOSIS_TIMEOUT_MILLIS },
  )
  return response.data.data
}
