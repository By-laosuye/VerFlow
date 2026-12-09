<script setup lang="ts">
import { EditPen, FolderChecked, InfoFilled } from '@element-plus/icons-vue'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { onMounted, reactive, ref, type Ref } from 'vue'
import { checkBuildWorkspace, fetchBuildRuntimeConfig, saveBuildRuntimeConfig, type BuildRuntimeConfigPayload } from '@/api/globalConfig'
import JavaHomeInput from '@/components/JavaHomeInput.vue'
import AiConfigPanel from './AiConfigPanel.vue'
import { useListQuerySync } from '@/composables/useListQuerySync'

/** 全局配置页面，维护平台级运行参数与智能配置，所有应用、构建任务共用此处配置。 */

/** 当前配置分组：构建设置与智能配置共用一个卡片，顶部横向切换。 */
const activeTab = ref<'build' | 'ai'>('build')
useListQuerySync({ tab: activeTab as Ref<string> }, { tab: 'build' })

const formRef = ref<FormInstance>()
const loading = ref(false)
const checking = ref(false)
const saving = ref(false)
const editing = ref(true)
const savedWorkspaceRoot = ref('')
const savedBuildJavaHome = ref('')
const savedNoteMaxCommits = ref(20)
/** 编辑中的配置；noteMaxCommits 声明为 number，避免数字输入框的类型告警。 */
const form = reactive({ workspaceRoot: '', buildJavaHome: '', noteMaxCommits: 20 })

const rules: FormRules<BuildRuntimeConfigPayload> = {
  workspaceRoot: [
    { required: true, message: '请填写构建临时根目录', trigger: 'blur' },
    { max: 512, message: '目录长度不能超过 512 个字符', trigger: 'blur' },
  ],
  buildJavaHome: [{ max: 512, message: 'JDK 路径长度不能超过 512 个字符', trigger: 'blur' }],
}

/** 加载已经保存的全局构建配置。 */
async function loadConfig(): Promise<void> {
  loading.value = true
  try {
    const config = await fetchBuildRuntimeConfig()
    form.workspaceRoot = config.workspaceRoot ?? ''
    form.buildJavaHome = config.buildJavaHome ?? ''
    form.noteMaxCommits = config.noteMaxCommits ?? 20
    savedWorkspaceRoot.value = form.workspaceRoot
    savedBuildJavaHome.value = form.buildJavaHome ?? ''
    savedNoteMaxCommits.value = form.noteMaxCommits ?? 20
    editing.value = !form.workspaceRoot
  } catch {
    ElMessage.error('全局配置加载失败')
  } finally {
    loading.value = false
  }
}

/** 不保存表单，仅检测平台服务进程是否拥有目录读写权限。 */
async function checkDirectory(): Promise<void> {
  const valid = await formRef.value?.validateField('workspaceRoot').catch(() => false)
  if (!valid) {
    return
  }
  checking.value = true
  try {
    const result = await checkBuildWorkspace({ workspaceRoot: form.workspaceRoot.trim() })
    form.workspaceRoot = result.workspaceRoot
    ElMessage.success(result.message)
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '目录暂不可用，请确认路径和服务账号权限'))
  } finally {
    checking.value = false
  }
}

/** 保存已通过格式校验的构建运行配置。 */
async function saveConfig(): Promise<void> {
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) {
    return
  }
  saving.value = true
  try {
    const config = await saveBuildRuntimeConfig({
      workspaceRoot: form.workspaceRoot.trim(),
      buildJavaHome: form.buildJavaHome?.trim() || null,
      noteMaxCommits: form.noteMaxCommits ?? 20,
    })
    form.workspaceRoot = config.workspaceRoot ?? ''
    form.buildJavaHome = config.buildJavaHome ?? ''
    form.noteMaxCommits = config.noteMaxCommits ?? 20
    savedWorkspaceRoot.value = form.workspaceRoot
    savedBuildJavaHome.value = form.buildJavaHome ?? ''
    savedNoteMaxCommits.value = form.noteMaxCommits ?? 20
    editing.value = false
    ElMessage.success('全局配置已保存')
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '保存失败，请稍后重试'))
  } finally {
    saving.value = false
  }
}

