<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { CopyDocument, Download, Refresh } from '@element-plus/icons-vue'
import { getRequestErrorMessage } from '@/api/http'
import { downloadDbScriptLog, fetchDbScriptLog } from '@/api/database'
import type { DbScript, DbScriptExecution } from '@/api/database'
import { formatDateTime, formatFileSize } from '@/utils/format'

/**
 * 数据库脚本执行日志抽屉，风格与发布申请执行日志一致。
 * 展示脚本名、版本、数据库配置、执行编号、耗时与状态，支持关键字过滤、刷新、复制与下载。
 */
const props = defineProps<{
  modelValue: boolean
  execution: DbScriptExecution | null
  script: DbScript | null
}>()

const emit = defineEmits<{ (event: 'update:modelValue', value: boolean): void }>()

const loading = ref(false)
const logText = ref('')
const logSize = ref(0)
const resultMessage = ref('')
const keyword = ref('')
const downloading = ref(false)

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value),
})

/** 按关键字过滤后的日志行。 */
const filteredText = computed(() => {
  const value = keyword.value.trim().toLowerCase()
  if (!value) return logText.value
  return logText.value
    .split('\n')
    .filter((line) => line.toLowerCase().includes(value))
    .join('\n')
})

/** 过滤后的日志行数组。 */
const filteredLines = computed(() => (filteredText.value ? filteredText.value.split('\n') : []))

/** 过滤命中行数。 */
const matchedLineCount = computed(() => filteredLines.value.length)

/** 按日志内容判定行的语义类型，用于着色。 */
function lineClass(line: string): string {
  if (line.includes('执行失败') || line.includes('失败原因')) return 'log-error'
  if (line.includes('执行完成，总耗时')) return 'log-success'
  // 兼容改造前的历史日志
  if (line.includes('脚本执行完成')) return 'log-success'
  if (line.includes('执行 SQL：') || line.includes('输出结果：')) return 'log-output'
  return ''
}

watch(
  () => [props.modelValue, props.execution?.id] as const,
  ([opened]) => {
    if (opened && props.execution) void load()
  },
)

/** 读取日志全文。 */
async function load(): Promise<void> {
  const execution = props.execution
  if (!execution) return
  loading.value = true
  try {
    const result = await fetchDbScriptLog(execution.id)
    logText.value = result.content
    logSize.value = result.size
    resultMessage.value = result.resultMessage ?? ''
  } catch (error) {
    logText.value = ''
    logSize.value = 0
    resultMessage.value = ''
    ElMessage.error(getRequestErrorMessage(error, '读取脚本执行日志失败'))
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

/** 下载完整日志文件。 */
async function download(): Promise<void> {
  const execution = props.execution
  if (!execution) return
  downloading.value = true
  try {
    await downloadDbScriptLog(execution)
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '下载日志失败'))
  } finally {
    downloading.value = false
  }
}
</script>

<template>
  <el-drawer v-model="visible" size="72%" :destroy-on-close="false" class="db-log-drawer">
    <template #header>
      <div class="drawer-header">
        <div>
          <h2>执行日志</h2>
          <p v-if="execution">
            <template v-if="script">{{ script.scriptDate }}<template v-if="script.description"> · {{ script.description }}</template> · </template>
            <template v-if="script?.databaseConfigName">{{ script.databaseConfigName }} · </template>
            {{ execution.executionNo }}
            <span v-if="execution.operatorName"> · 执行人 {{ execution.operatorName }}</span>
            <span v-if="execution.durationMs !== null"> · 耗时 {{ execution.durationMs }} ms</span>
            <el-tag
              size="small"
              :type="execution.status === '成功' ? 'success' : execution.status === '失败' ? 'danger' : 'warning'"
            >
              {{ execution.status }}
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
        placeholder="按关键字过滤日志行，例如 ERROR、INSERT、ALTER"
      />
      <span v-if="keyword.trim()" class="match-hint">命中 {{ matchedLineCount }} 行</span>
      <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
      <el-button :icon="CopyDocument" @click="copyLog">复制</el-button>
      <el-button type="primary" plain :icon="Download" :loading="downloading" @click="download">
        下载日志
      </el-button>
    </div>

    <p v-if="execution" class="drawer-meta">
      日志大小 {{ logSize > 0 ? formatFileSize(logSize) : '暂无内容' }} · 开始于 {{ formatDateTime(execution.startedTime) }}
    </p>
    <p v-if="resultMessage && execution?.status === '失败'" class="result-message">执行结果：{{ resultMessage }}</p>

    <div v-loading="loading" class="log-body">
      <div v-if="filteredLines.length" class="log-lines">
        <div v-for="(line, index) in filteredLines" :key="index" class="log-line" :class="lineClass(line)">
          {{ line || ' ' }}
        </div>
      </div>
      <el-empty v-else-if="!loading" :description="keyword.trim() ? '没有匹配的日志行' : '该执行暂无日志内容'" />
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
.drawer-meta { margin: 0 0 6px; font-size: 12px; color: #718096; }
.result-message { margin: 0 0 10px; font-size: 12px; color: #b45309; }
.log-body { height: calc(100vh - 230px); overflow: auto; padding: 14px; border-radius: 8px; background: #111827; }
.log-lines { font: 12px/1.7 Consolas, Monaco, monospace; }
.log-line { color: #cbd5e1; white-space: pre-wrap; word-break: break-all; }
.log-success { color: #4ade80; }
.log-error { color: #f87171; }
.log-output { color: #a5b4fc; }
</style>
