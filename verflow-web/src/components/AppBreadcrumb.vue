<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { useBreadcrumbStore } from '@/stores/breadcrumb'
import { buildBreadcrumbItems, getBreadcrumbLabelKey } from '@/utils/breadcrumb'
import type { BreadcrumbItem, BreadcrumbMeta } from '@/types/breadcrumb'

/** 统一面包屑组件：按路由配置生成层级，末级展示业务实体的真实名称。 */
const route = useRoute()
const router = useRouter()
const breadcrumbStore = useBreadcrumbStore()
const authStore = useAuthStore()

// 刷新后从会话存储恢复动态标签、来源记录与滚动位置。
breadcrumbStore.hydrate()

/** 角色权限尚未上线，预留白名单校验；无配置时默认放行。 */
function canVisit(meta?: BreadcrumbMeta): boolean {
  if (!meta?.roles?.length) {
    return true
  }
  const roles = (authStore as unknown as { roles?: string[] }).roles ?? []
  return meta.roles.some((role) => roles.includes(role))
}

const items = computed<BreadcrumbItem[]>(() => {
  const meta = route.meta.breadcrumb
  if (!meta || !canVisit(meta)) {
    return []
  }
  const labelKey = getBreadcrumbLabelKey(route)
  const label = (labelKey && breadcrumbStore.getLabel(labelKey)) || meta.fallbackTitle || meta.title
  const source = labelKey ? breadcrumbStore.getSource(labelKey, meta.parent) : undefined
  return buildBreadcrumbItems(route, router, meta, label, source?.query)
})

/** 点击父级节点时跳转，末级节点不响应点击。 */
function handleClick(item: BreadcrumbItem): void {
  if (!item.clickable || !item.to) {
    return
  }
  void router.push(item.to)
}
</script>

<template>
  <el-breadcrumb v-if="items.length" separator="/" class="app-breadcrumb">
    <el-breadcrumb-item v-for="(item, index) in items" :key="`${item.title}-${index}`">
      <button v-if="item.clickable" type="button" class="app-breadcrumb__link" @click="handleClick(item)">
        {{ item.title }}
      </button>
      <span v-else>{{ item.title }}</span>
    </el-breadcrumb-item>
  </el-breadcrumb>
</template>

<style scoped>
.app-breadcrumb {
  display: flex;
  align-items: center;
  min-width: 0;
  font-size: 14px;
}

.app-breadcrumb__link {
  padding: 0;
  border: 0;
  background: transparent;
  color: inherit;
  font: inherit;
  cursor: pointer;
}

.app-breadcrumb__link:hover {
  color: #2563eb;
}
</style>