/** 进入编辑状态，允许修改当前保存的全局构建配置。 */
function startEditing(): void {
  editing.value = true
}

/** 放弃未保存的修改并恢复当前已保存配置。 */
function cancelEditing(): void {
  form.workspaceRoot = savedWorkspaceRoot.value
  form.buildJavaHome = savedBuildJavaHome.value
  form.noteMaxCommits = savedNoteMaxCommits.value
  editing.value = false
  formRef.value?.clearValidate()
}

/** 优先展示接口返回的业务提示，避免向用户暴露网络或实现细节。 */
function getErrorMessage(error: unknown, fallback: string): string {
  const message = (error as { response?: { data?: { message?: string } } })?.response?.data?.message
  return message || fallback
}

onMounted(loadConfig)
</script>

<template>
  <main v-loading="loading" class="global-config-page">
    <header class="global-config-page__header">
      <h1>全局配置</h1>
      <p>统一维护平台级运行参数与智能配置，保存后对所有应用与构建任务生效。</p>
    </header>

    <section class="config-card">
      <el-tabs v-model="activeTab" class="config-tabs">
        <el-tab-pane label="构建设置" name="build">
          <div class="pane-head">
            <p class="pane-hint">设置服务端执行构建任务时使用的临时工作目录、构建 JDK 与发布说明分析条数。</p>
            <div class="pane-actions">
              <template v-if="editing">
                <el-button v-if="savedWorkspaceRoot || savedBuildJavaHome" @click="cancelEditing">取消</el-button>
                <el-button type="primary" :loading="saving" @click="saveConfig">保存</el-button>
              </template>
              <el-button v-else :icon="EditPen" @click="startEditing">编辑</el-button>
            </div>
          </div>
          <el-form ref="formRef" :model="form" :rules="rules" label-position="right" label-width="140px" class="config-form">
            <el-form-item label="构建临时根目录" prop="workspaceRoot">
              <div class="control-row">
                <el-input v-model="form.workspaceRoot" :disabled="!editing" maxlength="512" placeholder="请输入服务端本机的绝对路径" />
                <el-button :icon="FolderChecked" :disabled="!editing" :loading="checking" @click="checkDirectory">检测目录</el-button>
              </div>
              <p class="field-help">
                <el-icon><InfoFilled /></el-icon>
                <span>Maven 打包、Git 代码拉取及构建产物临时存放目录。运行 VerFlow 的服务账号必须拥有该目录的读写权限。</span>
              </p>
              <p class="field-example">示例：/data/verflow/build-tmp</p>
            </el-form-item>
            <el-form-item label="构建 JDK" prop="buildJavaHome">
              <JavaHomeInput v-model="form.buildJavaHome" :disabled="!editing" placeholder="留空则沿用服务进程 JAVA_HOME，例如 D:\Environment\JDK\jdk1.8.0_451" />
              <p class="field-help">
                <el-icon><InfoFilled /></el-icon>
                <span>
                  打包时 Maven 子进程使用的 JDK，只影响被构建的目标项目，不会改变 VerFlow 服务自身的运行 JDK。留空时沿用服务进程的 JAVA_HOME；单个构建配置可单独覆盖该值。
                </span>
              </p>
              <p class="field-example">示例：D:\Environment\JDK\jdk1.8.0_451 或 /usr/lib/jvm/java-8-openjdk-amd64</p>
            </el-form-item>
            <el-divider class="form-divider" />
            <el-form-item label="发布说明分析条数" prop="noteMaxCommits">
              <el-input-number v-model="form.noteMaxCommits" :min="1" :max="50" :disabled="!editing" class="number-input" />
              <p class="field-help">
                <el-icon><InfoFilled /></el-icon>
                <span>生成发布说明时最多分析的提交条数，规则生成与智能生成共用该上限。条数越多说明越完整，但仓库拉取与模型调用的耗时也越长。</span>
              </p>
              <p class="field-example">按上一次成功发布的提交为起点向后统计，超出上限时只取最近的若干条。</p>
            </el-form-item>
          </el-form>
          <p class="config-note">
            以上为全局配置：所有未单独指定 JDK 的构建配置都会使用此处的构建目录与构建 JDK；发布说明分析条数对所有构建配置统一生效。
          </p>
        </el-tab-pane>
        <el-tab-pane label="智能配置" name="ai">
          <AiConfigPanel />
        </el-tab-pane>
      </el-tabs>
    </section>
  </main>
