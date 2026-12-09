<script setup lang="ts">
import { ArrowLeft, ArrowRight, Close, Delete, House, Refresh, Remove } from '@element-plus/icons-vue'
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { getTagKey, useTagViewStore, type TagViewItem } from '@/stores/tagView'

/**
 * 多标签页导航：展示已打开页面，支持切换、关闭与右键快捷操作，首页固定不可关闭。
 * 右键菜单只用一个实例：记录被点标签与鼠标坐标后在固定位置显示，避免每个标签各弹一个。
 *
 * @author laosuye
 */
const route = useRoute()
const router = useRouter()
const tagStore = useTagViewStore()

/** 右键菜单状态：是否显示、作用的标签、鼠标坐标。 */
const menuVisible = ref(false)
const menuTag = ref<TagViewItem | null>(null)
const menuX = ref(0)
const menuY = ref(0)

/** 是否还存在其他可关闭的非固定标签，用于「关闭全部」的禁用判断。 */
const hasClosableAll = computed(() => tagStore.tags.some((item) => !item.affix))

/** 判断标签是否为当前页面。 */
function isActive(tag: TagViewItem): boolean {
  return tag.key === getTagKey(route)
}

/** 点击标签切换页面，当前页不重复跳转。 */
function handleClick(tag: TagViewItem): void {
  menuVisible.value = false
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

/** 判断指定标签左侧是否还有可关闭的非固定标签。 */
function hasClosableLeft(tag: TagViewItem): boolean {
  const index = tagStore.tags.findIndex((item) => item.key === tag.key)
  return tagStore.tags.some((item, i) => i < index && !item.affix)
}

/** 判断指定标签右侧是否还有可关闭的非固定标签。 */
function hasClosableRight(tag: TagViewItem): boolean {
  const index = tagStore.tags.findIndex((item) => item.key === tag.key)
  return tagStore.tags.some((item, i) => i > index && !item.affix)
}

/** 判断除指定标签外是否还有可关闭的非固定标签。 */
function hasClosableOthers(tag: TagViewItem): boolean {
  return tagStore.tags.some((item) => item.key !== tag.key && !item.affix)
}

/** 批量关闭后若当前页已不存在，自动跳到剩余标签，避免停留在已关闭页面。 */
function ensureActive(): void {
  const currentKey = getTagKey(route)
  if (tagStore.tags.some((item) => item.key === currentKey)) {
    return
  }
  const fallback = tagStore.tags[tagStore.tags.length - 1] ?? tagStore.tags[0]
  if (fallback) {
    void router.push(fallback.path)
  }
}

/** 打开右键菜单：记录被点标签与鼠标坐标，靠近视口边缘时向内收避免溢出。 */
function openMenu(event: MouseEvent, tag: TagViewItem): void {
  event.preventDefault()
  menuTag.value = tag
  menuX.value = Math.min(event.clientX, window.innerWidth - 150)
  menuY.value = Math.min(event.clientY, window.innerHeight - 200)
  menuVisible.value = true
}

/** 关闭右键菜单。 */
function closeMenu(): void {
  menuVisible.value = false
  menuTag.value = null
}

/** 执行菜单命令后关闭菜单：刷新、关闭当前、关闭其他、关闭左侧、关闭右侧、关闭全部。 */
function handleCommand(command: string): void {
  const tag = menuTag.value
  if (!tag) {
    return
  }
  closeMenu()
  switch (command) {
    case 'refresh':
      tagStore.refreshTag(tag.key)
      if (!isActive(tag)) {
        void router.push(tag.path)
      }
      break
    case 'close':
      handleClose(tag)
      break
    case 'closeOthers':
      tagStore.closeOthers(tag.key)
      ensureActive()
      break
    case 'closeLeft':
      tagStore.closeLeft(tag.key)
      ensureActive()
      break
    case 'closeRight':
      tagStore.closeRight(tag.key)
      ensureActive()
      break
    case 'closeAll': {
      const home = tagStore.closeAll()
      if (home && !isActive(home)) {
        void router.push(home.path)
      }
      break
    }
  }
}

/** 点击菜单外的任意位置关闭菜单。 */
function onDocumentClick(event: MouseEvent): void {
  if (!menuVisible.value) {
    return
  }
  const target = event.target as HTMLElement
  if (target.closest('.tag-context-menu')) {
    return
  }
  closeMenu()
}

/** 按 Esc 关闭菜单。 */
function onKeydown(event: KeyboardEvent): void {
  if (event.key === 'Escape') {
    closeMenu()
  }
}

onMounted(() => {
  document.addEventListener('click', onDocumentClick)
  document.addEventListener('keydown', onKeydown)
})

onBeforeUnmount(() => {
  document.removeEventListener('click', onDocumentClick)
  document.removeEventListener('keydown', onKeydown)
})
</script>

<template>
  <nav class="tag-view" aria-label="已打开页面" @contextmenu.prevent>
    <div
      v-for="tag in tagStore.tags"
      :key="tag.key"
      class="tag-view__item"
      :class="{ 'is-active': isActive(tag) }"
      @click="handleClick(tag)"
      @contextmenu="openMenu($event, tag)"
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

  <!-- 菜单渲染到 body，避免被标签栏的横向滚动区域裁剪。 -->
  <Teleport to="body">
    <div
      v-if="menuVisible && menuTag"
      class="tag-context-menu"
      :style="{ left: `${menuX}px`, top: `${menuY}px` }"
    >
      <button class="tag-context-menu__item" @click="handleCommand('refresh')">
        <el-icon><Refresh /></el-icon><span>刷新</span>
      </button>
      <button
        class="tag-context-menu__item"
        :disabled="menuTag.affix"
        @click="handleCommand('close')"
      ><el-icon><Close /></el-icon><span>关闭当前</span></button>
      <button
        class="tag-context-menu__item"
        :disabled="!hasClosableOthers(menuTag)"
        @click="handleCommand('closeOthers')"
      ><el-icon><Remove /></el-icon><span>关闭其他</span></button>
      <button
        class="tag-context-menu__item"
        :disabled="!hasClosableLeft(menuTag)"
        @click="handleCommand('closeLeft')"
      ><el-icon><ArrowLeft /></el-icon><span>关闭左侧</span></button>
      <button
        class="tag-context-menu__item"
        :disabled="!hasClosableRight(menuTag)"
        @click="handleCommand('closeRight')"
      ><el-icon><ArrowRight /></el-icon><span>关闭右侧</span></button>
      <button
        class="tag-context-menu__item"
        :disabled="!hasClosableAll"
        @click="handleCommand('closeAll')"
      ><el-icon><Delete /></el-icon><span>关闭全部</span></button>
    </div>
  </Teleport>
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

/* 右键菜单：紧凑单列，固定定位在鼠标处。Teleport 到 body 后仍带组件作用域，scoped 生效。 */
.tag-context-menu {
  position: fixed;
  z-index: 3000;
  min-width: 138px;
  padding: 4px 0;
  border: 1px solid #eef1f6;
  border-radius: 8px;
  background: #ffffff;
  box-shadow: 0 6px 20px rgba(15, 23, 42, 0.12);
}

.tag-context-menu__item {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  height: 30px;
  padding: 0 13px;
  border: 0;
  background: transparent;
  color: #475569;
  font-size: 13px;
  text-align: left;
  cursor: pointer;
}

.tag-context-menu__item .el-icon {
  color: #94a3b8;
  font-size: 14px;
}

/* 所有项统一 hover 浅灰底、文字用系统蓝，不做特殊配色，避免与整体风格冲突。 */
.tag-context-menu__item:hover:not(:disabled) {
  background: #f5f7fa;
  color: #2563eb;
}

.tag-context-menu__item:hover:not(:disabled) .el-icon {
  color: #2563eb;
}

/* 禁用项调淡文字与图标，但保留轮廓。 */
.tag-context-menu__item:disabled {
  color: #cbd5e1;
  cursor: not-allowed;
}

.tag-context-menu__item:disabled .el-icon {
  color: #d8dfe9;
}

@media (max-width: 760px) {
  .tag-view {
    padding: 8px 12px;
  }
}
</style>
