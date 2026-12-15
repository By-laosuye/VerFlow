<script setup lang="ts">
import { Bell, Check, Delete, InfoFilled, Promotion, Refresh, Search } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { computed, onActivated, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { getRequestErrorMessage } from '@/api/http'
import {
  deleteMessage,
  fetchMessageDetail,
  fetchMessages,
  markAllMessagesRead,
  markMessageRead,
  type MessageDetail,
  type MessageListItem,
  type MessageReadStatus,
} from '@/api/message'
import { useListQuerySync } from '@/composables/useListQuerySync'
import { useMessageStore } from '@/stores/message'
import { canJumpToMessageTarget } from '@/utils/messageLink'

/**
 * 消息中心页：展示任务终态产生的站内消息。
 * 查看详情时显式调用已读接口（详情查询本身不改状态），失败类消息提供跳转按钮直达故障位置。
 *
 * @author laosuye
 */

const router = useRouter()
const messageStore = useMessageStore()

const messages = ref<MessageListItem[]>([])
const loading = ref(false)
const statusTab = ref<MessageReadStatus>('UNREAD')
const messageType = ref('')
const level = ref('')
const keyword = ref('')
const pageNo = ref(1)
const pageSize = ref(20)
const total = ref(0)

/** 详情弹框状态。 */
const detailVisible = ref(false)
const detailLoading = ref(false)
const detail = ref<MessageDetail | null>(null)

useListQuerySync(
  { keyword, pageNo, pageSize, status: statusTab },
  { keyword: '', pageNo: 1, pageSize: 20, status: 'UNREAD' },
)

/** 事件类型选项，与后端 MessageType 枚举保持一致。 */
const messageTypeOptions = [
  { value: 'RELEASE_SUCCESS', label: '发布成功' },
  { value: 'RELEASE_FAILED', label: '发布失败' },
  { value: 'RELEASE_TIMEOUT', label: '发布超时' },
  { value: 'RELEASE_CANCELLED', label: '发布已取消' },
  { value: 'BUILD_SUCCESS', label: '打包成功' },
  { value: 'BUILD_FAILED', label: '打包失败' },
  { value: 'DB_SCRIPT_FAILED', label: '数据库脚本执行失败' },
  { value: 'TASK_RECOVERED', label: '任务中断已收敛' },
  { value: 'SCHEDULE_SUCCESS', label: '定时任务成功' },
  { value: 'SCHEDULE_RETRY', label: '定时任务重试' },
  { value: 'SCHEDULE_FAILED', label: '定时任务失败' },
]

/** 等级选项。 */
const levelOptions = [
  { value: 'INFO', label: '提示' },
  { value: 'WARN', label: '警告' },
  { value: 'ERROR', label: '错误' },
]

/** 列表数据加载。 */
async function loadMessages(): Promise<void> {
  loading.value = true
  try {
    const result = await fetchMessages({
      status: statusTab.value,
      messageType: messageType.value || undefined,
      level: level.value || undefined,
      keyword: keyword.value.trim() || undefined,
      pageNo: pageNo.value,
      pageSize: pageSize.value,
    })
    messages.value = result.records
    total.value = result.total
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '消息加载失败'))
  } finally {
    loading.value = false
  }
}

/** 应用筛选后回到第一页。 */
function applyFilter(): void {
  pageNo.value = 1
  void loadMessages()
}

/** 重置全部筛选条件，保留当前分类标签。 */
function resetFilter(): void {
  messageType.value = ''
  level.value = ''
  keyword.value = ''
  applyFilter()
}

/** 消息时间格式化，后端返回 yyyy-MM-ddTHH:mm:ss。 */
function formatTime(value: string | null): string {
  if (!value) return '-'
  return value.replace('T', ' ').slice(0, 19)
}

/**
 * 错误等级的消息在行首标红。
 * 列表不再单列「等级」：8 种消息实际只用到提示与错误两档，而标题已写明成功还是失败，
 * 单列一栏等于重复；用一条红色标条比读「错误」两个字更容易在成串记录里扫出来。
 */
function rowClassName({ row }: { row: MessageListItem }): string {
  return row.level === 'ERROR' ? 'is-error-row' : ''
}

/** 摘要按行拆分后的一个「键：值」片段。 */
interface SummaryToken {
  label: string
  value: string
}

