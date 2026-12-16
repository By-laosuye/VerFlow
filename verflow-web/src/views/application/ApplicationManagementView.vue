<script setup lang="ts">
import { Box, Plus, Refresh, Search } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import AppDialog from '@/components/AppDialog.vue'
import {
  createApplication,
  fetchApplications,
  removeApplication,
  updateApplication,
  type Application,
  type ApplicationPayload,
} from '@/api/application'
import { useListQuerySync } from '@/composables/useListQuerySync'

/** 应用管理页面，仅维护供后续打包与发布模块复用的基础信息。 */

const applications = ref<Application[]>([])
const loading = ref(false)
const submitting = ref(false)
const dialogVisible = ref(false)
const editingApplication = ref<Application>()
const formRef = ref<FormInstance>()
const keyword = ref('')
const pageNo = ref(1)
const pageSize = ref(10)
useListQuerySync({ keyword, pageNo, pageSize }, { keyword: '', pageNo: 1, pageSize: 10 })
const total = ref(0)
const router = useRouter()
const autoArtifactName = ref('')
const autoArtifactPath = ref('')

const form = reactive<ApplicationPayload>({
  applicationCode: '',
  applicationName: '',
  applicationType: 'ZIP',
  repositoryUrl: '',
  artifactSourcePath: '',
  artifactNameRule: '',
  remark: '',
})

const applicationTypeLabels: Record<ApplicationPayload['applicationType'], string> = {
  ZIP: '前端 ZIP',
  JAR: '后端 JAR',
  WAR: '后端 WAR',
}

/** 返回应用类型的页面显示名称。 */
function getApplicationTypeLabel(applicationType: ApplicationPayload['applicationType']): string {
  return applicationTypeLabels[applicationType]
}

const rules: FormRules<ApplicationPayload> = {
  applicationCode: [
    { required: true, message: '请输入应用编码', trigger: 'blur' },
    { pattern: /^[a-z][a-z0-9-]{0,63}$/, message: '仅支持小写字母、数字和连字符，且必须以字母开头', trigger: 'blur' },
  ],
  applicationName: [
    { required: true, message: '请输入应用名称', trigger: 'blur' },
    { max: 128, message: '应用名称不能超过128个字符', trigger: 'blur' },
  ],
  applicationType: [{ required: true, message: '请选择应用类型', trigger: 'change' }],
  repositoryUrl: [{ max: 512, message: 'Git 仓库地址不能超过512个字符', trigger: 'blur' }],
  artifactSourcePath: [{ max: 512, message: '产物路径不能超过512个字符', trigger: 'blur' }],
  artifactNameRule: [{ max: 255, message: '包文件名不能超过255个字符', trigger: 'blur' }],
  remark: [{ max: 500, message: '备注不能超过500个字符', trigger: 'blur' }],
}

const dialogTitle = computed(() => (editingApplication.value ? '编辑应用' : '新增应用'))

/** 加载当前筛选条件下的应用列表。 */
async function loadApplications(): Promise<void> {
  loading.value = true
  try {
    const result = await fetchApplications(keyword.value.trim(), pageNo.value, pageSize.value)
    applications.value = result.records
    total.value = result.total
  } catch {
    ElMessage.error('应用列表加载失败')
  } finally {
    loading.value = false
  }
}

/** 按关键字重新从第一页查询。 */
async function searchApplications(): Promise<void> {
  pageNo.value = 1
  await loadApplications()
}

/** 重置筛选条件并重新加载。 */
async function resetSearch(): Promise<void> {
  keyword.value = ''
  pageNo.value = 1
  await loadApplications()
}

/** 打开新增或编辑应用表单。 */
function openDialog(application?: Application): void {
  editingApplication.value = application
  form.applicationCode = application?.applicationCode ?? ''
  form.applicationName = application?.applicationName ?? ''
  form.applicationType = application?.applicationType ?? 'ZIP'
  form.repositoryUrl = application?.repositoryUrl ?? ''
  form.artifactSourcePath = application?.artifactSourcePath ?? ''
  form.artifactNameRule = application?.artifactNameRule ?? ''
  autoArtifactPath.value = form.artifactSourcePath
  autoArtifactName.value = form.artifactNameRule
  form.remark = application?.remark ?? ''
  dialogVisible.value = true
}

