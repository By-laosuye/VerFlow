import { createApp } from 'vue'
import ElementPlus from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import 'element-plus/dist/index.css'
import App from './App.vue'
import router from './router'
import { createPinia } from 'pinia'
import { resetGlobalLoading } from './api/http'
import { installFormLabelHelp } from './utils/formLabelHelp'
import './styles/index.css'

/**
 * 前端应用入口，统一注册路由、状态管理与 Element Plus。
 *
 * @author laosuye
 */
const app = createApp(App)

app.use(createPinia())
app.use(router)
// 统一使用中文组件文案，避免分页等 Element Plus 内置控件回退为英文。
app.use(ElementPlus, { locale: zhCn })
installFormLabelHelp(app)
// 路由切换完成后清理可能残留的全局遮罩，避免遮罩覆盖全屏后导致所有点击失效
router.afterEach(() => {
  resetGlobalLoading()
})
app.mount('#app')
