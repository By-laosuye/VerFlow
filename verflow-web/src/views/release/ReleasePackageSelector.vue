<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import type { UploadRequestOptions } from 'element-plus'
import { Document, Loading, Refresh, UploadFilled } from '@element-plus/icons-vue'
import { getRequestErrorMessage } from '@/api/http'
import { fetchBuildConfigs } from '@/api/delivery'
import type { BuildConfig } from '@/api/delivery'
import {
  fetchReleaseArtifactOptions,
  fetchReleaseBuildConfigBranchContext,
  fetchReleaseBuildConfigBranches,
  fetchReleaseHistoryPackages,
  uploadReleasePackage,
} from '@/api/release'
import type {
  ReleaseArtifactOption,
  ReleaseBranchCommit,
  ReleaseHistoryPackage,
  ReleasePackageSelection,
  ReleasePackageSourceType,
  ReleasePackageUpload,
} from '@/api/release'
import { formatDateTime, formatFileSize } from '@/utils/format'

/**
 * 发布包来源选择器,支持上传新包、复用打包产物、复用历史包和在线打包快照。
 * 只负责收集来源信息,校验与快照固化由服务端完成。
 *
 * @author laosuye
 */
const props = defineProps<{
  applicationType: 'ZIP' | 'JAR' | 'WAR' | ''
  applicationId: number | null
  environmentId: number | null
  /** 编辑页传入原申请发布包快照,用于回显；用户仍可重新选择发布包。 */
  initialSelection?: ReleasePackageSelection | null
}>()

const emit = defineEmits<{
  'update:modelValue': [value: ReleasePackageSelection]
  /**
   * 构建配置与分支确定后立即通知父组件开始生成发布说明草稿。
   * 草稿生成不依赖“最新提交”查询的结果，两者互不依赖，因此不等提交返回就先发出去。
   */
  'note-context-ready': [value: { buildConfigId: number; branchName: string }]
}>()

/** 当前选中的来源标签页。 */
const activeTab = ref<ReleasePackageSourceType>('UPLOAD')
/** 上传状态。 */
const uploading = ref(false)
/** 上传成功后的受控文件信息。 */
const uploadResult = ref<ReleasePackageUpload | null>(null)
/** 可复用打包产物选项。 */
const artifactOptions = ref<ReleaseArtifactOption[]>([])
/** 可复用历史包选项。 */
const historyOptions = ref<ReleaseHistoryPackage[]>([])
/** 可选择的构建配置选项。 */
const buildConfigOptions = ref<BuildConfig[]>([])
/** 当前构建配置中的远程分支。 */
const branchOptions = ref<string[]>([])
/** 选中的打包产物主键。 */
const selectedArtifactId = ref<number | null>(null)
/** 选中的历史包申请主键。 */
const selectedHistoryId = ref<number | null>(null)
/** 选中的构建配置主键。 */
const selectedBuildConfigId = ref<number | null>(null)
/** 在线打包分支名称。 */
const branchName = ref('')
/** 分支最新提交信息。 */
const branchCommit = ref<ReleaseBranchCommit | null>(null)
/** 打包产物加载状态。 */
const loadingArtifacts = ref(false)
/** 历史包加载状态。 */
const loadingHistory = ref(false)
/** 构建配置加载状态。 */
const loadingBuildConfigs = ref(false)
/** 远程分支加载状态。 */
const loadingBranches = ref(false)
/** 分支提交信息加载状态。 */
const loadingCommit = ref(false)
/** 远程分支加载失败提示,保留手工输入分支的兜底说明。 */
const branchError = ref('')
/** 发布包来源展示文案,与表单页确认弹窗保持一致。 */
const SOURCE_LABELS: Record<ReleasePackageSourceType, string> = {
  UPLOAD: '上传新包',
  BUILD_ARTIFACT: '打包产物',
  HISTORY: '历史发布包',
  ONLINE_BUILD: '在线打包',
}

/** 上一次加载选项的应用与环境标识,用于在切换范围时清理过期选择。 */
const lastScopeKey = ref('')
/** 初始值是否已回显到内部状态；回显完成前不向上覆盖父组件快照。 */
const initialized = ref(false)
/** 分支请求序号：切换构建配置后丢弃先发后到的过期响应。 */
let branchRequestSeq = 0
/** 提交请求序号：切换分支后丢弃先发后到的过期响应。 */
let commitRequestSeq = 0

/** 当前应用类型允许的上传扩展名。 */
const acceptExtension = computed(() => {
  if (props.applicationType === 'JAR') return '.jar'
  if (props.applicationType === 'WAR') return '.war'
  if (props.applicationType === 'ZIP') return '.zip'
  return ''
})

/** 当前选中的打包产物。 */
const selectedArtifact = computed(
  () => artifactOptions.value.find((option) => option.artifactId === selectedArtifactId.value) ?? null,
)

/** 当前选中的历史包。 */
const selectedHistory = computed(
  () => historyOptions.value.find((option) => option.releaseApplicationId === selectedHistoryId.value) ?? null,
)

