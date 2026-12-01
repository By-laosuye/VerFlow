<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  Box,
  Promotion,
  Refresh,
  Tickets,
  Timer,
  WarningFilled,
} from '@element-plus/icons-vue'
import { fetchDashboardOverview } from '@/api/dashboard'
import type {
  DashboardApplicationGroup,
  DashboardApplicationVersion,
  DashboardRecentTask,
  DashboardTrendDay,
} from '@/api/dashboard'
import { getRequestErrorMessage } from '@/api/http'

const router = useRouter()

/** 看板聚合数据,首次加载成功前为空。 */
const overview = ref<Awaited<ReturnType<typeof fetchDashboardOverview>> | null>(null)
/** 是否正在加载,仅首次加载展示局部遮罩,轮询与翻页保持静默。 */
const loading = ref(false)
/** 当前展示的失败筛选:全部任务或仅异常。 */
const taskFilter = ref<'all' | 'failed'>('all')
/** 任务表格页码与每页条数。 */
const pageNo = ref(1)
const pageSize = ref(10)
/** 符合当前筛选条件的任务总数。 */
const taskTotal = ref(0)
/** 轮询定时器句柄。 */
let refreshTimer: number | undefined

/** 六个核心指标卡配置,颜色语义与状态一致。 */
const metricCards = computed(() => {
  const metrics = overview.value?.metrics
  return [
    { key: 'build', label: '今日打包', value: metrics?.todayBuildCount ?? 0, icon: Box, tone: 'blue', hint: '今日创建的打包任务' },
    { key: 'release', label: '今日发布', value: metrics?.todayReleaseCount ?? 0, icon: Promotion, tone: 'green', hint: '今日创建的发布申请' },
    { key: 'running', label: '执行中', value: metrics?.runningTaskCount ?? 0, icon: Timer, tone: 'indigo', hint: '打包与发布任务合计' },
    { key: 'pending', label: '待排队', value: metrics?.pendingTaskCount ?? 0, icon: Tickets, tone: 'amber', hint: '等待执行的任务合计' },
    { key: 'failed', label: '今日失败', value: metrics?.todayFailedCount ?? 0, icon: WarningFilled, tone: 'rose', hint: '失败或超时任务,含零值检查' },
    { key: 'host', label: '启用主机', value: metrics?.enabledHostCount ?? 0, icon: Box, tone: 'cyan', hint: '当前纳管并启用的主机' },
  ]
})

/** 当前页任务,失败原因与回滚来源已随行返回,无需额外的失败面板。 */
const visibleTasks = computed<DashboardRecentTask[]>(() => overview.value?.tasks ?? [])

/** 应用维度版本矩阵:按应用分组,组内为实际部署过的环境及其最近成功版本。 */
const applications = computed<DashboardApplicationGroup[]>(() => {
  const groups = new Map<number, DashboardApplicationGroup>()
  for (const row of overview.value?.applications ?? []) {
    let group = groups.get(row.applicationId)
    if (!group) {
      group = {
        applicationId: row.applicationId,
        applicationName: row.applicationName,
        environments: [],
      }
      groups.set(row.applicationId, group)
    }
    group.environments.push(row)
  }
  return [...groups.values()]
})

/** 近 7 天打包与发布数量。 */
const trendDays = computed<DashboardTrendDay[]>(() => overview.value?.trend.days ?? [])

/** 柱状图纵轴上限,至少为 1 避免空数据时除零。 */
const trendMax = computed(() => Math.max(1, ...trendDays.value.flatMap((day) => [day.buildCount, day.releaseCount])))

/** 近 7 天发布成功率,分母为零时为空。 */
const successRate = computed(() => overview.value?.trend.successRate ?? null)

/** 成功率分母,用于说明样本量。 */
const finishedReleaseCount = computed(() => overview.value?.trend.finishedReleaseCount ?? 0)

/** 加载看板数据;silent=true 时不展示局部遮罩,用于轮询与翻页。 */
async function loadOverview(silent = false): Promise<void> {
  if (!silent) loading.value = true
  try {
    const data = await fetchDashboardOverview({
      pageNo: pageNo.value,
      pageSize: pageSize.value,
      onlyFailed: taskFilter.value === 'failed',
    }, silent)
    overview.value = data
    taskTotal.value = data.taskTotal
    // 服务端可能把越界页码收敛到末页,同步回来避免分页高亮与实际数据错位。
    if (data.pageNo !== pageNo.value) pageNo.value = data.pageNo
  } catch (error) {
    if (!silent) ElMessage.error(getRequestErrorMessage(error, '加载看板数据失败'))
  } finally {
    if (!silent) loading.value = false
  }
}

