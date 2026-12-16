import http from '@/api/http'

/** 数据库配置与脚本执行模块接口数据模型。 */

interface ApiResponse<T> {
  code: number
  message: string
  data: T
}

export interface PageResponse<T> {
  records: T[]
  total: number
  pageNo: number
  pageSize: number
}

export interface DatabaseConfig {
  id: number
  configName: string
  databaseType: string
  databaseTypeLabel: string
  host: string
  port: number
  jdbcUrl: string
  databaseName: string
  username: string
  driverClass: string
  status: number
  description: string | null
  createTime: string
}

export interface DatabaseConfigPayload {
  configName: string
  databaseType: string
  host: string
  port: number | null
  databaseName: string
  username: string
  password: string
  status: number
  description: string
}

export interface DatabaseTypeOption {
  value: string
  label: string
  defaultPort: number
  driverClass: string
}

export interface DbScript {
  id: number
  scriptDate: string
  databaseConfigId: number
  databaseConfigName: string | null
  provider: string | null
  sqlContent: string
  status: string
  executionCount: number
  lastExecutionId: number | null
  description: string | null
  createTime: string
  updateTime: string
}

export interface DbScriptPayload {
  scriptDate: string
  provider: string
  databaseConfigId: number | null
  sqlContent: string
  description: string
}

/** 一键执行结果明细。 */
export interface DbScriptBatchItem {
  scriptId: number
  scriptDate: string
  provider: string | null
  description: string | null
  databaseConfigName: string | null
  success: boolean
  executionNo: string | null
  message: string
}

/** 一键执行汇总结果。 */
export interface DbScriptBatchResult {
  total: number
  successCount: number
  failedCount: number
  items: DbScriptBatchItem[]
}

/** 批量状态流转结果（标记已同步 / 重置）。 */
export interface DbScriptBatchStatusResult {
  total: number
  successCount: number
  skippedCount: number
}

export interface DbScriptExecution {
  id: number
  scriptId: number
  databaseConfigId: number
  executionNo: string
  triggerType: string
  releaseApplicationId: number | null
  status: string
  startedTime: string
  endTime: string | null
  durationMs: number | null
  executedBy: number
  operatorName: string
  resultMessage: string | null
}

export interface DbScriptLog {
  executionNo: string
  content: string
  size: number
  resultMessage: string | null
}

/** 脚本执行计划中的单条语句预览。 */
export interface DbScriptStatementPlan {
  sequence: number
  statementType: string
  statementTypeLabel: string
  sql: string
  riskLevel: string
  warning: string | null
}

/** 脚本执行计划响应，来自服务端只读解析结果。 */
export interface DbScriptExecutionPlan {
  scriptId: number
  databaseConfigId: number
  databaseConfigName: string
  databaseName: string
  databaseType: string
  production: boolean
  statementCount: number
  strategy: 'TRANSACTIONAL' | 'AUTO_COMMIT' | 'REJECTED'
  strategyLabel: string
  canExecute: boolean
  warnings: string[]
  statements: DbScriptStatementPlan[]
}

export interface DbScriptQuery {
  databaseConfigId?: number | null
  status?: string
  keyword?: string
  pageNo?: number
  pageSize?: number
}

/** 分页查询数据库配置。 */
export async function fetchDatabaseConfigs(keyword = '', pageNo = 1, pageSize = 10): Promise<PageResponse<DatabaseConfig>> {
  const response = await http.get<ApiResponse<PageResponse<DatabaseConfig>>>('/database-configs', {
    params: { keyword: keyword || undefined, pageNo, pageSize },
  })
  return response.data.data
}

/** 查询启用数据库配置的下拉列表。 */
export async function fetchDatabaseConfigOptions(): Promise<DatabaseConfig[]> {
  const response = await http.get<ApiResponse<DatabaseConfig[]>>('/database-configs/options')
  return response.data.data
}