/** 当前选中的构建配置。 */
const selectedBuildConfig = computed(
  () => buildConfigOptions.value.find((option) => option.id === selectedBuildConfigId.value) ?? null,
)

/** 汇总当前来源选择,供父组件在保存时组装请求体。 */
const selection = computed<ReleasePackageSelection>(() => {
  const value: ReleasePackageSelection = {
    sourceType: activeTab.value,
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
  if (activeTab.value === 'UPLOAD' && uploadResult.value) {
    value.uploadToken = uploadResult.value.uploadToken
    value.packageName = uploadResult.value.packageName
    value.packageSize = uploadResult.value.packageSize
    value.packageSha256 = uploadResult.value.packageSha256
  }
  if (activeTab.value === 'BUILD_ARTIFACT' && selectedArtifact.value) {
    value.artifactId = selectedArtifact.value.artifactId
    value.packageName = selectedArtifact.value.artifactName
    value.packageSize = selectedArtifact.value.fileSize
    value.packageSha256 = selectedArtifact.value.sha256
  }
  if (activeTab.value === 'HISTORY' && selectedHistory.value) {
    value.historyReleaseApplicationId = selectedHistory.value.releaseApplicationId
    value.packageName = selectedHistory.value.packageName
    value.packageSize = selectedHistory.value.packageSize
    value.packageSha256 = selectedHistory.value.packageSha256
  } else if (activeTab.value === 'HISTORY' && props.initialSelection?.sourceType === 'HISTORY') {
    // 原申请只固化了历史包文件快照,没有保存历史申请 ID；未重新选择时仍回显包名与校验值。
    value.packageName = props.initialSelection.packageName
    value.packageSize = props.initialSelection.packageSize
    value.packageSha256 = props.initialSelection.packageSha256
  }
  if (activeTab.value === 'ONLINE_BUILD') {
    value.buildConfigId = selectedBuildConfigId.value
    value.branchName = branchName.value.trim() || null
    value.commitId = branchCommit.value?.commitId ?? null
    value.commitMessage = branchCommit.value?.message ?? null
    value.commitAuthor = branchCommit.value?.author ?? null
    value.commitTime = branchCommit.value?.commitTime ?? null
  }
  return value
})

watch(selection, (value) => {
  // 初始值尚未灌入内部状态前,不能把空选择回写给父组件覆盖原申请快照。
  if (props.initialSelection && !initialized.value) return
  emit('update:modelValue', value)
}, { immediate: true, deep: true })

watch(
  () => [props.applicationId, props.environmentId],
  () => {
    void loadScopeOptions()
  },
  { immediate: true },
)

watch(activeTab, () => {
  if (props.initialSelection && !initialized.value) return
  void loadActiveTabOptions()
})

/**
 * 编辑页详情接口是异步返回的，initialSelection 可能晚于应用与环境到达。
 * 快照就绪后补做一次回显，避免在线打包的构建配置、分支与提交信息显示为空。
 */
watch(() => props.initialSelection, (value, previous) => {
  if (!value || value === previous) return
  initialized.value = false
  prepareInitialSelection()
  void loadScopeOptions()
})

/** 切换应用或环境时清理过期选择,编辑页同时把原申请发布包快照回显到内部状态。 */
async function loadScopeOptions(): Promise<void> {
  const scopeKey = `${props.applicationId ?? ''}-${props.environmentId ?? ''}`
  if (scopeKey !== lastScopeKey.value) {
    lastScopeKey.value = scopeKey
    // 切换应用或环境后，旧范围的在途请求必须作废，否则会把过期分支或提交写回当前表单。
    branchRequestSeq += 1
    commitRequestSeq += 1
    loadingBranches.value = false
    loadingCommit.value = false
    uploadResult.value = null
    selectedArtifactId.value = null
    selectedHistoryId.value = null
    selectedBuildConfigId.value = null
    branchName.value = ''
    branchCommit.value = null
    branchOptions.value = []
    branchError.value = ''
    artifactOptions.value = []
    historyOptions.value = []
    buildConfigOptions.value = []
    initialized.value = false
    prepareInitialSelection()
  }
  if (!props.applicationId || !props.environmentId) return
  await Promise.all([loadBuildConfigs(), loadActiveTabOptions()])
  ensureInitialOptionsVisible()
  initialized.value = true
}

/** 把原申请快照灌入内部选择状态；上传包的令牌已失效,用空令牌标记“未换包”。 */
function prepareInitialSelection(): void {
  const initial = props.initialSelection
  if (!initial) return
  activeTab.value = initial.sourceType
  if (initial.sourceType === 'UPLOAD') {
    uploadResult.value = {
      uploadToken: initial.uploadToken ?? '',
      packageName: initial.packageName ?? '',
      packageSize: initial.packageSize ?? 0,
      packageSha256: initial.packageSha256 ?? '',
      packageSourceType: initial.sourceType,
    }
  } else if (initial.sourceType === 'BUILD_ARTIFACT') {
    selectedArtifactId.value = initial.artifactId
  } else if (initial.sourceType === 'HISTORY') {
    selectedHistoryId.value = initial.historyReleaseApplicationId
  } else if (initial.sourceType === 'ONLINE_BUILD') {
    selectedBuildConfigId.value = initial.buildConfigId
    branchName.value = initial.branchName ?? ''
    branchCommit.value = initial.commitId ? {
      commitId: initial.commitId,
      shortCommitId: initial.commitId.slice(0, 8),
      message: initial.commitMessage ?? '',
      author: initial.commitAuthor ?? '',
      commitTime: initial.commitTime ?? '',
      commitTimeText: formatDateTime(initial.commitTime ?? ''),
    } : null
  }
}

/** 原包引用的产物、历史包可能已不在下拉列表里,补一条仅用于展示的快照选项。 */
function ensureInitialOptionsVisible(): void {
  const initial = props.initialSelection
  if (!initial) return
  if (initial.sourceType === 'BUILD_ARTIFACT' && initial.artifactId
      && !artifactOptions.value.some((option) => option.artifactId === initial.artifactId)) {
    artifactOptions.value = [{
      artifactId: initial.artifactId,
      taskNo: '-',
      artifactName: initial.packageName ?? '原打包产物',
      artifactType: '',
      fileSize: initial.packageSize ?? 0,
      sha256: initial.packageSha256 ?? '',
      buildTime: null,
    }, ...artifactOptions.value]
  }
  if (initial.sourceType === 'HISTORY' && initial.historyReleaseApplicationId
      && !historyOptions.value.some((option) => option.releaseApplicationId === initial.historyReleaseApplicationId)) {
    historyOptions.value = [{
      releaseApplicationId: initial.historyReleaseApplicationId,
      versionNo: '-',
      packageName: initial.packageName ?? '原历史包',
      packageSize: initial.packageSize ?? 0,
      packageSha256: initial.packageSha256 ?? '',
      packageSourceType: initial.sourceType,
      packageSourceLabel: '历史发布包',
      releaseTime: '',
    }, ...historyOptions.value]
  }
  if (initial.sourceType === 'ONLINE_BUILD' && initial.buildConfigId) {
    // 原构建配置可能已被停用,补一条仅用于回显的选项,否则下拉框显示为空。
    if (!buildConfigOptions.value.some((option) => option.id === initial.buildConfigId)) {
      buildConfigOptions.value = [{
        id: initial.buildConfigId,
        configCode: '-',
        configName: '原构建配置（已停用）',
        applicationId: props.applicationId ?? 0,
        environmentId: props.environmentId ?? 0,
        repositoryUrl: '',
        gitCredentialId: null,
        defaultBranch: initial.branchName ?? '',
        buildTool: 'MAVEN',
        artifactSourcePath: '',
        artifactPackagingMode: 'FILE',
        artifactNameRule: '',
        timeoutSeconds: 0,
        status: 0,
        remark: '',
        steps: [],
      }, ...buildConfigOptions.value]
    }
    void loadBranches()
  }
}

/** 按当前标签页按需加载打包产物或历史包，避免进入页面即请求无关数据。 */
async function loadActiveTabOptions(): Promise<void> {
  if (!props.applicationId || !props.environmentId) return
  if (activeTab.value === 'BUILD_ARTIFACT' && artifactOptions.value.length === 0) await loadArtifacts()
  if (activeTab.value === 'HISTORY' && historyOptions.value.length === 0) await loadHistory()
}

/** 加载当前应用与环境可复用的打包产物,并按打包完成时间倒序展示。 */
async function loadArtifacts(): Promise<void> {
  if (!props.applicationId || !props.environmentId) return
  loadingArtifacts.value = true
  try {
    const options = await fetchReleaseArtifactOptions(props.applicationId, props.environmentId)
    artifactOptions.value = [...options].sort(compareByBuildTimeDesc)
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '加载打包产物失败'))
  } finally {
    loadingArtifacts.value = false
  }
}

