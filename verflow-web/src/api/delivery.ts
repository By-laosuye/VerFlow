import http from '@/api/http'
import type { ApplicationType, PageResponse } from '@/api/application'

/** 构建配置接口的数据模型与请求方法。 */

interface ApiResponse<T> {
  code: number
  message: string
  data: T
}

export type GitCredentialType = 'USERNAME_PASSWORD' | 'SSH_PRIVATE_KEY'
export type BuildTool = 'MAVEN' | 'NPM' | 'PNPM'
export type ArtifactPackagingMode = 'FILE' | 'DIRECTORY_TO_ZIP'
export type BuildOperationType = 'MAVEN_EXECUTE' | 'NPM_INSTALL' | 'NPM_RUN' | 'PNPM_INSTALL' | 'PNPM_RUN'

/**
 * 远程 Git 交互类接口的超时时间。
 * 后端读取远程分支会调用 git 命令并受 60s 上限约束,仓库偏大或网络抖动时单次要十几秒,
 * 沿用 axios 默认 15s 会被前端先行中断,页面报超时而后端实际仍在执行。
 */
const GIT_REMOTE_TIMEOUT_MILLIS = 60_000

export interface GitCredential {
  id: number
  credentialName: string
  credentialType: GitCredentialType
  loginName: string
  secretConfigured: boolean
  status: number
  remark: string | null
}

export interface GitCredentialPayload {
  credentialName: string
  credentialType: GitCredentialType
  loginName: string
  secret?: string
  status: number
  remark: string
}

export interface ApplicationSourceConfig {
  id: number
  applicationId: number
  repositoryUrl: string
  gitCredentialId: number | null
  defaultBranch: string
  remark: string | null
}

export interface ApplicationSourceConfigPayload {
  repositoryUrl: string
  gitCredentialId: number | null
  defaultBranch: string
  remark: string
}

export interface GitConnectionTestResult {
  success: boolean
  message: string
}

export interface GitConnectionTestPayload {
  repositoryUrl: string
  gitCredentialId: number | null
}

export interface GitBranchQueryPayload {
  repositoryUrl: string
  gitCredentialId: number | null
}

export interface BuildConfigStepPayload {
  stepOrder: number
  stepName: string
  operationType: BuildOperationType
  arguments: string[]
  workingDirectory: string
  timeoutSeconds: number | null
  remark: string
}

export interface BuildConfigStep extends BuildConfigStepPayload {
  id: number | null
}

export interface BuildConfigPayload {
  configCode: string
  configName: string
  applicationId: number
  environmentId: number
  repositoryUrl: string
  gitCredentialId: number | null
  defaultBranch: string
  buildTool: BuildTool
  /** 本构建配置使用的 JDK 安装目录，留空表示继承全局构建 JDK。 */
  jdkHome?: string | null
  artifactSourcePath: string
  artifactPackagingMode: ArtifactPackagingMode
  artifactNameRule: string
  timeoutSeconds: number
  status: number
  remark: string
  steps: BuildConfigStepPayload[]
}

export interface BuildConfig extends Omit<BuildConfigPayload, 'steps'> {
  id: number
  steps: BuildConfigStep[]
}

export type BuildTaskStatus = '待排队' | '执行中' | '成功' | '失败' | '已取消' | '超时'

/** 打包任务制品信息，不包含服务端物理路径。 */
export interface BuildArtifact { id: number; artifactName: string; artifactType: ApplicationType; fileSize: number; sha256: string; status: string }
/** 打包任务列表和详情数据。 */
export interface BuildTask { id: number; taskNo: string; buildConfigId: number; configName: string; applicationId: number; applicationName: string; environmentId: number; environmentName: string; branchName: string; commitId: string | null; commitMessage: string | null; status: BuildTaskStatus; failureReason: string | null; createTime: string; startTime: string | null; endTime: string | null; durationSeconds: number | null; artifacts: BuildArtifact[]; operatorName: string }
/** 增量读取的构建日志数据。 */
export interface BuildTaskLog { offset: number; nextOffset: number; finished: boolean; content: string }

/** 应用交付设置聚合保存参数，同时包含代码来源和构建规则。 */
export interface ApplicationDeliveryConfigPayload {
  sourceConfig: ApplicationSourceConfigPayload
  buildConfig: BuildConfigPayload
}

/** 应用交付设置聚合保存结果。 */
export interface ApplicationDeliveryConfig {
  sourceConfig: ApplicationSourceConfig
  buildConfig: BuildConfig
}

