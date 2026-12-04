<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { CircleCheckFilled, CircleCloseFilled, EditPen, InfoFilled } from '@element-plus/icons-vue'
import { fetchAiConfig, saveAiConfig, testAiConfig, type AiConfig, type AiConfigTestResult } from '@/api/globalConfig'

/**
 * 智能配置面板。
 * 维护平台级大模型接入参数，供发布说明生成等所有需要智能能力的功能共用；
 * 未启用、未配置完整或调用失败时，各业务功能自行回退到规则实现。
 */

/** 当前已保存的配置，用于回显密钥状态与状态提示。 */
const config = ref<AiConfig | null>(null)
/** 表单实例。 */
const formRef = ref<FormInstance>()
/** 加载状态。 */
const loading = ref(false)
/** 保存状态。 */
const saving = ref(false)
/** 连通性测试进行中。 */
const testing = ref(false)
/** 最近一次连通性测试结果，null 表示尚未测试。 */
const testResult = ref<AiConfigTestResult | null>(null)
/** 编辑中的配置。 */
const form = reactive({
  enabled: false,
  baseUrl: '',
  model: '',
  apiKey: '',
})
/** 已保存配置的快照，取消编辑时用于还原。 */
const saved = reactive({
  enabled: false,
  baseUrl: '',
  model: '',
})
/** 是否处于编辑态：没有保存过配置时直接进入编辑，已有配置时默认只读展示。 */
const editing = ref(true)

/** 是否已经保存过配置，用于决定是否显示取消按钮。 */
const hasSavedConfig = computed(() => Boolean(saved.baseUrl || saved.model))

/**
 * 只读展示时替换真实密钥的掩码。
 * 固定 50 个星号（密钥类字段的常见视觉长度），长度与真实密钥无关，避免从掩码长度反推密钥位数；
 * 后端也只返回「是否已配置」，任何接口都不会回传长度或明文。
 */
const API_KEY_MASK = '*'.repeat(150)

/**
 * 接口密钥输入框的显示值。
 * 只读态下已保存密钥用掩码展示，让用户明确知道存在密钥；进入编辑态后清空，
 * 避免掩码被当成真实密钥提交，留空即表示不修改。
 */
const apiKeyInput = computed({
  get: () => (editing.value ? form.apiKey : (config.value?.apiKeyConfigured ? API_KEY_MASK : '')),
  set: (value: string) => {
    form.apiKey = value
  },
})

/** 开关打开时地址与模型必填，关闭时不校验，避免用户被无效项卡住。 */
const rules = computed<FormRules>(() => ({
  baseUrl: form.enabled
    ? [{ required: true, message: '开启智能配置时必须填写接口地址', trigger: 'blur' }]
    : [],
  model: form.enabled
    ? [{ required: true, message: '开启智能配置时必须填写模型名称', trigger: 'blur' }]
    : [],
}))

/** 部署环境缺少加密密钥时优先提示，否则展示服务端返回的配置状态。 */
const statusText = computed(() => {
  if (config.value && !config.value.secretKeyConfigured) {
    return '部署环境未配置加密密钥（VERFLOW_SECRET_KEY），无法保存接口密钥；无密钥的内网模型仍可使用。'
  }
  return config.value?.statusHint ?? '正在读取配置'
})

/** 加载已保存的智能配置。 */
async function load(): Promise<void> {
  loading.value = true
  try {
    const data = await fetchAiConfig()
    config.value = data
    form.enabled = data.switchOn
    form.baseUrl = data.baseUrl ?? ''
    form.model = data.model ?? ''
    form.apiKey = ''
    saved.enabled = form.enabled
    saved.baseUrl = form.baseUrl
    saved.model = form.model
    editing.value = !hasSavedConfig.value
    testResult.value = null
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '智能配置加载失败'))
  } finally {
    loading.value = false
  }
}

