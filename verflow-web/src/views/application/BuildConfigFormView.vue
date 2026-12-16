<script setup lang="ts">
import { ArrowLeft, Connection, Key, Plus, Refresh } from '@element-plus/icons-vue'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppDialog from '@/components/AppDialog.vue'
import { fetchApplications, type Application } from '@/api/application'
import { useBreadcrumbBack } from '@/composables/useBreadcrumbBack'
import { useBreadcrumbStore } from '@/stores/breadcrumb'
import { getBreadcrumbLabelKey } from '@/utils/breadcrumb'
import { createBuildConfig, createGitCredential, fetchBuildConfig, fetchEnabledGitCredentials, fetchRemoteBranches, testApplicationSourceConnectionDraft, updateBuildConfig, type BuildConfigPayload, type BuildConfigStepPayload, type BuildOperationType, type BuildTool, type GitCredential, type GitCredentialPayload } from '@/api/delivery'
import { fetchEnvironments, type Environment } from '@/api/environment'
import JavaHomeInput from '@/components/JavaHomeInput.vue'

/** 应用环境构建配置编辑页，集中维护代码来源、构建规则和制品归档规则。 */
const route = useRoute()
const router = useRouter()
const editingId = computed(() => Number(route.params.id) || null)
const breadcrumbStore = useBreadcrumbStore()
const { goBack } = useBreadcrumbBack()
const breadcrumbKey = getBreadcrumbLabelKey(route) ?? ''
const applications = ref<Application[]>([])
const environments = ref<Environment[]>([])
const credentials = ref<GitCredential[]>([])
const loading = ref(false)
const saving = ref(false)
const sourceTesting = ref(false)
const branchLoading = ref(false)
const branchOptions = ref<string[]>([])
const branchLoadError = ref('')
const autoArtifactName = ref('')
const autoArtifactPath = ref('')
const credentialDialogVisible = ref(false)
const credentialSaving = ref(false)
const formRef = ref<FormInstance>()
const credentialFormRef = ref<FormInstance>()
const form = reactive<BuildConfigPayload>({ configCode: '', configName: '', applicationId: undefined as unknown as number, environmentId: undefined as unknown as number, repositoryUrl: '', gitCredentialId: null, defaultBranch: '', buildTool: 'MAVEN', jdkHome: '', artifactSourcePath: '', artifactPackagingMode: 'FILE', artifactNameRule: '', timeoutSeconds: 600, status: 1, remark: '', steps: [] })
const credentialForm = reactive<GitCredentialPayload>({ credentialName: '', credentialType: 'USERNAME_PASSWORD', loginName: '', secret: '', status: 1, remark: '' })
const buildDirectory = ref('')
const buildCommand = ref('')

const rules: FormRules = {
  applicationId: [{ required: true, message: '请选择应用', trigger: 'change' }], configName: [{ required: true, message: '请输入配置名称', trigger: 'blur' }],
  environmentId: [{ required: true, message: '请选择环境', trigger: 'change' }], defaultBranch: [{ required: true, message: '请选择或输入构建分支', trigger: 'blur' }],
  artifactSourcePath: [{ required: true, message: '请输入产物路径', trigger: 'blur' }], artifactNameRule: [{ required: true, message: '请输入包文件名', trigger: 'blur' }],
}
const credentialRules: FormRules = { credentialName: [{ required: true, message: '请输入凭证名称', trigger: 'blur' }], loginName: [{ required: true, message: '请输入 Git 登录用户名', trigger: 'blur' }] }

/** 获取所选应用类型，决定默认构建工具和归档方式。 */
const selectedApplication = computed(() => applications.value.find((item) => item.id === form.applicationId))
/** ZIP 应用为静态前端产物，构建过程不调用 Maven，页面不展示也不提交构建 JDK。 */
const isZipApplication = computed(() => selectedApplication.value?.applicationType === 'ZIP')

/** 格式化已保存的受控构建步骤。 */
function formatBuildCommand(operationType: BuildOperationType, argumentsValue: string[]): string {
  const prefixes: Record<BuildOperationType, string> = { MAVEN_EXECUTE: 'mvn', NPM_INSTALL: 'npm install', NPM_RUN: 'npm run', PNPM_INSTALL: 'pnpm install', PNPM_RUN: 'pnpm run' }
  return [prefixes[operationType], ...argumentsValue].filter(Boolean).join(' ')
}

