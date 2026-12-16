<script setup lang="ts">
import { Delete, EditPen, Key, Plus, Refresh, Search } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import AppDialog from '@/components/AppDialog.vue'
import {
  createGitCredential,
  fetchGitCredentials,
  removeGitCredential,
  updateGitCredential,
  type GitCredential,
  type GitCredentialPayload,
} from '@/api/delivery'
import { useListQuerySync } from '@/composables/useListQuerySync'

/** Git 凭证管理页面，统一维护代码仓库认证信息，接口不会返回敏感内容。 */

const credentials = ref<GitCredential[]>([])
const loading = ref(false)
const submitting = ref(false)
const dialogVisible = ref(false)
const editingCredential = ref<GitCredential>()
const formRef = ref<FormInstance>()
const keyword = ref('')
const pageNo = ref(1)
const pageSize = ref(10)
useListQuerySync({ keyword, pageNo, pageSize }, { keyword: '', pageNo: 1, pageSize: 10 })
const total = ref(0)

const form = reactive<GitCredentialPayload>({
  credentialName: '',
  credentialType: 'USERNAME_PASSWORD',
  loginName: '',
  secret: '',
  status: 1,
  remark: '',
})

const rules: FormRules<GitCredentialPayload> = {
  credentialName: [{ required: true, message: '请输入凭证名称', trigger: 'blur' }],
  credentialType: [{ required: true, message: '请选择认证类型', trigger: 'change' }],
  loginName: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
}

const dialogTitle = computed(() => (editingCredential.value ? '编辑 Git 凭证' : '新增 Git 凭证'))
const secretLabel = computed(() => (form.credentialType === 'USERNAME_PASSWORD' ? '密码' : '私钥'))

/** 读取凭证列表，服务端仅返回可安全展示的脱敏字段。 */
async function loadCredentials(): Promise<void> {
  loading.value = true
  try {
    const page = await fetchGitCredentials(keyword.value.trim(), pageNo.value, pageSize.value)
    credentials.value = page.records
    total.value = page.total
  } catch {
    ElMessage.error('凭证列表加载失败')
  } finally {
    loading.value = false
  }
}

/** 按名称搜索，从第一页重新加载。 */
async function searchCredentials(): Promise<void> {
  pageNo.value = 1
  await loadCredentials()
}

/** 打开新增或编辑凭证表单，编辑时绝不回填敏感内容。 */
function openDialog(credential?: GitCredential): void {
  editingCredential.value = credential
  Object.assign(form, {
    credentialName: credential?.credentialName ?? '',
    credentialType: credential?.credentialType ?? 'USERNAME_PASSWORD',
    loginName: credential?.loginName ?? '',
    secret: '',
    status: credential?.status ?? 1,
    remark: credential?.remark ?? '',
  })
  dialogVisible.value = true
}

/** 认证类型切换时清空可能属于另一种认证方式的敏感内容。 */
function handleCredentialTypeChange(): void {
  form.secret = ''
}

/** 新增或更新凭证，敏感内容仅在本次提交中传输。 */
async function submitCredential(): Promise<void> {
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) {
    return
  }
  if (!editingCredential.value && !form.secret) {
    ElMessage.warning(`请输入${secretLabel.value}`)
    return
  }
  submitting.value = true
  try {
    if (editingCredential.value) {
      await updateGitCredential(editingCredential.value.id, form)
      ElMessage.success('凭证已更新')
    } else {
      await createGitCredential(form)
      ElMessage.success('凭证已创建')
    }
    dialogVisible.value = false
    await loadCredentials()
  } catch {
    ElMessage.error('凭证保存失败')
  } finally {
    submitting.value = false
  }
}

/** 二次确认后删除未被代码来源引用的凭证。 */
async function deleteCredential(credential: GitCredential): Promise<void> {
  try {
    await ElMessageBox.confirm(`确认删除凭证“${credential.credentialName}”吗？`, '删除凭证', { type: 'warning' })
    await removeGitCredential(credential.id)
    ElMessage.success('凭证已删除')
    if (credentials.value.length === 1 && pageNo.value > 1) {
      pageNo.value -= 1
    }
    await loadCredentials()
  } catch {
    // 用户取消或服务端拒绝删除时保持当前列表状态。
  }
}

onMounted(loadCredentials)
</script>