/** 根据应用类型从产物路径识别包文件名；前端应用使用末级目录名。 */
function fillArtifactNameFromPath(): void {
  const artifactPath = form.artifactSourcePath.trim()
  const fileName = artifactPath.split(/[\\/]/).filter(Boolean).pop()
  const expectedExtension = form.applicationType === 'JAR' ? '.jar' : form.applicationType === 'WAR' ? '.war' : ''
  const artifactName = form.applicationType === 'ZIP'
    ? fileName
    : fileName && fileName.toLowerCase().endsWith(expectedExtension) ? fileName : ''
  if (artifactName && (!form.artifactNameRule || form.artifactNameRule === autoArtifactName.value)) {
    form.artifactNameRule = artifactName
    autoArtifactName.value = artifactName
  }
  autoArtifactPath.value = artifactPath
}

/** 填写包文件名时同步至产物路径；JAR/WAR 保留原目录，前端应用同步目录名。 */
function fillArtifactPathFromName(): void {
  const artifactName = form.artifactNameRule.trim()
  if (!artifactName || /[\\/]|\$\{/.test(artifactName)) {
    return
  }
  if (form.applicationType === 'ZIP') {
    if (!form.artifactSourcePath || form.artifactSourcePath === autoArtifactPath.value) {
      form.artifactSourcePath = artifactName.replace(/\.zip$/i, '')
      autoArtifactPath.value = form.artifactSourcePath
    }
    autoArtifactName.value = artifactName
    return
  }
  const expectedExtension = form.applicationType === 'JAR' ? '.jar' : '.war'
  if (!artifactName.toLowerCase().endsWith(expectedExtension)) {
    return
  }
  const pathSegments = form.artifactSourcePath.split(/([\\/])/)
  const lastSegmentIndex = pathSegments.length - 1
  form.artifactSourcePath = pathSegments.length > 1
    ? [...pathSegments.slice(0, lastSegmentIndex), artifactName].join('')
    : artifactName
  autoArtifactPath.value = form.artifactSourcePath
  autoArtifactName.value = artifactName
}

/** 切换应用类型后按新类型重新尝试从当前路径识别包文件名。 */
function changeApplicationType(): void {
  fillArtifactNameFromPath()
}

/** 保存应用基础信息。 */
async function submitForm(): Promise<void> {
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) {
    return
  }
  submitting.value = true
  try {
    if (editingApplication.value) {
      await updateApplication(editingApplication.value.id, form)
      ElMessage.success('应用已更新')
    } else {
      await createApplication(form)
      ElMessage.success('应用已创建')
    }
    dialogVisible.value = false
    await loadApplications()
  } catch {
    ElMessage.error('应用保存失败')
  } finally {
    submitting.value = false
  }
}

/** 二次确认后逻辑删除应用。 */
async function deleteApplication(application: Application): Promise<void> {
  try {
    await ElMessageBox.confirm(`确认删除应用“${application.applicationName}”吗？`, '删除应用', { type: 'warning' })
    await removeApplication(application.id)
    ElMessage.success('应用已删除')
    if (applications.value.length === 1 && pageNo.value > 1) {
      pageNo.value -= 1
    }
    await loadApplications()
  } catch {
    // 用户取消和接口失败均不改变当前页面状态。
  }
}

/** 进入统一构建配置工作台。 */
async function openDeliveryConfig(application: Application): Promise<void> {
  await router.push({ name: 'build-config-entry', query: { applicationId: application.id } })
}

onMounted(loadApplications)
</script>

