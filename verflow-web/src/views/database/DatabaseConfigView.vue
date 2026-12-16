<script setup lang="ts">
import { Coin, Plus, Refresh, Search } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import AppDialog from '@/components/AppDialog.vue'
import { getRequestErrorMessage } from '@/api/http'
import {
  createDatabaseConfig,
  fetchDatabaseConfigs,
  fetchDatabaseTypes,
  removeDatabaseConfig,
  testDatabaseConfig,
  testDatabaseConfigDraft,
  updateDatabaseConfig,
  type DatabaseConfig,
  type DatabaseConfigPayload,
  type DatabaseTypeOption,
} from '@/api/database'
import { useListQuerySync } from '@/composables/useListQuerySync'

/** 数据库配置页面，维护目标数据库连接信息并执行连通性测试。 */

const configs = ref<DatabaseConfig[]>([])
const databaseTypes = ref<DatabaseTypeOption[]>([])
const loading = ref(false)
const testingId = ref<number | null>(null)
const testingDraft = ref(false)
const submitting = ref(false)
const dialogVisible = ref(false)
const editingConfig = ref<DatabaseConfig>()
const formRef = ref<FormInstance>()
const keyword = ref('')
const pageNo = ref(1)
const pageSize = ref(10)
useListQuerySync({ keyword, pageNo, pageSize }, { keyword: '', pageNo: 1, pageSize: 10 })
const total = ref(0)

const DEFAULT_TYPE = 'MYSQL'
const form = reactive<DatabaseConfigPayload>({
  configName: '',
  databaseType: DEFAULT_TYPE,
  host: '',
  port: 3306,
  databaseName: '',
  username: '',
  password: '',
  status: 1,
  description: '',
})

const dialogTitle = computed(() => (editingConfig.value ? '编辑数据库配置' : '新增数据库配置'))
const passwordRequired = computed(() => !editingConfig.value)
const selectedType = computed(() => databaseTypes.value.find((item) => item.value === form.databaseType))

/** 校验规则需随新增/编辑态动态变化：编辑时密码留空表示沿用原密码。 */
const rules = computed<FormRules<DatabaseConfigPayload>>(() => ({
  configName: [{ required: true, message: '请输入配置名称', trigger: 'blur' }],
  databaseType: [{ required: true, message: '请选择数据库类型', trigger: 'change' }],
  host: [{ required: true, message: '请输入数据库 IP 或主机名', trigger: 'blur' }],
  port: [
    { required: true, message: '请输入端口', trigger: 'blur' },
    { type: 'number', min: 1, max: 65535, message: '端口范围 1-65535', trigger: 'blur' },
  ],
  databaseName: [{ required: true, message: '请输入数据库名', trigger: 'blur' }],
  username: [{ required: true, message: '请输入数据库用户名', trigger: 'blur' }],
  password: [{ required: passwordRequired.value, message: '请输入数据库密码', trigger: 'blur' }],
}))

/** 加载当前页数据库配置。 */
async function loadConfigs(): Promise<void> {
  loading.value = true
  try {
    const result = await fetchDatabaseConfigs(keyword.value.trim(), pageNo.value, pageSize.value)
    configs.value = result.records
    total.value = result.total
  } catch {
    ElMessage.error('数据库配置列表加载失败')
  } finally {
    loading.value = false
  }
}

/** 加载数据库类型下拉选项。 */
async function loadDatabaseTypes(): Promise<void> {
  try {
    databaseTypes.value = await fetchDatabaseTypes()
  } catch {
    databaseTypes.value = []
  }
}

/** 按关键字重新从第一页查询。 */
async function searchConfigs(): Promise<void> {
  pageNo.value = 1
  await loadConfigs()
}

/** 重置筛选条件并重新加载。 */
async function resetSearch(): Promise<void> {
  keyword.value = ''
  pageNo.value = 1
  await loadConfigs()
}

/** 切换数据库类型时自动带出默认端口，驱动由后端按类型匹配。 */
function handleTypeChange(value: string): void {
  const option = databaseTypes.value.find((item) => item.value === value)
  if (option) form.port = option.defaultPort
}

