<script setup lang="ts">
import { Edit, Key, Plus, User } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import AppDialog from '@/components/AppDialog.vue'
import { useAuthStore } from '@/stores/auth'
import {
  createUser,
  fetchUsers,
  removeUser,
  resetUserPassword,
  updateUser,
  type SysUser,
  type SysUserCreatePayload,
  type SysUserUpdatePayload,
} from '@/api/user'
import { useListQuerySync } from '@/composables/useListQuerySync'

/** 用户管理页：维护登录账号。所有账号功能对等，账号用于区分操作人。 */

const authStore = useAuthStore()
const users = ref<SysUser[]>([])
const loading = ref(false)
const submitting = ref(false)
const resetting = ref(false)
const dialogVisible = ref(false)
const passwordDialogVisible = ref(false)
const editingUser = ref<SysUser>()
const resettingUser = ref<SysUser>()
const formRef = ref<FormInstance>()
const passwordFormRef = ref<FormInstance>()
const pageNo = ref(1)
const pageSize = ref(20)
useListQuerySync({ pageNo, pageSize }, { pageNo: 1, pageSize: 20 })
const total = ref(0)

const DEFAULT_PASSWORD = '123456'

const createForm = reactive<SysUserCreatePayload>({
  username: '',
  password: DEFAULT_PASSWORD,
  displayName: '',
})

const editForm = reactive<SysUserUpdatePayload>({
  displayName: '',
  status: 1,
})

const passwordForm = reactive({ password: '' })

const createRules: FormRules<SysUserCreatePayload> = {
  username: [
    { required: true, message: '请输入登录账号', trigger: 'blur' },
    { pattern: /^[A-Za-z0-9_-]{3,32}$/, message: '仅支持字母、数字、下划线和中划线，长度 3~32 位', trigger: 'blur' },
  ],
  password: [
    { required: true, message: '请输入登录密码', trigger: 'blur' },
    { min: 6, max: 100, message: '密码长度需在 6~100 位之间', trigger: 'blur' },
  ],
  displayName: [
    { required: true, message: '请输入用户名称', trigger: 'blur' },
    { max: 64, message: '用户名称不能超过 64 位', trigger: 'blur' },
  ],
}

const editRules: FormRules<SysUserUpdatePayload> = {
  displayName: [
    { required: true, message: '请输入用户名称', trigger: 'blur' },
    { max: 64, message: '用户名称不能超过 64 位', trigger: 'blur' },
  ],
}

const passwordRules: FormRules<typeof passwordForm> = {
  password: [
    { required: true, message: '请输入新密码', trigger: 'blur' },
    { min: 6, max: 100, message: '密码长度需在 6~100 位之间', trigger: 'blur' },
  ],
}

const dialogTitle = computed(() => (editingUser.value ? '编辑用户' : '新增用户'))
const dialogIcon = computed(() => (editingUser.value ? Edit : User))
const isEditing = computed(() => Boolean(editingUser.value))
const activeForm = computed(() => (isEditing.value ? editForm : createForm))
const activeRules = computed(() => (isEditing.value ? editRules : createRules))

/** 加载用户列表。 */
async function loadUsers(): Promise<void> {
  loading.value = true
  try {
    const result = await fetchUsers(pageNo.value, pageSize.value)
    users.value = result.records
    total.value = result.total
  } catch {
    ElMessage.error('用户列表加载失败')
  } finally {
    loading.value = false
  }
}

/** 打开新增或编辑表单。 */
function openDialog(user?: SysUser): void {
  editingUser.value = user
  if (user) {
    editForm.displayName = user.displayName
    editForm.status = user.status
  } else {
    createForm.username = ''
    createForm.password = DEFAULT_PASSWORD
    createForm.displayName = ''
  }
  formRef.value?.clearValidate()
  dialogVisible.value = true
}

/** 保存用户。 */
async function submitUser(): Promise<void> {
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) {
    return
  }
  submitting.value = true
  try {
    if (editingUser.value) {
      await updateUser(editingUser.value.id, editForm)
      ElMessage.success('用户已更新')
    } else {
      await createUser(createForm)
      ElMessage.success('用户已创建')
    }
    dialogVisible.value = false
    await loadUsers()
  } catch (error) {
    ElMessage.error(error instanceof Error && error.message ? error.message : '用户保存失败')
  } finally {
    submitting.value = false
  }
}

/** 打开重置密码表单。 */
function openPasswordDialog(user: SysUser): void {
  resettingUser.value = user
  passwordForm.password = ''
  passwordFormRef.value?.clearValidate()
  passwordDialogVisible.value = true
}

/** 提交重置密码。 */
async function submitPassword(): Promise<void> {
  const valid = await passwordFormRef.value?.validate().catch(() => false)
  if (!valid || !resettingUser.value) {
    return
  }
  resetting.value = true
  try {
    await resetUserPassword(resettingUser.value.id, passwordForm.password)
    ElMessage.success('密码已重置')
    passwordDialogVisible.value = false
  } catch (error) {
    ElMessage.error(error instanceof Error && error.message ? error.message : '密码重置失败')
  } finally {
    resetting.value = false
  }
}