/** 按打包完成时间倒序比较,时间缺失的记录排在末尾。 */
function compareByBuildTimeDesc(left: ReleaseArtifactOption, right: ReleaseArtifactOption): number {
  const leftTime = left.buildTime ?? ''
  const rightTime = right.buildTime ?? ''
  if (leftTime === rightTime) return right.artifactId - left.artifactId
  if (!leftTime) return 1
  if (!rightTime) return -1
  return rightTime.localeCompare(leftTime)
}

/** 加载当前应用与环境可复用的历史发布包。 */
async function loadHistory(): Promise<void> {
  if (!props.applicationId || !props.environmentId) return
  loadingHistory.value = true
  try {
    historyOptions.value = await fetchReleaseHistoryPackages(props.applicationId, props.environmentId)
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '加载历史发布包失败'))
  } finally {
    loadingHistory.value = false
  }
}

/** 加载当前应用与环境可用的构建配置；下拉自身有 loading,跳过全局遮罩避免两个转圈叠加。 */
async function loadBuildConfigs(): Promise<void> {
  if (!props.applicationId || !props.environmentId) return
  loadingBuildConfigs.value = true
  try {
    const page = await fetchBuildConfigs(props.applicationId, 1, 100, true)
    buildConfigOptions.value = page.records.filter(
      (config) => config.environmentId === props.environmentId && config.status === 1,
    )
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '加载构建配置失败'))
  } finally {
    loadingBuildConfigs.value = false
  }
}

