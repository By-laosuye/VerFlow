# VerFlow Server

作者：laosuye

VerFlow 后端单体服务，基于 Spring Boot、MySQL 8 和 MyBatis-Plus。

## 目录说明

- `src/main/java/com/laosuye/verflow/common`：通用响应、异常、`BaseModel`、当前用户获取等公共能力。
- `src/main/java/com/laosuye/verflow/config`：安全、线程池和基础配置。
- `src/main/java/com/laosuye/verflow/modules`：按业务模块拆分的控制器、服务、实体、Mapper 与 DTO。
- `src/main/resources/mapper`：复杂 MyBatis XML Mapper；简单单表 CRUD 使用 MyBatis-Plus `BaseMapper`。

本阶段仅提供初始骨架，不执行 Maven 编译、测试或依赖下载。
