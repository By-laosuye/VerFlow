<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { ArrowLeft, Loading, QuestionFilled, WarningFilled } from '@element-plus/icons-vue'
import { getRequestErrorMessage } from '@/api/http'
import { useAuthStore } from '@/stores/auth'
import { useBreadcrumbStore } from '@/stores/breadcrumb'
import { useBreadcrumbBack } from '@/composables/useBreadcrumbBack'
import { getBreadcrumbLabelKey } from '@/utils/breadcrumb'
import { formatDateTime } from '@/utils/format'
import {
  createReleaseApplication,
  executeReleaseApplication,
  fetchReleaseApplication,
  fetchReleaseConfigHosts,
  fetchReleaseConfigOptions,
  fetchReleaseNoteDraft,
  updateReleaseApplication,
} from '@/api/release'
import type {
  ReleaseApplication,
  ReleaseConfigOption,
  ReleaseHostSnapshot,
  ReleaseNoteDraft,
  ReleasePackageSelection,
  ReleasePackageSourceType,
  ReleaseApplicationUpdatePayload,
} from '@/api/release'
import ReleaseConfirmDialog from './ReleaseConfirmDialog.vue'
import ReleasePackageSelector from './ReleasePackageSelector.vue'

/**
 * 发布申请表单页,新建与编辑共用同一套表单。
 * 编辑模式按路由 ID 回显原申请快照,发布配置与发布包只读,仅发布范围和说明可改；
 * 支持“保存待执行”与“提交并执行”两种提交方式,后者保存后立即发起一次发布。
 *
 * @author laosuye
 */
const router = useRouter()
const route = useRoute()
const authStore = useAuthStore()
const breadcrumbStore = useBreadcrumbStore()
const { goBack: backToParent } = useBreadcrumbBack()
const breadcrumbKey = getBreadcrumbLabelKey(route) ?? ''

/** 当前是否为编辑模式:编辑页与新建页共用组件,通过路由名称区分。 */
const isEdit = computed(() => route.name === 'release-application-edit')
/** 编辑模式下的发布申请主键。 */
const editingId = computed(() => Number(route.params.id))
/** 编辑模式回显的原申请快照,用于展示版本、操作人等不可编辑信息。 */
const originalRecord = ref<ReleaseApplication | null>(null)

/** 表单实例。 */
const formRef = ref<FormInstance>()
/** 页面初始化状态。 */
const initializing = ref(false)
/** 保存中状态。 */
const submitting = ref(false)
/** 发布主机加载状态。 */
const loadingHosts = ref(false)
/** 启用状态的发布配置选项。 */
const configOptions = ref<ReleaseConfigOption[]>([])
/** 当前发布配置可选的启用主机。 */
const hostOptions = ref<ReleaseHostSnapshot[]>([])
/** 当前选中的发布配置主键。 */
const selectedConfigId = ref<number | null>(null)
/** 发布包来源选择结果。 */
const packageSelection = ref<ReleasePackageSelection>(emptyPackageSelection())
/** 发布包选择器重建标识,切换配置时重置其内部来源状态。 */
const selectorKey = ref(0)
/** 编辑页传入选择器的原始包快照,固定不变,避免被当前选择覆盖后误判为未换包。 */
const initialPackageSelection = ref<ReleasePackageSelection | null>(null)
/** 发布前确认弹窗可见状态。 */
const confirmVisible = ref(false)
/** 用当前表单构造的发布预览，确认通过后才真正保存。 */
const confirmRecord = ref<ReleaseApplication | null>(null)

/** 表单数据。 */
const form = reactive({
  configPath: [] as number[],
  hostIds: [] as number[],
  content: '',
  description: '',
  rollbackDescription: '',
})

/** 发布说明草稿生成中状态。 */
const draftLoading = ref(false)
/** 已应用草稿的来源与提交条数展示文案。 */
const draftSourceLabel = ref('')
/** 已应用草稿的提交条数：0 条时正文为空，来源标签降级为灰色避免误以为已生成内容。 */
const draftCommitCount = ref(0)
/** 草稿的范围提示或生成失败提示。 */
const draftWarning = ref('')
/** 仅当发布内容仍为空（用户还没手工补充）时提示，填了内容就不再打扰。 */
const showContentWarning = computed(() => Boolean(draftWarning.value.trim()) && !form.content.trim())
/** 待应用的草稿：说明字段已有内容时不自动覆盖,由用户确认后再写入。 */
const pendingDraft = ref<ReleaseNoteDraft | null>(null)
/**
 * 最近一次自动填充到表单的说明内容。
 * 用于区分「用户自己写的」和「上次自动生成的」：切换分支后若内容仍是这份自动填充结果，
 * 说明用户没动过，直接覆盖成新草稿即可，不必再让他手动点一次应用。
 */
