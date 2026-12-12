<script setup lang="ts">
/**
 * 定时任务新建/编辑页。任务类型、业务配置与执行时间都在本页完成，
 * 执行时间通过「周期类型 + 数值」控件生成 Cron，用户无需理解和手写时间表达式。
 * 新建与编辑共用组件，编辑模式仅允许调整执行时间、标题与备注。
 *
 * @author laosuye
 */
import { computed, nextTick, onBeforeUnmount, reactive, ref, watch, type ComponentPublicInstance } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowDown, ArrowLeft, CircleClose, Delete, Plus } from '@element-plus/icons-vue'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import {
  createScheduledDeleteTask,
  createScheduledPublishTask,
  fetchScheduledTask,
  updateScheduledTask,
  type ScheduledTask,
  type ScheduledTaskTypeCode,
} from '@/api/scheduledTask'
import { getRequestErrorMessage } from '@/api/http'
import {
  fetchReleaseBuildConfigBranches,
  fetchReleaseConfigHosts,
  fetchReleaseConfigOptions,
  type ReleaseConfigOption,
  type ReleaseHostSnapshot,
} from '@/api/release'
import { fetchBuildConfigs, type BuildConfig } from '@/api/delivery'
import { useBreadcrumbStore } from '@/stores/breadcrumb'
import { useBreadcrumbBack } from '@/composables/useBreadcrumbBack'
import { getBreadcrumbLabelKey } from '@/utils/breadcrumb'

const router = useRouter()
const route = useRoute()
const breadcrumbStore = useBreadcrumbStore()
const { goBack: backToParent } = useBreadcrumbBack()
const breadcrumbKey = getBreadcrumbLabelKey(route) ?? ''

/** 编辑模式由路由名判定，与新建页共用组件。 */
const isEdit = computed(() => route.name === 'scheduled-task-edit')
const editingId = computed(() => Number(route.params.id))
const isPublish = computed(() => selectedType.value === 'RELEASE_PUBLISH')

/** 编辑时回显的任务快照，用于只读展示任务编号与发布配置。 */
const originalRecord = ref<ScheduledTask | null>(null)
const formRef = ref<FormInstance>()
const initializing = ref(false)
const submitting = ref(false)
const optionsLoading = ref(false)
const cascadeLoading = ref(false)
const configOptions = ref<ReleaseConfigOption[]>([])
const buildConfigs = ref<BuildConfig[]>([])
const hostOptions = ref<ReleaseHostSnapshot[]>([])
/** 当前构建配置中的远程分支列表。 */
const branchOptions = ref<string[]>([])
/** 远程分支加载状态。 */
const loadingBranches = ref(false)
/** 远程分支加载失败提示，保留手工输入分支的兜底说明。 */
const branchError = ref('')
/** 分支请求序号：切换构建配置后丢弃先发后到的过期响应。 */
let branchRequestSeq = 0
const selectedType = ref<ScheduledTaskTypeCode>('RELEASE_PUBLISH')
/** 幂等请求编号，进入页面生成一次，提交失败后重试仍复用。 */
let requestId = ''

const form = reactive({
  deploymentConfigId: null as number | null,
  buildConfigId: null as number | null,
  branchName: '',
  hostIds: [] as number[],
  content: '',
  description: '',
  keepCount: 3,
  title: '',
  remark: '',
  enabled: true,
})

/** 执行周期类型。Spring 6 位 Cron 由这些选项自动生成。 */
type ScheduleKind = 'DAILY' | 'WEEKLY' | 'MONTHLY' | 'HOURLY' | 'MINUTELY' | 'SECONDLY'

const KIND_OPTIONS: { value: ScheduleKind; label: string; desc: string }[] = [
  { value: 'DAILY', label: '每天', desc: '指定每天的具体时刻' },
  { value: 'WEEKLY', label: '每周', desc: '指定星期几与具体时刻' },
  { value: 'MONTHLY', label: '每月', desc: '指定每月的日期与时刻' },
  { value: 'HOURLY', label: '每小时', desc: '指定每小时的第几分钟' },
  { value: 'MINUTELY', label: '每隔 N 分钟', desc: '按分钟间隔重复执行' },
  { value: 'SECONDLY', label: '每隔 N 秒', desc: '按秒间隔重复执行' },
]

const WEEK_OPTIONS = [
  { value: 'MON', label: '周一' },
  { value: 'TUE', label: '周二' },
  { value: 'WED', label: '周三' },
  { value: 'THU', label: '周四' },
  { value: 'FRI', label: '周五' },
  { value: 'SAT', label: '周六' },
  { value: 'SUN', label: '周日' },
]

const WEEK_LABELS: Record<string, string> = {
  MON: '一', TUE: '二', WED: '三', THU: '四', FRI: '五', SAT: '六', SUN: '日',
}

/** 每月可选日期 1~31，支持多选。 */
const MONTH_DAYS = Array.from({ length: 31 }, (_, index) => ({ value: index + 1, label: `${index + 1} 日` }))

/** 各周期对应的选择值，全部由控件承载，不出现文本形式的 Cron 输入。 */
const schedule = reactive({
  kind: 'DAILY' as ScheduleKind,
  dailyTime: '22:00',
  weeklyDays: ['MON'] as string[],
  weeklyTime: '09:00',
  monthlyDays: [1] as number[],
  monthlyTime: '09:00',
  hourlyMinute: 0,
  minuteInterval: 10,
  secondInterval: 30,
})

const TYPE_CARDS: { code: ScheduledTaskTypeCode; title: string; desc: string; icon: typeof Plus }[] = [
  { code: 'RELEASE_PUBLISH', title: '定时发布', desc: '到点自动创建发布申请并执行', icon: Plus },
  { code: 'RELEASE_DELETE', title: '定时删除', desc: '按保留份数自动清理历史记录', icon: Delete },
]

