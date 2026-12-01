import http from '@/api/http'

/** 环境配置接口的数据模型与请求方法。 */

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

export interface Environment {
  id: number
  environmentCode: string
  environmentName: string
  springProfile: string
  status: number
  description: string | null
}

export interface EnvironmentPayload {
  environmentCode: string
  environmentName: string
  springProfile: string
  status: number
  description: string
}

/** 按环境编码或名称分页查询环境。 */
export async function fetchEnvironments(keyword = '', pageNo = 1, pageSize = 10): Promise<PageResponse<Environment>> {
  const response = await http.get<ApiResponse<PageResponse<Environment>>>('/environments', {
    params: { keyword: keyword || undefined, pageNo, pageSize },
  })
  return response.data.data
}

/** 新增环境。 */
export async function createEnvironment(payload: EnvironmentPayload): Promise<Environment> {
  const response = await http.post<ApiResponse<Environment>>('/environments', payload)
  return response.data.data
}

/** 修改环境基础信息。 */
export async function updateEnvironment(id: number, payload: EnvironmentPayload): Promise<Environment> {
  const response = await http.put<ApiResponse<Environment>>(`/environments/${id}`, payload)
  return response.data.data
}

/** 逻辑删除环境。 */
export async function removeEnvironment(id: number): Promise<void> {
  await http.delete(`/environments/${id}`)
}
