<script setup lang="ts">
import { Close, InfoFilled } from '@element-plus/icons-vue'
import type { Component } from 'vue'

/**
 * 统一风格的弹框组件。
 * 把项目的弹框视觉规范（图标头部 + 标题副标题 + 顶置内容 + 可选提示条 + 右对齐页脚）
 * 收敛到一处，避免每个弹框重复复制样式；业务方只需关心标题、图标、内容与按钮。
 *
 * 样式刻意写在非 scoped 的全局块里：el-dialog 内容被 teleport 到 body，
 * scoped 样式无法命中，类名统一用 app-dialog 前缀避免污染。
 *
 * @author laosuye
 */
const props = withDefaults(
  defineProps<{
    /** 标题。 */
    title: string
    /** 副标题，承接补充说明或作用域对象（如“为 XXX 重置密码”）。 */
    subtitle?: string
    /** 头部图标组件，传入 @element-plus/icons-vue 的图标对象。 */
    icon?: Component
    /** 弹框宽度。 */
    width?: string
    /** 底部提示条文案，传入即展示浅蓝提示块。 */
    notice?: string
    /** 点击遮罩是否关闭，默认关闭，防止表单填一半被误关。 */
    closeOnClickModal?: boolean
    /** 内容区表单布局：top 为标签在上方（默认），side 为左标签右输入框，字段多时用 side 压缩高度。 */
    formLayout?: 'top' | 'side'
    /** 垂直居中，默认 true；日志等高内容弹框可设 false 并配 top 靠上显示。 */
    alignCenter?: boolean
    /** 弹框距顶部距离，alignCenter=false 时生效。 */
    top?: string
  }>(),
  {
    subtitle: '',
    icon: undefined,
    width: '480px',
    notice: '',
    closeOnClickModal: false,
    formLayout: 'top',
    alignCenter: true,
    top: '15vh',
  },
)

/** 弹框显隐，由父组件 v-model 控制。 */
const visible = defineModel<boolean>({ default: false })

/** 关闭弹框，供头部自绘关闭按钮调用。 */
function close(): void {
  visible.value = false
}
</script>

<template>
  <el-dialog
    v-model="visible"
    :class="['app-dialog', { 'app-dialog--side': props.formLayout === 'side' }]"
    :width="props.width"
    :align-center="props.alignCenter"
    :top="props.top"
    destroy-on-close
    :close-on-click-modal="props.closeOnClickModal"
  >
    <template #header>
      <div class="app-dialog__header">
        <div v-if="props.icon" class="app-dialog__icon">
          <el-icon :size="22"><component :is="props.icon" /></el-icon>
        </div>
        <div class="app-dialog__heading">
          <span class="app-dialog__title">{{ props.title }}</span>
          <span v-if="props.subtitle" class="app-dialog__subtitle">{{ props.subtitle }}</span>
        </div>
        <button type="button" class="app-dialog__close" aria-label="关闭" @click="close">
          <el-icon :size="16"><Close /></el-icon>
        </button>
      </div>
    </template>

    <div class="app-dialog__body">
      <slot />
      <div v-if="props.notice" class="app-dialog__notice">
        <el-icon :size="15"><InfoFilled /></el-icon>
        <span>{{ props.notice }}</span>
      </div>
    </div>

    <template #footer>
      <div class="app-dialog__footer">
        <slot name="footer" />
      </div>
    </template>
  </el-dialog>
</template>

