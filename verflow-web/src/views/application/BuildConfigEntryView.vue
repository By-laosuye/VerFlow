<script setup lang="ts">
import { Coin, Delete, Download, Key, Plus, Refresh, Search } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppDialog from '@/components/AppDialog.vue'
import { fetchApplications, type Application } from '@/api/application'
import { getRequestErrorMessage } from '@/api/http'
import { cancelBuildTask, createBuildConfigWithSource, createBuildTask, createGitCredential, downloadBuildArtifact, fetchApplicationSourceConfig, fetchBuildConfigs, fetchBuildTaskLogs, fetchBuildTasks, fetchEnabledGitCredentials, fetchRemoteBranches, removeBuildConfig, removeBuildTask, updateBuildConfigWithSource, type ApplicationSourceConfigPayload, type BuildConfig, type BuildConfigPayload, type BuildConfigStepPayload, type BuildOperationType, type BuildTask, type BuildTaskStatus, type BuildTool, type GitCredential, type GitCredentialPayload } from '@/api/delivery'
import { fetchEnvironments, type Environment } from '@/api/environment'
import { useListQuerySync } from '@/composables/useListQuerySync'

/** 构建配置工作台，按应用查看多环境构建配置与后续接入的打包记录。 */
const applications = ref<Application[]>([])
const environments = ref<Environment[]>([])
const credentials = ref<GitCredential[]>([])
const buildConfigs = ref<BuildConfig[]>([])
const applicationConfigCounts = ref<Record<number, number>>({})
const buildTasks = ref<BuildTask[]>([])
const buildTaskTotal = ref(0)
const buildTaskPageNo = ref(1)
const buildTaskPageSize = ref(10)
const selectedApplicationId = ref<number>()
const recordApplicationId = ref<number>()
const recordEnvironmentId = ref<number>()
const keyword = ref('')
useListQuerySync(
  { keyword, pageNo: buildTaskPageNo, pageSize: buildTaskPageSize, applicationId: selectedApplicationId },
  { keyword: '', pageNo: 1, pageSize: 10, applicationId: undefined },
)
const loadingApplications = ref(false)
const loadingConfigs = ref(false)
const router = useRouter()
const route = useRoute()
/** 消息跳转带来的打包任务号，用于定位并高亮对应记录。 */
const focusTaskNo = ref('')
/** 已高亮的任务号，避免轮询刷新反复滚动页面。 */
const highlightedTaskNo = ref('')
/** 任务不在当前页时只提示一次，避免定时刷新反复弹窗。 */
let focusMissed = false
const configDialogVisible = ref(false)
const submitting = ref(false)
const branchLoading = ref(false)
const branchOptions = ref<string[]>([])
const branchLoadError = ref('')
const editingConfig = ref<BuildConfig>()
const configFormRef = ref<FormInstance>()
const credentialDialogVisible = ref(false)
const credentialSubmitting = ref(false)
const credentialFormRef = ref<FormInstance>()
const configForm = reactive<BuildConfigPayload>({
  configCode: '', configName: '', applicationId: 0, environmentId: undefined as unknown as number, repositoryUrl: '', gitCredentialId: null, defaultBranch: '', buildTool: 'MAVEN',
  artifactSourcePath: '', artifactPackagingMode: 'FILE', artifactNameRule: '', timeoutSeconds: 1800, status: 1, remark: '', steps: [],
})
const buildCommand = ref('')
const buildDirectory = ref('')
const sourceForm = reactive<ApplicationSourceConfigPayload>({ repositoryUrl: '', gitCredentialId: null, defaultBranch: '', remark: '' })
const credentialForm = reactive<GitCredentialPayload>({ credentialName: '', credentialType: 'USERNAME_PASSWORD', loginName: '', secret: '', status: 1, remark: '' })
const buildTaskDialogVisible = ref(false)
const buildingConfig = ref<BuildConfig>()
const logDialogVisible = ref(false)
const activeTask = ref<BuildTask>()
const logContent = ref('')
const logOffset = ref(0)
let logTimer: number | undefined
let taskRefreshTimer: number | undefined

const configRules: FormRules = {
  applicationId: [{ required: true, message: '请选择应用', trigger: 'change' }],
  configName: [{ required: true, message: '请输入配置名称', trigger: 'blur' }],
  environmentId: [{ required: true, message: '请选择环境', trigger: 'change' }],
  defaultBranch: [{ required: true, message: '请输入构建分支', trigger: 'blur' }],
  artifactSourcePath: [{ required: true, message: '请输入产物路径', trigger: 'blur' }],
  artifactNameRule: [{ required: true, message: '请输入包文件名', trigger: 'blur' }],
}
const credentialRules: FormRules = {
  credentialName: [{ required: true, message: '请输入凭证名称', trigger: 'blur' }],
  loginName: [{ required: true, message: '请输入 Git 登录用户名', trigger: 'blur' }],
}

const selectedApplication = computed(() => applications.value.find((item) => item.id === selectedApplicationId.value))
const applicationNameMap = computed(() => new Map(applications.value.map((item) => [item.id, item.applicationName])))
const environmentNameMap = computed(() => new Map(environments.value.map((item) => [item.id, item.environmentName])))

/** 返回应用类型显示文本。 */
function getApplicationTypeLabel(applicationType: Application['applicationType']): string {
  return { ZIP: '前端 ZIP', JAR: '后端 JAR', WAR: '后端 WAR' }[applicationType]
}

