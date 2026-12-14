import { createRouter, createWebHistory, type LocationQuery, type RouteRecordRaw } from 'vue-router'
import { MENU_GROUP } from '@/config/menu'
import { useAuthStore } from '@/stores/auth'
import { useBreadcrumbStore } from '@/stores/breadcrumb'
import { getBreadcrumbLabelKey } from '@/utils/breadcrumb'
import AdminLayout from '@/layouts/AdminLayout.vue'
import ApplicationManagementView from '@/views/application/ApplicationManagementView.vue'
import ApplicationDeliveryConfigView from '@/views/application/ApplicationDeliveryConfigView.vue'
import BuildConfigEntryView from '@/views/application/BuildConfigEntryView.vue'
import BuildConfigFormView from '@/views/application/BuildConfigFormView.vue'
import DashboardView from '@/views/dashboard/DashboardView.vue'
import DatabaseConfigView from '@/views/database/DatabaseConfigView.vue'
import DbScriptView from '@/views/database/DbScriptView.vue'
import EnvironmentManagementView from '@/views/environment/EnvironmentManagementView.vue'
import GitCredentialManagementView from '@/views/credential/GitCredentialManagementView.vue'
import BuildRuntimeConfigView from '@/views/global-config/BuildRuntimeConfigView.vue'
import HostManagementView from '@/views/host/HostManagementView.vue'
import DeploymentConfigView from '@/views/deployment/DeploymentConfigView.vue'
import DeploymentConfigFormView from '@/views/deployment/DeploymentConfigFormView.vue'
import ReleaseApplicationView from '@/views/release/ReleaseApplicationView.vue'
import ReleaseApplicationFormView from '@/views/release/ReleaseApplicationFormView.vue'
import ReleaseExecutionView from '@/views/release/ReleaseExecutionView.vue'
import ScheduledTaskView from '@/views/scheduler/ScheduledTaskView.vue'
import ScheduledTaskFormView from '@/views/scheduler/ScheduledTaskFormView.vue'
import ScheduledTaskDetailView from '@/views/scheduler/ScheduledTaskDetailView.vue'
import UserManagementView from '@/views/system/UserManagementView.vue'
import OperationLogView from '@/views/system/OperationLogView.vue'
import MessageCenterView from '@/views/message/MessageCenterView.vue'
import LoginView from '@/views/login/LoginView.vue'

/**
 * 初始路由。当前仅控制登录态，角色权限在后续多用户模块单独实现。
 * 每条业务路由通过 meta.breadcrumb 显式声明分组、父级与动态标签规则，
 * 使面包屑层级不依赖路由嵌套，直接访问与刷新也能稳定生成。
 *
 * @author laosuye
 */