/** 将可读命令转换为受控步骤，避免任何 Shell 命令拼接。 */
function parseCommand(command: string, stepOrder: number): { buildTool: BuildTool; step: BuildConfigStepPayload } {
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

/** 加载页面所需的应用、环境和 Git 凭证。 */
async function loadBaseData(): Promise<void> {
  const [applicationPage, environmentPage, credentialList] = await Promise.all([fetchApplications('', 1, 100), fetchEnvironments('', 1, 100), fetchEnabledGitCredentials()])
  applications.value = applicationPage.records
  environments.value = environmentPage.records.filter((item) => item.status === 1)
  credentials.value = credentialList
}

/** 新增配置选择应用时回填应用默认值；编辑已有配置时保留其环境级覆盖值。 */
function changeApplication(applicationId: number): void {
  const application = applications.value.find((item) => item.id === applicationId)
  const isZip = application?.applicationType === 'ZIP'
  if (!editingId.value) {
    form.repositoryUrl = application?.repositoryUrl ?? ''
    form.artifactSourcePath = application?.artifactSourcePath ?? ''
    form.artifactNameRule = application?.artifactNameRule ?? ''
    autoArtifactPath.value = form.artifactSourcePath
    autoArtifactName.value = form.artifactNameRule
    form.buildTool = isZip ? 'PNPM' : 'MAVEN'
  }
  // 归档方式由应用类型决定：ZIP 是目录产物需平台压缩，JAR/WAR 是单文件搬运；
  // 切换应用时同步重置，避免沿用上一个应用的归档方式导致保存被拒。
  form.artifactPackagingMode = isZip ? 'DIRECTORY_TO_ZIP' : 'FILE'
  resetBranches()
}

/** 输入仓库或切换凭证后移除旧远程分支选项。 */
function resetBranches(): void { branchOptions.value = []; branchLoadError.value = '' }

/** 根据应用类型识别产物路径末级名称，JAR/WAR 使用包文件，前端 ZIP 使用目录名。 */
function fillArtifactNameFromPath(): void {
  const artifactPath = form.artifactSourcePath.trim()
  const fileName = artifactPath.split(/[\\/]/).filter(Boolean).pop()
  const applicationType = selectedApplication.value?.applicationType
  const expectedExtension = applicationType === 'JAR' ? '.jar' : applicationType === 'WAR' ? '.war' : ''
  const matchedArtifactName = applicationType === 'ZIP'
    ? fileName
    : fileName && fileName.toLowerCase().endsWith(expectedExtension) ? fileName : ''
  if (matchedArtifactName && (!form.artifactNameRule || form.artifactNameRule === autoArtifactName.value)) {
    form.artifactNameRule = matchedArtifactName
    autoArtifactName.value = matchedArtifactName
  }
}

/** 输入包文件名时同步至产物路径，保留已有目录；前端 ZIP 仅同步目录名。 */
function fillArtifactPathFromName(): void {
  const artifactName = form.artifactNameRule.trim()
  const applicationType = selectedApplication.value?.applicationType
  if (!artifactName || /[\\/]|\$\{/.test(artifactName)) return
  if (applicationType === 'ZIP') {
    if (!form.artifactSourcePath || form.artifactSourcePath === autoArtifactPath.value) {
      form.artifactSourcePath = artifactName.replace(/\.zip$/i, '')
      autoArtifactPath.value = form.artifactSourcePath
    }
    return
  }
  const expectedExtension = applicationType === 'JAR' ? '.jar' : '.war'
  if (!artifactName.toLowerCase().endsWith(expectedExtension)) return
  const pathSegments = form.artifactSourcePath.split(/([\\/])/)
  const lastSegmentIndex = pathSegments.length - 1
  form.artifactSourcePath = pathSegments.length > 1
    ? [...pathSegments.slice(0, lastSegmentIndex), artifactName].join('')
    : artifactName
  autoArtifactPath.value = form.artifactSourcePath
}

/** 使用当前草稿仓库和凭证验证 Git 连通性，不保存数据。 */
async function testConnection(): Promise<void> {
  if (!form.applicationId || !form.repositoryUrl.trim()) { ElMessage.warning('请先选择应用并输入 Git 仓库地址'); return }
  sourceTesting.value = true
  try {
    const result = await testApplicationSourceConnectionDraft(form.applicationId, { repositoryUrl: form.repositoryUrl.trim(), gitCredentialId: form.gitCredentialId })
    result.success ? ElMessage.success(result.message) : ElMessage.error(result.message)
  } catch { ElMessage.error('Git 连通性测试失败') } finally { sourceTesting.value = false }
}

/** 使用当前草稿读取远程分支，不保存数据。 */
async function loadBranches(): Promise<void> {
  if (!form.applicationId || !form.repositoryUrl.trim()) { ElMessage.warning('请先选择应用并输入 Git 仓库地址'); return }
  branchLoading.value = true
  branchLoadError.value = ''
  try {
    branchOptions.value = await fetchRemoteBranches(form.applicationId, { repositoryUrl: form.repositoryUrl.trim(), gitCredentialId: form.gitCredentialId })
    if (!branchOptions.value.length) branchLoadError.value = '未读取到远程分支，可手动输入分支名称'
  } catch (error) { branchOptions.value = []; branchLoadError.value = error instanceof Error ? error.message : '远程分支加载失败' } finally { branchLoading.value = false }
}

/** 打开凭证新增弹窗。 */
function openCredentialDialog(): void { Object.assign(credentialForm, { credentialName: '', credentialType: 'USERNAME_PASSWORD', loginName: '', secret: '', status: 1, remark: '' }); credentialDialogVisible.value = true }

/** 新增凭证后刷新选择项并自动选中。 */
async function saveCredential(): Promise<void> {
  const valid = await credentialFormRef.value?.validate().catch(() => false)
  if (!valid || !credentialForm.secret) { if (!credentialForm.secret) ElMessage.warning('请填写密码或私钥内容'); return }
  credentialSaving.value = true
  try { const credential = await createGitCredential(credentialForm); credentials.value = await fetchEnabledGitCredentials(); form.gitCredentialId = credential.id; credentialDialogVisible.value = false; resetBranches(); ElMessage.success('Git 凭证已新增并选中') } catch { ElMessage.error('Git 凭证保存失败') } finally { credentialSaving.value = false }
}

/** 组合提交给后端的受控构建配置。 */
function createPayload(): BuildConfigPayload {
  const commands = buildCommand.value.split('&&')
  if (!commands.length || commands.some((item) => !item.trim())) throw new Error('请使用 && 正确分隔打包命令')
  const parsed = commands.map((item, index) => parseCommand(item, index + 1))
  if (parsed.some((item) => item.buildTool !== parsed[0].buildTool)) throw new Error('同一配置的多条命令必须使用同一种构建工具')
  return { ...form, configCode: editingId.value ? form.configCode : `build-${form.applicationId}-${form.environmentId}`, buildTool: parsed[0].buildTool, jdkHome: isZipApplication.value ? null : (form.jdkHome?.trim() || null), steps: parsed.map((item) => item.step) }
}

/** 保存当前环境的独立构建配置。 */
async function save(): Promise<void> {
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  if (!form.repositoryUrl.trim()) { ElMessage.warning('请输入 Git 仓库地址'); return }
  if (!buildCommand.value.trim()) { ElMessage.warning('请输入打包命令'); return }
  saving.value = true
  try {
    const payload = createPayload()
    if (editingId.value) await updateBuildConfig(editingId.value, payload)
    else await createBuildConfig(payload)
    ElMessage.success('构建配置已保存')
    await router.push({ name: 'build-config-entry', query: { applicationId: payload.applicationId } })
  } catch (error) { ElMessage.error(error instanceof Error ? error.message : '构建配置保存失败') } finally { saving.value = false }
}

/** 初始化新增或编辑页面。 */
async function initialize(): Promise<void> {
  loading.value = true
  try {
    await loadBaseData()
    if (editingId.value) {
      const config = await fetchBuildConfig(editingId.value)
      breadcrumbStore.setLabel(breadcrumbKey, config.configName)
      Object.assign(form, { ...config, steps: [] })
      // 历史数据可能给 ZIP 应用存过构建 JDK，回填时清空，避免页面上出现无意义配置。
      if (isZipApplication.value) form.jdkHome = ''
      autoArtifactName.value = config.artifactNameRule
      buildDirectory.value = config.steps[0]?.workingDirectory ?? ''
      buildCommand.value = config.steps.map((item) => formatBuildCommand(item.operationType, item.arguments)).join(' && ')
      branchOptions.value = [config.defaultBranch]
    } else {
      const applicationId = Number(route.query.applicationId)
      form.applicationId = applications.value.some((item) => item.id === applicationId) ? applicationId : undefined as unknown as number
      if (form.applicationId) {
        changeApplication(form.applicationId)
      }
    }
  } catch { breadcrumbStore.clearLabel(breadcrumbKey); ElMessage.error('构建配置初始化失败') } finally { loading.value = false }
}

onMounted(initialize)
</script>

<template>
  <main v-loading="loading" class="build-form-page">
    <header class="form-page-header"><el-button :icon="ArrowLeft" text @click="goBack">返回构建配置</el-button></header>
    <section class="form-section"><h2>代码来源</h2><el-form ref="formRef" :model="form" :rules="rules" label-width="104px" class="form-content">
      <el-form-item label="关联应用" prop="applicationId"><el-select v-model="form.applicationId" filterable placeholder="请选择应用" class="form-select" @change="changeApplication"><el-option v-for="application in applications" :key="application.id" :label="`${application.applicationName}（${application.applicationCode}）`" :value="application.id" /></el-select></el-form-item>
      <el-form-item label="Git 仓库" required><el-input v-model="form.repositoryUrl" maxlength="512" placeholder="输入 Git 仓库地址" @input="resetBranches" /></el-form-item>
      <el-form-item label="Git 凭证"><div class="inline-field"><el-select v-model="form.gitCredentialId" clearable placeholder="公开仓库可不选择" class="form-select" @change="resetBranches"><el-option v-for="credential in credentials" :key="credential.id" :label="`${credential.credentialName}（${credential.credentialType === 'USERNAME_PASSWORD' ? '用户名密码' : 'SSH 私钥'}）`" :value="credential.id" /></el-select><el-button :icon="Plus" plain @click="openCredentialDialog">新增凭证</el-button></div></el-form-item>
      <el-form-item label="构建分支" prop="defaultBranch"><div class="inline-field"><el-select v-model="form.defaultBranch" filterable allow-create default-first-option :loading="branchLoading" placeholder="点击右侧按钮加载分支，也可手动输入" class="form-select"><el-option v-for="branch in branchOptions" :key="branch" :label="branch" :value="branch" /></el-select><el-tooltip content="加载远程分支" placement="top"><el-button :icon="Refresh" :loading="branchLoading" plain class="icon-button" aria-label="加载远程分支" @click="loadBranches" /></el-tooltip></div><p v-if="branchLoadError" class="hint warning">{{ branchLoadError }}</p></el-form-item>
      <el-form-item><el-button :icon="Connection" :loading="sourceTesting" @click="testConnection">测试连通性</el-button></el-form-item>
    </el-form></section>
    <section class="form-section"><h2>构建配置</h2><el-form :model="form" :rules="rules" label-width="104px" class="form-content">
      <el-form-item label="配置名称" prop="configName"><el-input v-model="form.configName" maxlength="128" placeholder="例如：开发环境构建" /></el-form-item>
      <el-form-item label="关联环境" prop="environmentId"><el-select v-model="form.environmentId" placeholder="请选择环境" class="form-select"><el-option v-for="environment in environments" :key="environment.id" :label="environment.environmentName" :value="environment.id" /></el-select></el-form-item>
      <el-form-item v-if="!isZipApplication" label="构建 JDK"><JavaHomeInput v-model="form.jdkHome" /><p class="hint">仅用于本次打包调起的 Maven 子进程，留空则使用全局配置中的构建 JDK。</p></el-form-item>
      <el-form-item label="构建目录"><el-input v-model="buildDirectory" maxlength="512" placeholder="留空表示代码根目录" /></el-form-item>
      <el-form-item label="打包命令"><el-input v-model="buildCommand" maxlength="512" placeholder="例如：mvn clean package -DskipTests 或 pnpm install && pnpm run build" /><p class="hint">支持 mvn、npm install、npm run、pnpm install、pnpm run；多条命令使用 && 分隔。</p></el-form-item>
      <el-form-item label="产物路径" prop="artifactSourcePath"><el-input v-model="form.artifactSourcePath" maxlength="512" @input="fillArtifactNameFromPath" /></el-form-item>
      <el-form-item label="归档方式"><el-select v-model="form.artifactPackagingMode" class="form-select"><el-option value="DIRECTORY_TO_ZIP" label="目录压缩为 ZIP" :disabled="selectedApplication?.applicationType !== 'ZIP'" /><el-option value="FILE" label="单文件归档" /></el-select></el-form-item>
      <el-form-item label="包文件名" prop="artifactNameRule"><el-input v-model="form.artifactNameRule" maxlength="255" @input="fillArtifactPathFromName" /></el-form-item>
      <el-form-item label="整体超时"><el-input-number v-model="form.timeoutSeconds" :min="60" :max="7200" controls-position="right" /><span class="unit">秒</span></el-form-item>
      <el-form-item label="备注"><el-input v-model="form.remark" type="textarea" :rows="2" maxlength="500" show-word-limit /></el-form-item>
    </el-form></section>
    <footer class="form-actions"><el-button @click="goBack">取消</el-button><el-button type="primary" :loading="saving" @click="save">保存配置</el-button></footer>
    <AppDialog v-model="credentialDialogVisible" title="新增 Git 凭证" subtitle="登记 Git 仓库认证信息，供当前构建配置引用" :icon="Key" width="600px" form-layout="side"><el-form ref="credentialFormRef" :model="credentialForm" :rules="credentialRules" label-position="top" autocomplete="off"><el-form-item label="凭证名称" prop="credentialName"><el-input v-model="credentialForm.credentialName" /></el-form-item><el-form-item label="认证类型"><el-radio-group v-model="credentialForm.credentialType"><el-radio-button value="USERNAME_PASSWORD">用户名密码</el-radio-button><el-radio-button value="SSH_PRIVATE_KEY">SSH 私钥</el-radio-button></el-radio-group></el-form-item><el-form-item label="用户名" prop="loginName"><el-input v-model="credentialForm.loginName" autocomplete="off" /></el-form-item><el-form-item :label="credentialForm.credentialType === 'USERNAME_PASSWORD' ? '密码' : '私钥'"><el-input v-if="credentialForm.credentialType === 'USERNAME_PASSWORD'" v-model="credentialForm.secret" type="password" show-password name="verflow-git-credential-password" autocomplete="new-password" data-lpignore="true" data-1p-ignore="true" /><el-input v-else v-model="credentialForm.secret" type="textarea" :rows="4" name="verflow-git-credential-private-key" autocomplete="off" data-lpignore="true" data-1p-ignore="true" /></el-form-item></el-form><template #footer><el-button @click="credentialDialogVisible = false">取消</el-button><el-button type="primary" :loading="credentialSaving" @click="saveCredential">保存</el-button></template></AppDialog>
  </main>
</template>

<style scoped>
.build-form-page { min-height: calc(100vh - 64px); padding: 30px 32px 44px; }.form-page-header { display: flex; align-items: center; width: min(100%, 1080px); min-height: 28px; margin: 0 auto 18px; }.form-section { width: min(100%, 1080px); margin: 16px auto 0; padding: 26px 30px 28px; border: 1px solid #e5eaf2; border-radius: 8px; background: #fff; box-shadow: 0 2px 8px rgb(15 23 42 / 3%); }.form-section h2 { margin: 0 0 24px; padding-bottom: 14px; border-bottom: 1px solid #edf0f5; color: #172033; font-size: 18px; }.form-content { max-width: 900px; }.form-select { width: 100%; }.inline-field { display: flex; width: 100%; gap: 8px; }.icon-button { flex: 0 0 32px; width: 32px; height: 32px; padding: 0; }.hint { width: 100%; margin: 6px 0 0; color: #718096; font-size: 12px; line-height: 18px; }.warning { color: #e6a23c; }.unit { margin-left: 8px; color: #718096; }.form-actions { display: flex; justify-content: flex-end; width: min(100%, 1080px); gap: 12px; margin: 22px auto 0; }
@media (max-width: 760px) { .build-form-page { padding: 20px 16px; }.form-page-header { display: block; }.form-page-header > .el-button { margin-bottom: 14px; }.form-section { padding: 20px 16px; }.form-content :deep(.el-form-item) { display: block; }.form-content :deep(.el-form-item__label) { width: 100% !important; height: auto; padding: 0 0 6px; line-height: 20px; text-align: left; }.form-content :deep(.el-form-item__content) { margin-left: 0 !important; }.inline-field { flex-wrap: wrap; }.form-actions { flex-wrap: wrap; } }
</style>
