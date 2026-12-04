import http from '@/api/http'

/** 全局构建运行环境配置接口。 */

interface ApiResponse<T> {
  code: number
  message: string
  data: T
}

export interface BuildRuntimeConfigPayload {
  workspaceRoot: string
  /** 构建 JDK 安装目录，留空表示沿用服务进程自身的 JAVA_HOME。 */
  buildJavaHome?: string | null
  /** 生成发布说明时最多分析的提交条数，1-50，留空按默认值处理。 */
  noteMaxCommits?: number | null
}

export interface BuildRuntimeConfig {
  workspaceRoot: string | null
  buildJavaHome: string | null
  /** 生成发布说明时最多分析的提交条数。 */
  noteMaxCommits: number
}

export interface BuildWorkspaceCheckResult {
  workspaceRoot: string
  message: string
}

export interface JavaHomeCheckResult {
  javaHome: string
  javaMajorVersion: number
  message: string
}

/** 扫描到的单个 JDK 选项。 */
export interface JavaHomeOption {
  javaHome: string
  javaMajorVersion: number
  /** java -version 输出摘要，用于区分不同发行版。 */
  versionLine: string
}

/** 本机 JDK 扫描结果。 */
export interface JavaHomeScanResult {
  /** WINDOWS、LINUX 或 MACOS，用于提示路径格式。 */
  platform: string
  options: JavaHomeOption[]
}

/** 查询构建临时根目录。 */
export async function fetchBuildRuntimeConfig(): Promise<BuildRuntimeConfig> {
  const response = await http.get<ApiResponse<BuildRuntimeConfig>>('/global-config/build-runtime')
  return response.data.data
}

/** 保存构建临时根目录。 */
export async function saveBuildRuntimeConfig(payload: BuildRuntimeConfigPayload): Promise<BuildRuntimeConfig> {
  const response = await http.put<ApiResponse<BuildRuntimeConfig>>('/global-config/build-runtime', payload)
  return response.data.data
}

/** 检测未保存的构建临时根目录。 */
export async function checkBuildWorkspace(payload: BuildRuntimeConfigPayload): Promise<BuildWorkspaceCheckResult> {
  const response = await http.post<ApiResponse<BuildWorkspaceCheckResult>>('/global-config/build-runtime/directory-checks', payload)
  return response.data.data
}

/** 检测未保存的构建 JDK 路径是否可用，返回识别到的主版本号。 */
export async function checkBuildJavaHome(payload: { javaHome: string }): Promise<JavaHomeCheckResult> {
  const response = await http.post<ApiResponse<JavaHomeCheckResult>>('/global-config/build-runtime/java-home-checks', payload)
  return response.data.data
}

/** 扫描本机已安装的 JDK，供页面直接选择。需要逐个执行 java -version，单独放宽超时。 */
export async function fetchBuildJavaHomeOptions(): Promise<JavaHomeScanResult> {
  const response = await http.get<ApiResponse<JavaHomeScanResult>>('/global-config/build-runtime/java-home-options', {
    timeout: 60_000,
  })
  return response.data.data
}

/** 智能配置保存请求；接口密钥为空表示不修改，clearApiKey 为 true 时清除已保存的密钥。 */
export interface AiConfigPayload {
  enabled: boolean
  baseUrl?: string | null
  model?: string | null
  apiKey?: string | null
  clearApiKey?: boolean
}

/** 智能配置展示数据，不包含密钥明文。 */
export interface AiConfig {
  switchOn: boolean
  enabled: boolean
  baseUrl: string | null
  model: string | null
  apiKeyConfigured: boolean
  secretKeyConfigured: boolean
  statusHint: string
}

/** 查询智能配置。 */
export async function fetchAiConfig(): Promise<AiConfig> {
  const response = await http.get<ApiResponse<AiConfig>>('/global-config/ai')
  return response.data.data
}

/** 保存智能配置。 */
export async function saveAiConfig(payload: AiConfigPayload): Promise<AiConfig> {
  const response = await http.put<ApiResponse<AiConfig>>('/global-config/ai', payload)
  return response.data.data
}

/** 智能配置连通性测试请求；留空的字段回落到已保存的配置。 */
export interface AiConfigTestPayload {
  baseUrl?: string | null
  model?: string | null
  apiKey?: string | null
}

/** 智能配置连通性测试结果。 */
export interface AiConfigTestResult {
  success: boolean
  elapsedMs: number
  model: string
  message: string
}

/**
 * 测试智能配置是否可用。需真实调用模型，单独放宽超时。
 * 后端建连上限 10s、读取上限 60s，前端超时必须大于两者之和，
 * 否则会在后端仍在等待模型返回时先行中断，只给出一句 axios 超时提示。
 */
export async function testAiConfig(payload: AiConfigTestPayload): Promise<AiConfigTestResult> {
  const response = await http.post<ApiResponse<AiConfigTestResult>>(
    '/global-config/ai/connection-checks',
    payload,
    { timeout: 90_000 },
  )
  return response.data.data
}