</template>

<style scoped>
.global-config-page { min-height: calc(100vh - 64px); padding: 32px 40px 48px; }
.global-config-page__header, .config-card { width: min(100%, 1160px); margin: 0 auto; }
.global-config-page__header { margin-bottom: 18px; }
.global-config-page h1 { margin: 0; color: #1f2329; font-size: 22px; font-weight: 600; }
.global-config-page__header p { margin: 8px 0 0; color: #8a919e; font-size: 13px; line-height: 20px; }

/* 卡片轻量化：浅灰细边框、无阴影。 */
.config-card { border: 1px solid #ebedf0; border-radius: 8px; background: #fff; }
/* 顶部横向 Tab：选中为蓝字 + 细蓝下划线，未选中为灰字，不使用色块背景。 */
.config-tabs :deep(.el-tabs__header) { margin: 0; padding: 0 32px; }
.config-tabs :deep(.el-tabs__nav-wrap::after) { display: none; }
.config-tabs :deep(.el-tabs__active-bar) { height: 2px; border-radius: 1px; background-color: #2563eb; }
.config-tabs :deep(.el-tabs__item) { height: 54px; padding: 0; margin-right: 32px; color: #6b7280; font-size: 14px; font-weight: 400; }
.config-tabs :deep(.el-tabs__item:last-child) { margin-right: 0; }
.config-tabs :deep(.el-tabs__item:hover) { color: #2563eb; }
.config-tabs :deep(.el-tabs__item.is-active) { color: #2563eb; font-weight: 500; }
.config-tabs :deep(.el-tabs__content) { padding: 22px 32px 24px; border-top: 1px solid #f0f1f3; }

.pane-hint { margin: 0; color: #8a919e; font-size: 12px; line-height: 20px; }
/* 分组说明与操作按钮同一行：说明在左，编辑/保存固定在右上角。 */
.pane-head { display: flex; align-items: center; justify-content: space-between; gap: 24px; margin-bottom: 20px; }
.pane-actions { display: flex; flex: 0 0 auto; gap: 8px; }
.config-form :deep(.el-form-item) { margin-bottom: 22px; }
.config-form :deep(.el-form-item__label) { padding-right: 16px; color: #3d4451; font-size: 13px; font-weight: 500; line-height: 32px; }
.config-form :deep(.el-form-item__content) { min-width: 0; line-height: 32px; }
.control-row { display: flex; width: 100%; gap: 8px; }
.control-row :deep(.el-input) { flex: 1; min-width: 0; }
.control-row .el-button { flex: 0 0 auto; }
.number-input { width: 180px; }
.field-help { display: flex; width: 100%; gap: 6px; margin: 8px 0 0; color: #9aa1ac; font-size: 12px; line-height: 20px; }
.field-help .el-icon { flex: 0 0 auto; margin-top: 3px; color: #4f83e7; font-size: 14px; }
.field-example { width: 100%; margin: 2px 0 0; color: #b8bec8; font-size: 12px; line-height: 20px; }
.form-divider { margin: 2px 0 22px; border-top-color: #f0f1f3; }
.config-note { margin: 2px 0 0; color: #9aa1ac; font-size: 12px; line-height: 20px; }

@media (max-width: 760px) {
  .global-config-page { padding: 24px 16px 32px; }
  .config-tabs :deep(.el-tabs__header) { padding: 0 20px; }
  .config-tabs :deep(.el-tabs__content) { padding: 18px 20px 20px; }
  .pane-head { align-items: flex-start; flex-direction: column; gap: 12px; }
  .config-form :deep(.el-form-item) { flex-wrap: wrap; }
  .config-form :deep(.el-form-item__label) { width: auto !important; padding-right: 12px; text-align: left; }
  .control-row { flex-wrap: wrap; }
  .control-row :deep(.el-input) { flex-basis: 100%; }
}
</style>
