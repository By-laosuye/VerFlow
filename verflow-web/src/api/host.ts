import http from '@/api/http'

/** 主机管理接口的数据模型与请求方法。 */

interface ApiResponse<T> {
  code: number
  message: string
  data: T
}

export interface HostGroup {
  id: number
  groupName: string
  description: string | null
  defaultGroup: boolean
  hostCount: number
}

export interface Host {
  id: number
  hostName: string
  hostGroupId: number
  hostAddress: string
  sshPort: number
  loginUser: string
  loginType: 'PASSWORD' | 'PRIVATE_KEY'
  secretConfigured: boolean
  tempDirectory: string
  remark: string | null
  status: number
}

export interface PageResponse<T> {
  records: T[]
  total: number
  pageNo: number
  pageSize: number
}

export interface HostGroupPayload {
  groupName: string
  description: string
}

export interface HostPayload {
  hostName: string
  hostGroupId: number
  hostAddress: string
  sshPort: number
  loginUser: string
  loginType: 'PASSWORD' | 'PRIVATE_KEY'
  loginSecret?: string
  tempDirectory: string
  remark: string
  status: number
}

export interface ConnectionTestResult {
  success: boolean
  message: string
}

export async function fetchHostGroups(): Promise<HostGroup[]> {
  const response = await http.get<ApiResponse<HostGroup[]>>('/host-groups')
  return response.data.data
}

export async function createHostGroup(payload: HostGroupPayload): Promise<HostGroup> {
  const response = await http.post<ApiResponse<HostGroup>>('/host-groups', payload)
  return response.data.data
}

export async function updateHostGroup(id: number, payload: HostGroupPayload): Promise<HostGroup> {
  const response = await http.put<ApiResponse<HostGroup>>(`/host-groups/${id}`, payload)
  return response.data.data
}

export async function removeHostGroup(id: number): Promise<void> {
  await http.delete(`/host-groups/${id}`)
}

export async function fetchHosts(hostGroupId: number, pageNo = 1, pageSize = 10): Promise<PageResponse<Host>> {
  const response = await http.get<ApiResponse<PageResponse<Host>>>('/hosts', {
    params: { hostGroupId, pageNo, pageSize },
  })
  return response.data.data
}

export async function createHost(payload: HostPayload): Promise<Host> {
  const response = await http.post<ApiResponse<Host>>('/hosts', payload)
  return response.data.data
}

export async function updateHost(id: number, payload: HostPayload): Promise<Host> {
  const response = await http.put<ApiResponse<Host>>(`/hosts/${id}`, payload)
  return response.data.data
}

export async function removeHost(id: number): Promise<void> {
  await http.delete(`/hosts/${id}`)
}

export async function testHostConnection(id: number): Promise<ConnectionTestResult> {
  const response = await http.post<ApiResponse<ConnectionTestResult>>(`/hosts/${id}/connection-tests`)
  return response.data.data
}

/** 使用尚未保存的主机表单信息测试连接，不创建或修改主机记录。 */
export async function testHostConnectionDraft(payload: HostPayload): Promise<ConnectionTestResult> {
  const response = await http.post<ApiResponse<ConnectionTestResult>>('/hosts/connection-tests', payload)
  return response.data.data
}