<template>
  <main class="application-page">
    <header class="application-page__header">
      <div>
        <h1>应用管理</h1>
        <p>维护供后续打包与发布模块复用的应用基础信息</p>
      </div>
      <el-button :icon="Plus" type="primary" @click="openDialog()">新增应用</el-button>
    </header>

    <section class="application-toolbar">
      <el-input v-model="keyword" clearable placeholder="搜索应用编码或名称" maxlength="128" @keyup.enter="searchApplications">
        <template #prefix><el-icon><Search /></el-icon></template>
      </el-input>
      <el-button type="primary" @click="searchApplications">查询</el-button>
      <el-tooltip content="重置并刷新列表" placement="top">
        <el-button :icon="Refresh" circle plain aria-label="重置并刷新列表" @click="resetSearch" />
      </el-tooltip>
    </section>

    <section class="application-table-wrap">
      <el-table v-loading="loading" :data="applications" empty-text="暂无应用配置">
        <el-table-column prop="applicationCode" label="应用编码" min-width="180" />
        <el-table-column prop="applicationName" label="应用名称" min-width="200" />
        <el-table-column label="应用类型" width="130">
          <template #default="{ row }">
            <el-tag :type="row.applicationType === 'ZIP' ? 'success' : 'primary'" size="small">
              {{ getApplicationTypeLabel(row.applicationType) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="remark" label="备注" min-width="260" show-overflow-tooltip />
        <el-table-column label="操作" width="210" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDeliveryConfig(row)">代码构建</el-button>
            <el-button link type="primary" @click="openDialog(row)">编辑</el-button>
            <el-button link type="danger" @click="deleteApplication(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="application-pagination">
        <el-pagination
          v-model:current-page="pageNo"
          v-model:page-size="pageSize"
          :total="total"
          :page-sizes="[10, 20, 50]"
          layout="total, sizes, prev, pager, next"
          @change="loadApplications"
        />
      </div>
    </section>

    <AppDialog
      v-model="dialogVisible"
      :title="dialogTitle"
      :subtitle="editingApplication ? '调整应用基础信息，供打包与发布模块复用' : '登记应用基础信息，供打包与发布模块复用'"
      :icon="Box"
      width="640px"
      form-layout="side"
    >
      <el-form ref="formRef" :model="form" :rules="rules" label-position="top">
        <el-form-item label="应用编码" prop="applicationCode">
          <el-input
            v-model="form.applicationCode"
            :disabled="Boolean(editingApplication)"
            maxlength="64"
            placeholder="例如：demo-application"
          />
        </el-form-item>
        <el-form-item label="应用名称" prop="applicationName">
          <el-input v-model="form.applicationName" maxlength="128" placeholder="例如：示例应用" />
        </el-form-item>
        <el-form-item label="应用类型" prop="applicationType">
          <el-radio-group v-model="form.applicationType" @change="changeApplicationType">
            <el-radio-button value="ZIP">前端 ZIP</el-radio-button>
            <el-radio-button value="JAR">后端 JAR</el-radio-button>
            <el-radio-button value="WAR">后端 WAR</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="Git 仓库" prop="repositoryUrl">
          <el-input v-model="form.repositoryUrl" maxlength="512" placeholder="可选，新增构建配置时自动回填" />
        </el-form-item>
        <el-form-item label="产物路径" prop="artifactSourcePath">
          <el-input v-model="form.artifactSourcePath" maxlength="512" placeholder="可选，例如：target/application.jar" @input="fillArtifactNameFromPath" />
        </el-form-item>
        <el-form-item label="包文件名" prop="artifactNameRule">
          <el-input v-model="form.artifactNameRule" maxlength="255" placeholder="可选，例如：application.jar" @input="fillArtifactPathFromName" />
        </el-form-item>
        <el-form-item label="备注" prop="remark">
          <el-input v-model="form.remark" type="textarea" :rows="3" maxlength="500" show-word-limit />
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
.application-page {
  min-height: calc(100vh - 64px);
  padding: 28px 32px 32px;
}

.application-page__header,
.application-toolbar,
.application-pagination {
  display: flex;
  align-items: center;
}

.application-page__header {
  justify-content: space-between;
  margin-bottom: 22px;
}

.application-page h1 {
  margin: 0;
  color: #172033;
  font-size: 26px;
}

.application-page__header p {
  margin: 7px 0 0;
  color: #718096;
  font-size: 14px;
}

.application-toolbar {
  gap: 8px;
  margin-bottom: 16px;
}

.application-toolbar :deep(.el-input) {
  width: min(360px, 100%);
}

.application-table-wrap {
  overflow: hidden;
  border: 1px solid #e5eaf2;
  border-radius: 8px;
  background: #ffffff;
}

.application-pagination {
  justify-content: flex-end;
  padding: 18px;
}

@media (max-width: 760px) {
  .application-page {
    padding: 20px 16px;
  }

  .application-page__header {
    align-items: flex-start;
    gap: 14px;
  }

  .application-toolbar {
    flex-wrap: wrap;
  }

  .application-toolbar :deep(.el-input) {
    width: 100%;
  }
}
</style>
