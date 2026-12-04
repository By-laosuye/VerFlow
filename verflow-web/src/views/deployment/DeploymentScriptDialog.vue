<script setup lang="ts">
import { Delete, EditPen } from "@element-plus/icons-vue";
import { ElMessageBox } from "element-plus";
import { computed, reactive, ref, watch } from "vue";
import {
  previewDeploymentScripts,
  type DeploymentScriptConfig,
  type DeploymentScriptFlavor,
} from "@/api/deployment";
import DeploymentScriptEditor from "./DeploymentScriptEditor.vue";

/**
 * 发布脚本配置弹框。
 * 这里只收集受控参数，脚本正文放到独立的编辑器弹框里改：
 * 参数区保持紧凑，编辑区才能给足高度，长脚本也不用在小窗口里挤着看。
 */
const props = defineProps<{
  applicationType: "JAR" | "WAR";
  applicationName: string;
  serviceRoot: string;
  deployDirectory: string;
  /** 日志路径，会被写进脚本由脚本自己重定向。 */
  logPath: string;
  /** 当前发布配置所属环境，其 Spring Profile 参数会自动带入生成的脚本。 */
  environmentId: number | null;
  /** 发布配置中手工填写的启动脚本名，非空时在弹框里提示将不再被执行。 */
  startScript: string;
  /** 配置里已保存的启动脚本，仅用于打开时回显，不会因此变成「手动覆盖」。 */
  savedScript: string;
  /** 是否允许改回手工维护：只在新建时给这个出口，编辑时模式锁定。 */
  canDisable: boolean;
}>();

/** 弹框显隐，由父页面控制。 */
const visible = defineModel<boolean>({ default: false });
/** 脚本维护方式：0-手工维护，1-平台生成。 */
const scriptMode = defineModel<number>("scriptMode", { default: 0 });
/** 脚本参数，null 表示尚未配置。 */
const scriptConfig = defineModel<DeploymentScriptConfig | null>("scriptConfig", {
  default: null,
});
/** 用户编辑后的脚本内容；null 表示不由页面接管，保存时按参数渲染。 */
const scriptContent = defineModel<string | null>("scriptContent", {
  default: null,
});

/** JVM 参数按行维护，避免用户在一行里手写空格分隔的参数串。 */
interface JvmRow {
  flag: string;
  value: string;
}

const draft = reactive<DeploymentScriptConfig>(defaultConfig("JAR"));
const jvmRows = ref<JvmRow[]>([]);
/** 当前脚本内容（含本次编辑）。 */
const scriptText = ref("");
/** 参照内容：最近一次由平台生成或回显的版本，用来判断是否被手动改过。 */
const baseline = ref("");
const generating = ref(false);
const editorVisible = ref(false);
const generateError = ref("");

/** 与生成结果不一致即视为手动编辑过，保存时以编辑内容为准。 */
const edited = computed(() => scriptText.value !== baseline.value);
const lineCount = computed(() =>
  scriptText.value ? scriptText.value.split("\n").length : 0,
);
/** 有内容时按钮改成「编辑脚本」，没有内容时是「预览脚本」。 */
const editorLabel = computed(() => (scriptText.value ? "编辑脚本" : "预览脚本"));

/** 按应用类型给出默认参数，WAR 补齐容器默认脚本名。 */
function defaultConfig(type: "JAR" | "WAR"): DeploymentScriptConfig {
  const flavor: DeploymentScriptFlavor =
    type === "WAR" ? "TOMCAT_CONTAINER" : "JAVA_PROCESS";
  return {
    flavor,
    javaHome: "",
    jvmOpts: "",
    stopWaitSeconds: 20,
    catalinaHome: "",
    startupScript: type === "WAR" ? "bin/startup.sh" : "",
    shutdownScript: type === "WAR" ? "bin/shutdown.sh" : "",
    logMode: "PLATFORM",
  };
}

/** 把已保存的参数串拆回行：-D 参数按等号拆分，其余整体作为参数保留。 */
function parseJvmOptions(text: string | null | undefined): JvmRow[] {
  const tokens = (text ?? "").trim().split(/\s+/).filter(Boolean);
  return tokens.map((token) => {
    if (token.startsWith("-D")) {
      const index = token.indexOf("=");
      if (index > 0)
        return { flag: token.slice(0, index), value: token.slice(index + 1) };
    }
    return { flag: token, value: "" };
  });
}

