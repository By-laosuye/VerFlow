<script setup lang="ts">
import { DataLine, Document, Download, Plus, Refresh, Search, VideoPlay } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { onMounted, reactive, ref } from 'vue'
import AppDialog from '@/components/AppDialog.vue'
import { getRequestErrorMessage } from '@/api/http'
import { useAuthStore } from '@/stores/auth'
import {
  createDbScript,
  downloadDbScript,
  downloadDbScripts,
  executeAllDbScripts,
  executeDbScript,
  fetchDbScriptExecutions,
  fetchDbScripts,
  fetchDatabaseConfigOptions,
  markDbScriptsSynced,
  removeDbScript,
  resetDbScripts,
  updateDbScript,
  type DatabaseConfig,
  type DbScript,
  type DbScriptBatchResult,
  type DbScriptExecution,
  type DbScriptPayload,
} from '@/api/database'
import DbScriptLogDrawer from './DbScriptLogDrawer.vue'
import { useListQuerySync } from '@/composables/useListQuerySync'

/** 数据库脚本页面，按业务日期维护 SQL 清单，支持下载、手动执行与一键执行。 */

const STATUS_OPTIONS = ['未同步', '已同步', '失败']

const authStore = useAuthStore()

const scripts = ref<DbScript[]>([])
const configOptions = ref<DatabaseConfig[]>([])
const selectedRows = ref<DbScript[]>([])
const loading = ref(false)
const submitting = ref(false)
const executingId = ref<number | null>(null)
const batchExecuting = ref(false)
const batchResult = ref<DbScriptBatchResult | null>(null)
const batchResultVisible = ref(false)
const dialogVisible = ref(false)
const editingId = ref<number | null>(null)
const formRef = ref<FormInstance>()
const keyword = ref('')
const filterConfigId = ref<number | null>(null)
const filterStatus = ref('')
const pageNo = ref(1)
const pageSize = ref(10)
useListQuerySync({ keyword, pageNo, pageSize }, { keyword: '', pageNo: 1, pageSize: 10 })
const total = ref(0)

const form = reactive<DbScriptPayload>({
  scriptDate: today(),
  provider: '',
  databaseConfigId: null,
  sqlContent: '',
  description: '',
})

const rules: FormRules<DbScriptPayload> = {
  scriptDate: [{ required: true, message: '请选择脚本日期', trigger: 'change' }],
  databaseConfigId: [{ required: true, message: '请选择关联数据库', trigger: 'change' }],
  sqlContent: [{ required: true, message: '请输入 SQL 内容', trigger: 'blur' }],
}

/** 取本地日期 yyyy-MM-dd，避免使用 UTC 的 toISOString 造成跨日偏差。 */
function today(): string {
  const now = new Date()
  const month = String(now.getMonth() + 1).padStart(2, '0')
  const day = String(now.getDate()).padStart(2, '0')
  return `${now.getFullYear()}-${month}-${day}`
}

/** 加载当前页脚本。 */
async function loadScripts(): Promise<void> {
  loading.value = true
  try {
    const result = await fetchDbScripts({
      databaseConfigId: filterConfigId.value,
      status: filterStatus.value,
      keyword: keyword.value.trim(),
      pageNo: pageNo.value,
      pageSize: pageSize.value,
    })
    scripts.value = result.records
    total.value = result.total
  } catch {
    ElMessage.error('数据库脚本列表加载失败')
  } finally {
    loading.value = false
  }
}

/** 加载数据库配置下拉选项。 */
async function loadConfigOptions(): Promise<void> {
  try {
    configOptions.value = await fetchDatabaseConfigOptions()
  } catch {
    configOptions.value = []
  }
}

/** 按筛选条件重新从第一页查询。 */
async function searchScripts(): Promise<void> {
  pageNo.value = 1
  await loadScripts()
}

/** 重置筛选条件。 */
async function resetSearch(): Promise<void> {
  keyword.value = ''
  filterConfigId.value = null
  filterStatus.value = ''
  pageNo.value = 1
  await loadScripts()
}

/** 打开脚本表单，传入脚本时进入编辑模式。 */
function openDialog(script?: DbScript): void {
  editingId.value = script?.id ?? null
  form.scriptDate = script?.scriptDate ?? today()
  form.provider = script?.provider ?? authStore.displayName
  form.databaseConfigId = script?.databaseConfigId ?? null
  form.sqlContent = script?.sqlContent ?? ''
  form.description = script?.description ?? ''
  dialogVisible.value = true
}

