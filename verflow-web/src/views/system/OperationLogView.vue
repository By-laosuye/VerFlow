<script setup lang="ts">
import { Clock, DocumentCopy, Filter, Refresh, Search, View } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { onMounted, ref } from 'vue'
import { getRequestErrorMessage } from '@/api/http'
import {
  fetchOperationLogDetail,
  fetchOperationLogs,
  type OperationLog,
  type OperationLogDetail,
} from '@/api/operationLog'
import { useListQuerySync } from '@/composables/useListQuerySync'

/** 操作日志页：只读查询谁在什么时候做了什么动作，用于追责。不提供编辑与删除入口。 */

const logs = ref<OperationLog[]>([])
const loading = ref(false)
const detailLoading = ref(false)
const detailVisible = ref(false)
const detail = ref<OperationLogDetail | null>(null)
const pageNo = ref(1)
const pageSize = ref(20)
const total = ref(0)

/** 时间范围快捷选项。 */
const timeRange = ref<'today' | '7days' | '30days' | 'all' | 'custom'>('7days')
const customDates = ref<[string, string] | null>(null)
const operatorName = ref('')
const moduleFilter = ref('')
const operationTypeFilter = ref('')
const statusFilter = ref('')
const keyword = ref('')
useListQuerySync({ keyword, pageNo, pageSize }, { keyword: '', pageNo: 1, pageSize: 20 })

const moduleOptions = ['发布管理', '数据库管理', '用户管理', '配置管理', '资源管理', '任务管理', '安全认证', '系统配置']
const operationTypeOptions = [
  { value: 'CREATE', label: '新建' },
  { value: 'UPDATE', label: '修改' },
  { value: 'DELETE', label: '删除' },
  { value: 'EXECUTE', label: '执行' },
  { value: 'CANCEL', label: '取消' },
  { value: 'ROLLBACK', label: '回滚' },
  { value: 'STATUS', label: '状态变更' },
  { value: 'RESET', label: '重置' },
  { value: 'SYNC', label: '标记同步' },
  { value: 'UPLOAD', label: '上传' },
  { value: 'LOGIN', label: '登录' },
  { value: 'LOGOUT', label: '登出' },
  { value: 'SYSTEM', label: '系统自动' },
]
const statusOptions = [
  { value: 'SUCCESS', label: '成功' },
  { value: 'FAIL', label: '失败' },
]

/** 动作类型中文映射：动作描述说明「做了什么」，动作类型用于归类筛选。 */
function operationTypeLabel(value: string | null): string {
  if (!value) return '-'
  return operationTypeOptions.find(item => item.value === value)?.label ?? value
}

/** 目标类型中文映射：说明「操作的是哪类对象」，配合目标 ID/名称定位具体记录。 */
const targetTypeLabels: Record<string, string> = {
  Application: '应用',
  BuildConfig: '构建配置',
  BuildTask: '打包任务',
  DatabaseConfig: '数据库配置',
  DbScript: '数据库脚本',
  DeploymentConfig: '发布配置',
  Environment: '环境',
  GitCredential: 'Git 凭证',
  Host: '主机',
  HostGroup: '主机分组',
  ReleaseApplication: '发布申请',
  ReleasePackage: '发布包',
  SysUser: '系统用户',
  SystemConfig: '系统配置',
}

/** 未知类型原样显示，避免新增类型后详情出现空白。 */
function targetTypeLabel(value: string | null): string {
  if (!value) return '-'
  return targetTypeLabels[value] ?? value
}

/** 把 yyyy-MM-ddTHH:mm:ss 转为可读时间。 */
function formatTime(value: string | null): string {
  if (!value) return '-'
  return value.replace('T', ' ').slice(0, 19)
}

