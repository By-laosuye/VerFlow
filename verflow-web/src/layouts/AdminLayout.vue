<script setup lang="ts">
import { Bell, Close, Expand, Fold, InfoFilled, Key, Lock, Menu, SwitchButton } from '@element-plus/icons-vue'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter, type RouteMeta } from 'vue-router'
import { changeMyPassword } from '@/api/user'
import { MENU_GROUP_ENTRIES, STANDALONE_ENTRIES } from '@/config/menu'
import AppBreadcrumb from '@/components/AppBreadcrumb.vue'
import TagView from '@/components/TagView.vue'
import { useMessageNotifier } from '@/composables/useMessageNotifier'
import { useMessageStream } from '@/composables/useMessageStream'
import { useAppStore } from '@/stores/app'
import { useAuthStore } from '@/stores/auth'
import { useBreadcrumbStore } from '@/stores/breadcrumb'
import { useMessageStore } from '@/stores/message'
import { getTagKey, useTagViewStore } from '@/stores/tagView'

/**
 * 已登录后台通用框架，统一提供导航栏、顶栏和业务内容承载区域。
 *
 * @author laosuye
 */
const router = useRouter()
const route = useRoute()
const appStore = useAppStore()
const authStore = useAuthStore()
const breadcrumbStore = useBreadcrumbStore()
const tagStore = useTagViewStore()
const messageStore = useMessageStore()

/**
 * 消息轮询兜底间隔。
 * 实时通道正常时不轮询；通道断开或浏览器拦截长连接时才启用，半分钟足够及时。
 */
const MESSAGE_POLL_INTERVAL = 30_000
let messageTimer: number | undefined

const { notifyNewMessages } = useMessageNotifier()

/** 拉取一次新消息：同步红点，并把新增消息交给提醒模块在右下角弹窗。 */
async function pollMessages(): Promise<void> {
  const fresh = await messageStore.pollNewMessages()
  notifyNewMessages(fresh)
}

/** 启用轮询兜底，重复调用不会叠加多个定时器。 */
function startPolling(): void {
  if (messageTimer) return
  messageTimer = window.setInterval(() => {
    void pollMessages()
  }, MESSAGE_POLL_INTERVAL)
}

/** 停掉轮询兜底，实时通道接管后不再产生无谓请求。 */
function stopPolling(): void {
  if (messageTimer) {
    window.clearInterval(messageTimer)
    messageTimer = undefined
  }
}

/** 实时通道：就绪后停轮询，断开期间自动恢复轮询并退避重连。 */
const {
  connected: messageStreamConnected,
  reconnect: reconnectMessageStream,
  disconnect: disconnectMessageStream,
} = useMessageStream({
  onChannelChange: channelReady => {
    if (channelReady) stopPolling()
    else startPolling()
  },
  onItems: notifyNewMessages,
})

/**
 * 切回标签页时立即拉一次，既避免红点停留旧值，也把隐藏期间积压的提醒补发出来。
 * 后台期间重连定时器会被浏览器降频，通道仍是断开状态时立刻重试一次，不必再等退避时间。
 */
function handleVisibilityChange(): void {
  if (document.visibilityState !== 'visible') return
  void pollMessages()
  if (!messageStreamConnected.value) reconnectMessageStream()
}

onMounted(() => {
  void pollMessages()
  document.addEventListener('visibilitychange', handleVisibilityChange)
  // 实时通道不可用时由轮询兜底，避免通道一直被拦截导致消息完全不动
  startPolling()
})

onBeforeUnmount(() => {
  stopPolling()
  disconnectMessageStream()
  document.removeEventListener('visibilitychange', handleVisibilityChange)
})

// 路由变化时登记标签页，首页在组件内部固定置顶。
watch(
  () => route.fullPath,
  () => tagStore.addTag(route),
  { immediate: true },
)

/** 从路由元数据读取菜单标题，保证侧边栏文案与面包屑使用同一份名称。 */
function menuTitle(path: string): string {
  const meta: RouteMeta = router.resolve(path).meta
  return (meta.breadcrumb?.title ?? meta.title ?? path) as string
}

/** 折叠模式下计算默认展开的分组：当前路径命中项优先，详情页按面包屑分组名匹配。 */
function activeMenuGroups(): string[] {
  if (appStore.menuDisplayMode !== 'collapsed') {
    return []
  }
  const currentPath = route.path
  const groupName = route.meta.breadcrumb?.group
  const index = MENU_GROUP_ENTRIES.findIndex(
    (group) => group.items.some((entry) => entry.path === currentPath) || group.title === groupName,
  )
  return index >= 0 ? [`group-${index}`] : []
}