/** 判断脚本是否允许编辑：已同步、执行中不允许改动。 */
function canEdit(script: DbScript): boolean {
  return script.status !== '已同步' && script.status !== '执行中'
}

/** 判断脚本是否允许执行：未同步与失败可重试，其余状态不可执行。 */
function canExecute(script: DbScript): boolean {
  return script.status === '未同步' || script.status === '失败'
}

/** 勾选行中可标记已同步的部分（排除执行中、已同步）。 */
function markableRows(): DbScript[] {
  return selectedRows.value.filter((row) => row.status !== '已同步' && row.status !== '执行中')
}

/** 勾选行中可重置的部分（排除执行中、未同步）。 */
function resettableRows(): DbScript[] {
  return selectedRows.value.filter((row) => row.status !== '未同步' && row.status !== '执行中')
}

/** 脚本在提示文案中的简称，用日期+说明代替原脚本名。 */
function scriptLabel(script: DbScript): string {
  return `${script.scriptDate}${script.description ? ' · ' + script.description : ''}`
}

/** SQL 单行预览：折叠换行与多余空白，便于表格截断和悬浮展示。 */
function sqlPreview(sql: string | null): string {
  if (!sql) return '-'
  return sql.replace(/\s+/g, ' ').trim()
}

/** 保存脚本，按是否编辑走新增或修改接口。 */
async function submitForm(): Promise<void> {
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  submitting.value = true
  try {
    if (editingId.value != null) {
      await updateDbScript(editingId.value, form)
      ElMessage.success('数据库脚本已修改')
    } else {
      await createDbScript(form)
      ElMessage.success('数据库脚本已创建')
    }
    dialogVisible.value = false
    await loadScripts()
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '数据库脚本保存失败'))
  } finally {
    submitting.value = false
  }
}

/** 判断配置是否为生产库，与后端一致按名称、库名、主机识别。 */
function isProduction(configName: string | null): boolean {
  const text = (configName ?? '').toLowerCase()
  return text.includes('生产') || text.includes('prod')
}

/** 手动执行脚本。 */
async function executeScript(script: DbScript): Promise<void> {
  let confirm = false
  if (isProduction(script.databaseConfigName)) {
    try {
      const answer = await ElMessageBox.prompt(
        `脚本“${scriptLabel(script)}”关联生产环境，请输入“确认执行”后继续`,
        '生产环境二次确认',
        { inputPattern: /^确认执行$/, inputErrorMessage: '请输入“确认执行”', confirmButtonText: '执行' },
      )
      confirm = answer.value === '确认执行'
    } catch {
      return
    }
  } else {
    try {
      await ElMessageBox.confirm(`确认执行脚本“${scriptLabel(script)}”吗？执行后不可自动回滚。`, '执行脚本', {
        type: 'warning',
      })
    } catch {
      return
    }
  }
  executingId.value = script.id
  try {
    const execution = await executeDbScript(script.id, confirm)
    ElMessage.success(`脚本执行成功，执行编号 ${execution.executionNo}`)
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '脚本执行失败'))
  } finally {
    executingId.value = null
    await loadScripts()
  }
}

/** 一键执行全部未同步脚本，含生产库时要求二次确认。 */
async function executeAll(): Promise<void> {
  const hasProduction = scripts.value.some((item) => canExecute(item) && isProduction(item.databaseConfigName))
  let confirm = false
  if (hasProduction) {
    try {
      const answer = await ElMessageBox.prompt(
        '未同步脚本包含生产库，请输入“确认执行”后批量执行',
        '生产环境二次确认',
        { inputPattern: /^确认执行$/, inputErrorMessage: '请输入“确认执行”', confirmButtonText: '执行' },
      )
      confirm = answer.value === '确认执行'
    } catch {
      return
    }
  } else {
    try {
      await ElMessageBox.confirm('确认一键执行全部未同步脚本吗？将按日期顺序逐条执行，单条失败不中断后续脚本。', '一键执行', {
        type: 'warning',
      })
    } catch {
      return
    }
  }
  batchExecuting.value = true
  try {
    const result = await executeAllDbScripts(confirm)
    batchResult.value = result
    batchResultVisible.value = true
    await loadScripts()
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '一键执行失败'))
  } finally {
    batchExecuting.value = false
  }
}

