<script setup lang="ts">
import { Plus, Refresh } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { fetchDeploymentConfigs, removeDeploymentConfig, updateDeploymentConfigStatus, type DeploymentConfig } from '@/api/deployment'
import { fetchEnvironments, type Environment } from '@/api/environment'
import { useListQuerySync } from '@/composables/useListQuerySync'

/** 发布配置工作台；新增和编辑使用独立页面，避免在弹窗中维护复杂规则。 */
const router = useRouter()
const configs = ref<DeploymentConfig[]>([])
const environments = ref<Environment[]>([])
const counts = ref<Record<number, number>>({})
const allConfigCount = ref(0)
const selectedEnvironmentId = ref<number>()
const loading = ref(false)
const pageNo = ref(1)
const pageSize = ref(10)
useListQuerySync(
  { pageNo, pageSize, environmentId: selectedEnvironmentId },
  { pageNo: 1, pageSize: 10, environmentId: undefined },
)
const total = ref(0)
const currentTitle = computed(() => selectedEnvironmentId.value
  ? `${environments.value.find(item => item.id === selectedEnvironmentId.value)?.environmentName ?? ''}的发布配置`
  : '全部环境的发布配置')

/** 查询当前环境的发布配置。 */
async function loadConfigs(): Promise<void> {
  loading.value = true
  try {
    const result = await fetchDeploymentConfigs(undefined, selectedEnvironmentId.value, undefined, pageNo.value, pageSize.value)
    configs.value = result.records
    total.value = result.total
  } catch {
    ElMessage.error('发布配置加载失败')
  } finally {
    loading.value = false
  }
}

/** 查询所有环境的配置数量，空环境也写入 0。 */
async function loadCounts(): Promise<void> {
  const allResult = await fetchDeploymentConfigs(undefined, undefined, undefined, 1, 1)
  const entries = await Promise.all(environments.value.map(async environment => {
    const result = await fetchDeploymentConfigs(undefined, environment.id, undefined, 1, 1)
    return [environment.id, result.total] as const
  }))
  allConfigCount.value = allResult.total
  counts.value = Object.fromEntries(entries)
}

/** 加载环境字典和环境数量。 */
async function loadBaseData(): Promise<void> {
  try {
    const result = await fetchEnvironments('', 1, 100)
    environments.value = result.records.filter(item => item.status === 1)
    await loadCounts()
  } catch {
    ElMessage.error('环境列表加载失败')
  }
}

/** 切换环境筛选。 */
async function selectEnvironment(environmentId?: number): Promise<void> {
  selectedEnvironmentId.value = environmentId
  pageNo.value = 1
  await loadConfigs()
}

/** 跳转至独立新增页。 */
async function goCreate(): Promise<void> {
  await router.push({ name: 'deployment-config-create' })
}

/** 跳转至独立编辑页。 */
async function goEdit(config: DeploymentConfig): Promise<void> {
  await router.push({ name: 'deployment-config-edit', params: { id: config.id } })
}

/** 将配置关联的实际主机格式化为列表展示文本。 */
function formatHosts(config: DeploymentConfig): string {
  return config.hosts.length
    ? config.hosts.map(host => `${host.hostName}（${host.hostAddress}:${host.sshPort}）`).join('、')
    : '-'
}

/** 切换发布配置状态。 */
async function toggleStatus(config: DeploymentConfig): Promise<void> {
  try {
    await updateDeploymentConfigStatus(config.id, config.status === 1 ? 0 : 1)
    ElMessage.success(config.status === 1 ? '发布配置已停用' : '发布配置已启用')
    await Promise.all([loadConfigs(), loadCounts()])
  } catch {
    ElMessage.error('发布配置状态更新失败')
  }
}

/** 二次确认后删除发布配置。 */
async function remove(config: DeploymentConfig): Promise<void> {
  try {
    await ElMessageBox.confirm(`确认删除发布配置“${config.configName}”吗？`, '删除发布配置', { type: 'warning' })
    await removeDeploymentConfig(config.id)
    ElMessage.success('发布配置已删除')
    await Promise.all([loadConfigs(), loadCounts()])
  } catch {
    // 用户取消或接口失败时保持当前页面状态。
  }
}

onMounted(async () => { await loadBaseData(); await loadConfigs() })
</script>

