<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { CopyDocument, Download, Refresh } from '@element-plus/icons-vue'
import { getRequestErrorMessage } from '@/api/http'
import {
  downloadReleaseExecutionLog,
  fetchReleaseExecutionLog,
} from '@/api/release'
import type { ReleaseApplication } from '@/api/release'
import { formatDateTime, formatFileSize } from '@/utils/format'

/**
 * 发布执行日志详情抽屉。
 * 用于在发布成功、失败或取消后从列表直接回看完整日志,
 * 支持关键字过滤、复制全文以及下载发布日志与在线打包原始日志。
 *
 * @author laosuye
 */
const props = defineProps<{
  /** 是否显示抽屉。 */
  modelValue: boolean
  /** 当前查看的发布申请。 */
  record: ReleaseApplication | null
}>()

const emit = defineEmits<{ (event: 'update:modelValue', value: boolean): void }>()

const loading = ref(false)
const logText = ref('')
const logSize = ref(0)
const truncated = ref(false)
const buildLogAvailable = ref(false)
const keyword = ref('')
const downloading = ref<'release' | 'build' | null>(null)

/** 抽屉可见性双向绑定。 */
const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value),
})

/** 按关键字过滤后的日志行,关键字为空时展示全部。 */
const filteredText = computed(() => {
  const value = keyword.value.trim().toLowerCase()
  if (!value) return logText.value
  return logText.value
    .split('\n')
    .filter((line) => line.toLowerCase().includes(value))
    .join('\n')
})

/** 过滤命中行数,便于确认关键字是否匹配到内容。 */
const matchedLineCount = computed(() => (filteredText.value ? filteredText.value.split('\n').length : 0))

watch(
  () => [props.modelValue, props.record?.id] as const,
  ([opened]) => {
    if (opened && props.record) void load()
  },
)

/** 读取日志全文。 */
async function load(): Promise<void> {
  const record = props.record
  if (!record) return
  loading.value = true
  try {
    const result = await fetchReleaseExecutionLog(record.id)
    logText.value = result.content
    logSize.value = result.size
    truncated.value = result.truncated
    buildLogAvailable.value = result.buildLogAvailable
  } catch (error) {
    logText.value = ''
    logSize.value = 0
    truncated.value = false
    buildLogAvailable.value = false
    ElMessage.error(getRequestErrorMessage(error, '读取发布日志失败'))
  } finally {
    loading.value = false
  }
}

/** 复制当前视图中的日志内容。 */
async function copyLog(): Promise<void> {
  const content = filteredText.value
  if (!content) {
    ElMessage.info('暂无可复制的日志')
    return
  }
  try {
    await navigator.clipboard.writeText(content)
    ElMessage.success(keyword.value.trim() ? '已复制过滤后的日志' : '日志已复制')
  } catch {
    ElMessage.error('浏览器未授权剪贴板访问，请手动选择日志内容')
  }
}

/** 下载日志文件。 */
async function download(type: 'release' | 'build'): Promise<void> {
  const record = props.record
  if (!record) return
  downloading.value = type
  try {
    const blob = await downloadReleaseExecutionLog(record.id, type)
    const url = URL.createObjectURL(blob)
    const anchor = document.createElement('a')
    anchor.href = url
    anchor.download = `${record.executionNo ?? `release-${record.id}`}-${type === 'build' ? 'build' : 'release'}.log`
    document.body.appendChild(anchor)
    anchor.click()
    anchor.remove()
    URL.revokeObjectURL(url)
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '下载日志失败'))
  } finally {
    downloading.value = null
  }
}
</script>

<template>
  <el-drawer v-model="visible" size="72%" :destroy-on-close="false" class="log-drawer">
    <template #header>
      <div class="drawer-header">
        <div>
          <h2>执行日志</h2>
          <p v-if="record">
            {{ record.versionNo }} · {{ record.applicationName }} / {{ record.environmentName }}
            <span v-if="record.executionNo"> · {{ record.executionNo }}</span>
            <span v-if="record.durationSeconds !== null"> · 耗时 {{ record.durationSeconds }} 秒</span>
            <el-tag
              v-if="record"
              size="small"
              :type="record.status === '成功' ? 'success' : record.status === '失败' ? 'danger' : 'info'"
            >
              {{ record.statusLabel }}
            </el-tag>
          </p>
        </div>
      </div>
    </template>

    <div class="drawer-toolbar">
      <el-input
        v-model="keyword"
        class="keyword"
        clearable
        placeholder="按关键字过滤日志行，例如 ERROR、mvn、上传"
      />
      <span v-if="keyword.trim()" class="match-hint">命中 {{ matchedLineCount }} 行</span>
      <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
      <el-button :icon="CopyDocument" @click="copyLog">复制</el-button>
      <el-button type="primary" plain :icon="Download" :loading="downloading === 'release'" @click="download('release')">
        下载执行日志
      </el-button>
      <el-button
        v-if="buildLogAvailable"
        plain
        :icon="Download"
        :loading="downloading === 'build'"
        @click="download('build')"
      >
        下载打包日志
      </el-button>
    </div>

    <p v-if="record" class="drawer-meta">
      日志文件 {{ logSize > 0 ? formatFileSize(logSize) : '暂无内容' }} · 申请创建于 {{ formatDateTime(record.createTime) }}
      <span v-if="truncated" class="truncate-hint">（文件较大，页面仅展示尾部内容，完整内容请下载）</span>
    </p>

    <div v-loading="loading" class="log-body">
      <pre v-if="filteredText">{{ filteredText }}</pre>
      <el-empty v-else-if="!loading" :description="keyword.trim() ? '没有匹配的日志行' : '该发布申请暂无执行日志'" />
    </div>
  </el-drawer>
</template>

<style scoped>
.drawer-header h2 { margin: 0 0 6px; font-size: 16px; color: #172033; }
.drawer-header p { margin: 0; font-size: 12px; color: #718096; }
.drawer-header p .el-tag { margin-left: 8px; vertical-align: middle; }
.drawer-toolbar { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; margin-bottom: 10px; }
.keyword { width: 320px; }
.match-hint { font-size: 12px; color: #2563eb; }
.drawer-meta { margin: 0 0 10px; font-size: 12px; color: #718096; }
.truncate-hint { color: #b45309; }
.log-body { height: calc(100vh - 230px); overflow: auto; padding: 14px; border-radius: 8px; background: #111827; }
.log-body pre { margin: 0; color: #d1fae5; font: 12px/1.7 Consolas, Monaco, monospace; white-space: pre-wrap; word-break: break-all; }
</style>