/** 二次确认后删除用户。 */
async function deleteUser(user: SysUser): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `确认删除用户“${user.displayName}”吗？历史记录中的操作人名称会保留。`,
      '删除用户',
      { type: 'warning' },
    )
    await removeUser(user.id)
    ElMessage.success('用户已删除')
    if (users.value.length === 1 && pageNo.value > 1) {
      pageNo.value -= 1
    }
    await loadUsers()
  } catch (error) {
    if (error instanceof Error && error.message) {
      ElMessage.error(error.message)
    }
  }
}

/** 格式化时间，无值显示短横线。 */
function formatTime(value: string | null): string {
  if (!value) return '-'
  return value.replace('T', ' ').slice(0, 19)
}

onMounted(loadUsers)
</script>

<template>
  <main class="user-page">
    <header class="user-page__header">
      <div>
        <h1>用户管理</h1>
        <p>维护团队登录账号，所有账号功能一致；操作记录会关联对应账号。</p>
      </div>
      <el-button :icon="Plus" type="primary" @click="openDialog()">新增用户</el-button>
    </header>

    <section class="user-table-wrap">
      <el-table v-loading="loading" :data="users" empty-text="暂无用户">
        <el-table-column prop="username" label="登录账号" min-width="150" />
        <el-table-column prop="displayName" label="用户名称" min-width="150" />
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="row.status === 1 ? 'success' : 'info'" size="small">
              {{ row.status === 1 ? '启用' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="最近登录" min-width="170">
          <template #default="{ row }">{{ formatTime(row.lastLoginAt) }}</template>
        </el-table-column>
        <el-table-column label="创建时间" min-width="170">
          <template #default="{ row }">{{ formatTime(row.createTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="240" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDialog(row)">编辑</el-button>
            <el-button link type="primary" :icon="Key" @click="openPasswordDialog(row)">重置密码</el-button>
            <el-button
              link
              type="danger"
              :disabled="row.id === authStore.userId"
              @click="deleteUser(row)"
            >删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="user-pagination">
        <el-pagination
          v-model:current-page="pageNo"
          v-model:page-size="pageSize"
          :total="total"
          :page-sizes="[10, 20, 50]"
          layout="total, sizes, prev, pager, next"
          @change="loadUsers"
        />
      </div>
    </section>

    <AppDialog
      v-model="dialogVisible"
      :title="dialogTitle"
      :subtitle="isEditing ? '调整用户名称与账号状态' : '创建团队登录账号，功能与现有账号一致'"
      :icon="dialogIcon"
      width="560px"
    >
      <!-- no-field-help 排除全局表单问号提示，账号表单字段含义直观无需额外说明。 -->
      <el-form ref="formRef" :model="activeForm" :rules="activeRules" label-position="top" class="no-field-help">
        <el-form-item v-if="!isEditing" label="登录账号" prop="username">
          <el-input v-model="createForm.username" maxlength="32" placeholder="例如：zhangsan" />
        </el-form-item>
        <el-form-item v-if="!isEditing" label="登录密码" prop="password">
          <el-input
            v-model="createForm.password"
            type="password"
            show-password
            maxlength="100"
            autocomplete="new-password"
            placeholder="默认 123456，可修改"
          />
        </el-form-item>
        <el-form-item label="用户名称" prop="displayName">
          <el-input v-model="activeForm.displayName" maxlength="64" placeholder="例如：张三" />
        </el-form-item>
        <el-form-item v-if="isEditing" label="账号状态">
          <el-switch v-model="editForm.status" :active-value="1" :inactive-value="0" active-text="启用" inactive-text="停用" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitUser">保存</el-button>
      </template>
    </AppDialog>

    <AppDialog
      v-model="passwordDialogVisible"
      title="重置密码"
      :subtitle="`为“${resettingUser?.displayName ?? ''}”设置新登录密码`"
      :icon="Key"
      notice="重置后该用户需使用新密码登录，原密码立即失效。"
    >
      <el-form ref="passwordFormRef" :model="passwordForm" :rules="passwordRules" label-position="top" class="no-field-help">
        <el-form-item label="新密码" prop="password">
          <el-input v-model="passwordForm.password" type="password" show-password maxlength="100" autocomplete="new-password" placeholder="请输入至少 6 位新密码" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="passwordDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="resetting" @click="submitPassword">确认重置</el-button>
      </template>
    </AppDialog>
  </main>
</template>

<style scoped>
.user-page {
  min-height: calc(100vh - 64px);
  padding: 28px 32px 32px;
}

.user-page__header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 22px;
}

.user-page h1 {
  margin: 0;
  color: #172033;
  font-size: 26px;
}

.user-page__header p {
  margin: 7px 0 0;
  color: #718096;
  font-size: 14px;
}

.user-table-wrap {
  overflow: hidden;
  border: 1px solid #e5eaf2;
  border-radius: 8px;
  background: #ffffff;
}

.user-pagination {
  display: flex;
  justify-content: flex-end;
  padding: 18px;
}

@media (max-width: 760px) {
  .user-page {
    padding: 20px 16px;
  }

  .user-page__header {
    align-items: flex-start;
    gap: 14px;
  }
}
</style>
