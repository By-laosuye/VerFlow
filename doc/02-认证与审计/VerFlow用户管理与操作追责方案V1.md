# VerFlow 用户管理与操作追责方案 V1

- 作者：laosuye
- 日期：2026-12-01
- 目标应用类型：内网私有化 Web 发布平台（Vue3 + Element Plus / Spring Boot 3 单体 / MySQL + Redis）
- 文档定位：**最简版**，替代 `doc/archive/VerFlow_P0功能落地顺序与开发计划V1.md` 中的「F-15 最小 RBAC」。原四迭代计划暂缓，先交付本期。

---

## 1. 为什么做这个，以及为什么不做权限分级

### 1.1 用户的判断

> 能进这个系统，说明都可以发布；有账号不是为了限权，是为了追责。

这个判断成立，理由有三：

1. **团队规模小、彼此互信**：当前系统只有 1 个用户，真实场景是几个开发共用一台发布平台，权限分级的收益几乎为零。
2. **追责才是刚需**：出问题时需要回答"谁在什么时候发了什么、改了什么、执行了哪条 SQL"。这件事的前提是**身份可区分**，不是权限可分级。
3. **分级权限会引入远超收益的复杂度**：角色管理、权限矩阵、接口标注、前端守卫、越权测试、角色变更审计……这些会把"最值得做的一件事"拖成一个季度的工程。

### 1.2 本期目标

把"固定 admin 密码登录"改成"每人用自己的账号登录"，让系统里每一条记录都能明确指向一个真实的人。

### 1.3 明确不做

- 不做角色权限分级：所有登录用户功能完全对等，都能打包、发布、回滚、执行脚本、改配置。
- 不做角色管理页面：`role_code` 字段继续保留但不参与任何判断。
- 不做审批流、不做用户组、不做 SSO。
- 不做新审计表（地基已有，见 2.2）。

---

## 2. 现状核对（本次调研结论）

### 2.1 登录现状

| 位置 | 现状 |
| --- | --- |
| `LoginService.java` | `DEFAULT_USERNAME = "admin"` 写死，`login(String password)` 只收密码 |
| `AuthController.java` | `POST /auth/login` 请求体只有 `password` |
| `LoginView.vue` | 登录页只有"访问密码"一个输入框 |
| `sys_user` 表 | 仅 1 条记录：`admin / 系统管理员 / ADMIN / 启用` |

结论：**确实是"一个共享密码进系统"，无法区分是谁在操作。**

### 2.2 好消息：追责地基已经铺好

| 已有能力 | 证据 |
| --- | --- |
| 20 张业务表全部有操作人字段 | 每张表都有 `create_user_id` / `update_user_id`，注释"操作人用户主键：0-系统用户" |
| 自动填充已生效 | `MybatisPlusMetaObjectHandler` 在 insert/update 时从 `CurrentUserProvider` 取当前用户 ID 写入 |
| JWT 已携带用户身份 | `JwtTokenService.issue(userId, displayName)`，`AuthenticatedUser` 承载 userId |
| 登录时间已记录 | `sys_user.last_login_at` 已在每次登录成功时更新 |

**所以本期不需要新增审计表、不需要改任何业务表、不需要动发布/打包/脚本执行逻辑。只要登录用户变成真实的人，所有记录的 `create_user_id` 立刻自动变成那个人的 ID。**

需要补的只有一件事：**把操作人显示出来**——否则追责只存在于数据库里，用户看不到。

---

## 3. 本期范围

### 3.1 做什么

1. 登录页加"用户名"输入，登录接口按用户名 + 密码校验。
2. 用户管理页：新增用户、改显示名、启停账号、重置密码、删除用户。
3. 当前登录人显示在页面顶部（已有 `displayName`，确认可见即可）。
4. 关键记录列表显示"操作人"：发布申请/执行记录、构建任务、数据库脚本执行记录。

### 3.2 不做什么

见 1.3。另外本期**不回填历史数据**：存量记录的 `create_user_id` 多为 0 或 1，显示为"系统"或"系统管理员"，属正常现象，不影响后续追责。

---

## 4. 设计要点

### 4.1 用户表：直接复用，不改表

`sys_user` 现有字段已够用：

| 字段 | 用途 | 说明 |
| --- | --- | --- |
| `username` | 登录账号 | 系统内唯一，新增时校验重复 |
| `password_hash` | BCrypt 密码哈希 | 禁止明文，沿用现有 `BCryptPasswordEncoder` |
| `display_name` | 显示名称 | 列表和记录里展示的名字，建议填真实姓名 |
| `status` | 1 启用 / 0 禁用 | 禁用后无法登录，不删除历史记录 |
| `last_login_at` | 最近登录时间 | 已有，直接展示 |
| `role_code` | 默认 ADMIN | **保留但不用**，不参与任何判断 |
| `delete_flag` | 逻辑删除 | 删除用户只打标记，历史记录仍可追溯到名字 |

### 4.2 登录改造

