<script setup lang="ts">
import { CircleCheck, Search } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { computed, ref } from 'vue'
import { checkBuildJavaHome, fetchBuildJavaHomeOptions, type JavaHomeOption } from '@/api/globalConfig'

/**
 * 构建 JDK 路径输入组件。
 * 在手工填写之外提供两个辅助动作：扫描本机 JDK 列出候选直接选中，检测按钮验证当前路径是否为可用 JDK。
 * 扫描与检测都调用平台服务端的同一套校验逻辑，保证页面看到的结果和真正打包时一致。
 */
const modelValue = defineModel<string | null | undefined>()

const props = withDefaults(defineProps<{
  /** 只读展示时不响应扫描、检测与输入。 */
  disabled?: boolean
  /** 输入框占位提示，各页面按配置生效范围自行描述。 */
  placeholder?: string
}>(), {
  disabled: false,
  placeholder: '留空继承全局构建 JDK，例如 D:\\Environment\\JDK\\jdk1.8.0_451',
})

const scanning = ref(false)
const checking = ref(false)
const dialogVisible = ref(false)
const options = ref<JavaHomeOption[]>([])
const platform = ref('')

/** 输入框只处理字符串，null 与 undefined 统一按空串展示。 */
const javaHome = computed({
  get: () => modelValue.value ?? '',
  set: (value: string) => {
    modelValue.value = value
  },
})

/** 扫描服务端本机已安装的 JDK，弹窗展示候选列表。 */
async function scanJavaHomes(): Promise<void> {
  scanning.value = true
  try {
    const result = await fetchBuildJavaHomeOptions()
    platform.value = result.platform
    options.value = result.options
    if (!result.options.length) {
      ElMessage.warning('未扫描到可用的 JDK，请确认服务端已安装 JDK，或手工填写安装目录')
      return
    }
    dialogVisible.value = true
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '扫描本机 JDK 失败，请稍后重试或手工填写路径'))
  } finally {
    scanning.value = false
  }
}

/** 选中候选 JDK 后回填输入框。 */
function applyOption(option: JavaHomeOption): void {
  javaHome.value = option.javaHome
  dialogVisible.value = false
  ElMessage.success(`已选择 JDK ${option.javaMajorVersion}：${option.javaHome}`)
}

/** 检测当前填写的 JDK 是否可用，并回填后端规范化后的路径。 */
async function verifyJavaHome(): Promise<void> {
  const target = javaHome.value.trim()
  if (!target) {
    ElMessage.warning('请先填写构建 JDK 路径')
    return
  }
  checking.value = true
  try {
    const result = await checkBuildJavaHome({ javaHome: target })
    javaHome.value = result.javaHome
    ElMessage.success(result.message)
  } catch (error) {
    ElMessage.error(getErrorMessage(error, 'JDK 检测失败，请确认路径指向完整的 JDK 安装目录'))
  } finally {
    checking.value = false
  }
}

/** 平台标识转成页面可读文案，提示当前填写的是哪种操作系统的路径格式。 */
function platformLabel(value: string): string {
  if (value === 'WINDOWS') return 'Windows'
  if (value === 'MACOS') return 'macOS'
  return 'Linux'
}

/** 优先展示接口返回的业务提示，避免向用户暴露网络或实现细节。 */
function getErrorMessage(error: unknown, fallback: string): string {
  const message = (error as { response?: { data?: { message?: string } } })?.response?.data?.message
  return message || fallback
}
</script>

<template>
  <div class="java-home-input">
    <el-input v-model="javaHome" :disabled="props.disabled" maxlength="512" :placeholder="props.placeholder" />
    <el-button :icon="Search" :disabled="props.disabled" :loading="scanning" @click="scanJavaHomes">
      扫描本机 JDK
    </el-button>
    <el-button
      :icon="CircleCheck"
      :disabled="props.disabled || !javaHome"
      :loading="checking"
      @click="verifyJavaHome"
    >
      检测
    </el-button>

    <el-dialog v-model="dialogVisible" title="选择本机 JDK" width="720px" append-to-body>
      <p class="java-home-dialog__tip">
        平台服务所在系统为 {{ platformLabel(platform) }}，以下 JDK 均已完成
        <code>java -version</code> 校验，按主版本升序排列。
      </p>
      <ul class="java-home-list">
        <li
          v-for="option in options"
          :key="option.javaHome"
          class="java-home-item"
          :class="{ 'is-active': option.javaHome === javaHome }"
          @click="applyOption(option)"
        >
          <div class="java-home-item__head">
            <el-tag size="small" type="success">JDK {{ option.javaMajorVersion }}</el-tag>
            <span class="java-home-item__path">{{ option.javaHome }}</span>
          </div>
          <p v-if="option.versionLine" class="java-home-item__version">{{ option.versionLine }}</p>
        </li>
      </ul>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.java-home-input { display: flex; width: 100%; gap: 10px; }
.java-home-input :deep(.el-input) { flex: 1; }
.java-home-input .el-button { flex: 0 0 auto; }
.java-home-dialog__tip { margin: 0 0 14px; color: #64748b; font-size: 13px; line-height: 20px; }
.java-home-dialog__tip code { padding: 1px 5px; border-radius: 3px; background: #f1f5f9; color: #334155; font-size: 12px; }
.java-home-list { display: flex; max-height: 380px; margin: 0; padding: 0; flex-direction: column; gap: 9px; overflow-y: auto; list-style: none; }
.java-home-item { padding: 11px 13px; border: 1px solid #e5eaf2; border-radius: 6px; cursor: pointer; transition: border-color .15s, background-color .15s; }
.java-home-item:hover, .java-home-item.is-active { border-color: #4f83e7; background: #f4f8ff; }
.java-home-item__head { display: flex; align-items: center; gap: 9px; }
.java-home-item__path { color: #172033; font-family: Consolas, Monaco, monospace; font-size: 13px; word-break: break-all; }
.java-home-item__version { margin: 6px 0 0; color: #7c8ba0; font-family: Consolas, Monaco, monospace; font-size: 12px; line-height: 18px; }
@media (max-width: 760px) { .java-home-input { flex-wrap: wrap; }.java-home-input :deep(.el-input) { flex-basis: 100%; } }
</style>