/** 应用代码来源与单条环境构建配置的聚合保存参数。 */
export interface ApplicationBuildConfigPayload {
  sourceConfig: ApplicationSourceConfigPayload
  buildConfig: BuildConfigPayload
}

export interface ApplicationSummary {
  id: number
  applicationCode: string
  applicationName: string
  applicationType: ApplicationType
}

/** 查询可选择的启用 Git 凭证。 */
export async function fetchEnabledGitCredentials(): Promise<GitCredential[]> {
  const response = await http.get<ApiResponse<GitCredential[]>>('/git-credentials/enabled')
  return response.data.data
}

/** 分页查询 Git 凭证。 */
export async function fetchGitCredentials(keyword = '', pageNo = 1, pageSize = 100): Promise<PageResponse<GitCredential>> {
  const response = await http.get<ApiResponse<PageResponse<GitCredential>>>('/git-credentials', {
    params: { keyword: keyword || undefined, pageNo, pageSize },
  })
  return response.data.data
}

/** 新增 Git 凭证。 */
export async function createGitCredential(payload: GitCredentialPayload): Promise<GitCredential> {
  const response = await http.post<ApiResponse<GitCredential>>('/git-credentials', payload)
  return response.data.data
}

/** 修改 Git 凭证。 */
export async function updateGitCredential(id: number, payload: GitCredentialPayload): Promise<GitCredential> {
  const response = await http.put<ApiResponse<GitCredential>>(`/git-credentials/${id}`, payload)
  return response.data.data
}

/** 删除 Git 凭证。 */
export async function removeGitCredential(id: number): Promise<void> {
  await http.delete(`/git-credentials/${id}`)
}

/** 查询指定应用的代码来源。 */
export async function fetchApplicationSourceConfig(applicationId: number): Promise<ApplicationSourceConfig | null> {
  const response = await http.get<ApiResponse<ApplicationSourceConfig | null>>(`/applications/${applicationId}/source-config`)
  return response.data.data
}

/** 保存指定应用的代码来源。 */
export async function saveApplicationSourceConfig(
  applicationId: number,
  payload: ApplicationSourceConfigPayload,
): Promise<ApplicationSourceConfig> {
  const response = await http.put<ApiResponse<ApplicationSourceConfig>>(`/applications/${applicationId}/source-config`, payload)
  return response.data.data
}

/** 一次性保存应用代码来源与构建配置，任一项失败时服务端整体回滚。 */
export async function saveApplicationDeliveryConfig(
  applicationId: number,
  payload: ApplicationDeliveryConfigPayload,
): Promise<ApplicationDeliveryConfig> {
  const response = await http.put<ApiResponse<ApplicationDeliveryConfig>>(`/applications/${applicationId}/delivery-config`, payload)
  return response.data.data
}

/** 使用已保存代码来源和凭证测试 Git 服务连接与认证。 */
export async function testApplicationSourceConnection(applicationId: number): Promise<GitConnectionTestResult> {
  const response = await http.post<ApiResponse<GitConnectionTestResult>>(
    `/applications/${applicationId}/source-config/connection-tests`,
    undefined,
    { timeout: GIT_REMOTE_TIMEOUT_MILLIS },
  )
  return response.data.data
}

/** 使用当前代码来源表单草稿测试 Git 服务，不保存代码来源。 */
export async function testApplicationSourceConnectionDraft(
  applicationId: number,
  payload: GitConnectionTestPayload,
): Promise<GitConnectionTestResult> {
  const response = await http.post<ApiResponse<GitConnectionTestResult>>(
    `/applications/${applicationId}/source-config/connection-tests/draft`,
    payload,
    { timeout: GIT_REMOTE_TIMEOUT_MILLIS },
  )
  return response.data.data
}

/** 使用当前仓库地址和凭证草稿读取远程分支，不保存代码来源。 */
export async function fetchRemoteBranches(applicationId: number, payload: GitBranchQueryPayload): Promise<string[]> {
  const response = await http.post<ApiResponse<{ branches: string[] }>>(
    `/applications/${applicationId}/source-config/branches`,
    payload,
    { timeout: GIT_REMOTE_TIMEOUT_MILLIS },
  )
  return response.data.data.branches
}

/**
 * 查询构建配置；应用为空时返回全部配置，可仅读取总数以减少列表加载数据量。
 *
 * @param silent 调用方已有局部 loading 时传 true,跳过全局加载遮罩避免同时出现两个转圈
 */
