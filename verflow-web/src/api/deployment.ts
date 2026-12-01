import http from '@/api/http'
import type { PageResponse } from '@/api/application'

/** 发布配置接口的数据模型与请求方法。 */

interface ApiResponse<T> { code: number; message: string; data: T }

export type DeploymentMode = 'SERIAL' | 'PARALLEL'
export type DeploymentVariableType = 'PATH' | 'NAME' | 'PORT' | 'URL_PATH' | 'ENUM' | 'INTEGER' | 'BOOLEAN' | 'STATUS_CODES'

export interface DeploymentConfigVariable {
  id?: number
  variableKey: string
  valueType: DeploymentVariableType
  plainValue: string
  sortOrder: number
  remark: string | null
}

export interface DeploymentConfig {
  id: number
  configName: string
  applicationId: number
  applicationName: string
  applicationType: 'ZIP' | 'JAR' | 'WAR'
  environmentId: number
  environmentName: string
  hostGroupId: number
  databaseConfigId: number | null
  databaseConfigName: string | null
  hostGroupName: string
  enabledHostCount: number
  hosts: DeploymentConfigHost[]
  deploymentMode: DeploymentMode
  maxParallelism: number
  status: number
  remark: string | null
  deploymentTargetSummary: string | null
  variables: DeploymentConfigVariable[]
}
export interface DeploymentConfigHost { id: number; hostName: string; hostAddress: string; sshPort: number }

export interface DeploymentConfigPayload {
  configName: string
  applicationId: number | null
  environmentId: number | null
  hostGroupId: number | null
  databaseConfigId: number | null
  hostIds: number[]
  deploymentMode: DeploymentMode
  maxParallelism: number
  status: number
  remark: string
  variables: DeploymentConfigVariable[]
}

export async function fetchDeploymentConfigs(applicationId?: number, environmentId?: number, status?: number, pageNo = 1, pageSize = 10): Promise<PageResponse<DeploymentConfig>> {
  const response = await http.get<ApiResponse<PageResponse<DeploymentConfig>>>('/deployment-configs', { params: { applicationId, environmentId, status, pageNo, pageSize } })
  return response.data.data
}
export async function createDeploymentConfig(payload: DeploymentConfigPayload): Promise<DeploymentConfig> {
  return (await http.post<ApiResponse<DeploymentConfig>>('/deployment-configs', payload)).data.data
}
/** 查询发布配置详情。 */
export async function fetchDeploymentConfig(id: number): Promise<DeploymentConfig> {
  return (await http.get<ApiResponse<DeploymentConfig>>(`/deployment-configs/${id}`)).data.data
}
export async function updateDeploymentConfig(id: number, payload: DeploymentConfigPayload): Promise<DeploymentConfig> {
  return (await http.put<ApiResponse<DeploymentConfig>>(`/deployment-configs/${id}`, payload)).data.data
}
export async function updateDeploymentConfigStatus(id: number, status: number): Promise<DeploymentConfig> {
  return (await http.put<ApiResponse<DeploymentConfig>>(`/deployment-configs/${id}/status`, null, { params: { status } })).data.data
}
export async function removeDeploymentConfig(id: number): Promise<void> { await http.delete(`/deployment-configs/${id}`) }
export async function previewDeploymentConfig(payload: DeploymentConfigPayload): Promise<DeploymentConfig> {
  return (await http.post<ApiResponse<DeploymentConfig>>('/deployment-configs/preview', payload)).data.data
}