/**
 * 计算页面组件的 key：路由名 + 记录 ID + 该标签的刷新版本号。
 * 用普通函数而非 computed，确保刷新版本号新增属性时也能实时取到最新 key，
 * 避免 keep-alive 命中旧缓存导致内容区与当前路由不一致。
 */
function routedComponentKey(): string {
  const baseKey = `${String(route.name)}:${String(route.params.id ?? '')}`
  const version = tagStore.refreshVersions[getTagKey(route)] ?? 0
  return version > 0 ? `${baseKey}__v${version}` : baseKey
}

/** 打开消息中心。已在该页时路由会把重复跳转判为重复导航并忽略，这里统一吞掉不抛错误。 */
function goMessageCenter(): void {
  void router.push({ name: 'message-center' }).catch(() => undefined)
}

/** 修改本人密码弹窗的可见状态。 */
const passwordDialogVisible = ref(false)
/** 修改密码表单引用，用于提交前校验。 */
const passwordFormRef = ref<FormInstance>()
/** 是否正在提交改密请求。 */
const passwordSubmitting = ref(false)
/** 修改本人密码表单。 */
const passwordForm = reactive({ oldPassword: '', newPassword: '', confirmPassword: '' })
/** 两次输入新密码一致性校验，前端先拦截，后端仍以 DTO 校验为准。 */
const validateConfirmPassword = (_rule: unknown, value: string, callback: (error?: Error) => void): void => {
  if (value !== passwordForm.newPassword) {
    callback(new Error('两次输入的新密码不一致'))
    return
  }
  callback()
}
/** 修改密码表单校验规则，长度约束与后端 DTO 保持一致。 */
const passwordRules: FormRules = {
  oldPassword: [{ required: true, message: '请输入当前密码', trigger: 'blur' }],
  newPassword: [
    { required: true, message: '请输入新密码', trigger: 'blur' },
    { min: 6, max: 100, message: '密码长度需在 6~100 位之间', trigger: 'blur' },
  ],
  confirmPassword: [
    { required: true, message: '请再次输入新密码', trigger: 'blur' },
    { validator: validateConfirmPassword, trigger: 'blur' },
  ],
}

/** 打开修改密码弹窗，先清空上一次的输入与校验状态。 */
function openPasswordDialog(): void {
  passwordForm.oldPassword = ''
  passwordForm.newPassword = ''
  passwordForm.confirmPassword = ''
  passwordFormRef.value?.clearValidate()
  passwordDialogVisible.value = true
}

/** 提交修改密码：成功后提示并走统一登出流程清除当前会话。 */
async function submitPassword(): Promise<void> {
  const form = passwordFormRef.value
  if (!form) return
  try {
    await form.validate()
  } catch {
    return
  }
  passwordSubmitting.value = true
  try {
    await changeMyPassword(passwordForm.oldPassword, passwordForm.newPassword)
    passwordDialogVisible.value = false
    ElMessage.success('密码已修改，请重新登录')
    await logout()
  } catch {
    ElMessage.error('修改密码失败，请检查当前密码是否正确')
  } finally {
    passwordSubmitting.value = false
  }
}

/** 销毁服务端登录态后返回登录页，先清理当前用户的导航痕迹。 */
async function logout(): Promise<void> {
  try {
    breadcrumbStore.clearAll()
    tagStore.clearAll()
    // 先断实时通道再清状态：否则登出瞬间到达的推送会写进下一个账号的红点
    disconnectMessageStream()
    messageStore.reset()
    await authStore.logout()
    await router.replace({ name: 'login' })
  } catch {
    ElMessage.error('退出失败，请稍后重试')
  }
}
</script>

