<script setup lang="ts">
import { Cpu, EditPen, FolderChecked, InfoFilled, QuestionFilled } from '@element-plus/icons-vue'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { onMounted, reactive, ref } from 'vue'
import { checkBuildWorkspace, fetchBuildRuntimeConfig, saveBuildRuntimeConfig, type BuildRuntimeConfigPayload } from '@/api/globalConfig'
import JavaHomeInput from '@/components/JavaHomeInput.vue'

/** 构建运行环境全局设置页面，维护平台服务端的构建临时根目录与构建 JDK。 */

const formRef = ref<FormInstance>()
const loading = ref(false)
const checking = ref(false)
const saving = ref(false)
const editing = ref(true)
const savedWorkspaceRoot = ref('')
const savedBuildJavaHome = ref('')
const form = reactive<BuildRuntimeConfigPayload>({ workspaceRoot: '', buildJavaHome: '' })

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
    savedWorkspaceRoot.value = form.workspaceRoot
    savedBuildJavaHome.value = form.buildJavaHome ?? ''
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
    })
    form.workspaceRoot = config.workspaceRoot ?? ''
    form.buildJavaHome = config.buildJavaHome ?? ''
    savedWorkspaceRoot.value = form.workspaceRoot
    savedBuildJavaHome.value = form.buildJavaHome ?? ''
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
      <p>统一维护平台运行参数，所有应用和构建任务均按此处配置执行。</p>
    </header>
    <section class="global-config-form">
      <header class="config-section-header">
        <div>
          <h2>构建设置</h2>
          <p>设置服务端执行构建任务时使用的临时工作目录与构建 JDK。</p>
        </div>
        <div class="config-section-actions">
          <el-button v-if="!editing" :icon="EditPen" @click="startEditing">编辑</el-button>
          <template v-else>
            <el-button v-if="savedWorkspaceRoot || savedBuildJavaHome" @click="cancelEditing">取消</el-button>
            <el-button type="primary" :loading="saving" @click="saveConfig">保存</el-button>
          </template>
        </div>
      </header>
      <el-form ref="formRef" :model="form" :rules="rules" label-position="top">
        <el-form-item label="构建临时根目录" prop="workspaceRoot">
          <div class="workspace-control-row">
            <el-input v-model="form.workspaceRoot" :disabled="!editing" maxlength="512" placeholder="请输入服务端本机的绝对路径" />
            <el-button :icon="FolderChecked" :disabled="!editing" :loading="checking" @click="checkDirectory">检测目录</el-button>
          </div>
          <div class="field-help">
            <el-icon><QuestionFilled /></el-icon>
            <span>Maven 打包、Git 代码拉取及构建产物临时存放目录。运行 VerFlow 的服务账号必须拥有该目录的读写权限。</span>
          </div>
          <p class="field-example">示例：/data/verflow/build-tmp</p>
        </el-form-item>
        <el-form-item label="构建 JDK" prop="buildJavaHome">
          <JavaHomeInput v-model="form.buildJavaHome" :disabled="!editing" placeholder="留空则沿用服务进程 JAVA_HOME，例如 D:\Environment\JDK\jdk1.8.0_451" />
          <div class="field-help">
            <el-icon><Cpu /></el-icon>
            <span>
              打包时 Maven 子进程使用的 JDK，只影响被构建的目标项目，不会改变 VerFlow 服务自身的运行 JDK。
              留空时沿用服务进程的 JAVA_HOME；单个构建配置可单独覆盖该值。
            </span>
          </div>
          <p class="field-example">示例：D:\Environment\JDK\jdk1.8.0_451 或 /usr/lib/jvm/java-8-openjdk-amd64</p>
        </el-form-item>
      </el-form>
      <div class="global-note">
        <el-icon><InfoFilled /></el-icon>
        <span>以上为全局配置：所有未单独指定 JDK 的构建配置都会使用此处的构建目录与构建 JDK。</span>
      </div>
    </section>
  </main>
</template>

<style scoped>
.global-config-page { min-height: calc(100vh - 64px); padding: 34px 48px 52px; }
.global-config-page__header, .global-config-form { width: min(100%, 1040px); margin: 0 auto; }
.global-config-page__header { margin-bottom: 26px; }
.global-config-page h1 { margin: 0; color: #172033; font-size: 24px; }
.global-config-page__header p { margin: 8px 0 0; color: #64748b; font-size: 14px; line-height: 22px; }
.global-config-form { padding: 0 28px 26px; border: 1px solid #e5eaf2; border-radius: 8px; background: #fff; box-shadow: 0 2px 8px rgb(15 23 42 / 3%); }
.config-section-header { display: flex; align-items: flex-start; justify-content: space-between; gap: 20px; margin: 0 -28px 26px; padding: 18px 28px; border-bottom: 1px solid #edf0f5; }
.config-section-header h2 { margin: 0; color: #172033; font-size: 17px; }
.config-section-header p { margin: 7px 0 0; color: #64748b; font-size: 13px; line-height: 20px; }
.config-section-actions { display: flex; flex: 0 0 auto; gap: 8px; }
.workspace-control-row { display: flex; width: 100%; gap: 10px; }
.workspace-control-row :deep(.el-input) { flex: 1; }
.workspace-control-row .el-button { flex: 0 0 auto; }
.field-help { display: flex; width: 100%; gap: 8px; margin-top: 10px; color: #64748b; font-size: 12px; line-height: 20px; }
.field-help .el-icon { flex: 0 0 auto; margin-top: 2px; color: #4f83e7; font-size: 15px; }
.field-example { width: 100%; margin: 6px 0 0 23px; color: #7c8ba0; font-size: 12px; line-height: 20px; }
.global-note { display: flex; gap: 9px; margin-top: 22px; padding: 11px 13px; border-radius: 5px; background: #eef5ff; color: #416081; font-size: 12px; line-height: 20px; }
.global-note .el-icon { flex: 0 0 auto; margin-top: 2px; color: #2563eb; font-size: 16px; }
@media (max-width: 760px) { .global-config-page { padding: 26px 16px 36px; }.global-config-form { padding: 0 18px 20px; }.config-section-header { margin: 0 -18px 22px; padding: 16px 18px; }.config-section-actions { gap: 6px; }.workspace-control-row { flex-wrap: wrap; }.workspace-control-row :deep(.el-input) { flex-basis: 100%; }.field-example { margin-left: 23px; } }
</style>