/** 加载当前构建配置中的远程分支；构建配置确定后自动触发，无需手工刷新。 */
async function loadBranches(): Promise<void> {
  if (!selectedBuildConfigId.value) {
    branchRequestSeq += 1
    loadingBranches.value = false
    return
  }
  const seq = ++branchRequestSeq
  loadingBranches.value = true
  branchError.value = ''
  try {
    const options = await fetchReleaseBuildConfigBranches(selectedBuildConfigId.value)
    // 构建配置已被切换时，本次结果作废，避免旧分支覆盖新选择。
    if (seq !== branchRequestSeq) return
    branchOptions.value = options
    if (options.length === 0) branchError.value = '当前构建配置未读取到远程分支，请检查仓库地址和凭证'
  } catch (error) {
    if (seq !== branchRequestSeq) return
    branchOptions.value = []
    branchError.value = getRequestErrorMessage(error, '读取远程分支失败，请检查构建配置中的仓库地址和凭证')
  } finally {
    if (seq === branchRequestSeq) loadingBranches.value = false
  }
}

/**
 * 选择构建配置后同时发起“分支列表”和“默认分支最新提交”两个请求。
 * 两者互不依赖（默认分支来自构建配置快照），并行后总耗时取两者的较大值而不是相加。
 */
async function changeBuildConfig(): Promise<void> {
  branchCommit.value = null
  branchOptions.value = []
  branchError.value = ''
  const defaultBranch = selectedBuildConfig.value?.defaultBranch?.trim() ?? ''
  // 先回填默认分支，输入框立即有值，提交信息也无需等待分支列表返回。
  branchName.value = defaultBranch
  await Promise.all([loadBranches(), defaultBranch ? changeBranch() : Promise.resolve()])
}

/**
 * 切换分支后读取分支上下文（最新提交 + 提交范围概况）。
 * 两份数据由服务端一次拉取得出，取出后再通知父组件生成草稿：
 * 草稿按同一「构建配置+分支」读取，命中服务端刚写入的缓存，不会再访问远端仓库。
 * 失败时清空提交快照，避免保存过期数据。
 */
async function changeBranch(): Promise<void> {
  const branch = branchName.value.trim()
  branchCommit.value = null
  if (!selectedBuildConfigId.value || !branch) {
    commitRequestSeq += 1
    loadingCommit.value = false
    return
  }
  const seq = ++commitRequestSeq
  loadingCommit.value = true
  try {
    const context = await fetchReleaseBuildConfigBranchContext(selectedBuildConfigId.value, branch)
    if (seq !== commitRequestSeq) return
    branchCommit.value = context.commit
    // 上下文就绪后通知父组件异步生成草稿，不阻塞提交面板的展示。
    if (selectedBuildConfigId.value) {
      emit('note-context-ready', { buildConfigId: selectedBuildConfigId.value, branchName: branch })
    }
  } catch (error) {
    if (seq !== commitRequestSeq) return
    ElMessage.error(getRequestErrorMessage(error, '读取分支最新提交失败'))
  } finally {
    if (seq === commitRequestSeq) loadingCommit.value = false
  }
}

/** SHA-256 短码：同名、同大小的包靠它快速区分，完整值在选项 title 中查看。 */
function shortSha(value: string | null | undefined): string {
  return value ? value.slice(0, 8) : '-'
}

/** 打包产物下拉兜底文案：带上产物 ID 与 SHA 短码，保证同名产物可区分。 */
function artifactLabel(option: ReleaseArtifactOption): string {
  return `产物 #${option.artifactId} · ${option.artifactName} · ${formatFileSize(option.fileSize)} · SHA ${shortSha(option.sha256)}`
}

/** 历史包下拉兜底文案：版本号 + SHA 短码，避免同名同大小的版本混淆。 */
function historyLabel(option: ReleaseHistoryPackage): string {
  return `版本 ${option.versionNo} · ${option.packageName} · ${formatFileSize(option.packageSize)} · SHA ${shortSha(option.packageSha256)}`
}

/** 历史包的短唯一标识：优先版本号，回显快照缺版本号时用申请 ID。 */
function historyKey(option: ReleaseHistoryPackage): string {
  return option.versionNo && option.versionNo !== '-' ? option.versionNo : `#${option.releaseApplicationId}`
}

/** 校验上传文件扩展名与应用类型是否匹配。 */
function checkUploadFile(file: File): boolean {
  if (!props.applicationType) {
    ElMessage.warning('请先选择发布配置')
    return false
  }
  const name = file.name.toLowerCase()
  if (!name.endsWith(acceptExtension.value)) {
    ElMessage.warning(`仅支持上传 ${acceptExtension.value} 文件`)
    return false
  }
  return true
}

/** 清空已上传的包,重新展示上传框以便替换文件。 */
function resetUpload(): void {
  uploadResult.value = null
}