let autoFilledNote: { content: string; description: string; rollbackDescription: string } | null = null
/** 已排入防抖队列、尚未真正发起草稿生成；此时提交同样会漏掉新说明。 */
const draftQueued = ref(false)
/** 发布说明生成中（含防抖等待）：此时提交只会保存旧说明，提交按钮需要暂时禁用。 */
const noteDrafting = computed(() => draftLoading.value || draftQueued.value)
/** 草稿请求序号：切换分支或配置后丢弃先发后到的过期响应。 */
let draftRequestSeq = 0
/** 最近一次已发起生成的「构建配置:分支」，避免同一组合被重复请求。 */
let lastDraftKey = ''
/** 草稿生成的防抖句柄：连续切换分支时只保留最后一次。 */
let draftTimer: number | undefined
/** 切换分支到发起生成的防抖间隔，短到用户无感、又能滤掉连续点击。 */
const DRAFT_DEBOUNCE_MILLIS = 300

/** 当前选中的发布配置。 */
const selectedConfig = computed(
  () => configOptions.value.find((option) => option.deploymentConfigId === selectedConfigId.value) ?? null,
)

/** 环境 → 应用 → 发布配置 三级级联数据。 */
const cascaderOptions = computed(() => {
  const environments = new Map<
    number,
    { value: number; label: string; children: { value: number; label: string; children: { value: number; label: string }[] }[] }
  >()
  for (const option of configOptions.value) {
    let environment = environments.get(option.environmentId)
    if (!environment) {
      environment = { value: option.environmentId, label: option.environmentName, children: [] }
      environments.set(option.environmentId, environment)
    }
    let application = environment.children.find((item) => item.value === option.applicationId)
    if (!application) {
      application = {
        value: option.applicationId,
        label: `${option.applicationName}(${option.applicationType})`,
        children: [],
      }
      environment.children.push(application)
    }
    application.children.push({ value: option.deploymentConfigId, label: option.configName })
  }
  return Array.from(environments.values())
})

/** 表单校验规则,发布包在保存时单独校验。 */
const rules: FormRules = {
  configPath: [{ required: true, message: '请选择发布配置', trigger: 'change' }],
  hostIds: [{ type: 'array', required: true, message: '请至少选择一台发布主机', trigger: 'change' }],
}

/**
 * 判断发布包是否真的被改动：回显值与原快照相同视为未换包。
 * 上传包回显时令牌为空,只有重新上传后才算变更；历史包原快照未保存 ID,只有新选了具体包才算变更。
 */
const packageChanged = computed(() => {
  const original = originalRecord.value
  if (!isEdit.value || !original) return false
  const selection = packageSelection.value
  if (selection.sourceType !== original.packageSourceType) return true
  if (selection.sourceType === 'UPLOAD') return Boolean(selection.uploadToken)
  if (selection.sourceType === 'BUILD_ARTIFACT') return selection.artifactId !== original.artifactId
  if (selection.sourceType === 'HISTORY') return Boolean(selection.historyReleaseApplicationId)
  return selection.buildConfigId !== original.buildConfigId
    || selection.branchName !== original.branchName
    || selection.commitId !== original.commitId
})

// 新建与编辑复用同一组件,路由切换时重新初始化,避免上一次表单状态残留。
watch(() => [route.name, route.params.id], () => void initialize(), { immediate: true })

/** 进入页面时重置表单并加载可选的发布配置,编辑模式继续加载原申请快照。 */
async function initialize(): Promise<void> {
  initializing.value = true
  originalRecord.value = null
  initialPackageSelection.value = null
  packageSelection.value = emptyPackageSelection()
  form.configPath = []
  form.hostIds = []
  form.content = ''
  form.description = ''
  form.rollbackDescription = ''
  draftRequestSeq += 1
  lastDraftKey = ''
  if (draftTimer !== undefined) {
    window.clearTimeout(draftTimer)
    draftTimer = undefined
  }
  draftLoading.value = false
  draftQueued.value = false
  draftSourceLabel.value = ''
  draftCommitCount.value = 0
  draftWarning.value = ''
  pendingDraft.value = null
  autoFilledNote = null
  selectedConfigId.value = null
  hostOptions.value = []
  configOptions.value = []
  selectorKey.value += 1
  try {
    configOptions.value = await fetchReleaseConfigOptions()
    if (isEdit.value) {
      await loadEditRecord(editingId.value)
      return
    }
    if (configOptions.value.length === 0) {
      ElMessage.warning('暂无可用的发布配置,请先在发布配置中维护启用状态的配置')
    }
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, isEdit.value ? '加载发布申请失败' : '加载发布配置失败'))
  } finally {
    initializing.value = false
  }
}