const routes: RouteRecordRaw[] = [
  {
    path: '/login',
    name: 'login',
    component: LoginView,
    meta: {
      title: '登录',
      public: true,
    },
  },
  {
    path: '/',
    component: AdminLayout,
    meta: {
      requiresAuth: true,
    },
    children: [
      {
        path: '',
        name: 'dashboard',
        component: DashboardView,
        meta: {
          title: '首页看板',
          breadcrumb: { title: '首页看板' },
        },
      },
      {
        path: 'messages',
        name: 'message-center',
        component: MessageCenterView,
        meta: {
          title: '消息中心',
          breadcrumb: { title: '消息中心' },
        },
      },
      {
        path: 'hosts',
        name: 'host-management',
        component: HostManagementView,
        meta: {
          title: '主机管理',
          breadcrumb: { title: '主机管理', group: MENU_GROUP.BASIC },
        },
      },
      {
        path: 'environments',
        name: 'environment-management',
        component: EnvironmentManagementView,
        meta: {
          title: '环境配置',
          breadcrumb: { title: '环境配置', group: MENU_GROUP.BASIC },
        },
      },
      {
        path: 'applications',
        name: 'application-management',
        component: ApplicationManagementView,
        meta: {
          title: '应用管理',
          breadcrumb: { title: '应用管理', group: MENU_GROUP.BASIC },
        },
      },
      {
        path: 'git-credentials',
        name: 'git-credential-management',
        component: GitCredentialManagementView,
        meta: {
          title: '凭证管理',
          breadcrumb: { title: '凭证管理', group: MENU_GROUP.BASIC },
        },
      },
      {
        path: 'database-configs',
        name: 'database-config-management',
        component: DatabaseConfigView,
        meta: {
          title: '数据库配置',
          breadcrumb: { title: '数据库配置', group: MENU_GROUP.DATABASE },
        },
      },
      {
        path: 'db-scripts',
        name: 'db-script-management',
        component: DbScriptView,
        meta: {
          title: '数据库脚本',
          breadcrumb: { title: '数据库脚本', group: MENU_GROUP.DATABASE },
        },
      },
      {
        path: 'global-config',
        name: 'global-config',
        component: BuildRuntimeConfigView,
        meta: {
          title: '全局配置',
          breadcrumb: { title: '全局配置', group: MENU_GROUP.SYSTEM },
        },
      },
      {
        path: 'users',
        name: 'user-management',
        component: UserManagementView,
        meta: {
          title: '用户管理',
          breadcrumb: { title: '用户管理', group: MENU_GROUP.SYSTEM },
        },
      },
      {
        path: 'operation-logs',
        name: 'operation-log',
        component: OperationLogView,
        meta: {
          title: '操作日志',
          breadcrumb: { title: '操作日志', group: MENU_GROUP.SYSTEM },
        },
      },
      {
        path: 'applications/:id/delivery',
        name: 'application-delivery-config',
        component: ApplicationDeliveryConfigView,
        meta: {
          title: '代码与构建',
          breadcrumb: {
            title: '代码与构建',
            group: MENU_GROUP.BASIC,
            parent: 'application-management',
            dynamic: 'applicationName',
            fallbackTitle: '应用详情',
          },
        },
      },
      {
        path: 'build-configs',
        name: 'build-config-entry',
        component: BuildConfigEntryView,
        meta: {
          title: '构建配置',
          breadcrumb: { title: '构建配置', group: MENU_GROUP.DELIVERY },
        },
      },
      {
        path: 'release-applications',
        name: 'release-application-management',
        component: ReleaseApplicationView,
        meta: {
          title: '发布申请',
          breadcrumb: { title: '发布申请', group: MENU_GROUP.DELIVERY },
        },
      },
      {
        path: 'scheduled-tasks',
        name: 'scheduled-task-management',
        component: ScheduledTaskView,
        meta: {
          title: '定时任务',
          breadcrumb: { title: '定时任务', group: MENU_GROUP.DELIVERY },
        },
      },
      {
        path: 'scheduled-tasks/:id/edit',
        name: 'scheduled-task-edit',
        component: ScheduledTaskFormView,
        meta: {
          title: '修改定时任务',
          breadcrumb: {
            title: '修改定时任务',
            group: MENU_GROUP.DELIVERY,
            parent: 'scheduled-task-management',
            dynamic: 'taskNo',
            fallbackTitle: '定时任务详情',
          },
        },
      },
      {
        path: 'scheduled-tasks/new',
        name: 'scheduled-task-create',
        component: ScheduledTaskFormView,
        meta: {
          title: '新建定时任务',
          breadcrumb: {
            title: '新建定时任务',
            group: MENU_GROUP.DELIVERY,
            parent: 'scheduled-task-management',
          },
        },
      },
      {
        path: 'scheduled-tasks/:id',
        name: 'scheduled-task-detail',
        component: ScheduledTaskDetailView,
        meta: {
          title: '定时任务详情',
          breadcrumb: {
            title: '定时任务详情',
            group: MENU_GROUP.DELIVERY,
            parent: 'scheduled-task-management',
            dynamic: 'taskNo',
            fallbackTitle: '定时任务详情',
          },
        },
      },
      {
        path: 'release-applications/new',
        name: 'release-application-create',
        component: ReleaseApplicationFormView,
        meta: {
          title: '新建发布申请',
          breadcrumb: {
            title: '新建发布申请',
            group: MENU_GROUP.DELIVERY,
            parent: 'release-application-management',
          },
        },
      },
      {
        path: 'release-applications/:id/edit',
        name: 'release-application-edit',
        component: ReleaseApplicationFormView,
        meta: {
          title: '编辑发布申请',
          breadcrumb: {
            title: '编辑发布申请',
            group: MENU_GROUP.DELIVERY,
            parent: 'release-application-management',
            dynamic: 'releaseNo',
            fallbackTitle: '发布申请详情',
          },
        },
      },
      {
        path: 'release-applications/:id/execution',
        name: 'release-application-execution',
        component: ReleaseExecutionView,
        meta: {
          title: '发布执行进度',
          breadcrumb: {
            title: '发布执行进度',
            group: MENU_GROUP.DELIVERY,
            parent: 'release-application-management',
            dynamic: 'releaseNo',
            fallbackTitle: '发布执行',
          },
        },
      },
      {
        path: 'deployment-configs',
        name: 'deployment-config-management',
        component: DeploymentConfigView,
        meta: {
          title: '发布配置',
          breadcrumb: { title: '发布配置', group: MENU_GROUP.DELIVERY },
        },
      },
      {
        path: 'deployment-configs/new',
        name: 'deployment-config-create',
        component: DeploymentConfigFormView,
        meta: {
          title: '新增发布配置',
          breadcrumb: {
            title: '新增发布配置',
            group: MENU_GROUP.DELIVERY,
            parent: 'deployment-config-management',
          },
        },
      },
      {
        path: 'deployment-configs/:id/edit',
        name: 'deployment-config-edit',
        component: DeploymentConfigFormView,
        meta: {
          title: '编辑发布配置',
          breadcrumb: {
            title: '编辑发布配置',
            group: MENU_GROUP.DELIVERY,
            parent: 'deployment-config-management',
            dynamic: 'configName',
            fallbackTitle: '发布配置详情',
          },
        },
      },
      {
        path: 'build-configs/new',
        name: 'build-config-create',
        component: BuildConfigFormView,
        meta: {
          title: '新增构建配置',
          breadcrumb: {
            title: '新增构建配置',
            group: MENU_GROUP.DELIVERY,
            parent: 'build-config-entry',
          },
        },
      },
      {
        path: 'build-configs/:id/edit',
        name: 'build-config-edit',
        component: BuildConfigFormView,
        meta: {
          title: '编辑构建配置',
          breadcrumb: {
            title: '编辑构建配置',
            group: MENU_GROUP.DELIVERY,
            parent: 'build-config-entry',
            dynamic: 'configName',
            fallbackTitle: '构建配置详情',
          },
        },
      },
    ],
  },
]