/** 根据快捷选项计算 startTime / endTime。 */
function resolveTimeRange(): { startTime?: string; endTime?: string } {
  const now = new Date()
  const pad = (n: number): string => String(n).padStart(2, '0')
  const fmt = (d: Date): string =>
    `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`
  const dateFmt = (d: Date): string =>
    `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
  if (timeRange.value === 'custom') {
    if (!customDates.value) return {}
    return { startTime: customDates.value[0], endTime: customDates.value[1] }
  }
  if (timeRange.value === 'all') return {}
  const end = fmt(now)
  if (timeRange.value === 'today') return { startTime: dateFmt(now), endTime: end }
  const days = timeRange.value === '7days' ? 7 : 30
  const start = new Date(now)
  start.setDate(start.getDate() - days)
  return { startTime: dateFmt(start), endTime: end }
}

/** 加载日志列表。 */
async function loadLogs(): Promise<void> {
  loading.value = true
  try {
    const range = resolveTimeRange()
    const result = await fetchOperationLogs({
      ...range,
      operatorName: operatorName.value.trim() || undefined,
      module: moduleFilter.value || undefined,
      operationType: operationTypeFilter.value || undefined,
      status: statusFilter.value || undefined,
      keyword: keyword.value.trim() || undefined,
      pageNo: pageNo.value,
      pageSize: pageSize.value,
    })
    logs.value = result.records
    total.value = result.total
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '操作日志加载失败'))
  } finally {
    loading.value = false
  }
}

/** 应用筛选后回到第一页。 */
function applyFilter(): void {
  pageNo.value = 1
  void loadLogs()
}

/** 重置全部筛选条件。 */
function resetFilter(): void {
  timeRange.value = '7days'
  customDates.value = null
  operatorName.value = ''
  moduleFilter.value = ''
  operationTypeFilter.value = ''
  statusFilter.value = ''
  keyword.value = ''
  applyFilter()
}

/** 打开详情弹框。 */
async function openDetail(id: number): Promise<void> {
  detailVisible.value = true
  detailLoading.value = true
  detail.value = null
  try {
    detail.value = await fetchOperationLogDetail(id)
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '日志详情加载失败'))
  } finally {
    detailLoading.value = false
  }
}

/** 动作结果的标签颜色。 */
function statusTagType(status: string): 'success' | 'danger' {
  return status === 'SUCCESS' ? 'success' : 'danger'
}

/** 复制操作摘要：优先用 Clipboard API，非安全上下文回退到 execCommand。 */
async function copyDetail(): Promise<void> {
  const text = formatDetail(detail.value?.detail ?? null)
  try {
    if (navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(text)
    } else {
      const textarea = document.createElement('textarea')
      textarea.value = text
      textarea.style.position = 'fixed'
      textarea.style.opacity = '0'
      document.body.appendChild(textarea)
      textarea.select()
      const copied = document.execCommand('copy')
      document.body.removeChild(textarea)
      if (!copied) throw new Error('execCommand copy failed')
    }
    ElMessage.success('操作摘要已复制')
  } catch {
    ElMessage.error('复制失败，请手动选择文本复制')
  }
}

/**
 * 格式化操作摘要：后端存的是压缩 JSON，展开缩进便于阅读；
 * 文件上传摘要、截断文本或占位提示并非合法 JSON，解析失败时原样返回。
 */
function formatDetail(value: string | null): string {
  if (!value) return '（无摘要）'
  try {
    return JSON.stringify(JSON.parse(value), null, 2)
  } catch {
    return value
  }
}

/** HTML 转义，摘要内容来自请求参数，渲染前必须先转义防止注入。 */
function escapeHtml(text: string): string {
  return text.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;').replace(/'/g, '&#39;')
}

/** JSON 词法单元：字符串键/值、布尔与 null、数字。 */
const JSON_TOKEN_PATTERN = /("(?:\\.|[^"\\])*")(\s*:)?|\b(true|false|null)\b|(-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?)/g

/**
 * 摘要语法高亮：先按词法单元切分，每段文本都经过 HTML 转义后再着色。
 * 非 JSON 文本（占位提示、截断文本）转义后原样返回，不引入任何可执行标记。
 */
function highlightDetail(value: string | null): string {
  const text = formatDetail(value)
  if (!text.startsWith('{') && !text.startsWith('[')) return escapeHtml(text)
  let html = ''
  let lastIndex = 0
  for (const match of text.matchAll(JSON_TOKEN_PATTERN)) {
    const index = match.index ?? 0
    html += escapeHtml(text.slice(lastIndex, index))
    if (match[1]) {
      // 带冒号的是键，否则是字符串值
      const cls = match[2] ? 'json-key' : 'json-string'
      html += `<span class="${cls}">${escapeHtml(match[1])}</span>`
      if (match[2]) html += escapeHtml(match[2])
    } else if (match[3]) {
      html += `<span class="json-literal">${escapeHtml(match[3])}</span>`
    } else if (match[4]) {
      html += `<span class="json-number">${escapeHtml(match[4])}</span>`
    }
    lastIndex = index + match[0].length
  }
  html += escapeHtml(text.slice(lastIndex))
  return html
}

onMounted(() => {
  void loadLogs()
})
</script>

<template>
  <main class="operation-log-page">
    <header class="page-header">
      <div>
        <h1>操作日志</h1>
        <p>查询用户与系统自动动作产生的操作流水，用于行为追溯</p>
      </div>
    </header>

    <section class="filter-panel">
      <div class="filter-row">
        <div class="filter-row-label"><el-icon><Clock /></el-icon><span>时间范围</span></div>
        <el-radio-group v-model="timeRange" class="time-tabs" @change="applyFilter">
          <el-radio-button value="today">今天</el-radio-button>
          <el-radio-button value="7days">近 7 天</el-radio-button>
          <el-radio-button value="30days">近 30 天</el-radio-button>
          <el-radio-button value="all">全部</el-radio-button>
          <el-radio-button value="custom">自定义</el-radio-button>
        </el-radio-group>
        <el-date-picker
          v-if="timeRange === 'custom'"
          v-model="customDates"
          type="datetimerange"
          range-separator="至"
          start-placeholder="开始时间"
          end-placeholder="结束时间"
          value-format="YYYY-MM-DD HH:mm:ss"
          class="date-picker"
          @change="applyFilter"
        />
      </div>
      <div class="filter-row filter-row-fields">
        <div class="filter-row-label"><el-icon><Filter /></el-icon><span>筛选条件</span></div>
        <div class="filter-fields">
          <el-input v-model="operatorName" clearable placeholder="搜索操作人" maxlength="64" @keyup.enter="applyFilter" @clear="applyFilter">
            <template #prefix><el-icon><Search /></el-icon></template>
          </el-input>
          <el-select v-model="moduleFilter" clearable placeholder="业务模块" @change="applyFilter">
            <el-option v-for="item in moduleOptions" :key="item" :label="item" :value="item" />
          </el-select>
          <el-select v-model="operationTypeFilter" clearable placeholder="动作类型" @change="applyFilter">
            <el-option v-for="item in operationTypeOptions" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
          <el-select v-model="statusFilter" clearable placeholder="操作结果" @change="applyFilter">
            <el-option v-for="item in statusOptions" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
          <el-input v-model="keyword" clearable placeholder="搜索动作或目标名称" maxlength="64" @keyup.enter="applyFilter" @clear="applyFilter">
            <template #prefix><el-icon><Search /></el-icon></template>
          </el-input>
        </div>
        <div class="filter-actions">
          <el-button type="primary" @click="applyFilter">查询</el-button>
          <el-tooltip content="重置并刷新列表" placement="top">
            <el-button :icon="Refresh" circle aria-label="重置并刷新列表" @click="resetFilter" />
          </el-tooltip>
        </div>
      </div>
    </section>

    <section class="table-wrap">
      <el-table v-loading="loading" :data="logs" empty-text="暂无操作日志" class="log-table">
        <el-table-column prop="module" label="模块" width="110" />
        <el-table-column label="动作" min-width="180">
          <template #default="{ row }">
            <span>{{ row.operationDesc }}</span>
            <div v-if="row.targetName" class="target-name">{{ row.targetName }}</div>
          </template>
        </el-table-column>
        <el-table-column label="操作人" width="120">
          <template #default="{ row }">
            <span :class="{ 'system-operator': row.operatorUserId === 0 }">{{ row.operatorName }}</span>
          </template>
        </el-table-column>
        <el-table-column label="耗时" width="100">
          <template #default="{ row }">{{ row.durationMs == null ? '-' : row.durationMs + ' ms' }}</template>
        </el-table-column>
        <el-table-column label="结果" width="90">
          <template #default="{ row }">
            <el-tag :type="statusTagType(row.status)" size="small">{{ row.status === 'SUCCESS' ? '成功' : '失败' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="来源 IP" width="130">
          <template #default="{ row }">{{ row.ip || '-' }}</template>
        </el-table-column>
        <el-table-column label="操作时间" width="170">
          <template #default="{ row }">{{ formatTime(row.operationTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="90" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" :icon="View" @click="openDetail(row.id)">详情</el-button>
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
          @change="loadLogs"
        />
      </div>
    </section>

    <el-dialog v-model="detailVisible" title="操作日志详情" width="min(1000px, 92vw)" class="log-detail-dialog" destroy-on-close>
      <div v-loading="detailLoading" class="detail-body">
        <template v-if="detail">
          <!-- 概要：一眼看清动作、结果与操作人 -->
          <div class="detail-hero">
            <div class="hero-title">
              <el-tag :type="statusTagType(detail.status)" size="large" effect="dark">
                {{ detail.status === 'SUCCESS' ? '成功' : '失败' }}
              </el-tag>
              <span class="hero-desc">{{ detail.operationDesc }}</span>
            </div>
            <div class="hero-meta">
              <span>{{ detail.operatorName }}（ID: {{ detail.operatorUserId }}）</span>
              <span class="meta-divider">·</span>
              <span>{{ formatTime(detail.operationTime) }}</span>
            </div>
          </div>

          <!-- 执行信息 -->
          <div class="detail-section-title">执行信息</div>
          <el-descriptions :column="2" border class="detail-desc">
            <el-descriptions-item label="业务模块">{{ detail.module }}</el-descriptions-item>
            <el-descriptions-item label="动作类型">
              <el-tooltip :content="detail.operationType" placement="top" :disabled="!detail.operationType">
                <span>{{ operationTypeLabel(detail.operationType) }}</span>
              </el-tooltip>
            </el-descriptions-item>
            <el-descriptions-item label="操作对象">
              <el-tooltip :content="detail.targetType || '未记录'" placement="top" :disabled="!detail.targetType">
                <span>{{ targetTypeLabel(detail.targetType) }}</span>
              </el-tooltip>
            </el-descriptions-item>
            <el-descriptions-item label="对象 ID">{{ detail.targetId || '-' }}</el-descriptions-item>
            <el-descriptions-item label="目标名称" :span="2">{{ detail.targetName || '-' }}</el-descriptions-item>
            <el-descriptions-item label="耗时">{{ detail.durationMs == null ? '-' : detail.durationMs + ' ms' }}</el-descriptions-item>
            <el-descriptions-item label="来源 IP">{{ detail.ip || '-' }}</el-descriptions-item>
          </el-descriptions>

          <!-- 请求信息 -->
          <div class="detail-section-title">请求信息</div>
          <el-descriptions :column="2" border class="detail-desc">
            <el-descriptions-item label="请求方法">{{ detail.requestMethod || '-' }}</el-descriptions-item>
            <el-descriptions-item label="TraceId">{{ detail.traceId || '-' }}</el-descriptions-item>
            <el-descriptions-item label="请求路径" :span="2">{{ detail.requestUri || '-' }}</el-descriptions-item>
          </el-descriptions>

          <!-- 失败原因仅失败时展示 -->
          <template v-if="detail.errorMessage">
            <div class="detail-section-title">失败原因</div>
            <div class="detail-error">{{ detail.errorMessage }}</div>
          </template>

          <!-- 操作摘要 -->
          <div class="detail-section-title">操作摘要</div>
          <div class="detail-json-wrap">
            <el-button :icon="DocumentCopy" size="small" class="copy-detail-btn" @click="copyDetail">复制</el-button>
            <pre class="detail-json"><code v-html="highlightDetail(detail.detail)" /></pre>
          </div>
        </template>
        <el-empty v-else-if="!detailLoading" description="无详情数据" />
      </div>
      <template #footer>
        <el-button type="primary" @click="detailVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </main>
</template>

<style scoped>
.operation-log-page { min-height: calc(100vh - 64px); padding: 30px 34px 34px; }
.page-header, .pagination { display: flex; align-items: center; }
.page-header { justify-content: space-between; margin-bottom: 22px; }
.page-header h1 { margin: 0; color: #172033; font-size: 26px; }
.page-header p { margin: 9px 0 0; color: #718096; font-size: 14px; }

/* 筛选面板：带浅色底与分组标签，两行结构与表格视觉分离。 */
.filter-panel {
  padding: 18px 20px;
  margin-bottom: 20px;
  border: 1px solid #e5eaf2;
  border-radius: 10px;
  background: #f8fafc;
}
.filter-row { display: flex; align-items: center; flex-wrap: wrap; gap: 12px; }
.filter-row + .filter-row { margin-top: 14px; padding-top: 14px; border-top: 1px dashed #e2e8f0; }
.filter-row-label {
  display: flex;
  align-items: center;
  gap: 6px;
  flex: 0 0 78px;
  color: #475569;
  font-size: 13px;
  font-weight: 600;
}
.filter-row-label .el-icon { color: #94a3b8; font-size: 15px; }
.time-tabs :deep(.el-radio-button__inner) { padding: 8px 15px; font-size: 13px; }
.filter-fields { display: flex; align-items: center; flex-wrap: wrap; gap: 10px; flex: 1; }
.filter-fields :deep(.el-input) { width: 200px; }
.filter-fields :deep(.el-select) { width: 150px; }
.filter-actions { display: flex; align-items: center; gap: 10px; }
.date-picker { width: 340px; }
.table-wrap { overflow: hidden; border: 1px solid #e5eaf2; border-radius: 8px; background: #fff; }
.log-table :deep(.el-table__cell) { padding: 12px 0; }
.pagination { justify-content: flex-end; padding: 18px; }
.target-name { margin-top: 2px; color: #94a3b8; font-size: 12px; }
.system-operator { color: #2563eb; font-weight: 500; }

/* 详情弹框：概要卡片 + 分区信息，配色按「蓝-青-深色代码」分层，避免通篇灰白。 */
.detail-body { min-height: 200px; }
.detail-hero {
  padding: 18px 20px;
  border: 1px solid #dbeafe;
  border-left: 4px solid #3b82f6;
  border-radius: 8px;
  background: linear-gradient(100deg, #eff6ff 0%, #f8fbff 60%, #ffffff 100%);
}
.hero-title { display: flex; align-items: center; gap: 12px; }
.hero-desc { color: #1e3a8a; font-size: 18px; font-weight: 600; }
.hero-meta { margin-top: 10px; color: #64748b; font-size: 13px; }
.meta-divider { margin: 0 8px; color: #cbd5e1; }
.detail-section-title {
  display: flex;
  align-items: center;
  margin: 22px 0 10px;
  padding-left: 10px;
  border-left: 3px solid #38bdf8;
  color: #0f172a;
  font-size: 14px;
  font-weight: 600;
}
.detail-json-wrap { position: relative; }
.copy-detail-btn {
  position: absolute;
  top: 10px;
  right: 12px;
  z-index: 1;
  height: 26px;
  padding: 0 9px;
  border: 1px solid rgba(148, 163, 184, 0.3);
  color: #94a3b8;
  background: rgba(30, 41, 59, 0.8);
}
.copy-detail-btn:hover,
.copy-detail-btn:focus {
  border-color: rgba(148, 163, 184, 0.6);
  color: #e2e8f0;
  background: rgba(51, 65, 85, 0.95);
}
.detail-desc { margin-bottom: 0; }
.detail-error {
  padding: 12px 14px;
  border: 1px solid #fecaca;
  border-radius: 6px;
  background: #fef2f2;
  color: #dc2626;
  font-size: 13px;
  line-height: 1.6;
}
/* 摘要用深色代码风格，与上方浅色信息区形成层次；词法单元分色提升可读性。 */
.detail-json {
  max-height: 420px;
  margin: 0;
  padding: 16px 18px;
  overflow: auto;
  border: 1px solid #1e293b;
  border-radius: 8px;
  background: #0f172a;
  color: #e2e8f0;
  font-family: 'SFMono-Regular', Consolas, 'Liberation Mono', Menlo, monospace;
  font-size: 12px;
  line-height: 1.75;
  white-space: pre;
  word-break: normal;
}
.detail-json :deep(.json-key) { color: #7dd3fc; }
.detail-json :deep(.json-string) { color: #86efac; }
.detail-json :deep(.json-number) { color: #fbbf24; }
.detail-json :deep(.json-literal) { color: #f0abfc; }
/* 摘要超长时显示细滚动条，避免遮挡内容。 */
.detail-json::-webkit-scrollbar { width: 8px; height: 8px; }
.detail-json::-webkit-scrollbar-thumb { border-radius: 4px; background: #475569; }
.detail-json::-webkit-scrollbar-thumb:hover { background: #64748b; }
.detail-json::-webkit-scrollbar-track { border-radius: 4px; background: #1e293b; }
@media (max-width: 760px) {
  .operation-log-page { padding: 20px 16px; }
  .filter-row-label { flex-basis: 100%; }
  .filter-fields :deep(.el-input), .filter-fields :deep(.el-select) { width: 100%; }
  .date-picker { width: 100%; }
}
</style>
