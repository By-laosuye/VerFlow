import http from '@/api/http'

/** 全局构建运行环境配置接口。 */

interface ApiResponse<T> {
  code: number
  message: string
  data: T
}

export interface BuildRuntimeConfigPayload {
  workspaceRoot: string
}

export interface BuildRuntimeConfig {
  workspaceRoot: string | null
}

export interface BuildWorkspaceCheckResult {
  workspaceRoot: string
  message: string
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
