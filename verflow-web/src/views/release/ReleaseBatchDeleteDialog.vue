<script setup lang="ts">
import { computed } from 'vue'
import { Close, Delete, WarningFilled } from '@element-plus/icons-vue'
import type { ReleaseApplication } from '@/api/release'

/**
 * 批量删除确认弹窗：列出待删除记录清单，并集中说明会一并清理的受控文件。
 * 与单条删除的 ElMessageBox 不同,批量涉及多条版本号,用列表呈现比塞进一段文案更清楚。
 *
 * @author laosuye
 */
const props = withDefaults(defineProps<{
  modelValue: boolean
  records: ReleaseApplication[]
  loading?: boolean
}>(), {
  loading: false,
})

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  confirm: []
}>()

/** 待删除记录数,用于标题与清单计数。 */
const total = computed(() => props.records.length)

/** 状态标签样式,与列表页保持一致。 */
function statusTagType(status: string): 'success' | 'warning' | 'danger' | 'info' | 'primary' {
  if (status === '成功') return 'success'
  if (status === '失败') return 'danger'
  if (status === '执行中') return 'primary'
  if (status === '待排队') return 'warning'
  return 'info'
}

/** 关闭弹窗；删除进行中不允许关闭,避免请求还在跑时界面状态丢失。 */
function close(): void {
  if (props.loading) return
  emit('update:modelValue', false)
}

/** 确认删除,具体请求与结果提示由调用方处理。 */
function confirm(): void {
  if (props.loading) return
  emit('confirm')
}
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    width="560px"
    top="10vh"
    class="release-batch-delete-dialog"
    :close-on-click-modal="false"
    :close-on-press-escape="!loading"
    :show-close="false"
    destroy-on-close
    @update:model-value="close"
  >
    <template #header>
      <div class="rbd-hero">
        <div class="rbd-hero-icon"><el-icon><Delete /></el-icon></div>
        <div class="rbd-hero-main">
          <div class="rbd-hero-title">批量删除发布记录</div>
          <div class="rbd-hero-sub">
            共 <strong>{{ total }}</strong> 条记录
            <span class="rbd-dot">·</span>
            删除后不可恢复
          </div>
        </div>
        <button
          type="button"
          class="rbd-close"
          aria-label="关闭弹窗"
          title="关闭"
          :disabled="loading"
          @click="close"
        >
          <el-icon><Close /></el-icon>
        </button>
      </div>
    </template>

    <div class="rbd-body">
      <!-- 风险说明放在最上方:这是唯一会破坏历史留档的操作,先讲清楚再列清单 -->
      <div class="rbd-warning">
        <el-icon><WarningFilled /></el-icon>
        <div>
          <strong>以下内容会一并清理，且无法恢复</strong>
          <p>每条记录的执行日志目录、上传的发布包，以及在线打包产生的构建任务与制品文件。</p>
        </div>
      </div>

      <section class="rbd-card">
        <div class="rbd-card-title">
          将删除的记录
          <span class="rbd-count">{{ total }}</span>
        </div>
        <ul class="rbd-list">
          <li v-for="record in records" :key="record.id" class="rbd-item">
            <span class="rbd-version">{{ record.versionNo }}</span>
            <span class="rbd-scope">{{ record.applicationName }} · {{ record.environmentName }}</span>
            <el-tag size="small" effect="light" :type="statusTagType(record.status)">{{ record.statusLabel }}</el-tag>
          </li>
          <li v-if="total === 0" class="rbd-empty">未选择记录</li>
        </ul>
      </section>

      <p class="rbd-notice">
        仍被其他发布记录引用的共享发布包会保留，不会影响他人历史发布的可追溯性。
      </p>
    </div>

    <template #footer>
      <div class="rbd-footer">
        <el-button :disabled="loading" @click="close">取消</el-button>
        <el-button type="danger" :loading="loading" @click="confirm">确认删除</el-button>
      </div>
    </template>
  </el-dialog>
</template>

<style scoped>
.rbd-hero { display: flex; align-items: center; gap: 12px; }
.rbd-hero-icon { display: flex; align-items: center; justify-content: center; width: 40px; height: 40px; border-radius: 10px; background: #fef2f2; color: #dc2626; font-size: 18px; flex-shrink: 0; }
.rbd-hero-main { flex: 1; min-width: 0; }
.rbd-hero-title { font-size: 17px; font-weight: 600; color: #172033; }
.rbd-hero-sub { margin-top: 4px; font-size: 12px; color: #718096; }
.rbd-hero-sub strong { color: #dc2626; font-weight: 600; }
.rbd-dot { margin: 0 6px; color: #cbd5e1; }
.rbd-close { display: inline-flex; align-items: center; justify-content: center; width: 28px; height: 28px; margin-left: 6px; padding: 0; border: none; border-radius: 6px; background: transparent; color: #94a3b8; font-size: 16px; cursor: pointer; transition: background .15s, color .15s; }
.rbd-close:hover { background: #f1f5f9; color: #334155; }
.rbd-close:disabled { cursor: not-allowed; opacity: .45; }
.rbd-body { display: grid; gap: 12px; }
.rbd-warning { display: flex; align-items: flex-start; gap: 8px; padding: 10px 12px; border: 1px solid #fecaca; border-radius: 10px; background: #fef2f2; color: #b91c1c; }
.rbd-warning > .el-icon { margin-top: 2px; flex-shrink: 0; font-size: 15px; }
.rbd-warning strong { display: block; font-size: 13px; }
.rbd-warning p { margin: 4px 0 0; font-size: 12px; line-height: 1.6; color: #b45309; }
.rbd-card { padding: 12px 14px; border: 1px solid #e8edf5; border-radius: 10px; background: #fbfcfe; }
.rbd-card-title { display: flex; align-items: center; gap: 6px; margin-bottom: 8px; font-size: 13px; font-weight: 600; color: #334155; }
.rbd-count { padding: 0 6px; border-radius: 8px; background: #fef2f2; color: #dc2626; font-size: 11px; font-weight: 600; }
/* 清单限定高度并滚动:批量上限 50 条,不能让弹窗把整屏顶穿 */
.rbd-list { display: grid; gap: 0; max-height: 216px; margin: 0; padding: 0; overflow-y: auto; list-style: none; }
.rbd-item { display: flex; align-items: center; gap: 10px; padding: 7px 2px; border-bottom: 1px dashed #edf0f5; }
.rbd-item:last-child { border-bottom: none; }
.rbd-version { flex-shrink: 0; font-family: Consolas, Monaco, monospace; font-size: 12px; color: #172033; }
.rbd-scope { flex: 1; min-width: 0; font-size: 12px; color: #64748b; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.rbd-empty { padding: 8px 2px; font-size: 12px; color: #94a3b8; }
.rbd-notice { margin: 0; padding: 0 2px; font-size: 12px; color: #94a3b8; line-height: 1.6; }
.rbd-footer { display: flex; justify-content: flex-end; gap: 10px; }
</style>

<style>
.release-batch-delete-dialog { border-radius: 14px; }
.release-batch-delete-dialog .el-dialog__header { padding: 20px 22px 14px; margin: 0; border-bottom: 1px solid #edf0f5; }
.release-batch-delete-dialog .el-dialog__body { padding: 18px 22px 8px; }
.release-batch-delete-dialog .el-dialog__footer { padding: 14px 22px 18px; border-top: 1px solid #edf0f5; }
</style>