function two(value: string | number): string {
  return String(value).padStart(2, '0')
}

function timeParts(value: string): [string, string] {
  const [hour = '0', minute = '0'] = (value || '00:00').split(':')
  return [two(hour), two(minute)]
}

/** 由当前选择生成后端要求的 6 位 Cron：秒 分 时 日 月 周。 */
const cronExpression = computed(() => {
  const s = schedule
  switch (s.kind) {
    case 'DAILY': {
      const [h, m] = timeParts(s.dailyTime)
      return `0 ${m} ${h} * * ?`
    }
    case 'WEEKLY': {
      const [h, m] = timeParts(s.weeklyTime)
      return `0 ${m} ${h} ? * ${s.weeklyDays.join(',')}`
    }
    case 'MONTHLY': {
      const [h, m] = timeParts(s.monthlyTime)
      const days = [...s.monthlyDays].sort((a, b) => a - b).join(',')
      return `0 ${m} ${h} ${days} * ?`
    }
    case 'HOURLY':
      return `0 ${s.hourlyMinute} * * * ?`
    case 'MINUTELY':
      return `0 */${s.minuteInterval} * * * ?`
    case 'SECONDLY':
      return `*/${s.secondInterval} * * * * ?`
  }
})

/** 用自然语言说明当前选择，替代让用户理解 Cron；时间统一走 timeParts 兜底，避免被清空成 null。 */
const scheduleDescription = computed(() => {
  const s = schedule
  const hm = (value: string) => timeParts(value).join(':')
  switch (s.kind) {
    case 'DAILY':
      return `每天 ${hm(s.dailyTime)} 自动执行`
    case 'WEEKLY': {
      const days = s.weeklyDays.filter(Boolean).map((day) => WEEK_LABELS[day] ?? day).join('、')
      return `每周 ${days || '未选择星期'} ${hm(s.weeklyTime)} 自动执行`
    }
    case 'MONTHLY': {
      const days = [...s.monthlyDays].filter(Boolean).sort((a, b) => a - b).join('、')
      return `每月 ${days || '未选择日期'} 日 ${hm(s.monthlyTime)} 自动执行`
    }
    case 'HOURLY':
      return `每小时第 ${s.hourlyMinute} 分钟执行`
    case 'MINUTELY':
      return `每 ${s.minuteInterval} 分钟执行一次`
    case 'SECONDLY':
      return `每 ${s.secondInterval} 秒执行一次`
  }
})

/** 校验规则：标题在新建与编辑模式都必填，编辑模式不再校验已锁定的业务字段。 */
const rules = computed<FormRules>(() => {
  const titleRule = [{ required: true, message: '请输入任务标题', trigger: 'blur' }]
  if (isEdit.value) return { title: titleRule }
  return {
    title: titleRule,
    deploymentConfigId: [{ required: true, message: '请选择发布配置', trigger: 'change' }],
    ...(isPublish.value
      ? {
          buildConfigId: [{ required: true, message: '请选择打包配置', trigger: 'change' }],
          branchName: [{ required: true, message: '请选择或输入打包分支', trigger: 'blur' }],
          hostIds: [
            {
              validator: (_rule: unknown, _value: number[], callback: (error?: Error) => void) => {
                if (form.hostIds.length === 0) callback(new Error('请至少选择一台目标主机'))
                else callback()
              },
              trigger: 'change',
            },
          ],
        }
      : {
          keepCount: [
            { required: true, message: '请选择保留份数', trigger: 'change' },
            {
              validator: (_rule: unknown, value: number, callback: (error?: Error) => void) => {
                if (!Number.isInteger(value) || value < 1 || value > 1000) {
                  callback(new Error('保留份数需在 1 到 1000 之间'))
                } else {
                  callback()
                }
              },
              trigger: 'change',
            },
          ],
        }),
  }
})

/** 内网 http 环境没有 crypto.randomUUID，提供等价兜底。 */
function newRequestId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') return crypto.randomUUID()
  return `sv-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`
}

/** 把已有 Cron 反解析为选择器状态；无法识别的复杂规则回退为默认每天并提示重选。 */
function applyCron(cron: string): boolean {
  const parts = (cron || '').trim().split(/\s+/)
  if (parts.length !== 6) return false
  const [sec, min, hour, day, , week] = parts
  if (sec === '*' && /^\*\/\d+$/.test(min)) {
    schedule.kind = 'SECONDLY'
    schedule.secondInterval = Number(min.slice(2))
    return true
  }
  if (sec === '0' && /^\*\/\d+$/.test(min)) {
    schedule.kind = 'MINUTELY'
    schedule.minuteInterval = Number(min.slice(2))
    return true
  }
  if (sec === '0' && /^\d+$/.test(min) && hour === '*') {
    schedule.kind = 'HOURLY'
    schedule.hourlyMinute = Number(min)
    return true
  }
  if (sec === '0' && /^[\d,]+$/.test(day)) {
    schedule.kind = 'MONTHLY'
    schedule.monthlyDays = day.split(',').map(Number).filter((value) => value >= 1 && value <= 31)
    if (schedule.monthlyDays.length === 0) schedule.monthlyDays = [1]
    schedule.monthlyTime = `${two(hour)}:${two(min)}`
    return true
  }
  if (sec === '0' && week && week !== '*' && week !== '?') {
    schedule.kind = 'WEEKLY'
    schedule.weeklyDays = week.split(',').filter((item) => WEEK_LABELS[item])
    if (schedule.weeklyDays.length === 0) schedule.weeklyDays = ['MON']
    schedule.weeklyTime = `${two(hour)}:${two(min)}`
    return true
  }
  if (sec === '0' && day === '*' && (week === '?' || week === '*')) {
    schedule.kind = 'DAILY'
    schedule.dailyTime = `${two(hour)}:${two(min)}`
    return true
  }
  return false
}