/** 编辑模式:按申请主键回显发布配置、发布范围、发布包与三类说明。 */
async function loadEditRecord(id: number): Promise<void> {
  if (!Number.isFinite(id) || id <= 0) {
    ElMessage.warning('发布申请编号无效')
    goBack()
    return
  }
  const detail = await fetchReleaseApplication(id)
  if (detail.status !== '待排队') {
    ElMessage.warning('仅待排队的发布申请可以编辑，当前状态：' + detail.statusLabel)
    goBack()
    return
  }
  originalRecord.value = detail
  breadcrumbStore.setLabel(breadcrumbKey, detail.versionNo)
  // 必须在改动 selectedConfigId 之前灌入发布包快照：子组件监听配置变化触发回显，
  // 若快照晚于配置到达，回显逻辑会拿到空值导致原发布包显示为空。
  packageSelection.value = toPackageSelection(detail)
  initialPackageSelection.value = { ...packageSelection.value }

  // 原配置可能已停用而不在新建选项中,补一条临时选项保证编辑页仍可完整回显。
  let option = configOptions.value.find((item) => item.deploymentConfigId === detail.deploymentConfigId)
  if (!option) {
    option = {
      deploymentConfigId: detail.deploymentConfigId,
      configName: detail.deploymentConfigName ?? '原发布配置',
      applicationId: detail.applicationId,
      applicationName: detail.applicationName,
      applicationType: detail.applicationType,
      environmentId: detail.environmentId,
      environmentName: detail.environmentName,
      databaseConfigId: detail.databaseConfigId,
      databaseConfigName: detail.databaseConfigName,
      enabledHostCount: detail.hostCount,
    }
    configOptions.value = [...configOptions.value, option]
  }
  form.configPath = [detail.environmentId, detail.applicationId, detail.deploymentConfigId]
  selectedConfigId.value = detail.deploymentConfigId

  loadingHosts.value = true
  try {
    const hosts = await fetchReleaseConfigHosts(detail.deploymentConfigId)
    const ids = new Set(hosts.map((host) => host.hostId))
    const missing = detail.hosts.filter((host) => !ids.has(host.hostId))
    hostOptions.value = [...hosts, ...missing]
  } catch (error) {
    hostOptions.value = [...detail.hosts]
    ElMessage.error(getRequestErrorMessage(error, '加载发布主机失败，已按原申请快照回显'))
  } finally {
    loadingHosts.value = false
  }

  form.hostIds = detail.hosts.map((host) => host.hostId)
  form.content = detail.content ?? ''
  form.description = detail.description ?? ''
  form.rollbackDescription = detail.rollbackDescription ?? ''
}

/** 把申请快照转换为发布包选择器的只读展示数据。 */
function toPackageSelection(record: ReleaseApplication): ReleasePackageSelection {
  return {
    sourceType: record.packageSourceType,
    uploadToken: null,
    packageName: record.packageName,
    packageSize: record.packageSize ?? null,
    packageSha256: record.packageSha256,
    artifactId: record.artifactId,
    historyReleaseApplicationId: null,
    buildConfigId: record.buildConfigId,
    branchName: record.branchName,
    commitId: record.commitId,
    commitMessage: record.commitMessage,
    commitAuthor: record.commitAuthor,
    commitTime: record.commitTime,
  }
}

/** 切换发布配置后重置发布范围与发布包,并带出配置关联的全部启用主机。 */
async function changeConfig(value: number[] | null): Promise<void> {
  const path = Array.isArray(value) ? value : []
  const configId = path.length === 3 ? Number(path[2]) : null
  selectedConfigId.value = configId
  hostOptions.value = []
  form.hostIds = []
  packageSelection.value = emptyPackageSelection()
  selectorKey.value += 1
  if (!configId) return
  loadingHosts.value = true
  try {
    hostOptions.value = await fetchReleaseConfigHosts(configId)
    form.hostIds = hostOptions.value.map((host) => host.hostId)
    if (form.hostIds.length === 0) ElMessage.warning('该发布配置下没有可用主机,请先维护发布主机组')
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '加载发布主机失败'))
  } finally {
    loadingHosts.value = false
  }
}

/** 接收发布包选择器的选择结果。 */
function changePackage(value: ReleasePackageSelection): void {
  packageSelection.value = value
}

/**
 * 构建配置与分支确定后立即生成发布说明草稿。
 *
 * 草稿只依赖构建配置、分支与应用/环境信息，不需要“最近一次提交”查询的结果，
 * 因此不再等提交信息返回：两次 Git 查询并行，总耗时取较大值而不是相加。
 * 生成一次包含 Git 拉取与模型推理，连续切换分支时用短暂防抖避免重复发起。
 */
