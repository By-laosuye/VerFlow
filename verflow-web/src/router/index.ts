import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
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
import UserManagementView from '@/views/system/UserManagementView.vue'
import OperationLogView from '@/views/system/OperationLogView.vue'
import LoginView from '@/views/login/LoginView.vue'

/**
 * 初始路由。当前仅控制登录态，角色权限在后续多用户模块单独实现。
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
        },
      },
      {
        path: 'hosts',
        name: 'host-management',
        component: HostManagementView,
        meta: {
          title: '主机管理',
        },
      },
      {
        path: 'environments',
        name: 'environment-management',
        component: EnvironmentManagementView,
        meta: {
          title: '环境配置',
        },
      },
      {
        path: 'applications',
        name: 'application-management',
        component: ApplicationManagementView,
        meta: {
          title: '应用管理',
        },
      },
      {
        path: 'git-credentials',
        name: 'git-credential-management',
        component: GitCredentialManagementView,
        meta: {
          title: '凭证管理',
        },
      },
      {
        path: 'database-configs',
        name: 'database-config-management',
        component: DatabaseConfigView,
        meta: {
          title: '数据库配置',
        },
      },
      {
        path: 'db-scripts',
        name: 'db-script-management',
        component: DbScriptView,
        meta: {
          title: '数据库脚本',
        },
      },
      {
        path: 'global-config',
        name: 'global-config',
        component: BuildRuntimeConfigView,
        meta: {
          title: '全局配置',
        },
      },
      {
        path: 'users',
        name: 'user-management',
        component: UserManagementView,
        meta: {
          title: '用户管理',
        },
      },
      {
        path: 'operation-logs',
        name: 'operation-log',
        component: OperationLogView,
        meta: {
          title: '操作日志',
        },
      },
      {
        path: 'applications/:id/delivery',
        name: 'application-delivery-config',
        component: ApplicationDeliveryConfigView,
        meta: {
          title: '代码与构建',
        },
      },
      {
        path: 'build-configs',
        name: 'build-config-entry',
        component: BuildConfigEntryView,
        meta: {
          title: '构建配置',
        },
      },
      {
        path: 'release-applications',
        name: 'release-application-management',
        component: ReleaseApplicationView,
        meta: {
          title: '发布申请',
        },
      },
      {
        path: 'release-applications/new',
        name: 'release-application-create',
        component: ReleaseApplicationFormView,
        meta: { title: '新建发布申请' },
      },
      {
        path: 'release-applications/:id/edit',
        name: 'release-application-edit',
        component: ReleaseApplicationFormView,
        meta: { title: '编辑发布申请' },
      },
      {
        path: 'release-applications/:id/execution',
        name: 'release-application-execution',
        component: ReleaseExecutionView,
        meta: { title: '发布执行进度' },
      },
      {
        path: 'deployment-configs',
        name: 'deployment-config-management',
        component: DeploymentConfigView,
        meta: {
          title: '发布配置',
        },
      },
      {
        path: 'deployment-configs/new',
        name: 'deployment-config-create',
        component: DeploymentConfigFormView,
        meta: { title: '新增发布配置' },
      },
      {
        path: 'deployment-configs/:id/edit',
        name: 'deployment-config-edit',
        component: DeploymentConfigFormView,
        meta: { title: '编辑发布配置' },
      },
      {
        path: 'build-configs/new',
        name: 'build-config-create',
        component: BuildConfigFormView,
        meta: { title: '构建配置' },
      },
      {
        path: 'build-configs/:id/edit',
        name: 'build-config-edit',
        component: BuildConfigFormView,
        meta: { title: '构建配置' },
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

export default router