/** 新建与编辑复用同一组件，路由切换时重新初始化。 */
watch(() => [route.name, route.params.id], () => void initialize(), { immediate: true })

async function initialize(): Promise<void> {
  initializing.value = true
  requestId = newRequestId()
  originalRecord.value = null
  selectedType.value = 'RELEASE_PUBLISH'
  form.deploymentConfigId = null
  form.buildConfigId = null
  form.branchName = ''
  branchRequestSeq += 1
  branchOptions.value = []
  branchError.value = ''
  loadingBranches.value = false
  form.hostIds = []
  form.content = ''
  form.description = ''
  form.keepCount = 3
  form.title = ''
  form.remark = ''
  form.enabled = true
  configOptions.value = []
  buildConfigs.value = []
  hostOptions.value = []
  schedule.kind = 'DAILY'
  schedule.dailyTime = '22:00'
  schedule.weeklyDays = ['MON']
  schedule.weeklyTime = '09:00'
  schedule.monthlyDays = [1]
  schedule.monthlyTime = '09:00'
  schedule.hourlyMinute = 0
  schedule.minuteInterval = 10
  schedule.secondInterval = 30
  void nextTick(() => formRef.value?.clearValidate())
  try {
    configOptions.value = await fetchReleaseConfigOptions()
    if (isEdit.value) {
      await loadEditRecord(editingId.value)
      return
    }
    if (configOptions.value.length === 0) {
      ElMessage.warning('暂无可用的发布配置，请先维护启用状态的配置')
    }
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, isEdit.value ? '加载定时任务失败' : '加载发布配置失败'))
  } finally {
    initializing.value = false
  }
}

/** 编辑模式：回显任务快照，业务配置只读，时间反解析到选择器。 */
async function loadEditRecord(id: number): Promise<void> {
  if (!Number.isFinite(id) || id <= 0) {
    ElMessage.warning('任务编号无效')
    goBack()
    return
  }
  const detail = await fetchScheduledTask(id)
  if (detail.status !== '待排队') {
    ElMessage.warning('仅待排队任务可以修改，当前状态：' + detail.statusLabel)
    goBack()
    return
  }
  originalRecord.value = detail
  breadcrumbStore.setLabel(breadcrumbKey, detail.taskNo)
  selectedType.value = detail.taskType === 'RELEASE_DELETE' ? 'RELEASE_DELETE' : 'RELEASE_PUBLISH'
  form.deploymentConfigId = detail.scopeId
  form.title = detail.title ?? ''
  form.remark = detail.remark ?? ''
  form.enabled = detail.enabled
  if (!applyCron(detail.cronExpression)) {
    ElMessage.warning('原执行规则较复杂，已回退为默认周期，请重新选择执行时间')
  }
}

/** 切换任务类型时清空专属字段，保留共用项。 */
function switchType(type: ScheduledTaskTypeCode): void {
  if (isEdit.value || selectedType.value === type) return
  selectedType.value = type
  form.deploymentConfigId = null
  form.buildConfigId = null
  form.branchName = ''
  branchRequestSeq += 1
  branchOptions.value = []
  branchError.value = ''
  loadingBranches.value = false
  form.hostIds = []
  form.content = ''
  form.description = ''
  form.keepCount = 3
  form.title = ''
  void nextTick(() => formRef.value?.clearValidate())
}

/** 选定发布配置后加载其启用主机与同应用构建配置，默认全选主机、选中首个启用构建配置。 */
watch(
  () => form.deploymentConfigId,
  async (configId) => {
    buildConfigs.value = []
    hostOptions.value = []
    form.hostIds = []
    form.buildConfigId = null
    if (!configId || isEdit.value) return
    const option = configOptions.value.find((item) => item.deploymentConfigId === configId)
    cascadeLoading.value = true
    try {
      const [hosts, builds] = await Promise.all([
        fetchReleaseConfigHosts(configId),
        option ? fetchBuildConfigs(option.applicationId, 1, 100, true) : Promise.resolve(null),
      ])
      hostOptions.value = hosts
      form.hostIds = hosts.map((host) => host.hostId)
      buildConfigs.value = (builds?.records ?? []).filter((item) => item.status === 1)
      if (buildConfigs.value.length > 0) form.buildConfigId = buildConfigs.value[0].id
    } catch (error) {
      ElMessage.error(getRequestErrorMessage(error, '加载发布配置关联选项失败'))
    } finally {
      cascadeLoading.value = false
    }
  },
)

/**
 * 选定打包配置后回填默认分支并加载远程分支列表，与发布申请体验一致。
 * 默认分支来自构建配置快照，先回填让输入框立即有值，无需等待远端返回；
 * 加载失败时保留手工输入（allow-create）作为兜底，用局部提示承接而不加全局遮罩。
 */
watch(
  () => form.buildConfigId,
  async (buildConfigId) => {
    const seq = ++branchRequestSeq
    branchOptions.value = []
    branchError.value = ''
    loadingBranches.value = false
    form.branchName = ''
    if (!buildConfigId || isEdit.value) return
    const config = buildConfigs.value.find((item) => item.id === buildConfigId)
    const defaultBranch = config?.defaultBranch?.trim() ?? ''
    form.branchName = defaultBranch
    loadingBranches.value = true
    try {
      const options = await fetchReleaseBuildConfigBranches(buildConfigId)
      if (seq !== branchRequestSeq) return
      branchOptions.value = options
      if (options.length === 0) {
        branchError.value = '当前构建配置未读取到远程分支，请检查仓库地址和凭证'
      }
    } catch (error) {
      if (seq !== branchRequestSeq) return
      branchError.value = getRequestErrorMessage(error, '读取远程分支失败，请检查构建配置中的仓库地址和凭证')
    } finally {
      if (seq === branchRequestSeq) loadingBranches.value = false
    }
  },
)

