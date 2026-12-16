<script setup lang="ts">
import { Connection, Delete, EditPen, FolderAdd, Monitor, Refresh } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import AppDialog from '@/components/AppDialog.vue'
import {
  createHost,
  createHostGroup,
  fetchHostGroups,
  fetchHosts,
  removeHost,
  removeHostGroup,
  testHostConnection,
  testHostConnectionDraft,
  updateHost,
  updateHostGroup,
  type Host,
  type HostGroup,
  type HostGroupPayload,
  type HostPayload,
} from '@/api/host'
import { useListQuerySync } from '@/composables/useListQuerySync'

/**
 * 主机管理页面：左侧维护主机分组，右侧维护当前分组下的主机。
 * 密码与私钥只在提交时发送，编辑时不会从服务端回填到表单。
 *
 * @author laosuye
 */
const groups = ref<HostGroup[]>([])
const selectedGroupId = ref<number>()
const hosts = ref<Host[]>([])
const total = ref(0)
const pageNo = ref(1)
const pageSize = ref(10)
useListQuerySync({ pageNo, pageSize }, { pageNo: 1, pageSize: 10 })
const loadingGroups = ref(false)
const loadingHosts = ref(false)
const groupDialogVisible = ref(false)
const hostDialogVisible = ref(false)
const groupSubmitting = ref(false)
const hostSubmitting = ref(false)
const testingHostId = ref<number>()
const testingDraft = ref(false)
const editingGroup = ref<HostGroup>()
const editingHost = ref<Host>()
const groupFormRef = ref<FormInstance>()
const hostFormRef = ref<FormInstance>()

const groupForm = reactive<HostGroupPayload>({
  groupName: '',
  description: '',
})

const hostForm = reactive<HostPayload>({
  hostName: '',
  hostGroupId: 0,
  hostAddress: '',
  sshPort: 22,
  loginUser: '',
  loginType: 'PASSWORD',
  loginSecret: '',
  tempDirectory: '/tmp',
  remark: '',
  status: 1,
})

const groupRules: FormRules = {
  groupName: [{ required: true, message: '请输入分组名称', trigger: 'blur' }],
}

const hostRules: FormRules = {
  hostName: [{ required: true, message: '请输入主机名称', trigger: 'blur' }],
  hostGroupId: [{ required: true, message: '请选择所属分组', trigger: 'change' }],
  hostAddress: [{ required: true, message: '请输入主机 IP', trigger: 'blur' }],
  sshPort: [{ required: true, message: '请输入 SSH 端口', trigger: 'change' }],
  loginUser: [{ required: true, message: '请输入 SSH 用户', trigger: 'blur' }],
  loginType: [{ required: true, message: '请选择登录方式', trigger: 'change' }],
  tempDirectory: [{ required: true, message: '请输入临时目录', trigger: 'blur' }],
}

const selectedGroup = computed(() => groups.value.find((group) => group.id === selectedGroupId.value))
const hostDialogTitle = computed(() => (editingHost.value ? '编辑主机' : '新增主机'))
const secretLabel = computed(() => (hostForm.loginType === 'PASSWORD' ? '密码' : '私钥'))

/** 加载左侧分组；首次加载时优先选中默认分组。 */
async function loadGroups(): Promise<void> {
  loadingGroups.value = true
  try {
    groups.value = await fetchHostGroups()
    const selectedExists = groups.value.some((group) => group.id === selectedGroupId.value)
    if (!selectedExists) {
      selectedGroupId.value = groups.value.find((group) => group.defaultGroup)?.id ?? groups.value[0]?.id
    }
    await loadHosts()
  } catch {
    ElMessage.error('主机分组加载失败')
  } finally {
    loadingGroups.value = false
  }
}

/** 加载当前选中分组下的主机列表。 */
async function loadHosts(): Promise<void> {
  if (!selectedGroupId.value) {
    hosts.value = []
    total.value = 0
    return
  }
  loadingHosts.value = true
  try {
    const page = await fetchHosts(selectedGroupId.value, pageNo.value, pageSize.value)
    hosts.value = page.records
    total.value = page.total
  } catch {
    ElMessage.error('主机列表加载失败')
  } finally {
    loadingHosts.value = false
  }
}