<template>
  <el-container class="admin-shell">
    <el-aside :width="appStore.sidebarCollapsed ? '64px' : '224px'" class="admin-sidebar">
      <div class="brand" :class="{ 'is-collapsed': appStore.sidebarCollapsed }">
        <span class="brand-mark">VF</span>
        <span v-show="!appStore.sidebarCollapsed" class="brand-name">VERFLOW</span>
      </div>

      <el-menu
        :key="appStore.menuDisplayMode"
        :default-active="$route.path"
        :default-openeds="activeMenuGroups()"
        :collapse="appStore.sidebarCollapsed"
        :collapse-transition="false"
        router
        class="admin-menu"
      >
        <el-menu-item
          v-for="entry in STANDALONE_ENTRIES"
          :key="entry.path"
          :index="entry.path"
        >
          <el-icon><component :is="entry.icon" /></el-icon>
          <template #title>{{ menuTitle(entry.path) }}</template>
        </el-menu-item>
        <template v-if="appStore.menuDisplayMode === 'flat'">
          <el-menu-item-group
            v-for="group in MENU_GROUP_ENTRIES"
            :key="group.title"
            :title="group.title"
          >
            <el-menu-item
              v-for="entry in group.items"
              :key="entry.path"
              :index="entry.path"
            >
              <el-icon><component :is="entry.icon" /></el-icon>
              <template #title>{{ menuTitle(entry.path) }}</template>
            </el-menu-item>
          </el-menu-item-group>
        </template>
        <template v-else>
          <el-sub-menu
            v-for="(group, groupIndex) in MENU_GROUP_ENTRIES"
            :key="group.title"
            :index="`group-${groupIndex}`"
          >
            <template #title>
              <el-icon><component :is="group.icon" /></el-icon>
              <span>{{ group.title }}</span>
            </template>
            <el-menu-item
              v-for="entry in group.items"
              :key="entry.path"
              :index="entry.path"
            >
              <el-icon><component :is="entry.icon" /></el-icon>
              <template #title>{{ menuTitle(entry.path) }}</template>
            </el-menu-item>
          </el-sub-menu>
        </template>
      </el-menu>
    </el-aside>

    <el-container class="admin-main">
      <el-header class="admin-header">
        <el-tooltip :content="appStore.sidebarCollapsed ? '展开导航' : '收起导航'" placement="bottom">
          <el-button
            :icon="appStore.sidebarCollapsed ? Expand : Fold"
            text
            size="large"
            aria-label="切换导航栏"
            @click="appStore.toggleSidebar"
          />
        </el-tooltip>
        <AppBreadcrumb class="admin-breadcrumb" />
        <div class="header-spacer" />
        <!-- 用原生 button 承载点击：el-tooltip 会克隆子节点并转发事件，
             再套 el-badge、el-button 时点击容易丢，原生元素最稳。 -->
        <el-tooltip content="消息中心" placement="bottom">
          <button type="button" class="header-bell" aria-label="消息中心" @click="goMessageCenter">
            <el-icon :size="19"><Bell /></el-icon>
            <span v-if="messageStore.unreadCount > 0" class="bell-badge">
              {{ messageStore.unreadCount > 99 ? '99+' : messageStore.unreadCount }}
            </span>
          </button>
        </el-tooltip>
        <!-- 菜单展示模式切换：与铃铛同为原生 button，避免 tooltip 克隆节点转发事件丢点击。 -->
        <el-tooltip
          :content="appStore.menuDisplayMode === 'flat' ? '切换为折叠菜单' : '切换为平铺菜单'"
          placement="bottom"
        >
          <button
            type="button"
            class="header-bell"
            aria-label="切换菜单展示模式"
            @click="appStore.toggleMenuDisplayMode"
          >
            <el-icon :size="19"><Menu /></el-icon>
          </button>
        </el-tooltip>
        <el-dropdown trigger="click">
          <button class="user-trigger" type="button">
            <span class="user-avatar">{{ (authStore.displayName || '管').slice(0, 1) }}</span>
            <span class="user-name">{{ authStore.displayName || '管理员' }}</span>
          </button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item :icon="Key" @click="openPasswordDialog">修改密码</el-dropdown-item>
              <el-dropdown-item :icon="SwitchButton" @click="logout">退出登录</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
      </el-header>

      <el-main class="admin-content">
        <TagView />
        <!-- keep-alive 保留页面状态；key 用「路由名 + 记录 ID」区分不同记录，
             query 变化不重建组件，避免筛选输入时失焦；刷新标签时追加版本号强制重建。 -->
        <router-view v-slot="{ Component }">
          <!-- 限制缓存数量，避免反复刷新标签时旧实例在内存中不断累积。 -->
          <keep-alive :max="20">
            <component :is="Component" :key="routedComponentKey()" />
          </keep-alive>
        </router-view>
      </el-main>
    </el-container>

    <!-- 修改本人密码：成功后走统一登出流程，避免旧令牌在密码变更后仍可用。 -->
    <el-dialog v-model="passwordDialogVisible" class="change-password-dialog" width="460px" align-center destroy-on-close>
      <template #header>
        <div class="pwd-dialog-header">
          <div class="pwd-dialog-icon"><el-icon :size="22"><Lock /></el-icon></div>
          <div class="pwd-dialog-heading">
            <span class="pwd-dialog-title">修改密码</span>
            <span class="pwd-dialog-subtitle">定期更新密码，保障账号安全</span>
          </div>
          <button type="button" class="pwd-dialog-close" aria-label="关闭" @click="passwordDialogVisible = false">
            <el-icon :size="16"><Close /></el-icon>
          </button>
        </div>
      </template>
      <!-- no-field-help 排除全局表单问号提示：密码字段无需填写说明。 -->
      <el-form
        ref="passwordFormRef"
        :model="passwordForm"
        :rules="passwordRules"
        label-position="top"
        class="password-form no-field-help"
        @submit.prevent="submitPassword"
      >
        <el-form-item label="当前密码" prop="oldPassword">
          <el-input
            v-model="passwordForm.oldPassword"
            type="password"
            show-password
            autocomplete="current-password"
            placeholder="请输入当前登录密码"
          />
        </el-form-item>
        <el-form-item label="新密码" prop="newPassword">
          <el-input
            v-model="passwordForm.newPassword"
            type="password"
            show-password
            autocomplete="new-password"
            placeholder="请输入 6~100 位新密码"
          />
        </el-form-item>
        <el-form-item label="确认新密码" prop="confirmPassword">
          <el-input
            v-model="passwordForm.confirmPassword"
            type="password"
            show-password
            autocomplete="new-password"
            placeholder="请再次输入新密码"
          />
        </el-form-item>
      </el-form>
      <div class="pwd-dialog-notice">
        <el-icon :size="15"><InfoFilled /></el-icon>
        <span>修改成功后将自动退出登录，请使用新密码重新登录。</span>
      </div>
      <template #footer>
        <div class="pwd-dialog-footer">
          <el-button @click="passwordDialogVisible = false">取消</el-button>
          <el-button type="primary" :loading="passwordSubmitting" @click="submitPassword">确认修改</el-button>
        </div>
      </template>
    </el-dialog>
  </el-container>