/** 执行发布包上传,上传成功后才允许保存申请。 */
async function handleUpload(options: UploadRequestOptions): Promise<void> {
  const file = options.file as File
  if (!checkUploadFile(file)) return
  uploading.value = true
  try {
    uploadResult.value = await uploadReleasePackage(file, props.applicationType)
    ElMessage.success('发布包上传成功')
  } catch (error) {
    ElMessage.error(getRequestErrorMessage(error, '发布包上传失败'))
  } finally {
    uploading.value = false
  }
}
</script>

<template>
  <div class="package-selector">
    <div v-if="initialSelection" class="original-package">
      <div class="original-package-title">
        <span>原申请发布包</span>
        <el-tag size="small" type="info" effect="light">{{ SOURCE_LABELS[initialSelection.sourceType] }}</el-tag>
      </div>
      <div class="original-package-grid">
        <div><span>发布包</span><strong>{{ initialSelection.packageName || '-' }}</strong></div>
        <div><span>大小</span><strong>{{ formatFileSize(initialSelection.packageSize ?? 0) }}</strong></div>
        <div v-if="initialSelection.sourceType === 'BUILD_ARTIFACT' && initialSelection.artifactId">
          <span>打包产物</span><strong>产物 ID {{ initialSelection.artifactId }}</strong>
        </div>
        <template v-if="initialSelection.sourceType === 'ONLINE_BUILD'">
          <div v-if="initialSelection.buildConfigId"><span>构建配置</span><strong>配置 ID {{ initialSelection.buildConfigId }}</strong></div>
          <div v-if="initialSelection.branchName"><span>分支</span><strong>{{ initialSelection.branchName }}</strong></div>
          <div v-if="initialSelection.commitId" class="original-digest"><span>提交</span><strong>{{ initialSelection.commitId }}</strong></div>
          <div v-if="initialSelection.commitMessage"><span>提交说明</span><strong>{{ initialSelection.commitMessage }}</strong></div>
          <div v-if="initialSelection.commitAuthor"><span>提交作者</span><strong>{{ initialSelection.commitAuthor }}</strong></div>
          <div v-if="initialSelection.commitTime"><span>提交时间</span><strong>{{ formatDateTime(initialSelection.commitTime) }}</strong></div>
        </template>
        <div v-if="initialSelection.packageSha256" class="original-digest"><span>SHA-256</span><strong>{{ initialSelection.packageSha256 }}</strong></div>
      </div>
      <p class="original-package-tip">下方已按原来源回显；不修改则沿用原包，重新选择或上传后将使用新包。</p>
    </div>
    <el-tabs v-model="activeTab" class="package-tabs">
      <el-tab-pane label="上传新包" name="UPLOAD" :disabled="!applicationType">
        <el-alert
          v-if="!applicationType"
          class="package-disabled-alert"
          type="info"
          :closable="false"
          show-icon
          title="请先选择发布配置，再选择或上传发布包"
        />
        <template v-else>
          <!-- 上传完成后收起上传框,改成文件卡片展示,避免上传框和文件信息同时占空间。 -->
          <div v-if="uploadResult" class="uploaded-file-card">
            <div class="uploaded-file-icon">
              <el-icon><Document /></el-icon>
              <span>{{ applicationType || 'PKG' }}</span>
            </div>
            <div class="uploaded-file-body">
              <div class="uploaded-file-title">
                <strong>{{ uploadResult.packageName }}</strong>
                <el-tag size="small" type="success" effect="light">已上传</el-tag>
                <el-tag v-if="!uploadResult.uploadToken" size="small" type="info" effect="plain">原申请包</el-tag>
              </div>
              <div class="uploaded-file-meta">{{ formatFileSize(uploadResult.packageSize) }} · {{ applicationType }} 安装包</div>
              <div class="uploaded-file-sha">
                <span>SHA-256</span>
                <code>{{ uploadResult.packageSha256 }}</code>
              </div>
            </div>
            <el-button class="uploaded-file-action" text :icon="Refresh" :disabled="uploading" @click="resetUpload">
              重新上传
            </el-button>
          </div>
          <el-upload
            v-else
            v-loading="uploading"
            class="package-upload"
            drag
            :show-file-list="false"
            :accept="acceptExtension"
            :disabled="uploading"
            :http-request="handleUpload"
          >
            <el-icon class="upload-icon"><UploadFilled /></el-icon>
            <div class="upload-text">将 {{ applicationType }} 安装包拖到此处,或<em>点击选择文件</em></div>
            <div class="upload-hint">仅支持 {{ acceptExtension }} 文件,上传完成后才能保存申请</div>
          </el-upload>
        </template>
      </el-tab-pane>
      <el-tab-pane label="打包产物" name="BUILD_ARTIFACT" :disabled="!applicationType">
        <el-select
          v-model="selectedArtifactId"
          class="full-width"
          filterable
          clearable
          :loading="loadingArtifacts"
          loading-text="正在加载打包产物"
          popper-class="release-package-select-popper"
          placeholder="选择构建成功的产物,按产物 ID 与 SHA 区分,最新的排在最前"
        >
          <el-option
            v-for="option in artifactOptions"
            :key="option.artifactId"
            :label="artifactLabel(option)"
            :value="option.artifactId"
          >
            <div class="package-option">
              <span class="option-key" :title="`构建任务 ${option.taskNo}`">#{{ option.artifactId }}</span>
              <div class="option-main">
                <div class="option-line">
                  <strong class="option-name">{{ option.artifactName }}</strong>
                  <span class="option-size">{{ formatFileSize(option.fileSize) }}</span>
                </div>
                <div class="option-sub">
                  <span>{{ formatDateTime(option.buildTime) }}</span>
                  <span class="option-sha" :title="option.sha256">SHA {{ shortSha(option.sha256) }}</span>
                </div>
              </div>
              <el-tag size="small" type="success" effect="light">打包产物</el-tag>
            </div>
          </el-option>
        </el-select>
        <div v-if="selectedArtifact" class="package-summary">
          <span class="summary-code" :title="`构建任务 ${selectedArtifact.taskNo}`">产物 #{{ selectedArtifact.artifactId }}</span>
          <span class="summary-name">{{ selectedArtifact.artifactName }}</span>
          <span class="summary-meta">{{ formatFileSize(selectedArtifact.fileSize) }}</span>
          <span class="summary-digest">
            打包时间 {{ formatDateTime(selectedArtifact.buildTime) }} · 构建任务 {{ selectedArtifact.taskNo }} · SHA {{ shortSha(selectedArtifact.sha256) }}
          </span>
        </div>
        <div v-else-if="!loadingArtifacts && artifactOptions.length === 0" class="package-empty">
          当前应用与环境暂无构建成功的打包产物
        </div>
      </el-tab-pane>
      <el-tab-pane label="历史包" name="HISTORY" :disabled="!applicationType">
        <el-select
          v-model="selectedHistoryId"
          class="full-width"
          filterable
          clearable
          :loading="loadingHistory"
          loading-text="正在加载历史包"
          popper-class="release-package-select-popper"
          placeholder="选择发布过的历史包,按版本号与 SHA 区分,最新的排在最前"
        >
          <el-option
            v-for="option in historyOptions"
            :key="option.releaseApplicationId"
            :label="historyLabel(option)"
            :value="option.releaseApplicationId"
          >
            <div class="package-option">
              <span class="option-key option-key-version" :title="historyKey(option)">{{ historyKey(option) }}</span>
              <div class="option-main">
                <div class="option-line">
                  <strong class="option-name">{{ option.packageName }}</strong>
                  <span class="option-size">{{ formatFileSize(option.packageSize) }}</span>
                </div>
                <div class="option-sub">
                  <span>{{ formatDateTime(option.releaseTime) }}</span>
                  <span class="option-sha" :title="option.packageSha256">SHA {{ shortSha(option.packageSha256) }}</span>
                </div>
              </div>
              <el-tag
                size="small"
                :type="option.packageSourceType === 'BUILD_ARTIFACT' ? 'success' : 'info'"
                effect="light"
              >
                {{ option.packageSourceLabel }}
              </el-tag>
            </div>
          </el-option>
        </el-select>
        <div v-if="selectedHistory" class="package-summary">
          <span class="summary-code summary-code-version" :title="historyKey(selectedHistory)">版本 {{ historyKey(selectedHistory) }}</span>
          <span class="summary-name">{{ selectedHistory.packageName }}</span>
          <span class="summary-meta">{{ formatFileSize(selectedHistory.packageSize) }}</span>
          <span class="summary-digest">来源 {{ selectedHistory.packageSourceLabel }} · SHA {{ shortSha(selectedHistory.packageSha256) }} · 发布 {{ formatDateTime(selectedHistory.releaseTime) }}</span>
        </div>
        <div v-else-if="!loadingHistory && historyOptions.length === 0" class="package-empty">
          当前应用与环境暂无可复用的历史发布包
        </div>
      </el-tab-pane>
      <el-tab-pane label="在线打包" name="ONLINE_BUILD" :disabled="!applicationType">
        <el-alert
          type="info"
          :closable="false"
          show-icon
          title="本期只保存分支、提交摘要和构建配置快照,不会发起构建任务,也不会执行发布"
        />
        <div class="online-form">
          <div class="online-field">
            <span class="online-label">构建配置</span>
            <el-select
              v-model="selectedBuildConfigId"
              class="full-width"
              filterable
              clearable
              :loading="loadingBuildConfigs"
              loading-text="正在加载构建配置"
              placeholder="选择当前应用与环境的构建配置"
              @change="changeBuildConfig"
            >
              <el-option
                v-for="option in buildConfigOptions"
                :key="option.id"
                :label="option.configName"
                :value="option.id"
              >
                <div class="option-main">{{ option.configName }}</div>
                <div class="option-meta">{{ option.configCode }} · 默认分支 {{ option.defaultBranch }}</div>
              </el-option>
            </el-select>
          </div>
          <div class="online-field">
            <div class="online-label-row">
              <span class="online-label">分支</span>
              <span v-if="loadingBranches" class="field-status">
                <el-icon class="is-loading"><Loading /></el-icon>
                正在读取远程分支
              </span>
              <span v-else-if="branchOptions.length > 0" class="field-status is-idle">
                共 {{ branchOptions.length }} 个远程分支
              </span>
            </div>
            <el-select
              v-model="branchName"
              class="full-width"
              filterable
              allow-create
              default-first-option
              clearable
              :loading="loadingBranches"
              loading-text="正在读取远程分支"
              placeholder="选择构建配置后自动加载远程分支"
              @change="changeBranch"
            >
              <el-option v-for="branch in branchOptions" :key="branch" :label="branch" :value="branch" />
            </el-select>
            <p v-if="branchError" class="branch-hint">{{ branchError }}</p>
          </div>
        </div>
        <div class="commit-panel">
          <div class="commit-head">
            <span class="commit-head-title">最近一次提交</span>
            <span v-if="loadingCommit" class="field-status">
              <el-icon class="is-loading"><Loading /></el-icon>
              正在读取
            </span>
          </div>
          <el-skeleton v-if="loadingCommit" :rows="3" animated class="commit-skeleton" />
          <template v-else-if="branchCommit">
            <div class="commit-row">
              <span class="commit-label">提交</span>
              <span class="commit-id">{{ branchCommit.shortCommitId }}</span>
            </div>
            <div class="commit-row">
              <span class="commit-label">说明</span>
              <span class="commit-text">{{ branchCommit.message || '-' }}</span>
            </div>
            <div class="commit-row">
              <span class="commit-label">作者</span>
              <span class="commit-text">{{ branchCommit.author || '-' }}</span>
            </div>
            <div class="commit-row">
              <span class="commit-label">时间</span>
              <span class="commit-text">{{ branchCommit.commitTimeText }}</span>
            </div>
          </template>
          <div v-else class="commit-empty">
            选择分支后展示该分支最新一次提交,便于确认本次发布内容
          </div>
        </div>
        <div v-if="!loadingBuildConfigs && buildConfigOptions.length === 0" class="package-empty">
          当前应用与环境暂无启用的构建配置
        </div>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<style scoped>