/** 打开新增或编辑配置表单。 */
function openDialog(config?: DatabaseConfig): void {
  editingConfig.value = config
  form.configName = config?.configName ?? ''
  form.databaseType = config?.databaseType ?? DEFAULT_TYPE
  form.host = config?.host ?? ''
  form.port = config?.port ?? databaseTypes.value.find((item) => item.value === form.databaseType)?.defaultPort ?? 3306
  form.databaseName = config?.databaseName ?? ''
  form.username = config?.username ?? ''
  form.password = ''
  form.status = config?.status ?? 1
  form.description = config?.description ?? ''
  dialogVisible.value = true
}

/**
 * 构造提交载荷：密码去除首尾空格后再发送。
 * 粘贴密码时容易混入不可见首尾空格，数据库会按原样校验导致认证失败。
 */
function buildPayload(): DatabaseConfigPayload {
  return { ...form, password: form.password.trim() }
}

/** 保存数据库配置，JDBC 串与驱动由后端自动拼接匹配。 */
async function submitForm(): Promise<void> {
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  submitting.value = true
  try {
    if (editingConfig.value) {
      await updateDatabaseConfig(editingConfig.value.id, buildPayload())
      ElMessage.success('数据库配置已更新')
    } else {
      await createDatabaseConfig(buildPayload())
      ElMessage.success('数据库配置已创建')
    }
    dialogVisible.value = false
    await loadConfigs()
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '数据库配置保存失败'))
  } finally {
    submitting.value = false
  }
}

/** 表单内测试连通性，无需先保存。 */
async function testDraftConnection(): Promise<void> {
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  testingDraft.value = true
  try {
    const message = await testDatabaseConfigDraft(buildPayload())
    ElMessage.success(message)
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '数据库连接失败'))
  } finally {
    testingDraft.value = false
  }
}

/** 测试已保存配置的数据库连接。 */
async function testConnection(config: DatabaseConfig): Promise<void> {
  testingId.value = config.id
  try {
    const message = await testDatabaseConfig(config.id)
    ElMessage.success(message)
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '数据库连接失败'))
  } finally {
    testingId.value = null
  }
}

/** 二次确认后删除数据库配置。 */
async function deleteConfig(config: DatabaseConfig): Promise<void> {
  try {
    await ElMessageBox.confirm(`确认删除数据库配置“${config.configName}”吗？`, '删除配置', { type: 'warning' })
    await removeDatabaseConfig(config.id)
    ElMessage.success('数据库配置已删除')
    if (configs.value.length === 1 && pageNo.value > 1) pageNo.value -= 1
    await loadConfigs()
  } catch (error) {
    if (error !== 'cancel') ElMessage.error(getRequestErrorMessage(error, '数据库配置删除失败'))
  }
}

onMounted(async () => {
  await Promise.all([loadConfigs(), loadDatabaseTypes()])
})
</script>