/** 查询支持的数据库类型，自动带出默认端口与驱动。 */
export async function fetchDatabaseTypes(): Promise<DatabaseTypeOption[]> {
  const response = await http.get<ApiResponse<DatabaseTypeOption[]>>('/database-configs/database-types')
  return response.data.data
}

/** 新增数据库配置。 */
export async function createDatabaseConfig(payload: DatabaseConfigPayload): Promise<DatabaseConfig> {
  const response = await http.post<ApiResponse<DatabaseConfig>>('/database-configs', payload)
  return response.data.data
}

/** 修改数据库配置。 */
export async function updateDatabaseConfig(id: number, payload: DatabaseConfigPayload): Promise<DatabaseConfig> {
  const response = await http.put<ApiResponse<DatabaseConfig>>(`/database-configs/${id}`, payload)
  return response.data.data
}

/** 删除数据库配置。 */
export async function removeDatabaseConfig(id: number): Promise<void> {
  await http.delete(`/database-configs/${id}`)
}

/** 测试已保存配置的数据库连接。 */
export async function testDatabaseConfig(id: number): Promise<string> {
  const response = await http.post<ApiResponse<string>>(`/database-configs/${id}/test`)
  return response.data.data
}

/** 按表单参数测试连通性，保存前即可验证。 */
export async function testDatabaseConfigDraft(payload: DatabaseConfigPayload): Promise<string> {
  const response = await http.post<ApiResponse<string>>('/database-configs/test', payload)
  return response.data.data
}

/** 分页查询数据库脚本。 */
export async function fetchDbScripts(query: DbScriptQuery = {}): Promise<PageResponse<DbScript>> {
  const response = await http.get<ApiResponse<PageResponse<DbScript>>>('/db-scripts', {
    params: {
      databaseConfigId: query.databaseConfigId || undefined,
      status: query.status || undefined,
      keyword: query.keyword || undefined,
      pageNo: query.pageNo ?? 1,
      pageSize: query.pageSize ?? 10,
    },
  })
  return response.data.data
}

/** 新增数据库脚本。 */
export async function createDbScript(payload: DbScriptPayload): Promise<DbScript> {
  const response = await http.post<ApiResponse<DbScript>>('/db-scripts', payload)
  return response.data.data
}

/** 修改数据库脚本。 */
export async function updateDbScript(id: number, payload: DbScriptPayload): Promise<DbScript> {
  const response = await http.put<ApiResponse<DbScript>>(`/db-scripts/${id}`, payload)
  return response.data.data
}

/** 删除数据库脚本。 */
export async function removeDbScript(id: number): Promise<void> {
  await http.delete(`/db-scripts/${id}`)
}

/** 手动执行脚本，生产环境需 confirm=true。 */
export async function executeDbScript(id: number, confirm = false): Promise<DbScriptExecution> {
  const response = await http.post<ApiResponse<DbScriptExecution>>(`/db-scripts/${id}/execute`, null, {
    params: { confirm },
  })
  return response.data.data
}

/** 查询单条脚本的执行计划，只读预览，不执行 SQL。 */
export async function fetchDbScriptExecutionPlan(id: number): Promise<DbScriptExecutionPlan> {
  const response = await http.get<ApiResponse<DbScriptExecutionPlan>>(`/db-scripts/${id}/execution-plan`)
  return response.data.data
}

/** 人工标记脚本为已同步。 */
export async function markDbScriptSynced(id: number): Promise<DbScript> {
  const response = await http.post<ApiResponse<DbScript>>(`/db-scripts/${id}/mark-synced`)
  return response.data.data
}

/** 一键执行全部未同步脚本，生产环境需 confirm=true。 */
export async function executeAllDbScripts(confirm = false): Promise<DbScriptBatchResult> {
  const response = await http.post<ApiResponse<DbScriptBatchResult>>('/db-scripts/execute-all', null, {
    params: { confirm },
  })
  return response.data.data
}

