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
  /** 是否需要备份：1-备份，0-不备份并清理历史备份与临时目录。 */
  backupEnabled: number
  status: number
  remark: string | null
  deploymentTargetSummary: string | null
  variables: DeploymentConfigVariable[]
  scriptMode: number
  scriptConfig: DeploymentScriptConfig | null
  startScriptContent: string | null
  stopScriptContent: string | null
}
export interface DeploymentConfigHost { id: number; hostName: string; hostAddress: string; sshPort: number }

/** 脚本形态：JAR 独立进程，或重启外部 Tomcat 容器。 */
export type DeploymentScriptFlavor = 'JAVA_PROCESS' | 'TOMCAT_CONTAINER'
/** 日志方式：PLATFORM-脚本接管输出写入日志路径；APPLICATION-应用自身写日志，平台只读。 */
export type DeploymentLogMode = 'PLATFORM' | 'APPLICATION'

/**
 * 平台生成启动脚本的参数。
 * JAR 与 WAR 共用同一套字段：启动参数统一放在 jvmOpts 里，
 * Spring Profile、服务端口等一律写成 -D 参数，不再单独建模。
 */
export interface DeploymentScriptConfig {
  flavor: DeploymentScriptFlavor
  javaHome: string
  jvmOpts: string
  stopWaitSeconds: number
  catalinaHome: string
  startupScript: string
  shutdownScript: string
  logMode: DeploymentLogMode
}

/** 脚本预览结果：单脚本，内含先停止旧进程再启动。 */
export interface DeploymentScriptPreview {
  flavor: DeploymentScriptFlavor
  scriptContent: string
}

/** 脚本预览请求：只带目录、日志路径与脚本参数，不校验主机与环境。 */
export interface DeploymentScriptPreviewPayload {
  applicationType: 'JAR' | 'WAR'
  applicationName: string
  serviceRoot: string
  deployDirectory: string
  /** 日志路径，会写进脚本由脚本自己重定向；留空使用默认值。 */
  logPath: string
  /** 当前发布配置所属环境，用于带入环境里配置的 Spring Profile 参数。 */
  environmentId: number | null
  scriptConfig: DeploymentScriptConfig
}

export interface DeploymentConfigPayload {
  configName: string
  applicationId: number | null
  environmentId: number | null
  hostGroupId: number | null
  databaseConfigId: number | null
  hostIds: number[]
  deploymentMode: DeploymentMode
  maxParallelism: number
  /** 是否需要备份：1-备份，0-不备份并清理历史备份与临时目录。 */
  backupEnabled: number
  status: number
  remark: string
  scriptMode: number
  scriptConfig: DeploymentScriptConfig | null
  /**
   * 用户手动编辑过的启动脚本内容。
   * 传空表示由平台按 scriptConfig 渲染；传内容则直接落库，参数改动不再覆盖它。
   */
  startScriptContent?: string | null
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
/** 渲染发布脚本用于保存前预览，不写库。 */
export async function previewDeploymentScripts(payload: DeploymentScriptPreviewPayload): Promise<DeploymentScriptPreview> {
  return (await http.post<ApiResponse<DeploymentScriptPreview>>('/deployment-configs/script-preview', payload)).data.data
}

/** 脚本校验结果：只做静态检查，不执行脚本、不连接主机。 */
export interface DeploymentScriptValidateResult {
  valid: boolean
  message: string
}

/** 校验启动脚本语法（后端用 sh -n 解析）。 */
export async function validateDeploymentScript(scriptContent: string): Promise<DeploymentScriptValidateResult> {
  return (await http.post<ApiResponse<DeploymentScriptValidateResult>>('/deployment-configs/script-validate', { scriptContent })).data.data
}
