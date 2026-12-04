<script setup lang="ts">
import {
  CircleCheck,
  CircleClose,
  CopyDocument,
  Refresh,
  Select,
} from "@element-plus/icons-vue";
import { ElMessage } from "element-plus";
import { computed, nextTick, ref, watch } from "vue";
import {
  validateDeploymentScript,
  type DeploymentScriptValidateResult,
} from "@/api/deployment";

/**
 * 启动脚本编辑弹框。
 * 单独一层大窗口，只负责编辑与校验，参数生成由上层「脚本配置」弹框触发：
 * 这样编辑区能拿到足够高度，也不至于把参数表单和代码挤在同一个窗口里。
 */
const props = defineProps<{
  /** 是否与平台生成结果不同（用于展示状态）。 */
  edited: boolean;
  /** 上层正在按参数重新生成。 */
  regenerating: boolean;
}>();

const visible = defineModel<boolean>({ default: false });
const content = defineModel<string>("content", { default: "" });

const emit = defineEmits<{ regenerate: [] }>();

const gutterRef = ref<HTMLElement>();
const validating = ref(false);
const validation = ref<DeploymentScriptValidateResult | null>(null);
/** 打开编辑器时的内容快照，供「取消」恢复，避免误编辑被 v-model 直接同步出去。 */
const contentSnapshot = ref("");

const lineCount = computed(() => content.value.split("\n").length);
const charCount = computed(() => content.value.length);

watch(visible, (opened) => {
  // 每次打开都重置校验结果，避免拿上一次的结论误导；同时记下内容用于取消时恢复
  if (opened) {
    validation.value = null;
    contentSnapshot.value = content.value;
  }
});

/** 行号随编辑区滚动，长脚本时不会错位。 */
function syncGutterScroll(event: Event): void {
  const target = event.target as HTMLTextAreaElement;
  if (gutterRef.value) gutterRef.value.scrollTop = target.scrollTop;
}

/** Tab 键插入缩进而不是切走焦点。 */
function insertIndent(event: Event): void {
  const target = event.target as HTMLTextAreaElement;
  const start = target.selectionStart;
  const end = target.selectionEnd;
  content.value = `${content.value.slice(0, start)}    ${content.value.slice(end)}`;
  nextTick(() => {
    target.selectionStart = start + 4;
    target.selectionEnd = start + 4;
  });
}

/** 复制脚本内容。 */
async function copyScript(): Promise<void> {
  if (!content.value) return;
  try {
    await navigator.clipboard.writeText(content.value);
    ElMessage.success("脚本内容已复制");
  } catch {
    ElMessage.warning("当前环境不支持自动复制，请手动选择复制");
  }
}

/** 校验脚本：后端用 sh -n 解析，只检查语法，不执行。 */
async function validate(): Promise<void> {
  if (!content.value.trim()) {
    validation.value = { valid: false, message: "脚本内容为空" };
    return;
  }
  validating.value = true;
  try {
    validation.value = await validateDeploymentScript(content.value);
  } catch {
    validation.value = { valid: false, message: "校验请求失败，请稍后重试" };
  } finally {
    validating.value = false;
  }
}

/** 请求上层按当前参数重新生成（会覆盖编辑内容，上层已有二次确认）。 */
function regenerate(): void {
  emit("regenerate");
}

/** 取消编辑：恢复到打开编辑器时的内容，是否保存仍由外层弹框的「确定」决定。 */
function cancel(): void {
  content.value = contentSnapshot.value;
  visible.value = false;
}

/** 完成编辑：内容已通过 v-model 同步给上层，最终是否保存由外层弹框的「确定」决定。 */
function close(): void {
  visible.value = false;
}
</script>