function handleNoteContextReady(payload: { buildConfigId: number; branchName: string }): void {
  // 该事件只会从“在线打包”面板的分支/构建配置变更中抛出，这里不再重复判断来源类型：
  // 父组件收到 update:modelValue 是异步的，此刻 packageSelection 可能还是上一次的值。
  const key = `${payload.buildConfigId}:${payload.branchName}`
  // 同一构建配置与分支只生成一次：重复请求既慢又会让说明区反复闪烁
  if (key === lastDraftKey) return
  lastDraftKey = key
  // 切换分支立刻作废在途的旧请求，避免防抖期内旧分支的草稿先回填一次造成内容闪烁。
  draftRequestSeq += 1
  // 防抖等待期也要算作「生成中」，否则这 300ms 内点提交会漏掉即将回填的说明。
  draftQueued.value = true
  if (draftTimer !== undefined) window.clearTimeout(draftTimer)
  draftTimer = window.setTimeout(() => {
    draftTimer = undefined
    void generateNoteDraft(payload)
  }, DRAFT_DEBOUNCE_MILLIS)
}

/**
 * 按构建配置与分支生成草稿。
 * 说明字段为空或仍是上一次自动填充的内容时直接回填；被用户改过才保留待应用状态，避免覆盖手写内容。
 */
async function generateNoteDraft(payload: { buildConfigId: number; branchName: string }): Promise<void> {
  const config = selectedConfig.value
  const seq = ++draftRequestSeq
  draftQueued.value = false
  draftLoading.value = true
  pendingDraft.value = null
  draftWarning.value = ''
  try {
    const draft = await fetchReleaseNoteDraft({
      buildConfigId: payload.buildConfigId,
      branchName: payload.branchName,
      applicationName: config?.applicationName ?? null,
      environmentName: config?.environmentName ?? null,
      hostCount: form.hostIds.length,
    })
    if (seq !== draftRequestSeq) return
    if (hasManualNoteContent()) {
      pendingDraft.value = draft
    } else {
      fillDraft(draft)
    }
  } catch (error) {
    if (seq !== draftRequestSeq) return
    // 草稿只是辅助填写,失败不打断表单,只在说明区给出提示。
    draftWarning.value = getRequestErrorMessage(error, '根据提交生成发布说明失败,请手工填写')
  } finally {
    if (seq === draftRequestSeq) draftLoading.value = false
  }
}

/**
 * 判断说明内容是否被手动填写或修改过。
 * 三个字段都为空、或与上一次自动填充的内容完全一致时返回 false（可以安全覆盖）；
 * 回显的历史说明、用户自己写的都返回 true（必须由用户确认后再覆盖）。
 */
function hasManualNoteContent(): boolean {
  if (!form.content.trim() && !form.description.trim() && !form.rollbackDescription.trim()) return false
  if (!autoFilledNote) return true
  return form.content !== autoFilledNote.content
    || form.description !== autoFilledNote.description
    || form.rollbackDescription !== autoFilledNote.rollbackDescription
}

/** 把草稿写入三个说明字段，并记录来源与范围提示。 */
function fillDraft(draft: ReleaseNoteDraft): void {
  form.content = draft.content
  form.description = draft.description
  form.rollbackDescription = draft.rollbackDescription
  // 记下这次自动填充的内容，下次切换分支时据此判断用户有没有改过。
  autoFilledNote = {
    content: draft.content,
    description: draft.description,
    rollbackDescription: draft.rollbackDescription,
  }
  draftSourceLabel.value = `${draft.sourceLabel} · ${draft.commitCount} 条提交`
  draftCommitCount.value = draft.commitCount
  draftWarning.value = draft.warning ?? ''
  pendingDraft.value = null
}

/** 用户确认后覆盖已有说明内容。 */
function applyPendingDraft(): void {
  if (pendingDraft.value) fillDraft(pendingDraft.value)
}

/** 判断当前来源是否已选择完整的发布包。 */
function packageReady(selection: ReleasePackageSelection): boolean {
  if (selection.sourceType === 'UPLOAD') return Boolean(selection.uploadToken)
  if (selection.sourceType === 'BUILD_ARTIFACT') return Boolean(selection.artifactId)
  if (selection.sourceType === 'HISTORY') return Boolean(selection.historyReleaseApplicationId)
  return Boolean(selection.buildConfigId && selection.branchName)
}

/** 给出当前来源缺少的发布包信息提示。 */
function packageHint(selection: ReleasePackageSelection): string {
  if (selection.sourceType === 'UPLOAD') return '请先上传发布包'
  if (selection.sourceType === 'BUILD_ARTIFACT') return '请选择可复用的打包产物'
  if (selection.sourceType === 'HISTORY') return '请选择可复用的历史发布包'
  return '请选择构建配置与发布分支'
}

