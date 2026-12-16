<script setup lang="ts">
import { ArrowLeft, CircleCheck, Connection, Key, Plus, Refresh } from '@element-plus/icons-vue'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppDialog from '@/components/AppDialog.vue'
import { fetchApplications, type Application } from '@/api/application'
import { useBreadcrumbBack } from '@/composables/useBreadcrumbBack'
import { useBreadcrumbStore } from '@/stores/breadcrumb'
import { getBreadcrumbLabelKey } from '@/utils/breadcrumb'
import {
  createGitCredential,
  fetchApplicationSourceConfig,
  fetchBuildConfigs,
  fetchEnabledGitCredentials,
  fetchRemoteBranches,
  previewBuildConfig,
  saveApplicationDeliveryConfig,
  testApplicationSourceConnectionDraft,
  updateGitCredential,
  type BuildConfig,
  type BuildConfigPayload,
  type BuildConfigStepPayload,
  type BuildOperationType,
  type BuildTool,
  type GitCredential,
  type GitCredentialPayload,
} from '@/api/delivery'
import JavaHomeInput from '@/components/JavaHomeInput.vue'

/** 应用代码来源和受控构建配置页面，不执行真实构建。 */

const route = useRoute()
const router = useRouter()
const applicationId = Number(route.params.id)
const breadcrumbStore = useBreadcrumbStore()
const { goBack } = useBreadcrumbBack()
const breadcrumbKey = getBreadcrumbLabelKey(route) ?? ''
const application = ref<Application>()
const credentials = ref<GitCredential[]>([])
const buildConfig = ref<BuildConfig>()
const loading = ref(false)
const deliverySaving = ref(false)
const sourceTesting = ref(false)
const sourceConnectionVerified = ref(false)
const branchLoading = ref(false)
const branchLoadError = ref('')
const branchOptions = ref<string[]>([])
const credentialDialogVisible = ref(false)
const buildPreviewing = ref(false)
const editingCredential = ref<GitCredential>()
const sourceFormRef = ref<FormInstance>()
const buildFormRef = ref<FormInstance>()
const credentialFormRef = ref<FormInstance>()
const previewSummary = ref('')

const sourceForm = reactive({ repositoryUrl: '', gitCredentialId: null as number | null, defaultBranch: '', remark: '' })
const credentialForm = reactive<GitCredentialPayload>({
  credentialName: '', credentialType: 'USERNAME_PASSWORD', loginName: '', secret: '', status: 1, remark: '',
})
const buildForm = reactive<BuildConfigPayload>({
  configCode: '', configName: '', applicationId, environmentId: 0, repositoryUrl: '', gitCredentialId: null, defaultBranch: '', buildTool: 'PNPM', jdkHome: '',
  artifactSourcePath: '', artifactPackagingMode: 'DIRECTORY_TO_ZIP',
  artifactNameRule: '', timeoutSeconds: 1800, status: 1, remark: '', steps: [],
})
const buildWorkingDirectory = ref('')
const buildCommand = ref('')

const sourceRules: FormRules = {
  repositoryUrl: [{ required: true, message: '请输入 Git 仓库地址', trigger: 'blur' }],
  defaultBranch: [{ required: true, message: '请输入默认分支', trigger: 'blur' }],
}
const credentialRules: FormRules = {
  credentialName: [{ required: true, message: '请输入凭证名称', trigger: 'blur' }],
  credentialType: [{ required: true, message: '请选择认证类型', trigger: 'change' }],
  loginName: [{ required: true, message: '请输入 Git 登录用户名', trigger: 'blur' }],
}
const buildRules: FormRules = {
  artifactSourcePath: [{ required: true, message: '请输入产物来源路径', trigger: 'blur' }],
  artifactNameRule: [{ required: true, message: '请输入包文件名', trigger: 'blur' }],
}

