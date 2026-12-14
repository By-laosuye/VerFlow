/**
 * 后台侧边栏菜单的单一数据源。
 *
 * 菜单项路径与路由表保持一致；标题在渲染时从路由元数据读取，
 * 分组标题以常量形式同时提供给路由面包屑使用，避免名称在多处漂移。
 *
 * @author laosuye
 */
import type { Component } from 'vue'
import { Bell, Box, Coin, Connection, Document, Files, HomeFilled, Key, List, Monitor, Promotion, Setting, Tickets, Timer, User } from '@element-plus/icons-vue'

/** 菜单分组标题常量，路由 meta.breadcrumb.group 引用本常量以统一面包屑分组名。 */
export const MENU_GROUP = {
  BASIC: '基础配置',
  DATABASE: '数据库管理',
  DELIVERY: '交付管理',
  SYSTEM: '平台设置',
} as const

/** 单个导航入口：路径决定跳转目标，图标只承担视觉识别。 */
export interface MenuEntry {
  /** 与路由表一致的静态路径，作为菜单 index 与激活匹配依据。 */
  path: string
  /** 侧边栏图标组件。 */
  icon: Component
}

/** 带分组标题的导航入口集合，数组顺序即侧边栏展示顺序。 */
export interface MenuGroupConfig {
  /** 分组标题，取自 MENU_GROUP。 */
  title: string
  /** 分组图标，收起侧栏时用于辨识分组。 */
  icon: Component
  /** 分组下的导航入口。 */
  items: MenuEntry[]
}

/** 直接挂在菜单根部、不归属分组的入口。 */
export const STANDALONE_ENTRIES: MenuEntry[] = [
  { path: '/', icon: HomeFilled },
  { path: '/messages', icon: Bell },
]

/** 按业务归类的导航入口。 */
export const MENU_GROUP_ENTRIES: MenuGroupConfig[] = [
  {
    title: MENU_GROUP.BASIC,
    icon: Monitor,
    items: [
      { path: '/hosts', icon: Monitor },
      { path: '/environments', icon: Connection },
      { path: '/applications', icon: Files },
      { path: '/git-credentials', icon: Key },
    ],
  },
  {
    title: MENU_GROUP.DATABASE,
    icon: Coin,
    items: [
      { path: '/database-configs', icon: Coin },
      { path: '/db-scripts', icon: Document },
    ],
  },
  {
    title: MENU_GROUP.DELIVERY,
    icon: Box,
    items: [
      { path: '/build-configs', icon: Box },
      { path: '/deployment-configs', icon: Promotion },
      { path: '/release-applications', icon: Tickets },
      { path: '/scheduled-tasks', icon: Timer },
    ],
  },
  {
    title: MENU_GROUP.SYSTEM,
    icon: Setting,
    items: [
      { path: '/users', icon: User },
      { path: '/operation-logs', icon: List },
      { path: '/global-config', icon: Setting },
    ],
  },
]
