<script setup lang="ts">
/**
 * 定时任务详情页。以独立页面展示任务信息、执行日志与执行结果三段,
 * 调度状态与业务状态并列;执行日志覆盖每次触发的对象、结果、失败原因与耗时。
 * 未完成任务自动静默刷新,终态任务提供重试与删除记录操作,不提供取消入口。
 *
 * @author laosuye
 */
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowLeft, Delete, Document, Refresh, Timer, VideoPlay } from '@element-plus/icons-vue'
import {
  deleteScheduledTask,
  describeCron,
  fetchScheduledTask,
  fetchScheduledTaskLogs,
  parseDeleteResult,
  parsePublishResult,
  retryScheduledTask,
  runScheduledTaskOnce,
  type ScheduledTask,
  type ScheduledTaskLog,
} from '@/api/scheduledTask'
import { getRequestErrorMessage } from '@/api/http'
import { formatDateTime } from '@/utils/format'
import { useBreadcrumbBack } from '@/composables/useBreadcrumbBack'

/** 未终态任务的静默刷新间隔,不弹全局遮罩。 */
const REFRESH_INTERVAL = 10_000

const route = useRoute()
const router = useRouter()
const { goBack } = useBreadcrumbBack()

/**
 * 任务主键在组件挂载时固定,不随路由参数实时变化。
 * 否则手动执行后跳转到发布执行页(如 /release-applications/37/execution)时,
 * 延时刷新会误用新路由参数 id=37 去请求定时任务详情,弹出"定时任务不存在"。
 */
const taskId = ref(Number(route.params.id))

/** 同一详情页内切换到另一个任务(组件复用)时,同步 id 并重新加载。 */
watch(
  () => route.params.id,
  (val) => {
    if (route.name !== 'scheduled-task-detail') return
    const id = Number(val)
    if (id && id !== taskId.value) {
      taskId.value = id
      refreshAll()
    }
  },
)

const loading = ref(false)
const acting = ref(false)
const task = ref<ScheduledTask | null>(null)
const logs = ref<ScheduledTaskLog[]>([])
const logTotal = ref(0)
const logPageNo = ref(1)
const logPageSize = ref(5)
let refreshTimer: number | undefined
let manualRefreshTimer: number | undefined

function stopRefresh(): void {
  if (refreshTimer) window.clearInterval(refreshTimer)
  refreshTimer = undefined
  if (manualRefreshTimer) window.clearTimeout(manualRefreshTimer)
  manualRefreshTimer = undefined
}

/** 未终态任务自动刷新,让用户无需手动刷新即可看到结果收敛。 */
function startRefresh(): void {
  stopRefresh()
  const status = task.value?.status
  if (status !== '待排队' && status !== '执行中') return
  refreshTimer = window.setInterval(() => {
    void loadTask(true)
  }, REFRESH_INTERVAL)
}

async function loadTask(silent = false): Promise<void> {
  if (!taskId.value) return
  if (!silent) loading.value = true
  try {
    task.value = await fetchScheduledTask(taskId.value, silent)
    startRefresh()
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '加载定时任务详情失败'))
  } finally {
    loading.value = false
  }
}

/** 分页加载执行日志,轮询刷新时跳过全局遮罩。 */
async function loadLogs(silent = false): Promise<void> {
  if (!taskId.value) return
  try {
    const page = await fetchScheduledTaskLogs(taskId.value, logPageNo.value, logPageSize.value, silent)
    logs.value = page.records
    logTotal.value = page.total
  } catch (error) {
    // 日志属于附加信息,加载失败不打断任务详情
    if (!silent) ElMessage.error(getRequestErrorMessage(error, '加载执行日志失败'))
  }
}

function refreshAll(): void {
  void loadTask()
  void loadLogs(true)
}

onMounted(() => {
  refreshAll()
})
onBeforeUnmount(stopRefresh)

/** 状态标签样式,与任务列表保持同一套语义。 */
function statusTagType(status: string): 'success' | 'warning' | 'danger' | 'info' | 'primary' {
  if (status === '成功') return 'success'
  if (status === '失败') return 'danger'
  if (status === '执行中') return 'primary'
  if (status === '待排队') return 'warning'
  return 'info'
}

/** 业务状态标签样式,与发布列表保持一致。 */
function bizTagType(label: string | null): 'success' | 'warning' | 'danger' | 'info' | 'primary' {
  if (!label) return 'info'
  if (label === '成功') return 'success'
  if (label === '失败') return 'danger'
  if (label === '执行中') return 'primary'
  if (label === '待执行') return 'warning'
  return 'info'
}

