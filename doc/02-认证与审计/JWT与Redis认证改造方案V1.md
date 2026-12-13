# JWT 与 Redis 认证改造方案 V1

作者：laosuye
版本：V1.0
状态：待确认实施

## 1. 结论

将现有的 HTTP Session + Cookie + CSRF 认证替换为 **JWT 请求头认证 + Redis 会话校验**。

- 前端每次受保护请求携带 `Authorization: Bearer <accessToken>`。
- 后端验证 JWT 签名、有效期和 Redis 中对应会话是否存在，三者均通过才认定为登录。
- 未认证、令牌过期或已退出统一返回 `401`；当前未引入角色权限，业务接口不应因权限不足返回 `403`。
- Redis 仅保存登录会话状态和后续任务控制标记，不保存登录密码、SSH 凭证、JWT 签名密钥或明文 Token。

该方案保留 JWT 在请求头传递的简洁性，同时通过 Redis 支持主动注销、禁用用户和后续多用户会话管理。

## 2. 现状与改造边界

当前实现依赖 `HttpSession` 恢复登录态，并通过 `XSRF-TOKEN` Cookie 解决写请求 CSRF 问题。这导致前端需同时处理 Cookie、CSRF 初始化和 `403` 登录态探测。

本次改造覆盖：

| 范围 | 处理方式 |
| --- | --- |
| Spring Security | 改为无状态认证，关闭 Session 和 CSRF。 |
| 认证过滤器 | 移除 `SessionAuthenticationFilter`，新增 Bearer JWT 认证过滤器。 |
| 登录与退出 | 登录返回 Token；退出删除 Redis 会话。 |
| 前端请求 | 移除 `withCredentials`、Cookie、CSRF 相关代码；统一附带 Authorization 请求头。 |
| 登录态恢复 | 页面刷新后不保留 Token，路由进入登录页重新认证。 |
| 角色权限 | 本次不实现。认证成功用户统一拥有基础登录权限。 |

不调整 `application.yml`。Redis 地址、密码、JWT 密钥和 Token 时长均通过部署环境变量外置注入。

## 3. 登录与鉴权流程

```text
登录页提交密码
    |
    v
后端校验用户密码和启用状态
    |
    +-- 失败：401
    |
    v
生成 jti，写入 Redis 会话键（带 TTL）
    |
    v
签发 JWT，返回 accessToken、expiresAt、displayName
    |
    v
Pinia 仅在内存保存 accessToken
    |
    v
业务请求携带 Authorization: Bearer <accessToken>
    |
    v
JWT 验签 + exp 校验 + Redis 会话存在校验
    |
    +-- 任一失败：401，前端清理状态并跳转登录页
    |
    v
写入 Spring Security 上下文，继续执行业务接口
```

## 4. Token 与 Redis 设计

### 4.1 JWT 声明

JWT 采用 HS256，签名密钥为至少 32 字节的随机字符串，以环境变量提供。令牌只承载鉴权必要信息：

| 声明 | 含义 |
| --- | --- |
| `sub` | 用户 ID。 |
| `jti` | 本次登录的唯一会话标识。 |
| `name` | 显示名称，仅用于前端展示。 |
| `iat` | 签发时间。 |
| `exp` | 过期时间。 |

不放入密码、密码哈希、角色明细、SSH 凭证、私钥及其他敏感配置。

### 4.2 Redis 键

```text
verflow:auth:session:{jti}
```

键值保存最小会话信息：用户 ID、显示名称和签发时间；TTL 与 JWT `exp` 保持一致。后端不存储完整 JWT，避免 Redis 泄露时直接复用令牌。

退出登录时删除该键，已签发 JWT 会立即失效。后续多用户能力可增加以下键，但本次不预先实现：

```text
verflow:auth:user-sessions:{userId}
verflow:auth:user-token-version:{userId}
```

分别用于按用户踢出全部会话和密码重置、禁用用户后的批量失效。

### 4.3 时长与安全策略

- Access Token 默认建议有效期 2 小时，最终由环境变量配置。
- 不增加 Refresh Token，避免重新引入 Cookie、CSRF 和双令牌复杂度。
- 前端 Token 仅存 Pinia 内存，不写入 LocalStorage、SessionStorage 或 Cookie；刷新页面后要求重新登录。
- 服务端只接受标准 `Authorization: Bearer <token>` 格式，空值、多个令牌、非法前缀和验签失败都按 `401` 处理。
- JWT 密钥轮换时，旧令牌自然失效；应选择低峰期操作并提示用户重新登录。

## 5. 接口契约

接口前缀保持 `/api`，不使用 `/v1`。

| 方法 | 路径 | 鉴权 | 改造后行为 |
| --- | --- | --- | --- |
| POST | `/api/auth/login` | 否 | 校验密码后返回 Token、过期时间和显示名称。 |
| GET | `/api/auth/me` | 是 | 返回当前 Token 对应的用户基础信息。 |
| POST | `/api/auth/logout` | 是 | 删除当前 `jti` 对应 Redis 会话。 |
| GET | `/api/health` | 否 | 保持健康检查匿名可访问。 |
| 其他 `/api/**` | 是 | 使用 Bearer JWT 鉴权。 |

