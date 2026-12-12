import { nextTick, onBeforeUnmount, onMounted, watch, type Ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useBreadcrumbStore } from '@/stores/breadcrumb'

/** 允许同步到 URL 的筛选字段白名单，避免令牌或凭证等敏感信息进入地址栏。 */
type SyncField = 'keyword' | 'pageNo' | 'pageSize' | 'status' | 'tab' | 'applicationId' | 'environmentId'
  | 'taskType' | 'taskNo' | 'creatorUserId' | 'scopeId'

/** 数字型字段从 URL 恢复时需要转换类型，其余字段保持字符串。 */
const NUMBER_FIELDS: SyncField[] = ['pageNo', 'pageSize', 'applicationId', 'environmentId', 'creatorUserId', 'scopeId']

/** 可被同步的 ref 类型，兼容筛选下拉的 null 与可选 ID。 */
type SyncRef = Ref

/** 字段默认值，null 表示「全部」这类不加筛选的状态。 */
type SyncDefaults = Partial<Record<SyncField, string | number | null>>

/**
 * 列表页筛选状态与 URL query 双向同步，并保存/恢复列表滚动位置。
 * 首次进入从 query 恢复，后续变化用 replace 写回，不污染浏览器历史。
 *
 * @author laosuye
 */
export function useListQuerySync(
  fields: Partial<Record<SyncField, SyncRef>>,
  defaults: SyncDefaults = {},
  scrollContainerSelector = '.admin-content',
): void {
  const route = useRoute()
  const router = useRouter()
  const breadcrumbStore = useBreadcrumbStore()
  const scrollKey = `${String(route.name)}:scroll`

  // 从 URL 恢复筛选条件，未命中时保留页面原有默认值。
  Object.entries(fields).forEach(([name, field]) => {
    const raw = route.query[name]
    if (typeof raw !== 'string' || raw === '') {
      return
    }
    const fallback = defaults[name as SyncField]
    field.value = NUMBER_FIELDS.includes(name as SyncField) ? Number(raw) || Number(fallback) || 0 : raw
  })

  const watchedRefs = Object.values(fields).filter((item): item is SyncRef => Boolean(item))

  // 筛选变化后写回 URL，等于默认值的字段直接移除以保持地址简洁。
  watch(watchedRefs, () => {
    const query: Record<string, string> = {}
    Object.entries(route.query).forEach(([key, value]) => {
      if (typeof value === 'string') {
        query[key] = value
      }
    })
    Object.entries(fields).forEach(([name, field]) => {
      const value = field.value
      const fallback = defaults[name as SyncField]
      if (value === '' || value === null || value === undefined || value === fallback) {
        delete query[name]
      } else {
        query[name] = String(value)
      }
    })
    void router.replace({ query })
  })

  // 离开页面前保存滚动位置，返回后恢复，避免用户重新寻找列表位置。
  onBeforeUnmount(() => {
    const container = document.querySelector(scrollContainerSelector)
    breadcrumbStore.setScroll(scrollKey, container?.scrollTop ?? 0)
  })

  onMounted(() => {
    const saved = breadcrumbStore.getScroll(scrollKey)
    if (saved === undefined || saved <= 0) {
      return
    }
    void nextTick(() => {
      const container = document.querySelector(scrollContainerSelector)
      if (container) {
        container.scrollTop = saved
      }
    })
  })
}
