import type { App } from 'vue'

/** 常用表单字段的填写说明；未单独定义的字段使用统一兜底说明。 */
const fieldHelp: Record<string, string> = {
  '应用编码': '应用的唯一标识，创建后通常不建议修改。',
  '应用名称': '用于页面展示和发布配置关联的应用名称。',
  '应用类型': '决定构建产物和后续部署配置可选择的类型。',
  'Git 仓库': '代码仓库地址；构建时平台将从该地址拉取代码。',
  'Git 凭证': '访问私有 Git 仓库时使用；公开仓库可以留空。',
  '构建分支': '构建任务默认拉取的代码分支。',
  '构建目录': '相对于代码仓库根目录的构建工作目录；留空表示根目录。',
  '打包命令': '构建时执行的受控打包命令，多条命令可使用 && 分隔。',
  '产物路径': '构建完成后，从工作目录中收集制品的相对路径。',
  '归档方式': '选择构建产物是直接归档文件，还是将目录压缩为 ZIP。',
  '包文件名': '归档后的制品文件名或命名规则。',
  '整体超时': '单次构建任务允许执行的最长时间。',
  '配置名称': '用于识别当前环境下的配置，不会直接参与命令执行。',
  '关联应用': '决定当前配置所属应用及可用的构建、发布参数。',
  '关联环境': '标识配置面向的目标环境，例如开发、测试或生产。',
  '环境编码': '环境的唯一标识，创建后通常不建议修改。',
  '环境名称': '用于页面展示和配置关联的环境名称。',
  '环境说明': '补充描述环境的用途和使用范围。',
  'Spring Profile 参数': '构建或启动时传递给 Spring 的 Profile 参数。',
  '分组名称': '用于归类和筛选发布主机的分组名称。',
  '分组说明': '补充说明该主机分组的用途。',
  '主机名称': '用于识别目标服务器的名称。',
  '所属分组': '主机所属分组；同一次发布只能选择同一分组内的主机。',
  '主机 IP': '目标主机的 IP 地址或可解析的主机地址。',
  'SSH 端口': 'SSH 服务监听端口，通常为 22。',
  'SSH 用户': '用于连接目标主机的 SSH 登录账号。',
  '登录方式': '选择通过密码或 SSH 私钥连接目标主机。',
  '临时目录': '目标主机上供平台执行受控操作使用的临时工作目录。',
  '凭证名称': '用于识别凭证用途的名称，敏感内容不会在页面回显。',
  '认证类型': '选择用户名密码或 SSH 私钥方式认证。',
  '用户名': 'Git 或 SSH 服务的登录用户名。',
  '密码': '仅在保存时传输和加密存储，页面不会回显。',
  '私钥': '仅在保存时传输和加密存储，页面不会回显。',
  '状态': '停用后该配置或资源不可用于新建任务。',
  '备注': '记录补充说明，不参与任务执行。',
  '发布配置': '决定本次发布使用的部署目录、启停脚本与健康检查参数;仅展示启用状态的配置。',
  '发布范围': '默认带出发布配置关联的全部启用主机,只能在此基础上缩小,不能选择配置之外的主机。',
  '发布包': '支持上传新包、复用打包产物、复用历史包或选择在线打包;保存前必须选定唯一的发布包。',
  '发布内容': '填写本次发布包含的功能点或变更内容,便于后续追溯。',
  '发布说明': '填写发布步骤、注意事项或影响范围。',
  '回滚说明': '填写出现异常时的回滚步骤,便于执行人员快速处置。',
  '构建配置': '在线打包使用的构建配置,必须与发布配置属于同一应用与环境。',
  '分支名称': '在线打包拉取代码的分支名称;本期只保存分支快照,不会发起构建任务。',
  '访问密码': '请输入平台访问密码。',
}

/** 创建与发布配置相同的 Element Plus QuestionFilled SVG 图标。 */
function appendQuestionFilledIcon(container: HTMLElement): void {
  const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg')
  svg.setAttribute('viewBox', '0 0 1024 1024')
  svg.setAttribute('aria-hidden', 'true')
  const path = document.createElementNS('http://www.w3.org/2000/svg', 'path')
  path.setAttribute('fill', 'currentColor')
  path.setAttribute(
    'd',
    'M512 64a448 448 0 1 1 0 896 448 448 0 0 1 0-896m23.744 191.488c-52.096 0-92.928 14.784-123.2 44.352-30.976 29.568-45.76 70.4-45.76 122.496h80.256c0-29.568 5.632-52.8 17.6-68.992 13.376-19.712 35.2-28.864 66.176-28.864 23.936 0 42.944 6.336 56.32 19.712 12.672 13.376 19.712 31.68 19.712 54.912 0 17.6-6.336 34.496-19.008 49.984l-8.448 9.856c-45.76 40.832-73.216 70.4-82.368 89.408-9.856 19.008-14.08 42.24-14.08 68.992v9.856h80.96v-9.856c0-16.896 3.52-31.68 10.56-45.76 6.336-12.672 15.488-24.64 28.16-35.2 33.792-29.568 54.208-48.576 60.544-55.616 16.896-22.528 26.048-51.392 26.048-86.592q0-64.416-42.24-101.376c-28.16-25.344-65.472-37.312-111.232-37.312m-12.672 406.208a54.27 54.27 0 0 0-38.72 14.784 49.4 49.4 0 0 0-15.488 38.016c0 15.488 4.928 28.16 15.488 38.016A54.85 54.85 0 0 0 523.072 768c15.488 0 28.16-4.928 38.72-14.784a51.52 51.52 0 0 0 16.192-38.72 51.97 51.97 0 0 0-15.488-38.016 55.94 55.94 0 0 0-39.424-14.784',
  )
  svg.append(path)
  container.append(svg)
}

/** 将字段标签转为可悬浮查看说明的问号图标；全局配置页及显式声明免帮助的表单排除。 */
function appendFieldHelp(root: ParentNode): void {
  if (!(root instanceof Element || root instanceof DocumentFragment)) return
  root.querySelectorAll<HTMLElement>('.el-form-item__label').forEach((label) => {
    if (
      label.closest('.global-config-page') ||
      label.closest('.no-field-help') ||
      label.querySelector('.field-help, .form-label-help-icon')
    ) {
      return
    }
    const name = (label.textContent ?? '').replace(/\s+/g, ' ').trim()
    if (!name) return
    const icon = document.createElement('span')
    icon.className = 'form-label-help-icon'
    icon.tabIndex = 0
    icon.setAttribute('role', 'img')
    icon.setAttribute('aria-label', `${name}填写说明`)
    icon.dataset.help = fieldHelp[name] ?? `请根据业务实际情况填写“${name}”。`
    appendQuestionFilledIcon(icon)
    label.append(icon)
  })
}

/** 注册全局表单标签提示，兼容弹窗和条件渲染的动态表单。 */
export function installFormLabelHelp(app: App): void {
  app.mixin({
    mounted() {
      appendFieldHelp(this.$el as ParentNode)
    },
  })
  const observer = new MutationObserver((records) => {
    records.forEach((record) => {
      record.addedNodes.forEach((node) => {
        if (node instanceof HTMLElement) appendFieldHelp(node)
      })
    })
  })
  observer.observe(document.documentElement, { childList: true, subtree: true })
}
