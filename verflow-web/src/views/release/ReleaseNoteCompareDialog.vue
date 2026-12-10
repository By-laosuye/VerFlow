<script setup lang="ts">
import { computed } from 'vue'
import { InfoFilled } from '@element-plus/icons-vue'
import type { ReleaseNoteDraft } from '@/api/release'

/**
 * 生成结果对比弹窗：逐段并列展示「当前内容」与「生成结果」，确认后才写回表单。
 * 只在生成结果要覆盖已有内容时打开，避免自动回填之后再无声替换用户手写的内容。
 *
 * @author laosuye
 */
const props = withDefaults(defineProps<{
  modelValue: boolean
  /** 待应用的草稿，为空时展示空态。 */
  draft: ReleaseNoteDraft | null
  /** 表单里当前的三个说明字段，用于与生成结果对照。 */
  current: { content: string; description: string; rollbackDescription: string }
}>(), {
  draft: null,
})

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  confirm: []
}>()

/** 单段对照数据。 */
interface CompareSection {
  label: string
  current: string
  next: string
  /** 生成结果与当前内容是否一致，一致时标出来避免用户误以为有改动。 */
  changed: boolean
}

/** 三个说明字段的对照数据。 */
const sections = computed<CompareSection[]>(() => {
  const draft = props.draft
  if (!draft) return []
  const items = [
    { label: '发布内容', current: props.current.content, next: draft.content },
    { label: '发布说明', current: props.current.description, next: draft.description },
    { label: '回滚说明', current: props.current.rollbackDescription, next: draft.rollbackDescription },
  ]
  return items.map((item) => ({
    ...item,
    changed: (item.current ?? '').trim() !== (item.next ?? '').trim(),
  }))
})

/** 当前已有内容会被覆盖，弹窗里给一次明确提醒。 */
const hasCurrentContent = computed(() => sections.value.some((item) => (item.current ?? '').trim()))

/** 关闭弹窗：不写入任何内容。 */
function close(): void {
  emit('update:modelValue', false)
}

/** 确认应用：由父组件负责写回表单。 */
function confirm(): void {
  emit('confirm')
}
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    width="1000px"
    class="note-compare-dialog"
    :close-on-click-modal="false"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <template #header>
      <div class="nc-hero">
        <div class="nc-hero-title">生成结果对比</div>
        <div class="nc-hero-sub">确认生成内容是否符合本次变更，应用后会替换三个说明字段。</div>
      </div>
    </template>

    <div v-if="draft" class="nc-body">
      <div class="nc-meta">
        <el-tag size="small" effect="light" :type="draft.commitCount > 0 ? 'success' : 'info'">
          {{ draft.sourceLabel }} · {{ draft.commitCount }} 条提交
        </el-tag>
        <span v-if="draft.warning" class="nc-warning">{{ draft.warning }}</span>
      </div>

      <section v-for="section in sections" :key="section.label" class="nc-section">
        <div class="nc-title">
          <span>{{ section.label }}</span>
          <span v-if="!section.changed" class="nc-same">与当前一致</span>
        </div>
        <div class="nc-grid">
          <div class="nc-col">
            <div class="nc-col-title">当前内容</div>
            <p class="nc-text" :class="{ 'nc-placeholder': !section.current.trim() }">{{ section.current.trim() || '未填写' }}</p>
          </div>
          <div class="nc-col nc-col-next">
            <div class="nc-col-title">生成结果</div>
            <p class="nc-text" :class="{ 'nc-placeholder': !section.next.trim() }">{{ section.next.trim() || '生成结果为空' }}</p>
          </div>
        </div>
      </section>

      <div v-if="hasCurrentContent" class="nc-tip">
        <el-icon><InfoFilled /></el-icon>
        <span>应用后将用生成结果替换三个说明字段，你已填写的内容会被覆盖；只想改其中一段，可以直接关掉弹窗手动编辑。</span>
      </div>
    </div>

    <div v-else class="nc-body nc-empty-body">暂无可对比的生成结果</div>

    <template #footer>
      <div class="nc-footer">
        <el-button @click="close">取消</el-button>
        <el-button type="primary" :disabled="!draft" @click="confirm">应用生成结果</el-button>
      </div>
    </template>
  </el-dialog>
</template>

<style scoped>
.nc-hero-title { font-size: 15px; font-weight: 500; color: #172033; }
.nc-hero-sub { margin-top: 4px; font-size: 12px; color: #718096; }
.nc-body { display: grid; gap: 12px; }
.nc-empty-body { padding: 24px 0; text-align: center; font-size: 13px; color: #94a3b8; }
.nc-meta { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; }
.nc-warning { font-size: 12px; color: #b45309; }
.nc-section { padding: 12px 14px; border: 1px solid #e8edf5; border-radius: 10px; background: #fbfcfe; }
.nc-title { display: flex; align-items: center; gap: 8px; margin-bottom: 10px; font-size: 13px; font-weight: 500; color: #334155; }
.nc-same { padding: 0 6px; border-radius: 8px; background: #f1f5f9; color: #94a3b8; font-size: 11px; font-weight: 400; }
.nc-grid { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 1fr); gap: 12px; }
.nc-col { min-width: 0; padding: 8px 10px; border-radius: 8px; background: #fff; border: 1px solid #eef2f7; }
/* 生成结果列轻微着色，明确「会被写入的那一侧」 */
.nc-col-next { border-color: #dbeafe; background: #f8fbff; }
.nc-col-title { margin-bottom: 6px; font-size: 11px; color: #94a3b8; }
.nc-text { margin: 0; max-height: 260px; overflow-y: auto; font-size: 12px; line-height: 1.7; color: #334155; white-space: pre-wrap; overflow-wrap: anywhere; }
.nc-placeholder { color: #c0c4cc; }
.nc-tip { display: flex; align-items: flex-start; gap: 6px; padding: 8px 10px; border-radius: 8px; background: #fffbeb; color: #b45309; font-size: 12px; line-height: 1.6; }
.nc-tip .el-icon { margin-top: 3px; flex-shrink: 0; }
.nc-footer { display: flex; justify-content: flex-end; gap: 10px; }
@media (max-width: 860px) {
  .nc-grid { grid-template-columns: minmax(0, 1fr); }
}
</style>

<style>
.note-compare-dialog { max-width: 94vw; border-radius: 14px; }
.note-compare-dialog .el-dialog__header { padding: 20px 22px 14px; margin: 0; border-bottom: 1px solid #edf0f5; }
.note-compare-dialog .el-dialog__body { padding: 18px 22px 6px; max-height: 74vh; overflow-y: auto; }
.note-compare-dialog .el-dialog__footer { padding: 14px 22px 18px; border-top: 1px solid #edf0f5; }
</style>