const applicationTypeLabel = computed(() => ({ ZIP: '前端 ZIP', JAR: '后端 JAR', WAR: '后端 WAR' }[application.value?.applicationType ?? 'ZIP']))
/** ZIP 应用为静态前端产物，构建过程不调用 Maven，页面不展示也不提交构建 JDK。 */
const isZipApplication = computed(() => application.value?.applicationType === 'ZIP')
const credentialDialogTitle = computed(() => (editingCredential.value ? '编辑 Git 凭证' : '新增 Git 凭证'))

/** 加载页面所需的应用、环境、代码来源和构建配置。 */
async function loadData(): Promise<void> {
  loading.value = true
  try {
    const [applicationPage, sourceConfig, credentialList, configPage] = await Promise.all([
      fetchApplications('', 1, 100), fetchApplicationSourceConfig(applicationId),
      fetchEnabledGitCredentials(), fetchBuildConfigs(applicationId),
    ])
    application.value = applicationPage.records.find((item) => item.id === applicationId)
    if (!application.value) {
      breadcrumbStore.clearLabel(breadcrumbKey)
      ElMessage.error('应用不存在或已删除')
      await router.replace({ name: 'application-management' })
      return
    }
    breadcrumbStore.setLabel(breadcrumbKey, application.value.applicationName)
    credentials.value = credentialList
    buildConfig.value = configPage.records[0]
    sourceForm.repositoryUrl = sourceConfig?.repositoryUrl ?? ''
    sourceForm.gitCredentialId = sourceConfig?.gitCredentialId ?? null
    sourceForm.defaultBranch = sourceConfig?.defaultBranch ?? ''
    sourceForm.remark = sourceConfig?.remark ?? ''
    initializeBuildForm(buildConfig.value)
  } catch {
    ElMessage.error('构建配置加载失败')
  } finally {
    loading.value = false
  }
}

/** 根据已输入仓库地址和所选凭证读取远程分支，输入未完成时不发起请求。 */
async function loadRemoteBranches(): Promise<void> {
  const repositoryUrl = sourceForm.repositoryUrl.trim()
  if (!repositoryUrl || !/^https?:\/\/.+|^ssh:\/\/.+|^[^@\s]+@[^:\s]+:.+$/.test(repositoryUrl)) {
    branchOptions.value = []
    branchLoadError.value = '请先填写合法的 Git 仓库地址后再加载分支。'
    ElMessage.warning(branchLoadError.value)
    return
  }
  branchLoading.value = true
  branchLoadError.value = ''
  try {
    branchOptions.value = await fetchRemoteBranches(applicationId, { repositoryUrl, gitCredentialId: sourceForm.gitCredentialId })
    if (sourceForm.defaultBranch && !branchOptions.value.includes(sourceForm.defaultBranch)) {
      branchOptions.value = [sourceForm.defaultBranch, ...branchOptions.value]
    }
  } catch {
    branchOptions.value = sourceForm.defaultBranch ? [sourceForm.defaultBranch] : []
    branchLoadError.value = '未读取到远程分支，可检查仓库地址与凭证后重试，或手动填写分支。'
    ElMessage.error('远程分支加载失败，请检查仓库地址、凭证和后端服务状态')
  } finally {
    branchLoading.value = false
  }
}


/** 测试当前表单草稿的 Git 服务连通性，不保存代码来源、不拉取代码或执行构建。 */
async function testSourceConnection(): Promise<void> {
  if (!sourceForm.repositoryUrl.trim()) {
    ElMessage.warning('请先填写 Git 仓库地址')
    return
  }
  sourceTesting.value = true
  try {
    const result = await testApplicationSourceConnectionDraft(applicationId, {
      repositoryUrl: sourceForm.repositoryUrl.trim(),
      gitCredentialId: sourceForm.gitCredentialId,
    })
    sourceConnectionVerified.value = result.success
    result.success ? ElMessage.success(`${result.message}，现在可以保存代码来源`) : ElMessage.error(result.message)
  } catch {
    sourceConnectionVerified.value = false
    ElMessage.error('Git 连通性测试失败，请检查仓库地址、凭证和后端服务状态')
  } finally {
    sourceTesting.value = false
  }
}