/** 发布说明仍在生成时拦住保存与提交，避免把还没回填的旧说明固化进申请。 */
function blockDrafting(): boolean {
  if (!noteDrafting.value) return false
  ElMessage.warning('发布说明正在生成，请稍候再提交')
  return true
}

/** 保存表单:新建时保存待执行申请,编辑时只更新发布范围与说明。 */
async function save(): Promise<void> {
  if (blockDrafting()) return
  if (isEdit.value) {
    const updated = await updateApplication()
    if (!updated) return
    ElMessage.success('发布申请已更新')
    goBack()
    return
  }
  const created = await createApplication()
  if (!created) return
  ElMessage.success('发布申请已保存,当前状态为待执行')
  goBack()
}

/** 编辑模式保存:发布配置与发布包沿用原快照,只提交可编辑字段。 */
async function updateApplication(): Promise<boolean> {
  if (submitting.value) return false
  if (!(await validateForm())) return false
  submitting.value = true
  try {
    const payload: ReleaseApplicationUpdatePayload = {
      hostIds: [...form.hostIds],
      content: form.content || null,
      description: form.description || null,
      rollbackDescription: form.rollbackDescription || null,
    }
    if (packageChanged.value) {
      const selection = packageSelection.value
      // 只传包字段才会触发服务端重新固化；未换包时保持原快照不动。
      Object.assign(payload, {
        packageSourceType: selection.sourceType,
        uploadToken: selection.uploadToken || null,
        artifactId: selection.artifactId,
        historyReleaseApplicationId: selection.historyReleaseApplicationId,
        buildConfigId: selection.buildConfigId,
        branchName: selection.branchName,
        commitId: selection.commitId,
        commitMessage: selection.commitMessage,
        commitAuthor: selection.commitAuthor,
        commitTime: selection.commitTime,
      })
    }
    await updateReleaseApplication(editingId.value, payload)
    return true
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '保存修改失败'))
    return false
  } finally {
    submitting.value = false
  }
}

/** 提交并执行：先校验表单并弹出确认预览，确认通过后才保存并真正执行。 */
async function submitAndExecute(): Promise<void> {
  if (blockDrafting()) return
  if (submitting.value) return
  if (!(await validateForm())) return
  const config = selectedConfig.value
  if (!config) return
  confirmRecord.value = buildPreview(config, packageSelection.value)
  confirmVisible.value = true
}

/** 取消确认：关闭弹窗并留在新建页面，表单内容与发布包选择全部保留，不保存任何申请。 */
function cancelExecute(): void {
  confirmRecord.value = null
}

/** 确认后先保存表单修改,再发起发布；失败时保留待执行申请并回到列表。 */
async function confirmExecute(): Promise<void> {
  if (submitting.value) return
  let targetId: number
  if (isEdit.value) {
    if (!(await updateApplication())) return
    targetId = editingId.value
  } else {
    const created = await createApplication()
    if (!created) return
    targetId = created.id
  }
  submitting.value = true
  try {
    await executeReleaseApplication(targetId)
    ElMessage.success('已发起发布，正在跳转执行进度')
    void router.push({ name: 'release-application-execution', params: { id: targetId } })
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error,
      isEdit.value ? '发起发布执行失败，申请已更新为待执行' : '发起发布执行失败，申请已保存为待执行'))
    goBack()
  } finally {
    submitting.value = false
    confirmRecord.value = null
  }
}

/**
 * 校验表单与发布包选择,供“保存待执行”和“提交并执行”共用。
 * 只做前端校验,不产生任何服务端数据。
 */
async function validateForm(): Promise<boolean> {
  const config = selectedConfig.value
  if (!config) {
    ElMessage.warning('请选择发布配置')
    return false
  }
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return false
  if (form.hostIds.length === 0) {
    ElMessage.warning('请至少选择一台发布主机')
    return false
  }
  // 新建必须选包；编辑只有真的换了包才要求重新选完整,未换包沿用原快照。
  if ((!isEdit.value || packageChanged.value) && !packageReady(packageSelection.value)) {
    ElMessage.warning(packageHint(packageSelection.value))
    return false
  }
  return true
}

/** 发布包来源展示文案,与发布包选择器的标签保持一致。 */
const SOURCE_LABELS: Record<ReleasePackageSourceType, string> = {
  UPLOAD: '上传新包',
  BUILD_ARTIFACT: '打包产物',
  HISTORY: '历史发布包',
  ONLINE_BUILD: '在线打包',
}