<template>
  <main class="credential-page">
    <header class="credential-page__header">
      <div>
        <h1>凭证管理</h1>
        <p>统一维护 Git 仓库认证信息，代码来源仅引用已启用的凭证。</p>
      </div>
      <el-button :icon="Plus" type="primary" @click="openDialog()">新增凭证</el-button>
    </header>

    <section class="credential-panel">
      <div class="credential-toolbar">
        <el-input v-model="keyword" clearable placeholder="搜索凭证名称" class="credential-search" @keyup.enter="searchCredentials">
          <template #append><el-button :icon="Search" aria-label="搜索凭证" @click="searchCredentials" /></template>
        </el-input>
        <el-tooltip content="刷新凭证列表" placement="top">
          <el-button :icon="Refresh" circle plain aria-label="刷新凭证列表" @click="loadCredentials" />
        </el-tooltip>
      </div>

      <el-table v-loading="loading" :data="credentials" empty-text="暂无 Git 凭证，请先新增">
        <el-table-column prop="credentialName" label="凭证名称" min-width="180" />
        <el-table-column label="认证类型" width="130">
          <template #default="{ row }">{{ row.credentialType === 'USERNAME_PASSWORD' ? '用户名密码' : 'SSH 私钥' }}</template>
        </el-table-column>
        <el-table-column label="敏感内容" width="120">
          <template #default="{ row }"><el-tag :type="row.secretConfigured ? 'success' : 'warning'" size="small">{{ row.secretConfigured ? '已配置' : '未配置' }}</el-tag></template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }"><el-tag :type="row.status === 1 ? 'success' : 'info'" size="small">{{ row.status === 1 ? '启用' : '停用' }}</el-tag></template>
        </el-table-column>
        <el-table-column prop="remark" label="备注" min-width="220" show-overflow-tooltip />
        <el-table-column label="操作" width="150" fixed="right">
          <template #default="{ row }">
            <el-button :icon="EditPen" link type="primary" @click="openDialog(row)">编辑</el-button>
            <el-button :icon="Delete" link type="danger" @click="deleteCredential(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="credential-pagination">
        <el-pagination v-model:current-page="pageNo" v-model:page-size="pageSize" :total="total" :page-sizes="[10, 20, 50]" layout="total, sizes, prev, pager, next" @change="loadCredentials" />
      </div>
    </section>

    <AppDialog
      v-model="dialogVisible"
      :title="dialogTitle"
      :subtitle="editingCredential ? '调整凭证信息，保存后继续供代码来源引用' : '登记 Git 仓库认证信息，保存后可供代码来源引用'"
      :icon="Key"
      width="600px"
      form-layout="side"
      :notice="editingCredential ? '密钥留空表示保留已保存内容，不会回显' : ''"
    >
      <el-form ref="formRef" :model="form" :rules="rules" label-position="top" autocomplete="off">
        <el-form-item label="凭证名称" prop="credentialName"><el-input v-model="form.credentialName" maxlength="64" show-word-limit /></el-form-item>
        <el-form-item label="认证类型" prop="credentialType"><el-radio-group v-model="form.credentialType" @change="handleCredentialTypeChange"><el-radio-button value="USERNAME_PASSWORD">用户名密码</el-radio-button><el-radio-button value="SSH_PRIVATE_KEY">SSH 私钥</el-radio-button></el-radio-group></el-form-item>
        <el-form-item label="用户名" prop="loginName"><el-input v-model="form.loginName" maxlength="128" autocomplete="off" :placeholder="form.credentialType === 'SSH_PRIVATE_KEY' ? '例如：git' : 'Git 服务用户名'" /></el-form-item>
        <el-form-item :label="secretLabel"><el-input v-if="form.credentialType === 'USERNAME_PASSWORD'" v-model="form.secret" type="password" show-password maxlength="512" name="verflow-git-credential-password" autocomplete="new-password" data-lpignore="true" data-1p-ignore="true" :placeholder="editingCredential?.secretConfigured ? '留空表示保留已保存的密码' : '仅在保存时使用，不会回显'" /><el-input v-else v-model="form.secret" type="textarea" :rows="5" maxlength="16000" name="verflow-git-credential-private-key" autocomplete="off" data-lpignore="true" data-1p-ignore="true" :placeholder="editingCredential?.secretConfigured ? '留空表示保留已保存的私钥' : '仅在保存时使用，不会回显'" /></el-form-item>
        <el-form-item label="状态"><el-switch v-model="form.status" :active-value="1" :inactive-value="0" active-text="启用" inactive-text="停用" /></el-form-item>
        <el-form-item label="备注"><el-input v-model="form.remark" type="textarea" :rows="3" maxlength="500" show-word-limit /></el-form-item>
      </el-form>
      <template #footer><el-button @click="dialogVisible = false">取消</el-button><el-button :icon="Key" type="primary" :loading="submitting" @click="submitCredential">保存</el-button></template>
    </AppDialog>
  </main>
</template>

<style scoped>
.credential-page { min-height: calc(100vh - 64px); padding: 28px 32px 32px; }
.credential-page__header, .credential-toolbar { display: flex; align-items: center; justify-content: space-between; gap: 16px; }
.credential-page__header { margin-bottom: 22px; }.credential-page h1 { margin: 0; color: #172033; font-size: 26px; }.credential-page__header p { margin: 7px 0 0; color: #718096; font-size: 14px; }
.credential-panel { padding: 20px 24px; border: 1px solid #e5eaf2; border-radius: 8px; background: #ffffff; }.credential-toolbar { justify-content: flex-start; margin-bottom: 18px; }.credential-search { width: min(360px, 100%); }
.credential-pagination { display: flex; justify-content: flex-end; padding-top: 18px; }
@media (max-width: 760px) { .credential-page { padding: 20px 16px; }.credential-page__header { align-items: flex-start; }.credential-panel { padding: 16px; }.credential-toolbar { align-items: stretch; }.credential-search { width: 100%; } }
</style>
