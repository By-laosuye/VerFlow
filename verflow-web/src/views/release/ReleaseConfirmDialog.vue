<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { Box, Check, Close, Document, InfoFilled, Loading, Monitor, WarningFilled } from '@element-plus/icons-vue'
import { fetchDbScripts } from '@/api/database'
import { fetchCurrentOnlineVersion, fetchReleaseConfigDrift } from '@/api/release'
import type { ReleaseApplication, ReleaseConfigDrift, ReleaseCurrentVersion } from '@/api/release'
import { formatDateTime, formatFileSize, shortVersion } from '@/utils/format'

/**
 * 发布前确认弹窗：把本次发布的应用、环境、版本、发布包、目标主机和未同步脚本集中展示。
 * 新建页的“提交并执行”与列表页的“执行”共用同一套展示，避免两处口径不一致。
 *
 * @author laosuye
 */
const props = withDefaults(defineProps<{
  modelValue: boolean
  record: ReleaseApplication | null
  confirmText?: string
  cancelText?: string
  loading?: boolean
  /** 发布说明是否仍在生成：仅新建页在生成中打开弹窗时传入，用于提示可等待也可直接发布。 */
  noteDrafting?: boolean
  /** 生成已等待秒数，配合上方提示给出真实进度。 */
  draftElapsedSeconds?: number
}>(), {
  confirmText: '开始发布',
  cancelText: '取消',
  loading: false,
  noteDrafting: false,
  draftElapsedSeconds: 0,
})

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  confirm: []
  cancel: []
}>()

/** ZIP 类型应用不支持数据库脚本，不展示该卡片，避免无效的「跳过脚本」提示。 */
const showDatabaseCard = computed(() => props.record?.applicationType !== 'ZIP')

/**
 * 三个说明字段是否至少有一个有内容。
 * 为空时说明卡片仍要展示：发布内容缺失是真实风险，卡片整块消失等于把风险藏起来。
 */
const hasNoteContent = computed(() => Boolean(
  props.record?.content || props.record?.description || props.record?.rollbackDescription,
))

/** 当前线上版本：按应用与环境查询最近一次成功发布，查询失败时保持空值。 */
const currentOnlineVersion = ref<ReleaseCurrentVersion | null>(null)
/** 当前线上版本查询中，避免弹窗打开瞬间闪现占位文案。 */
const checkingVersion = ref(false)
/** 本次实际部署的目标版本：回滚任务取回滚目标版本，常规任务取申请版本号。 */
const targetVersion = computed(() => {
  const record = props.record
  if (!record) return '-'
  return record.taskType === 'ROLLBACK' && record.rollbackFromVersion
    ? record.rollbackFromVersion
    : record.versionNo
})
/** 目标版本与当前线上版本相同，提示为同版本重发。 */
const isSameVersion = computed(() => !!currentOnlineVersion.value?.versionNo
  && currentOnlineVersion.value.versionNo === targetVersion.value)

/** 本次关联库下未同步脚本数量，未关联库时固定为 0。 */
const unsyncedScriptCount = ref(0)
/** 未同步脚本的日期列表，最多展示前 5 条。 */
const unsyncedScriptDates = ref<string[]>([])
/** 脚本状态查询中状态，查询失败时只隐藏提醒，不影响发布。 */
const checkingScripts = ref(false)

/** 申请快照与当前发布配置的差异，为空表示未查到差异或无需比对。 */
const configDrift = ref<ReleaseConfigDrift | null>(null)

// 弹窗打开时按本次发布配置的关联库查询未同步脚本，保证展示的是本次会执行的脚本。
watch(() => props.modelValue, (open) => {
  if (!open || !props.record) return
  // 版本查询与数据库脚本无关，ZIP 应用也要查，必须放在数据库分支的提前返回之前
  currentOnlineVersion.value = null
  checkingVersion.value = true
  fetchCurrentOnlineVersion(props.record.applicationId, props.record.environmentId)
    .then((version) => { currentOnlineVersion.value = version })
    .catch(() => { /* 版本查询失败只显示占位，不影响发布 */ })
    .finally(() => { checkingVersion.value = false })

  // 配置差异只在已保存的申请上比对：新建页的预览数据本身就取自最新配置。
  configDrift.value = null
  if (props.record.id > 0) {
    fetchReleaseConfigDrift(props.record.id)
      .then((drift) => { configDrift.value = drift })
      .catch(() => { /* 差异查询失败不阻断发布 */ })
  }

  unsyncedScriptCount.value = 0
  unsyncedScriptDates.value = []
  if (!showDatabaseCard.value) return
  const databaseConfigId = props.record.databaseConfigId
  if (!databaseConfigId) return
  checkingScripts.value = true
  fetchDbScripts({ databaseConfigId, status: '未同步', pageNo: 1, pageSize: 5 })
    .then((page) => {
      unsyncedScriptCount.value = page.total
      unsyncedScriptDates.value = page.records.map((script) => script.scriptDate)
    })
    .catch(() => { /* 脚本状态查询失败不阻断发布 */ })
    .finally(() => { checkingScripts.value = false })
})