/** 值偏长的字段单独成行展示，塞进小标签会把整行撑破。 */
const BLOCK_LABELS = ['原因', '提示']
/** 编号类字段用等宽字体，便于核对主键与任务号。 */
const CODE_LABELS = ['版本', '执行编号', '打包任务']
/** 应用与环境已出现在标题里，列表摘要中不再重复展示。 */
const TITLE_LABELS = ['应用', '环境']
/** 详情里这几项已单独渲染成概要、原因与建议，不再进入信息网格。 */
const DETAIL_SKIP_LABELS = ['应用', '环境', '结果', '原因', '提示']

/**
 * 拆解消息正文为「键：值」片段。
 * 正文由 MessageTemplateRenderer 按「键：值」逐行生成，列表摘要取正文前 120 字，
 * 因此可以按换行安全拆分；截断导致的最后一行残缺也照常展示，不做特殊处理。
 */
function splitTokens(text: string | null): SummaryToken[] {
  if (!text) return []
  return text
    .split('\n')
    .map((line) => {
      const index = line.indexOf('：')
      if (index <= 0) return { label: '', value: line.trim() }
      return { label: line.slice(0, index).trim(), value: line.slice(index + 1).trim() }
    })
    .filter(token => token.value !== '')
}

/** 列表摘要：剔除应用与环境，它们已经出现在标题行。 */
function visibleTokens(summary: string | null): SummaryToken[] {
  return splitTokens(summary).filter(token => !TITLE_LABELS.includes(token.label))
}

/** 按标签取一个片段的值，没有则返回空串。 */
function pickLabel(label: string, tokens: SummaryToken[]): string {
  return tokens.find(token => token.label === label)?.value ?? ''
}

/** 是否为需要单独成行的长文本字段。 */
function isBlockLabel(label: string): boolean {
  return BLOCK_LABELS.includes(label)
}

/** 是否为编号类字段，用等宽字体展示。 */
function isCodeLabel(label: string): boolean {
  return CODE_LABELS.includes(label)
}

/**
 * 主机与脚本的失败数量标红。
 * 「共 5 台，失败 1 台」里真正要看的是失败数，数量为 0 时保持常态，避免整列泛红失去提示作用。
 */
function isDangerFact(token: SummaryToken): boolean {
  if (token.label !== '主机' && token.label !== '脚本') return false
  const matched = token.value.match(/失败\s*(\d+)/)
  return matched !== null && Number(matched[1]) > 0
}

/**
 * 环境色调：生产环境必须一眼认出来，测试与预发区分开，其余走中性色。
 * 发布平台里「这条是生产还是测试」比「成功还是失败」更需要第一时间确认。
 */
function envTone(value: string): string {
  if (value.includes('生产')) return 'is-danger'
  if (value.includes('预发') || value.includes('灰度') || value.includes('回归')) return 'is-warning'
  if (value.includes('测试')) return 'is-info'
  return 'is-neutral'
}

/** 结果色调由消息类型决定：主动取消不算失败、重试属警告，避免把这两类也标成绿色成功。 */
function resultTone(row: Pick<MessageListItem, 'messageType' | 'level'>): string {
  if (row.messageType === 'RELEASE_CANCELLED') return 'is-neutral'
  if (row.level === 'ERROR') return 'is-danger'
  if (row.level === 'WARN') return 'is-warning'
  return 'is-success'
}

/** 标题前缀「发布成功：」这一段，单独着色表示结果。 */
function titlePrefix(title: string): string {
  const index = title.indexOf('：')
  return index < 0 ? '' : title.slice(0, index + 1)
}

/** 标题中的应用名，位于「：」与「 · 」之间。 */
function titleApp(title: string): string {
  const start = title.indexOf('：')
  const body = start < 0 ? title : title.slice(start + 1)
  const end = body.indexOf(' · ')
  return end < 0 ? body : body.slice(0, end)
}

/** 标题中的环境名，位于「 · 」之后；没有分隔符时返回空串。 */
function titleEnv(title: string): string {
  const start = title.indexOf(' · ')
  return start < 0 ? '' : title.slice(start + 3)
}

