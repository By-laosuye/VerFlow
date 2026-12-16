<script setup lang="ts">
import { onActivated, onMounted, reactive, ref, toRef } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Delete, Document, Plus, Refresh, Search } from '@element-plus/icons-vue'
import { getRequestErrorMessage } from '@/api/http'
import { fetchApplications } from '@/api/application'
import type { Application } from '@/api/application'
import { fetchEnvironments } from '@/api/environment'
import type { Environment } from '@/api/environment'
import {
  deleteReleaseApplication,
  deleteReleaseApplications,
  executeReleaseApplication,
  fetchReleaseApplications,
  retryReleaseApplication,
  rollbackReleaseApplication,
} from '@/api/release'
import type { ReleaseApplication, ReleaseBatchDeleteResult } from '@/api/release'
import { formatDateTime, formatFileSize, shortVersion } from '@/utils/format'
import ReleaseConfirmDialog from './ReleaseConfirmDialog.vue'
import ReleaseBatchDeleteDialog from './ReleaseBatchDeleteDialog.vue'
import ReleaseLogDrawer from './ReleaseLogDrawer.vue'
import { useListQuerySync } from '@/composables/useListQuerySync'

/**
 * 发布申请列表页,提供筛选、分页、新建入口、编辑、一键执行、日志回看与删除。
 * 编辑复用新建表单页并回显原申请快照;执行前二次确认发布包与目标主机,
 * 执行后跳转到独立进度页查看步骤、主机状态与日志;删除会同时清理相关产物。
 *
 * @author laosuye
 */
const router = useRouter()
const route = useRoute()

/** 状态筛选选项,与后端统一任务状态保持一致。 */
const STATUS_OPTIONS = ['待排队', '执行中', '成功', '失败', '已取消', '超时']

/** 列表加载状态。 */
const loading = ref(false)
/** 当前正在发起执行的申请主键,用于按钮防重复点击。 */
const executingId = ref<number | null>(null)
/** 当前正在删除的申请主键,用于按钮防重复点击。 */
const deletingId = ref<number | null>(null)
/** 表格勾选的申请,批量删除的唯一目标来源。 */
const selectedRecords = ref<ReleaseApplication[]>([])
/** 批量删除进行中状态,用于按钮 loading 并阻止重复提交。 */
const batchDeleting = ref(false)
/** 批量删除确认弹窗可见状态。 */
const batchDeleteVisible = ref(false)
/** 弹窗中展示的待删除记录快照,打开时固定,避免弹窗期间勾选变化影响清单。 */
const batchDeleteTargets = ref<ReleaseApplication[]>([])
/** 表格实例,删除后用于清空勾选,避免残留已删除行。 */
const tableRef = ref<{ clearSelection: () => void } | null>(null)
/** 日志抽屉可见状态。 */
const logVisible = ref(false)
/** 当前查看日志的发布申请。 */
const logRecord = ref<ReleaseApplication | null>(null)
/** 发布前确认弹窗可见状态。 */
const confirmVisible = ref(false)
/** 当前等待确认发布的申请。 */
const confirmRecord = ref<ReleaseApplication | null>(null)
/** 当前页数据。 */
const records = ref<ReleaseApplication[]>([])
/** 数据总条数。 */
const total = ref(0)
/** 当前页码。 */
const pageNo = ref(1)
/** 每页数量。 */
const pageSize = ref(10)
/** 可选应用。 */
const applications = ref<Application[]>([])
/** 可选环境。 */
const environments = ref<Environment[]>([])
/** 筛选条件。 */
const filters = reactive<{ applicationId: number | null; environmentId: number | null; status: string | null }>({
  applicationId: null,
  environmentId: null,
  status: null,
})
useListQuerySync(
  {
    pageNo,
    pageSize,
    status: toRef(filters, 'status'),
    applicationId: toRef(filters, 'applicationId'),
    environmentId: toRef(filters, 'environmentId'),
  },
  { pageNo: 1, pageSize: 10, status: null, applicationId: null, environmentId: null },
)