/** 切换左侧分组后从第一页加载对应主机。 */
async function selectGroup(id: number): Promise<void> {
  if (selectedGroupId.value === id) {
    return
  }
  selectedGroupId.value = id
  pageNo.value = 1
  await loadHosts()
}

/** 打开新增或编辑分组表单。 */
function openGroupDialog(group?: HostGroup): void {
  editingGroup.value = group
  groupForm.groupName = group?.groupName ?? ''
  groupForm.description = group?.description ?? ''
  groupDialogVisible.value = true
}

/** 提交分组新增或编辑。 */
async function submitGroup(): Promise<void> {
  const valid = await groupFormRef.value?.validate().catch(() => false)
  if (!valid) {
    return
  }
  groupSubmitting.value = true
  try {
    if (editingGroup.value) {
      await updateHostGroup(editingGroup.value.id, groupForm)
      ElMessage.success('分组已更新')
    } else {
      const created = await createHostGroup(groupForm)
      selectedGroupId.value = created.id
      pageNo.value = 1
      ElMessage.success('分组已创建')
    }
    groupDialogVisible.value = false
    await loadGroups()
  } catch {
    ElMessage.error('分组保存失败')
  } finally {
    groupSubmitting.value = false
  }
}

/** 二次确认后删除空分组。 */
async function deleteGroup(group: HostGroup): Promise<void> {
  try {
    await ElMessageBox.confirm(`确认删除分组“${group.groupName}”吗？`, '删除分组', { type: 'warning' })
    await removeHostGroup(group.id)
    ElMessage.success('分组已删除')
    await loadGroups()
  } catch {
    // 用户取消和接口失败均不改变当前页面状态。
  }
}

/** 打开新增或编辑主机表单，不回填任何敏感登录内容。 */
function openHostDialog(host?: Host): void {
  editingHost.value = host
  hostForm.hostName = host?.hostName ?? ''
  hostForm.hostGroupId = host?.hostGroupId ?? selectedGroupId.value ?? 0
  hostForm.hostAddress = host?.hostAddress ?? ''
  hostForm.sshPort = host?.sshPort ?? 22
  hostForm.loginUser = host?.loginUser ?? ''
  hostForm.loginType = host?.loginType ?? 'PASSWORD'
  hostForm.loginSecret = ''
  hostForm.tempDirectory = host?.tempDirectory ?? '/tmp'
  hostForm.remark = host?.remark ?? ''
  hostForm.status = host?.status ?? 1
  hostDialogVisible.value = true
}

/** 登录方式切换时清空可能属于另一种方式的敏感内容。 */
function handleLoginTypeChange(): void {
  hostForm.loginSecret = ''
}

/** 提交主机新增或编辑。 */
async function submitHost(): Promise<void> {
  const valid = await hostFormRef.value?.validate().catch(() => false)
  if (!valid) {
    return
  }
  if (!editingHost.value && !hostForm.loginSecret) {
    ElMessage.warning(`请输入${secretLabel.value}`)
    return
  }
  hostSubmitting.value = true
  try {
    if (editingHost.value) {
      await updateHost(editingHost.value.id, hostForm)
      ElMessage.success('主机已更新')
    } else {
      await createHost(hostForm)
      ElMessage.success('主机已创建')
    }
    hostDialogVisible.value = false
    await Promise.all([loadGroups(), loadHosts()])
  } catch {
    ElMessage.error('主机保存失败')
  } finally {
    hostSubmitting.value = false
  }
}

/** 使用当前弹窗填写的内容测试 SSH 连通性，不创建或修改主机记录。 */
async function testDraftConnection(): Promise<void> {
  const valid = await hostFormRef.value?.validate().catch(() => false)
  if (!valid) {
    return
  }
  if (!hostForm.loginSecret) {
    ElMessage.warning(`测试当前配置请输入${secretLabel.value}`)
    return
  }
  testingDraft.value = true
  try {
    const result = await testHostConnectionDraft(hostForm)
    if (result.success) {
      ElMessage.success(result.message)
    } else {
      ElMessage.error(result.message)
    }
  } catch {
    ElMessage.error('SSH连接测试失败')
  } finally {
    testingDraft.value = false
  }
}

