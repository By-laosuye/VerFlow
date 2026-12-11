/**
 * 消息跳转地址的站内校验。
 *
 * 服务端渲染 linkPath 时已做白名单过滤，前端仍重新校验一次：库里可能残留历史版本写入的路径，
 * 一旦出现异常内容也不能把用户带到站外地址。消息中心「前往处理」与右下角弹窗提醒共用这一份规则，
 * 避免两处各写一套导致白名单不同步。
 *
 * @author laosuye
 */

/** 允许跳转的站内路径前缀，与后端 MessageTemplateRenderer 的白名单保持一致。 */
const ALLOWED_LINK_PREFIXES = ['/release-applications/', '/build-configs']

/** 允许出现在跳转地址中的查询参数，其余参数一律视为异常地址。 */
const ALLOWED_QUERY_KEYS = ['focus', 'hostId', 'taskNo']

/**
 * 判断消息携带的跳转地址是否安全可用。
 *
 * @param path 服务端渲染的跳转地址，可能为空
 * @return 可以放心交给 router.push 时返回 true
 */
export function canJumpToMessageTarget(path: string | null | undefined): boolean {
  if (!path || path.includes('\\') || path.startsWith('//')) return false
  const [rawPath, rawQuery] = path.split('?')
  if (!rawPath || !ALLOWED_LINK_PREFIXES.some(prefix => rawPath.startsWith(prefix))) return false
  if (!rawQuery) return true
  return rawQuery.split('&').every((pair) => {
    const key = pair.split('=')[0]
    return ALLOWED_QUERY_KEYS.includes(key)
  })
}
