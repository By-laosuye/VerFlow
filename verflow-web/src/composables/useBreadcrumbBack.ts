import { useRoute, useRouter } from 'vue-router'
import { useBreadcrumbStore } from '@/stores/breadcrumb'
import { getBreadcrumbLabelKey } from '@/utils/breadcrumb'

/**
 * 详情页统一的返回逻辑：优先回到进入时的来源列表（带原筛选条件），
 * 没有来源记录时回到路由配置声明的静态父级。
 *
 * @author laosuye
 */
export function useBreadcrumbBack(): { goBack: () => void } {
  const route = useRoute()
  const router = useRouter()
  const breadcrumbStore = useBreadcrumbStore()

  function goBack(): void {
    const parent = route.meta.breadcrumb?.parent
    if (!parent) {
      return
    }
    const labelKey = getBreadcrumbLabelKey(route)
    const source = labelKey ? breadcrumbStore.getSource(labelKey, parent) : undefined
    const to = source ? { name: source.name, query: source.query } : { name: parent }
    void router.push(to)
  }

  return { goBack }
}