/** 二次确认后删除主机。 */
async function deleteHost(host: Host): Promise<void> {
  try {
    await ElMessageBox.confirm(`确认删除主机“${host.hostName}”吗？`, '删除主机', { type: 'warning' })
    await removeHost(host.id)
    ElMessage.success('主机已删除')
    if (hosts.value.length === 1 && pageNo.value > 1) {
      pageNo.value -= 1
    }
    await Promise.all([loadGroups(), loadHosts()])
  } catch {
    // 用户取消和接口失败均不改变当前页面状态。
  }
}

/** 对已保存的主机配置执行 SSH 连通性测试。 */
async function testConnection(host: Host): Promise<void> {
  testingHostId.value = host.id
  try {
    const result = await testHostConnection(host.id)
    if (result.success) {
      ElMessage.success(result.message)
    } else {
      ElMessage.error(result.message)
    }
  } catch {
    ElMessage.error('SSH连接测试失败')
  } finally {
    testingHostId.value = undefined
  }
}

onMounted(loadGroups)
</script>

<template>
  <main class="host-page">
    <header class="host-page__header">
      <div>
        <h1>主机管理</h1>
        <p>按分组维护可连接的目标主机</p>
      </div>
    </header>

    <section class="host-workspace">
      <aside class="group-panel" :aria-busy="loadingGroups">
        <div class="panel-title-row">
          <h2>主机分组</h2>
          <el-tooltip content="新增分组" placement="top">
            <el-button :icon="FolderAdd" circle plain aria-label="新增分组" @click="openGroupDialog()" />
          </el-tooltip>
        </div>
        <div v-if="groups.length" class="group-list">
          <button
            v-for="group in groups"
            :key="group.id"
            class="group-item"
            :class="{ 'is-active': group.id === selectedGroupId }"
            type="button"
            @click="selectGroup(group.id)"
          >
            <span class="group-item__name">{{ group.groupName }}</span>
            <span class="group-item__count">{{ group.hostCount }}</span>
            <span class="group-item__tools" @click.stop>
              <el-tooltip content="编辑分组" placement="top">
                <el-button :icon="EditPen" link aria-label="编辑分组" @click="openGroupDialog(group)" />
              </el-tooltip>
              <el-tooltip v-if="!group.defaultGroup" content="删除分组" placement="top">
                <el-button :icon="Delete" link type="danger" aria-label="删除分组" @click="deleteGroup(group)" />
              </el-tooltip>
            </span>
          </button>
        </div>
        <el-empty v-else description="暂无分组" :image-size="68" />
      </aside>

      <section class="host-panel">
        <div class="panel-title-row">
          <div>
            <h2>{{ selectedGroup?.groupName ?? '请选择主机分组' }} 的主机</h2>
            <p v-if="selectedGroup?.description">{{ selectedGroup.description }}</p>
          </div>
          <div class="panel-actions">
            <el-tooltip content="刷新主机列表" placement="top">
              <el-button :icon="Refresh" circle plain aria-label="刷新主机列表" @click="loadHosts" />
            </el-tooltip>
            <el-button :icon="Monitor" type="primary" :disabled="!selectedGroupId" @click="openHostDialog()">
              新增主机
            </el-button>
          </div>
        </div>

        <el-table v-loading="loadingHosts" :data="hosts" class="host-table" empty-text="当前分组暂无主机">
          <el-table-column prop="hostName" label="名称" min-width="160" />
          <el-table-column prop="hostAddress" label="主机 IP" min-width="160" />
          <el-table-column prop="sshPort" label="SSH 端口" width="105" />
          <el-table-column prop="loginUser" label="SSH 用户" min-width="125" />
          <el-table-column label="登录方式" width="115">
            <template #default="{ row }">
              {{ row.loginType === 'PASSWORD' ? '密码登录' : '私钥登录' }}
            </template>
          </el-table-column>
          <el-table-column label="状态" width="90">
            <template #default="{ row }">
              <el-tag :type="row.status === 1 ? 'success' : 'info'" size="small">
                {{ row.status === 1 ? '启用' : '禁用' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="190" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" :loading="testingHostId === row.id" @click="testConnection(row)">
                测试连接
              </el-button>
              <el-button link type="primary" @click="openHostDialog(row)">编辑</el-button>
              <el-button link type="danger" @click="deleteHost(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>

        <div class="host-pagination">
          <el-pagination
            v-model:current-page="pageNo"
            v-model:page-size="pageSize"
            :total="total"
            :page-sizes="[10, 20, 50]"
            layout="total, sizes, prev, pager, next"
            @change="loadHosts"
          />
        </div>
      </section>
    </section>

    <AppDialog
      v-model="groupDialogVisible"
      :title="editingGroup ? '编辑分组' : '新增分组'"
      :subtitle="editingGroup ? '调整分组信息，用于对主机归类管理' : '创建主机分组，便于归类与筛选'"
      :icon="FolderAdd"
      width="440px"
      form-layout="side"
    >
      <el-form ref="groupFormRef" :model="groupForm" :rules="groupRules" label-position="top">
        <el-form-item label="分组名称" prop="groupName">
          <el-input v-model="groupForm.groupName" maxlength="64" show-word-limit />
        </el-form-item>
        <el-form-item label="分组说明" prop="description">
          <el-input v-model="groupForm.description" type="textarea" :rows="3" maxlength="255" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="groupDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="groupSubmitting" @click="submitGroup">保存</el-button>
      </template>
    </AppDialog>

    <AppDialog
      v-model="hostDialogVisible"
      :title="hostDialogTitle"
      :subtitle="editingHost ? '调整主机连接参数，保存后可测试连通性' : '登记目标主机连接参数，保存后可测试连通性'"
      :icon="Monitor"
      width="660px"
      form-layout="side"
      :notice="editingHost?.secretConfigured ? '密码/私钥留空表示保留已保存内容，不会回显' : ''"
    >
      <el-form ref="hostFormRef" :model="hostForm" :rules="hostRules" label-position="top" autocomplete="off">
        <el-form-item label="主机名称" prop="hostName">
          <el-input v-model="hostForm.hostName" maxlength="64" />
        </el-form-item>
        <el-form-item label="所属分组" prop="hostGroupId">
          <el-select v-model="hostForm.hostGroupId" class="form-full-width">
            <el-option v-for="group in groups" :key="group.id" :label="group.groupName" :value="group.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="主机 IP" prop="hostAddress">
          <el-input v-model="hostForm.hostAddress" placeholder="例如：192.168.20.23" maxlength="255" />
        </el-form-item>
        <el-form-item label="SSH 端口" prop="sshPort">
          <el-input-number v-model="hostForm.sshPort" :min="1" :max="65535" controls-position="right" />
        </el-form-item>
        <el-form-item label="SSH 用户" prop="loginUser">
          <el-input v-model="hostForm.loginUser" maxlength="64" autocomplete="off" />
        </el-form-item>
        <el-form-item label="登录方式" prop="loginType">
          <el-radio-group v-model="hostForm.loginType" @change="handleLoginTypeChange">
            <el-radio-button value="PASSWORD">密码登录</el-radio-button>
            <el-radio-button value="PRIVATE_KEY">私钥登录</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item :label="secretLabel" prop="loginSecret">
          <el-input
            v-if="hostForm.loginType === 'PASSWORD'"
            v-model="hostForm.loginSecret"
            type="password"
            show-password
            name="verflow-host-ssh-password"
            autocomplete="new-password"
            data-lpignore="true"
            data-1p-ignore="true"
            :placeholder="editingHost?.secretConfigured ? '留空则保留原密码' : '请输入密码'"
          />
          <el-input
            v-else
            v-model="hostForm.loginSecret"
            type="textarea"
            :rows="5"
            name="verflow-host-ssh-private-key"
            autocomplete="off"
            data-lpignore="true"
            data-1p-ignore="true"
            :placeholder="editingHost?.secretConfigured ? '留空则保留原私钥' : '请输入私钥内容'"
          />
        </el-form-item>
        <el-form-item label="临时目录" prop="tempDirectory">
          <el-input v-model="hostForm.tempDirectory" maxlength="512" />
        </el-form-item>
        <el-form-item label="备注" prop="remark">
          <el-input v-model="hostForm.remark" type="textarea" :rows="3" maxlength="500" show-word-limit />
        </el-form-item>
        <el-form-item label="状态" prop="status">
          <el-switch v-model="hostForm.status" :active-value="1" :inactive-value="0" active-text="启用" inactive-text="禁用" />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="host-dialog-footer">
          <el-button :icon="Connection" :loading="testingDraft" @click="testDraftConnection">测试连接</el-button>
          <div class="host-dialog-footer__actions">
            <el-button @click="hostDialogVisible = false">取消</el-button>
            <el-button type="primary" :loading="hostSubmitting" @click="submitHost">保存</el-button>
          </div>
        </div>
      </template>
    </AppDialog>
  </main>
</template>

<style scoped>
.host-page {
  min-height: calc(100vh - 64px);
  padding: 28px 32px 32px;
}

.host-page__header,
.panel-title-row,
.panel-actions,
.group-item,
.group-item__tools {
  display: flex;
  align-items: center;
}

.host-page__header,
.panel-title-row {
  justify-content: space-between;
}

.host-page__header {
  margin-bottom: 22px;
}

.host-page__header p,
.host-panel p {
  margin: 0;
  color: #718096;
  font-size: 14px;
}

.host-page h1,
.host-page h2 {
  margin: 0;
  color: #172033;
}

.host-page h1 {
  font-size: 26px;
}

.host-page h2 {
  font-size: 17px;
}

.host-page__header > div > p:last-child {
  margin-top: 7px;
}

.host-workspace {
  display: grid;
  grid-template-columns: minmax(220px, 280px) minmax(0, 1fr);
  min-height: 560px;
  overflow: hidden;
  border: 1px solid #e5eaf2;
  border-radius: 8px;
  background: #ffffff;
}

.group-panel,
.host-panel {
  padding: 18px;
}

.group-panel {
  border-right: 1px solid #e5eaf2;
  background: #fafcff;
}

.panel-title-row {
  gap: 12px;
  min-height: 34px;
  margin-bottom: 16px;
}

.panel-actions {
  gap: 8px;
}

.group-list {
  display: grid;
  gap: 6px;
}

.group-item {
  width: 100%;
  min-height: 42px;
  gap: 8px;
  padding: 8px 7px 8px 11px;
  border: 1px solid transparent;
  border-radius: 6px;
  background: transparent;
  color: #334155;
  text-align: left;
  cursor: pointer;
}

.group-item:hover,
.group-item.is-active {
  border-color: #cfe0ff;
  background: #eef5ff;
  color: #2563eb;
}

.group-item__name {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.group-item__count {
  margin-left: auto;
  color: #94a3b8;
  font-size: 12px;
}

.group-item__tools {
  gap: 2px;
}

.host-panel {
  min-width: 0;
}

.host-table {
  width: 100%;
}

.host-pagination {
  display: flex;
  justify-content: flex-end;
  padding-top: 18px;
}

.form-full-width {
  width: 100%;
}

.host-dialog-footer,
.host-dialog-footer__actions {
  display: flex;
  align-items: center;
}

.host-dialog-footer {
  justify-content: space-between;
}

.host-dialog-footer__actions {
  gap: 12px;
}

@media (max-width: 760px) {
  .host-page {
    padding: 20px 16px;
  }

  .host-workspace {
    grid-template-columns: 1fr;
  }

  .group-panel {
    border-right: 0;
    border-bottom: 1px solid #e5eaf2;
  }

  .group-list {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .host-page__header {
    align-items: flex-start;
  }
}
</style>