/** 将已有构建配置或空配置转换为当前页面的构建表单。 */
function initializeBuildForm(config?: BuildConfig): void {
  previewSummary.value = ''
  if (config) {
    const step = config.steps[0]
    if (!step) {
      ElMessage.error('构建配置缺少打包命令，无法编辑')
      return
    }
    Object.assign(buildForm, { ...config, steps: [] })
    // 历史数据可能给 ZIP 应用存过构建 JDK，回填时清空，避免页面上出现无意义配置。
    if (isZipApplication.value) buildForm.jdkHome = ''
    buildWorkingDirectory.value = step.workingDirectory ?? ''
    buildCommand.value = config.steps.map((item) => formatBuildCommand(item.operationType, item.arguments)).join(' && ')
  } else {
    const isZip = application.value?.applicationType === 'ZIP'
    Object.assign(buildForm, {
      configCode: `build-${applicationId}`, configName: `${application.value?.applicationName ?? '应用'}构建`, applicationId, environmentId: 0, repositoryUrl: '', defaultBranch: sourceForm.defaultBranch, buildTool: isZip ? 'PNPM' : 'MAVEN', jdkHome: '',
      artifactSourcePath: '',
      artifactPackagingMode: isZip ? 'DIRECTORY_TO_ZIP' : 'FILE',
      artifactNameRule: '',
      timeoutSeconds: 600, status: 1, remark: '', steps: [],
    })
    buildWorkingDirectory.value = ''
    buildCommand.value = ''
  }
}

/** 将受控步骤转换为用户熟悉的单条构建命令。 */
function formatBuildCommand(operationType: BuildOperationType, argumentsValue: string[]): string {
  const commandPrefix: Record<BuildOperationType, string> = {
    MAVEN_EXECUTE: 'mvn', NPM_INSTALL: 'npm install', NPM_RUN: 'npm run', PNPM_INSTALL: 'pnpm install', PNPM_RUN: 'pnpm run',
  }
  return [commandPrefix[operationType], ...argumentsValue].filter(Boolean).join(' ')
}