/** 详情页的呈现结构：概要色系、结果、应用、环境、信息网格、原因与建议。 */
interface DetailView {
  tone: string
  result: string
  app: string
  env: string
  facts: SummaryToken[]
  cause: string
  tip: string
}

/**
 * 详情正文按语义拆段，与列表共用同一套配色。
 * 列表摘要只截取正文前 120 字且做了过滤，详情使用完整正文，因此重新拆一遍；
 * 「应用」「环境」改在概要区展示，「结果」升为标题级文案，剩下的键值对进入信息网格。
 */
const detailView = computed<DetailView | null>(() => {
  const current = detail.value
  if (!current) return null
  const tokens = splitTokens(current.content)
  return {
    tone: resultTone(current),
    result: pickLabel('结果', tokens) || current.typeLabel,
    app: titleApp(current.title) || '-',
    env: titleEnv(current.title),
    facts: tokens.filter(token => token.label !== '' && !DETAIL_SKIP_LABELS.includes(token.label)),
    cause: pickLabel('原因', tokens),
    tip: pickLabel('提示', tokens),
  }
})

/**
 * 跳转目标的人话说明。
 * 「前往处理」只写动作，用户点之前不知道会落到哪，这里把定位参数翻译成一句提示。
 */
function linkHint(path: string | null): string {
  if (!path) return ''
  if (path.startsWith('/build-configs')) {
    return '将跳转到该应用的打包记录'
  }
  if (path.includes('focus=db')) {
    return '将跳转到发布执行页的数据库脚本面板'
  }
  if (path.includes('focus=failure')) {
    return '将跳转到发布执行页的失败主机位置'
  }
  return '将跳转到发布执行页'
}

/** 把单条消息置为已读：只更新当前行与未读数，不重载整表，避免正在看的列表突然少一行。 */
async function markAsRead(row: MessageListItem): Promise<void> {
  if (row.readFlag === 1) return
  try {
    await markMessageRead(row.id)
    // 只改当前行的已读标记，列表不整表重载，避免正在浏览的行突然消失
    row.readFlag = 1
    messageStore.decreaseUnread(1)
  } catch (error) {
    // 已读失败不阻断阅读，下次打开详情时还会再试
    ElMessage.error(getRequestErrorMessage(error, '标记已读失败'))
  }
}

/** 打开详情并显式置已读。 */
async function openDetail(row: MessageListItem): Promise<void> {
  detailVisible.value = true
  detailLoading.value = true
  detail.value = null
  try {
    detail.value = await fetchMessageDetail(row.id)
    await markAsRead(row)
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '消息详情加载失败'))
  } finally {
    detailLoading.value = false
  }
}

/** 跳转到业务页面，失败类消息由此直达失败位置。 */
async function jumpToTarget(): Promise<void> {
  const path = detail.value?.linkPath ?? null
  if (!path || !canJumpToMessageTarget(path)) {
    ElMessage.warning('该消息没有可用的跳转目标')
    return
  }
  detailVisible.value = false
  await router.push(path)
}

/** 全部已读，成功后按当前分类重新加载。 */
async function handleReadAll(): Promise<void> {
  try {
    const result = await markAllMessagesRead({})
    if (result.affected === 0) {
      ElMessage.info('当前没有未读消息')
      return
    }
    ElMessage.success(`已标记 ${result.affected} 条为已读`)
    await messageStore.refreshUnreadCount()
    await loadMessages()
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '批量标记已读失败'))
  }
}

/** 删除本人视图中的这条消息。 */
async function handleDelete(row: MessageListItem): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `删除后该消息不再出现在你的消息列表中，其他接收人不受影响。`,
      '删除消息',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await deleteMessage(row.id)
    if (row.readFlag === 0) {
      messageStore.decreaseUnread(1)
    }
    ElMessage.success('消息已删除')
    if (messages.value.length === 1 && pageNo.value > 1) {
      pageNo.value -= 1
    }
    await loadMessages()
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '删除消息失败'))
  }
}

onMounted(() => {
  void loadMessages()
  void messageStore.refreshUnreadCount()
})

/** keep-alive 缓存下从其他页面返回时刷新一次，保证看到的是最新消息。 */
let activatedOnce = false
onActivated(() => {
  if (!activatedOnce) {
    activatedOnce = true
    return
  }
  void loadMessages()
  void messageStore.refreshUnreadCount()
})

