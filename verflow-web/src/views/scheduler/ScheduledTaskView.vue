<script setup lang="ts">
/**
 * 定时任务列表页。任务直接面向发布配置与 Cron 周期规则,调度状态与业务状态分列,
 * 支持按编号、类型、范围、状态与创建人筛选,并静默轮询直到任务收敛。
 * 创建入口在本页;详情跳转独立页面,不提供取消入口。
 *
 * @author laosuye
 */
import { onActivated, onBeforeUnmount, onMounted, reactive, ref, toRef } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Plus, Refresh, Search } from '@element-plus/icons-vue'
import {
  describeCron,
  fetchScheduledTasks,
  retryScheduledTask,
  runScheduledTaskOnce,
  setScheduledTaskEnabled,
  type ScheduledTask,
} from '@/api/scheduledTask'
import { getRequestErrorMessage } from '@/api/http'
import { fetchUsers, type SysUser } from '@/api/user'
import { fetchReleaseConfigOptions, type ReleaseConfigOption } from '@/api/release'
import { formatDateTime } from '@/utils/format'
import { useListQuerySync } from '@/composables/useListQuerySync'

/** 列表静默轮询间隔,不弹全局遮罩,避免页面反复闪烁。 */
const POLL_INTERVAL = 10_000
/** 调度状态选项,与后端统一任务状态保持一致。 */
const STATUS_OPTIONS = ['待排队', '执行中', '成功', '失败', '已取消', '超时']
/** 任务类型选项,新增类型由后端处理器声明后在此追加即可。 */
const TYPE_OPTIONS = [
  { label: '定时发布', value: 'RELEASE_PUBLISH' },
  { label: '定时删除发布记录', value: 'RELEASE_DELETE' },
]

const loading = ref(false)
const records = ref<ScheduledTask[]>([])
const total = ref(0)
const pageNo = ref(1)
const pageSize = ref(10)
const users = ref<SysUser[]>([])
const configOptions = ref<ReleaseConfigOption[]>([])
const actingId = ref<number | null>(null)
const togglingId = ref<number | null>(null)
const router = useRouter()
const filters = reactive<{
  taskNo: string | null
  taskType: string | null
  status: string | null
  scopeId: number | null
  creatorUserId: number | null
}>({
  taskNo: null,
  taskType: null,
  status: null,
  scopeId: null,
  creatorUserId: null,
})

useListQuerySync(
  {
    taskNo: toRef(filters, 'taskNo'),
    taskType: toRef(filters, 'taskType'),
    status: toRef(filters, 'status'),
    scopeId: toRef(filters, 'scopeId'),
    creatorUserId: toRef(filters, 'creatorUserId'),
    pageNo,
    pageSize,
  },
  { taskNo: null, taskType: null, status: null, scopeId: null, creatorUserId: null, pageNo: 1, pageSize: 10 },
)

let pollTimer: number | undefined

/** 静默加载用于轮询,局部刷新用默认加载态。 */
async function load(silent = false): Promise<void> {
  if (!silent) loading.value = true
  try {
    const page = await fetchScheduledTasks(
      {
        taskNo: filters.taskNo,
        taskType: filters.taskType,
        status: filters.status,
        scopeId: filters.scopeId,
        creatorUserId: filters.creatorUserId,
        pageNo: pageNo.value,
        pageSize: pageSize.value,
      },
      silent,
    )
    records.value = page.records
    total.value = page.total
  } catch (error) {
    // 轮询失败不弹错误,否则每 10 秒一次提示会淹没页面;手动加载仍给出可读提示
    if (!silent) ElMessage.error(getRequestErrorMessage(error, '加载定时任务失败'))
  } finally {
    loading.value = false
  }
}

function search(): void {
  pageNo.value = 1
  void load()
}

function resetFilters(): void {
  filters.taskNo = null
  filters.taskType = null
  filters.status = null
  filters.scopeId = null
  filters.creatorUserId = null
  search()
}

/** 发布配置名称,筛选下拉未加载或历史数据时回退为主键展示。 */
function scopeLabel(scopeId: number | null): string {
  if (scopeId === null) return '通用'
  const option = configOptions.value.find((item) => item.deploymentConfigId === scopeId)
  return option ? option.configName : `发布配置 #${scopeId}`
}

/** 详情:跳转到独立详情页,而非打开抽屉。 */
function openDetail(task: ScheduledTask): void {
  void router.push({ name: 'scheduled-task-detail', params: { id: task.id } })
}

/** 新建任务:跳转到独立表单页,业务配置与执行时间都在该页完成。 */
function openCreate(): void {
  void router.push({ name: 'scheduled-task-create' })
}

