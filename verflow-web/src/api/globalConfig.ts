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
}

export interface BuildRuntimeConfig {
  workspaceRoot: string | null
  buildJavaHome: string | null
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