/** 批量标记勾选脚本为已同步。 */
async function batchMarkSynced(): Promise<void> {
  const rows = markableRows()
  if (!rows.length) {
    ElMessage.warning('勾选的脚本中没有可标记已同步的（执行中、已同步会被跳过）')
    return
  }
  try {
    await ElMessageBox.confirm(`确认将选中的 ${rows.length} 条脚本标记为已同步吗？`, '批量标记已同步', { type: 'warning' })
    const result = await markDbScriptsSynced(rows.map((row) => row.id))
    const skipped = result.skippedCount > 0 ? `，跳过 ${result.skippedCount} 条` : ''
    ElMessage.success(`已标记 ${result.successCount} 条${skipped}`)
    selectedRows.value = []
    await loadScripts()
  } catch (error) {
    if (error !== 'cancel') ElMessage.error(getRequestErrorMessage(error, '批量标记失败'))
  }
}

/** 批量重置勾选脚本为未同步。 */
async function batchReset(): Promise<void> {
  const rows = resettableRows()
  if (!rows.length) {
    ElMessage.warning('勾选的脚本中没有可重置的（执行中、未同步会被跳过）')
    return
  }
  try {
    const answer = await ElMessageBox.prompt(
      `将选中的 ${rows.length} 条脚本重置为未同步，请填写原因`,
      '批量重置脚本',
      { inputPattern: /\S/, inputErrorMessage: '重置原因不能为空', confirmButtonText: '重置' },
    )
    const result = await resetDbScripts(rows.map((row) => row.id), answer.value)
    const skipped = result.skippedCount > 0 ? `，跳过 ${result.skippedCount} 条` : ''
    ElMessage.success(`已重置 ${result.successCount} 条${skipped}`)
    selectedRows.value = []
    await loadScripts()
  } catch (error) {
    if (error !== 'cancel') ElMessage.error(getRequestErrorMessage(error, '批量重置失败'))
  }
}

/** 二次确认后删除脚本。 */
async function deleteScript(script: DbScript): Promise<void> {
  try {
    await ElMessageBox.confirm(`确认删除脚本“${scriptLabel(script)}”吗？`, '删除脚本', { type: 'warning' })
    await removeDbScript(script.id)
    ElMessage.success('数据库脚本已删除')
    if (scripts.value.length === 1 && pageNo.value > 1) pageNo.value -= 1
    await loadScripts()
  } catch (error) {
    if (error !== 'cancel') ElMessage.error(getRequestErrorMessage(error, '数据库脚本删除失败'))
  }
}

/** 下载单条脚本。 */
async function downloadOne(script: DbScript): Promise<void> {
  try {
    await downloadDbScript(script.id)
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '脚本下载失败'))
  }
}

/** 按当前筛选条件批量下载脚本。 */
async function downloadFiltered(): Promise<void> {
  try {
    await downloadDbScripts({
      databaseConfigId: filterConfigId.value,
      status: filterStatus.value,
      keyword: keyword.value.trim(),
    })
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '脚本下载失败'))
  }
}

/** 状态标签颜色。 */
function statusTagType(status: string): 'success' | 'warning' | 'danger' | 'info' {
  if (status === '已同步') return 'success'
  if (status === '执行中') return 'warning'
  if (status === '失败') return 'danger'
  return 'info'
}

/** 统一日志抽屉，与发布申请日志同款。 */
const logVisible = ref(false)
const logScript = ref<DbScript | null>(null)
const logExecution = ref<DbScriptExecution | null>(null)

/** 打开某条执行记录的日志抽屉。 */
function openLog(execution: DbScriptExecution, script: DbScript | null = null): void {
  logScript.value = script
  logExecution.value = execution
  logVisible.value = true
}

/** 列表“日志”按钮：打开该脚本最近一次执行日志。 */
async function openLatestLog(script: DbScript): Promise<void> {
  try {
    const items = await fetchDbScriptExecutions(script.id)
    if (!items.length) {
      ElMessage.info('该脚本暂无执行日志')
      return
    }
    openLog(items[0], script)
  } catch {
    ElMessage.error('执行历史加载失败')
  }
}

onMounted(async () => {
  await Promise.all([loadScripts(), loadConfigOptions()])
})
</script>