/** 保存配置；接口密钥为空表示保留已保存的密钥。 */
async function save(): Promise<void> {
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  saving.value = true
  try {
    const data = await saveAiConfig({
      enabled: form.enabled,
      baseUrl: form.baseUrl?.trim() || null,
      model: form.model?.trim() || null,
      apiKey: form.apiKey?.trim() || null,
    })
    config.value = data
    // 回填服务端规范化后的值（例如自动补齐的 /v1），避免页面展示与落库内容不一致。
    form.enabled = data.switchOn
    form.baseUrl = data.baseUrl ?? ''
    form.model = data.model ?? ''
    form.apiKey = ''
    saved.enabled = form.enabled
    saved.baseUrl = form.baseUrl
    saved.model = form.model
    editing.value = false
    ElMessage.success('智能配置已保存')
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '智能配置保存失败'))
  } finally {
    saving.value = false
  }
}

/** 进入编辑状态，允许修改当前保存的智能配置。 */
function startEditing(): void {
  editing.value = true
}

/** 放弃未保存的修改并恢复当前已保存配置。 */
function cancelEditing(): void {
  form.enabled = saved.enabled
  form.baseUrl = saved.baseUrl
  form.model = saved.model
  form.apiKey = ''
  testResult.value = null
  editing.value = false
  formRef.value?.clearValidate()
}

/** 用页面当前填写的内容测试接口是否可用，无需先保存配置；密钥留空时由服务端沿用已保存的密钥。 */
async function runTest(): Promise<void> {
  const baseUrl = form.baseUrl?.trim() ?? ''
  const model = form.model?.trim() ?? ''
  if (!baseUrl || !model) {
    ElMessage.warning('请先填写接口地址与模型名称，再测试连接')
    return
  }
  testing.value = true
  testResult.value = null
  try {
    testResult.value = await testAiConfig({ baseUrl, model, apiKey: form.apiKey?.trim() || null })
  } catch (error) {
    testResult.value = {
      success: false,
      elapsedMs: 0,
      model,
      message: getErrorMessage(error, '测试请求失败，请稍后重试'),
    }
  } finally {
    testing.value = false
  }
}

/** 优先展示接口返回的业务提示，避免向用户暴露网络或实现细节。 */
function getErrorMessage(error: unknown, fallback: string): string {
  const message = (error as { response?: { data?: { message?: string } } })?.response?.data?.message
  return message || fallback
}

onMounted(load)
</script>

<template>
  <div v-loading="loading" class="ai-config-pane">
    <div class="pane-head">
      <p class="pane-hint">平台级大模型接入参数，供发布说明生成等功能共用；关闭或调用失败时，相关功能自动改用规则实现。</p>
      <div class="pane-actions">
        <template v-if="editing">
          <el-button v-if="hasSavedConfig" @click="cancelEditing">取消</el-button>
          <el-button type="primary" :loading="saving" @click="save">保存</el-button>
        </template>
        <el-button v-else :icon="EditPen" @click="startEditing">编辑</el-button>
      </div>
    </div>
    <el-form ref="formRef" :model="form" :rules="rules" label-position="right" label-width="104px" class="config-form">
      <el-form-item label="启用智能配置">
        <el-switch v-model="form.enabled" :disabled="!editing" inline-prompt active-text="开" inactive-text="关" />
        <p class="field-help">
          <el-icon><InfoFilled /></el-icon>
          <span>未启用时始终使用规则实现，不发起任何外部请求。</span>
        </p>
      </el-form-item>
      <el-divider class="form-divider" />
      <div class="field-grid">
        <el-form-item label="接口地址" prop="baseUrl">
          <el-input v-model="form.baseUrl" maxlength="512" placeholder="http://10.0.0.8:11434/v1" :disabled="!editing || !form.enabled" />
          <p class="field-help">
            <el-icon><InfoFilled /></el-icon>
            <span>OpenAI 兼容地址，填到 /v1 为止；只填主机时会自动补 /v1。</span>
          </p>
        </el-form-item>
        <el-form-item label="模型名称" prop="model">
          <el-input v-model="form.model" maxlength="128" placeholder="qwen2.5:7b-instruct" :disabled="!editing || !form.enabled" />
          <p class="field-help">
            <el-icon><InfoFilled /></el-icon>
            <span>使用服务端实际部署的模型标识，例如 qwen2.5:7b-instruct。</span>
          </p>
        </el-form-item>
      </div>
      <el-form-item label="接口密钥">
        <el-input
          v-model="apiKeyInput"
          :type="editing ? 'password' : 'text'"
          :show-password="editing"
          maxlength="512"
          :placeholder="config?.apiKeyConfigured ? '已保存密钥，留空表示不修改' : '内网模型可留空'"
          :disabled="!editing || !form.enabled"
        />
        <p class="field-help">
          <el-icon><InfoFilled /></el-icon>
          <span>密钥加密保存，接口不回显明文；公网服务才需要填写。</span>
        </p>
      </el-form-item>
    </el-form>
    <div class="test-bar">
      <el-button :loading="testing" @click="runTest">测试连接</el-button>
      <span v-if="testResult" class="test-result" :class="testResult.success ? 'is-success' : 'is-failure'">
        <el-icon>
          <CircleCheckFilled v-if="testResult.success" />
          <CircleCloseFilled v-else />
        </el-icon>
        <span>{{ testResult.message }}（耗时 {{ testResult.elapsedMs }} ms）</span>
      </span>
    </div>
    <p class="pane-status" :class="{ 'is-warning': config && !config.secretKeyConfigured }">{{ statusText }}</p>
  </div>
