import http from '@/api/http'

/** 操作日志查询接口数据模型。日志只读，无新增/修改/删除入口。 */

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

/** 操作日志列表项，不含 detail 大字段。 */
export interface OperationLog {
  id: number
  operationTime: string
  operatorUserId: number
  operatorName: string
  module: string
  operationType: string
  operationDesc: string
  targetType: string | null
  targetId: string | null
  targetName: string | null
  status: string
  durationMs: number | null
  ip: string | null
}

/** 操作日志详情，含完整脱敏摘要与诊断字段。 */
export interface OperationLogDetail extends OperationLog {
  detail: string | null
  requestUri: string | null
  requestMethod: string | null
  traceId: string | null
  errorMessage: string | null
}

/** 分页查询条件。 */
export interface OperationLogQuery {
  startTime?: string
  endTime?: string
  operatorUserId?: number | null
  operatorName?: string
  module?: string
  operationType?: string
  targetType?: string
  targetId?: string
  keyword?: string
  status?: string
  pageNo?: number
  pageSize?: number
}

/** 分页查询操作日志。 */
export async function fetchOperationLogs(query: OperationLogQuery = {}): Promise<PageResponse<OperationLog>> {
  const response = await http.get<ApiResponse<PageResponse<OperationLog>>>('/operation-logs', {
    params: {
      startTime: query.startTime || undefined,
      endTime: query.endTime || undefined,
      operatorUserId: query.operatorUserId || undefined,
      operatorName: query.operatorName || undefined,
      module: query.module || undefined,
      operationType: query.operationType || undefined,
      targetType: query.targetType || undefined,
      targetId: query.targetId || undefined,
      keyword: query.keyword || undefined,
      status: query.status || undefined,
      pageNo: query.pageNo ?? 1,
      pageSize: query.pageSize ?? 20,
    },
  })
  return response.data.data
}

/** 查询单条操作日志详情。 */
export async function fetchOperationLogDetail(id: number): Promise<OperationLogDetail> {
  const response = await http.get<ApiResponse<OperationLogDetail>>(`/operation-logs/${id}`)
  return response.data.data
}