/** 用当前表单构造确认弹窗的预览数据,版本号由服务端在保存时生成。 */
function buildPreview(
  config: ReleaseConfigOption,
  selection: ReleasePackageSelection,
): ReleaseApplication {
  const hosts = hostOptions.value.filter((host) => form.hostIds.includes(host.hostId))
  const original = originalRecord.value
  return {
    id: original?.id ?? 0,
    versionNo: original?.versionNo ?? '待生成',
    taskType: original?.taskType ?? 'DEPLOY',
    rollbackFromId: original?.rollbackFromId ?? null,
    rollbackFromVersion: original?.rollbackFromVersion ?? null,
    applicationId: config.applicationId,
    applicationName: config.applicationName,
    applicationType: config.applicationType,
    environmentId: config.environmentId,
    environmentName: config.environmentName,
    deploymentConfigId: config.deploymentConfigId,
    deploymentConfigName: config.configName,
    databaseConfigId: config.databaseConfigId,
    databaseConfigName: config.databaseConfigName,
    hostCount: hosts.length,
    hosts,
    packageSourceType: selection.sourceType,
    packageSourceLabel: SOURCE_LABELS[selection.sourceType],
    packageName: selection.packageName,
    packageSize: selection.packageSize ?? 0,
    packageSha256: selection.packageSha256,
    artifactId: selection.artifactId,
    buildConfigId: selection.buildConfigId,
    branchName: selection.branchName,
    commitId: selection.commitId,
    commitMessage: selection.commitMessage,
    commitAuthor: selection.commitAuthor,
    commitTime: selection.commitTime,
    status: '待排队',
    statusLabel: '待排队',
    content: form.content || null,
    description: form.description || null,
    rollbackDescription: form.rollbackDescription || null,
    executionNo: null,
    hasLog: false,
    durationSeconds: null,
    operatorName: original?.operatorName ?? authStore.displayName ?? '',
    createTime: original?.createTime ?? '',
  }
}

/** 校验表单并保存发布申请,校验或保存失败时返回 null。 */
async function createApplication(): Promise<ReleaseApplication | null> {
  if (!(await validateForm())) return null
  const config = selectedConfig.value
  if (!config) return null
  const selection = packageSelection.value
  submitting.value = true
  try {
    return await createReleaseApplication({
      deploymentConfigId: config.deploymentConfigId,
      hostIds: [...form.hostIds],
      packageSourceType: selection.sourceType,
      uploadToken: selection.sourceType === 'UPLOAD' ? selection.uploadToken : null,
      artifactId: selection.sourceType === 'BUILD_ARTIFACT' ? selection.artifactId : null,
      historyReleaseApplicationId: selection.sourceType === 'HISTORY' ? selection.historyReleaseApplicationId : null,
      buildConfigId: selection.sourceType === 'ONLINE_BUILD' ? selection.buildConfigId : null,
      branchName: selection.sourceType === 'ONLINE_BUILD' ? selection.branchName : null,
      commitId: selection.sourceType === 'ONLINE_BUILD' ? selection.commitId : null,
      commitMessage: selection.sourceType === 'ONLINE_BUILD' ? selection.commitMessage : null,
      commitAuthor: selection.sourceType === 'ONLINE_BUILD' ? selection.commitAuthor : null,
      commitTime: selection.sourceType === 'ONLINE_BUILD' ? selection.commitTime : null,
      content: form.content || null,
      description: form.description || null,
      rollbackDescription: form.rollbackDescription || null,
    })
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '保存发布申请失败'))
    return null
  } finally {
    submitting.value = false
  }
}

/** 返回发布申请列表,未保存的表单内容直接放弃;优先回到进入时的来源列表。 */
function goBack(): void {
  backToParent()
}

/** 生成空的发布包选择状态。 */
function emptyPackageSelection(): ReleasePackageSelection {
  return {
    sourceType: 'UPLOAD',
    uploadToken: null,
    packageName: null,
    packageSize: null,
    packageSha256: null,
    artifactId: null,
    historyReleaseApplicationId: null,
    buildConfigId: null,
    branchName: null,
    commitId: null,
    commitMessage: null,
    commitAuthor: null,
    commitTime: null,
  }
}
</script>