</template>

<style scoped>
.admin-shell {
  height: 100vh;
  min-height: 0;
  background: #f5f7fb;
}

.admin-sidebar {
  overflow-x: hidden;
  overflow-y: auto;
  border-right: 1px solid #e4e9f2;
  background: #ffffff;
  transition: width 0.2s ease;
}

.brand {
  display: flex;
  align-items: center;
  gap: 10px;
  height: 64px;
  padding: 0 18px;
  border-bottom: 1px solid #edf0f5;
}

.brand.is-collapsed {
  justify-content: center;
  padding: 0;
}

.brand-mark,
.user-avatar {
  display: grid;
  place-items: center;
  flex: 0 0 auto;
  border-radius: 6px;
  background: #2563eb;
  color: #ffffff;
  font-size: 12px;
  font-weight: 700;
}

.brand-mark {
  width: 28px;
  height: 28px;
}

.brand-name {
  color: #172033;
  font-size: 15px;
  font-weight: 700;
  letter-spacing: 1px;
}

.admin-menu {
  padding: 10px 8px 18px;
  border-right: 0;
}

.admin-menu :deep(.el-menu-item) {
  height: 42px;
  margin: 1px 0;
  border-radius: 6px;
  color: #475569;
  line-height: 42px;
}

.admin-menu :deep(.el-menu-item:hover) {
  background: #f5f7fb;
}

.admin-menu :deep(.el-menu-item.is-active) {
  background: #edf4ff;
  color: #2563eb;
  font-weight: 500;
}

.admin-menu :deep(.el-menu-item .el-icon) {
  color: inherit;
}

.admin-menu :deep(.el-menu-item-group__title) {
  padding: 13px 10px 6px !important;
  color: #94a3b8;
  font-size: 11px;
  font-weight: 500;
  line-height: 18px;
}

.admin-menu :deep(.el-menu-item-group > ul) {
  padding: 0;
}

.admin-menu.el-menu--collapse :deep(.el-menu-item-group__title) {
  padding: 8px 0 !important;
  color: transparent;
  font-size: 0;
}

.admin-menu :deep(.el-sub-menu__title) {
  height: 42px;
  margin: 1px 0;
  border-radius: 6px;
  color: #475569;
  line-height: 42px;
}

.admin-menu :deep(.el-sub-menu__title:hover) {
  background: #f5f7fb;
}

.admin-menu :deep(.el-sub-menu.is-active > .el-sub-menu__title) {
  color: #2563eb;
  font-weight: 500;
}

.admin-menu :deep(.el-sub-menu .el-menu-item) {
  height: 38px;
  line-height: 38px;
}

