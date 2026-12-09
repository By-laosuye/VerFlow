<script setup lang="ts">
import { Close, House } from '@element-plus/icons-vue'
import { useRoute, useRouter } from 'vue-router'
import { getTagKey, useTagViewStore, type TagViewItem } from '@/stores/tagView'

/** 多标签页导航：展示已打开页面，支持切换与关闭，首页固定不可关闭。 */
const route = useRoute()
const router = useRouter()
const tagStore = useTagViewStore()

/** 判断标签是否为当前页面。 */
function isActive(tag: TagViewItem): boolean {
  return tag.key === getTagKey(route)
}

/** 点击标签切换页面，当前页不重复跳转。 */
function handleClick(tag: TagViewItem): void {
  if (isActive(tag)) {
    return
  }
  void router.push(tag.path)
}

/** 关闭标签；若关闭的是当前页则自动跳到相邻标签。 */
function handleClose(tag: TagViewItem): void {
  const next = tagStore.closeTag(tag.key)
  if (isActive(tag) && next) {
    void router.push(next.path)
  }
}
</script>

<template>
  <nav class="tag-view" aria-label="已打开页面">
    <div
      v-for="tag in tagStore.tags"
      :key="tag.key"
      class="tag-view__item"
      :class="{ 'is-active': isActive(tag) }"
      @click="handleClick(tag)"
    >
      <el-icon v-if="tag.affix" class="tag-view__icon"><House /></el-icon>
      <span class="tag-view__title">{{ tag.title }}</span>
      <el-icon
        v-if="!tag.affix"
        class="tag-view__close"
        @click.stop="handleClose(tag)"
      ><Close /></el-icon>
    </div>
  </nav>
</template>

<style scoped>
.tag-view {
  position: sticky;
  top: 0;
  z-index: 10;
  display: flex;
  align-items: center;
  gap: 8px;
  min-height: 44px;
  /* 右侧留出滚动条宽度，避免滚动条压在标签上。 */
  padding: 7px 42px 7px 24px;
  overflow-x: auto;
  background: #ffffff;
  border-bottom: 1px solid #eef1f6;
}

.tag-view__item {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  flex: 0 0 auto;
  height: 28px;
  padding: 0 11px;
  border-radius: 5px;
  background: #f5f7fa;
  color: #5b6b82;
  font-size: 13px;
  cursor: pointer;
  user-select: none;
  transition: background 0.15s ease, color 0.15s ease;
}

.tag-view__item:hover {
  background: #eef2f7;
}

.tag-view__item.is-active {
  background: #edf4ff;
  color: #2563eb;
}

.tag-view__icon {
  font-size: 14px;
}

.tag-view__close {
  margin-left: 2px;
  border-radius: 50%;
  font-size: 12px;
}

.tag-view__close:hover {
  background: #f1f5f9;
  color: #e11d48;
}

@media (max-width: 760px) {
  .tag-view {
    padding: 8px 12px;
  }
}
</style>