/** 人工重置脚本为未同步。 */
export async function resetDbScript(id: number, reason: string): Promise<DbScript> {
  const response = await http.post<ApiResponse<DbScript>>(`/db-scripts/${id}/reset`, { reason })
  return response.data.data
}

/** 批量标记脚本为已同步。 */
export async function markDbScriptsSynced(ids: number[]): Promise<DbScriptBatchStatusResult> {
  const response = await http.post<ApiResponse<DbScriptBatchStatusResult>>('/db-scripts/batch-mark-synced', { ids })
  return response.data.data
}

/** 批量重置脚本为未同步。 */
export async function resetDbScripts(ids: number[], reason: string): Promise<DbScriptBatchStatusResult> {
  const response = await http.post<ApiResponse<DbScriptBatchStatusResult>>('/db-scripts/batch-reset', { ids, reason })
  return response.data.data
}

/** 查询脚本执行历史。 */
export async function fetchDbScriptExecutions(scriptId: number): Promise<DbScriptExecution[]> {
  const response = await http.get<ApiResponse<DbScriptExecution[]>>(`/db-scripts/${scriptId}/executions`)
  return response.data.data
}

/** 读取执行日志。 */
/** 查询某次发布触发的数据库脚本执行记录。 */
export async function fetchDbScriptExecutionsByRelease(releaseApplicationId: number): Promise<DbScriptExecution[]> {
  const response = await http.get<ApiResponse<DbScriptExecution[]>>(`/db-script-executions/by-release/${releaseApplicationId}`)
  return response.data.data
}

export async function fetchDbScriptLog(executionId: number): Promise<DbScriptLog> {
  const response = await http.get<ApiResponse<DbScriptLog>>(`/db-script-executions/${executionId}/log`)
  return response.data.data
}

/** 下载完整执行日志。 */
export async function downloadDbScriptLog(execution: DbScriptExecution): Promise<void> {
  const response = await http.get<Blob>(`/db-script-executions/${execution.id}/log/download`, {
    responseType: 'blob',
  })
  const url = URL.createObjectURL(response.data)
  const link = document.createElement('a')
  link.href = url
  link.download = `${execution.executionNo || 'db-script'}.log`
  link.click()
  URL.revokeObjectURL(url)
}

/** 从响应头解析下载文件名，兼容 RFC 5987 的 filename*=UTF-8'' 编码。 */
function saveBlobResponse(response: { data: Blob; headers: Record<string, unknown> }, fallbackName: string): void {
  const headerValue = (key: string): string => {
    const value = response.headers[key]
    return typeof value === 'string' ? value : ''
  }
  const disposition = headerValue('content-disposition')
  const encoded = /filename\*=UTF-8''([^;]+)/i.exec(disposition)?.[1]
  const plain = /filename="([^"]+)"/i.exec(disposition)?.[1]
  let fileName = fallbackName
  try {
    if (encoded) fileName = decodeURIComponent(encoded)
    else if (plain) fileName = plain
  } catch {
    fileName = fallbackName
  }
  const url = URL.createObjectURL(response.data)
  const link = document.createElement('a')
  link.href = url
  link.download = fileName
  link.click()
  URL.revokeObjectURL(url)
}

/** 下载单条脚本为 SQL 文件。 */
export async function downloadDbScript(id: number): Promise<void> {
  const response = await http.get<Blob>(`/db-scripts/${id}/download`, { responseType: 'blob' })
  saveBlobResponse(response, `db_script_${id}.sql`)
}

/** 按当前筛选条件批量下载脚本为 SQL 文件。 */
export async function downloadDbScripts(query: DbScriptQuery = {}): Promise<void> {
  const response = await http.get<Blob>('/db-scripts/download', {
    params: {
      databaseConfigId: query.databaseConfigId || undefined,
      status: query.status || undefined,
      keyword: query.keyword || undefined,
    },
    responseType: 'blob',
  })
  saveBlobResponse(response, 'db_scripts.sql')
}