/** 发布包名称：在线打包来源在构建前只有分支快照。 */
function packageName(record: ReleaseApplication): string {
  if (record.packageName) return record.packageName
  return record.packageSourceType === 'ONLINE_BUILD' ? '在线打包（待构建）' : '-'
}

/** 发布包补充说明：来源、大小或在线打包的分支与提交。 */
function packageMeta(record: ReleaseApplication): string {
  if (record.packageSourceType === 'ONLINE_BUILD') {
    const parts: string[] = []
    if (record.branchName) parts.push(`分支 ${record.branchName}`)
    if (record.commitId) parts.push(`提交 ${record.commitId.slice(0, 12)}`)
    return parts.length > 0 ? parts.join(' · ') : record.packageSourceLabel
  }
  if (record.taskType === 'ROLLBACK') {
    return `沿用 ${shortVersion(record.rollbackFromVersion, record.versionNo)} 的包`
  }
  return record.packageSourceLabel
}

/** 取消：保留待执行申请或回到列表，由调用方决定后续动作。 */
function cancel(): void {
  emit('update:modelValue', false)
  emit('cancel')
}

/** 确认：关闭弹窗并把执行动作交回调用方。 */
function confirm(): void {
  emit('update:modelValue', false)
  emit('confirm')
}
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    width="780px"
    top="6vh"
    class="release-confirm-dialog"
    :close-on-click-modal="false"
    :close-on-press-escape="!loading"
    :show-close="false"
    destroy-on-close
    @update:model-value="cancel"
  >
    <template #header>
      <div v-if="record" class="rc-hero">
        <div class="rc-hero-icon"><el-icon><Box /></el-icon></div>
        <div class="rc-hero-main">
          <div class="rc-hero-title">{{ record.applicationName }} · {{ record.environmentName }}</div>
          <div class="rc-hero-sub">
            版本 {{ record.versionNo }}
            <span class="rc-dot">·</span>
            {{ record.applicationType }}
            <span class="rc-dot">·</span>
            {{ record.taskType === 'ROLLBACK' ? '回滚发布' : '常规发布' }}
          </div>
        </div>
        <el-tag size="small" type="warning" effect="light">发布前确认</el-tag>
        <button
          type="button"
          class="rc-close"
          aria-label="关闭弹窗"
          title="关闭"
          :disabled="loading"
          @click="cancel"
        >
          <el-icon><Close /></el-icon>
        </button>
      </div>
    </template>

      <div v-if="record" class="rc-body">
        <!-- 生成中点执行：说明仍可能在提交前回填，提示用户可以等也可以直接发布 -->
        <div v-if="noteDrafting" class="rc-drafting">
          <el-icon class="is-loading"><Loading /></el-icon>
          <span>发布说明仍在生成（已等待 {{ draftElapsedSeconds }} 秒），可直接发布，也可返回补充后再说。</span>
        </div>
        <!-- 申请快照固化后配置又被改动时给出提示,避免用户误以为新配置已生效 -->
        <section v-if="configDrift && configDrift.items.length > 0" class="rc-drift">
          <div class="rc-drift-title">
            <el-icon><WarningFilled /></el-icon>
            <strong>发布配置在提交后已修改</strong>
          </div>
          <div class="rc-drift-hint">
            本次仍按提交时的快照执行，配置改动不会生效；如需按新配置发布，请删除该申请后重新提交。
          </div>
          <ul class="rc-drift-list">
            <li v-for="item in configDrift.items" :key="item.label">
              <span class="rc-drift-label">{{ item.label }}</span>
              <span class="rc-drift-value">{{ item.snapshotValue || '未设置' }}</span>
              <span class="rc-drift-arrow">→</span>
              <span class="rc-drift-value rc-drift-current">{{ item.currentValue || '未设置' }}</span>
            </li>
          </ul>
        </section>

        <section class="rc-card">
          <div class="rc-card-title"><el-icon><Document /></el-icon>发布概要</div>
          <div class="rc-kv-grid">
            <div class="rc-kv"><span>应用</span><strong>{{ record.applicationName }}</strong></div>
            <div class="rc-kv"><span>环境</span><strong>{{ record.environmentName }}</strong></div>
            <div class="rc-kv"><span>发布配置</span><strong>{{ record.deploymentConfigName || '-' }}</strong></div>
            <div class="rc-kv"><span>版本号</span><strong class="rc-mono">{{ record.versionNo }}</strong></div>
            <div class="rc-kv rc-kv-wide">
              <span>版本变更</span>
              <strong class="rc-version-flow">
                <template v-if="checkingVersion">检查中…</template>
                <template v-else>
                  <el-tag
                    size="small"
                    :type="currentOnlineVersion?.versionNo ? 'success' : 'info'"
                    effect="light"
                    class="rc-version-tag"
                  >{{ currentOnlineVersion?.versionNo || '暂无成功发布' }}</el-tag>
                  <span class="rc-arrow">→</span>
                  <el-tag size="small" type="primary" effect="light" class="rc-version-tag">{{ targetVersion }}</el-tag>
                  <el-tag v-if="isSameVersion" size="small" type="warning" effect="plain">同版本重发</el-tag>
                </template>
              </strong>
            </div>
            <div class="rc-kv"><span>操作人</span><strong>{{ record.operatorName || '-' }}</strong></div>
            <div class="rc-kv"><span>创建时间</span><strong>{{ formatDateTime(record.createTime) }}</strong></div>
          </div>
        </section>

        <section class="rc-card">
          <div class="rc-card-title"><el-icon><Box /></el-icon>发布包</div>
          <div class="rc-package-head">
            <span class="rc-package-name">{{ packageName(record) }}</span>
            <el-tag size="small" effect="plain">{{ record.packageSourceLabel }}</el-tag>
            <el-tag size="small" effect="plain" type="info">{{ formatFileSize(record.packageSize) }}</el-tag>
          </div>
          <div class="rc-kv-grid">
            <!-- Git 信息只有在线打包来源才存在，上传包/产物/历史包不应显示空分支与提交。 -->
            <template v-if="record.packageSourceType === 'ONLINE_BUILD'">
              <div class="rc-kv"><span>分支</span><strong>{{ record.branchName || '-' }}</strong></div>
              <div class="rc-kv"><span>提交</span><strong class="rc-mono">{{ record.commitId ? record.commitId.slice(0, 12) : '-' }}</strong></div>
              <div class="rc-kv rc-kv-wide"><span>提交说明</span><strong>{{ record.commitMessage || '-' }}</strong></div>
            </template>
            <div v-else class="rc-kv rc-kv-wide"><span>来源</span><strong>{{ packageMeta(record) }}</strong></div>
            <div class="rc-kv rc-kv-wide"><span>SHA256</span><strong class="rc-mono" :title="record.packageSha256 || ''">{{ record.packageSha256 || '-' }}</strong></div>
          </div>
        </section>

        <div class="rc-two-col" :class="{ 'rc-two-col-single': !showDatabaseCard }">
          <section class="rc-card">
            <div class="rc-card-title"><el-icon><Monitor /></el-icon>目标主机 <span class="rc-count">{{ record.hosts.length }}</span></div>
            <div v-if="record.hosts.length === 0" class="rc-empty">未选择主机</div>
            <div v-for="host in record.hosts" :key="host.hostId" class="rc-host">
              <span class="rc-host-name">{{ host.hostName }}</span>
              <span class="rc-host-address">{{ host.hostAddress }}:{{ host.sshPort }}</span>
            </div>
          </section>

          <section v-if="showDatabaseCard" class="rc-card">
            <div class="rc-card-title"><el-icon><WarningFilled /></el-icon>数据库脚本</div>
            <div v-if="!record.databaseConfigId" class="rc-ok">
              <el-icon><Check /></el-icon> 本次发布未关联数据库，跳过脚本步骤
            </div>
            <template v-else>
              <div class="rc-db-name">{{ record.databaseConfigName || `配置 ID ${record.databaseConfigId}` }}</div>
              <div v-if="checkingScripts" class="rc-checking">正在检查脚本状态…</div>
              <div v-else-if="unsyncedScriptCount > 0" class="rc-warning">
                <strong>将先执行 {{ unsyncedScriptCount }} 条未同步脚本</strong>
                <span v-if="unsyncedScriptDates.length">脚本日期：{{ unsyncedScriptDates.join('、') }}</span>
                <span>脚本失败不会阻断主机部署，可在数据库脚本菜单修改后重新执行。</span>
              </div>
              <div v-else class="rc-ok"><el-icon><Check /></el-icon> 当前无未同步脚本</div>
            </template>
          </section>
        </div>

        <section class="rc-card">
          <div class="rc-card-title"><el-icon><Document /></el-icon>发布说明</div>
          <template v-if="hasNoteContent">
            <div v-if="record.content" class="rc-note"><span>发布内容</span><p>{{ record.content }}</p></div>
            <div v-if="record.description" class="rc-note"><span>发布说明</span><p>{{ record.description }}</p></div>
            <div v-if="record.rollbackDescription" class="rc-note"><span>回滚说明</span><p>{{ record.rollbackDescription }}</p></div>
          </template>
          <!-- 说明为空不静默：卡片必须留住，让用户在执行前看到这次没有任何变更记录 -->
          <p v-else class="rc-note-empty">
            本次未填写发布内容，后续追溯将缺少变更说明；不需要的话可以直接发布。
          </p>
        </section>

        <div class="rc-notice">
          <el-icon><InfoFilled /></el-icon>
          <template v-if="showDatabaseCard">
            发布过程不会自动回滚。在线打包来源会先执行构建；关联数据库时先执行未同步脚本，脚本失败仍会继续部署主机。
          </template>
          <template v-else>
            发布过程不会自动回滚。在线打包来源会先执行构建；ZIP 应用仅向目标主机替换静态资源，不涉及数据库变更。
          </template>
        </div>
      </div>

      <template #footer>
        <div class="rc-footer">
          <el-button @click="cancel">{{ cancelText }}</el-button>
          <el-button type="primary" :loading="loading" @click="confirm">{{ confirmText }}</el-button>
        </div>
      </template>
  </el-dialog>