登录成功响应建议：

```json
{
  "code": 200,
  "message": "success",
  "data": {
    "accessToken": "<JWT>",
    "expiresAt": "2026-11-26T17:30:00+08:00",
    "displayName": "管理员"
  }
}
```

错误约定：

| HTTP 状态 | 场景 | 前端处理 |
| --- | --- | --- |
| 400 | 请求参数不合法 | 展示接口返回提示。 |
| 401 | 未携带令牌、令牌非法/过期、Redis 会话已失效、密码错误 | 清除本地登录状态；非登录接口跳转登录页。 |
| 403 | 当前 V1 不作为登录失效的表达 | 保留给未来角色权限拒绝，不自动显示“登录失败”。 |
| 500 | Redis 或服务端异常 | 展示通用错误，不误导为密码错误。 |

## 6. 后端实施项

1. 在 `pom.xml` 增加 Redis Starter 与 JJWT 依赖，版本统一管理；不引入额外认证框架。
2. 新增 JWT 属性对象、Token 服务、Redis 会话服务和 Bearer JWT 过滤器；类、关键流程和安全分支保持中文注释。
3. `SecurityConfig` 调整为 `SessionCreationPolicy.STATELESS`，关闭 CSRF、表单登录、HTTP Basic 和 Spring Security 默认退出入口。
4. 移除 `SessionAuthenticationFilter` 与 `HttpSession` 读取逻辑；`CurrentUserProvider` 只从 `SecurityContext` 获取用户 ID。
5. 改造 `LoginService`：校验成功后创建 Redis 会话并签发 Token；更新最后登录时间仍使用实体更新，确保审计自动填充有效。
6. 改造认证控制器：`/status`、`/csrf` 下线，新增受保护的 `/me`；`/logout` 从当前认证信息中读取 `jti` 并删除会话。
7. 认证过滤器不得记录 Authorization 请求头、JWT 内容或 Redis 键值；Redis 连接异常需要保留完整堆栈的服务端日志，同时对客户端返回通用错误。

## 7. 前端实施项

1. Axios 移除 `withCredentials`、CSRF Cookie 读取、`ensureCsrfToken` 和 `403` 二次探测逻辑。
2. Pinia 登录成功后仅在内存保存 `accessToken`、显示名称和过期时间。
3. Axios 请求拦截器在 Token 存在时写入 `Authorization: Bearer <accessToken>`。
4. Axios 响应拦截器只对 `401` 清空登录状态并跳转 `/login`；`403` 按未来权限不足提示处理，不跳转且不显示密码错误。
5. 路由守卫以 Pinia 内存登录态判断；首次进入或刷新页面没有 Token 时直接前往登录页，不再调用匿名 `/auth/status`。
6. 退出操作调用 `/auth/logout` 后无论请求成功与否均清理内存状态，避免前端残留失效界面。

## 8. 部署配置

部署环境需要提供以下环境变量，变量名称可在实施时与现有部署规范确认后固化：

| 配置类别 | 要求 |
| --- | --- |
| JWT 签名密钥 | 至少 32 字节的高强度随机字符串，不进入仓库、文档示例或日志。 |
| Token 有效期 | 正整数秒，例如 7200；由环境变量配置。 |
| Redis 地址与端口 | 使用内网 Redis 服务地址。 |
| Redis 密码 | 仅由部署环境注入，不出现在代码、配置仓库和日志。 |
| Redis 数据库编号 | 与其他用途隔离或按统一规范分配。 |

Redis 必须启用访问控制并限制内网访问。生产环境建议开启 TLS 或确保 Redis 所在网络受信任；应用仅使用最小必要权限账户。

## 9. 实施顺序与回滚

1. 补充依赖和环境变量绑定代码，但不修改用户维护的 `application.yml`。
2. 实现后端 Token、Redis 会话和安全过滤器，完成认证接口替换。
3. 同步替换前端 Axios、Pinia 和路由守卫。
4. 联调登录、刷新后重新登录、退出、Token 过期、Redis 会话删除和主机管理写操作。
5. 删除旧 Session/CSRF 代码后进行静态检查和前端构建验证；不执行 Maven 命令，不新增或修改测试用例。

回滚方式：在一次发布中保留改造前的构建产物。若 Redis 不可用或认证链路异常，回滚应用版本恢复原 Session 认证；不在同一运行版本中同时兼容两套登录态，避免认证分支和安全边界膨胀。

## 10. 验收标准

- 登录后所有受保护请求均有 `Authorization: Bearer` 请求头，不再依赖浏览器 Cookie。
- 无 Token、Token 被篡改、Token 过期、Redis 会话被删除均稳定返回 `401`。
- 退出后原 Token 立即无法访问主机管理接口。
- 前端收到 `401` 后跳转登录页；收到 `403` 不再误判为登录失败。
- Redis、JWT 密钥、密码、Token、SSH 凭证和私钥不写入日志、接口响应或仓库配置。
- 主机管理 CRUD 和 SSH 连通性测试在 JWT 登录态下可正常调用。