<style>
/* el-dialog 内容 teleport 到 body，样式必须用全局作用域，类名统一 app-dialog 前缀。 */
.app-dialog { border-radius: 14px; }
.app-dialog .el-dialog__header { padding: 0; margin: 0; }
.app-dialog .el-dialog__body { padding: 14px 24px 0; }
.app-dialog .el-dialog__footer { padding: 12px 24px 18px; }
.app-dialog__header { position: relative; display: flex; align-items: center; gap: 14px; padding: 18px 24px 6px; }
/* 自定义头部已内置自绘关闭按钮，隐藏 Element 默认关闭按钮，避免右上角出现两个 ×。 */
.app-dialog .el-dialog__headerbtn { display: none; }
.app-dialog__icon { display: grid; place-items: center; flex: 0 0 44px; width: 44px; height: 44px; border-radius: 12px; background: #eef4ff; color: #2563eb; }
.app-dialog__heading { display: flex; flex-direction: column; gap: 3px; min-width: 0; }
.app-dialog__title { font-size: 17px; font-weight: 600; line-height: 1.35; color: #172033; }
.app-dialog__subtitle { font-size: 12px; color: #94a3b8; }
.app-dialog__close { position: absolute; top: 18px; right: 18px; display: grid; place-items: center; width: 28px; height: 28px; padding: 0; border: 0; border-radius: 6px; background: transparent; color: #94a3b8; cursor: pointer; transition: background 0.15s, color 0.15s; }
.app-dialog__close:hover { background: #f1f5f9; color: #475569; }
.app-dialog__close:focus-visible { outline: 2px solid #93c5fd; outline-offset: 1px; }
/* 弹框内表单统一采用顶置标签、紧凑间距与圆角输入框。 */
.app-dialog .el-form-item { margin-bottom: 18px; }
.app-dialog .el-form-item:last-child { margin-bottom: 8px; }
.app-dialog .el-form-item__label { padding: 0 0 7px; font-size: 13px; font-weight: 500; line-height: 1.4; color: #475569; }
.app-dialog .el-input__wrapper { border-radius: 8px; }
.app-dialog .el-input__inner { height: 34px; }
/* 数字框统一为普通输入框风格：隐藏上下切换箭头、去掉为箭头预留的内边距、文字左对齐。 */
.app-dialog .el-input-number__decrease,
.app-dialog .el-input-number__increase { display: none; }
.app-dialog .el-input-number .el-input__wrapper { padding-left: 11px !important; padding-right: 11px !important; }
.app-dialog .el-input-number .el-input__inner { text-align: left !important; }
.app-dialog .el-textarea__inner { border-radius: 8px; }
/* side 布局：把顶置标签覆盖为左侧定宽标签，字段多时每个字段只占一行，避免弹框过长。 */
.app-dialog--side .el-form--label-top .el-form-item { display: flex; align-items: flex-start; }
.app-dialog--side .el-form--label-top .el-form-item__label { position: relative; flex: 0 0 100px; width: 100px !important; padding: 0 4px 0 8px !important; line-height: 34px !important; text-align: left !important; justify-content: flex-start !important; }
/* 必填星号改为绝对定位到左侧预留槽位，避免内联占位把必填 label 文字向右推，导致必填/非必填 label 文字左边缘对不齐。 */
.app-dialog--side .el-form--label-top .el-form-item.is-required:not(.is-no-asterisk).asterisk-left > .el-form-item__label::before,
.app-dialog--side .el-form--label-top .el-form-item.is-required:not(.is-no-asterisk).asterisk-left > .el-form-item__label-wrap > .el-form-item__label::before { position: absolute; top: 0; left: 0; margin-right: 0; }
.app-dialog--side .el-form--label-top .el-form-item__content { min-width: 0; margin-left: 0 !important; padding-left: 0 !important; }
.app-dialog__notice { display: flex; align-items: flex-start; gap: 7px; margin-top: 2px; padding: 11px 12px; border-radius: 8px; background: #f5f8ff; color: #64748b; font-size: 12px; line-height: 1.6; }
.app-dialog__notice .el-icon { flex: 0 0 auto; margin-top: 2px; color: #3b82f6; }
.app-dialog__footer { display: flex; justify-content: flex-end; gap: 10px; }
/* footer 内自定义 div 包裹层（如“测试连接 + 取消 + 保存”三段式）需撑满宽度，内部 space-between 才能生效；直接放按钮的弹框不受影响。 */
.app-dialog__footer > div { flex: 1; }
/* footer 直接放 3 个按钮时（测试类 + 取消 + 保存），第一个推到左侧，与 div 包裹版保持“辅助操作靠左、主操作靠右”的一致布局。 */
.app-dialog__footer > .el-button:first-child:nth-last-child(3) { margin-right: auto; }
.app-dialog__footer .el-button { min-width: 84px; }
</style>