onMounted(async () => {
  // 看板版本矩阵跳转时带 applicationId/environmentId,进入列表直接按该部署组合筛选。
  const appId = Number(route.query.applicationId)
  if (Number.isFinite(appId) && appId > 0) filters.applicationId = appId
  const envId = Number(route.query.environmentId)
  if (Number.isFinite(envId) && envId > 0) filters.environmentId = envId
  await Promise.all([loadOptions(), loadApplications()])
})

/**
 * 页面被 keep-alive 缓存，切回标签不会重新执行 onMounted，
 * 导致新建或执行中的申请在列表里看不到；首次激活由 onMounted 负责，之后每次激活都重新拉取。
 */
let activatedOnce = false
onActivated(() => {
  if (!activatedOnce) {
    activatedOnce = true
    return
  }
  void loadApplications()
})

/** 加载筛选用的应用与环境下拉数据。 */
async function loadOptions(): Promise<void> {
  try {
    const [applicationPage, environmentPage] = await Promise.all([
      fetchApplications('', 1, 100),
      fetchEnvironments('', 1, 100),
    ])
    applications.value = applicationPage.records
    environments.value = environmentPage.records
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '加载筛选条件失败'))
  }
}

/** 按当前筛选条件加载发布申请列表。 */
async function loadApplications(): Promise<void> {
  loading.value = true
  try {
    const page = await fetchReleaseApplications(
      filters.applicationId ?? undefined,
      filters.environmentId ?? undefined,
      filters.status ?? undefined,
      pageNo.value,
      pageSize.value,
    )
    records.value = page.records
    total.value = page.total
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '加载发布申请失败'))
  } finally {
    loading.value = false
  }
}

/** 查询时回到第一页。 */
function search(): void {
  pageNo.value = 1
  void loadApplications()
}

/** 重置筛选条件并重新查询。 */
function resetFilters(): void {
  filters.applicationId = null
  filters.environmentId = null
  filters.status = null
  search()
}

/** 跳转到新建发布申请页面。 */
function goCreate(): void {
  void router.push({ name: 'release-application-create' })
}

/** 打开发布前确认弹窗：展示申请快照，确认后才真正发起执行。 */
function openConfirm(record: ReleaseApplication): void {
  if (executingId.value !== null) return
  confirmRecord.value = record
  confirmVisible.value = true
}

/** 跳转到发布申请编辑页:复用新建表单,按申请 ID 回显全部快照。 */
function goEdit(record: ReleaseApplication): void {
  void router.push({ name: 'release-application-edit', params: { id: record.id } })
}

/** 确认弹窗点击"开始发布"后真正发起执行并跳转进度页。 */
async function execute(): Promise<void> {
  const record = confirmRecord.value
  if (!record || executingId.value !== null) return
  executingId.value = record.id
  confirmVisible.value = false
  try {
    await executeReleaseApplication(record.id)
    ElMessage.success('已发起发布，正在跳转执行进度')
    void router.push({ name: 'release-application-execution', params: { id: record.id } })
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '发起发布执行失败'))
    await loadApplications()
  } finally {
    executingId.value = null
    confirmRecord.value = null
  }
}

/** 打开执行进度页，终态也可用于查看日志和失败原因。 */
function viewExecution(record: ReleaseApplication): void {
  void router.push({ name: 'release-application-execution', params: { id: record.id } })
}

/** 当前正在回滚的申请主键,用于按钮防重复点击。 */
const rollingBackId = ref<number | null>(null)

/**
 * 回滚到该版本:重新部署该记录使用的发布包。
 * 后端会生成一条新的发布记录并沿用历史快照,这里随后发起执行并跳转进度页。
 */