/** 把行拼回参数串：-D 参数用等号连接，其余（如 -Xms）直接拼接。 */
function serializeJvmOptions(rows: JvmRow[]): string {
  return rows
    .map((row) => {
      const flag = row.flag.trim();
      const value = row.value.trim();
      if (!flag) return "";
      if (!value) return flag;
      return flag.startsWith("-D") || flag.endsWith("=")
        ? `${flag.replace(/=+$/, "")}=${value}`
        : `${flag}${value}`;
    })
    .filter(Boolean)
    .join(" ");
}

/** 追加一行空参数。 */
function addJvmRow(): void {
  jvmRows.value.push({ flag: "", value: "" });
}

/** 删除指定参数行。 */
function removeJvmRow(index: number): void {
  jvmRows.value.splice(index, 1);
}

/**
 * 用已保存参数填充草稿。
 * 逐个字段取值而不是整体 Object.assign：历史配置里可能残留已删除的字段，直接合并会把脏数据带回提交。
 */
function applyConfig(source: DeploymentScriptConfig | null): void {
  const fallback = defaultConfig(props.applicationType);
  draft.flavor = fallback.flavor;
  draft.javaHome = source?.javaHome ?? "";
  draft.jvmOpts = source?.jvmOpts ?? "";
  draft.stopWaitSeconds = source?.stopWaitSeconds ?? fallback.stopWaitSeconds;
  draft.catalinaHome = source?.catalinaHome ?? "";
  draft.startupScript = source?.startupScript || fallback.startupScript;
  draft.shutdownScript = source?.shutdownScript || fallback.shutdownScript;
  // 历史配置没有日志方式字段时按平台托管回显，与后端默认值保持一致
  draft.logMode = source?.logMode ?? fallback.logMode;
}

/** 当前表单对应的脚本参数，生成与保存共用同一份。 */
function currentConfig(): DeploymentScriptConfig {
  return {
    ...draft,
    flavor: defaultConfig(props.applicationType).flavor,
    jvmOpts: serializeJvmOptions(jvmRows.value),
  };
}

/** 弹框打开时按当前配置初始化草稿，未确定则不影响父表单。 */
watch(visible, (opened) => {
  // 关参数弹框时顺带收起编辑弹框，避免留下一个没有归属的窗口
  if (!opened) {
    editorVisible.value = false;
    return;
  }
  applyConfig(scriptConfig.value);
  jvmRows.value = parseJvmOptions(draft.jvmOpts);
  // 优先展示本次已改动的内容，其次回显配置里保存的脚本；
  // 回显内容与 baseline 相同，只改参数时仍会按参数重新渲染
  scriptText.value = scriptContent.value || props.savedScript || "";
  baseline.value = scriptContent.value ? "" : scriptText.value;
  generateError.value = "";
  editorVisible.value = false;
});

/** 按当前参数生成脚本；已有内容且被改过时先确认，避免误覆盖。 */
async function generate(): Promise<boolean> {
  if (edited.value && scriptText.value.trim()) {
    const confirmed = await ElMessageBox.confirm(
      "重新生成会覆盖当前脚本内容（含手动修改），是否继续？",
      "按参数生成脚本",
      { type: "warning", confirmButtonText: "覆盖", cancelButtonText: "取消" },
    ).catch(() => false);
    if (!confirmed) return false;
  }
  generating.value = true;
  generateError.value = "";
  try {
    const result = await previewDeploymentScripts({
      applicationType: props.applicationType,
      applicationName: props.applicationName,
      serviceRoot: props.serviceRoot,
      deployDirectory: props.deployDirectory,
      logPath: props.logPath,
      environmentId: props.environmentId,
      scriptConfig: currentConfig(),
    });
    scriptText.value = result.scriptContent;
    baseline.value = result.scriptContent;
    return true;
  } catch {
    generateError.value = "脚本生成失败，请先填写服务根目录并检查参数格式";
    return false;
  } finally {
    generating.value = false;
  }
}

