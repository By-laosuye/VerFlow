<script setup lang="ts">
import { ArrowLeft, QuestionFilled, Setting } from "@element-plus/icons-vue";
import { ElMessage, type FormInstance, type FormRules } from "element-plus";
import { computed, onMounted, reactive, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { fetchApplications, type Application } from "@/api/application";
import { fetchDatabaseConfigOptions, type DatabaseConfig } from "@/api/database";
import {
  createDeploymentConfig,
  fetchDeploymentConfig,
  previewDeploymentConfig,
  updateDeploymentConfig,
  type DeploymentConfigPayload,
  type DeploymentConfigVariable,
  type DeploymentScriptConfig,
  type DeploymentVariableType,
} from "@/api/deployment";
import { fetchEnvironments, type Environment } from "@/api/environment";
import { useBreadcrumbBack } from "@/composables/useBreadcrumbBack";
import { useBreadcrumbStore } from "@/stores/breadcrumb";
import { getBreadcrumbLabelKey } from "@/utils/breadcrumb";
import {
  fetchHostGroups,
  fetchHosts,
  type Host,
  type HostGroup,
} from "@/api/host";
import DeploymentScriptDialog from "./DeploymentScriptDialog.vue";

/** 发布配置独立编辑页，集中维护受控部署参数和健康检查规则。 */
const route = useRoute();
const router = useRouter();
const editingId = computed(() => Number(route.params.id) || undefined);
const breadcrumbStore = useBreadcrumbStore();
const { goBack } = useBreadcrumbBack();
const breadcrumbKey = getBreadcrumbLabelKey(route) ?? "";
const applications = ref<Application[]>([]);
const environments = ref<Environment[]>([]);
const hostGroups = ref<HostGroup[]>([]);
const databaseConfigs = ref<DatabaseConfig[]>([]);
const groupedHosts = ref<Array<HostGroup & { hosts: Host[] }>>([]);
const loading = ref(false);
const saving = ref(false);
const previewing = ref(false);
const formRef = ref<FormInstance>();
const previewSummary = ref("");
const healthCheckEnabled = ref(false);
/** 脚本配置弹框显隐。 */
const scriptDialogVisible = ref(false);
/** 配置里已保存的启动脚本，只用于弹框回显，避免「只是看了一眼」就变成手动覆盖。 */
const savedScriptContent = ref("");
const form = reactive<DeploymentConfigPayload>({
  configName: "",
  applicationId: null,
  environmentId: null,
  hostGroupId: null,
  databaseConfigId: null,
  hostIds: [],
  deploymentMode: "SERIAL",
  maxParallelism: 1,
  backupEnabled: 1,
  status: 1,
  remark: "",
  scriptMode: 0,
  scriptConfig: null,
  startScriptContent: null,
  variables: [],
});
const selectedApplication = computed(() =>
  applications.value.find((item) => item.id === form.applicationId),
);
const isZip = computed(
  () => selectedApplication.value?.applicationType === "ZIP",
);
const isWar = computed(
  () => selectedApplication.value?.applicationType === "WAR",
);
/** 脚本弹框只区分独立进程与外部容器两种形态，未选应用时按 JAR 展示。 */
const scriptApplicationType = computed<"JAR" | "WAR">(() =>
  isWar.value ? "WAR" : "JAR",
);
const scriptApplicationName = computed(
  () => selectedApplication.value?.applicationName ?? "",
);
/** 平台生成脚本模式：开启后启动脚本由平台写入并覆盖，页面不再允许改脚本名。 */
const platformScript = computed(() => form.scriptMode === 1);
/** 脚本里的路径都由服务根目录推导，没填就不让进脚本配置，免得进去只能看到报错。 */
const canConfigureScript = computed(
  () => valueOf("serviceRoot").trim().length > 0,
);
/** WAR 容器模式下日志通常在容器目录，允许填绝对路径。 */
const logPathPlaceholder = computed(() =>
  isWar.value && platformScript.value
    ? "可填绝对路径，例如：/opt/tomcat/logs/catalina.out"
    : "留空表示服务根目录下的 logs/application.log",
);
const deploymentTitle = computed(() =>
  selectedApplication.value?.applicationType === "ZIP"
    ? "前端 ZIP 部署配置"
    : selectedApplication.value?.applicationType === "WAR"
      ? "后端 WAR 部署配置"
      : "后端 JAR 部署配置",
);
const pageTitle = computed(() =>
  editingId.value ? "编辑发布配置" : "新增发布配置",
);
const rules: FormRules = {
  configName: [{ required: true, message: "请输入配置名称", trigger: "blur" }],
  applicationId: [{ required: true, message: "请选择应用", trigger: "change" }],
  environmentId: [{ required: true, message: "请选择环境", trigger: "change" }],
  hostGroupId: [
    { required: true, message: "请选择发布主机组", trigger: "change" },
  ],
  hostIds: [
    {
      type: "array",
      required: true,
      min: 1,
      message: "请选择至少一台发布主机",
      trigger: "change",
    },
  ],
};

/** 构造受控参数，页面仅提供后端接受的变量键和值类型。 */
function variable(
  variableKey: string,
  valueType: DeploymentVariableType,
  plainValue: string,
  sortOrder: number,
  remark: string,
): DeploymentConfigVariable {
  return { variableKey, valueType, plainValue, sortOrder, remark };
}
/** 后端 JAR/WAR 服务启动后的健康检查参数。 */
function healthVariables(): DeploymentConfigVariable[] {
  return [
    variable("healthProtocol", "ENUM", "", 1, "健康检查协议"),
    variable("healthPort", "PORT", "", 2, "健康检查端口"),
    variable("healthPath", "URL_PATH", "", 3, "健康检查路径"),
    variable("healthMethod", "ENUM", "", 4, "请求方法"),
    variable("expectedStatusCodes", "STATUS_CODES", "", 5, "预期状态码"),
    variable("healthTimeoutSeconds", "INTEGER", "10", 6, "单次超时秒数"),
    variable("retryIntervalSeconds", "INTEGER", "5", 7, "重试间隔秒数"),
    variable("retryCount", "INTEGER", "30", 8, "重试次数"),
  ];
}
function typeVariables(zip: boolean): DeploymentConfigVariable[] {
  return zip
    ? [
        variable("deployRoot", "PATH", "", 10, "静态资源部署根目录"),
        variable("resourceDirectory", "PATH", "", 11, "静态资源目录名"),
        variable("uploadTempDirectory", "PATH", "", 12, "静态资源临时上传目录"),
      ]
    : [
        variable("serviceRoot", "PATH", "", 10, "服务根目录"),
        variable("uploadDirectory", "PATH", "", 11, "上传目录"),
        variable("deployDirectory", "PATH", "", 12, "部署目录"),
        variable("scriptDirectory", "PATH", "", 13, "脚本目录"),
        variable("startScript", "NAME", "", 14, "启动脚本"),
        variable("logPath", "PATH", "", 15, "服务日志路径"),
        variable("deployArtifactName", "NAME", "", 16, "部署制品固定名"),
      ];
}
function resetVariables(zip: boolean): void {
  form.variables = zip
    ? typeVariables(true)
    : [...healthVariables(), ...typeVariables(false)];
}
function valueOf(key: string): string {
  return (
    form.variables.find((item) => item.variableKey === key)?.plainValue ?? ""
  );
}
/** 历史保存的服务端默认目录值不视为用户填写，编辑页统一显示为空。 */
const SERVER_DEFAULT_VALUES: Record<string, string> = {
  uploadDirectory: ".",
  deployDirectory: ".",
  scriptDirectory: ".",
};
function displayValue(key: string, value: string | null): string {
  if (value == null) return "";
  return SERVER_DEFAULT_VALUES[key] === value ? "" : value;
}
/** 写入受控参数；历史配置缺少后来新增的键时按应用类型补齐，避免输入被静默丢弃。 */
function updateValue(key: string, value: string): void {
  const item = form.variables.find((entry) => entry.variableKey === key);
  if (item) {
    item.plainValue = value;
    return;
  }
  const templates = isZip.value
    ? typeVariables(true)
    : [...healthVariables(), ...typeVariables(false)];
  const template = templates.find((entry) => entry.variableKey === key);
  if (template) form.variables.push({ ...template, plainValue: value });
}
/** 将字符串变量转换为数字输入框可识别的值，留空时不展示默认数字。 */
function numberValue(key: string): number | undefined {
  const value = valueOf(key);
  if (!value) return undefined;
  const number = Number(value);
  return Number.isFinite(number) ? number : undefined;
}
/** 数字输入框统一回写为后端变量存储需要的字符串。 */
function updateNumberValue(key: string, value: number | undefined): void {
  updateValue(key, value === undefined ? "" : String(value));
}
/** 为已开启校验的历史配置补齐界面默认的重试参数。 */
function fillHealthRetryDefaults(): void {
  if (!valueOf("healthTimeoutSeconds")) updateValue("healthTimeoutSeconds", "10");
  if (!valueOf("retryIntervalSeconds")) updateValue("retryIntervalSeconds", "5");
  if (!valueOf("retryCount")) updateValue("retryCount", "30");
}
/** 启用校验时带入常用默认值；关闭时清空，后端不会执行健康检查。 */
function changeHealthCheck(enabled: boolean): void {
  healthCheckEnabled.value = enabled;
  if (enabled) {
    updateValue("healthProtocol", "HTTP");
    updateValue("healthPort", "");
    updateValue("healthPath", "");
    updateValue("healthMethod", "GET");
    updateValue("expectedStatusCodes", "200");
    fillHealthRetryDefaults();
  } else
    [
      "healthProtocol",
      "healthPort",
      "healthPath",
      "healthMethod",
      "expectedStatusCodes",
      "healthTimeoutSeconds",
      "retryIntervalSeconds",
      "retryCount",
    ].forEach((key) => updateValue(key, ""));
}

/** 切换应用类型或新建配置时清空脚本配置：脚本形态随应用类型变化，旧参数不再适用。 */
/**
 * 清空脚本配置。
 * keepMode=true 用于「编辑已启用平台生成的配置并切换应用」：参数要重置，但脚本模式在创建时已定，
 * 不能因为换了个应用就悄悄退回手工维护。
 */
function resetScriptConfig(keepMode = false): void {
  if (!keepMode) form.scriptMode = 0;
  form.scriptConfig = null;
  form.startScriptContent = null;
  savedScriptContent.value = "";
}

/** 切换应用时替换为对应类型的安全参数集合，脚本配置一并重置。 */
function changeApplication(): void {
  if (isZip.value) form.databaseConfigId = null;
  // 参数集与脚本形态都由应用类型决定，换了应用就旧值失效：
  // 新建与编辑一律重置，避免把一个 JAR 的启动参数带到 WAR 配置上
  const keepScriptMode =
    !isZip.value && Boolean(editingId.value) && form.scriptMode === 1;
  resetVariables(isZip.value);
  resetScriptConfig(keepScriptMode);
}

/** 加载表单依赖的应用、环境和主机组选项。 */
async function loadOptions(): Promise<void> {
  const [applicationPage, environmentPage, groups, databaseOptions] = await Promise.all([
    fetchApplications("", 1, 100),
    fetchEnvironments("", 1, 100),
    fetchHostGroups(),
    fetchDatabaseConfigOptions(),
  ]);
  applications.value = applicationPage.records;
  databaseConfigs.value = databaseOptions;
  environments.value = environmentPage.records.filter(
    (item) => item.status === 1,
  );
  hostGroups.value = groups;
  groupedHosts.value = await Promise.all(
    groups.map(async (group) => ({
      ...group,
      hosts: (await fetchHosts(group.id, 1, 100)).records.filter(
        (host) => host.status === 1,
      ),
    })),
  );
}

/** 单个多选框按分组展示主机；一次发布只能选择同一分组的多台主机。 */
function changeSelectedHosts(hostIds: number[]): void {
  if (!hostIds.length) {
    form.hostGroupId = null;
    return;
  }
  const group = groupedHosts.value.find((item) =>
    item.hosts.some((host) => host.id === hostIds[0]),
  );
  if (!group) return;
  const selectedInGroup = hostIds.filter((hostId) =>
    group.hosts.some((host) => host.id === hostId),
  );
  if (selectedInGroup.length !== hostIds.length)
    ElMessage.warning("一次发布仅支持选择同一主机分组内的多台主机");
  form.hostIds = selectedInGroup;
  form.hostGroupId = group.id;
}

/** 校验草稿，不保存也不建立 SSH 连接。 */
async function preview(): Promise<void> {
  const valid = await formRef.value?.validate().catch(() => false);
  if (!valid) return;
  previewing.value = true;
  try {
    const result = await previewDeploymentConfig(form);
    previewSummary.value = `校验通过：${result.applicationName} · ${result.environmentName} · ${result.hostGroupName}（${result.enabledHostCount} 台启用主机）`;
  } catch {
    previewSummary.value = "";
    ElMessage.error("草稿校验失败，请检查发布参数");
  } finally {
    previewing.value = false;
  }
}

/** 保存发布配置后返回工作台。 */
async function save(): Promise<void> {
  const valid = await formRef.value?.validate().catch(() => false);
  if (!valid) return;
  // 平台生成模式下参数是渲染脚本的输入，缺了会渲染失败，提前拦住给出明确提示
  if (!isZip.value && form.scriptMode === 1 && !form.scriptConfig) {
    ElMessage.warning("请先点「脚本配置」完成启动脚本参数设置");
    return;
  }
  saving.value = true;
  try {
    if (editingId.value) await updateDeploymentConfig(editingId.value, form);
    else await createDeploymentConfig(form);
    ElMessage.success("发布配置已保存");
    await router.push({ name: "deployment-config-management" });
  } catch {
    ElMessage.error("发布配置保存失败，请检查参数格式和主机组状态");
  } finally {
    saving.value = false;
  }
}

/** 初始化新增或编辑数据。 */
async function initialize(): Promise<void> {
  loading.value = true;
  try {
    await loadOptions();
    if (editingId.value) {
      const config = await fetchDeploymentConfig(editingId.value);
      breadcrumbStore.setLabel(breadcrumbKey, config.configName);
      Object.assign(form, {
        ...config,
        variables: config.applicationType === "ZIP"
          ? typeVariables(true).map((template) => ({
              ...template,
              plainValue: config.variables.find(
                (item) => item.variableKey === template.variableKey,
              )?.plainValue ?? "",
            }))
          : config.variables.map((item) => ({
              ...item,
              plainValue: displayValue(item.variableKey, item.plainValue),
            })),
      });
      form.hostIds = config.hosts.map((host) => host.id);
      // 备份开关与脚本模式以配置详情为准，历史配置无该字段时按开启处理
      form.backupEnabled = config.backupEnabled === 0 ? 0 : 1;
      // 脚本模式与参数以配置详情为准，历史配置无该字段时按手工维护处理
      form.scriptMode = config.scriptMode === 1 ? 1 : 0;
      form.scriptConfig = config.scriptConfig ?? null;
      // 已保存的脚本只用于弹框回显；用户没动脚本时提交空值，保存时仍按参数重新渲染
      savedScriptContent.value = config.startScriptContent ?? "";
      form.startScriptContent = null;
      healthCheckEnabled.value = config.applicationType !== "ZIP" && Boolean(
        config.variables.find(
          (variable) => variable.variableKey === "healthProtocol",
        )?.plainValue,
      );
      if (healthCheckEnabled.value) fillHealthRetryDefaults();
    } else {
      resetVariables(true);
      resetScriptConfig();
    }
  } catch {
    breadcrumbStore.clearLabel(breadcrumbKey);
    ElMessage.error("发布配置初始化失败");
  } finally {
    loading.value = false;
  }
}

watch(
  () => form.deploymentMode,
  (value) => {
    if (value === "SERIAL") form.maxParallelism = 1;
  },
);
/** 切到平台生成前记下的手工脚本名，切回手工维护时恢复，省得用户重新手填。 */
const manualStartScript = ref("");
/** 平台生成脚本固定写入 start.sh，开启时清空历史自定义脚本名，避免写入位置与执行位置不一致。 */
watch(
  () => form.scriptMode,
  (value, previous) => {
    if (value === 1) {
      manualStartScript.value = valueOf("startScript");
      updateValue("startScript", "");
      return;
    }
    // 从平台生成切回手工维护：恢复原来的脚本名；原来就没有值时保持为空，由页面提示用户填写
    if (previous === 1) updateValue("startScript", manualStartScript.value);
  },
);
onMounted(initialize);
</script>

<template>
  <main v-loading="loading" class="deployment-form-page">
    <header class="form-page-header">
      <el-button
        :icon="ArrowLeft"
        text
        @click="goBack"
        >返回发布配置</el-button
      >
    </header>
    <section class="form-section">
      <h2>{{ pageTitle }}</h2>
      <p>
        应用类型决定可配置的发布参数；平台仅保存受控规则，不会执行远程发布。
      </p>
      <el-form
        ref="formRef"
        :model="form"
        :rules="rules"
        label-width="118px"
        class="form-content"
        ><el-form-item prop="configName"
          ><template #label><span class="label-with-help">配置名称<el-tooltip content="用于识别当前环境下的发布规则，仅作为配置名称，不会参与远程命令执行。" placement="top"><el-icon class="field-help"><QuestionFilled /></el-icon></el-tooltip></span></template>
          <el-input
            v-model="form.configName"
            maxlength="128"
            placeholder="例如：测试环境后端服务" /></el-form-item
        ><el-form-item prop="applicationId"
          ><template #label><span class="label-with-help">关联应用<el-tooltip content="决定制品类型和可填写的部署参数；未选择时默认按后端 JAR 展示。" placement="top"><el-icon class="field-help"><QuestionFilled /></el-icon></el-tooltip></span></template>
          <el-select
            v-model="form.applicationId"
            filterable
            placeholder="请选择应用"
            class="form-select"
            @change="changeApplication"
            ><el-option
              v-for="application in applications"
              :key="application.id"
              :label="`${application.applicationName}（${application.applicationCode}）`"
              :value="application.id" /></el-select></el-form-item
        ><el-form-item prop="environmentId"
          ><template #label><span class="label-with-help">关联环境<el-tooltip content="标识本配置的目标部署环境，例如测试、预发或生产环境。" placement="top"><el-icon class="field-help"><QuestionFilled /></el-icon></el-tooltip></span></template>
          <el-select
            v-model="form.environmentId"
            placeholder="请选择环境"
            class="form-select"
            ><el-option
              v-for="environment in environments"
              :key="environment.id"
              :label="environment.environmentName"
              :value="environment.id" /></el-select></el-form-item
        >          <el-form-item v-if="!isZip" prop="databaseConfigId"
            ><template #label><span class="label-with-help">关联数据库<el-tooltip content="仅后端 JAR/WAR 可选；发布前会自动执行该库下未同步的数据库脚本，脚本失败不会阻断主机部署。" placement="top"><el-icon class="field-help"><QuestionFilled /></el-icon></el-tooltip></span></template>
            <el-select
              v-model="form.databaseConfigId"
              clearable
              filterable
              placeholder="可选，选择后发布前执行该库脚本"
              class="form-select"
              ><el-option
                v-for="database in databaseConfigs"
                :key="database.id"
                :label="`${database.configName}（${database.databaseName}）`"
                :value="database.id" /></el-select></el-form-item
          ><el-form-item prop="hostIds"
            ><template #label><span class="label-with-help">发布主机<el-tooltip content="按主机分组展示，可多选；同一次发布只能选择同一个分组内的主机。" placement="top"><el-icon class="field-help"><QuestionFilled /></el-icon></el-tooltip></span></template>
          <el-select
            v-model="form.hostIds"
            multiple
            collapse-tags
            collapse-tags-tooltip
            filterable
            placeholder="请选择发布主机"
            class="form-select"
            @change="changeSelectedHosts"
            ><el-option-group
              v-for="group in groupedHosts"
              :key="group.id"
              :label="`${group.groupName}（${group.hosts.length}台主机）`"
              ><el-option
                v-for="host in group.hosts"
                :key="host.id"
                :label="`${host.hostName}（${host.hostAddress}:${host.sshPort}）`"
                :value="host.id" /></el-option-group></el-select></el-form-item
        ><el-form-item
          ><template #label><span class="label-with-help">执行方式<el-tooltip content="串行发布会逐台执行；有限并行会按最大并行数同时执行多台主机。" placement="top"><el-icon class="field-help"><QuestionFilled /></el-icon></el-tooltip></span></template>
          <el-radio-group v-model="form.deploymentMode"
            ><el-radio-button value="SERIAL">串行发布</el-radio-button
            ><el-radio-button value="PARALLEL"
              >有限并行</el-radio-button
            ></el-radio-group
          ></el-form-item
        ><el-form-item
          ><template #label><span class="label-with-help">最大并行数<el-tooltip content="仅在“有限并行”方式下生效，表示允许同时执行发布的最大主机数。" placement="top"><el-icon class="field-help"><QuestionFilled /></el-icon></el-tooltip></span></template>
          <el-input-number
            v-model="form.maxParallelism"
            :disabled="form.deploymentMode === 'SERIAL'"
            :min="1"
            :max="20"
            controls-position="right"
          /><span class="field-hint">串行发布固定为 1</span></el-form-item
        ><el-form-item
          ><template #label><span class="label-with-help">备份<el-tooltip content="关闭后发布时不再备份当前版本，并清理目标机上的历史备份目录与临时上传目录。" placement="top"><el-icon class="field-help"><QuestionFilled /></el-icon></el-tooltip></span></template>
          <el-switch
            v-model="form.backupEnabled"
            :active-value="1"
            :inactive-value="0"
            active-text="开启"
            inactive-text="关闭" /></el-form-item
        ><el-form-item
          ><template #label><span class="label-with-help">状态<el-tooltip content="停用后的配置不可用于新建发布任务，已保存的配置数据不会被删除。" placement="top"><el-icon class="field-help"><QuestionFilled /></el-icon></el-tooltip></span></template>
          <el-switch
            v-model="form.status"
            :active-value="1"
            :inactive-value="0"
            active-text="启用"
            inactive-text="停用" /></el-form-item
      ></el-form>
    </section>
    <section class="form-section">
      <h2>{{ deploymentTitle }}</h2>
      <p>
        目录仅提供填写提示，实际值由部署环境决定；不支持任意 Shell
        命令或目录穿越。
      </p>
      <el-form :model="form" label-width="118px" class="form-content"
        ><template v-if="isZip"
          ><el-form-item required
            ><template #label><span class="label-with-help">部署根目录<el-tooltip content="前端静态资源部署的目标根目录。" placement="top"><el-icon class="field-help"><QuestionFilled /></el-icon></el-tooltip></span></template>
            <el-input
              :model-value="valueOf('deployRoot')"
              placeholder="例如：/opt/apps"
              @update:model-value="
                updateValue('deployRoot', $event)
              " /></el-form-item
          ><el-form-item required
            ><template #label><span class="label-with-help">资源目录名<el-tooltip content="部署根目录下存放前端静态资源的目录名称。" placement="top"><el-icon class="field-help"><QuestionFilled /></el-icon></el-tooltip></span></template>
            <el-input
              :model-value="valueOf('resourceDirectory')"
              placeholder="例如：web"
              @update:model-value="
                updateValue('resourceDirectory', $event)
              " /></el-form-item
          ><el-form-item required
            ><template #label><span class="label-with-help">临时上传目录<el-tooltip content="ZIP 包先上传、校验并解压到此相对目录，再替换资源目录，避免用户访问到替换中的静态资源。发布完成后平台会清理临时文件；目录不存在时自动创建。" placement="top"><el-icon class="field-help"><QuestionFilled /></el-icon></el-tooltip></span></template>
            <el-input
              :model-value="valueOf('uploadTempDirectory')"
              placeholder="例如：.verflow-tmp"
              @update:model-value="
                updateValue('uploadTempDirectory', $event)
              " /></el-form-item></template
        ><template v-else
          ><el-form-item required
            ><template #label><span class="label-with-help">服务根目录<el-tooltip content="应用或服务的实际安装目录；其余目录均以此目录为基准。目录不存在时，发布前由平台创建。" placement="top"><el-icon class="field-help"><QuestionFilled /></el-icon></el-tooltip></span></template><el-input
              :model-value="valueOf('serviceRoot')"
              placeholder="必填，例如：/data/audit"
              @update:model-value="
                updateValue('serviceRoot', $event)
              " /></el-form-item
          ><el-form-item
            ><template #label><span class="label-with-help">上传目录<el-tooltip content="新制品上传并完成校验后所在的相对目录，留空直接使用服务根目录；目录不存在时由平台创建。" placement="top"><el-icon class="field-help"><QuestionFilled /></el-icon></el-tooltip></span></template><el-input
              :model-value="valueOf('uploadDirectory')"
              placeholder="留空表示服务根目录"
              @update:model-value="
                updateValue('uploadDirectory', $event)
              " /></el-form-item
          ><el-form-item
            ><template #label><span class="label-with-help">部署目录<el-tooltip content="制品最终替换或解压到的相对目录，留空直接使用服务根目录；目录不存在时由平台创建。" placement="top"><el-icon class="field-help"><QuestionFilled /></el-icon></el-tooltip></span></template><el-input
              :model-value="valueOf('deployDirectory')"
              placeholder="留空表示服务根目录"
              @update:model-value="
                updateValue('deployDirectory', $event)
              " /></el-form-item
          ><el-form-item
            ><template #label><span class="label-with-help">脚本目录<el-tooltip content="启动脚本所在的相对目录，留空表示脚本位于服务根目录；该目录不存在时由平台创建。" placement="top"><el-icon class="field-help"><QuestionFilled /></el-icon></el-tooltip></span></template><el-input
              :model-value="valueOf('scriptDirectory')"
              placeholder="留空表示服务根目录"
              @update:model-value="
                updateValue('scriptDirectory', $event)
              " /></el-form-item
          ><el-form-item
            ><template #label><span class="label-with-help">部署制品名<el-tooltip content="制品替换后在部署目录中的固定文件名，例如 audit-service.jar；留空则沿用带版本号的包名。WAR 应用建议固定填写，Tomcat 的访问路径由该文件名决定，不固定会导致每次发布生成新的 context。" placement="top"><el-icon class="field-help"><QuestionFilled /></el-icon></el-tooltip></span></template><el-input
              :model-value="valueOf('deployArtifactName')"
              :placeholder="
                isWar ? '建议填写，例如：audit.war' : '可选，例如：audit-service.jar'
              "
              @update:model-value="
                updateValue('deployArtifactName', $event)
              " /></el-form-item
          ><el-form-item
            ><template #label><span class="label-with-help">日志路径<el-tooltip content="服务运行日志路径。启用平台生成脚本时，这个路径会写进启动脚本，由脚本自己把输出（含 JVM 标准输出与错误输出）重定向到该文件；平台执行时不再另外指定日志。留空默认使用 logs/application.log，上级目录不存在时由脚本创建。改了路径要重新生成脚本。WAR 外部容器模式下可填容器日志的绝对路径。" placement="top"><el-icon class="field-help"><QuestionFilled /></el-icon></el-tooltip></span></template><el-input
              :model-value="valueOf('logPath')"
              :placeholder="logPathPlaceholder"
              @update:model-value="
                updateValue('logPath', $event)
              " /></el-form-item
          ><el-form-item
            ><template #label><span class="label-with-help">启动脚本<el-tooltip content="发布完成后执行的启动脚本；手工维护模式下脚本由运维放在目标主机，平台只负责执行；平台生成模式下由平台写入并每次发布覆盖。" placement="top"><el-icon class="field-help"><QuestionFilled /></el-icon></el-tooltip></span></template>
            <div class="script-row">
              <el-input
                :model-value="valueOf('startScript')"
                :disabled="platformScript"
                :placeholder="
                  platformScript
                    ? '平台生成固定为 start.sh'
                    : '留空表示服务根目录下的 start.sh'
                "
                @update:model-value="updateValue('startScript', $event)"
              />
              <el-tooltip
                :disabled="canConfigureScript"
                content="请先填写服务根目录，脚本里的路径由它推导"
                placement="top"
              >
                <span class="script-config-wrap">
                  <el-button
                    v-if="!editingId || platformScript"
                    :icon="Setting"
                    :disabled="!canConfigureScript"
                    @click="scriptDialogVisible = true"
                    >脚本配置</el-button
                  >
                </span>
              </el-tooltip>
            </div>
            <p v-if="platformScript && editingId" class="field-tip">
              已启用平台生成：每次发布会覆盖脚本目录下的 start.sh，手工改动会丢失。脚本模式在创建时已确定，要换成自己写的脚本请新建一份配置。
            </p>
            <p v-else-if="platformScript" class="field-tip">
              已启用平台生成：每次发布会覆盖脚本目录下的 start.sh，手工改动会丢失。不想用可以点「脚本配置 → 改回手工维护」。
            </p>
            <p v-else-if="!editingId" class="field-tip">
              未使用平台生成：脚本由你自己放到目标主机，这里只填脚本名。想由平台生成脚本，点「脚本配置」。
            </p>
            <p v-else class="field-tip warn">
              手工维护：脚本需自行放到目标主机。留空会执行脚本目录下的 start.sh ——
              若这个文件是平台生成模式留下的，跑的还是它的旧内容，请填自己的脚本名。
            </p>
          </el-form-item></template
      ></el-form>
      <p v-if="isZip" class="path-hint">提示：资源目录名和临时上传目录均相对于部署根目录；发布前平台会自动创建缺失目录，完成资源替换后清理临时文件。</p><p v-else class="path-hint">提示：上传目录、部署目录、脚本目录和日志路径均相对于服务根目录；留空时使用对应默认位置。发布前平台会自动创建缺失目录。</p>
    </section>
    <section v-if="!isZip" class="form-section">
      <h2>服务启动校验</h2>
      <p>
        默认关闭；开启后提供常用健康检查默认值，校验目标由目标主机与配置组合生成。
      </p>
      <el-form :model="form" label-width="118px" class="form-content"
        ><el-form-item
          ><template #label><span class="label-with-help">启用启动校验<el-tooltip content="开启后，平台会在启动脚本执行完成后按以下规则检查服务是否可用。" placement="top"><el-icon class="field-help"><QuestionFilled /></el-icon></el-tooltip></span></template>
          <el-switch
            v-model="healthCheckEnabled"
            active-text="启用"
            inactive-text="不校验"
            @change="changeHealthCheck" /></el-form-item
        ><template v-if="healthCheckEnabled"
          ><el-form-item
            ><template #label><span class="label-with-help">校验协议<el-tooltip content="HTTP/HTTPS 用于接口健康检查；TCP 仅检查目标端口是否可连接。" placement="top"><el-icon class="field-help"><QuestionFilled /></el-icon></el-tooltip></span></template>
            <el-select
              :model-value="valueOf('healthProtocol')"
              class="form-select"
              @update:model-value="updateValue('healthProtocol', $event)"
              ><el-option label="HTTP" value="HTTP" /><el-option
                label="HTTPS"
                value="HTTPS" /><el-option
                label="TCP"
                value="TCP" /></el-select></el-form-item
          ><el-form-item
            ><template #label><span class="label-with-help">健康检查端口<el-tooltip content="服务启动后用于健康检查的监听端口。" placement="top"><el-icon class="field-help"><QuestionFilled /></el-icon></el-tooltip></span></template>
            <el-input-number
              :model-value="numberValue('healthPort')"
              :min="1"
              :max="65535"
              controls-position="right"
              class="form-select"
              @update:model-value="updateNumberValue('healthPort', $event)" /></el-form-item
          ><el-form-item
            ><template #label><span class="label-with-help">请求方法<el-tooltip content="HTTP 或 HTTPS 健康检查请求使用的方法。" placement="top"><el-icon class="field-help"><QuestionFilled /></el-icon></el-tooltip></span></template>
            <el-select
              :model-value="valueOf('healthMethod')"
              class="form-select"
              @update:model-value="updateValue('healthMethod', $event)"
              ><el-option label="GET" value="GET" /><el-option
                label="POST"
                value="POST" /><el-option
                label="PUT"
                value="PUT" /><el-option
                label="PATCH"
                value="PATCH" /><el-option
                label="DELETE"
                value="DELETE" /><el-option
                label="HEAD"
                value="HEAD" /><el-option
                label="OPTIONS"
                value="OPTIONS" /></el-select></el-form-item
          ><el-form-item
            ><template #label><span class="label-with-help">健康检查路径<el-tooltip content="HTTP 或 HTTPS 请求路径，例如 /actuator/health；TCP 协议下不使用。" placement="top"><el-icon class="field-help"><QuestionFilled /></el-icon></el-tooltip></span></template>
            <el-input
              :model-value="valueOf('healthPath')"
              @update:model-value="
                updateValue('healthPath', $event)
              " /></el-form-item
          ><el-form-item
            ><template #label><span class="label-with-help">成功状态码<el-tooltip content="HTTP 或 HTTPS 请求允许返回的状态码，多个状态码使用英文逗号分隔。" placement="top"><el-icon class="field-help"><QuestionFilled /></el-icon></el-tooltip></span></template>
            <el-input
              :model-value="valueOf('expectedStatusCodes')"
              @update:model-value="
                updateValue('expectedStatusCodes', $event)
              " /></el-form-item
          ><el-form-item
            ><template #label><span class="label-with-help">单次超时（秒）<el-tooltip content="每次健康检查允许等待响应的最长时间，单位为秒。" placement="top"><el-icon class="field-help"><QuestionFilled /></el-icon></el-tooltip></span></template>
            <el-input-number
              :model-value="numberValue('healthTimeoutSeconds')"
              :min="1"
              :max="300"
              class="health-number-input"
              @update:model-value="updateNumberValue('healthTimeoutSeconds', $event)"
            /></el-form-item
          ><el-form-item
            ><template #label><span class="label-with-help">重试间隔（秒）<el-tooltip content="一次检查失败后，到下一次检查前等待的时间，单位为秒。" placement="top"><el-icon class="field-help"><QuestionFilled /></el-icon></el-tooltip></span></template>
            <el-input-number
              :model-value="numberValue('retryIntervalSeconds')"
              :min="1"
              :max="300"
              class="health-number-input"
              @update:model-value="updateNumberValue('retryIntervalSeconds', $event)"
            /></el-form-item
          ><el-form-item
            ><template #label><span class="label-with-help">重试次数<el-tooltip content="首次检查失败后允许继续尝试的次数。" placement="top"><el-icon class="field-help"><QuestionFilled /></el-icon></el-tooltip></span></template>
            <el-input-number
              :model-value="numberValue('retryCount')"
              :min="0"
              :max="20"
              class="health-number-input"
              @update:model-value="updateNumberValue('retryCount', $event)" /></el-form-item></template
      ></el-form>
    </section>
    <section class="form-section">
      <el-form :model="form" label-width="118px" class="form-content"
        ><el-form-item
          ><template #label><span class="label-with-help">备注<el-tooltip content="记录该发布配置的补充说明，不参与发布执行。" placement="top"><el-icon class="field-help"><QuestionFilled /></el-icon></el-tooltip></span></template>
          <el-input
            v-model="form.remark"
            type="textarea"
            :rows="3"
            maxlength="500"
            show-word-limit /></el-form-item
        ><el-alert
          v-if="previewSummary"
          :title="previewSummary"
          type="success"
          :closable="false"
          show-icon
      /></el-form>
    </section>
    <footer class="form-actions">
      <el-button :loading="previewing" @click="preview">校验预览</el-button
      ><el-button @click="goBack"
        >取消</el-button
      ><el-button type="primary" :loading="saving" @click="save"
        >保存</el-button
      >
    </footer>
    <DeploymentScriptDialog
      v-if="!isZip"
      v-model="scriptDialogVisible"
      v-model:script-mode="form.scriptMode"
      v-model:script-config="form.scriptConfig"
      v-model:script-content="form.startScriptContent"
      :application-type="scriptApplicationType"
      :application-name="scriptApplicationName"
      :service-root="valueOf('serviceRoot')"
      :deploy-directory="valueOf('deployDirectory')"
      :log-path="valueOf('logPath')"
      :environment-id="form.environmentId"
      :start-script="valueOf('startScript')"
      :saved-script="savedScriptContent"
      :can-disable="!editingId"
    />
  </main>
</template>

<style scoped>
.deployment-form-page {
  min-height: calc(100vh - 64px);
  padding: 24px 32px 44px;
}
.form-page-header {
  margin: 0 0 14px;
}
.form-section {
  max-width: 1080px;
  margin: 0 auto 18px;
  padding: 24px 28px;
  border: 1px solid #e5eaf2;
  border-radius: 8px;
  background: #fff;
}
.form-section h2 {
  margin: 0;
  color: #172033;
  font-size: 18px;
}
.form-section > p {
  margin: 7px 0 22px;
  color: #718096;
  font-size: 13px;
}
.form-content {
  max-width: 100%;
}
.form-section .form-content { display: block; }
.form-select {
  width: 100%;
}
.field-hint {
  margin-left: 10px;
  color: #718096;
  font-size: 12px;
}
.script-row {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
}
.script-row :deep(.el-input) {
  flex: 1;
}
.script-config-wrap {
  display: inline-flex;
}
.field-tip {
  margin: 4px 0 0;
  color: #8a94a6;
  font-size: 12px;
  line-height: 1.5;
}
.field-tip.warn {
  color: #d98b00;
}
.health-number-input { width: 136px; }
.form-select :deep(.el-input__inner) { text-align: left; }
.health-number-input :deep(.el-input__inner) { text-align: center; }
.label-with-help { display: inline-flex; align-items: center; justify-content: flex-end; white-space: nowrap; }
.field-help { margin-left: 4px; color: #94a3b8; font-size: 14px; line-height: 1; cursor: help; }
.path-hint { margin: 10px 0 0 118px !important; color: #718096 !important; font-size: 12px !important; line-height: 20px; }
.form-actions {
  display: flex;
  justify-content: flex-end;
  max-width: 1080px;
  margin: 0 auto;
  gap: 12px;
}
@media (max-width: 760px) {
  .deployment-form-page {
    padding: 16px;
  }
  .form-section {
    padding: 20px 16px;
  }
  .form-content :deep(.el-form-item__label) {
    float: none;
    width: auto !important;
    text-align: left;
  }
  .form-content :deep(.el-form-item__content) {
    margin-left: 0 !important;
  }
}
</style>