async function rollback(record: ReleaseApplication): Promise<void> {
  if (rollingBackId.value !== null) return
  try {
    await ElMessageBox.confirm(
      `将把 ${record.versionNo} 使用的发布包重新部署到 ${record.environmentName} 环境的 ${formatHostScope(record)}。\n`
        + '回滚会执行一次完整发布流程：先备份当前版本，再替换文件、重启并做健康检查。',
      `确认回滚至 ${record.versionNo}`,
      { type: 'warning', confirmButtonText: '开始回滚', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  rollingBackId.value = record.id
  let created: ReleaseApplication | null = null
  try {
    created = await rollbackReleaseApplication(record.id)
    await executeReleaseApplication(created.id)
    ElMessage.success(`已发起回滚，新版本 ${created.versionNo}`)
    void router.push({ name: 'release-application-execution', params: { id: created.id } })
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '回滚失败'))
    // 回滚记录已生成但执行未发起时同样跳转,便于在执行页手动重试
    if (created) void router.push({ name: 'release-application-execution', params: { id: created.id } })
    else await loadApplications()
  } finally {
    rollingBackId.value = null
  }
}

/** 当前正在重试的申请主键,用于按钮防重复点击。 */
const retryingId = ref<number | null>(null)

/**
 * 重试失败或超时的发布:后端按原快照生成一条新的待执行记录,发布包能复用就直接复用,
 * 仅打包阶段失败无包时才重新拉代码构建。随后发起执行并跳转进度页。
 */
async function retry(record: ReleaseApplication): Promise<void> {
  if (retryingId.value !== null) return
  try {
    await ElMessageBox.confirm(
      `将按 ${record.versionNo} 的原配置、发布包与 ${formatHostScope(record)} 重新发起一次发布，生成一条新的版本记录。\n`
        + '本次是一次完整的重新部署：即使上次部分主机已成功，也会重新备份、替换并重启。原失败记录保持不变。',
      `确认重试 ${record.versionNo}`,
      { type: 'warning', confirmButtonText: '开始重试', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  retryingId.value = record.id
  let created: ReleaseApplication | null = null
  try {
    created = await retryReleaseApplication(record.id)
    await executeReleaseApplication(created.id)
    ElMessage.success(`已发起重试，新版本 ${created.versionNo}`)
    void router.push({ name: 'release-application-execution', params: { id: created.id } })
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '重试发布失败'))
    // 重试记录已生成但执行未发起时同样跳转,便于在执行页手动发起
    if (created) void router.push({ name: 'release-application-execution', params: { id: created.id } })
    else await loadApplications()
  } finally {
    retryingId.value = null
  }
}

/** 打开日志详情抽屉，成功、失败、取消后都可以回看当时的完整日志。 */
function openLog(record: ReleaseApplication): void {
  logRecord.value = record
  logVisible.value = true
}

/** 删除发布记录，确认后清理执行日志、上传包与在线打包任务及其制品。 */
async function remove(record: ReleaseApplication): Promise<void> {
  if (deletingId.value !== null) return
  try {
    await ElMessageBox.confirm(
      `删除后将同时清理该记录的执行日志、上传的发布包，以及在线打包产生的构建任务与制品文件，且不可恢复。\n`
        + `版本：${record.versionNo}，发布包：${formatPackageName(record)}。是否继续？`,
      '确认删除发布记录',
      {
        type: 'warning',
        confirmButtonText: '确认删除',
        cancelButtonText: '取消',
        customClass: 'release-delete-confirm',
      },
    )
  } catch {
    return
  }
  deletingId.value = record.id
  try {
    await deleteReleaseApplication(record.id)
    ElMessage.success('发布记录及其产物已删除')
    if (logRecord.value?.id === record.id) logVisible.value = false
    if (records.value.length === 1 && pageNo.value > 1) pageNo.value -= 1
    await loadApplications()
    // 单条删除同样要清掉勾选,否则批量按钮会把已删除的行留在计数里
    clearSelection()
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '删除发布记录失败'))
  } finally {
    deletingId.value = null
  }
}

/** 表格勾选变化时同步批量删除的目标集合。 */
function onSelectionChange(rows: ReleaseApplication[]): void {
  selectedRecords.value = rows
}

/** 执行中的记录禁止勾选:后端同样会拒绝,提前禁选可避免批量结果里出现必然失败项。 */
function selectable(row: ReleaseApplication): boolean {
  return row.status !== '执行中'
}

/** 清空表格勾选,删除后调用,避免残留已不存在的行。 */
function clearSelection(): void {
  selectedRecords.value = []
  tableRef.value?.clearSelection()
}

/**
 * 打开批量删除确认弹窗。
 * 把勾选结果复制成快照,弹窗打开期间即使表格数据刷新,清单也不会变。
 */
function openBatchDelete(): void {
  if (batchDeleting.value || selectedRecords.value.length === 0) return
  batchDeleteTargets.value = [...selectedRecords.value]
  batchDeleteVisible.value = true
}