/** 加载左侧应用清单及环境字典。 */
async function loadBaseData(): Promise<void> {
  loadingApplications.value = true
  try {
    const [applicationPage, environmentPage, credentialList] = await Promise.all([
      fetchApplications(keyword.value.trim(), 1, 100),
      fetchEnvironments('', 1, 100),
      fetchEnabledGitCredentials(),
    ])
    applications.value = applicationPage.records
    environments.value = environmentPage.records.filter((item) => item.status === 1)
    credentials.value = credentialList
    await loadApplicationConfigCounts()
    // 工作台首次进入始终展示全部配置，由用户主动选择左侧应用后再筛选。
    selectedApplicationId.value = undefined
    await loadSelectedApplication()
  } catch {
    ElMessage.error('应用列表加载失败')
  } finally {
    loadingApplications.value = false
  }
}

/** 并行读取当前应用列表的配置总数，避免数量只在选中应用后才显示。 */
async function loadApplicationConfigCounts(): Promise<void> {
  const countEntries = await Promise.all(applications.value.map(async (application) => {
    const page = await fetchBuildConfigs(application.id, 1, 1)
    return [application.id, page.total] as const
  }))
  applicationConfigCounts.value = Object.fromEntries(countEntries)
}

/** 读取指定应用的代码来源，用于新增或编辑环境构建配置。 */
async function loadSourceConfig(applicationId: number): Promise<void> {
  try {
    const sourceConfig = await fetchApplicationSourceConfig(applicationId)
    Object.assign(sourceForm, {
      repositoryUrl: sourceConfig?.repositoryUrl ?? '',
      gitCredentialId: sourceConfig?.gitCredentialId ?? null,
      defaultBranch: sourceConfig?.defaultBranch ?? '',
      remark: sourceConfig?.remark ?? '',
    })
  } catch {
    ElMessage.error('代码来源加载失败')
  }
}

/** 根据当前仓库地址和凭证加载可选远程分支，不保存表单。 */
async function loadRemoteBranches(): Promise<void> {
  const repositoryUrl = sourceForm.repositoryUrl.trim()
  if (!repositoryUrl) { ElMessage.warning('请先输入 Git 仓库地址'); return }
  branchLoading.value = true
  branchLoadError.value = ''
  try {
    const branches = await fetchRemoteBranches(configForm.applicationId, { repositoryUrl, gitCredentialId: sourceForm.gitCredentialId })
    branchOptions.value = branches
    if (!branches.length) branchLoadError.value = '未读取到远程分支，可手动输入分支名称'
  } catch (error) {
    branchOptions.value = []
    branchLoadError.value = error instanceof Error ? error.message : '远程分支加载失败'
  } finally { branchLoading.value = false }
}

/** 仓库或凭证变更后清除旧分支列表，避免错误复用。 */
function resetBranchOptions(): void {
  branchOptions.value = []
  branchLoadError.value = ''
}

/** 打开新增 Git 凭证弹窗。 */
function openCredentialDialog(): void {
  Object.assign(credentialForm, { credentialName: '', credentialType: 'USERNAME_PASSWORD', loginName: '', secret: '', status: 1, remark: '' })
  credentialDialogVisible.value = true
}

/** 保存新增凭证并自动选中。 */
async function saveCredential(): Promise<void> {
  const valid = await credentialFormRef.value?.validate().catch(() => false)
  if (!valid || !credentialForm.secret) { if (!credentialForm.secret) ElMessage.warning('请填写密码或私钥内容'); return }
  credentialSubmitting.value = true
  try {
    const credential = await createGitCredential(credentialForm)
    credentials.value = await fetchEnabledGitCredentials()
    sourceForm.gitCredentialId = credential.id
    credentialDialogVisible.value = false
    resetBranchOptions()
    ElMessage.success('Git 凭证已新增并选中')
  } catch {
    ElMessage.error('Git 凭证保存失败')
  } finally { credentialSubmitting.value = false }
}

/** 加载全部或当前选中应用的构建配置，以及筛选后的打包记录。 */
async function loadSelectedApplication(): Promise<void> {
  loadingConfigs.value = true
  try {
    const [configPage, taskPage] = await Promise.all([
      fetchBuildConfigs(selectedApplicationId.value),
      fetchBuildTasks(recordApplicationId.value, recordEnvironmentId.value, undefined, buildTaskPageNo.value, buildTaskPageSize.value),
    ])
    buildConfigs.value = configPage.records
    buildTasks.value = taskPage.records
    buildTaskTotal.value = taskPage.total
  } catch {
    ElMessage.error('构建配置加载失败')
  } finally {
    loadingConfigs.value = false
  }
  await focusTaskRow()
}

/**
 * 应用消息跳转参数。
 * 打包记录面板有自己的应用/环境筛选，与左侧应用选中互不影响，
 * 因此带 taskNo 跳转时要把记录筛选也设成该应用，否则目标记录根本不在列表里。
 * 任务号按平台生成的格式做白名单校验，与后端渲染器的限制保持一致。
 */
function applyRouteFocus(): void {
  const rawTaskNo = route.query.taskNo
  if (typeof rawTaskNo !== 'string' || !/^[A-Za-z0-9_-]{1,64}$/.test(rawTaskNo)) return
  focusTaskNo.value = rawTaskNo
  const rawApplicationId = route.query.applicationId
  if (typeof rawApplicationId !== 'string' || !/^\d+$/.test(rawApplicationId)) return
  const applicationId = Number(rawApplicationId)
  if (Number.isSafeInteger(applicationId) && applicationId > 0) {
    recordApplicationId.value = applicationId
  }
}