<template>
  <el-dialog
    v-model="visible"
    title="编辑启动脚本"
    width="880px"
    top="6vh"
    append-to-body
    :modal="false"
    :close-on-click-modal="false"
    draggable
  >
    <div class="editor">
      <div class="editor-bar">
        <span class="dot"></span>
        <span class="file">start.sh</span>
        <span v-if="edited" class="badge edited">已手动编辑</span>
        <span v-else class="badge generated">由参数生成</span>
        <span class="meta">{{ lineCount }} 行 · {{ charCount }} 字符</span>
        <el-button text :icon="CopyDocument" class="bar-action" @click="copyScript">
          复制
        </el-button>
      </div>

      <div class="code-panel">
        <div ref="gutterRef" class="code-gutter">
          <div v-for="n in lineCount" :key="n" class="code-gutter-line">
            {{ n }}
          </div>
        </div>
        <textarea
          v-model="content"
          class="code-input"
          wrap="off"
          spellcheck="false"
          maxlength="20000"
          placeholder="可以直接编写或粘贴 shell 脚本"
          @scroll="syncGutterScroll"
          @keydown.tab.prevent="insertIndent"
        ></textarea>
      </div>

      <div v-if="validation" class="validate-bar" :class="{ ok: validation.valid }">
        <el-icon class="validate-icon">
          <CircleCheck v-if="validation.valid" />
          <CircleClose v-else />
        </el-icon>
        <span class="validate-text">{{ validation.message }}</span>
      </div>
      <p v-else class="hint">
        校验只解析语法，不执行脚本。想改用自己写的脚本，也可以整段粘进来——平台每次发布会写入这段内容，不用再手工往主机放文件。
      </p>
    </div>

    <template #footer>
      <div class="footer">
        <div class="footer-left">
          <el-button :icon="Select" :loading="validating" @click="validate">
            校验脚本
          </el-button>
          <el-button :icon="Refresh" :loading="regenerating" @click="regenerate">
            按参数重新生成
          </el-button>
        </div>
        <div class="footer-right">
          <el-button @click="cancel">取消</el-button>
          <el-button type="primary" @click="close">完成</el-button>
        </div>
      </div>
    </template>
  </el-dialog>
</template>

<style scoped>
.editor {
  display: flex;
  flex-direction: column;
}
.editor-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 0 0 8px;
}
.dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #4f9cf9;
}
.file {
  color: #2d3748;
  font-family: var(--font-mono, monospace);
  font-size: 12px;
}
.badge {
  padding: 0 6px;
  border-radius: 4px;
  font-size: 11px;
  line-height: 18px;
}
.badge.edited {
  color: #b26a00;
  background: #fff5e6;
}
.badge.generated {
  color: #4b7bc4;
  background: #eef4ff;
}
.meta {
  color: #a0aec0;
  font-size: 11px;
}
.bar-action {
  margin-left: auto;
  color: #4b7bc4;
}
.code-panel {
  display: flex;
  height: 440px;
  border: 1px solid #232c3d;
  border-radius: 8px;
  overflow: hidden;
  background: #1b2330;
  transition: box-shadow 0.15s, border-color 0.15s;
}
.code-panel:focus-within {
  border-color: #4f9cf9;
  box-shadow: 0 0 0 3px rgba(79, 156, 249, 0.14);
}
.code-gutter {
  flex: none;
  width: 52px;
  padding: 12px 10px 12px 0;
  overflow: hidden;
  background: #151b26;
  color: #465468;
  text-align: right;
  user-select: none;
  font-family: var(--font-mono, monospace);
  font-size: 13px;
  line-height: 21px;
}
.code-gutter-line {
  height: 21px;
}
.code-input {
  flex: 1;
  min-width: 0;
  padding: 12px 14px;
  border: none;
  outline: none;
  resize: none;
  background: transparent;
  color: #dbe4f0;
  caret-color: #4f9cf9;
  white-space: pre;
  overflow: auto;
  tab-size: 4;
  font-family: var(--font-mono, monospace);
  font-size: 13px;
  line-height: 21px;
}
.code-input::placeholder {
  color: #4a5670;
}
.validate-bar {
  display: flex;
  align-items: flex-start;
  gap: 6px;
  margin-top: 10px;
  padding: 8px 12px;
  border: 1px solid #f6d5d5;
  border-radius: 6px;
  background: #fef6f6;
  color: #c0392b;
  font-size: 12px;
  line-height: 1.6;
}
.validate-bar.ok {
  border-color: #cdebd7;
  background: #f4fbf6;
  color: #2f855a;
}
.validate-icon {
  margin-top: 1px;
}
.validate-text {
  white-space: pre-wrap;
  word-break: break-all;
}
.hint {
  margin: 10px 0 0;
  color: #a0aec0;
  font-size: 12px;
}
.footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.footer-left,
.footer-right {
  display: flex;
  align-items: center;
  gap: 8px;
}
</style>