.package-selector { padding: 4px 0 0; } .original-package { margin-bottom: 16px; padding: 14px 16px; border: 1px solid #e5eaf2; border-radius: 8px; background: #f8fafc; } .original-package-title { display: flex; align-items: center; gap: 8px; margin-bottom: 10px; font-size: 13px; font-weight: 600; color: #172033; } .original-package-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px 20px; } .original-package-grid > div { display: grid; grid-template-columns: 76px minmax(0, 1fr); gap: 8px; font-size: 13px; } .original-package-grid span { color: #94a3b8; } .original-package-grid strong { color: #172033; font-weight: 500; overflow-wrap: anywhere; } .original-package-grid .original-digest strong { font-size: 12px; font-family: ui-monospace, SFMono-Regular, Menlo, monospace; } .original-package-tip { margin: 10px 0 0; color: #718096; font-size: 12px; } .package-tabs :deep(.el-tabs__header) { margin-bottom: 14px; } .full-width { width: 100%; } .package-upload { border-radius: 8px; } .upload-icon { font-size: 40px; color: #2563eb; } .upload-text { margin-top: 8px; font-size: 14px; color: #172033; } .upload-text em { color: #2563eb; font-style: normal; } .upload-hint { margin-top: 4px; font-size: 12px; color: #718096; } .package-summary { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; margin-top: 12px; padding: 10px 14px; border: 1px solid #e5eaf2; border-radius: 8px; background: #f8fafc; font-size: 13px; color: #172033; } .summary-name { font-weight: 600; } .summary-meta { color: #64748b; } .summary-digest { color: #718096; font-size: 12px; word-break: break-all; } .package-empty { margin-top: 12px; padding: 18px; border: 1px dashed #e5eaf2; border-radius: 8px; text-align: center; font-size: 13px; color: #718096; } .package-option { display: grid; gap: 4px; } .option-main { display: flex; align-items: baseline; gap: 10px; font-size: 13px; color: #172033; } .option-time { color: #64748b; font-variant-numeric: tabular-nums; } .option-name { overflow: hidden; font-weight: 500; text-overflow: ellipsis; white-space: nowrap; } .option-meta { font-size: 12px; color: #718096; } .online-form { display: grid; grid-template-columns: minmax(0, 1fr) 320px; gap: 18px; margin-top: 14px; } .online-field { display: grid; grid-template-rows: 20px 32px auto; gap: 6px; min-width: 0; align-content: start; } .online-label { color: #64748b; font-size: 13px; line-height: 20px; } .online-label-row { display: flex; align-items: center; justify-content: space-between; gap: 8px; height: 20px; } .field-status { display: inline-flex; align-items: center; gap: 4px; font-size: 12px; color: #2563eb; } .field-status.is-idle { color: #94a3b8; } .branch-hint { margin: 0; font-size: 12px; color: #b45309; } .commit-panel { display: grid; gap: 6px; margin-top: 14px; padding: 12px 14px; border: 1px solid #e5eaf2; border-radius: 8px; background: #f8fafc; min-height: 56px; } .commit-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; height: 20px; } .commit-head-title { font-size: 13px; color: #94a3b8; } .commit-skeleton { padding: 2px 0 4px; } .commit-skeleton :deep(.el-skeleton__paragraph) { margin-top: 8px; } .commit-skeleton :deep(.el-skeleton__item) { background: #e8edf5; } .commit-row { display: flex; gap: 10px; font-size: 13px; line-height: 20px; } .commit-label { flex: 0 0 40px; color: #718096; } .commit-id { color: #2563eb; font-variant-numeric: tabular-nums; } .commit-text { color: #172033; word-break: break-all; } .commit-empty { font-size: 13px; color: #718096; } @media (max-width: 640px) { .online-form { grid-template-columns: 1fr; gap: 14px; } }
.uploaded-file-card { display: flex; align-items: center; gap: 18px; min-height: 116px; padding: 18px 20px; border: 1px solid #dbe6f5; border-radius: 12px; background: linear-gradient(135deg, #f8fbff 0%, #f2f7ff 100%); }
.uploaded-file-icon { position: relative; display: flex; flex: 0 0 76px; width: 76px; height: 76px; align-items: center; justify-content: center; border-radius: 14px; background: linear-gradient(135deg, #60a5fa 0%, #2563eb 100%); box-shadow: 0 6px 16px rgba(37, 99, 235, 0.22); color: #fff; }
.uploaded-file-icon .el-icon { font-size: 40px; }
.uploaded-file-icon > span { position: absolute; right: -7px; bottom: -7px; padding: 2px 7px; border-radius: 6px; background: #0f172a; box-shadow: 0 2px 6px rgba(15, 23, 42, 0.2); color: #fff; font-size: 10px; font-weight: 700; letter-spacing: 0.5px; }
.uploaded-file-body { flex: 1; min-width: 0; }
.uploaded-file-title { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; }
.uploaded-file-title strong { overflow: hidden; color: #172033; font-size: 16px; font-weight: 600; text-overflow: ellipsis; white-space: nowrap; }
.uploaded-file-meta { margin-top: 6px; color: #64748b; font-size: 13px; }
.uploaded-file-sha { display: flex; align-items: baseline; gap: 8px; margin-top: 8px; color: #94a3b8; font-size: 12px; }
.uploaded-file-sha code { padding: 3px 8px; border-radius: 6px; background: rgba(15, 23, 42, 0.05); color: #475569; font-family: ui-monospace, SFMono-Regular, Menlo, monospace; word-break: break-all; }
.uploaded-file-action { flex-shrink: 0; align-self: flex-start; }
@media (max-width: 640px) {
  .uploaded-file-card { flex-wrap: wrap; gap: 12px; padding: 14px; }
  .uploaded-file-action { align-self: auto; }
}
.package-disabled-alert { margin-top: 4px; }
/* 打包产物 / 历史包下拉项：唯一标识 + 文件信息 + 来源，三列对齐，避免同名同大小难区分。 */
.package-option { display: grid; grid-template-columns: auto minmax(0, 1fr) auto; align-items: center; gap: 10px; width: 100%; min-width: 0; }
.option-key { flex-shrink: 0; min-width: 46px; padding: 3px 7px; border-radius: 6px; background: #eef2ff; color: #4f46e5; font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: 11px; font-weight: 600; text-align: center; white-space: nowrap; }
.option-key-version { min-width: 92px; background: #eff6ff; color: #2563eb; overflow: hidden; text-overflow: ellipsis; }
.option-main { display: grid; align-items: stretch; gap: 3px; min-width: 0; font-size: inherit; color: inherit; }
.option-line { display: flex; align-items: baseline; gap: 8px; min-width: 0; }
.option-name { overflow: hidden; color: #172033; font-size: 13px; font-weight: 600; text-overflow: ellipsis; white-space: nowrap; }
.option-size { flex-shrink: 0; color: #64748b; font-size: 12px; }
.option-sub { display: flex; flex-wrap: wrap; gap: 2px 10px; color: #94a3b8; font-size: 11px; font-variant-numeric: tabular-nums; }
.option-sha { color: #64748b; font-family: ui-monospace, SFMono-Regular, Menlo, monospace; }
.package-option .el-tag { flex-shrink: 0; }
.summary-code { flex-shrink: 0; padding: 2px 8px; border-radius: 6px; background: #eef2ff; color: #4f46e5; font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: 12px; font-weight: 600; }
.summary-code-version { background: #eff6ff; color: #2563eb; }
</style>

<style>
.release-package-select-popper .el-select-dropdown__item { height: auto; min-height: 48px; padding: 8px 12px; line-height: normal; }
.release-package-select-popper .package-option { display: grid; grid-template-columns: auto minmax(0, 1fr) auto; align-items: center; gap: 10px; min-width: 0; }
</style>