/**
 * 批量删除勾选的发布记录。
 * 单条失败不影响其余记录,后端会逐条返回原因,这里按汇总结果给出可读提示,
 * 用户只看失败项单独重试即可。
 */
async function confirmBatchDelete(): Promise<void> {
  if (batchDeleting.value || batchDeleteTargets.value.length === 0) return
  const targets = [...batchDeleteTargets.value]
  batchDeleting.value = true
  try {
    const result = await deleteReleaseApplications(targets.map((item) => item.id))
    if (result.failedCount === 0) {
      ElMessage.success(`已删除 ${result.successCount} 条发布记录及其产物`)
    } else {
      ElMessage.warning(describeBatchDeleteResult(result))
    }
    // 日志抽屉正显示被删除的记录时同步关闭,避免继续请求已删除记录
    if (logRecord.value && targets.some((item) => item.id === logRecord.value?.id)) logVisible.value = false
    batchDeleteVisible.value = false
    clearSelection()
    await reloadAfterBatchDelete(targets.length)
    // 清单清空放到关闭与刷新之后,避免弹窗关闭动画期间闪现空列表
    batchDeleteTargets.value = []
  } catch (error) {
    // 整批请求失败(网络或服务异常)时保留弹窗,用户可直接重试
    ElMessage.error(getRequestErrorMessage(error, '批量删除发布记录失败'))
  } finally {
    batchDeleting.value = false
  }
}