/** 执行日志结果标签样式。 */
function logTagType(result: string): 'success' | 'warning' | 'danger' | 'info' {
  if (result === 'SUCCESS') return 'success'
  if (result === 'RETRY') return 'warning'
  if (result === 'FAILED' || result === 'UNREGISTERED') return 'danger'
  return 'info'
}

function isTerminal(value: ScheduledTask | null): boolean {
  return value?.status === '成功' || value?.status === '失败'
    || value?.status === '已取消' || value?.status === '超时'
}

/** 耗时以毫秒存储,超过 1 秒时同时展示秒数便于阅读。 */
function durationLabel(durationMs: number): string {
  if (durationMs < 1000) return `${durationMs} ms`
  return `${(durationMs / 1000).toFixed(1)} s`
}

/** 手动立即执行一次。执行异步进行,提示用户后延时刷新日志与状态。 */
async function runOnce(): Promise<void> {
  const current = task.value
  if (!current || acting.value) return
  acting.value = true
  const currentTaskId = current.id
  try {
    await runScheduledTaskOnce(currentTaskId)
    ElMessage.success('已开始执行，请稍后查看执行日志')
    // 派发是异步的，延时刷新让用户尽快看到新日志与最新状态。
    // 仅当仍停留在本任务详情页时刷新：用户可能点"查看发布进度"跳到
    // /release-applications/:id/execution，此时路由参数已变成发布申请 id，
    // 若继续刷新会用错误 id 请求定时任务详情并弹出"不存在"。
    manualRefreshTimer = window.setTimeout(() => {
      manualRefreshTimer = undefined
      if (route.name !== 'scheduled-task-detail' || Number(route.params.id) !== currentTaskId) return
      void loadTask(true)
      void loadLogs(true)
    }, 1200)
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '手动执行失败'))
  } finally {
    acting.value = false
  }
}

/** 重试失败任务。定时删除任务的失败项由后端按 pendingIds 只处理未完成记录。 */
async function retryTask(): Promise<void> {
  const current = task.value
  if (!current || acting.value) return
  acting.value = true
  try {
    await retryScheduledTask(current.id)
    ElMessage.success('已重新排队,将在下一个扫描周期执行')
    await loadTask(true)
    await loadLogs(true)
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '重试定时任务失败'))
  } finally {
    acting.value = false
  }
}

/** 删除任务记录本身,业务记录不受影响。 */
async function removeTask(): Promise<void> {
  const current = task.value
  if (!current || acting.value) return
  try {
    await ElMessageBox.confirm(`确认删除任务记录 ${current.taskNo}？不会删除业务记录。`, '删除定时任务记录', {
      type: 'warning',
    })
  } catch {
    return
  }
  acting.value = true
  try {
    await deleteScheduledTask(current.id)
    ElMessage.success('定时任务记录已删除')
    await router.replace({ name: 'scheduled-task-management' })
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '删除定时任务记录失败'))
  } finally {
    acting.value = false
  }
}

/** 定时发布任务跳转到本次内部生成的发布执行页。 */
function goReleaseExecution(id: number): void {
  void router.push({ name: 'release-application-execution', params: { id } })
}

/** 从结构化结果中取发布申请主键并跳转,缺失时给出提示。 */
function openInternalRelease(): void {
  const id = parsePublishResult(task.value?.resultJson ?? null)?.releaseApplicationId
  if (id) goReleaseExecution(id)
  else ElMessage.warning('本次触发尚未关联发布申请')
}
</script>