/** 定位并高亮消息指向的打包记录；不在当前页时只提示一次，不自动翻页猜测。 */
async function focusTaskRow(): Promise<void> {
  const taskNo = focusTaskNo.value
  if (!taskNo || highlightedTaskNo.value === taskNo) return
  if (!buildTasks.value.some(task => task.taskNo === taskNo)) {
    if (!focusMissed) {
      focusMissed = true
      ElMessage.info(`打包记录 ${taskNo} 不在当前页，请调整筛选条件后查看`)
    }
    return
  }
  highlightedTaskNo.value = taskNo
  await nextTick()
  document.querySelector('.record-panel .is-focus-task')?.scrollIntoView({ behavior: 'smooth', block: 'center' })
}

/** 命中消息定位的打包记录行高亮。 */
function taskRowClass({ row }: { row: BuildTask }): string {
  return highlightedTaskNo.value !== '' && row.taskNo === highlightedTaskNo.value ? 'is-focus-task' : ''
}

/** 选中应用后按应用筛选右侧构建配置；打包记录保留自身筛选条件。 */
async function selectApplication(applicationId: number): Promise<void> {
  if (selectedApplicationId.value === applicationId) return
  selectedApplicationId.value = applicationId
  await loadSelectedApplication()
}

/** 应用或环境筛选变更后从第一页查询全部符合条件的打包记录。 */
async function changeRecordFilters(): Promise<void> {
  buildTaskPageNo.value = 1
  await loadSelectedApplication()
}

/** 搜索左侧应用列表。 */
async function searchApplications(): Promise<void> {
  await loadBaseData()
}

/** 进入独立页面新增构建配置；应用由新增页面自行选择。 */
async function goCreate(): Promise<void> {
  await router.push({ name: 'build-config-create' })
}

/** 进入独立页面编辑指定构建配置。 */
async function goEdit(config: BuildConfig): Promise<void> {
  await router.push({ name: 'build-config-edit', params: { id: config.id } })
}

/** 将已保存受控步骤展示为用户熟悉的命令文本。 */
function formatBuildCommand(operationType: BuildOperationType, argumentsValue: string[]): string {
  const commandPrefix: Record<BuildOperationType, string> = { MAVEN_EXECUTE: 'mvn', NPM_INSTALL: 'npm install', NPM_RUN: 'npm run', PNPM_INSTALL: 'pnpm install', PNPM_RUN: 'pnpm run' }
  return [commandPrefix[operationType], ...argumentsValue].filter(Boolean).join(' ')
}

/** 将配置中的受控步骤组合为列表展示用打包命令。 */
function getBuildCommandText(config: BuildConfig): string {
  return config.steps.map((step) => formatBuildCommand(step.operationType, step.arguments)).join(' && ') || '-'
}

