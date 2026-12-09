import 'vue-router'

/** 面包屑节点：末级节点不可点击，父级节点携带返回时所需的上下文地址。 */
export interface BreadcrumbItem {
  /** 节点显示文本。 */
  title: string
  /** 点击后跳转的目标路由，仅可点击节点提供。 */
  to?: { name: string; query?: Record<string, string> }
  /** 是否可点击，末级节点固定为 false。 */
  clickable: boolean
}

/** 动态标签类型，决定末级文本从哪类业务实体读取。 */
export type BreadcrumbDynamicLabel = 'applicationName' | 'configName' | 'releaseNo'

/** 路由上的面包屑配置，显式声明分组、父级与动态标签规则。 */
export interface BreadcrumbMeta {
  /** 面包屑显示标题，未配置动态标签时直接使用。 */
  title: string
  /** 侧边栏分组名，作为面包屑第二级。 */
  group?: string
  /** 父级路由名称，作为面包屑倒数第二级。 */
  parent?: string
  /** 动态标签类型，存在时末级文本由业务页面注册。 */
  dynamic?: BreadcrumbDynamicLabel
  /** 动态标签尚未就绪时的回退标题。 */
  fallbackTitle?: string
  /** 预留的角色白名单，角色权限模块上线后接入。 */
  roles?: string[]
}

/** 来源快照：记录从哪个列表页进入当前页面，用于返回时恢复筛选条件。 */
export interface BreadcrumbSource {
  /** 来源路由名称。 */
  name: string
  /** 来源路由的 query，包含筛选与分页状态。 */
  query: Record<string, string>
}

declare module 'vue-router' {
  interface RouteMeta {
    title?: string
    public?: boolean
    requiresAuth?: boolean
    breadcrumb?: BreadcrumbMeta
  }
}
