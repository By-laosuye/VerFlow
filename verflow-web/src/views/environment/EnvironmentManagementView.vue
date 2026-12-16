<script setup lang="ts">
import { Collection, Plus, Refresh, Search } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import AppDialog from '@/components/AppDialog.vue'
import {
  createEnvironment,
  fetchEnvironments,
  removeEnvironment,
  updateEnvironment,
  type Environment,
  type EnvironmentPayload,
} from '@/api/environment'
import { useListQuerySync } from '@/composables/useListQuerySync'

/** 环境配置页面，仅维护供后续模块复用的环境基础信息。 */

const environments = ref<Environment[]>([])
const loading = ref(false)
const submitting = ref(false)
const dialogVisible = ref(false)
const editingEnvironment = ref<Environment>()
const formRef = ref<FormInstance>()
const keyword = ref('')
const pageNo = ref(1)
const pageSize = ref(10)
useListQuerySync({ keyword, pageNo, pageSize }, { keyword: '', pageNo: 1, pageSize: 10 })
const total = ref(0)

const form = reactive<EnvironmentPayload>({
  environmentCode: '',
  environmentName: '',
  springProfile: '',
  status: 1,
  description: '',
})

const rules: FormRules<EnvironmentPayload> = {
  environmentCode: [
    { required: true, message: '请输入环境编码', trigger: 'blur' },
    { pattern: /^[a-z][a-z0-9-]{0,31}$/, message: '仅支持小写字母、数字和连字符，且必须以字母开头', trigger: 'blur' },
  ],
  environmentName: [
    { required: true, message: '请输入环境名称', trigger: 'blur' },
    { max: 64, message: '环境名称不能超过64个字符', trigger: 'blur' },
  ],
  springProfile: [
    { pattern: /^$|^-Dspring\.profiles\.active=[A-Za-z0-9][A-Za-z0-9._-]{0,63}$/, message: 'Spring Profile 参数格式不合法', trigger: 'blur' },
  ],
  description: [{ max: 255, message: '环境说明不能超过255个字符', trigger: 'blur' }],
}

const dialogTitle = computed(() => (editingEnvironment.value ? '编辑环境' : '新增环境'))

/** 加载当前筛选条件下的环境列表。 */
async function loadEnvironments(): Promise<void> {
  loading.value = true
  try {
    const result = await fetchEnvironments(keyword.value.trim(), pageNo.value, pageSize.value)
    environments.value = result.records
    total.value = result.total
  } catch {
    ElMessage.error('环境列表加载失败')
  } finally {
    loading.value = false
  }
}

/** 按关键字重新从第一页查询。 */
async function searchEnvironments(): Promise<void> {
  pageNo.value = 1
  await loadEnvironments()
}

/** 重置筛选条件并重新加载。 */
async function resetSearch(): Promise<void> {
  keyword.value = ''
  pageNo.value = 1
  await loadEnvironments()
}

/** 打开新增或编辑环境表单。 */
function openDialog(environment?: Environment): void {
  editingEnvironment.value = environment
  form.environmentCode = environment?.environmentCode ?? ''
  form.environmentName = environment?.environmentName ?? ''
  form.springProfile = environment?.springProfile ?? ''
  form.status = environment?.status ?? 1
  form.description = environment?.description ?? ''
  dialogVisible.value = true
}

/** 保存环境基础信息。 */
async function submitForm(): Promise<void> {
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) {
    return
  }
  submitting.value = true
  try {
    if (editingEnvironment.value) {
      await updateEnvironment(editingEnvironment.value.id, form)
      ElMessage.success('环境已更新')
    } else {
      await createEnvironment(form)
      ElMessage.success('环境已创建')
    }
    dialogVisible.value = false
    await loadEnvironments()
  } catch {
    ElMessage.error('环境保存失败')
  } finally {
    submitting.value = false
  }
}

/** 二次确认后逻辑删除环境。 */
async function deleteEnvironment(environment: Environment): Promise<void> {
  try {
    await ElMessageBox.confirm(`确认删除环境“${environment.environmentName}”吗？`, '删除环境', { type: 'warning' })
    await removeEnvironment(environment.id)
    ElMessage.success('环境已删除')
    if (environments.value.length === 1 && pageNo.value > 1) {
      pageNo.value -= 1
    }
    await loadEnvironments()
  } catch {
    // 用户取消和接口失败均不改变当前页面状态。
  }
}

onMounted(loadEnvironments)
</script>