/**
 * 实时通道推来新消息时原地刷新列表，用户不必手动点刷新或切页。
 * 页面在后台缓存时不刷新，避免白跑一次请求——切回时会由 onActivated 补上。
 */
watch(
  () => messageStore.pushVersion,
  () => {
    if (router.currentRoute.value.name !== 'message-center') return
    void loadMessages()
  },
)
</script>

<template>
  <main class="message-center-page">
    <header class="page-header">
      <div>
        <h1>消息中心</h1>
        <p>发布、打包与数据库脚本的终态通知，失败消息可直接跳转到故障位置</p>
      </div>
      <div class="header-actions">
        <el-button :icon="Check" :disabled="messageStore.unreadCount === 0" @click="handleReadAll">
          全部已读
        </el-button>
      </div>
    </header>

    <section class="filter-panel">
      <div class="filter-row">
        <div class="filter-row-label"><el-icon><Bell /></el-icon><span>消息分类</span></div>
        <el-radio-group v-model="statusTab" class="status-tabs" @change="applyFilter">
          <el-radio-button value="UNREAD">未读（{{ messageStore.unreadCount }}）</el-radio-button>
          <el-radio-button value="READ">已读</el-radio-button>
          <el-radio-button value="ALL">全部</el-radio-button>
        </el-radio-group>
      </div>
      <div class="filter-row filter-row-fields">
        <div class="filter-row-label"><el-icon><Search /></el-icon><span>筛选条件</span></div>
        <div class="filter-fields">
          <el-select v-model="messageType" clearable placeholder="消息类型" @change="applyFilter">
            <el-option v-for="item in messageTypeOptions" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
          <el-select v-model="level" clearable placeholder="消息等级" @change="applyFilter">
            <el-option v-for="item in levelOptions" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
          <el-input
            v-model="keyword"
            clearable
            placeholder="搜索标题或业务编号"
            maxlength="64"
            @keyup.enter="applyFilter"
            @clear="applyFilter"
          >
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
      <el-table
        v-loading="loading"
        :data="messages"
        empty-text="暂无消息"
        class="message-table"
        :row-class-name="rowClassName"
        @row-click="openDetail"
      >
        <el-table-column label="消息" min-width="380">
          <template #default="{ row }">
            <div class="message-cell">
              <span class="unread-dot" :class="{ 'is-read': row.readFlag === 1 }" />
              <div class="message-cell-body">
                <div class="message-title" :class="{ 'is-read': row.readFlag === 1 }">
                  <span v-if="titlePrefix(row.title)" class="title-prefix" :class="resultTone(row)">
                    {{ titlePrefix(row.title) }}
                  </span>
                  <span class="title-text">{{ titleApp(row.title) }}</span>
                  <span v-if="titleEnv(row.title)" class="meta-pill title-env" :class="envTone(titleEnv(row.title))">
                    {{ titleEnv(row.title) }}
                  </span>
                </div>
                <div class="message-meta">
                  <template v-for="(token, index) in visibleTokens(row.summary)" :key="index">
                    <span
                      v-if="isBlockLabel(token.label)"
                      class="meta-note"
                      :class="{ 'is-danger': row.level === 'ERROR' }"
                    >
                      {{ token.value }}
                    </span>
                    <span v-else-if="token.label === '结果'" class="meta-pill" :class="resultTone(row)">
                      {{ token.value }}
                    </span>
                    <span v-else class="meta-item">
                      <span v-if="token.label" class="meta-label">{{ token.label }}</span>
                      <span class="meta-value" :class="{ 'is-code': isCodeLabel(token.label) }">{{ token.value }}</span>
                    </span>
                  </template>
                </div>
              </div>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="时间" width="180">
          <template #default="{ row }">
            <span class="time-text">{{ formatTime(row.createTime) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="104">
          <template #default="{ row }">
            <div class="row-actions">
              <el-button link type="primary" @click.stop="openDetail(row)">查看</el-button>
              <el-button
                link
                type="danger"
                :icon="Delete"
                title="删除消息"
                aria-label="删除消息"
                @click.stop="handleDelete(row)"
              />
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
          @change="loadMessages"
        />
      </div>
    </section>

    <el-dialog v-model="detailVisible" title="消息详情" width="min(720px, 92vw)" destroy-on-close>
      <div v-loading="detailLoading" class="detail-body">
        <template v-if="detail && detailView">
          <!-- 概要：结果、应用与环境，整体按结果着色，与列表标题行同一套色彩 -->
          <div class="detail-hero" :class="detailView.tone">
            <div class="hero-result">{{ detailView.result }}</div>
            <div class="hero-subject">
              <span class="hero-app">{{ detailView.app }}</span>
              <span v-if="detailView.env" class="meta-pill" :class="envTone(detailView.env)">
                {{ detailView.env }}
              </span>
            </div>
            <div class="hero-meta">
              <span>{{ detail.typeLabel }}</span>
              <span class="meta-divider">·</span>
              <span>{{ formatTime(detail.createTime) }}</span>
            </div>
          </div>

          <!-- 信息网格：版本、编号、耗时、主机或脚本数量等键值对 -->
          <template v-if="detailView.facts.length > 0">
            <div class="detail-section-title">任务信息</div>
            <div class="facts-grid">
              <div v-for="(fact, index) in detailView.facts" :key="index" class="fact-item">
                <div class="fact-label">{{ fact.label }}</div>
                <div
                  class="fact-value"
                  :class="{ 'is-code': isCodeLabel(fact.label), 'is-danger': isDangerFact(fact) }"
                >
                  {{ fact.value }}
                </div>
              </div>
            </div>
          </template>

          <!-- 失败原因：错误原文可能很长，单独成块并保留换行 -->
          <template v-if="detailView.cause">
            <div class="detail-section-title is-danger">失败原因</div>
            <div class="cause-body">{{ detailView.cause }}</div>
          </template>

          <!-- 处理建议：目前仅数据库脚本失败会带这一句 -->
          <div v-if="detailView.tip" class="detail-tip">
            <el-icon class="tip-icon"><InfoFilled /></el-icon>
            <span>{{ detailView.tip }}</span>
          </div>
        </template>
        <el-empty v-else-if="!detailLoading" description="无详情数据" />
      </div>
      <template #footer>
        <div class="detail-footer">
          <span v-if="linkHint(detail?.linkPath ?? null)" class="footer-hint">
            {{ linkHint(detail?.linkPath ?? null) }}
          </span>
          <div class="footer-actions">
            <el-button
              v-if="canJumpToMessageTarget(detail?.linkPath ?? null)"
              type="primary"
              :icon="Promotion"
              @click="jumpToTarget"
            >
              前往处理
            </el-button>
            <el-button @click="detailVisible = false">关闭</el-button>
          </div>
        </div>
      </template>
    </el-dialog>
  </main>
</template>

<style scoped>
.message-center-page { min-height: calc(100vh - 64px); padding: 30px 34px 34px; }
.page-header, .pagination { display: flex; align-items: center; }
.page-header { justify-content: space-between; margin-bottom: 22px; }
.page-header h1 { margin: 0; color: #172033; font-size: 26px; }
.page-header p { margin: 9px 0 0; color: #718096; font-size: 14px; }
.header-actions { display: flex; align-items: center; gap: 10px; }

/* 筛选面板：与操作日志页保持一致的分组标签结构。 */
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
.status-tabs :deep(.el-radio-button__inner) { padding: 8px 15px; font-size: 13px; }
.filter-fields { display: flex; align-items: center; flex-wrap: wrap; gap: 10px; flex: 1; }
.filter-fields :deep(.el-input) { width: 220px; }
.filter-fields :deep(.el-select) { width: 170px; }
.filter-actions { display: flex; align-items: center; gap: 10px; }

.table-wrap { overflow: hidden; border: 1px solid #e5eaf2; border-radius: 8px; background: #fff; }
.message-table :deep(.el-table__cell) { padding: 13px 0; }
.message-table :deep(.el-table__row) { cursor: pointer; }
.message-table :deep(.el-table__row:hover > td) { background: #f8fafc; }
/* 错误消息行首红色标条：不占列宽，成串记录里靠颜色比靠文字更快识别。 */
.message-table :deep(.is-error-row > td:first-child) { box-shadow: inset 3px 0 0 #ef4444; }
.pagination { justify-content: flex-end; padding: 18px; }

/* 列表单元格：未读圆点 + 标题 + 摘要，已读整体降灰。 */
.message-cell { display: flex; align-items: flex-start; gap: 11px; }
.unread-dot {
  flex: 0 0 auto;
  width: 7px;
  height: 7px;
  margin-top: 7px;
  border-radius: 50%;
  background: #ef4444;
}
.unread-dot.is-read { background: #cbd5e1; }
.message-cell-body { flex: 1; min-width: 0; }
/* 标题行用 flex：前缀与环境胶囊固定宽度不被裁，只有应用名自己溢出省略。 */
.message-title {
  display: flex;
  align-items: center;
  min-width: 0;
  color: #172033;
  font-size: 14px;
  font-weight: 600;
  line-height: 1.45;
}
.message-title.is-read .title-text { color: #64748b; font-weight: 500; }

/* 标题前缀按结果着色：成功绿、异常红、取消灰，整列扫过去能看出色带。 */
.title-prefix { flex: 0 0 auto; margin-right: 6px; font-weight: 600; }
.title-prefix.is-success { color: #047857; }
.title-prefix.is-warning { color: #b45309; }
.title-prefix.is-danger { color: #dc2626; }
.title-prefix.is-neutral { color: #64748b; }
.title-text {
  flex: 0 1 auto;
  min-width: 0;
  overflow: hidden;
  color: #172033;
  text-overflow: ellipsis;
  white-space: nowrap;
}
/* 标题里的环境胶囊：生产红、测试蓝，与结果色一起构成整列的色彩线索。 */
.title-env { flex: 0 0 auto; margin-left: 8px; font-size: 11px; line-height: 17px; }

/* 摘要拆成彩色标签：环境与结果做成胶囊，其余为「小灰标签 + 深色值」。 */
.message-meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 5px 10px;
  margin-top: 6px;
}
.meta-item { display: inline-flex; align-items: baseline; gap: 4px; font-size: 12px; }
.meta-label { color: #9aa7b8; font-size: 11px; }
.meta-value { color: #475569; }
.meta-value.is-code {
  color: #64748b;
  font-family: Consolas, 'Courier New', monospace;
  font-size: 11px;
}
/* 胶囊可能承载较长文案（如「数据库脚本执行失败，主机部署继续执行」），给上限防止撑出单元格。 */
.meta-pill {
  display: inline-block;
  max-width: 100%;
  overflow: hidden;
  padding: 0 8px;
  border-radius: 10px;
  font-size: 11px;
  font-weight: 500;
  line-height: 18px;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.meta-pill.is-success { background: #ecfdf5; color: #047857; }
.meta-pill.is-danger { background: #fef2f2; color: #b91c1c; }
.meta-pill.is-warning { background: #fffbeb; color: #b45309; }
.meta-pill.is-info { background: #eff6ff; color: #1d4ed8; }
.meta-pill.is-neutral { background: #f1f5f9; color: #64748b; }
.meta-note {
  display: -webkit-box;
  flex: 1 0 100%;
  overflow: hidden;
  color: #94a3b8;
  font-size: 12px;
  line-height: 1.6;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
}
.meta-note.is-danger { color: #b91c1c; }

/* 时间列用等宽数字，避免不同行时间长度不一导致视觉抖动。 */
.time-text { color: #64748b; font-size: 13px; font-variant-numeric: tabular-nums; white-space: nowrap; }

/* 操作列：横向排列，去掉 element 默认的按钮左外边距，避免窄列被挤成两行。 */
.row-actions { display: flex; align-items: center; gap: 12px; }
.row-actions :deep(.el-button + .el-button) { margin-left: 0; }

/* 详情弹框：概要与列表标题行同色系，正文拆成「信息网格 + 原因 + 建议」三段。 */
.detail-body { min-height: 160px; }

/* 概要卡片按结果取色：失败红、成功绿、取消灰，用 CSS 变量把一套配色收在一处。 */
.detail-hero {
  --hero-border: #e2e8f0;
  --hero-accent: #94a3b8;
  --hero-color: #64748b;
  --hero-bg: linear-gradient(100deg, #f1f5f9 0%, #fafcfd 60%, #ffffff 100%);
  padding: 16px 20px 14px;
  border: 1px solid var(--hero-border);
  border-left: 4px solid var(--hero-accent);
  border-radius: 8px;
  background: var(--hero-bg);
}
.detail-hero.is-danger {
  --hero-border: #fecaca;
  --hero-accent: #ef4444;
  --hero-color: #b91c1c;
  --hero-bg: linear-gradient(100deg, #fef2f2 0%, #fff8f8 60%, #ffffff 100%);
}
.detail-hero.is-success {
  --hero-border: #a7f3d0;
  --hero-accent: #10b981;
  --hero-color: #047857;
  --hero-bg: linear-gradient(100deg, #ecfdf5 0%, #f6fefb 60%, #ffffff 100%);
}
.detail-hero.is-warning {
  --hero-border: #fde68a;
  --hero-accent: #f59e0b;
  --hero-color: #b45309;
  --hero-bg: linear-gradient(100deg, #fffbeb 0%, #fffcf5 60%, #ffffff 100%);
}
.detail-hero.is-neutral {
  --hero-border: #e2e8f0;
  --hero-accent: #94a3b8;
  --hero-color: #64748b;
  --hero-bg: linear-gradient(100deg, #f1f5f9 0%, #fafcfd 60%, #ffffff 100%);
}
/* 结果文案可能很长（如「数据库脚本执行失败，主机部署继续执行」），不做胶囊、直接着色换行。 */
.hero-result { color: var(--hero-color); font-size: 17px; font-weight: 700; line-height: 1.45; }
.hero-subject { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; margin-top: 6px; }
/* 概要底色本身就带结果色，环境胶囊如果沿用浅色底会与背景融在一起，改成白底加同色描边。 */
.hero-subject .meta-pill { background: #ffffff; box-shadow: inset 0 0 0 1px currentColor; }
.hero-app { color: #172033; font-size: 15px; font-weight: 600; }
.hero-meta { display: flex; align-items: center; margin-top: 7px; color: #64748b; font-size: 12px; }
.meta-divider { margin: 0 8px; color: #cbd5e1; }

/* 信息网格：字段数不固定（版本可能缺失、主机与脚本互斥），用 auto-fill 让它自然铺满。 */
.facts-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(165px, 1fr)); gap: 10px; }
.fact-item { padding: 9px 12px; border: 1px solid #eef2f7; border-radius: 8px; background: #fbfcfe; }
.fact-label { color: #94a3b8; font-size: 12px; line-height: 1.4; }
.fact-value {
  margin-top: 4px;
  color: #1e293b;
  font-size: 13px;
  font-weight: 500;
  line-height: 1.5;
  word-break: break-all;
}
.fact-value.is-code { color: #475569; font-family: Consolas, 'Courier New', monospace; font-size: 12px; }
.fact-value.is-danger { color: #b91c1c; }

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
.detail-section-title.is-danger { border-left-color: #ef4444; }

/* 失败原因：错误原文常有长路径与连接串，允许换行并整体标红，便于直接复制排查。 */
.cause-body {
  padding: 14px 16px;
  border: 1px solid #fecaca;
  border-left: 3px solid #ef4444;
  border-radius: 8px;
  background: #fef7f7;
  color: #991b1b;
  font-size: 13px;
  line-height: 1.75;
  white-space: pre-line;
  word-break: break-word;
}

/* 处理建议：与危险色区分开，用蓝色表达「能做点什么」。 */
.detail-tip {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  margin-top: 18px;
  padding: 11px 14px;
  border: 1px solid #dbeafe;
  border-radius: 8px;
  background: #eff6ff;
  color: #1d4ed8;
  font-size: 13px;
  line-height: 1.6;
}
.tip-icon { flex: 0 0 auto; margin-top: 2px; }

/* 弹框底栏：左侧说明跳转落点，右侧按钮，避免用户点「前往处理」前不知道去哪。 */
.detail-footer { display: flex; align-items: center; gap: 12px; }
.footer-hint { color: #94a3b8; font-size: 12px; }
.footer-actions { display: flex; align-items: center; gap: 10px; margin-left: auto; }

@media (max-width: 760px) {
  .message-center-page { padding: 20px 16px; }
  .filter-row-label { flex-basis: 100%; }
  .filter-fields :deep(.el-input), .filter-fields :deep(.el-select) { width: 100%; }
}
</style>