<template>
  <main class="deployment-workspace">
    <header class="workspace-header"><div><h1>发布配置</h1><p>按应用、环境和主机组维护受控发布规则；保存配置不会执行发布。</p></div><el-button type="primary" :icon="Plus" @click="goCreate">新增配置</el-button></header>
    <section class="workspace-grid">
      <aside class="environment-panel"><header class="panel-title"><strong>环境</strong></header><el-menu :default-active="String(selectedEnvironmentId ?? 'all')" class="environment-list" @select="(key: string) => selectEnvironment(key === 'all' ? undefined : Number(key))"><el-menu-item index="all"><span>全部环境</span><span>{{ allConfigCount }} 项</span></el-menu-item><el-menu-item v-for="environment in environments" :key="environment.id" :index="String(environment.id)"><span>{{ environment.environmentName }}</span><span>{{ counts[environment.id] ?? 0 }} 项</span></el-menu-item></el-menu></aside>
      <section v-loading="loading" class="workspace-panel"><header class="panel-title"><div><strong>{{ currentTitle }}</strong><span class="panel-subtitle">按应用类型维护部署目录、受控脚本及健康检查规则。</span></div><el-button :icon="Refresh" circle plain aria-label="刷新发布配置" @click="loadConfigs" /></header><el-table :data="configs" empty-text="暂无发布配置"><el-table-column prop="configName" label="配置名称" min-width="160" /><el-table-column prop="applicationName" label="应用" min-width="160" /><el-table-column prop="applicationType" label="应用类型" width="110"><template #default="{ row }"><el-tag size="small">{{ row.applicationType }}</el-tag></template></el-table-column><el-table-column prop="environmentName" label="环境" min-width="120" /><el-table-column label="发布主机" min-width="220" show-overflow-tooltip><template #default="{ row }">{{ formatHosts(row) }}</template></el-table-column><el-table-column prop="deploymentTargetSummary" label="部署目标" min-width="210" show-overflow-tooltip /><el-table-column label="状态" width="90"><template #default="{ row }"><el-tag size="small" :type="row.status === 1 ? 'success' : 'info'">{{ row.status === 1 ? '启用' : '停用' }}</el-tag></template></el-table-column><el-table-column label="操作" width="200" fixed="right"><template #default="{ row }"><el-button link type="primary" @click="goEdit(row)">编辑</el-button><el-button link type="primary" @click="toggleStatus(row)">{{ row.status === 1 ? '停用' : '启用' }}</el-button><el-button link type="danger" @click="remove(row)">删除</el-button></template></el-table-column></el-table><div class="pagination"><el-pagination v-model:current-page="pageNo" v-model:page-size="pageSize" :total="total" :page-sizes="[10, 20, 50]" layout="total, sizes, prev, pager, next" @change="loadConfigs" /></div></section>
    </section>
  </main>
</template>

<style scoped>
.deployment-workspace { min-height: calc(100vh - 64px); padding: 32px 36px 44px; }.workspace-header,.panel-title,.pagination { display:flex; align-items:center; justify-content:space-between; gap:20px; }.workspace-header { margin-bottom:24px; }.workspace-header h1 { margin:0; color:#172033; font-size:26px; }.workspace-header p,.panel-subtitle { margin:7px 0 0; color:#718096; font-size:14px; }.workspace-grid { display:grid; grid-template-columns:236px minmax(0,1fr); align-items:start; gap:20px; }.environment-panel,.workspace-panel { overflow:hidden; border:1px solid #e5eaf2; border-radius:8px; background:#fff; }.panel-title { min-height:64px; padding:0 20px; border-bottom:1px solid #e5eaf2; color:#172033; }.panel-title > div { min-width:0; }.panel-title strong { display:block; font-size:16px; }.panel-subtitle { display:block; overflow:hidden; margin-top:4px; text-overflow:ellipsis; white-space:nowrap; font-size:12px; }.environment-list { border-right:0; }.environment-list :deep(.el-menu-item) { display:flex; justify-content:space-between; padding-right:16px; }.environment-list :deep(.el-menu-item span:last-child) { color:#2563eb; font-size:12px; }.workspace-panel :deep(.el-table) { min-height:340px; }.workspace-panel :deep(.el-table__cell) { padding:14px 0; }.workspace-panel :deep(.el-table th.el-table__cell) { padding:12px 0; color:#64748b; font-weight:600; }.pagination { justify-content:flex-end; padding:16px 20px; border-top:1px solid #edf0f5; }@media (max-width:900px) { .deployment-workspace { padding:20px 16px; }.workspace-grid { grid-template-columns:1fr; }.environment-panel { display:none; }.workspace-header { align-items:flex-start; flex-wrap:wrap; }.workspace-header h1 { font-size:22px; } }
</style>