<template>
  <main class="environment-page">
    <header class="environment-page__header">
      <div>
        <h1>环境配置</h1>
        <p>维护可供应用与发布模块复用的环境基础信息</p>
      </div>
      <el-button :icon="Plus" type="primary" @click="openDialog()">新增环境</el-button>
    </header>

    <section class="environment-toolbar">
      <el-input v-model="keyword" clearable placeholder="搜索环境编码或名称" maxlength="64" @keyup.enter="searchEnvironments">
        <template #prefix><el-icon><Search /></el-icon></template>
      </el-input>
      <el-button type="primary" @click="searchEnvironments">查询</el-button>
      <el-tooltip content="重置并刷新列表" placement="top">
        <el-button :icon="Refresh" circle plain aria-label="重置并刷新列表" @click="resetSearch" />
      </el-tooltip>
    </section>

    <section class="environment-table-wrap">
      <el-table v-loading="loading" :data="environments" empty-text="暂无环境配置">
        <el-table-column prop="environmentCode" label="环境编码" min-width="130" />
        <el-table-column prop="environmentName" label="环境名称" min-width="160" />
        <el-table-column prop="springProfile" label="Spring Profile 参数" min-width="220">
          <template #default="{ row }">
            {{ row.springProfile || '-' }}
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="row.status === 1 ? 'success' : 'info'" size="small">
              {{ row.status === 1 ? '启用' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="description" label="说明" min-width="240" show-overflow-tooltip />
        <el-table-column label="操作" width="140" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDialog(row)">编辑</el-button>
            <el-button link type="danger" @click="deleteEnvironment(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="environment-pagination">
        <el-pagination
          v-model:current-page="pageNo"
          v-model:page-size="pageSize"
          :total="total"
          :page-sizes="[10, 20, 50]"
          layout="total, sizes, prev, pager, next"
          @change="loadEnvironments"
        />
      </div>
    </section>

    <AppDialog
      v-model="dialogVisible"
      :title="dialogTitle"
      :subtitle="editingEnvironment ? '调整环境参数，保存后可供构建与发布引用' : '登记环境参数，保存后可供构建与发布引用'"
      :icon="Collection"
      width="620px"
      form-layout="side"
    >
      <el-form ref="formRef" :model="form" :rules="rules" label-position="top">
        <el-form-item label="环境编码" prop="environmentCode">
          <el-input v-model="form.environmentCode" :disabled="Boolean(editingEnvironment)" maxlength="32" placeholder="例如：dev" />
        </el-form-item>
        <el-form-item label="环境名称" prop="environmentName">
          <el-input v-model="form.environmentName" maxlength="64" placeholder="例如：开发环境" />
        </el-form-item>
        <el-form-item label="参数" prop="springProfile">
          <el-input
            v-model="form.springProfile"
            maxlength="96"
            placeholder="例如：-Dspring.profiles.active=prod"
          />
        </el-form-item>
        <el-form-item label="状态" prop="status">
          <el-switch v-model="form.status" :active-value="1" :inactive-value="0" active-text="启用" inactive-text="停用" />
        </el-form-item>
        <el-form-item label="环境说明" prop="description">
          <el-input v-model="form.description" type="textarea" :rows="3" maxlength="255" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitForm">保存</el-button>
      </template>
    </AppDialog>
  </main>
</template>

<style scoped>
.environment-page {
  min-height: calc(100vh - 64px);
  padding: 28px 32px 32px;
}

.environment-page__header,
.environment-toolbar,
.environment-pagination {
  display: flex;
  align-items: center;
}

.environment-page__header {
  justify-content: space-between;
  margin-bottom: 22px;
}

.environment-page h1 {
  margin: 0;
  color: #172033;
  font-size: 26px;
}

.environment-page__header p {
  margin: 7px 0 0;
  color: #718096;
  font-size: 14px;
}

.environment-toolbar {
  gap: 8px;
  margin-bottom: 16px;
}

.environment-toolbar :deep(.el-input) {
  width: min(360px, 100%);
}

.environment-table-wrap {
  overflow: hidden;
  border: 1px solid #e5eaf2;
  border-radius: 8px;
  background: #ffffff;
}

.environment-pagination {
  justify-content: flex-end;
  padding: 18px;
}

@media (max-width: 760px) {
  .environment-page {
    padding: 20px 16px;
  }

  .environment-page__header {
    align-items: flex-start;
    gap: 14px;
  }

  .environment-toolbar {
    flex-wrap: wrap;
  }

  .environment-toolbar :deep(.el-input) {
    width: 100%;
  }
}
</style>