<template>
  <main v-loading="loading" class="detail-page">
    <header class="detail-header">
      <div class="header-left">
        <el-button class="back-button" :icon="ArrowLeft" text @click="goBack">返回列表</el-button>
        <div class="header-title">
          <h1>{{ task?.title || '定时任务详情' }}</h1>
          <div class="header-meta">
            <code class="task-no">{{ task?.taskNo ?? '—' }}</code>
            <el-tag v-if="task" size="small" effect="plain">{{ task.taskTypeLabel }}</el-tag>
            <el-tag v-if="task" size="small" :type="statusTagType(task.status)">{{ task.statusLabel }}</el-tag>
            <el-tag v-if="task" size="small" :type="bizTagType(task.bizStatusLabel)">{{ task.bizStatusLabel ?? '业务—' }}</el-tag>
          </div>
        </div>
      </div>
      <div class="header-actions">
        <el-button :icon="Refresh" :disabled="!task || acting" @click="refreshAll">刷新</el-button>
        <el-button
          v-if="task?.status === '待排队'"
          type="primary"
          :icon="VideoPlay"
          :loading="acting"
          @click="runOnce"
        >立即执行</el-button>
        <el-button
          v-if="task?.status === '失败'"
          type="primary"
          :icon="Timer"
          :loading="acting"
          @click="retryTask"
        >重试失败项</el-button>
        <el-button
          v-if="isTerminal(task)"
          type="danger"
          plain
          :icon="Delete"
          :loading="acting"
          @click="removeTask"
        >删除记录</el-button>
      </div>
    </header>

    <div v-if="task" class="detail-grid-layout">
      <section class="detail-card">
        <div class="card-title">
          <span class="card-icon"><el-icon><Document /></el-icon></span>
          <h2>任务信息</h2>
        </div>
        <div class="info-grid">
          <div class="info-item"><span>任务编号</span><strong>{{ task.taskNo }}</strong></div>
          <div class="info-item"><span>任务类型</span><strong>{{ task.taskTypeLabel }}</strong></div>
          <div class="info-item"><span>任务标题</span><strong>{{ task.title }}</strong></div>
          <div class="info-item"><span>创建人</span><strong>{{ task.creatorName ?? '—' }}</strong></div>
          <div class="info-item"><span>调度状态</span><el-tag size="small" :type="statusTagType(task.status)">{{ task.statusLabel }}</el-tag></div>
          <div class="info-item"><span>业务状态</span><el-tag size="small" :type="bizTagType(task.bizStatusLabel)">{{ task.bizStatusLabel ?? '—' }}</el-tag></div>
          <div class="info-item"><span>执行规则</span><strong class="cron-text">{{ describeCron(task.cronExpression) }}</strong></div>
          <div class="info-item"><span>下次触发</span><strong>{{ formatDateTime(task.nextFireTime) }}</strong></div>
          <div class="info-item"><span>上次触发</span><strong>{{ formatDateTime(task.lastFireTime) }}</strong></div>
        </div>
        <p v-if="task.remark" class="detail-remark">备注：{{ task.remark }}</p>
      </section>

      <section class="detail-card">
        <div class="card-title card-title-with-action">
          <span class="card-icon"><el-icon><Document /></el-icon></span>
          <h2>执行日志</h2>
          <el-button link type="primary" :icon="Refresh" @click="loadLogs(true)">刷新日志</el-button>
        </div>
        <el-table :data="logs" size="small" border empty-text="暂无执行日志">
          <el-table-column label="结果" width="96">
            <template #default="{ row }">
              <el-tag size="small" :type="logTagType(row.result)">{{ row.resultLabel }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="触发时间" width="170">
            <template #default="{ row }">{{ formatDateTime(row.triggerTime) }}</template>
          </el-table-column>
          <el-table-column label="执行对象" min-width="180" show-overflow-tooltip>
            <template #default="{ row }">{{ row.targetSummary ?? '—' }}</template>
          </el-table-column>
          <el-table-column label="失败/跳过原因" min-width="200" show-overflow-tooltip>
            <template #default="{ row }">{{ row.failureReason ?? '—' }}</template>
          </el-table-column>
          <el-table-column label="耗时" width="96">
            <template #default="{ row }">{{ durationLabel(row.durationMs ?? 0) }}</template>
          </el-table-column>
        </el-table>
        <div v-if="logTotal > logPageSize" class="log-pagination">
          <el-pagination
            v-model:current-page="logPageNo"
            :page-size="logPageSize"
            :total="logTotal"
            layout="prev, pager, next"
            small
            background
            @current-change="loadLogs(true)"
          />
        </div>
      </section>

      <section class="detail-card">
        <div class="card-title">
          <span class="card-icon"><el-icon><Document /></el-icon></span>
          <h2>执行结果</h2>
        </div>
        <el-alert
          v-if="task.lastError"
          :title="task.lastError"
          :type="task.status === '失败' ? 'error' : 'warning'"
          :closable="false"
          show-icon
          class="result-alert"
        />
        <div v-if="task.taskType === 'RELEASE_PUBLISH'" class="result-block">
          <template v-if="parsePublishResult(task.resultJson)">
            <p class="result-summary">
              内部发布申请 #{{ parsePublishResult(task.resultJson)?.releaseApplicationId ?? '—' }}
              <span v-if="parsePublishResult(task.resultJson)?.versionNo">（{{ parsePublishResult(task.resultJson)?.versionNo }}）</span>
              ，目标主机 {{ parsePublishResult(task.resultJson)?.hostCount ?? 0 }} 台
            </p>
            <el-button
              v-if="parsePublishResult(task.resultJson)?.releaseApplicationId"
              link
              type="primary"
              @click="openInternalRelease"
            >查看发布进度</el-button>
          </template>
          <p v-else class="muted">任务首次触发后，内部生成的发布申请会显示在这里。</p>
        </div>
        <div v-else-if="task.taskType === 'RELEASE_DELETE'" class="result-block">
          <template v-if="parseDeleteResult(task.resultJson)">
            <p class="result-summary">
              触发时共 {{ parseDeleteResult(task.resultJson)?.current ?? 0 }} 份，
              保留 {{ parseDeleteResult(task.resultJson)?.keepCount ?? 0 }} 份，
              本次删除 {{ parseDeleteResult(task.resultJson)?.deleteCount ?? 0 }} 份，
              成功 {{ parseDeleteResult(task.resultJson)?.successCount ?? 0 }} 份
            </p>
            <el-table :data="parseDeleteResult(task.resultJson)?.items ?? []" size="small" border>
              <el-table-column prop="versionNo" label="版本号" min-width="140">
                <template #default="{ row }">{{ row.versionNo ?? `#${row.id}` }}</template>
              </el-table-column>
              <el-table-column label="结果" width="90">
                <template #default="{ row }">
                  <el-tag size="small" :type="row.success ? 'success' : 'danger'">{{ row.success ? '成功' : '失败' }}</el-tag>
                </template>
              </el-table-column>
              <el-table-column prop="message" label="说明" min-width="200" show-overflow-tooltip />
            </el-table>
            <p
              v-if="(parseDeleteResult(task.resultJson)?.pendingIds.length ?? 0) > 0"
              class="pending-hint"
            >待重试记录：{{ (parseDeleteResult(task.resultJson)?.pendingIds ?? []).join('、') }}</p>
          </template>
          <p v-else class="muted">任务执行完成后，删除结果会按条显示在这里。</p>
        </div>
        <p v-else class="muted">暂无结构化执行结果。</p>
      </section>
    </div>

    <el-empty v-else-if="!loading" description="未加载到任务详情" class="detail-empty" />
  </main>
</template>

<style scoped>
.detail-page {
  min-height: calc(100vh - 64px);
  padding: 24px 32px 40px;
  background: #f5f7fa;
}
.detail-header {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 20px;
  margin-bottom: 20px;
}
.header-left {
  display: flex;
  flex-direction: column;
  gap: 10px;
  min-width: 0;
}
.back-button {
  align-self: flex-start;
  margin-left: -12px;
  padding: 4px 8px;
  font-size: 13px;
}
.header-title h1 {
  margin: 0 0 10px;
  font-size: 22px;
  font-weight: 600;
  color: #172033;
  word-break: break-all;
}
.header-meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}
.task-no {
  padding: 3px 8px;
  border-radius: 6px;
  background: #edf2f7;
  font-size: 12px;
  color: #475569;
}
.header-actions {
  display: flex;
  gap: 8px;
  flex-shrink: 0;
}
.detail-grid-layout {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 16px;
  max-width: 1180px;
}
.detail-card {
  padding: 20px 24px 24px;
  border: 1px solid #e9edf3;
  border-radius: 12px;
  background: #fff;
  box-shadow: 0 2px 10px rgba(23, 32, 51, 0.03);
}
.card-title {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 18px;
  padding-bottom: 12px;
  border-bottom: 1px solid #edf0f5;
}
.card-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 26px;
  height: 26px;
  border-radius: 7px;
  background: #eef4ff;
  color: #409eff;
  font-size: 15px;
}
.card-title h2 {
  margin: 0;
  font-size: 15px;
  font-weight: 600;
  color: #172033;
}
.card-title-with-action .el-button {
  margin-left: auto;
}
.info-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 16px 24px;
}
.info-item {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 0;
  font-size: 13px;
}
.info-item > span {
  flex: 0 0 84px;
  color: #94a3b8;
}
.info-item > strong {
  min-width: 0;
  overflow: hidden;
  color: #172033;
  font-weight: 500;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.cron-text {
  font-size: 12px;
  color: #475569;
}
.detail-remark {
  margin: 18px 0 0;
  padding: 12px 14px;
  border-radius: 8px;
  background: #f8fafc;
  font-size: 13px;
  line-height: 1.6;
  color: #64748b;
}
.log-pagination {
  display: flex;
  justify-content: flex-end;
  margin-top: 14px;
}
.result-alert {
  margin-bottom: 16px;
}
.result-block p {
  margin: 0 0 12px;
  font-size: 13px;
  color: #334155;
}
.result-summary {
  font-weight: 500;
}
.muted {
  color: #94a3b8 !important;
}
.pending-hint {
  margin-top: 12px !important;
  color: #e6a23c !important;
}
.detail-empty {
  margin-top: 60px;
}
@media (max-width: 768px) {
  .detail-page {
    padding: 16px;
  }
  .detail-header {
    flex-direction: column;
    align-items: stretch;
  }
  .header-actions {
    flex-wrap: wrap;
  }
  .info-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