/** 点击刷新按钮,展示局部遮罩。 */
function refresh(): void {
  void loadOverview(false)
}

/** 切换全部/仅异常时回到第一页。 */
function changeFilter(): void {
  pageNo.value = 1
  void loadOverview(false)
}

/** 翻页保持静默,避免每次点击都闪遮罩。 */
function changePage(page: number): void {
  pageNo.value = page
  void loadOverview(true)
}

/** 改变每页条数后回到第一页。 */
function changePageSize(size: number): void {
  pageSize.value = size
  pageNo.value = 1
  void loadOverview(true)
}

/** 按任务类型跳转到对应详情页,打包任务落在构建配置页的打包记录。 */
function openTask(task: DashboardRecentTask): void {
  if (task.taskType === 'BUILD') {
    void router.push({ path: '/build-configs' })
    return
  }
  void router.push({ name: 'release-application-execution', params: { id: String(task.refId) } })
}

/** 点击版本格子进入该应用在该环境的发布记录。 */
function openApplicationVersion(item: DashboardApplicationVersion): void {
  void router.push({
    name: 'release-application-management',
    query: {
      applicationId: String(item.applicationId),
      environmentId: String(item.environmentId),
    },
  })
}

/** el-tag 颜色映射,与系统其他页面状态展示保持一致。 */
function tagType(status: string): 'success' | 'danger' | 'warning' | 'info' | 'primary' {
  if (status === '成功') return 'success'
  if (status === '失败') return 'danger'
  if (status === '超时') return 'warning'
  if (status === '执行中') return 'primary'
  return 'info'
}

/** 任务类型中文标签。 */
function taskTypeLabel(type: string): string {
  if (type === 'BUILD') return '打包'
  if (type === 'ROLLBACK') return '回滚'
  return '发布'
}

/** 取本地日期 yyyy-MM-dd,不能用 toISOString(UTC),否则凌晨会误判跨日。 */
function localDate(): string {
  const now = new Date()
  const month = String(now.getMonth() + 1).padStart(2, '0')
  const day = String(now.getDate()).padStart(2, '0')
  return `${now.getFullYear()}-${month}-${day}`
}

/** 同日时间只显示时分,跨日保留日期,用于版本矩阵悬浮说明。 */
function shortTime(value: string): string {
  if (!value) return '-'
  const date = value.slice(0, 10)
  const time = value.slice(11, 16)
  return date === localDate() ? time : `${date.slice(5)} ${time}`
}

/** 时间列显示完整年月日时分,便于跨天追溯。 */
function fullTime(value: string): string {
  if (!value) return '-'
  return `${value.slice(0, 10)} ${value.slice(11, 16)}`
}

/**
 * 任务说明:失败取失败原因,回滚标注来源版本,打包显示构建分支,发布显示发布内容。
 * 返回空串时表格显示占位符,避免整列只有失败行有内容的单调感。
 */
function taskRemark(row: DashboardRecentTask): { text: string; tone: string } {
  if ((row.status === '失败' || row.status === '超时') && row.failureReason) {
    return { text: row.failureReason, tone: 'failure' }
  }
  if (row.taskType === 'ROLLBACK' && row.rollbackFromVersion) {
    return { text: `回滚自 ${row.rollbackFromVersion}`, tone: 'rollback' }
  }
  if (row.taskType === 'BUILD' && row.remark) {
    return { text: `分支 ${row.remark}`, tone: 'branch' }
  }
  if (row.remark) {
    return { text: row.remark, tone: 'normal' }
  }
  return { text: '-', tone: 'muted' }
}

/** 耗时格式化,空值显示占位符。 */
function duration(seconds: number | null): string {
  if (seconds === null || seconds === undefined) return '-'
  if (seconds < 60) return `${seconds}s`
  return `${Math.floor(seconds / 60)}m ${seconds % 60}s`
}

/** 趋势横轴标签,当天显示今天,其余显示月日。 */
function trendDateLabel(statDate: string): string {
  return statDate === localDate() ? '今天' : statDate.slice(5).replace('-', '/')
}

/** 柱子高度百分比,零值保留最小高度便于看出有这一天。 */
function barHeight(count: number): string {
  return `${Math.max(2, Math.round(count / trendMax.value * 100))}%`
}

/** 柱子悬浮说明,直接给出具体次数。 */
function trendTooltip(day: DashboardTrendDay, type: 'build' | 'release'): string {
  const count = type === 'build' ? day.buildCount : day.releaseCount
  return `${day.statDate} ${type === 'build' ? '打包' : '发布'} ${count} 次`
}