<template>
  <main v-loading="initializing" class="release-form-page">
    <header class="form-page-header">
      <el-button :icon="ArrowLeft" text @click="goBack">返回发布申请</el-button>
    </header>
    <section class="form-section">
      <h2>{{ isEdit ? '编辑发布申请' : '新建发布申请' }}</h2>
      <p v-if="isEdit">发布配置与发布包沿用原申请快照,可调整发布范围与说明;保存后仍为待执行,也可直接提交发布。</p>
      <p v-else>选择发布配置与发布范围,上传或复用发布包后保存;保存后状态为待执行,可使用“提交并执行”立即发起一次发布。</p>
      <div v-if="isEdit && originalRecord" class="edit-summary">
        <div><span>版本</span><strong>{{ originalRecord.versionNo }}</strong></div>
        <div><span>应用 · 环境</span><strong>{{ originalRecord.applicationName }} · {{ originalRecord.environmentName }}</strong></div>
        <div><span>发布配置</span><strong>{{ originalRecord.deploymentConfigName || '-' }}</strong></div>
        <div><span>操作人</span><strong>{{ originalRecord.operatorName }}</strong></div>
        <div><span>创建时间</span><strong>{{ formatDateTime(originalRecord.createTime) }}</strong></div>
      </div>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="104px" class="form-content">
        <el-form-item prop="configPath">
          <template #label>
            <span class="label-with-help">发布配置<el-tooltip content="决定本次发布使用的部署目录、启停脚本与健康检查参数;仅展示启用状态的配置。" placement="top"><el-icon class="field-help"><QuestionFilled /></el-icon></el-tooltip></span>
          </template>
          <el-cascader
            v-model="form.configPath"
            class="form-select"
            :options="cascaderOptions"
            :props="{ expandTrigger: 'hover' }"
            filterable
            clearable
            :disabled="isEdit"
            placeholder="逐级选择环境、应用与发布配置"
            @change="changeConfig"
          />
        </el-form-item>
        <div v-if="selectedConfig" class="config-summary">
          <el-tag size="small">{{ selectedConfig.applicationType }}</el-tag>
          <span>{{ selectedConfig.applicationName }} / {{ selectedConfig.environmentName }}</span>
          <span class="muted">可用主机 {{ selectedConfig.enabledHostCount }} 台</span>
        </div>
        <el-form-item prop="hostIds">
          <template #label>
            <span class="label-with-help">发布范围<el-tooltip content="默认带出发布配置关联的全部启用主机,只能在此基础上缩小,不能选择配置之外的主机。" placement="top"><el-icon class="field-help"><QuestionFilled /></el-icon></el-tooltip></span>
          </template>
          <div class="host-field">
            <el-select
              v-model="form.hostIds"
              class="form-select"
              multiple
              filterable
              collapse-tags
              collapse-tags-tooltip
              :loading="loadingHosts"
              loading-text="正在加载发布主机"
              :disabled="!selectedConfig"
              placeholder="默认带出配置关联的全部启用主机"
            >
              <el-option
                v-for="host in hostOptions"
                :key="host.hostId"
                :label="`${host.hostName}(${host.hostAddress}:${host.sshPort})`"
                :value="host.hostId"
              />
            </el-select>
            <p class="field-hint">已选 {{ form.hostIds.length }} / {{ hostOptions.length }} 台</p>
          </div>
        </el-form-item>
      </el-form>
    </section>
    <section class="form-section">
      <h2>发布包</h2>
      <p v-if="isEdit">已回显原申请的发布包；可直接重新选择或上传新包，不修改则沿用原包。</p>
      <p v-else>可上传新包、复用当前应用与环境的打包产物、复用历史包,或在线打包并保存分支快照。</p>
      <div class="form-content">
        <ReleasePackageSelector
          :key="selectorKey"
          :application-type="selectedConfig?.applicationType ?? ''"
          :application-id="selectedConfig?.applicationId ?? null"
          :environment-id="selectedConfig?.environmentId ?? null"
          :initial-selection="isEdit ? initialPackageSelection : null"
          @update:model-value="changePackage"
          @note-context-ready="handleNoteContextReady"
        />
      </div>
    </section>
    <section class="form-section">
      <div class="note-head">
        <div>
          <h2>发布说明</h2>
          <p>说明内容随申请快照保存,便于后续执行与回滚时追溯。</p>
        </div>
        <div class="note-status">
          <span v-if="noteDrafting" class="note-loading">
            <el-icon class="is-loading"><Loading /></el-icon>
            正在分析提交并生成
          </span>
          <template v-else>
            <el-tag v-if="draftSourceLabel" size="small" :type="draftCommitCount > 0 ? 'success' : 'info'" effect="light">{{ draftSourceLabel }}</el-tag>
            <el-button v-if="pendingDraft" link type="primary" @click="applyPendingDraft">应用新草稿</el-button>
          </template>
        </div>
      </div>
      <el-form :model="form" label-width="104px" class="form-content">
        <el-form-item>
          <template #label>
            <span class="label-with-help">发布内容<el-tooltip content="填写本次发布包含的功能点或变更内容,便于后续追溯。" placement="top"><el-icon class="field-help"><QuestionFilled /></el-icon></el-tooltip></span>
          </template>
          <div class="note-field">
            <el-input
              v-model="form.content"
              type="textarea"
              :rows="3"
              maxlength="1000"
              show-word-limit
              placeholder="本次发布包含的功能点或变更内容"
            />
            <!-- 只在这一项还没填内容时提示，避免用户补完内容后仍有黄块挂在输入框下 -->
            <div v-if="showContentWarning" class="field-warning">
              <el-icon><WarningFilled /></el-icon>
              <span>{{ draftWarning }}</span>
            </div>
          </div>
        </el-form-item>
        <el-form-item>
          <template #label>
            <span class="label-with-help">发布说明<el-tooltip content="填写发布步骤、注意事项或影响范围。" placement="top"><el-icon class="field-help"><QuestionFilled /></el-icon></el-tooltip></span>
          </template>
          <el-input
            v-model="form.description"
            type="textarea"
            :rows="3"
            maxlength="1000"
            show-word-limit
            placeholder="发布步骤、注意事项或影响范围"
          />
        </el-form-item>
        <el-form-item>
          <template #label>
            <span class="label-with-help">回滚说明<el-tooltip content="填写出现异常时的回滚步骤,便于执行人员快速处置。" placement="top"><el-icon class="field-help"><QuestionFilled /></el-icon></el-tooltip></span>
          </template>
          <el-input
            v-model="form.rollbackDescription"
            type="textarea"
            :rows="3"
            maxlength="1000"
            show-word-limit
            placeholder="出现异常时的回滚步骤"
          />
        </el-form-item>
      </el-form>
    </section>
    <footer class="form-actions">
      <el-button @click="goBack">取消</el-button>
      <el-button
        :loading="submitting"
        :disabled="noteDrafting"
        :title="noteDrafting ? '发布说明正在生成，完成后即可保存' : undefined"
        @click="save"
      >{{ isEdit ? '保存修改' : '保存待执行' }}</el-button>
      <el-button
        type="primary"
        :disabled="submitting || noteDrafting"
        :title="noteDrafting ? '发布说明正在生成，完成后即可提交' : undefined"
        @click="submitAndExecute"
      >{{ isEdit ? '保存并执行' : '提交并执行' }}</el-button>
    </footer>

    <ReleaseConfirmDialog
      v-model="confirmVisible"
      :record="confirmRecord"
      confirm-text="立即发布"
      cancel-text="取消"
      :loading="submitting"
      @confirm="confirmExecute"
      @cancel="cancelExecute"
    />
  </main>
