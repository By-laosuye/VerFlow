<script setup lang="ts">
import { Bell, Check, Delete, Promotion, Refresh, Search } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { onActivated, onMounted, ref } from 'vue'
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
]

/** 等级选项。 */
const levelOptions = [
  { value: 'INFO', label: '提示' },
  { value: 'WARN', label: '警告' },
  { value: 'ERROR', label: '错误' },
]

/** 允许跳转的站内路径前缀，与后端渲染器的白名单保持一致。 */
const ALLOWED_LINK_PREFIXES = ['/release-applications/', '/build-configs']
/** 允许出现在跳转地址中的查询参数。 */
const ALLOWED_QUERY_KEYS = ['focus', 'hostId', 'taskNo']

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

/** 等级标签配色：错误用红色，警告用橙色，提示用灰色。 */
function levelTagType(value: string): 'danger' | 'warning' | 'info' {
  if (value === 'ERROR') return 'danger'
  if (value === 'WARN') return 'warning'
  return 'info'
}

/**
 * 跳转路径二次校验。
 * 服务端渲染时已做白名单过滤，前端仍重新校验一次：库里可能存有历史版本写入的路径，
 * 一旦出现异常内容也不能把用户带到站外地址。
 */
function canJump(path: string | null): boolean {
  if (!path || path.includes('\\') || path.startsWith('//')) return false
  const [rawPath, rawQuery] = path.split('?')
  if (!rawPath || !ALLOWED_LINK_PREFIXES.some(prefix => rawPath.startsWith(prefix))) return false
  if (!rawQuery) return true
  return rawQuery
    .split('&')
    .every((pair) => {
      const key = pair.split('=')[0]
      return ALLOWED_QUERY_KEYS.includes(key)
    })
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
  if (!canJump(path) || !path) {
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
        @row-click="openDetail"
      >
        <el-table-column label="消息" min-width="380">
          <template #default="{ row }">
            <div class="message-cell">
              <span class="unread-dot" :class="{ 'is-read': row.readFlag === 1 }" />
              <div class="message-cell-body">
                <div class="message-title" :class="{ 'is-read': row.readFlag === 1 }">{{ row.title }}</div>
                <div class="message-summary" :title="row.summary">{{ row.summary }}</div>
              </div>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="等级" width="76">
          <template #default="{ row }">
            <el-tag :type="levelTagType(row.level)" size="small">{{ row.levelLabel }}</el-tag>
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

    <el-dialog v-model="detailVisible" title="消息详情" width="min(760px, 92vw)" destroy-on-close>
      <div v-loading="detailLoading" class="detail-body">
        <template v-if="detail">
          <div class="detail-hero">
            <div class="hero-title">
              <el-tag :type="levelTagType(detail.level)" size="large" effect="dark">
                {{ detail.levelLabel }}
              </el-tag>
              <span class="hero-desc">{{ detail.title }}</span>
            </div>
            <div class="hero-meta">
              <span>{{ detail.typeLabel }}</span>
              <span class="meta-divider">·</span>
              <span>{{ formatTime(detail.createTime) }}</span>
              <template v-if="detail.businessNo">
                <span class="meta-divider">·</span>
                <span>编号 {{ detail.businessNo }}</span>
              </template>
            </div>
          </div>

          <div class="detail-section-title">消息内容</div>
          <div class="message-content">{{ detail.content }}</div>
        </template>
        <el-empty v-else-if="!detailLoading" description="无详情数据" />
      </div>
      <template #footer>
        <el-button v-if="canJump(detail?.linkPath ?? null)" type="primary" :icon="Promotion" @click="jumpToTarget">
          前往处理
        </el-button>
        <el-button @click="detailVisible = false">关闭</el-button>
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
.message-title {
  overflow: hidden;
  color: #172033;
  font-size: 14px;
  font-weight: 600;
  line-height: 1.45;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.message-title.is-read { color: #64748b; font-weight: 500; }
.message-summary {
  margin-top: 5px;
  display: -webkit-box;
  overflow: hidden;
  color: #8a97a8;
  font-size: 12px;
  line-height: 1.65;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
}

/* 时间列用等宽数字，避免不同行时间长度不一导致视觉抖动。 */
.time-text { color: #64748b; font-size: 13px; font-variant-numeric: tabular-nums; white-space: nowrap; }

/* 操作列：横向排列，去掉 element 默认的按钮左外边距，避免窄列被挤成两行。 */
.row-actions { display: flex; align-items: center; gap: 12px; }
.row-actions :deep(.el-button + .el-button) { margin-left: 0; }

/* 详情弹框：概要卡片沿用操作日志的蓝底描边风格。 */
.detail-body { min-height: 160px; }
.detail-hero {
  padding: 18px 20px;
  border: 1px solid #dbeafe;
  border-left: 4px solid #3b82f6;
  border-radius: 8px;
  background: linear-gradient(100deg, #eff6ff 0%, #f8fbff 60%, #ffffff 100%);
}
.hero-title { display: flex; align-items: center; gap: 12px; }
.hero-desc { color: #1e3a8a; font-size: 17px; font-weight: 600; }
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
.message-content {
  padding: 16px 18px;
  border: 1px solid #e5eaf2;
  border-radius: 8px;
  background: #f8fafc;
  color: #334155;
  font-size: 13px;
  line-height: 1.9;
  white-space: pre-line;
  word-break: break-word;
}

@media (max-width: 760px) {
  .message-center-page { padding: 20px 16px; }
  .filter-row-label { flex-basis: 100%; }
  .filter-fields :deep(.el-input), .filter-fields :deep(.el-select) { width: 100%; }
}
</style>