</template>

<style scoped>
.rc-hero { display: flex; align-items: center; gap: 12px; padding: 4px 0 2px; }
.rc-hero-icon { display: flex; align-items: center; justify-content: center; width: 40px; height: 40px; border-radius: 10px; background: #eff6ff; color: #2563eb; font-size: 20px; flex-shrink: 0; }
.rc-hero-main { flex: 1; min-width: 0; }
.rc-hero-title { font-size: 17px; font-weight: 600; color: #172033; }
.rc-hero-sub { margin-top: 4px; font-size: 12px; color: #718096; }
.rc-dot { margin: 0 6px; color: #cbd5e1; }
.rc-close { display: inline-flex; align-items: center; justify-content: center; width: 28px; height: 28px; margin-left: 6px; padding: 0; border: none; border-radius: 6px; background: transparent; color: #94a3b8; font-size: 16px; cursor: pointer; transition: background .15s, color .15s; }
.rc-close:hover { background: #f1f5f9; color: #334155; }
.rc-close:disabled { cursor: not-allowed; opacity: .45; }
.rc-body { display: grid; gap: 12px; }
.rc-drift { padding: 10px 14px; border: 1px solid #fcd34d; border-radius: 10px; background: #fffbeb; }
.rc-drift-title { display: flex; align-items: center; gap: 6px; font-size: 13px; color: #b45309; }
.rc-drift-title .el-icon { font-size: 14px; }
.rc-drift-hint { margin-top: 6px; font-size: 12px; color: #b45309; line-height: 1.6; }
/* 生成中提示：中性蓝，与「配置已修改」的黄色警示区分开 */
.rc-drafting { display: flex; align-items: flex-start; gap: 6px; padding: 10px 14px; border: 1px solid #bfdbfe; border-radius: 10px; background: #eff6ff; font-size: 12px; color: #1d4ed8; line-height: 1.6; }
.rc-drafting .el-icon { margin-top: 2px; flex-shrink: 0; font-size: 13px; }
.rc-note-empty { margin: 0; color: #b45309; font-size: 12px; line-height: 1.6; }
.rc-drift-list { display: grid; gap: 4px; margin: 8px 0 0; padding: 0; list-style: none; }
.rc-drift-list li { display: flex; align-items: center; flex-wrap: wrap; gap: 6px; font-size: 12px; }
.rc-drift-label { min-width: 72px; color: #92400e; }
.rc-drift-value { color: #78350f; overflow-wrap: anywhere; }
.rc-drift-current { font-weight: 600; }
.rc-drift-arrow { color: #d97706; }
.rc-card { padding: 14px 16px; border: 1px solid #e8edf5; border-radius: 10px; background: #fbfcfe; }
.rc-card-title { display: flex; align-items: center; gap: 6px; margin-bottom: 12px; font-size: 13px; font-weight: 600; color: #334155; }
.rc-card-title .el-icon { color: #64748b; font-size: 14px; }
.rc-count { padding: 0 6px; border-radius: 8px; background: #eef2ff; color: #4f46e5; font-size: 11px; }
.rc-kv-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 12px 16px; }
.rc-kv { display: grid; gap: 3px; min-width: 0; }
.rc-kv > span { font-size: 11px; color: #94a3b8; }
.rc-kv > strong { font-size: 13px; font-weight: 500; color: #172033; overflow-wrap: anywhere; }
.rc-kv-wide { grid-column: span 3; }
.rc-version-flow { display: flex; align-items: center; flex-wrap: wrap; gap: 6px; }
.rc-version-tag { font-family: Consolas, Monaco, monospace; font-size: 12px; }
.rc-arrow { color: #94a3b8; }
.rc-mono { font-family: Consolas, Monaco, monospace; font-size: 12px !important; }
.rc-package-head { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; margin-bottom: 12px; }
.rc-package-name { font-size: 14px; font-weight: 600; color: #172033; overflow-wrap: anywhere; }
.rc-two-col { display: grid; grid-template-columns: 1fr 1fr; gap: 12px; }
.rc-two-col-single { grid-template-columns: 1fr; }
.rc-host { display: flex; justify-content: space-between; gap: 10px; padding: 5px 0; font-size: 12px; border-bottom: 1px dashed #edf0f5; }
.rc-host:last-child { border-bottom: none; }
.rc-host-name { color: #172033; }
.rc-host-address { color: #64748b; font-family: Consolas, Monaco, monospace; }
.rc-empty, .rc-checking { font-size: 12px; color: #94a3b8; }
.rc-warning { display: grid; gap: 4px; padding: 8px 10px; border-radius: 6px; background: #fffbeb; color: #b45309; font-size: 12px; line-height: 1.5; }
.rc-ok { display: flex; align-items: center; gap: 4px; font-size: 12px; color: #15803d; line-height: 1.6; }
.rc-db-name { margin-bottom: 6px; font-size: 12px; font-weight: 500; color: #334155; overflow-wrap: anywhere; }
.rc-note { display: grid; gap: 4px; margin-bottom: 10px; }
.rc-note:last-child { margin-bottom: 0; }
.rc-note > span { font-size: 11px; color: #94a3b8; }
.rc-note > p { margin: 0; font-size: 12px; color: #334155; line-height: 1.6; white-space: pre-wrap; overflow-wrap: anywhere; }
.rc-notice { display: flex; align-items: flex-start; gap: 6px; padding: 2px 4px; font-size: 12px; color: #94a3b8; line-height: 1.6; }
.rc-notice .el-icon { margin-top: 3px; flex-shrink: 0; }
.rc-footer { display: flex; justify-content: flex-end; gap: 10px; }
@media (max-width: 760px) {
  .rc-kv-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .rc-kv-wide { grid-column: span 2; }
  .rc-two-col { grid-template-columns: 1fr; }
}
</style>

<style>
.release-confirm-dialog { border-radius: 14px; }
.release-confirm-dialog .el-dialog__header { padding: 20px 22px 14px; margin: 0; border-bottom: 1px solid #edf0f5; }
.release-confirm-dialog .el-dialog__body { padding: 18px 22px 6px; max-height: 62vh; overflow-y: auto; }
.release-confirm-dialog .el-dialog__footer { padding: 14px 22px 18px; border-top: 1px solid #edf0f5; }
</style>
