import http from '@/api/http'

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

/** 系统用户信息，不含密码哈希。 */
export interface SysUser {
  id: number
  username: string
  displayName: string
  status: number
  lastLoginAt: string | null
  createTime: string
}

/** 新增用户参数。 */
export interface SysUserCreatePayload {
  username: string
  password: string
  displayName: string
}

/** 修改用户参数。 */
export interface SysUserUpdatePayload {
  displayName: string
  status: number
}

/** 分页查询用户。 */
export async function fetchUsers(pageNo = 1, pageSize = 20): Promise<PageResponse<SysUser>> {
  const response = await http.get<ApiResponse<PageResponse<SysUser>>>('/users', {
    params: { pageNo, pageSize },
  })
  return response.data.data
}

/** 新增用户。 */
export async function createUser(payload: SysUserCreatePayload): Promise<SysUser> {
  const response = await http.post<ApiResponse<SysUser>>('/users', payload)
  return response.data.data
}

/** 修改用户名称与启用状态。 */
export async function updateUser(id: number, payload: SysUserUpdatePayload): Promise<SysUser> {
  const response = await http.put<ApiResponse<SysUser>>(`/users/${id}`, payload)
  return response.data.data
}

/** 重置用户密码。 */
export async function resetUserPassword(id: number, password: string): Promise<void> {
  await http.put(`/users/${id}/password`, { password })
}

/** 修改本人密码。 */
export async function changeMyPassword(oldPassword: string, newPassword: string): Promise<void> {
  await http.put('/users/me/password', { oldPassword, newPassword })
}

/** 逻辑删除用户。 */
export async function removeUser(id: number): Promise<void> {
  await http.delete(`/users/${id}`)
}