/** 一键全选/清空目标主机。 */
function toggleAllHosts(): void {
  form.hostIds = form.hostIds.length === hostOptions.value.length && hostOptions.value.length > 0
    ? []
    : hostOptions.value.map((host) => host.hostId)
}

/** 多选触发器的展开状态：每周、每月各一个。 */
const weeklyPanelVisible = ref(false)
const monthlyPanelVisible = ref(false)

/**
 * 按触发器实际宽度动态决定显示多少个 tag，剩余折叠成 +N，避免框内留白。
 * 每个 tag 估算 46px，预留箭头+清空按钮约 52px；ResizeObserver 观测宽度。
 */
const TAG_WIDTH = 54
const TRIGGER_RESERVE = 62
const weeklyTriggerWidth = ref(0)
const monthlyTriggerWidth = ref(0)

function makeTriggerBinder(widthRef: { value: number }, holder: { current: ResizeObserver | null }) {
  return (el: Element | ComponentPublicInstance | null): void => {
    holder.current?.disconnect()
    holder.current = null
    const node = el as HTMLElement | null
    if (!node || typeof ResizeObserver === 'undefined') return
    widthRef.value = node.clientWidth
    holder.current = new ResizeObserver((entries) => {
      widthRef.value = entries[0]?.contentRect.width ?? 0
    })
    holder.current.observe(node)
  }
}

const weeklyHolder: { current: ResizeObserver | null } = { current: null }
const monthlyHolder: { current: ResizeObserver | null } = { current: null }
const bindWeeklyRef = makeTriggerBinder(weeklyTriggerWidth, weeklyHolder)
const bindMonthlyRef = makeTriggerBinder(monthlyTriggerWidth, monthlyHolder)

onBeforeUnmount(() => {
  weeklyHolder.current?.disconnect()
  monthlyHolder.current?.disconnect()
})

function visibleTagCount(width: number, total: number): number {
  if (total === 0 || width <= 0) return total
  return Math.max(1, Math.min(total, Math.floor((width - TRIGGER_RESERVE) / TAG_WIDTH)))
}

/** tag 按触发器宽度动态显示，剩余折叠 +N；月份保持升序。 */
const weeklyVisibleDays = computed(() => schedule.weeklyDays.slice(0, visibleTagCount(weeklyTriggerWidth.value, schedule.weeklyDays.length)))
const weeklyHiddenCount = computed(() => Math.max(0, schedule.weeklyDays.length - weeklyVisibleDays.value.length))
const monthlyVisibleDays = computed(() => [...schedule.monthlyDays].sort((a, b) => a - b).slice(0, visibleTagCount(monthlyTriggerWidth.value, schedule.monthlyDays.length)))
const monthlyHiddenCount = computed(() => Math.max(0, schedule.monthlyDays.length - monthlyVisibleDays.value.length))

/** 每周星期：切换 / 全选 / 清空。 */
function toggleWeeklyDay(day: string): void {
  schedule.weeklyDays = schedule.weeklyDays.includes(day)
    ? schedule.weeklyDays.filter((item) => item !== day)
    : WEEK_OPTIONS.map((item) => item.value).filter((value) => value === day || schedule.weeklyDays.includes(value))
}
function selectAllWeeklyDays(): void {
  schedule.weeklyDays = WEEK_OPTIONS.map((item) => item.value)
}
function clearWeeklyDays(): void {
  schedule.weeklyDays = []
}

/** 每月日期：切换 / 全选 / 清空。 */
function toggleMonthlyDay(day: number): void {
  schedule.monthlyDays = schedule.monthlyDays.includes(day)
    ? schedule.monthlyDays.filter((item) => item !== day).sort((a, b) => a - b)
    : [...schedule.monthlyDays, day].sort((a, b) => a - b)
}
function selectAllMonthlyDays(): void {
  schedule.monthlyDays = MONTH_DAYS.map((item) => item.value)
}
function clearMonthlyDays(): void {
  schedule.monthlyDays = []
}

/** 发布配置展示名，编辑时原配置可能已停用而不在下拉中。 */
const configLabel = computed(() => {
  const option = configOptions.value.find((item) => item.deploymentConfigId === form.deploymentConfigId)
  return option ? `${option.configName}（${option.applicationName} / ${option.environmentName}）` : `发布配置 #${form.deploymentConfigId ?? '-'}`
})

/** 保存：沿用原有创建/更新接口与 payload 结构，仅 Cron 由选择器生成。 */
async function submit(): Promise<void> {
  if (submitting.value) return
  try {
    await formRef.value?.validate()
  } catch {
    return
  }
  const cron = cronExpression.value
  if (cron.trim().split(/\s+/).length !== 6) {
    ElMessage.warning('请完整选择执行时间')
    return
  }
  if (schedule.kind === 'MONTHLY' && schedule.monthlyDays.length === 0) {
    ElMessage.warning('请至少选择一个每月执行日期')
    return
  }
  submitting.value = true
  try {
    if (isEdit.value) {
      await updateScheduledTask(editingId.value, {
        cronExpression: cron,
        title: form.title,
        remark: form.remark || null,
        enabled: form.enabled,
      })
      ElMessage.success('定时任务已更新')
    } else if (isPublish.value) {
      await createScheduledPublishTask({
        requestId,
        deploymentConfigId: form.deploymentConfigId!,
        buildConfigId: form.buildConfigId!,
        branchName: form.branchName.trim(),
        hostIds: [...form.hostIds],
        cronExpression: cron,
        content: form.content || null,
        description: form.description || null,
        title: form.title || null,
        remark: form.remark || null,
        enabled: form.enabled,
      })
      ElMessage.success('定时发布任务已创建')
    } else {
      await createScheduledDeleteTask({
        requestId,
        deploymentConfigId: form.deploymentConfigId!,
        keepCount: form.keepCount,
        cronExpression: cron,
        title: form.title || null,
        remark: form.remark || null,
        enabled: form.enabled,
      })
      ElMessage.success('定时删除任务已创建')
    }
    goBack()
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, isEdit.value ? '修改定时任务失败' : '创建定时任务失败'))
  } finally {
    submitting.value = false
  }
}

