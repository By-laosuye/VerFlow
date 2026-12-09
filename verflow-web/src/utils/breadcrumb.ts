import type { RouteLocationNormalizedLoaded, Router } from 'vue-router'
import type { BreadcrumbItem, BreadcrumbMeta } from '@/types/breadcrumb'

/**
 * 生成动态标签的缓存键，格式为「路由名:记录ID」。
 * 键中包含记录 ID，同一详情页切换到不同记录时不会串用旧名称。
 */
export function getBreadcrumbLabelKey(route: RouteLocationNormalizedLoaded): string | null {
  if (!route.meta.breadcrumb?.dynamic || !route.params.id) {
    return null
  }
  return `${String(route.name)}:${String(route.params.id)}`
}

/**
 * 按「首页 / 分组 / 父级 / 当前级」生成面包屑节点。
 * 首页自身只有一级，避免与根节点重复。
 */
export function buildBreadcrumbItems(
  route: RouteLocationNormalizedLoaded,
  router: Router,
  meta: BreadcrumbMeta,
  label: string,
  parentQuery?: Record<string, string>,
): BreadcrumbItem[] {
  if (route.name === 'dashboard') {
    return [{ title: '首页看板', clickable: false }]
  }

  const items: BreadcrumbItem[] = [
    { title: '首页', to: { name: 'dashboard' }, clickable: true },
  ]

  if (meta.group) {
    items.push({ title: meta.group, clickable: false })
  }

  if (meta.parent) {
    items.push({
      title: findRouteTitle(router, meta.parent),
      to: { name: meta.parent, query: parentQuery },
      clickable: true,
    })
  }

  items.push({ title: label, clickable: false })
  return items
}

/** 从路由表读取父级标题，保证面包屑与侧边栏命名一致。 */
function findRouteTitle(router: Router, name: string): string {
  const matched = router.getRoutes().find((item) => item.name === name)
  return matched?.meta.breadcrumb?.title ?? matched?.meta.title ?? name
}