const router = createRouter({
  history: createWebHistory(),
  routes,
})

router.beforeEach(async (to) => {
  const authStore = useAuthStore()
  if (to.meta.public) {
    if (to.name === 'login' && authStore.initialized && authStore.authenticated) {
      return { name: 'dashboard' }
    }
    return true
  }
  if (!authStore.initialized) {
    await authStore.checkLoginStatus()
  }
  return authStore.authenticated ? true : { name: 'login' }
})

/** 将路由 query 归一化为纯字符串字典，避免数组值写入来源快照。 */
function normalizeQuery(query: LocationQuery): Record<string, string> {
  const result: Record<string, string> = {}
  Object.entries(query).forEach(([key, value]) => {
    if (typeof value === 'string') {
      result[key] = value
    }
  })
  return result
}

/** 记录从列表页进入详情页的来源地址，供面包屑返回时恢复筛选条件。 */
router.afterEach((to, from) => {
  if (!to.meta.breadcrumb?.dynamic || !from.meta.breadcrumb || from.meta.breadcrumb.dynamic) {
    return
  }
  const labelKey = getBreadcrumbLabelKey(to)
  if (!labelKey) {
    return
  }
  useBreadcrumbStore().setSource(labelKey, {
    name: String(from.name),
    query: normalizeQuery(from.query),
  })
})

export default router