function goBack(): void {
  backToParent()
}
</script>

<template>
  <main v-loading="initializing" class="task-form-page">
    <header class="form-page-header">
      <el-button :icon="ArrowLeft" text @click="goBack">返回定时任务</el-button>
    </header>

    <section class="form-section">
      <h2>{{ isEdit ? '修改定时任务' : '新建定时任务' }}</h2>
      <p v-if="isEdit">任务类型与发布配置创建后不可变更，可调整执行时间、标题与备注。</p>
      <p v-else>选择任务类型与业务配置，再用下方选择器指定执行时间；无需手写时间表达式。</p>

      <div class="form-content">
        <el-form ref="formRef" :model="form" :rules="rules" label-position="top" class="inner-form" @submit.prevent>
        <div class="field-block">
          <h3 class="block-title">任务类型</h3>
          <div v-if="isEdit" class="locked-type">
            <el-tag type="info" effect="plain">{{ isPublish ? '定时发布' : '定时删除' }}</el-tag>
            <span class="field-hint">创建后不可变更</span>
          </div>
          <div v-else class="type-selector">
            <button
              v-for="card in TYPE_CARDS"
              :key="card.code"
              type="button"
              class="type-card"
              :class="{ active: selectedType === card.code }"
              :aria-pressed="selectedType === card.code"
              @click="switchType(card.code)"
            >
              <el-icon class="type-card-icon"><component :is="card.icon" /></el-icon>
              <span class="type-card-text">
                <strong>{{ card.title }}</strong>
                <small>{{ card.desc }}</small>
              </span>
            </button>
          </div>
        </div>

        <div class="field-block">
          <h3 class="block-title">基本信息</h3>
          <el-form-item label="任务标题" prop="title">
            <el-input v-model="form.title" maxlength="128" placeholder="请输入任务标题，如每日生产发布" />
          </el-form-item>
          <el-form-item label="是否启用">
            <div class="switch-field">
              <el-switch v-model="form.enabled" />
              <span class="switch-label">{{ form.enabled ? '启用' : '停用' }}</span>
              <span class="switch-tip">停用后该任务不再按周期触发，随时可再次启用</span>
            </div>
          </el-form-item>
        </div>

        <div class="field-block">
          <h3 class="block-title">{{ isPublish ? '发布配置' : '清理配置' }}</h3>
          <div v-if="isEdit" class="readonly-summary">
            <div><span>任务编号</span><strong>{{ originalRecord?.taskNo }}</strong></div>
            <div><span>发布配置</span><strong>{{ configLabel }}</strong></div>
          </div>
          <template v-else>
            <el-form-item label="发布配置" prop="deploymentConfigId">
              <el-select
                v-model="form.deploymentConfigId"
                filterable
                placeholder="选择发布配置（应用 / 环境）"
                :loading="optionsLoading"
                class="full-width"
              >
                <el-option
                  v-for="option in configOptions"
                  :key="option.deploymentConfigId"
                  :label="`${option.configName}（${option.applicationName} / ${option.environmentName}）`"
                  :value="option.deploymentConfigId"
                />
              </el-select>
            </el-form-item>
            <template v-if="isPublish">
              <div class="form-grid">
                <el-form-item label="打包配置" prop="buildConfigId">
                  <el-select
                    v-model="form.buildConfigId"
                    filterable
                    placeholder="选择启用状态的打包配置"
                    :loading="cascadeLoading"
                    class="full-width"
                  >
                    <el-option v-for="config in buildConfigs" :key="config.id" :label="config.configName" :value="config.id" />
                  </el-select>
                </el-form-item>
                <el-form-item label="打包分支" prop="branchName">
                  <el-select
                    v-model="form.branchName"
                    class="full-width"
                    filterable
                    allow-create
                    default-first-option
                    clearable
                    :loading="loadingBranches"
                    loading-text="正在读取远程分支"
                    placeholder="选择构建配置后自动加载远程分支"
                  >
                    <el-option v-for="branch in branchOptions" :key="branch" :label="branch" :value="branch" />
                  </el-select>
                  <div v-if="branchError" class="field-hint branch-hint">{{ branchError }}</div>
                </el-form-item>
              </div>
              <el-form-item label="目标主机" prop="hostIds">
                <div class="host-field">
                  <el-select
                    v-model="form.hostIds"
                    multiple
                    filterable
                    collapse-tags
                    collapse-tags-tooltip
                    placeholder="默认取发布配置全部启用主机"
                    class="full-width"
                  >
                    <el-option
                      v-for="host in hostOptions"
                      :key="host.hostId"
                      :label="`${host.hostName}（${host.hostAddress}）`"
                      :value="host.hostId"
                    />
                  </el-select>
                  <el-button link type="primary" @click="toggleAllHosts">
                    {{ form.hostIds.length === hostOptions.length && hostOptions.length > 0 ? '清空' : '全选' }}
                  </el-button>
                </div>
                <div class="field-hint">已选 {{ form.hostIds.length }} / {{ hostOptions.length }} 台，可只勾选部分主机缩小发布范围</div>
              </el-form-item>
              <el-form-item label="发布内容">
                <el-input v-model="form.content" type="textarea" :rows="2" maxlength="1000" placeholder="选填，作为每次生成申请的发布内容" />
              </el-form-item>
              <el-form-item label="发布说明">
                <el-input v-model="form.description" type="textarea" :rows="2" maxlength="1000" placeholder="选填，作为每次生成申请的发布说明" />
              </el-form-item>
            </template>
            <el-form-item v-else label="保留份数" prop="keepCount">
              <el-input-number v-model="form.keepCount" :min="1" :max="1000" step="1" controls-position="right" />
              <div class="field-hint">到期时若该发布配置下记录份数不超过此值，则不删除任何内容</div>
            </el-form-item>
          </template>
        </div>

        <div class="field-block">
          <h3 class="block-title">执行时间</h3>
          <p class="block-hint">选择执行周期与数值，系统自动生成时间规则；错过的时间点不补跑。</p>
          <div class="schedule-grid">
            <div class="schedule-item schedule-item--fixed">
              <label class="schedule-label">执行周期</label>
              <el-select v-model="schedule.kind" class="full-width">
                <el-option v-for="option in KIND_OPTIONS" :key="option.value" :label="option.label" :value="option.value" />
              </el-select>
              <div class="field-hint">{{ KIND_OPTIONS.find((item) => item.value === schedule.kind)?.desc }}</div>
            </div>

            <div v-if="schedule.kind === 'DAILY'" class="schedule-item schedule-item--time">
              <label class="schedule-label">每天执行时刻</label>
              <el-time-picker v-model="schedule.dailyTime" format="HH:mm" value-format="HH:mm" placeholder="选择时刻" class="full-width" />
            </div>

            <template v-if="schedule.kind === 'WEEKLY'">
              <div class="schedule-item schedule-item--grow">
                <label class="schedule-label">执行星期（可多选）</label>
                <el-popover
                  v-model:visible="weeklyPanelVisible"
                  placement="bottom-start"
                  :width="300"
                  trigger="click"
                  popper-class="month-day-popper"
                >
                  <template #reference>
                    <div :ref="bindWeeklyRef" class="month-day-trigger">
                      <template v-if="schedule.weeklyDays.length === 0">
                        <span class="month-day-placeholder">请选择星期</span>
                      </template>
                      <template v-else>
                        <el-tag
                          v-for="day in weeklyVisibleDays"
                          :key="day"
                          size="small"
                          type="info"
                          effect="light"
                          closable
                          disable-transitions
                          @close="toggleWeeklyDay(day)"
                          @click.stop
                        >{{ WEEK_OPTIONS.find((item) => item.value === day)?.label ?? day }}</el-tag>
                        <el-tag v-if="weeklyHiddenCount > 0" size="small" type="info" effect="light" disable-transitions>+{{ weeklyHiddenCount }}</el-tag>
                        <el-icon class="month-day-clear" @click.stop="clearWeeklyDays"><CircleClose /></el-icon>
                      </template>
                      <el-icon class="month-day-trigger-arrow"><ArrowDown /></el-icon>
                    </div>
                  </template>
                  <div class="month-day-panel">
                    <div class="month-day-panel-head">
                      <span class="month-day-panel-title">选择执行星期</span>
                      <div class="month-day-panel-ops">
                        <el-button link type="primary" size="small" @click="selectAllWeeklyDays">全选</el-button>
                        <el-button link size="small" @click="clearWeeklyDays">清空</el-button>
                      </div>
                    </div>
                    <div class="month-day-week-grid">
                      <button
                        v-for="day in WEEK_OPTIONS"
                        :key="day.value"
                        type="button"
                        class="month-day-cell"
                        :class="{ active: schedule.weeklyDays.includes(day.value) }"
                        @click="toggleWeeklyDay(day.value)"
                      >{{ day.label }}</button>
                    </div>
                    <div class="month-day-panel-foot">
                      <span class="month-day-selected">已选 {{ schedule.weeklyDays.length }} 天</span>
                      <el-button type="primary" size="small" @click="weeklyPanelVisible = false">完成</el-button>
                    </div>
                  </div>
                </el-popover>
                <div class="field-hint">选择一周中的一天或多天，到点均会执行</div>
              </div>
              <div class="schedule-item schedule-item--time">
                <label class="schedule-label">执行时刻</label>
                <el-time-picker v-model="schedule.weeklyTime" format="HH:mm" value-format="HH:mm" placeholder="选择时刻" class="full-width" />
              </div>
            </template>

            <template v-if="schedule.kind === 'MONTHLY'">
              <div class="schedule-item schedule-item--grow">
                <label class="schedule-label">每月日期（可多选）</label>
                <el-popover
                  v-model:visible="monthlyPanelVisible"
                  placement="bottom-start"
                  :width="360"
                  trigger="click"
                  popper-class="month-day-popper"
                >
                  <template #reference>
                    <div :ref="bindMonthlyRef" class="month-day-trigger">
                      <template v-if="schedule.monthlyDays.length === 0">
                        <span class="month-day-placeholder">请选择日期</span>
                      </template>
                      <template v-else>
                        <el-tag
                          v-for="day in monthlyVisibleDays"
                          :key="day"
                          size="small"
                          type="info"
                          effect="light"
                          closable
                          disable-transitions
                          @close="toggleMonthlyDay(day)"
                          @click.stop
                        >{{ day }} 日</el-tag>
                        <el-tag v-if="monthlyHiddenCount > 0" size="small" type="info" effect="light" disable-transitions>+{{ monthlyHiddenCount }}</el-tag>
                        <el-icon class="month-day-clear" @click.stop="clearMonthlyDays"><CircleClose /></el-icon>
                      </template>
                      <el-icon class="month-day-trigger-arrow"><ArrowDown /></el-icon>
                    </div>
                  </template>
                  <div class="month-day-panel">
                    <div class="month-day-panel-head">
                      <span class="month-day-panel-title">选择执行日期（1 - 31 日）</span>
                      <div class="month-day-panel-ops">
                        <el-button link type="primary" size="small" @click="selectAllMonthlyDays">全选</el-button>
                        <el-button link size="small" @click="clearMonthlyDays">清空</el-button>
                      </div>
                    </div>
                    <div class="month-day-grid">
                      <button
                        v-for="day in MONTH_DAYS"
                        :key="day.value"
                        type="button"
                        class="month-day-cell"
                        :class="{ active: schedule.monthlyDays.includes(day.value) }"
                        :aria-pressed="schedule.monthlyDays.includes(day.value)"
                        @click="toggleMonthlyDay(day.value)"
                      >{{ day.value }}</button>
                    </div>
                    <div class="month-day-panel-foot">
                      <span class="month-day-selected">已选 {{ schedule.monthlyDays.length }} 天</span>
                      <el-button type="primary" size="small" @click="monthlyPanelVisible = false">完成</el-button>
                    </div>
                  </div>
                </el-popover>
                <div class="field-hint">点击日期选择，可多选；到点均会执行</div>
              </div>
              <div class="schedule-item schedule-item--time">
                <label class="schedule-label">执行时刻</label>
                <el-time-picker v-model="schedule.monthlyTime" format="HH:mm" value-format="HH:mm" placeholder="选择时刻" class="full-width" />
              </div>
            </template>

            <div v-if="schedule.kind === 'HOURLY'" class="schedule-item schedule-item--fixed">
              <label class="schedule-label">第几分钟</label>
              <el-select v-model="schedule.hourlyMinute" class="full-width">
                <el-option v-for="minute in 60" :key="minute - 1" :label="`第 ${minute - 1} 分钟`" :value="minute - 1" />
              </el-select>
            </div>

            <div v-if="schedule.kind === 'MINUTELY'" class="schedule-item schedule-item--fixed">
              <label class="schedule-label">间隔分钟</label>
              <el-input-number v-model="schedule.minuteInterval" :min="1" :max="59" step="1" controls-position="right" class="full-width" />
            </div>

            <div v-if="schedule.kind === 'SECONDLY'" class="schedule-item schedule-item--fixed">
              <label class="schedule-label">间隔秒数</label>
              <el-input-number v-model="schedule.secondInterval" :min="1" :max="59" step="1" controls-position="right" class="full-width" />
            </div>
          </div>
          <div class="schedule-preview">
            <el-icon><Plus /></el-icon>
            <span>按以上选择，任务将{{ scheduleDescription }}。</span>
          </div>
        </div>

        <div class="field-block">
          <h3 class="block-title">备注</h3>
          <el-form-item label="备注" class="remark-item">
            <el-input
              v-model="form.remark"
              type="textarea"
              :rows="4"
              maxlength="500"
              show-word-limit
              placeholder="选填，说明该任务的用途"
            />
          </el-form-item>
        </div>

        </el-form>
      </div>
    </section>

    <footer class="form-actions">
      <el-button @click="goBack">取消</el-button>
      <el-button type="primary" :loading="submitting" @click="submit">
        {{ isEdit ? '保存修改' : '创建任务' }}
      </el-button>
    </footer>
  </main>