/** 修改待排队任务:跳转到表单页编辑模式,仅可调整执行时间与说明。 */
function openEdit(task: ScheduledTask): void {
  void router.push({ name: 'scheduled-task-edit', params: { id: task.id } })
}

/** 列表直接切换启用状态：先更新本地行，失败时回滚并提示。 */
async function toggleEnabled(task: ScheduledTask, enabled: boolean): Promise<void> {
  if (togglingId.value !== null) return
  togglingId.value = task.id
  const previous = task.enabled
  task.enabled = enabled
  try {
    const updated = await setScheduledTaskEnabled(task.id, enabled)
    const index = records.value.findIndex((item) => item.id === task.id)
    if (index >= 0) records.value[index] = updated
    ElMessage.success(enabled ? '任务已启用' : '任务已停用')
  } catch (error) {
    task.enabled = previous
    ElMessage.error(getRequestErrorMessage(error, '切换启用状态失败'))
  } finally {
    togglingId.value = null
  }
}

/** 手动立即执行一次,执行异步进行,刷新列表由轮询承接。 */
async function runOnce(task: ScheduledTask): Promise<void> {
  if (actingId.value !== null) return
  actingId.value = task.id
  try {
    await runScheduledTaskOnce(task.id)
    ElMessage.success('已开始执行，请稍后查看执行日志')
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '手动执行失败'))
  } finally {
    actingId.value = null
  }
}

/** 手动重试失败任务。 */
async function retryTask(task: ScheduledTask): Promise<void> {
  if (actingId.value !== null) return
  actingId.value = task.id
  try {
    await retryScheduledTask(task.id)
    ElMessage.success('已重新排队,将在下一个扫描周期执行')
    await load(true)
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '重试定时任务失败'))
  } finally {
    actingId.value = null
  }
}

/** 调度状态标签样式。 */
function statusTagType(status: string): 'success' | 'warning' | 'danger' | 'info' | 'primary' {
  if (status === '成功') return 'success'
  if (status === '失败') return 'danger'
  if (status === '执行中') return 'primary'
  if (status === '待排队') return 'warning'
  return 'info'
}

/** 业务状态标签样式,与发布列表语义一致。 */
function bizTagType(label: string | null): 'success' | 'warning' | 'danger' | 'info' | 'primary' {
  if (!label) return 'info'
  if (label === '成功') return 'success'
  if (label === '失败') return 'danger'
  if (label === '执行中') return 'primary'
  if (label === '待执行') return 'warning'
  return 'info'
}

onMounted(async () => {
  await load()
  try {
    const [userPage, options] = await Promise.all([fetchUsers(1, 100), fetchReleaseConfigOptions()])
    users.value = userPage.records
    configOptions.value = options
  } catch {
    // 下拉数据加载失败不影响任务列表本身
  }
  pollTimer = window.setInterval(() => {
    void load(true)
  }, POLL_INTERVAL)
})

onBeforeUnmount(() => {
  if (pollTimer) window.clearInterval(pollTimer)
})

/** 从独立表单页或详情页返回时静默刷新，保证新建/修改结果立即体现在列表。 */
let activatedOnce = false
onActivated(() => {
  if (!activatedOnce) {
    activatedOnce = true
    return
  }
  void load(true)
})
</script>

