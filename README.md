# VerFlow

作者：laosuye

> 面向公司内网研发团队与小团队运维的私有化打包发布平台。
> 把 Git 拉取、构建打包、制品归档、SSH 部署、数据库脚本执行、发布回滚与操作追溯收敛到一个轻量控制台，减少人工登录服务器执行命令的风险。

VerFlow 采用 Spring Boot 单体架构，内置线程池执行异步任务，制品与日志保存在平台服务器本地磁盘。它**不是**大型 CI/CD 编排系统，不追求多租户、跨地域高可用或复杂发布策略，目标是"够用、易维护、能追溯"。

---

## 目录

- [功能特性](#功能特性)
- [技术栈](#技术栈)
- [系统架构](#系统架构)
- [目录结构](#目录结构)
- [快速开始](#快速开始)
- [配置说明](#配置说明)
- [核心流程](#核心流程)
- [安全设计](#安全设计)
- [已知限制与演进方向](#已知限制与演进方向)
- [文档索引](#文档索引)
- [许可证](#许可证)

---

## 功能特性

### 平台基础

- **本地账号登录**：用户名密码登录，JWT 请求头认证，Redis 会话校验，支持退出登录与当前用户信息查询。
- **用户管理**：用户增删改、启用/停用、重置密码；显示名以快照形式进入操作日志，用户改名或删除后历史仍可追溯。
- **首页看板**：构建与发布次数、成功率、任务状态大盘与最近任务列表。
- **操作日志**：基于 `@OperationLog` 注解 + AOP 切面自动记录全部写接口（56 个），覆盖发布管理、数据库管理、用户与系统配置、资源与任务管理、登录登出；按时间、操作人、模块、动作、结果筛选，详情展示脱敏后的请求快照并支持一键复制。发布异步终态与重启恢复以「系统」为操作人记入同一张表，可用目标 ID 串联一次发布的完整生命周期。
- **全局配置**：构建临时根目录、发布包大小上限等系统级参数。

### 资源与配置

- **主机分组与主机管理**：分组增删改、主机 CRUD、SSH 连通性测试，支持密码与 SSH 私钥凭证。
- **环境管理**：环境编码、名称、可选 Spring Profile 参数、状态与说明。
- **应用管理**：应用编码、名称、应用类型（ZIP / JAR / WAR）与备注。
- **Git 凭证**：凭证增删改与连接测试，密钥加密存储，页面不回明文。
- **代码与构建配置**：应用源码仓库、分支、构建命令模板与变量定义。
- **发布配置**：按应用与环境维护部署目录、启停脚本、健康检查参数，可关联数据库配置。

### 构建与制品

- **在线打包任务**：基于内置线程池异步执行，实时推送 Git 拉取与编译日志，支持取消、失败重试入口与产物下载。
- **制品归档**：构建产物按受控目录归档，支持下载；任务删除时同步清理工作目录与制品。

### 发布与回滚

- **发布申请**：支持上传包、打包产物、历史包、在线打包四种发布包来源；可修改范围、说明与发布包。
- **发布执行**：一键发布到目标主机，步骤按应用类型与包来源自适应——前端 ZIP 6~8 步、后端 JAR/WAR 9~11 步（检查、拉取代码、打包构建、主机检查、备份、上传、停止、替换、启动、校验、汇总）。
- **实时日志**：SSE 推送任务状态与日志增量，覆盖 Git 拉取、编译、SFTP 上传进度、启停脚本与服务启动输出；日志落盘并支持回看与下载（自动剥离终端颜色码）。
- **调度与容错**：串行与有限并行调度，任一主机失败整体标记失败；支持手动取消、超时控制、服务重启后残留任务恢复。
- **发布回滚**：基于历史成功版本重新部署的回滚方式。

### 数据库脚本执行

- **数据库配置**：维护目标库连接信息，支持 MySQL、PostgreSQL、人大金仓 KingbaseES 三种类型；连接串由后端按类型模板拼接，不开放用户填完整 JDBC URL。
- **数据库脚本**：脚本录入、状态管理（未同步 / 已同步）、批量标记与重置、手动与一键执行、SQL 文件下载。
- **发布联动**：JAR/WAR 类型发布时可先执行未同步脚本再部署主机；ZIP 类型固定跳过数据库步骤。
- 目标库类型的可扩展设计见 [多数据库类型支持方案](doc/多数据库类型支持方案V1.md)。

---

## 技术栈

| 层级 | 技术 | 版本 / 说明 |
| --- | --- | --- |
| 后端框架 | Java、Spring Boot | Java 21、Spring Boot 3.4.1 |
| 安全 | Spring Security、JJWT | JJWT 0.12.6，JWT + Redis 会话 |
| 持久层 | MyBatis-Plus、MySQL Connector/J | MyBatis-Plus 3.5.11 |
| 目标库驱动 | MySQL / PostgreSQL / 人大金仓 | mysql-connector-j、postgresql 42.7.3、kingbase8 8.6.0（需预先安装至本地仓库） |
| 异步与切面 | Spring `ThreadPoolTaskExecutor`、Spring AOP | 内置线程池 + 操作日志切面 |
| SSH / SFTP | Apache Mina SSHD | sshd-core / sshd-sftp 2.13.2，含 Ed25519 私钥解析支持 |
| 前端框架 | Vue 3、TypeScript、Vite | Vue 3.5、TS 5.6、Vite 6.0 |
| UI | Element Plus、@element-plus/icons-vue | Element Plus 2.9 |
| 状态与路由 | Pinia、Vue Router | Pinia 2.2、Vue Router 4.5 |
| 实时日志 | SSE | 服务端事件流 + 断线按序号补读 |
| 存储 | MySQL 8、Redis、本地磁盘 | 业务数据 / 会话与任务标记 / 制品与日志 |

---

## 系统架构

```mermaid
flowchart TB
    User[研发 / 运维 / 管理员] --> Web[Vue 3 + Element Plus 控制台]
    Web --> API[Spring Boot 单体应用]
    API --> Auth[JWT + Redis 会话]
    API --> Config[主机 / 环境 / 应用 / 凭证 / 模板]
    API --> Task[任务与状态机]
    API --> Audit[操作日志切面]
    API --> DB[(MySQL 8)]
    API --> SSE[SSE 实时日志]
    SSE --> Web
    Task --> Pool[内置线程池]
    Pool --> Redis[(Redis 并发控制 / 取消标记)]
    Pool --> Git[Git 仓库]
    Pool --> Work[本地工作目录]
    Pool --> Disk[本地磁盘 制品 / 备份 / 日志]
    Pool --> SSH[SSH / SFTP]
    SSH --> Hosts[目标主机与主机组]
    Pool --> JDBC[JDBC 目标库]
    JDBC --> TargetDB[(被管理数据库)]
```

**执行模型**：用户提交构建或发布请求后，API 完成校验并创建任务记录，再把任务提交给内置线程池。执行线程不复用 Web 请求线程；每个任务使用独立工作目录，Redis 仅保存并发计数、互斥锁与取消标记，不作为消息队列。任务创建时保存应用、环境、模板、变量、目标主机与制品等快照，后续配置变更不会影响正在执行或历史任务。

---

## 目录结构

```text
VerFlow/
├── verflow-server/                 # Spring Boot 后端服务
│   └── src/main/
│       ├── java/com/laosuye/verflow/
│       │   ├── common/             # 通用响应、异常、BaseModel、脱敏与工具
│       │   ├── config/             # 安全、线程池、操作日志切面等配置
│       │   └── modules/            # 按业务域拆分的 Controller/Service/Entity/Mapper/DTO
│       │       ├── application/    # 应用管理
│       │       ├── build/          # 打包任务与制品
│       │       ├── dashboard/      # 首页看板
│       │       ├── database/       # 数据库配置与脚本执行
│       │       ├── delivery/       # 代码与构建配置、Git 凭证
│       │       ├── deployment/     # 发布配置
│       │       ├── environment/    # 环境管理
│       │       ├── host/           # 主机与主机组
│       │       ├── release/        # 发布申请、执行与回滚
│       │       └── system/         # 认证、用户、全局配置、操作日志、健康检查
│       └── resources/
│           ├── mapper/             # 复杂查询的 MyBatis XML
│           └── application*.yml    # 运行配置
├── verflow-web/                    # Vue 3 前端管理控制台
│   └── src/
│       ├── api/                    # 后端接口封装
│       ├── layouts/                # 后台布局与菜单
│       ├── router/                 # 路由定义
│       ├── stores/                 # Pinia 状态
│       ├── styles/                 # 全局样式
│       └── views/                  # 按业务域组织的页面
├── sql/                            # 按版本递增的数据库脚本（V1.0.0 ~ V1.1.6）
├── doc/                            # 设计、方案、开发计划与说明文档
├── AGENTS.md                       # 项目协作规则
└── README.md
```

---

## 快速开始

### 环境要求

- **JDK 21**（项目使用 `record` 等语法，JDK 8/17 无法编译）
- **Maven 3.8+**
- **MySQL 8.0**（字符集建议 `utf8mb4`）
- **Redis 6+**
- **Node.js 18+** 与 npm
- 平台服务器需安装 Git，打包 Java 项目时需 Maven，打包前端时需 Node/npm；目标主机需开放 SSH。

### 1. 初始化数据库

创建名为 `verflow` 的数据库，然后**按版本顺序**执行 `sql/` 下的脚本：

```bash
# 依次执行 V1.0.0 → V1.1.6
V1.0.0__初始化用户表.sql
V1.0.1__主机管理模块.sql
...
V1.1.6__操作日志模块.sql
```

首个脚本会创建默认管理员账号 `admin`（初始密码见脚本注释）。**首次登录后请立即修改密码**，并确认生产环境已通过环境变量覆盖所有敏感配置。

### 2. 配置后端

所有敏感项都支持环境变量注入。开发环境存在默认值，生产环境（激活 `prod` profile）**必须显式提供**数据库与 Redis 连接信息及各类密钥。完整变量清单见[配置说明](#配置说明)。

> 注意：`application.yml` 与 `application-dev.yml` 中的默认密钥仅供本地开发，开源部署前务必替换。

**本地开发用 `.env` 文件：**

```bash
cd verflow-server
cp .env.example .env       # Windows: copy .env.example .env
# 编辑 .env，填入自己的数据库和 Redis 账号密码
```

`.env` 已在 `.gitignore` 中，不会被提交。IDEA 中打开 `Run/Debug Configurations` → `VerFlowApplication` → `环境变量(E)` 右侧的文件夹图标 → 选中 `verflow-server/.env`，启动时即可自动读取。命令行启动则需要先 `export`（Windows 用 `set` / PowerShell 用 `$env:`）或在 IDE 中由插件加载，Spring Boot 本身不直接读 `.env` 文件。

### 3. 启动后端

```bash
cd verflow-server
mvn -DskipTests package
java -jar target/verflow-server-0.0.1-SNAPSHOT.jar
```

服务默认监听 `8099`，上下文路径为 `/verflow`，健康检查地址为 `GET /verflow/api/health`。

也可在 IDE 中直接运行主类 `com.laosuye.verflow.VerFlowApplication`。

### 4. 启动前端

```bash
cd verflow-web
npm install
npm run dev
```

前端开发服务器默认监听 `8008`，并将 `/verflow` 代理到 `http://127.0.0.1:8099`。浏览器访问 `http://localhost:8008`。

生产构建：

```bash
npm run build     # vue-tsc 类型检查 + vite 打包
npm run preview   # 本地预览构建产物
```

---

## 配置说明

配置集中在 `verflow-server/src/main/resources/application*.yml`，均可由同名环境变量覆盖。

### 必配项（生产环境）

| 环境变量 | 用途 |
| --- | --- |
| `VERFLOW_DB_URL` | MySQL JDBC 连接串 |
| `VERFLOW_DB_USERNAME` | 数据库用户名 |
| `VERFLOW_DB_PASSWORD` | 数据库密码 |
| `VERFLOW_REDIS_HOST` | Redis 主机 |
| `VERFLOW_REDIS_PORT` | Redis 端口 |
| `VERFLOW_REDIS_PASSWORD` | Redis 密码 |
| `VERFLOW_JWT_SECRET` | JWT 签名密钥 |
| `VERFLOW_HOST_SECRET_KEY` | 主机凭证加密密钥 |
| `VERFLOW_GIT_SECRET_KEY` | Git 凭证加密密钥 |

> 三个密钥请配置为足够长且互不相同的随机字符串。**密钥变更后，此前加密存储的凭证将无法解密。**

### 可选项

| 环境变量 | 默认值 | 用途 |
| --- | --- | --- |
| `VERFLOW_SERVER_PORT` | `8099` | 服务端口 |
| `VERFLOW_JWT_EXPIRE_SECONDS` | `7200` | 访问令牌有效期 |
| `VERFLOW_DB_POOL_MIN_IDLE` / `MAX_SIZE` | `2` / `10` | 连接池常驻与最大连接数 |
| `VERFLOW_DB_CONNECTION_TIMEOUT` | `8000` | 获取连接超时（毫秒） |
| `VERFLOW_DB_VALIDATION_TIMEOUT` | `3000` | 连接校验超时（毫秒） |
| `VERFLOW_DB_MAX_LIFETIME` | `1200000` | 连接最大存活时间（毫秒） |
| `VERFLOW_REDIS_DATABASE` | `0` | Redis 库序号 |
| `VERFLOW_REDIS_TIMEOUT` | `3s` | Redis 超时 |
| `VERFLOW_TASK_CORE_POOL_SIZE` / `MAX_POOL_SIZE` / `QUEUE_CAPACITY` | `2` / `4` / `50` | 任务线程池 |
| `VERFLOW_WORK_ROOT` | `./runtime/work` | 构建工作目录 |
| `VERFLOW_ARTIFACT_ROOT` | `./runtime/artifacts` | 制品目录 |
| `VERFLOW_LOG_ROOT` | `./runtime/logs` | 日志目录 |
| `VERFLOW_BACKUP_ROOT` | `./runtime/backups` | 发布备份目录 |

上述本地目录均已加入 `.gitignore`，不会进入版本库。生产环境建议挂载到独立磁盘并设置容量告警。

---

## 核心流程

### 发布一次应用

1. 在「主机管理」录入目标主机与凭证，可建主机组；在「环境配置」维护环境并绑定主机组。
2. 在「应用管理」创建应用，选择类型 `ZIP` / `JAR` / `WAR`。
3. 在「代码与构建」配置 Git 仓库、分支与构建命令；在「发布配置」维护部署目录、启停脚本与健康检查。
4. 在「发布申请」新建申请，选择发布包来源（上传包 / 打包产物 / 历史包 / 在线打包），确认目标主机与数据库脚本。
5. 点击执行，在发布执行页通过 SSE 观察实时步骤与日志；可取消、可回看历史日志。
6. 需要回退时，基于历史成功版本发起回滚。

### 数据库脚本执行

1. 在「数据库配置」新增目标库（MySQL / PostgreSQL / 人大金仓 KingbaseES），测试连接。
2. 在「数据库脚本」录入 SQL，状态为「未同步」。
3. 可单独执行、一键执行全部未同步脚本，或人工标记同步状态。
4. JAR/WAR 类型的发布申请关联数据库配置后，发布时会先执行未同步脚本再部署主机；ZIP 类型不涉及数据库变更。

### 操作追溯

「操作日志」记录谁在什么时间对哪个对象做了什么动作，支持按时间、操作人、模块、动作类型、结果筛选。详情展示脱敏后的请求摘要（JSON 已格式化并高亮，可一键复制），失败动作保留脱敏后的错误原因。异步发布动作以「系统」为操作人写入同一张表，按目标 ID 可查看完整生命周期。

---

## 安全设计

- **凭证加密**：SSH 密码、SSH 私钥、Git Token 等敏感信息加密存储，页面只显示名称与掩码，接口与日志不输出明文。
- **操作日志脱敏**：请求体按字段名黑名单（password / token / secret / privateKey / cipher 等）替换为 `******`；SQL 正文只保留长度与前 200 字符；失败原因剥离连接串与堆栈。
- **受控路径**：制品、日志、工作目录与备份目录均由配置指定并执行路径校验，防止路径穿越。
- **脚本模板化**：构建与发布命令由受控模板渲染，路径、端口、JVM 参数与服务名不得硬编码。
- **连接串白名单**：数据库 URL 由后端按类型模板拼接，仅允许受控占位符，不开放完整 JDBC URL 或任意驱动类名。
- **日志隔离**：操作日志使用独立事务写入（`REQUIRES_NEW`），写入失败只告警，绝不影响业务动作。
- **不提交密钥**：仓库不包含真实密码、Token、私钥或密钥；生产环境一律通过环境变量注入。

---

## 已知限制与演进方向

- VerFlow 自身固定运行在 MySQL 上，当前仅作为**被管理目标库**支持 MySQL、PostgreSQL、人大金仓 KingbaseES 三种；更多类型的可扩展设计见 [多数据库类型支持方案](doc/多数据库类型支持方案V1.md)。
- 当前未引入细粒度数据权限、审批流、通知与监控体系；角色权限为粗粒度预留。
- 单实例部署为主；如需横向扩容，需将执行器从单体中拆出。
- 操作日志一期记录请求摘要，不含变更前后字段级 diff、CSV 导出与自动清理策略。
- 生产发布审批通过线下沟通完成，平台不内置审批流。

---

## 文档索引

**设计与方案**

- [V1 设计方案](doc/VerFlow设计方案/VerFlow设计方案V1.md)
- [发布执行实现说明](doc/发布执行实现说明V1.md)
- [发布执行模块详细设计](doc/发布执行模块详细设计V1.md)
- [JWT 与 Redis 认证改造方案](doc/JWT与Redis认证改造方案V1.md)
- [多数据库类型支持方案](doc/多数据库类型支持方案V1.md)
- [操作日志模块开发方案](doc/操作日志模块开发方案V1.md)
- [数据库脚本执行模块开发方案](doc/数据库脚本执行模块开发方案V1.md)

**开发计划**

- [总体开发计划](doc/开发计划/开发计划V1.md)
- [模块开发计划 V1](doc/开发计划/模块开发计划V1.md)
- [模块开发计划 V2](doc/开发计划/模块开发计划V2.md)

**子项目说明**

- [后端说明](verflow-server/README.md)
- [前端说明](verflow-web/README.md)

> `doc/` 下另有各模块从调研到落地的完整方案记录，可按文件名查阅。

---

## 许可证

本项目采用 **Apache License 2.0** 开源，完整条款见 [LICENSE](LICENSE)，归属声明见 [NOTICE](NOTICE)。

这意味着你可以自由使用、复制、修改、分发本项目，既可用于个人学习，也可用于商业用途和闭源产品，但需遵守以下约定：

- 分发时保留版权声明、专利声明与 `LICENSE` 文本；
- 修改过的文件需标注你做了修改；
- 若随项目提供 `NOTICE` 文件，衍生作品中需保留其中的归属声明。

Apache 2.0 同时包含明确的**专利授权**：每位贡献者授予你使用其专利的许可；若你对本项目提起专利诉讼，相关授权将自动终止。

本项目按"现状"提供，不含任何明示或默示担保，具体免责与责任限制见 `LICENSE` 第 7、8 条。