/** 打开编辑器：没有内容时先生成一份，避免进去面对空白。 */
async function openEditor(): Promise<void> {
  if (!scriptText.value.trim()) {
    const generated = await generate();
    if (!generated) return;
  }
  editorVisible.value = true;
}

/** 确定后把草稿回写父表单并启用平台生成。 */
async function confirm(): Promise<void> {
  if (!scriptText.value.trim()) {
    const generated = await generate();
    if (!generated) return;
  }
  scriptConfig.value = currentConfig();
  // 手动改过就以编辑内容为准；没改过则留空，保存时按参数渲染，参数改动才能生效
  scriptContent.value =
    edited.value && scriptText.value.trim() ? scriptText.value : null;
  scriptMode.value = 1;
  visible.value = false;
}

/**
 * 改回手工维护：清空脚本参数与内容，平台不再写入或覆盖任何脚本文件。
 * 主机上已生成的 start.sh 不会被删除，也不会自动变成「你自己的脚本」，
 * 所以这里先把后果说清楚，再让用户回去填脚本名。
 */
async function disable(): Promise<void> {
  const confirmed = await ElMessageBox.confirm(
    "改回手工维护后，平台不再生成和覆盖脚本，发布时执行「启动脚本」里填写的那个文件。"
      + "目标主机上已经存在的 start.sh 不会被删除：如果脚本名留空，执行的仍然是它（可能还是平台之前生成的内容）。"
      + "请确认你自己的脚本已放到主机上，并在「启动脚本」里填写对应文件名。",
    "改回手工维护",
    {
      type: "warning",
      confirmButtonText: "改回手工维护",
      cancelButtonText: "取消",
      confirmButtonClass: "el-button--danger",
    },
  ).catch(() => false);
  if (!confirmed) return;
  scriptConfig.value = null;
  scriptContent.value = null;
  scriptText.value = "";
  baseline.value = "";
  scriptMode.value = 0;
  visible.value = false;
}
</script>

<template>
  <el-dialog
    v-model="visible"
    title="脚本配置"
    width="600px"
    align-center
    :close-on-click-modal="false"
  >
    <div class="script-body">
      <p class="dialog-tip">
        发布会覆盖目标主机的 start.sh（先停后启）；环境里的 Spring Profile 自动带入启动参数。
      </p>
      <p v-if="startScript" class="manual-tip">
        当前启动脚本是手工编写的「{{ startScript }}」，点确定后平台会改用脚本目录下的
        start.sh，原脚本不再被执行。
      </p>

      <p class="section-title">
        启动参数
        <span class="section-hint">-D 用「=」连接，其余直接拼接</span>
      </p>
      <div class="jvm-list">
        <div v-for="(row, index) in jvmRows" :key="index" class="jvm-row">
          <el-input v-model="row.flag" placeholder="参数，例如 -Xmx" />
          <el-input v-model="row.value" placeholder="值，例如 1024m，可留空" />
          <el-button
            text
            :icon="Delete"
            class="jvm-remove"
            @click="removeJvmRow(index)"
          />
        </div>
        <el-button class="jvm-add" @click="addJvmRow">+ 添加参数</el-button>
      </div>

      <div class="section-divider"></div>

      <p class="section-title">运行方式</p>
      <el-form :model="draft" label-width="96px">
        <el-form-item label="日志方式">
          <el-radio-group v-model="draft.logMode" class="log-mode-radio">
            <el-radio value="PLATFORM">平台托管</el-radio>
            <el-radio value="APPLICATION">应用自管</el-radio>
          </el-radio-group>
          <p class="field-tip log-mode-tip">
            {{
              draft.logMode === 'PLATFORM'
                ? '脚本输出写入「日志路径」'
                : '应用自己写日志，平台只读不写'
            }}
          </p>
        </el-form-item>
        <el-form-item v-if="applicationType === 'WAR'" label="容器目录" required>
          <el-input v-model="draft.catalinaHome" placeholder="例如 /opt/tomcat" />
        </el-form-item>
        <el-form-item label="JDK 目录">
          <el-input
            v-model="draft.javaHome"
            placeholder="留空沿用目标主机环境，例如 /opt/jdk-21"
          />
        </el-form-item>
        <el-form-item label="停止等待">
          <el-input-number
            v-model="draft.stopWaitSeconds"
            :min="1"
            :max="120"
            controls-position="right"
            class="stop-wait-input"
          />
          <span class="unit">秒后强制结束</span>
        </el-form-item>
      </el-form>

      <p v-if="applicationType === 'WAR'" class="container-tip">
        重启的是共享容器，同一 Tomcat 下的其他应用会一起中断。
      </p>

      <div class="script-summary">
        <span class="summary-label">启动脚本</span>
        <span v-if="!scriptText" class="summary-muted">尚未生成</span>
        <span v-else-if="edited" class="summary-edited">
          已手动编辑 · {{ lineCount }} 行
        </span>
        <span v-else class="summary-generated">
          已按参数生成 · {{ lineCount }} 行
        </span>
      </div>

      <p v-if="generateError" class="preview-error">{{ generateError }}</p>
    </div>

    <template #footer>
      <div class="dialog-footer">
        <div class="footer-left">
          <el-button :icon="EditPen" :loading="generating" @click="openEditor">
            {{ editorLabel }}
          </el-button>
          <el-button
            v-if="scriptMode === 1 && canDisable"
            text
            type="danger"
            @click="disable"
          >
            改回手工维护
          </el-button>
        </div>
        <div class="footer-right">
          <el-button @click="visible = false">取消</el-button>
          <el-button type="primary" @click="confirm">确定</el-button>
        </div>
      </div>
    </template>
  </el-dialog>

  <DeploymentScriptEditor
    v-model="editorVisible"
    v-model:content="scriptText"
    :edited="edited"
    :regenerating="generating"
    @regenerate="generate"
  />