- `POST /auth/login` 请求体由 `{ password }` 改为 `{ username, password }`。
- `LoginService.login(username, password)` 按用户名查库，校验 `status=1` 与 BCrypt 密码。
- 错误提示统一为"用户名或密码错误"，不区分账号是否存在。
- 登录成功后的 JWT 签发、Redis 会话、`last_login_at` 更新全部沿用现有逻辑，不改。

### 4.3 用户管理接口（新增）

| 接口 | 说明 |
| --- | --- |
| `GET /users` | 用户列表（分页），不返回 `password_hash` |
| `POST /users` | 新增用户：username、password、displayName |
| `PUT /users/{id}` | 修改 displayName、status |
| `PUT /users/{id}/password` | 重置密码 |
| `DELETE /users/{id}` | 逻辑删除；**禁止删除当前登录用户** |

约束：

- `username` 唯一、非空、限字母数字下划线中划线，长度 3～32。
- `password` 长度 ≥ 8，BCrypt 存储。
- 最后一个启用账号不允许禁用或删除（避免全员锁死）。
- 所有写操作拦截 `delete_flag=1` 的记录。

### 4.4 操作人显示

- 后端在三个列表的 Response 中加 `operatorName` 字段，由 `create_user_id` 关联 `sys_user.display_name` 得到；查不到时显示"系统"。
- 为避免改动复杂 SQL，建议在 Service 层批量取 `Map<userId, displayName>` 后组装，不动 Mapper XML。
- 前端在三处列表各加一列"操作人"，宽度 100px 左右，放在时间列附近。

---

## 5. 改动清单

### 后端

| 文件 | 改动 |
| --- | --- |
| `modules/system/dto/LoginRequest.java` | 增加 `username` 必填字段 |
| `modules/system/service/LoginService.java` | 去掉 `DEFAULT_USERNAME`，改为按用户名查询 |
| `modules/system/controller/AuthController.java` | 登录入参与错误提示调整 |
| `modules/system/controller/SysUserController.java` | **新增**，5 个用户管理接口 |
| `modules/system/service/SysUserService.java` | **新增**，用户 CRUD 与约束校验 |
| `modules/system/dto/` | 新增 `SysUserRequest` / `SysUserResponse` |
| 三个列表的 Response DTO | 各加 `operatorName` 字段 |
| 三个列表的 Service | 批量填充操作人显示名 |

### 前端

| 文件 | 改动 |
| --- | --- |
| `views/login/LoginView.vue` | 增加用户名字段与校验，错误提示改为"用户名或密码错误" |
| `stores/auth.ts` | `login` 方法签名增加 username |
| `api/system.ts`（或对应 api 文件） | 增加 5 个用户管理接口调用 |
| `views/system/UserManageView.vue` | **新增**，用户管理页 |
| `router/index.ts` + `AdminLayout.vue` | 增加"用户管理"菜单与路由 |
| 三个列表页面 | 各加"操作人"列 |

---

## 6. 验收标准（可测试）

1. 用 admin 原密码登录失败（因为现在需要用户名），输入 `admin + 原密码` 登录成功。
2. 新建用户 `zhangsan`，显示名"张三"，用新账号登录成功；退出后用 admin 登录成功。
3. 张三发布一次应用、执行一次数据库脚本，在发布记录与脚本执行记录里"操作人"均显示"张三"。
4. 禁用张三后，张三再登录被拒绝；已产生的历史记录仍显示"张三"，不丢失。
5. 删除用户时，若目标正是当前登录账号，接口拒绝并提示。
6. 禁用/删除最后一个启用账号被拒绝。
7. 用户列表、编辑页均不出现密码哈希或明文密码。
8. 所有原有功能（打包、发布、回滚、脚本执行、看板）行为不变，无回归。

---

## 7. 业务成功指标

| 指标 | 基线 | 目标 |
| --- | --- | --- |
| 关键记录可定位到具体操作人 | 0%（全部记为 admin / 系统） | 100%（新增记录均显示真实显示名） |
| 出事后查"是谁做的"所需步骤 | 翻聊天记录 / 问人，无可查路径 | 在系统列表直接看"操作人"列，1 步 |
| 账号共享情况 | 1 个共享账号 | 每人 1 个账号，可追溯 |

---

## 8. 兼容与风险

| 风险 | 处理 |
| --- | --- |
| 老用户习惯只输密码 | 登录页加用户名并默认填 `admin`，平滑过渡 |
| 历史记录操作人显示为"系统" | 不回填，界面可加悬浮说明"历史记录未区分操作人" |
| 删除用户导致历史记录失去显示名 | 逻辑删除，不物理删除；显示名仍可关联 |
| 最后一个账号被禁用/删除 | 后端强校验，直接拒绝 |
| 用户名冲突 | 新增时唯一校验并返回明确提示 |

---

## 9. 后续（本期之后再说，不进本期）

原 P0 计划里的 F-04 脚本执行快照、F-01 发布前预检、F-02 发布变更摘要、F-03 数据库脚本接入发布、F-09 统一任务中心全部**暂缓**。

用户管理交付后再按当初的判断重新排序；届时可优先做"脚本执行快照 + 数据库脚本接入发布"，因为追责链路已经打通，执行记录天然带操作人。