</template>

<style scoped>
.task-form-page { min-height: calc(100vh - 64px); padding: 24px 32px 44px; }
.form-page-header { margin: 0 0 14px; }
.form-section { max-width: 960px; margin: 0 auto 18px; padding: 24px 28px; border: 1px solid #e5eaf2; border-radius: 8px; background: #fff; }
.form-section h2 { margin: 0; color: #172033; font-size: 18px; }
.form-section > p { margin: 7px 0 22px; color: #718096; font-size: 13px; }
.field-block { margin-bottom: 22px; }
.field-block:last-child { margin-bottom: 0; }
.block-title { margin: 0 0 12px; padding-left: 9px; border-left: 3px solid #409eff; font-size: 13px; font-weight: 600; line-height: 16px; color: #172033; }
.block-hint { margin: -4px 0 12px; color: #718096; font-size: 12px; }
.inner-form :deep(.el-form-item) { margin-bottom: 14px; }
.inner-form :deep(.el-form-item__label) { padding-bottom: 4px; font-weight: 500; color: #475569; }
.full-width { width: 100%; }
.type-selector { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; }
.type-card { display: flex; align-items: center; gap: 12px; padding: 14px 16px; border: 1px solid #dfe5ee; border-radius: 10px; background: #fff; text-align: left; cursor: pointer; transition: border-color 0.15s, background 0.15s, box-shadow 0.15s; }
.type-card:hover { border-color: #a3c6ff; background: #f8fbff; }
.type-card.active { border-color: #409eff; background: #f0f7ff; box-shadow: 0 0 0 1px #409eff inset; }
.type-card-icon { display: flex; align-items: center; justify-content: center; flex: 0 0 34px; width: 34px; height: 34px; border-radius: 8px; background: #eef2f8; color: #64748b; font-size: 17px; }
.type-card.active .type-card-icon { background: #409eff; color: #fff; }
.type-card-text { display: grid; gap: 3px; min-width: 0; }
.type-card-text strong { font-size: 14px; color: #172033; }
.type-card-text small { font-size: 12px; color: #94a3b8; line-height: 1.4; }
.locked-type, .readonly-summary { display: flex; align-items: center; gap: 10px; padding: 10px 14px; border-radius: 8px; background: #f8fafc; }
.readonly-summary { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px 24px; }
.readonly-summary > div { display: grid; grid-template-columns: 74px minmax(0, 1fr); gap: 10px; font-size: 13px; }
.readonly-summary span { color: #94a3b8; }
.readonly-summary strong { color: #172033; font-weight: 500; overflow-wrap: anywhere; }
.form-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 0 16px; }
.host-field { display: flex; align-items: center; gap: 10px; width: 100%; }
.field-hint { margin-top: 6px; color: #94a3b8; font-size: 12px; line-height: 1.5; }
.field-hint.branch-hint { color: #e6a23c; }
/* 校验错误提示改为文档流内展示：Element Plus 默认 absolute + left:0 会压住下一个字段 label，
   且不受带帮助图标字段 content 的 12px 左缩进影响，导致提示比输入框靠左。static 后继承 padding 与输入框对齐。 */
.inner-form :deep(.el-form-item__error) {
  position: static;
  top: auto;
  left: auto;
  display: block;
  width: 100%;
  padding-top: 4px;
  margin: 0;
  font-size: 12px;
  line-height: 1.5;
}
/* 上方带帮助图标的字段 content 有 12px 左缩进，这里只同步左缩进；右边缘与上面字段一致（不缩进）。 */
.schedule-grid { display: flex; align-items: flex-start; gap: 16px; width: calc(100% - 12px); margin: 0 0 0 12px; min-width: 0; box-sizing: border-box; }
.schedule-item { display: grid; align-content: start; min-width: 0; }
.schedule-item--fixed { flex: 0 0 190px; min-width: 0; }
.schedule-item--time { flex: 0 0 190px; min-width: 0; }
.schedule-item--grow { flex: 1 1 0; min-width: 0; }
/* 控件自身的 min-width 会把 flex 列撑宽、把执行时刻挤出容器，统一约束为跟随父级宽度。 */
.schedule-grid :deep(.el-select),
.schedule-grid :deep(.el-date-editor) { width: 100%; min-width: 0; max-width: 100%; box-sizing: border-box; }
.schedule-label { margin-bottom: 6px; color: #475569; font-size: 13px; font-weight: 500; }
.month-day-trigger { position: relative; display: flex; flex-wrap: nowrap; align-items: center; gap: 4px; width: 100%; min-width: 0; max-width: 100%; box-sizing: border-box; height: 32px; padding: 3px 54px 3px 8px; border: 1px solid #dcdfe6; border-radius: 4px; background: #fff; cursor: pointer; transition: border-color 0.15s; overflow: hidden; }
.month-day-trigger:hover { border-color: #409eff; }
.month-day-placeholder { color: #a8abb2; font-size: 14px; white-space: nowrap; }
/* 清空与展开箭头固定在触发器最右侧，不随 tag 换行移动。 */
.month-day-trigger-arrow { position: absolute; right: 8px; top: 50%; transform: translateY(-50%); margin: 0; color: #a8abb2; font-size: 12px; flex: 0 0 auto; }
.month-day-clear { position: absolute; right: 28px; top: 50%; transform: translateY(-50%); margin: 0; color: #a8abb2; font-size: 14px; flex: 0 0 auto; cursor: pointer; transition: color 0.15s; }
.month-day-clear:hover { color: #f56c6c; }
.remark-item :deep(.el-textarea__inner) { line-height: 1.6; }
.switch-field { display: flex; align-items: center; gap: 12px; min-height: 32px; flex-wrap: wrap; }
.switch-label { font-size: 14px; font-weight: 500; color: #172033; }
.switch-tip { font-size: 12px; color: #94a3b8; }
.schedule-preview { display: flex; align-items: center; gap: 8px; margin: 16px 0 0 12px; padding: 10px 14px; border: 1px solid #d9ecff; border-radius: 8px; background: #f0f7ff; color: #1d4ed8; font-size: 13px; }
.schedule-preview .el-icon { font-size: 15px; }
.form-actions { display: flex; justify-content: flex-end; max-width: 960px; margin: 0 auto; gap: 12px; }
@media (max-width: 760px) {
  .task-form-page { padding: 16px; }
  .form-section { padding: 20px 16px; }
  .type-selector, .form-grid, .readonly-summary { grid-template-columns: 1fr; }
  .schedule-grid { flex-direction: column; justify-content: flex-start; }
  .schedule-item--fixed, .schedule-item--time, .schedule-item--grow { flex: 1 1 auto; width: 100%; min-width: 0; }
  .schedule-preview { flex-wrap: wrap; }
}
</style>

<style>
/* 每月日期面板内容由 el-popover 传送到 body，scoped 样式不生效，用 popper-class 单独定义。 */
.month-day-popper .month-day-panel { padding: 4px; }
.month-day-popper .month-day-panel-head { display: flex; align-items: center; justify-content: space-between; margin-bottom: 10px; padding: 0 2px; }
.month-day-popper .month-day-panel-title { color: #475569; font-size: 13px; font-weight: 600; }
.month-day-popper .month-day-panel-ops { display: flex; gap: 6px; }
.month-day-popper .month-day-grid { display: grid; grid-template-columns: repeat(7, 1fr); gap: 6px; }
.month-day-popper .month-day-week-grid { display: grid; grid-template-columns: repeat(4, 1fr); gap: 8px; }
.month-day-popper .month-day-cell { height: 34px; border: 1px solid #e4e7ed; border-radius: 6px; background: #fff; color: #475569; font-size: 13px; cursor: pointer; transition: border-color 0.15s, background 0.15s, color 0.15s; }
.month-day-popper .month-day-cell:hover { border-color: #409eff; color: #409eff; }
.month-day-popper .month-day-cell.active { border-color: #409eff; background: #409eff; color: #fff; font-weight: 600; }
.month-day-popper .month-day-panel-foot { display: flex; align-items: center; justify-content: space-between; margin-top: 10px; padding-top: 10px; border-top: 1px solid #f0f2f5; }
.month-day-popper .month-day-selected { color: #94a3b8; font-size: 12px; }
</style>