.admin-main {
  min-width: 0;
  min-height: 0;
}

.admin-header {
  display: flex;
  align-items: center;
  height: 64px;
  padding: 0 24px 0 16px;
  border-bottom: 1px solid #e4e9f2;
  background: #ffffff;
}

.admin-breadcrumb {
  margin-left: 8px;
}

.header-spacer {
  flex: 1;
}

/* 顶栏铃铛：原生按钮 + 自绘未读角标，悬停有反馈，不挤压右侧用户菜单。 */
.header-bell {
  position: relative;
  display: grid;
  place-items: center;
  width: 36px;
  height: 36px;
  margin-right: 14px;
  padding: 0;
  border: 0;
  border-radius: 8px;
  background: transparent;
  color: #475569;
  cursor: pointer;
  transition: background 0.15s ease, color 0.15s ease;
}

.header-bell:hover {
  background: #f1f5f9;
  color: #2563eb;
}

.header-bell:focus-visible {
  outline: 2px solid #93c5fd;
  outline-offset: 1px;
}

.bell-badge {
  position: absolute;
  top: 0;
  right: -2px;
  min-width: 16px;
  height: 16px;
  padding: 0 4px;
  border-radius: 8px;
  background: #ef4444;
  box-shadow: 0 0 0 2px #ffffff;
  color: #ffffff;
  font-size: 11px;
  font-weight: 600;
  line-height: 16px;
  text-align: center;
  white-space: nowrap;
}

.user-trigger {
  display: flex;
  align-items: center;
  gap: 9px;
  padding: 4px;
  border: 0;
  background: transparent;
  color: #334155;
  cursor: pointer;
}

.user-avatar {
  width: 28px;
  height: 28px;
  background: #e8f0ff;
  color: #2563eb;
}

.user-name {
  font-size: 14px;
}

.admin-content {
  min-width: 0;
  min-height: 0;
  padding: 0;
  overflow-y: auto;
}

@media (max-width: 760px) {
  .admin-sidebar {
    width: 64px !important;
  }

  .brand {
    justify-content: center;
    padding: 0;
  }

  .brand-name,
  .user-name,
  .admin-breadcrumb {
    display: none;
  }
}
</style>

<style>
/* 修改密码弹窗内容被 teleport 到 body，样式必须用全局作用域。 */
.change-password-dialog { border-radius: 14px; }
.change-password-dialog .el-dialog__header { padding: 0; margin: 0; }
.change-password-dialog .el-dialog__body { padding: 6px 24px 0; }
.change-password-dialog .el-dialog__footer { padding: 8px 24px 22px; }
.pwd-dialog-header { position: relative; display: flex; align-items: center; gap: 14px; padding: 22px 24px 20px; border-bottom: 1px solid #edf0f5; }
.pwd-dialog-icon { display: grid; place-items: center; flex: 0 0 44px; width: 44px; height: 44px; border-radius: 12px; background: #eef4ff; color: #2563eb; }
.pwd-dialog-heading { display: flex; flex-direction: column; gap: 3px; }
.pwd-dialog-title { font-size: 17px; font-weight: 600; line-height: 1.35; color: #172033; }
.pwd-dialog-subtitle { font-size: 12px; color: #94a3b8; }
.pwd-dialog-close { position: absolute; top: 18px; right: 18px; display: grid; place-items: center; width: 28px; height: 28px; padding: 0; border: 0; border-radius: 6px; background: transparent; color: #94a3b8; cursor: pointer; transition: background 0.15s, color 0.15s; }
.pwd-dialog-close:hover { background: #f1f5f9; color: #475569; }
.pwd-dialog-close:focus-visible { outline: 2px solid #93c5fd; outline-offset: 1px; }
.password-form .el-form-item { margin-bottom: 18px; }
.password-form .el-form-item__label { padding: 0 0 7px; font-size: 13px; font-weight: 500; line-height: 1.4; color: #475569; }
.password-form .el-input__wrapper { border-radius: 8px; }
.password-form .el-input__inner { height: 34px; }
.pwd-dialog-notice { display: flex; align-items: flex-start; gap: 7px; margin-top: 2px; padding: 11px 12px; border-radius: 8px; background: #f5f8ff; color: #64748b; font-size: 12px; line-height: 1.6; }
.pwd-dialog-notice .el-icon { flex: 0 0 auto; margin-top: 2px; color: #3b82f6; }
.pwd-dialog-footer { display: flex; justify-content: flex-end; gap: 10px; }
.pwd-dialog-footer .el-button { min-width: 84px; }
</style>