<template>
  <main class="script-page">
    <header class="page-header">
      <div>
        <h1>数据库脚本</h1>
        <p>按业务日期维护数据库变更 SQL，支持下载、手动执行与一键执行</p>
      </div>
      <el-button :icon="Plus" type="primary" @click="openDialog()">新增脚本</el-button>
    </header>

    <section class="toolbar">
      <el-select v-model="filterConfigId" clearable placeholder="全部数据库" style="width: 200px" @change="searchScripts">
        <el-option v-for="item in configOptions" :key="item.id" :label="item.configName" :value="item.id" />
      </el-select>
      <el-select v-model="filterStatus" clearable placeholder="全部状态" style="width: 130px" @change="searchScripts">
        <el-option v-for="item in STATUS_OPTIONS" :key="item" :label="item" :value="item" />
      </el-select>
      <el-input v-model="keyword" clearable placeholder="搜索提供人或说明" maxlength="64" class="search-input" @keyup.enter="searchScripts">
        <template #append>
          <el-button :icon="Search" aria-label="搜索" @click="searchScripts" />
        </template>
      </el-input>
      <el-tooltip content="重置并刷新列表" placement="top">
        <el-button :icon="Refresh" circle plain aria-label="重置并刷新列表" @click="resetSearch" />
      </el-tooltip>
      <div class="toolbar-spacer" />
      <span v-if="selectedRows.length" class="selected-hint">已选 {{ selectedRows.length }} 条</span>
      <el-button plain :disabled="!selectedRows.length" @click="batchMarkSynced">设为同步</el-button>
      <el-button plain :disabled="!selectedRows.length" @click="batchReset">重置</el-button>
      <el-divider direction="vertical" />
      <el-button :icon="Download" plain @click="downloadFiltered">下载 SQL</el-button>
      <el-button type="primary" :icon="VideoPlay" :loading="batchExecuting" @click="executeAll">一键执行</el-button>
    </section>

    <section class="table-wrap">
      <el-table v-loading="loading" :data="scripts" empty-text="暂无数据库脚本" @selection-change="(rows: DbScript[]) => (selectedRows = rows)">
        <el-table-column type="selection" width="46" />
        <el-table-column label="日期" width="112">
          <template #default="{ row }">{{ row.scriptDate }}</template>
        </el-table-column>
        <el-table-column label="状态" width="92">
          <template #default="{ row }">
            <el-tag size="small" :type="statusTagType(row.status)">{{ row.status }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="关联数据库" min-width="108" show-overflow-tooltip>
          <template #default="{ row }">{{ row.databaseConfigName || '-' }}</template>
        </el-table-column>
        <el-table-column prop="provider" label="提供人" width="110" show-overflow-tooltip>
          <template #default="{ row }">{{ row.provider || '-' }}</template>
        </el-table-column>
        <el-table-column prop="description" label="说明" min-width="150" show-overflow-tooltip>
          <template #default="{ row }">{{ row.description || '-' }}</template>
        </el-table-column>
        <el-table-column label="SQL" min-width="220" show-overflow-tooltip>
          <template #default="{ row }"><span class="sql-preview">{{ sqlPreview(row.sqlContent) }}</span></template>
        </el-table-column>
        <el-table-column label="操作" width="272" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" :loading="executingId === row.id" :disabled="!canExecute(row)" @click="executeScript(row)">执行</el-button>
            <el-button link type="primary" :disabled="!canEdit(row)" @click="openDialog(row)">编辑</el-button>
            <el-button link type="primary" @click="openLatestLog(row)">日志</el-button>
            <el-button link type="primary" @click="downloadOne(row)">下载</el-button>
            <el-button link type="danger" :disabled="row.status === '执行中'" @click="deleteScript(row)">删除</el-button>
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
          @change="loadScripts"
        />
      </div>
    </section>

    <AppDialog
      v-model="dialogVisible"
      :title="editingId != null ? '编辑数据库脚本' : '新增数据库脚本'"
      :subtitle="editingId != null ? '调整脚本信息，保存后可执行到关联数据库' : '登记 SQL 脚本，保存后可执行到关联数据库'"
      :icon="Document"
      width="760px"
      form-layout="side"
    >
      <el-form ref="formRef" :model="form" :rules="rules" label-position="top">
        <el-form-item label="日期" prop="scriptDate">
          <el-date-picker v-model="form.scriptDate" type="date" value-format="YYYY-MM-DD" placeholder="请选择日期" style="width: 100%" />
        </el-form-item>
        <el-form-item label="关联数据库" prop="databaseConfigId">
          <el-select v-model="form.databaseConfigId" placeholder="请选择数据库" style="width: 100%">
            <el-option v-for="item in configOptions" :key="item.id" :label="item.configName" :value="item.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="提供人">
          <el-input v-model="form.provider" maxlength="64" disabled class="provider-input" placeholder="自动带入当前用户" />
        </el-form-item>
        <el-form-item label="脚本说明">
          <el-input v-model="form.description" type="textarea" :rows="2" maxlength="255" show-word-limit placeholder="请输入脚本说明" />
        </el-form-item>
        <el-form-item label="SQL 内容" prop="sqlContent">
          <el-input v-model="form.sqlContent" type="textarea" :rows="14" class="sql-editor" placeholder="请输入 SQL 脚本" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitForm">保存</el-button>
      </template>
    </AppDialog>

    <AppDialog
      v-model="batchResultVisible"
      title="一键执行结果"
      subtitle="本次扫描到的未同步脚本执行汇总"
      :icon="DataLine"
      width="640px"
    >
      <div class="batch-summary">
        <el-tag type="success">成功 {{ batchResult?.successCount ?? 0 }}</el-tag>
        <el-tag type="danger">失败 {{ batchResult?.failedCount ?? 0 }}</el-tag>
        <span class="batch-total">共扫描 {{ batchResult?.total ?? 0 }} 条未同步脚本</span>
      </div>
      <el-table :data="batchResult?.items ?? []" size="small" class="batch-table" max-height="360">
        <el-table-column label="日期" width="120" prop="scriptDate" />
        <el-table-column label="数据库" min-width="130">
          <template #default="{ row }">{{ row.databaseConfigName || '-' }}</template>
        </el-table-column>
        <el-table-column label="结果" width="80">
          <template #default="{ row }">
            <el-tag size="small" :type="row.success ? 'success' : 'danger'">{{ row.success ? '成功' : '失败' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="说明" min-width="200" show-overflow-tooltip>
          <template #default="{ row }">{{ row.message }}</template>
        </el-table-column>
      </el-table>
      <template #footer>
        <el-button type="primary" @click="batchResultVisible = false">关闭</el-button>
      </template>
    </AppDialog>

    <DbScriptLogDrawer v-model="logVisible" :execution="logExecution" :script="logScript" />
  </main>
</template>

<style scoped>
.script-page { min-height: calc(100vh - 64px); padding: 28px 32px 32px; }
.page-header, .toolbar, .pagination { display: flex; align-items: center; }
.page-header { justify-content: space-between; margin-bottom: 22px; }
.page-header h1 { margin: 0; color: #172033; font-size: 26px; }
.page-header p { margin: 7px 0 0; color: #718096; font-size: 14px; }
.toolbar { gap: 8px; margin-bottom: 16px; flex-wrap: wrap; }
.toolbar :deep(.el-input) { width: min(240px, 100%); flex-shrink: 0; }
.toolbar .search-input { width: 280px; max-width: 100%; flex-shrink: 0; }
.toolbar :deep(.el-input-group__append) { padding: 0 10px; background: #f5f7fa; }
.toolbar :deep(.el-input-group__append .el-button) { margin: 0; padding: 8px 4px; }
.toolbar-spacer { flex: 1 1 auto; min-width: 0; }
.selected-hint { color: #409eff; font-size: 13px; white-space: nowrap; }
.table-wrap { overflow: hidden; border: 1px solid #e5eaf2; border-radius: 8px; background: #fff; }
.pagination { justify-content: flex-end; padding: 18px; }
.sql-editor :deep(textarea) { font-family: Consolas, Monaco, monospace; font-size: 13px; }
.provider-input :deep(input) { caret-color: transparent; cursor: default; }
.sql-preview { color: #475569; font-family: Consolas, Monaco, monospace; font-size: 12px; }
.batch-summary { display: flex; align-items: center; gap: 10px; margin-bottom: 14px; }
.batch-total { color: #718096; font-size: 13px; }
@media (max-width: 760px) { .script-page { padding: 20px 16px; } .toolbar :deep(.el-input), .toolbar .search-input { width: 100%; } }
</style>
