import http from '@/api/http'

/** 应用管理接口的数据模型与请求方法。 */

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

export type ApplicationType = 'ZIP' | 'JAR' | 'WAR'

export interface Application {
  id: number
  applicationCode: string
  applicationName: string
  applicationType: ApplicationType
  repositoryUrl: string | null
  artifactSourcePath: string | null
  artifactNameRule: string | null
  remark: string | null
}

export interface ApplicationPayload {
  applicationCode: string
  applicationName: string
  applicationType: ApplicationType
  repositoryUrl: string
  artifactSourcePath: string
  artifactNameRule: string
  remark: string
}

/** 按应用编码或名称分页查询应用。 */
export async function fetchApplications(keyword = '', pageNo = 1, pageSize = 10): Promise<PageResponse<Application>> {
  const response = await http.get<ApiResponse<PageResponse<Application>>>('/applications', {
    params: { keyword: keyword || undefined, pageNo, pageSize },
  })
  return response.data.data
}

/** 新增应用。 */
export async function createApplication(payload: ApplicationPayload): Promise<Application> {
  const response = await http.post<ApiResponse<Application>>('/applications', payload)
  return response.data.data
}

/** 修改应用基础信息。 */
export async function updateApplication(id: number, payload: ApplicationPayload): Promise<Application> {
  const response = await http.put<ApiResponse<Application>>(`/applications/${id}`, payload)
  return response.data.data
}

/** 逻辑删除应用。 */
export async function removeApplication(id: number): Promise<void> {
  await http.delete(`/applications/${id}`)
}