</template>

<style scoped>
.release-form-page { min-height: calc(100vh - 64px); padding: 24px 32px 44px; }
.form-page-header { margin: 0 0 14px; }
.form-section { max-width: 1080px; margin: 0 auto 18px; padding: 24px 28px; border: 1px solid #e5eaf2; border-radius: 8px; background: #fff; }
.form-section h2 { margin: 0; color: #172033; font-size: 18px; }
.form-section > p { margin: 7px 0 22px; color: #718096; font-size: 13px; }
.edit-summary { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px 24px; margin: -6px 0 20px; padding: 14px 16px; border: 1px solid #e5eaf2; border-radius: 8px; background: #f8fafc; }
.edit-summary > div { display: grid; grid-template-columns: 82px minmax(0, 1fr); gap: 10px; font-size: 13px; }
.edit-summary span { color: #94a3b8; }
.edit-summary strong { color: #172033; font-weight: 500; overflow-wrap: anywhere; }
/* 发布说明区：左侧标题说明，右侧草稿生成状态，避免生成提示挤占输入框。 */
.note-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; }
.note-status { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; padding-top: 2px; font-size: 12px; color: #64748b; }
.note-loading { display: inline-flex; align-items: center; gap: 6px; }
/* 发布内容字段：输入框占满整行，未填写时在框下方给出黄色提示 */
.note-field { width: 100%; }
.field-warning { display: flex; align-items: flex-start; gap: 6px; margin-top: 6px; padding: 6px 10px; border-radius: 6px; background: #fffbeb; color: #b45309; font-size: 12px; line-height: 1.6; }
.field-warning .el-icon { margin-top: 2px; flex-shrink: 0; font-size: 13px; color: #d97706; }
.form-content { max-width: 100%; }
.form-section .form-content { display: block; }
.form-select { width: 100%; }
.config-summary { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; margin: -4px 0 18px 104px; font-size: 13px; color: #172033; }
.config-summary .muted { color: #718096; }
.host-field { width: 100%; }
.field-hint { margin: 8px 0 0; color: #718096; font-size: 12px; }
.label-with-help { display: inline-flex; align-items: center; justify-content: flex-end; white-space: nowrap; }
.field-help { margin-left: 4px; color: #94a3b8; font-size: 14px; line-height: 1; cursor: help; }
.form-actions { display: flex; justify-content: flex-end; max-width: 1080px; margin: 0 auto; gap: 12px; }
@media (max-width: 760px) {
  .release-form-page { padding: 16px; }
  .form-section { padding: 20px 16px; }
  .form-content :deep(.el-form-item__label) { float: none; width: auto !important; text-align: left; }
  .form-content :deep(.el-form-item__content) { margin-left: 0 !important; }
}
</style>