</template>

<style scoped>
.pane-hint { margin: 0; color: #8a919e; font-size: 12px; line-height: 20px; }
/* 分组说明与操作按钮同一行：说明在左，测试与保存固定在右上角。 */
.pane-head { display: flex; align-items: center; justify-content: space-between; gap: 24px; margin-bottom: 20px; }
.pane-actions { display: flex; flex: 0 0 auto; gap: 8px; }
.config-form :deep(.el-form-item) { margin-bottom: 22px; }
.config-form :deep(.el-form-item__label) { padding-right: 16px; color: #3d4451; font-size: 13px; font-weight: 500; line-height: 32px; }
.config-form :deep(.el-form-item__content) { min-width: 0; line-height: 32px; }
/* 接口地址与模型名称并排两列，接口密钥单独一行。 */
.field-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 0 20px; }
.field-help { display: flex; width: 100%; gap: 6px; margin: 8px 0 0; color: #9aa1ac; font-size: 12px; line-height: 20px; }
.field-help .el-icon { flex: 0 0 auto; margin-top: 3px; color: #4f83e7; font-size: 14px; }
.form-divider { margin: 2px 0 22px; border-top-color: #f0f1f3; }

/* 测试连接放在表单下方，与输入框列左边缘对齐；结果紧跟按钮右侧。 */
.test-bar { display: flex; align-items: center; gap: 12px; margin: 0 0 8px; padding-left: 104px; }
.test-result { display: inline-flex; align-items: flex-start; gap: 6px; min-width: 0; font-size: 12px; line-height: 20px; }
.test-result .el-icon { flex: 0 0 auto; margin-top: 3px; font-size: 14px; }
.test-result.is-success { color: #16a34a; }
.test-result.is-failure { color: #dc2626; }
.pane-status { margin: 0; color: #9aa1ac; font-size: 12px; line-height: 20px; }
.pane-status.is-warning { color: #b45309; }

@media (max-width: 760px) {
  .pane-head { align-items: flex-start; flex-direction: column; gap: 12px; }
  .test-bar { flex-wrap: wrap; padding-left: 0; }
  .config-form :deep(.el-form-item) { flex-wrap: wrap; }
  .config-form :deep(.el-form-item__label) { width: auto !important; padding-right: 12px; text-align: left; }
  .field-grid { grid-template-columns: 1fr; gap: 0; }
}
</style>