<template>
  <main class="database-page">
    <header class="page-header">
      <div>
        <h1>数据库配置</h1>
        <p>维护数据库脚本可关联的连接信息，密码加密存储</p>
      </div>
      <el-button :icon="Plus" type="primary" @click="openDialog()">新增配置</el-button>
    </header>

    <section class="toolbar">
      <el-input v-model="keyword" clearable placeholder="搜索配置名称、数据库名或 IP" maxlength="64" @keyup.enter="searchConfigs">
        <template #prefix><el-icon><Search /></el-icon></template>
      </el-input>
      <el-button type="primary" @click="searchConfigs">查询</el-button>
      <el-tooltip content="重置并刷新列表" placement="top">
        <el-button :icon="Refresh" circle plain aria-label="重置并刷新列表" @click="resetSearch" />
      </el-tooltip>
    </section>

    <section class="table-wrap">
      <el-table v-loading="loading" :data="configs" empty-text="暂无数据库配置">
        <el-table-column prop="configName" label="配置名称" min-width="150" />
        <el-table-column label="类型" width="130" show-overflow-tooltip>
          <template #default="{ row }">{{ row.databaseTypeLabel }}</template>
        </el-table-column>
        <el-table-column label="地址" min-width="180">
          <template #default="{ row }">{{ row.host }}:{{ row.port }}</template>
        </el-table-column>
        <el-table-column label="JDBC 连接串" min-width="320" show-overflow-tooltip>
          <template #default="{ row }">
            <span class="jdbc-text">{{ row.jdbcUrl }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="databaseName" label="数据库" min-width="140" show-overflow-tooltip />
        <el-table-column prop="username" label="用户名" min-width="120" />
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag :type="row.status === 1 ? 'success' : 'info'" size="small">
              {{ row.status === 1 ? '启用' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="210" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" :loading="testingId === row.id" @click="testConnection(row)">测试连接</el-button>
            <el-button link type="primary" @click="openDialog(row)">编辑</el-button>
            <el-button link type="danger" @click="deleteConfig(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="pagination">
        <el-pagination
          v-model:current-page="pageNo"
          v-model:page-size="pageSize"
          :total="total"
          :page-sizes="[10, 20, 50]"
          layout="total, sizes, prev, pager, next"
          @change="loadConfigs"
        />
      </div>
    </section>

    <AppDialog
      v-model="dialogVisible"
      :title="dialogTitle"
      :subtitle="editingConfig ? '调整连接参数，保存后可测试连通性' : '配置目标数据库连接信息，保存后可测试连通性'"
      :icon="Coin"
      width="680px"
      form-layout="side"
    >
      <el-form ref="formRef" :model="form" :rules="rules" label-position="top">
        <el-form-item label="配置名称" prop="configName">
          <el-input v-model="form.configName" maxlength="64" placeholder="例如：测试环境业务库" />
        </el-form-item>
        <el-form-item label="数据库类型" prop="databaseType">
          <el-select v-model="form.databaseType" placeholder="请选择数据库类型" style="width: 100%" @change="handleTypeChange">
            <el-option v-for="item in databaseTypes" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="IP / 主机名" prop="host">
          <el-input v-model="form.host" maxlength="255" placeholder="例如：127.0.0.1" />
        </el-form-item>
        <el-form-item label="端口" prop="port">
          <el-input-number v-model="form.port" :min="1" :max="65535" controls-position="right" style="width: 160px" />
          <span class="field-hint">默认 {{ selectedType?.defaultPort ?? 3306 }}</span>
        </el-form-item>
        <el-form-item label="数据库名" prop="databaseName">
          <el-input v-model="form.databaseName" maxlength="64" />
        </el-form-item>
        <el-form-item label="用户名" prop="username">
          <el-input v-model="form.username" maxlength="64" />
        </el-form-item>
        <el-form-item label="密码" prop="password">
          <el-input
            v-model="form.password"
            type="password"
            show-password
            autocomplete="new-password"
            maxlength="128"
            :placeholder="editingConfig ? '留空表示不修改密码' : '请输入数据库密码'"
          />
        </el-form-item>
        <el-form-item label="JDBC 驱动">
          <el-input :model-value="selectedType?.driverClass ?? ''" readonly disabled />
        </el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="form.status" :active-value="1" :inactive-value="0" active-text="启用" inactive-text="停用" />
        </el-form-item>
        <el-form-item label="配置说明">
          <el-input v-model="form.description" type="textarea" :rows="2" maxlength="255" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :loading="testingDraft" @click="testDraftConnection">测试连通性</el-button>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitForm">保存</el-button>
      </template>
    </AppDialog>
  </main>
</template>

<style scoped>
.database-page { min-height: calc(100vh - 64px); padding: 28px 32px 32px; }
.page-header, .toolbar, .pagination { display: flex; align-items: center; }
.page-header { justify-content: space-between; margin-bottom: 22px; }
.page-header h1 { margin: 0; color: #172033; font-size: 26px; }
.page-header p { margin: 7px 0 0; color: #718096; font-size: 14px; }
.toolbar { gap: 8px; margin-bottom: 16px; }
.toolbar :deep(.el-input) { width: min(360px, 100%); }
.table-wrap { overflow: hidden; border: 1px solid #e5eaf2; border-radius: 8px; background: #fff; }
.pagination { justify-content: flex-end; padding: 18px; }
.jdbc-text { color: #718096; font-size: 12px; }
.field-hint { margin-left: 10px; color: #94a3b8; font-size: 12px; }
@media (max-width: 760px) { .database-page { padding: 20px 16px; } .toolbar { flex-wrap: wrap; } .toolbar :deep(.el-input) { width: 100%; } }
</style>