/** 将单条构建命令转换为受控构建步骤，禁止作为 Shell 文本直接执行。 */
function parseBuildCommand(command: string, stepOrder: number): { buildTool: BuildTool; step: BuildConfigStepPayload } {
  const normalized = command.trim()
  if (!normalized || /[\r\n\u0000;&|`$<>]/.test(normalized)) throw new Error('打包命令包含非法字符')
  const parts = normalized.split(/\s+/)
  const [tool, action, ...remaining] = parts
  let buildTool: BuildTool
  let operationType: BuildOperationType
  let argumentsValue: string[]
  if (tool === 'mvn') { buildTool = 'MAVEN'; operationType = 'MAVEN_EXECUTE'; argumentsValue = parts.slice(1) } else if ((tool === 'npm' || tool === 'pnpm') && action === 'install') { buildTool = tool.toUpperCase() as BuildTool; operationType = `${tool.toUpperCase()}_INSTALL` as BuildOperationType; argumentsValue = remaining } else if ((tool === 'npm' || tool === 'pnpm') && action === 'run' && remaining.length) { buildTool = tool.toUpperCase() as BuildTool; operationType = `${tool.toUpperCase()}_RUN` as BuildOperationType; argumentsValue = remaining } else throw new Error('仅支持 mvn、npm install、npm run、pnpm install 或 pnpm run')
  if (operationType !== 'NPM_INSTALL' && operationType !== 'PNPM_INSTALL' && !argumentsValue.length) throw new Error('请补充打包命令参数')
  return { buildTool, step: { stepOrder, stepName: `打包命令${stepOrder}`, operationType, arguments: argumentsValue, workingDirectory: buildDirectory.value.trim(), timeoutSeconds: null, remark: '' } }
}

/** 打开新增或编辑构建配置弹窗。 */
async function openConfigDialog(config?: BuildConfig): Promise<void> {
  if (!selectedApplicationId.value) { ElMessage.warning('请先选择应用'); return }
  editingConfig.value = config
  if (config) {
    Object.assign(configForm, { ...config, steps: [] })
    buildDirectory.value = config.steps[0]?.workingDirectory ?? ''
    buildCommand.value = config.steps.map((step) => formatBuildCommand(step.operationType, step.arguments)).join(' && ')
    branchOptions.value = [config.defaultBranch]
  } else {
    Object.assign(configForm, { configCode: '', configName: '', applicationId: selectedApplicationId.value, environmentId: undefined as unknown as number, repositoryUrl: '', gitCredentialId: null, defaultBranch: '', buildTool: selectedApplication.value?.applicationType === 'ZIP' ? 'PNPM' : 'MAVEN', artifactSourcePath: '', artifactPackagingMode: selectedApplication.value?.applicationType === 'ZIP' ? 'DIRECTORY_TO_ZIP' : 'FILE', artifactNameRule: '', timeoutSeconds: 600, status: 1, remark: '', steps: [] })
    buildDirectory.value = ''
    buildCommand.value = ''
    branchOptions.value = []
  }
  await loadSourceConfig(configForm.applicationId)
  configDialogVisible.value = true
}

/** 切换关联应用后，带出新应用已有的 Git 仓库和凭证。 */
async function changeConfigApplication(applicationId: number): Promise<void> {
  await loadSourceConfig(applicationId)
  if (!editingConfig.value) configForm.defaultBranch = ''
  resetBranchOptions()
}

/** 组装构建配置提交参数。 */
function createConfigPayload(): BuildConfigPayload {
  const commands = buildCommand.value.split('&&')
  if (!commands.length || commands.some((item) => !item.trim())) throw new Error('请使用 && 正确分隔打包命令')
  const parsedCommands = commands.map((command, index) => parseBuildCommand(command, index + 1))
  if (parsedCommands.some((item) => item.buildTool !== parsedCommands[0].buildTool)) throw new Error('同一配置的多条命令必须使用同一种构建工具')
  const configCode = editingConfig.value?.configCode || `build-${configForm.applicationId}-${configForm.environmentId}`
  return { ...configForm, repositoryUrl: sourceForm.repositoryUrl, gitCredentialId: sourceForm.gitCredentialId, configCode, buildTool: parsedCommands[0].buildTool, steps: parsedCommands.map((item) => item.step) }
}

/** 新增或更新当前应用的环境构建配置。 */
async function saveConfig(): Promise<void> {
  const valid = await configFormRef.value?.validate().catch(() => false)
  if (!valid) return
  if (!sourceForm.repositoryUrl.trim()) { ElMessage.warning('请输入 Git 仓库地址'); return }
  if (!buildCommand.value.trim()) { ElMessage.warning('请输入打包命令'); return }
  submitting.value = true
  try {
    const payload = createConfigPayload()
    sourceForm.defaultBranch = payload.defaultBranch
    if (editingConfig.value) await updateBuildConfigWithSource(editingConfig.value.id, { sourceConfig: sourceForm, buildConfig: payload })
    else await createBuildConfigWithSource({ sourceConfig: sourceForm, buildConfig: payload })
    ElMessage.success(editingConfig.value ? '构建配置已更新' : '构建配置已创建')
    configDialogVisible.value = false
    selectedApplicationId.value = payload.applicationId
    await loadSelectedApplication()
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '构建配置保存失败')
  } finally { submitting.value = false }
}

/** 删除构建配置前执行二次确认。 */
async function deleteConfig(config: BuildConfig): Promise<void> {
  try {
    await ElMessageBox.confirm(`确认删除“${config.configName}”吗？`, '删除构建配置', { type: 'warning' })
    await removeBuildConfig(config.id)
    ElMessage.success('构建配置已删除')
    await loadSelectedApplication()
    await loadApplicationConfigCounts()
  } catch (error) {
    if (error !== 'cancel' && error !== 'close') ElMessage.error(getRequestErrorMessage(error, '删除构建配置失败'))
  }
}

/** 打开打包任务确认窗；任务只使用已保存配置的默认分支，不允许临时改写。 */
function openBuildTaskDialog(config: BuildConfig): void {
  buildingConfig.value = config
  buildTaskDialogVisible.value = true
}

/** 创建任务后由服务端异步执行，页面只刷新记录。 */
async function createTask(): Promise<void> {
  if (!buildingConfig.value) return
  try {
    await createBuildTask(buildingConfig.value.id)
    ElMessage.success('已进入打包队列')
    buildTaskDialogVisible.value = false
    await loadSelectedApplication()
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '创建打包任务失败')
  }
}

/** 取消正在排队或执行的任务。 */
async function cancelTask(task: BuildTask): Promise<void> {
  try {
    await ElMessageBox.confirm(`确认取消任务 ${task.taskNo} 吗？`, '取消打包', { type: 'warning' })
    await cancelBuildTask(task.id)
    ElMessage.success('已提交取消请求')
    await loadSelectedApplication()
  } catch { /* 用户取消时不提示。 */ }
}

/** 终态任务允许删除，服务端会同步清理日志和制品。 */
async function deleteTask(task: BuildTask): Promise<void> {
  try {
    await ElMessageBox.confirm(`删除任务 ${task.taskNo} 的日志和制品后不可恢复，确认继续吗？`, '删除打包记录', { type: 'warning' })
    await removeBuildTask(task.id)
    ElMessage.success('打包记录已删除')
    await loadSelectedApplication()
  } catch (error) {
    if (error !== 'cancel' && error !== 'close') ElMessage.error(getRequestErrorMessage(error, '删除打包记录失败'))
  }
}

/** 打开日志弹窗并从头开始读取日志增量。 */
async function openLogs(task: BuildTask): Promise<void> {
  activeTask.value = task
  logContent.value = ''
  logOffset.value = 0
  logDialogVisible.value = true
  await pollLogs()
}

/** 执行中任务每两秒读取日志增量；终态任务只读取一次。 */
async function pollLogs(): Promise<void> {
  if (!activeTask.value || !logDialogVisible.value) return
  try {
    const log = await fetchBuildTaskLogs(activeTask.value.id, logOffset.value)
    logContent.value += log.content
    logOffset.value = log.nextOffset
    if (!log.finished) logTimer = window.setTimeout(pollLogs, 2000)
  } catch {
    ElMessage.error('日志读取失败')
  }
}

/** 关闭日志弹窗时停止轮询。 */
function closeLogs(): void {
  if (logTimer) window.clearTimeout(logTimer)
  logTimer = undefined
}

/** 转换任务状态为 Element Plus 标签颜色。 */
function getTaskStatusType(status: BuildTaskStatus): 'success' | 'warning' | 'danger' | 'info' {
  return status === '成功' ? 'success' : status === '失败' || status === '超时' ? 'danger' : status === '执行中' ? 'warning' : 'info'
}

/** 展示任务耗时。 */
function formatDuration(seconds: number | null): string {
  return seconds === null ? '-' : seconds < 60 ? `${seconds} 秒` : `${Math.floor(seconds / 60)} 分 ${seconds % 60} 秒`
}

/** 将后端 LocalDateTime 标准化为列表展示时间。 */
function formatDateTime(value: string): string {
  return value ? value.replace('T', ' ').replace(/\.\d+$/, '') : '-'
}

/** 分页切换时重新加载当前应用的打包记录。 */
async function changeBuildTaskPage(pageNo: number): Promise<void> {
  buildTaskPageNo.value = pageNo
  await loadSelectedApplication()
}

/** 切换每页数量时回到第一页，避免请求超出有效页码。 */
async function changeBuildTaskPageSize(pageSize: number): Promise<void> {
  buildTaskPageSize.value = pageSize
  buildTaskPageNo.value = 1
  await loadSelectedApplication()
}

/** 每个任务仅归档一个构建制品，列表和日志弹窗均直接下载该制品。 */
function downloadTaskPackage(task: BuildTask): void {
  const artifact = task.artifacts[0]
  if (!artifact) {
    ElMessage.warning('当前任务没有可下载的制品')
    return
  }
  void downloadBuildArtifact(artifact.id, artifact.artifactName)
}

onMounted(async () => {
  // 先解析消息跳转参数，再加载数据，保证首次查询就带上目标应用
  applyRouteFocus()
  await loadBaseData()
  taskRefreshTimer = window.setInterval(() => {
    if (buildTasks.value.some((task) => task.status === '待排队' || task.status === '执行中')) loadSelectedApplication()
  }, 5000)
})

/**
 * 页面被 keep-alive 缓存后，再次从消息中心跳过来只会改变 query 而不会重建组件，
 * 因此需要在这里重新应用定位参数，否则用户看到的还是上一次的筛选与高亮。
 */
watch(
  () => route.query.taskNo,
  (value) => {
    if (typeof value !== 'string' || value === '' || value === highlightedTaskNo.value) return
    highlightedTaskNo.value = ''
    focusMissed = false
    applyRouteFocus()
    void loadSelectedApplication()
  },
)

onBeforeUnmount(() => {
  closeLogs()
  if (taskRefreshTimer) window.clearInterval(taskRefreshTimer)
})
</script>

<template>
  <main class="build-workspace">
    <header class="workspace-header">
      <div><h1>构建配置</h1><p>按应用维护不同环境的构建规则，并集中查看打包记录。</p></div>
      <el-button type="primary" :icon="Plus" @click="goCreate">新增构建配置</el-button>
    </header>

    <section class="workspace-grid">
      <aside v-loading="loadingApplications" class="application-panel">
        <div class="panel-title"><strong>应用</strong><span>{{ applications.length }} 项</span></div>
        <div class="application-search"><el-input v-model="keyword" clearable placeholder="搜索应用" @keyup.enter="searchApplications"><template #prefix><el-icon><Search /></el-icon></template></el-input></div>
        <el-scrollbar class="application-list">
          <button v-for="application in applications" :key="application.id" type="button" class="application-item" :class="{ 'is-active': application.id === selectedApplicationId }" @click="selectApplication(application.id)">
            <span class="application-item__main">{{ application.applicationName }}</span><span class="application-item__count">{{ applicationConfigCounts[application.id] ?? 0 }} 项</span><span class="application-item__meta">{{ getApplicationTypeLabel(application.applicationType) }}</span>
          </button>
          <el-empty v-if="!applications.length && !loadingApplications" :image-size="56" description="暂无应用" />
        </el-scrollbar>
      </aside>

      <section v-loading="loadingConfigs" class="workspace-panel config-panel">
          <header class="panel-title"><div><strong>{{ selectedApplication ? `${selectedApplication.applicationName} 的构建配置` : '全部构建配置' }}</strong><span class="panel-subtitle">不同环境可分别维护分支、命令与制品规则。</span></div><span>{{ buildConfigs.length }} 项</span></header>
          <el-table :data="buildConfigs" :empty-text="selectedApplication ? '当前应用尚未配置构建规则' : '暂无构建配置'">
            <el-table-column prop="configName" label="配置名称" min-width="190" />
            <el-table-column label="环境" min-width="140"><template #default="{ row }">{{ environmentNameMap.get(row.environmentId) || '未关联环境' }}</template></el-table-column>
            <el-table-column prop="defaultBranch" label="构建分支" min-width="140" />
            <el-table-column label="打包命令" min-width="280" show-overflow-tooltip><template #default="{ row }">{{ getBuildCommandText(row) }}</template></el-table-column>
            <el-table-column prop="artifactSourcePath" label="产物路径" min-width="200" show-overflow-tooltip />
            <el-table-column label="状态" width="90"><template #default="{ row }"><el-tag size="small" :type="row.status === 1 ? 'success' : 'info'">{{ row.status === 1 ? '启用' : '停用' }}</el-tag></template></el-table-column>
            <el-table-column label="操作" width="180" fixed="right"><template #default="{ row }"><el-button v-if="row.status === 1" link type="primary" @click="openBuildTaskDialog(row)">打包</el-button><el-button link type="primary" @click="goEdit(row)">编辑</el-button><el-button link type="danger" @click="deleteConfig(row)">删除</el-button></template></el-table-column>
          </el-table>
      </section>
    </section>

    <section class="workspace-panel record-panel">
      <header class="panel-title record-panel-title"><div><strong>打包记录</strong><span class="panel-subtitle">按应用和环境筛选构建执行结果与制品信息。</span></div><div class="record-filters"><el-select v-model="recordApplicationId" clearable placeholder="应用" @change="changeRecordFilters"><el-option v-for="application in applications" :key="application.id" :label="application.applicationName" :value="application.id" /></el-select><el-select v-model="recordEnvironmentId" clearable placeholder="环境" @change="changeRecordFilters"><el-option v-for="environment in environments" :key="environment.id" :label="environment.environmentName" :value="environment.id" /></el-select></div></header>
          <el-table :data="buildTasks" empty-text="尚未产生打包记录" :row-class-name="taskRowClass">
            <el-table-column label="配置" min-width="150"><template #default="{ row }"><div>{{ row.configName }}</div><div class="task-no" :title="row.taskNo">{{ row.taskNo }}</div></template></el-table-column><el-table-column prop="applicationName" label="应用" min-width="150" /><el-table-column prop="environmentName" label="环境" min-width="120" /><el-table-column prop="branchName" label="分支" min-width="120" />
            <el-table-column label="最新提交" min-width="220"><template #default="{ row }"><div v-if="row.commitId" class="commit-summary"><span class="commit-id">{{ row.commitId.slice(0, 12) }}</span><span v-if="row.commitMessage" class="commit-message" :title="row.commitMessage">{{ row.commitMessage }}</span></div><span v-else>-</span></template></el-table-column><el-table-column label="状态" width="100"><template #default="{ row }"><el-tag size="small" :type="getTaskStatusType(row.status)">{{ row.status }}</el-tag></template></el-table-column><el-table-column label="创建时间" min-width="170"><template #default="{ row }">{{ formatDateTime(row.createTime) }}</template></el-table-column><el-table-column label="耗时" width="105"><template #default="{ row }">{{ formatDuration(row.durationSeconds) }}</template></el-table-column>
            <el-table-column prop="operatorName" label="操作人" width="100" show-overflow-tooltip />
            <el-table-column label="操作" width="210" fixed="right"><template #default="{ row }"><div class="record-actions"><el-button link type="primary" @click="openLogs(row)">日志</el-button><el-button v-if="row.status === '成功'" link type="primary" @click="downloadTaskPackage(row)">下载包</el-button><el-button v-if="row.status === '待排队' || row.status === '执行中'" link type="warning" @click="cancelTask(row)">取消</el-button><el-button v-if="['成功', '失败', '超时', '已取消'].includes(row.status)" :icon="Delete" link type="danger" aria-label="删除打包记录" @click="deleteTask(row)" /></div></template></el-table-column>
          </el-table>
          <div v-if="buildTaskTotal > 0" class="record-pagination"><el-pagination v-model:current-page="buildTaskPageNo" v-model:page-size="buildTaskPageSize" :total="buildTaskTotal" :page-sizes="[10, 20, 50]" layout="total, sizes, prev, pager, next, jumper" @current-change="changeBuildTaskPage" @size-change="changeBuildTaskPageSize" /></div>
    </section>

    <AppDialog v-model="buildTaskDialogVisible" title="创建打包任务" subtitle="确认配置后将按当前分支与代码源发起打包" :icon="Coin" width="480px">
      <el-descriptions v-if="buildingConfig" :column="1" border><el-descriptions-item label="应用">{{ applicationNameMap.get(buildingConfig.applicationId) || '-' }}</el-descriptions-item><el-descriptions-item label="配置">{{ buildingConfig.configName }}</el-descriptions-item><el-descriptions-item label="环境">{{ environmentNameMap.get(buildingConfig.environmentId) || '-' }}</el-descriptions-item></el-descriptions>
      <template #footer><el-button @click="buildTaskDialogVisible = false">取消</el-button><el-button type="primary" @click="createTask">确认打包</el-button></template>
    </AppDialog>

    <AppDialog v-model="logDialogVisible" title="打包日志" subtitle="构建任务执行过程与产物下载" :icon="Download" width="min(1080px, 94vw)" :align-center="false" top="4vh" @closed="closeLogs">
      <el-descriptions v-if="activeTask" :column="2" border class="log-task-summary"><el-descriptions-item label="应用">{{ activeTask.applicationName }}</el-descriptions-item><el-descriptions-item label="环境">{{ activeTask.environmentName }}</el-descriptions-item><el-descriptions-item label="分支">{{ activeTask.branchName }}</el-descriptions-item><el-descriptions-item label="状态"><el-tag size="small" :type="getTaskStatusType(activeTask.status)">{{ activeTask.status }}</el-tag></el-descriptions-item></el-descriptions>
      <pre class="log-content">{{ logContent || '等待日志输出...' }}</pre>
      <template #footer><el-button v-if="activeTask?.status === '成功'" type="primary" :icon="Download" @click="downloadTaskPackage(activeTask)">下载包</el-button><el-button @click="logDialogVisible = false">关闭</el-button></template>
    </AppDialog>

    <AppDialog v-model="configDialogVisible" :title="editingConfig ? '编辑构建配置' : '新增构建配置'" :subtitle="editingConfig ? '调整构建参数，保存后可用于打包' : '配置代码源与构建参数，保存后可用于打包'" :icon="Coin" width="720px" form-layout="side">
      <el-form ref="configFormRef" :model="configForm" :rules="configRules" label-position="top">
        <el-form-item label="关联应用" prop="applicationId"><el-select v-model="configForm.applicationId" filterable placeholder="请选择应用" class="dialog-select" @change="changeConfigApplication"><el-option v-for="application in applications" :key="application.id" :label="`${application.applicationName}（${application.applicationCode}）`" :value="application.id" /></el-select></el-form-item>
        <el-form-item label="Git 仓库" required><el-input v-model="sourceForm.repositoryUrl" maxlength="512" placeholder="例如：http://git.example.com/group/project.git" @input="resetBranchOptions" /></el-form-item>
        <el-form-item label="Git 凭证"><div class="credential-field"><el-select v-model="sourceForm.gitCredentialId" clearable placeholder="公开仓库可不选择" class="dialog-select" @change="resetBranchOptions"><el-option v-for="credential in credentials" :key="credential.id" :label="`${credential.credentialName}（${credential.credentialType === 'USERNAME_PASSWORD' ? '用户名密码' : 'SSH 私钥'}）`" :value="credential.id" /></el-select><el-button :icon="Plus" plain @click="openCredentialDialog">新增凭证</el-button></div></el-form-item>
        <el-form-item label="配置名称" prop="configName"><el-input v-model="configForm.configName" maxlength="128" placeholder="例如：开发环境构建" /></el-form-item>
        <el-form-item label="关联环境" prop="environmentId"><el-select v-model="configForm.environmentId" placeholder="请选择环境" class="dialog-select"><el-option v-for="environment in environments" :key="environment.id" :label="environment.environmentName" :value="environment.id" /></el-select></el-form-item>
        <el-form-item label="构建分支" prop="defaultBranch"><div class="branch-field"><el-select v-model="configForm.defaultBranch" filterable allow-create default-first-option :loading="branchLoading" placeholder="输入仓库地址和凭证后加载，也可手动输入" class="dialog-select"><el-option v-for="branch in branchOptions" :key="branch" :label="branch" :value="branch" /></el-select><el-tooltip content="加载远程分支" placement="top"><el-button :icon="Refresh" :loading="branchLoading" plain class="branch-refresh-button" aria-label="加载远程分支" @click="loadRemoteBranches" /></el-tooltip></div><p v-if="branchLoadError" class="branch-hint">{{ branchLoadError }}</p></el-form-item>
        <el-form-item label="构建目录"><el-input v-model="buildDirectory" maxlength="512" placeholder="留空表示代码根目录" /></el-form-item>
        <el-form-item label="打包命令"><el-input v-model="buildCommand" maxlength="512" placeholder="例如：mvn clean package -DskipTests 或 pnpm install && pnpm run build" /><p class="command-hint">支持 mvn、npm install、npm run、pnpm install、pnpm run；多条命令使用 && 分隔。</p></el-form-item>
        <el-form-item label="产物路径" prop="artifactSourcePath"><el-input v-model="configForm.artifactSourcePath" maxlength="512" /></el-form-item>
        <el-form-item label="归档方式"><el-select v-model="configForm.artifactPackagingMode" class="dialog-select"><el-option value="DIRECTORY_TO_ZIP" label="目录压缩为 ZIP" :disabled="selectedApplication?.applicationType !== 'ZIP'" /><el-option value="FILE" label="单文件归档" /></el-select></el-form-item>
        <el-form-item label="包文件名" prop="artifactNameRule"><el-input v-model="configForm.artifactNameRule" maxlength="255" /></el-form-item>
        <el-form-item label="整体超时"><el-input-number v-model="configForm.timeoutSeconds" :min="60" :max="7200" controls-position="right" /><span class="timeout-unit">秒</span></el-form-item>
        <el-form-item label="备注"><el-input v-model="configForm.remark" type="textarea" :rows="2" maxlength="500" show-word-limit /></el-form-item>
      </el-form>
      <template #footer><el-button @click="configDialogVisible = false">取消</el-button><el-button type="primary" :loading="submitting" @click="saveConfig">保存</el-button></template>
    </AppDialog>

    <AppDialog v-model="credentialDialogVisible" title="新增 Git 凭证" subtitle="登记 Git 仓库认证信息，供构建配置引用" :icon="Key" width="600px" form-layout="side">
      <el-form ref="credentialFormRef" :model="credentialForm" :rules="credentialRules" label-position="top" autocomplete="off">
        <el-form-item label="凭证名称" prop="credentialName"><el-input v-model="credentialForm.credentialName" maxlength="64" /></el-form-item>
        <el-form-item label="认证类型"><el-radio-group v-model="credentialForm.credentialType"><el-radio-button value="USERNAME_PASSWORD">用户名密码</el-radio-button><el-radio-button value="SSH_PRIVATE_KEY">SSH 私钥</el-radio-button></el-radio-group></el-form-item>
        <el-form-item label="用户名" prop="loginName"><el-input v-model="credentialForm.loginName" maxlength="128" autocomplete="off" :placeholder="credentialForm.credentialType === 'SSH_PRIVATE_KEY' ? '例如：git' : 'Git 服务用户名'" /></el-form-item>
        <el-form-item :label="credentialForm.credentialType === 'USERNAME_PASSWORD' ? '密码' : '私钥'"><el-input v-if="credentialForm.credentialType === 'USERNAME_PASSWORD'" v-model="credentialForm.secret" type="password" show-password maxlength="512" name="verflow-git-credential-password" autocomplete="new-password" data-lpignore="true" data-1p-ignore="true" /><el-input v-else v-model="credentialForm.secret" type="textarea" :rows="4" maxlength="16000" name="verflow-git-credential-private-key" autocomplete="off" data-lpignore="true" data-1p-ignore="true" /></el-form-item>
        <el-form-item label="备注"><el-input v-model="credentialForm.remark" type="textarea" :rows="2" maxlength="500" /></el-form-item>
      </el-form>
      <template #footer><el-button @click="credentialDialogVisible = false">取消</el-button><el-button type="primary" :loading="credentialSubmitting" @click="saveCredential">保存</el-button></template>
    </AppDialog>
  </main>
</template>

<style scoped>
.build-workspace { min-height: calc(100vh - 64px); padding: 32px 36px 44px; }
.workspace-header, .panel-title { display: flex; align-items: center; justify-content: space-between; gap: 20px; }.workspace-header { margin-bottom: 24px; }.workspace-header h1 { margin: 0; color: #172033; font-size: 26px; }.workspace-header p, .panel-subtitle { margin: 7px 0 0; color: #718096; font-size: 14px; }
.workspace-grid { display: grid; grid-template-columns: 236px minmax(0, 1fr); align-items: start; gap: 20px; }.application-panel, .workspace-panel { overflow: hidden; border: 1px solid #e5eaf2; border-radius: 8px; background: #fff; }.application-panel { min-height: 310px; }.panel-title { min-height: 64px; padding: 0 20px; border-bottom: 1px solid #e5eaf2; color: #172033; }.panel-title > span { color: #718096; font-size: 13px; font-weight: 400; }.panel-title > div { min-width: 0; }.panel-title strong { display: block; font-size: 16px; }.panel-title .panel-subtitle { display: block; overflow: hidden; max-width: 720px; margin: 4px 0 0; text-overflow: ellipsis; white-space: nowrap; font-size: 12px; font-weight: 400; }
.application-search { padding: 14px 16px; border-bottom: 1px solid #edf0f5; }.application-list { height: 224px; }.application-item { display: grid; grid-template-columns: minmax(0, 1fr) auto; width: 100%; padding: 15px 16px; border: 0; border-bottom: 1px solid #f1f3f7; background: #fff; color: #334155; text-align: left; cursor: pointer; }.application-item:hover { background: #f8fbff; }.application-item.is-active { background: #eff6ff; box-shadow: inset 3px 0 #409eff; }.application-item__main { overflow: hidden; font-size: 14px; font-weight: 600; text-overflow: ellipsis; white-space: nowrap; }.application-item__count { color: #2563eb; font-size: 12px; }.application-item__meta { grid-column: 1 / -1; margin-top: 5px; color: #718096; font-size: 12px; }
.config-panel :deep(.el-table) { min-height: 190px; }.record-panel { margin-top: 20px; }.record-panel :deep(.el-table) { min-height: 320px; }.workspace-panel :deep(.el-table__cell) { padding: 14px 0; }.workspace-panel :deep(.el-table th.el-table__cell) { padding: 12px 0; color: #64748b; font-weight: 600; }.workspace-panel :deep(.el-table .cell) { padding: 0 14px; line-height: 22px; }.workspace-panel :deep(.el-button + .el-button) { margin-left: 12px; }.record-panel-title { align-items: center; }.record-filters { display: flex; gap: 10px; flex: 0 0 auto; }.record-filters :deep(.el-select) { width: 150px; }.commit-summary { display: grid; gap: 3px; min-width: 0; }.commit-id { color: #2563eb; font-family: Consolas, 'Courier New', monospace; }.commit-message { overflow: hidden; color: #718096; font-size: 12px; text-overflow: ellipsis; white-space: nowrap; }.record-actions { display: flex; align-items: center; gap: 12px; min-height: 22px; }.record-actions :deep(.el-button) { margin: 0 !important; }.record-pagination { display: flex; justify-content: flex-end; padding: 14px 20px; border-top: 1px solid #edf0f5; }
/* 打包任务号：消息跳转过来后可据此核对定位到的具体记录。 */
.task-no { margin-top: 2px; color: #94a3b8; font-family: Consolas, 'Courier New', monospace; font-size: 11px; }
/* 消息定位命中的打包记录：淡蓝底 + 左侧色条，便于在长列表中一眼找到。 */
.record-panel :deep(.is-focus-task > td) { background: #eff6ff; }
.record-panel :deep(.is-focus-task > td:first-child) { box-shadow: inset 3px 0 0 #3b82f6; }
.dialog-select { width: 100%; }.credential-field, .branch-field { display: flex; width: 100%; gap: 8px; }.branch-refresh-button { width: 32px; height: 32px; padding: 0; }.branch-hint { width: 100%; margin: 6px 0 0; color: #e6a23c; font-size: 12px; line-height: 18px; }.command-hint { width: 100%; margin: 6px 0 0; color: #718096; font-size: 12px; line-height: 18px; }.timeout-unit { margin-left: 8px; color: #718096; }
.log-task-summary { margin-bottom: 14px; }.log-content { min-height: 52vh; max-height: 58vh; margin: 0; padding: 16px; overflow: auto; border-radius: 6px; background: #172033; color: #d7e1ef; font: 12px/1.7 Consolas, 'Courier New', monospace; white-space: pre-wrap; word-break: break-word; }
@media (max-width: 900px) { .build-workspace { padding: 20px 16px; }.workspace-grid { grid-template-columns: 1fr; }.application-panel { min-height: auto; }.application-list { height: 220px; }.workspace-header { align-items: flex-start; flex-wrap: wrap; }.workspace-header h1 { font-size: 22px; }.record-panel-title { align-items: flex-start; flex-wrap: wrap; padding-top: 14px; padding-bottom: 14px; }.record-filters { width: 100%; }.record-filters :deep(.el-select) { flex: 1; width: auto; } }
</style>
