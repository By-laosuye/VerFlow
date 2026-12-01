/**
 * 发布相关页面的通用展示格式化工具。
 *
 * @author laosuye
 */

/** 将字节数格式化为易读大小,无法识别时返回占位符。 */
export function formatFileSize(bytes: number | null | undefined): string {
  if (bytes === null || bytes === undefined || Number.isNaN(bytes)) return '-'
  if (bytes <= 0) return '0 B'
  const units = ['B', 'KB', 'MB', 'GB']
  let size = bytes
  let unitIndex = 0
  while (size >= 1024 && unitIndex < units.length - 1) {
    size /= 1024
    unitIndex += 1
  }
  return `${size >= 100 || unitIndex === 0 ? Math.round(size) : size.toFixed(1)} ${units[unitIndex]}`
}

/** 将后端返回的 ISO 时间格式化为“日期 时间”,空值返回占位符。 */
export function formatDateTime(value: string | null | undefined): string {
  if (!value) return '-'
  return value.replace('T', ' ').replace(/\.\d+$/, '')
}

/**
 * 版本号短写:与被比较版本同一天时只保留 V 序号,例如 20261130.V8 → V8。
 * 用于列表窄列与“回滚至 X”这类从属位置,避免重复一长串日期。
 */
export function shortVersion(version: string | null | undefined, base: string): string {
  if (!version) return '-'
  const datePart = base.split('.')[0]
  const prefix = `${datePart}.`
  return version.startsWith(prefix) ? version.slice(prefix.length) : version
}