/** 批量删除结果提示文案:失败项最多列出两条,其余折叠为数量,避免消息过长。 */
function describeBatchDeleteResult(result: ReleaseBatchDeleteResult): string {
  const failed = result.items.filter((item) => !item.success)
  const detail = failed
    .slice(0, 2)
    .map((item) => `${item.versionNo ?? `#${item.id}`}：${item.message}`)
    .join('；')
  const rest = failed.length > 2 ? `；等 ${failed.length} 项` : ''
  return `成功 ${result.successCount} 条，失败 ${result.failedCount} 条。${detail}${rest}`
}

/** 批量删除后刷新列表:当前页被删空时回退一页,避免停留在空白页。 */
async function reloadAfterBatchDelete(deletedCount: number): Promise<void> {
  if (deletedCount >= records.value.length && pageNo.value > 1) pageNo.value -= 1
  await loadApplications()
}

/** 发布范围摘要展示文案。 */
function formatHostScope(record: ReleaseApplication): string {
  if (record.hostCount === 1 && record.hosts.length === 1) return record.hosts[0].hostAddress
  if (record.hostCount > 1) return `${record.hostCount} 台主机`
  return '-'
}

/** 发布包名称展示,在线打包来源在建包前只保存分支快照。 */
function formatPackageName(record: ReleaseApplication): string {
  if (record.packageName) return record.packageName
  return record.packageSourceType === 'ONLINE_BUILD' ? '在线打包(待构建)' : '-'
}

/**
 * 发布包补充信息,展示来源类型与文件大小。
 * 在线打包来源的分支与提交快照信息更细,由模板单独渲染并支持悬停查看提交说明。
 */
function formatPackageMeta(record: ReleaseApplication): string {
  // 回滚不重新打包,沿用目标版本那份受控文件,直接说明来源比"历史包"更清楚
  if (record.taskType === 'ROLLBACK') {
    return `沿用 ${shortVersion(record.rollbackFromVersion, record.versionNo)} 的包 · ${formatFileSize(record.packageSize)}`
  }
  return `${record.packageSourceLabel} · ${formatFileSize(record.packageSize)}`
}

/** 状态标签样式。 */
function statusTagType(status: string): 'success' | 'warning' | 'danger' | 'info' | 'primary' {
  if (status === '成功') return 'success'
  if (status === '失败') return 'danger'
  if (status === '执行中') return 'primary'
  if (status === '待排队') return 'warning'
  return 'info'
}
</script>

<template>
  <main class="release-workspace">
    <header class="workspace-header">
      <div>
        <h1>发布申请</h1>
        <p>每次发布可上传新包或复用历史包,选择配置后确认执行范围与节奏。</p>
      </div>
      <div class="header-actions">
        <el-button type="primary" :icon="Plus" @click="goCreate">新建发布</el-button>
      </div>
    </header>
    <section v-loading="loading" class="workspace-panel">
      <div class="filters">
        <el-select v-model="filters.applicationId" class="filter-item" clearable placeholder="全部应用">
          <el-option
            v-for="application in applications"
            :key="application.id"
            :label="application.applicationName"
            :value="application.id"
          />
        </el-select>
        <el-select v-model="filters.environmentId" class="filter-item" clearable placeholder="全部环境">
          <el-option
            v-for="environment in environments"
            :key="environment.id"
            :label="environment.environmentName"
            :value="environment.id"
          />
        </el-select>
        <el-select v-model="filters.status" class="filter-item" clearable placeholder="全部状态">
          <el-option v-for="status in STATUS_OPTIONS" :key="status" :label="status" :value="status" />
        </el-select>
        <el-button type="primary" :icon="Search" @click="search">查询</el-button>
        <el-button :icon="Refresh" @click="resetFilters">重置</el-button>
        <!-- 批量删除常驻显示并置右,勾选后才可用,避免按钮随勾选忽隐忽现造成布局跳动 -->
        <el-button
          class="batch-delete"
          type="danger"
          plain
          :icon="Delete"
          :loading="batchDeleting"
          :disabled="selectedRecords.length === 0"
          @click="openBatchDelete"
        >批量删除{{ selectedRecords.length > 0 ? `(${selectedRecords.length})` : '' }}</el-button>
      </div>
      <el-table
        ref="tableRef"
        :data="records"
        empty-text="暂无发布申请,点击右上角新建发布创建第一条申请"
        @selection-change="onSelectionChange"
      >
        <el-table-column type="selection" width="44" :selectable="selectable" />
        <el-table-column label="版本" width="120">
          <template #default="{ row }">
            <span class="version-no">{{ row.versionNo }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="deploymentConfigName" label="发布配置" min-width="160" />
        <el-table-column prop="applicationName" label="应用" min-width="140" />
        <el-table-column prop="environmentName" label="环境" width="110" />
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag size="small" :type="statusTagType(row.status)">{{ row.statusLabel }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="发布范围" min-width="180">
          <template #default="{ row }">
            <el-tooltip v-if="row.hostCount > 1" placement="top">
              <template #content>
                <div v-for="host in row.hosts" :key="host.hostId">
                  {{ host.hostName }} {{ host.hostAddress }}:{{ host.sshPort }}
                </div>
              </template>
              <span class="host-summary">{{ formatHostScope(row) }}</span>
            </el-tooltip>
            <span v-else>{{ formatHostScope(row) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="发布包" min-width="240">
          <template #default="{ row }">
            <div class="package-cell">
              <span class="package-name">{{ formatPackageName(row) }}</span>
              <!-- 在线打包来源:分支做成蓝色小标签,提交说明与提交号收进悬停浮层,避免长哈希挤占列宽 -->
              <div v-if="row.packageSourceType === 'ONLINE_BUILD'" class="package-git">
                <el-tooltip
                  v-if="row.branchName"
                  placement="top"
                  popper-class="package-commit-tooltip"
                  :show-after="150"
                >
                  <template #content>
                    <p class="commit-tip-title">{{ row.commitMessage || '暂无提交说明' }}</p>
                    <p v-if="row.commitId" class="commit-tip-meta">提交 {{ row.commitId.slice(0, 12) }}</p>
                    <p v-if="row.commitAuthor || row.commitTime" class="commit-tip-meta">
                      <span v-if="row.commitAuthor">提交人 {{ row.commitAuthor }}</span>
                      <span v-if="row.commitTime">{{ formatDateTime(row.commitTime) }}</span>
                    </p>
                  </template>
                  <span class="package-branch">分支 {{ row.branchName }}</span>
                </el-tooltip>
                <span v-else class="package-meta">{{ row.packageSourceLabel }}</span>
              </div>
              <span v-else class="package-meta">{{ formatPackageMeta(row) }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="description" label="发布说明" min-width="200" show-overflow-tooltip />
        <el-table-column prop="operatorName" label="操作人" width="100" show-overflow-tooltip />
        <el-table-column label="操作" width="260" fixed="right">
          <template #default="{ row }">
            <el-button
              v-if="row.status === '待排队'"
              link
              type="primary"
              @click="goEdit(row)"
            >编辑</el-button>
            <el-button
              v-if="row.status === '待排队'"
              link
              type="primary"
              :loading="executingId === row.id"
              @click="openConfirm(row)"
            >执行</el-button>
            <el-button v-else link type="primary" @click="viewExecution(row)">查看</el-button>
            <el-button v-if="row.hasLog" link type="primary" :icon="Document" @click="openLog(row)">日志</el-button>
            <!-- 每条成功记录都是一个可以回去的版本:回滚到本记录就是新建一条用本记录包的发布 -->
            <el-button
              v-if="row.status === '成功'"
              link
              type="warning"
              :loading="rollingBackId === row.id"
              @click="rollback(row)"
            >回滚</el-button>
            <!-- 失败或超时记录可按原快照重新发起,原记录保留不改,便于追溯失败现场 -->
            <el-button
              v-if="row.status === '失败' || row.status === '超时'"
              link
              type="warning"
              :loading="retryingId === row.id"
              @click="retry(row)"
            >重试</el-button>
            <el-button
              link
              type="danger"
              :icon="Delete"
              :loading="deletingId === row.id"
              :disabled="row.status === '执行中'"
              @click="remove(row)"
            >删除</el-button>
          </template>
        </el-table-column>
        <el-table-column label="创建时间" width="170">
          <template #default="{ row }">{{ formatDateTime(row.createTime) }}</template>
        </el-table-column>
      </el-table>
      <div class="pagination">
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

    <ReleaseConfirmDialog
      v-model="confirmVisible"
      :record="confirmRecord"
      :loading="executingId !== null"
      @confirm="execute"
      @cancel="confirmRecord = null"
    />

    <ReleaseBatchDeleteDialog
      v-model="batchDeleteVisible"
      :records="batchDeleteTargets"
      :loading="batchDeleting"
      @confirm="confirmBatchDelete"
    />

    <ReleaseLogDrawer v-model="logVisible" :record="logRecord" />
  </main>
</template>

<style scoped>
.release-workspace { min-height: calc(100vh - 64px); padding: 32px 36px 44px; } .workspace-header { display: flex; align-items: flex-start; justify-content: space-between; gap: 24px; margin-bottom: 20px; } .workspace-header h1 { margin: 0 0 6px; font-size: 22px; font-weight: 600; color: #172033; } .workspace-header p { margin: 0; font-size: 13px; color: #718096; } .workspace-panel { border: 1px solid #e5eaf2; border-radius: 12px; background: #fff; overflow: hidden; } .filters { display: flex; flex-wrap: wrap; align-items: center; gap: 12px; padding: 16px 20px; border-bottom: 1px solid #edf0f5; } .filter-item { width: 160px; } .batch-delete { margin-left: auto; } .host-summary { color: #2563eb; cursor: default; } .package-cell { display: grid; gap: 2px; } .package-name { font-size: 13px; color: #172033; word-break: break-all; } .package-git { display: flex; flex-wrap: wrap; align-items: center; gap: 4px; } .package-branch { display: inline-block; max-width: 100%; padding: 0 6px; border-radius: 4px; background: #eff6ff; color: #2563eb; font-size: 11px; line-height: 18px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; cursor: help; transition: background 0.15s; } .package-branch:hover { background: #dbeafe; } .package-meta { font-size: 12px; color: #718096; } .version-no { font-size: 13px; color: #172033; } .pagination { display: flex; justify-content: flex-end; padding: 16px 20px; border-top: 1px solid #edf0f5; }
.header-actions { display: flex; align-items: center; gap: 10px; }
@media (max-width: 900px) { .release-workspace { padding: 20px 16px 28px; } .workspace-header { flex-direction: column; } .filter-item { width: 100%; } }
</style>

<style>
/* 分支提交提示浮层渲染在 body 下,只能用全局样式约束宽度与多行排版。 */
.package-commit-tooltip { max-width: 320px; line-height: 1.6; }
.package-commit-tooltip .commit-tip-title { margin: 0; font-size: 12px; font-weight: 600; word-break: break-word; }
.package-commit-tooltip .commit-tip-meta { display: flex; flex-wrap: wrap; gap: 0 10px; margin: 4px 0 0; font-size: 12px; opacity: 0.8; }
</style>