/** 启动 30 秒静默轮询,页面切到后台时暂停避免无意义请求。 */
function startPolling(): void {
  refreshTimer = window.setInterval(() => {
    if (document.visibilityState === 'visible') void loadOverview(true)
  }, 30_000)
}

onMounted(() => {
  void loadOverview(false)
  startPolling()
})

onBeforeUnmount(() => {
  if (refreshTimer !== undefined) {
    window.clearInterval(refreshTimer)
    refreshTimer = undefined
  }
})
</script>

<template>
  <main class="dashboard-page">
    <header class="page-header">
      <div>
        <p class="page-eyebrow">VERFLOW OVERVIEW</p>
        <h1>首页看板</h1>
        <p class="page-description">构建、发布与任务状态概览 · 每 30 秒自动刷新,今日按服务器时间统计</p>
      </div>
      <el-button :icon="Refresh" :loading="loading" @click="refresh">刷新数据</el-button>
    </header>

    <section v-loading="loading && !overview" class="metric-grid" aria-label="任务统计">
      <article v-for="card in metricCards" :key="card.key" class="metric-card" :title="card.hint">
        <div class="metric-body">
          <p class="metric-label">{{ card.label }}</p>
          <strong class="metric-value" :class="{ 'is-alert': card.key === 'failed' && card.value > 0 }">
            {{ card.value }}
          </strong>
        </div>
        <div class="metric-icon" :class="`is-${card.tone}`">
          <el-icon :size="20"><component :is="card.icon" /></el-icon>
        </div>
      </article>
    </section>

    <section v-loading="loading" class="panel application-panel" aria-label="应用版本矩阵">
      <div class="panel-header">
        <div>
          <h2>应用版本矩阵</h2>
          <p>每个应用按已部署环境展示最近成功版本,点击标签查看该组合的发布记录</p>
        </div>
        <span class="matrix-hint">仅含启用环境</span>
      </div>
      <div v-if="applications.length" class="matrix-rows">
        <div v-for="group in applications" :key="group.applicationId" class="matrix-row">
          <div class="matrix-app" :title="group.applicationName">{{ group.applicationName }}</div>
          <div class="matrix-envs">
            <button
              v-for="item in group.environments"
              :key="item.environmentId"
              type="button"
              class="matrix-cell"
              :class="{ 'is-behind': item.behindLatest }"
              :title="`${item.environmentName} · ${item.versionNo} · ${shortTime(item.lastReleaseTime)}${item.behindLatest ? ' · 落后于该应用最新版本' : ''}`"
              @click="openApplicationVersion(item)"
            >
              <span class="matrix-env-name">{{ item.environmentName }}</span>
              <strong class="matrix-version">{{ item.versionNo }}</strong>
              <span v-if="item.behindLatest" class="matrix-behind">落后</span>
            </button>
          </div>
        </div>
      </div>
      <p v-else class="empty-hint">暂无成功发布记录</p>
    </section>

    <section v-loading="loading" class="panel trend-panel" aria-label="近七天趋势">
      <div class="panel-header">
        <div>
          <h2>近 7 天趋势</h2>
          <p>按任务创建时间统计 · 发布成功率仅计入已结束的发布</p>
        </div>
        <div class="trend-legend">
          <span><i class="legend-dot is-build"></i>打包</span>
          <span><i class="legend-dot is-release"></i>发布</span>
        </div>
      </div>
      <div class="trend-layout">
        <div class="trend-chart">
          <div v-for="day in trendDays" :key="day.statDate" class="trend-day">
            <div class="trend-bars">
              <div
                class="trend-bar is-build"
                :style="{ height: barHeight(day.buildCount) }"
                :title="trendTooltip(day, 'build')"
              ></div>
              <div
                class="trend-bar is-release"
                :style="{ height: barHeight(day.releaseCount) }"
                :title="trendTooltip(day, 'release')"
              ></div>
            </div>
            <span class="trend-label">{{ trendDateLabel(day.statDate) }}</span>
          </div>
        </div>
        <div class="trend-summary">
          <p class="trend-summary-label">发布成功率</p>
          <strong class="trend-rate">{{ successRate === null ? '-' : `${successRate}%` }}</strong>
          <div class="trend-progress">
            <div class="trend-progress-fill" :style="{ width: `${successRate ?? 0}%` }"></div>
          </div>
          <p class="trend-summary-foot">已完成 {{ finishedReleaseCount }} 次发布</p>
        </div>
      </div>
    </section>

    <section v-loading="loading" class="panel task-panel" aria-label="任务动态">
      <div class="panel-header">
        <div>
          <h2>任务动态</h2>
          <p>打包与发布按时间统一排序,点击查看详情</p>
        </div>
        <el-radio-group v-model="taskFilter" size="small" @change="changeFilter">
          <el-radio-button value="all">全部</el-radio-button>
          <el-radio-button value="failed">仅异常</el-radio-button>
        </el-radio-group>
      </div>
      <el-table :data="visibleTasks" class="task-table" empty-text="暂无任务动态" @row-click="openTask">
        <el-table-column label="类型" width="86">
          <template #default="{ row }">
            <span class="task-type" :class="`is-${row.taskType.toLowerCase()}`">{{ taskTypeLabel(row.taskType) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="任务" min-width="220">
          <template #default="{ row }">
            <div class="task-object">
              <span>{{ row.applicationName }} · {{ row.environmentName }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="标识" min-width="180">
          <template #default="{ row }"><span class="task-identifier">{{ row.identifier }}</span></template>
        </el-table-column>
        <el-table-column label="状态" width="90">
          <template #default="{ row }"><el-tag :type="tagType(row.status)" size="small" effect="light">{{ row.status }}</el-tag></template>
        </el-table-column>
        <el-table-column label="说明" min-width="220">
          <template #default="{ row }">
            <span
              class="task-remark"
              :class="`is-${taskRemark(row).tone}`"
              :title="taskRemark(row).text"
            >{{ taskRemark(row).text }}</span>
          </template>
        </el-table-column>
        <el-table-column label="时间" width="150">
          <template #default="{ row }"><span class="muted">{{ fullTime(row.createTime) }}</span></template>
        </el-table-column>
        <el-table-column label="耗时" width="90">
          <template #default="{ row }"><span class="muted">{{ duration(row.durationSeconds) }}</span></template>
        </el-table-column>
      </el-table>
      <div class="task-pagination">
        <el-pagination
          :current-page="pageNo"
          :page-size="pageSize"
          :total="taskTotal"
          :page-sizes="[10, 20, 50]"
          layout="total, sizes, prev, pager, next"
          background
          @current-change="changePage"
          @size-change="changePageSize"
        />
      </div>
    </section>
  </main>
</template>

<style scoped>
.dashboard-page { max-width: 1440px; margin: 0 auto; }
.page-header { align-items: center; }
.page-eyebrow { margin-bottom: 6px; }
.metric-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 16px; }
.metric-card { display: flex; align-items: center; justify-content: space-between; min-height: 118px; padding: 20px 22px; border: 1px solid #e9edf5; border-radius: 12px; background: #fff; transition: border-color .2s, transform .2s; }
.metric-card:hover { border-color: #c7d7f5; transform: translateY(-2px); }
.metric-label { margin: 0 0 10px; color: #718096; font-size: 13px; }
.metric-value { color: #172033; font-size: 30px; line-height: 1; font-weight: 600; }
.metric-value.is-alert { color: #e11d48; }
.metric-icon { display: grid; place-items: center; width: 46px; height: 46px; border-radius: 12px; }
.metric-icon.is-blue { background: #eff6ff; color: #2563eb; }
.metric-icon.is-green { background: #ecfdf5; color: #059669; }
.metric-icon.is-indigo { background: #eef2ff; color: #4f46e5; }
.metric-icon.is-amber { background: #fffbeb; color: #d97706; }
.metric-icon.is-rose { background: #fff1f2; color: #e11d48; }
.metric-icon.is-cyan { background: #ecfeff; color: #0891b2; }
/* 指标卡与三个面板之间保持统一的 20px 纵向节奏。 */
.metric-grid + .panel, .panel + .panel { margin-top: 20px; }
.panel { padding: 20px 22px; border: 1px solid #e9edf5; border-radius: 12px; background: #fff; }
.panel-header { display: flex; align-items: center; justify-content: space-between; gap: 16px; margin-bottom: 16px; }
.panel-header h2 { margin: 0; color: #172033; font-size: 16px; font-weight: 600; }
.panel-header p { margin: 4px 0 0; color: #94a3b8; font-size: 12px; }

.matrix-hint { color: #94a3b8; font-size: 12px; }
.matrix-rows { display: grid; gap: 10px; }
.matrix-row { display: grid; grid-template-columns: 120px minmax(0, 1fr); gap: 16px; align-items: start; padding-bottom: 10px; border-bottom: 1px solid #f1f5f9; }
.matrix-row:last-child { padding-bottom: 0; border-bottom: 0; }
.matrix-app { padding-top: 7px; color: #172033; font-size: 13px; font-weight: 500; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.matrix-envs { display: flex; flex-wrap: wrap; gap: 8px; }
.matrix-cell { display: inline-flex; align-items: center; gap: 6px; padding: 6px 10px; border: 1px solid #e9edf5; border-radius: 8px; background: #fbfcfe; cursor: pointer; color: #475569; font-family: inherit; font-size: 12px; line-height: 1.4; transition: border-color .2s, background .2s; }
.matrix-cell:hover { border-color: #c7d7f5; background: #fff; }
.matrix-cell.is-behind { border-color: #fde3a7; background: #fffbeb; color: #b45309; }
.matrix-env-name { color: #718096; }
.matrix-cell.is-behind .matrix-env-name { color: #b45309; }
.matrix-version { color: #172033; font-weight: 600; }
.matrix-cell.is-behind .matrix-version { color: #b45309; }
.matrix-behind { padding-left: 6px; border-left: 1px solid currentColor; font-size: 11px; opacity: .85; }
.empty-hint { margin: 0; color: #94a3b8; font-size: 13px; }

.trend-legend { display: flex; gap: 14px; color: #718096; font-size: 12px; }
.trend-legend span { display: inline-flex; align-items: center; gap: 6px; }
.legend-dot { width: 8px; height: 8px; border-radius: 2px; }
.legend-dot.is-build { background: #93c5fd; }
.legend-dot.is-release { background: #2563eb; }
.trend-layout { display: grid; grid-template-columns: minmax(0, 2fr) minmax(180px, 1fr); gap: 24px; }
.trend-chart { display: flex; gap: 10px; align-items: stretch; height: 132px; }
.trend-day { flex: 1; display: flex; flex-direction: column; align-items: center; gap: 8px; min-width: 0; }
.trend-bars { display: flex; align-items: flex-end; justify-content: center; gap: 3px; flex: 1; width: 100%; }
.trend-bar { width: 12px; min-height: 2px; border-radius: 3px 3px 0 0; }
.trend-bar.is-build { background: #93c5fd; }
.trend-bar.is-release { background: #2563eb; }
.trend-label { color: #94a3b8; font-size: 11px; white-space: nowrap; }
.trend-summary { display: flex; flex-direction: column; justify-content: center; padding-left: 24px; border-left: 1px solid #eef1f6; }
.trend-summary-label { margin: 0 0 6px; color: #718096; font-size: 13px; }
.trend-rate { color: #172033; font-size: 30px; line-height: 1; font-weight: 600; }
.trend-progress { height: 6px; margin-top: 12px; border-radius: 3px; background: #eef1f6; overflow: hidden; }
.trend-progress-fill { height: 100%; background: #059669; }
.trend-summary-foot { margin: 8px 0 0; color: #94a3b8; font-size: 11px; }
.task-table { --el-table-border-color: #eef1f6; }
.task-table :deep(.el-table__row) { cursor: pointer; }
.task-type { display: inline-block; padding: 2px 8px; border-radius: 5px; font-size: 12px; }
.task-type.is-build { background: #f1f5f9; color: #475569; }
.task-type.is-deploy { background: #eff6ff; color: #2563eb; }
.task-type.is-rollback { background: #fff7e6; color: #d97706; }
.task-object { display: grid; gap: 2px; color: #172033; font-size: 13px; }
.task-object small { font-size: 11px; }
.task-remark { display: block; overflow: hidden; color: #64748b; text-overflow: ellipsis; white-space: nowrap; }
.task-remark.is-failure { color: #e11d48; }
.task-remark.is-rollback { color: #d97706; }
.task-remark.is-branch { color: #2563eb; }
.task-remark.is-muted { color: #94a3b8; }
.task-identifier { color: #475569; font-size: 12px; font-family: var(--font-mono, monospace); }
.muted { color: #94a3b8; font-size: 12px; }
.task-pagination { display: flex; justify-content: flex-end; padding-top: 16px; }
@media (max-width: 1180px) {
  .metric-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
@media (max-width: 760px) {
  .dashboard-page { padding: 20px 16px; }
  .metric-grid { grid-template-columns: minmax(0, 1fr); }
  .matrix-row { grid-template-columns: minmax(0, 1fr); gap: 6px; }
  .trend-layout { grid-template-columns: minmax(0, 1fr); }
  .trend-summary { padding-top: 16px; padding-left: 0; border-top: 1px solid #eef1f6; border-left: 0; }
}
</style>