</template>

<style scoped>
.script-body {
  display: flex;
  flex-direction: column;
  max-height: 68vh;
  overflow-y: auto;
  padding-right: 8px;
}
.dialog-tip {
  margin: 0 0 20px;
  color: #718096;
  font-size: 13px;
  line-height: 1.7;
}
.manual-tip {
  margin: -8px 0 18px;
  color: #d98b00;
  font-size: 12px;
  line-height: 1.6;
}
.section-title {
  display: flex;
  align-items: baseline;
  gap: 10px;
  margin: 0 0 12px;
  color: #8a94a6;
  font-size: 12px;
}
.section-hint {
  color: #a0aec0;
}
.log-mode-radio {
  display: flex;
  gap: 20px;
  height: 32px;
  align-items: center;
}
.jvm-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.jvm-row {
  display: flex;
  align-items: center;
  gap: 10px;
}
.jvm-row :deep(.el-input) {
  flex: 1;
  min-width: 0;
}
.jvm-remove {
  flex: none;
  width: 24px;
  padding: 0;
  color: #a0aec0;
}
.jvm-add {
  width: 100%;
  border-style: dashed;
  color: #8a94a6;
}
.section-divider {
  margin: 22px 0;
  border-top: 1px solid #edf1f7;
}
.stop-wait-input {
  width: 104px;
}
.unit {
  margin-left: 10px;
  color: #8a94a6;
  font-size: 12px;
}
.field-tip {
  margin: 0;
  color: #a0aec0;
  font-size: 12px;
  line-height: 1.6;
}
/* form-item 的内容区是 flex 容器，说明文字需独占一行，避免挤在单选按钮右侧 */
.log-mode-tip {
  flex-basis: 100%;
  width: 100%;
  margin-top: 10px;
  line-height: 1.6;
}
.container-tip {
  margin: 6px 0 0;
  color: #d98b00;
  font-size: 12px;
  line-height: 1.6;
}
.script-summary {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 22px;
  padding: 10px 14px;
  border-radius: 6px;
  background: #f7f9fc;
  font-size: 12px;
}
.summary-label {
  color: #8a94a6;
}
.summary-muted {
  color: #a0aec0;
}
.summary-generated {
  color: #4b7bc4;
}
.summary-edited {
  color: #b26a00;
}
.preview-error {
  margin: 10px 0 0;
  color: #d14343;
  font-size: 12px;
}
.dialog-footer {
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