<template>
  <main class="scheduler-workspace">
    <header class="workspace-header">
      <div class="header-copy">
        <h1>定时任务</h1>
        <p>按发布配置与时间表达式管理周期任务。定时发布到点自动生成发布申请，定时删除按保留份数清理历史记录。</p>
      </div>
      <div class="header-actions">
        <el-button :icon="Refresh" @click="load()">刷新</el-button>
        <el-button type="primary" :icon="Plus" @click="openCreate()">新建任务</el-button>
      </div>
    </header>
    <section v-loading="loading" class="workspace-panel">
      <div class="filters">
        <el-input
          v-model="filters.taskNo"
          class="filter-item"
          clearable
          placeholder="任务编号"
          @keyup.enter="search"
        />
        <el-select v-model="filters.taskType" class="filter-item" clearable placeholder="全部类型">
          <el-option v-for="option in TYPE_OPTIONS" :key="option.value" :label="option.label" :value="option.value" />
        </el-select>
        <el-select v-model="filters.scopeId" class="filter-item" clearable filterable placeholder="全部发布配置">
          <el-option
            v-for="option in configOptions"
            :key="option.deploymentConfigId"
            :label="option.configName"
            :value="option.deploymentConfigId"
          />
        </el-select>
        <el-select v-model="filters.status" class="filter-item" clearable placeholder="全部调度状态">
          <el-option v-for="status in STATUS_OPTIONS" :key="status" :label="status" :value="status" />
        </el-select>
        <el-select v-model="filters.creatorUserId" class="filter-item" clearable placeholder="全部创建人">
          <el-option v-for="user in users" :key="user.id" :label="user.displayName" :value="user.id" />
        </el-select>
        <div class="filter-actions">
          <el-button type="primary" :icon="Search" @click="search">查询</el-button>
          <el-button :icon="Refresh" @click="resetFilters">重置</el-button>
        </div>
      </div>

      <el-table :data="records" empty-text="暂无定时任务,可点击右上角创建" class="task-table">
        <el-table-column prop="taskNo" label="任务编号" width="150" />
        <el-table-column prop="title" label="任务标题" min-width="160" show-overflow-tooltip />
        <el-table-column label="启用" width="82">
          <template #default="{ row }">
            <el-switch
              :model-value="row.enabled"
              :disabled="togglingId === row.id"
              @change="(value: string | number | boolean) => toggleEnabled(row, Boolean(value))"
            />
          </template>
        </el-table-column>
        <el-table-column label="类型" width="150">
          <template #default="{ row }">
            <el-tag size="small" effect="plain">{{ row.taskTypeLabel }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="发布配置" min-width="150">
          <template #default="{ row }">
            <span class="target-title">{{ scopeLabel(row.scopeId) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="执行规则" min-width="190" show-overflow-tooltip>
          <template #default="{ row }">
            <span class="cron-text">{{ describeCron(row.cronExpression) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="下次触发" width="170">
          <template #default="{ row }">{{ formatDateTime(row.nextFireTime) }}</template>
        </el-table-column>
        <el-table-column label="调度状态" width="100">
          <template #default="{ row }">
            <el-tag size="small" :type="statusTagType(row.status)">{{ row.statusLabel }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="业务状态" width="120">
          <template #default="{ row }">
            <el-tag size="small" :type="bizTagType(row.bizStatusLabel)">{{ row.bizStatusLabel ?? '—' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="220" fixed="right">
          <template #default="{ row }">
            <div class="row-actions">
              <el-button link type="primary" @click="openDetail(row)">详情</el-button>
              <el-button
                v-if="row.status === '待排队'"
                link
                type="success"
                :loading="actingId === row.id"
                @click="runOnce(row)"
              >执行</el-button>
              <el-button v-if="row.status === '待排队'" link type="primary" @click="openEdit(row)">修改</el-button>
              <el-button
                v-if="row.status === '失败'"
                link
                type="primary"
                :loading="actingId === row.id"
                @click="retryTask(row)"
              >重试</el-button>
            </div>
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
          background
          @current-change="load(true)"
          @size-change="search"
        />
      </div>
    </section>
  </main>
</template>

<style scoped>
.scheduler-workspace {
  min-height: calc(100vh - 64px);
  padding: 24px 32px 40px;
  background: #f5f7fa;
}
.workspace-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 24px;
  margin-bottom: 20px;
}
.header-copy h1 {
  margin: 0 0 8px;
  font-size: 22px;
  font-weight: 600;
  color: #172033;
}
.header-copy p {
  max-width: 820px;
  margin: 0;
  font-size: 13px;
  line-height: 1.6;
  color: #718096;
}
.header-actions {
  display: flex;
  gap: 8px;
  flex-shrink: 0;
}
.workspace-panel {
  border: 1px solid #e9edf3;
  border-radius: 12px;
  background: #fff;
  box-shadow: 0 2px 10px rgba(23, 32, 51, 0.03);
  overflow: hidden;
}
.filters {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 12px;
  padding: 16px 20px;
  border-bottom: 1px solid #edf0f5;
  background: #fcfdfe;
}
.filter-item {
  width: 170px;
}
.filter-actions {
  display: flex;
  gap: 8px;
  margin-left: auto;
}
.task-table {
  --el-table-header-bg-color: #f8fafc;
  --el-table-row-hover-bg-color: #f5f9ff;
}
.target-title {
  font-size: 13px;
  color: #172033;
}
.cron-text {
  font-size: 12px;
  color: #475569;
}
.row-actions {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}
.row-actions .el-button + .el-button {
  margin-left: 0;
}
.pagination {
  display: flex;
  justify-content: flex-end;
  padding: 16px 20px;
  border-top: 1px solid #edf0f5;
}
@media (max-width: 900px) {
  .scheduler-workspace {
    padding: 16px;
  }
  .workspace-header {
    flex-direction: column;
  }
  .filter-actions {
    margin-left: 0;
  }
}
</style>