/** 将一条构建命令解析为受控工具和参数，禁止将文本直接作为 Shell 命令执行。 */
function parseSingleBuildCommand(command: string, stepOrder: number): { buildTool: BuildTool; step: BuildConfigStepPayload } {
  const normalizedCommand = command.trim()
  if (!normalizedCommand || /[\r\n\u0000;&|`$<>]/.test(normalizedCommand)) {
    throw new Error('打包命令包含非法字符，不支持管道、重定向或命令替换')
  }
  const parts = normalizedCommand.split(/\s+/)
  const [tool, action, ...remaining] = parts
  let buildTool: BuildTool
  let operationType: BuildOperationType
  let argumentsValue: string[]
  if (tool === 'mvn') {
    buildTool = 'MAVEN'
    operationType = 'MAVEN_EXECUTE'
    argumentsValue = parts.slice(1)
  } else if ((tool === 'npm' || tool === 'pnpm') && action === 'install') {
    buildTool = tool.toUpperCase() as BuildTool
    operationType = `${tool.toUpperCase()}_INSTALL` as BuildOperationType
    argumentsValue = remaining
  } else if ((tool === 'npm' || tool === 'pnpm') && action === 'run' && remaining.length > 0) {
    buildTool = tool.toUpperCase() as BuildTool
    operationType = `${tool.toUpperCase()}_RUN` as BuildOperationType
    argumentsValue = remaining
  } else {
    throw new Error('仅支持 mvn、npm install、npm run、pnpm install 或 pnpm run 命令')
  }
  if (operationType !== 'NPM_INSTALL' && operationType !== 'PNPM_INSTALL' && argumentsValue.length === 0) {
    throw new Error('请补充打包命令参数')
  }
  return {
    buildTool,
    step: { stepOrder, stepName: `打包命令${stepOrder}`, operationType, arguments: argumentsValue, workingDirectory: buildWorkingDirectory.value.trim(), timeoutSeconds: null, remark: '' },
  }
}

/** 使用 && 分隔多条命令，并组装为后端所需的受控步骤。 */
function createBuildPayload(): BuildConfigPayload {
  const commandLines = buildCommand.value.split('&&')
  if (!commandLines.length || commandLines.some((item) => !item.trim())) {
    throw new Error('请使用 && 正确分隔多条打包命令')
  }
  const parsedCommands = commandLines.map((command, index) => parseSingleBuildCommand(command, index + 1))
  const buildTool = parsedCommands[0].buildTool
  if (parsedCommands.some((item) => item.buildTool !== buildTool)) {
    throw new Error('同一构建配置的多条命令必须使用同一种构建工具')
  }
  return { ...buildForm, repositoryUrl: sourceForm.repositoryUrl, gitCredentialId: sourceForm.gitCredentialId, buildTool, jdkHome: isZipApplication.value ? null : (buildForm.jdkHome?.trim() || null), steps: parsedCommands.map((item) => item.step) }
}

/** 调用后端静态校验接口，绝不执行真实构建。 */
async function previewBuild(): Promise<void> {
  const valid = await buildFormRef.value?.validate().catch(() => false)
  if (!valid) return
  if (!buildCommand.value.trim()) {
    ElMessage.warning('请输入打包命令')
    return
  }
  buildPreviewing.value = true
  try {
    const preview = await previewBuildConfig(createBuildPayload())
    const commandSummary = preview.steps.map((step) => formatBuildCommand(step.operationType, step.arguments)).join(' && ')
    previewSummary.value = `校验通过：打包命令为 ${commandSummary}，制品名称规则为 ${preview.artifactNameRule}`
    ElMessage.success('构建配置校验通过')
  } catch (error) {
    previewSummary.value = ''
    ElMessage.error(error instanceof Error ? error.message : '构建配置校验未通过')
  } finally {
    buildPreviewing.value = false
  }
}

/** 一次性保存代码来源和当前应用唯一的构建规则。 */
async function saveDeliveryConfig(): Promise<void> {
  const [sourceValid, buildValid] = await Promise.all([
    sourceFormRef.value?.validate().catch(() => false),
    buildFormRef.value?.validate().catch(() => false),
  ])
  if (!sourceValid || !buildValid) return
  if (!sourceConnectionVerified.value) {
    ElMessage.warning('请先通过 Git 连通性测试后再保存全部配置')
    return
  }
  if (!buildCommand.value.trim()) {
    ElMessage.warning('请输入打包命令')
    return
  }
  deliverySaving.value = true
  try {
    const payload = createBuildPayload()
    await saveApplicationDeliveryConfig(applicationId, { sourceConfig: sourceForm, buildConfig: payload })
    ElMessage.success('交付配置已保存')
    await loadData()
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '交付配置保存失败')
  } finally {
    deliverySaving.value = false
  }
}

/** 打开凭证编辑弹窗；凭证明文从不回填。 */
function openCredentialDialog(credential?: GitCredential): void {
  editingCredential.value = credential
  Object.assign(credentialForm, {
    credentialName: credential?.credentialName ?? '', credentialType: credential?.credentialType ?? 'USERNAME_PASSWORD',
    loginName: credential?.loginName ?? '', secret: '', status: credential?.status ?? 1, remark: credential?.remark ?? '',
  })
  credentialDialogVisible.value = true
}

/** 保存 Git 凭证，新增的启用凭证会自动选中以便继续配置代码来源。 */
async function saveCredential(): Promise<void> {
  const valid = await credentialFormRef.value?.validate().catch(() => false)
  if (!valid) return
  if (!editingCredential.value && !credentialForm.secret) {
    ElMessage.warning('请填写密码或私钥内容')
    return
  }
  try {
    const savedCredential = editingCredential.value
      ? await updateGitCredential(editingCredential.value.id, credentialForm)
      : await createGitCredential(credentialForm)
    ElMessage.success('Git 凭证已保存')
    credentialDialogVisible.value = false
    credentials.value = await fetchEnabledGitCredentials()
    if (!editingCredential.value && savedCredential.status === 1) {
      sourceForm.gitCredentialId = savedCredential.id
    }
  } catch {
    ElMessage.error('Git 凭证保存失败')
  }
}

watch([() => sourceForm.repositoryUrl, () => sourceForm.gitCredentialId, () => sourceForm.defaultBranch], () => {
  sourceConnectionVerified.value = false
})
onMounted(loadData)
</script>

<template>
  <main v-loading="loading" class="delivery-page">
    <header class="delivery-page__header">
      <div class="delivery-page__header-nav">
        <el-button :icon="ArrowLeft" text class="back-button" @click="goBack">返回</el-button>
        <span class="nav-separator">/</span>
        <span>应用管理</span>
      </div>
      <div class="application-heading">
        <h1>{{ application?.applicationName || '应用交付配置' }}</h1>
        <div class="application-meta">
          <span class="application-code">{{ application?.applicationCode }}</span>
          <span class="meta-separator" aria-hidden="true"></span>
          <el-tag size="small" effect="plain" :type="application?.applicationType === 'ZIP' ? 'success' : 'primary'">{{ applicationTypeLabel }}</el-tag>
        </div>
        <p class="application-description">维护代码来源与受控构建规则</p>
      </div>
    </header>

    <section class="config-section">
      <div class="section-heading"><div><h2>代码来源</h2><p>维护 Git 仓库、凭证和默认分支，凭证明文不会保存到页面。</p></div></div>
      <el-form ref="sourceFormRef" :model="sourceForm" :rules="sourceRules" label-width="104px" class="source-form">
        <el-form-item label="Git 仓库" prop="repositoryUrl"><el-input v-model="sourceForm.repositoryUrl" maxlength="512" placeholder="http(s)://git.example.com/group/project.git 或 git@git.example.com:group/project.git" /></el-form-item>
        <el-form-item label="Git 凭证"><div class="credential-field"><el-select v-model="sourceForm.gitCredentialId" clearable placeholder="公开仓库可不选择" class="form-select"><el-option v-for="item in credentials" :key="item.id" :label="`${item.credentialName}（${item.credentialType === 'USERNAME_PASSWORD' ? '用户名密码' : 'SSH 私钥'}）`" :value="item.id" /></el-select><el-button :icon="Plus" plain @click="openCredentialDialog()">新增凭证</el-button></div></el-form-item>
        <el-form-item label="默认分支" prop="defaultBranch"><div class="branch-field"><el-select v-model="sourceForm.defaultBranch" filterable allow-create default-first-option :loading="branchLoading" placeholder="填写仓库地址和凭证后加载，也可手动填写" class="form-select"><el-option v-for="branch in branchOptions" :key="branch" :label="branch" :value="branch" /></el-select><el-tooltip content="加载远程分支" placement="top"><el-button :icon="Refresh" :loading="branchLoading" plain class="branch-refresh-button" aria-label="加载远程分支" @click="loadRemoteBranches" /></el-tooltip></div><p v-if="branchLoadError" class="branch-hint">{{ branchLoadError }}</p></el-form-item>
        <el-form-item label="备注"><el-input v-model="sourceForm.remark" type="textarea" :rows="2" maxlength="500" show-word-limit /></el-form-item>
      </el-form>
    </section>

    <section class="config-section">
      <div class="section-heading"><div><h2>构建配置</h2><p>{{ isZipApplication ? '定义构建目录、打包命令和制品归档规则。' : '定义构建目录、构建 JDK、打包命令和制品归档规则。' }}</p></div></div>
      <el-form ref="buildFormRef" :model="buildForm" :rules="buildRules" label-width="104px" class="source-form">
        <el-form-item v-if="!isZipApplication" label="构建 JDK"><JavaHomeInput v-model="buildForm.jdkHome" /><p class="build-command-hint">仅用于本次打包调起的 Maven 子进程，留空则使用全局配置中的构建 JDK。</p></el-form-item>
        <el-form-item label="构建目录"><el-input v-model="buildWorkingDirectory" maxlength="512" placeholder="留空表示代码根目录" /></el-form-item>
        <el-form-item label="打包命令"><el-input v-model="buildCommand" maxlength="512" placeholder="例如：mvn clean package -DskipTests 或 pnpm install && pnpm run build" /><p class="build-command-hint">支持 mvn、npm install、npm run、pnpm install、pnpm run；多条命令使用 && 分隔。</p></el-form-item>
        <el-form-item label="产物路径" prop="artifactSourcePath"><el-input v-model="buildForm.artifactSourcePath" /></el-form-item>
        <el-form-item label="归档方式"><el-select v-model="buildForm.artifactPackagingMode" class="form-select"><el-option value="DIRECTORY_TO_ZIP" label="目录压缩为 ZIP" :disabled="application?.applicationType !== 'ZIP'" /><el-option value="FILE" label="单文件归档" /></el-select></el-form-item>
        <el-form-item label="包文件名" prop="artifactNameRule"><el-input v-model="buildForm.artifactNameRule" maxlength="255" /></el-form-item>
        <el-form-item label="整体超时"><el-input-number v-model="buildForm.timeoutSeconds" :min="60" :max="7200" controls-position="right" /><span class="unit">秒</span></el-form-item>
        <el-form-item label="备注"><el-input v-model="buildForm.remark" type="textarea" :rows="2" maxlength="500" show-word-limit /></el-form-item>
      </el-form>
      <el-alert v-if="previewSummary" :title="previewSummary" type="success" :closable="false" show-icon />
    </section>

    <footer class="delivery-actions">
      <el-button :icon="Connection" :loading="sourceTesting" @click="testSourceConnection">测试连通性</el-button>
      <el-button :icon="CircleCheck" :loading="buildPreviewing" @click="previewBuild">校验构建配置</el-button>
      <el-button type="primary" :loading="deliverySaving" @click="saveDeliveryConfig">保存全部配置</el-button>
    </footer>

    <AppDialog
      v-model="credentialDialogVisible"
      :title="credentialDialogTitle"
      subtitle="登记 Git 仓库认证信息，保存后可供当前应用引用"
      :icon="Key"
      width="600px"
      form-layout="side"
    >
      <el-form ref="credentialFormRef" :model="credentialForm" :rules="credentialRules" label-position="top" autocomplete="off"><el-form-item label="凭证名称" prop="credentialName"><el-input v-model="credentialForm.credentialName" maxlength="64" /></el-form-item><el-form-item label="认证类型" prop="credentialType"><el-radio-group v-model="credentialForm.credentialType"><el-radio-button value="USERNAME_PASSWORD">用户名密码</el-radio-button><el-radio-button value="SSH_PRIVATE_KEY">SSH 私钥</el-radio-button></el-radio-group></el-form-item><el-form-item label="用户名" prop="loginName"><el-input v-model="credentialForm.loginName" maxlength="128" autocomplete="off" :placeholder="credentialForm.credentialType === 'SSH_PRIVATE_KEY' ? '例如：git' : 'Git 服务用户名'" /></el-form-item><el-form-item :label="credentialForm.credentialType === 'USERNAME_PASSWORD' ? '密码' : '私钥'"><el-input v-if="credentialForm.credentialType === 'USERNAME_PASSWORD'" v-model="credentialForm.secret" type="password" show-password maxlength="512" name="verflow-git-credential-password" autocomplete="new-password" data-lpignore="true" data-1p-ignore="true" :placeholder="editingCredential ? '留空表示保留已保存的密码' : '仅在保存时使用，不会回显'" /><el-input v-else v-model="credentialForm.secret" type="textarea" :rows="4" maxlength="16000" name="verflow-git-credential-private-key" autocomplete="off" data-lpignore="true" data-1p-ignore="true" :placeholder="editingCredential ? '留空表示保留已保存的私钥' : '仅在保存时使用，不会回显'" /></el-form-item><el-form-item label="状态"><el-radio-group v-model="credentialForm.status"><el-radio-button :value="1">启用</el-radio-button><el-radio-button :value="0">停用</el-radio-button></el-radio-group></el-form-item><el-form-item label="备注"><el-input v-model="credentialForm.remark" type="textarea" :rows="2" maxlength="500" /></el-form-item></el-form>
      <template #footer><el-button @click="credentialDialogVisible = false">取消</el-button><el-button type="primary" @click="saveCredential">保存</el-button></template>
    </AppDialog>
  </main>
</template>

<style scoped>
.delivery-page { min-height: calc(100vh - 64px); padding: 24px 32px 40px; }
.delivery-page__header { overflow: hidden; border: 1px solid #e3e8f0; border-radius: 8px; background: #ffffff; }
.delivery-page__header-nav { display: flex; align-items: center; height: 42px; padding: 0 16px; border-bottom: 1px solid #edf0f5; color: #65758c; font-size: 13px; }
.back-button { height: 28px; padding: 0; color: #526783; font-size: 13px; }.nav-separator { margin: 0 9px; color: #c2cad6; }
.application-heading { display: flex; flex-direction: column; align-items: center; min-width: 0; padding: 22px 24px 24px; text-align: center; }
.delivery-page__header h1 { margin: 0; color: #172033; font-size: 22px; line-height: 32px; }
.application-meta { display: flex; align-items: center; justify-content: center; flex-wrap: wrap; gap: 8px; min-width: 0; margin-top: 6px; color: #718096; font-size: 13px; }
.application-code { max-width: min(480px, 100%); overflow: hidden; color: #526783; text-overflow: ellipsis; white-space: nowrap; }.meta-separator { width: 1px; height: 13px; background: #d9e0ea; }
.application-description { margin: 8px 0 0; color: #8997aa; font-size: 13px; }
.delivery-page__header p, .section-heading p, .step-hint { margin: 7px 0 0; color: #718096; font-size: 14px; }
.branch-hint { width: 100%; margin: 6px 0 0; color: #e6a23c; font-size: 12px; line-height: 18px; }
.branch-field { display: flex; width: 100%; gap: 8px; }
.branch-refresh-button { width: 32px; height: 32px; padding: 0; }
.config-section { margin-top: 18px; padding: 24px; border: 1px solid #e5eaf2; border-radius: 8px; background: #fff; }
.section-heading { display: flex; align-items: center; justify-content: space-between; width: min(100%, 980px); gap: 16px; margin: 0 auto 20px; }.section-heading h2 { margin: 0; color: #172033; font-size: 18px; }.source-form { width: min(100%, 980px); margin: 0 auto; }.credential-field { display: flex; width: 100%; gap: 8px; }.form-select { width: 100%; }.unit { margin-left: 8px; }.build-command-hint { width: 100%; margin: 6px 0 0; color: #718096; font-size: 12px; line-height: 18px; }.config-section > .el-alert { width: min(100%, 980px); margin: 0 auto; }.delivery-actions { display: flex; justify-content: flex-end; width: min(100%, 980px); gap: 12px; margin: 0 auto; padding-top: 20px; }
@media (max-width: 900px) {
  .delivery-page { padding: 20px 16px; }
  .application-heading { padding: 20px 16px; }
  .application-code { max-width: 210px; }
  .config-section { padding: 20px 16px; }
  .credential-field, .branch-field, .delivery-actions { flex-wrap: wrap; }
  .delivery-actions { justify-content: flex-start; }
  .source-form :deep(.el-form-item) { display: block; }
  .source-form :deep(.el-form-item__label) {
    display: block;
    width: 100% !important;
    height: auto;
    padding: 0 0 6px;
    line-height: 20px;
    text-align: left;
  }
  .source-form :deep(.el-form-item__content) { display: flex; margin-left: 0 !important; }
  .credential-field .el-button { margin-top: 2px; }
}
</style>