export async function fetchBuildConfigs(
  applicationId?: number,
  pageNo = 1,
  pageSize = 100,
  silent = false,
): Promise<PageResponse<BuildConfig>> {
  const response = await http.get<ApiResponse<PageResponse<BuildConfig>>>('/build-configs', {
    ...(silent ? { headers: { 'X-Silent-Loading': 'true' } } : {}),
    params: { applicationId, pageNo, pageSize },
  })
  return response.data.data
}

/** 查询单条构建配置详情。 */
export async function fetchBuildConfig(id: number): Promise<BuildConfig> {
  const response = await http.get<ApiResponse<BuildConfig>>(`/build-configs/${id}`)
  return response.data.data
}

/** 新增构建配置。 */
export async function createBuildConfig(payload: BuildConfigPayload): Promise<BuildConfig> {
  const response = await http.post<ApiResponse<BuildConfig>>('/build-configs', payload)
  return response.data.data
}

/** 修改构建配置。 */
export async function updateBuildConfig(id: number, payload: BuildConfigPayload): Promise<BuildConfig> {
  const response = await http.put<ApiResponse<BuildConfig>>(`/build-configs/${id}`, payload)
  return response.data.data
}

/** 新增环境构建配置，同时保存所选应用的代码来源。 */
export async function createBuildConfigWithSource(payload: ApplicationBuildConfigPayload): Promise<BuildConfig> {
  const response = await http.post<ApiResponse<BuildConfig>>('/build-configs/with-source', payload)
  return response.data.data
}

/** 修改环境构建配置，同时保存所选应用的代码来源。 */
export async function updateBuildConfigWithSource(id: number, payload: ApplicationBuildConfigPayload): Promise<BuildConfig> {
  const response = await http.put<ApiResponse<BuildConfig>>(`/build-configs/${id}/with-source`, payload)
  return response.data.data
}

/** 启用或停用构建配置。 */
export async function updateBuildConfigStatus(id: number, status: number): Promise<BuildConfig> {
  const response = await http.put<ApiResponse<BuildConfig>>(`/build-configs/${id}/status`, null, { params: { status } })
  return response.data.data
}

/** 删除构建配置。 */
export async function removeBuildConfig(id: number): Promise<void> {
  await http.delete(`/build-configs/${id}`)
}

/** 静态预览构建配置，不保存也不执行构建。 */
export async function previewBuildConfig(payload: BuildConfigPayload): Promise<BuildConfig> {
  const response = await http.post<ApiResponse<BuildConfig>>('/build-configs/preview', payload)
  return response.data.data
}

/** 分页查询打包记录。 */
export async function fetchBuildTasks(applicationId?: number, environmentId?: number, status?: BuildTaskStatus, pageNo = 1, pageSize = 10): Promise<PageResponse<BuildTask>> {
  const response = await http.get<ApiResponse<PageResponse<BuildTask>>>('/build-tasks', { params: { applicationId, environmentId, status, pageNo, pageSize } })
  return response.data.data
}

/** 基于已有构建配置创建打包任务。 */
export async function createBuildTask(buildConfigId: number, branchName?: string): Promise<BuildTask> {
  const response = await http.post<ApiResponse<BuildTask>>('/build-tasks', { buildConfigId, branchName: branchName || undefined })
  return response.data.data
}

/** 请求取消排队或执行中的打包任务。 */
export async function cancelBuildTask(id: number): Promise<void> { await http.post(`/build-tasks/${id}/cancel`) }
/** 删除终态打包任务以及平台管理的日志和制品。 */
export async function removeBuildTask(id: number): Promise<void> { await http.delete(`/build-tasks/${id}`) }
/** 按字节偏移量读取日志增量。 */
export async function fetchBuildTaskLogs(id: number, offset: number): Promise<BuildTaskLog> { const response = await http.get<ApiResponse<BuildTaskLog>>(`/build-tasks/${id}/logs`, { params: { offset } }); return response.data.data }
/**
 * 构造需要浏览器鉴权拦截器的制品下载地址。
 * 下载期间不展示全局遮罩：制品体积较大时遮罩会锁住整页点击，且失败已有提示。
 */
export async function downloadBuildArtifact(id: number, artifactName: string): Promise<void> {
  const response = await http.get(`/build-artifacts/${id}/download`, {
    responseType: 'blob',
    headers: { 'X-Silent-Loading': 'true' },
  })
  const url = URL.createObjectURL(response.data as Blob)
  const link = document.createElement('a'); link.href = url; link.download = artifactName; link.click(); URL.revokeObjectURL(url)
}
