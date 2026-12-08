package com.laosuye.verflow.modules.database.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 数据库配置新增或修改请求。
 * JDBC 串与驱动类名由后端根据数据库类型、主机、端口、库名自动拼接匹配，不接收前端输入。
 * 修改时 password 留空表示保持原密码不变。
 *
 * @param configName 配置名称
 * @param databaseType 数据库类型：MYSQL、POSTGRESQL、KINGBASE
 * @param host 数据库 IP 或主机名
 * @param port 数据库端口，为空时用类型默认端口
 * @param databaseName 数据库名
 * @param username 数据库用户名
 * @param password 数据库密码明文，仅创建或明确修改时传入
 * @param status 配置状态
 * @param description 配置说明
 * @author laosuye
 */
public record DatabaseConfigRequest(
        @NotBlank(message = "配置名称不能为空")
        @Size(max = 64, message = "配置名称不能超过64个字符")
        String configName,
        @NotBlank(message = "数据库类型不能为空")
        @Size(max = 16, message = "数据库类型不能超过16个字符")
        String databaseType,
        @NotBlank(message = "数据库 IP 或主机名不能为空")
        @Size(max = 255, message = "数据库 IP 或主机名不能超过255个字符")
        String host,
        @Min(value = 1, message = "端口必须大于0")
        @Max(value = 65535, message = "端口不能超过65535")
        Integer port,
        @NotBlank(message = "数据库名不能为空")
        @Size(max = 64, message = "数据库名不能超过64个字符")
        String databaseName,
        @NotBlank(message = "数据库用户名不能为空")
        @Size(max = 64, message = "数据库用户名不能超过64个字符")
        String username,
        @Size(max = 128, message = "数据库密码不能超过128个字符")
        String password,
        @NotNull(message = "配置状态不能为空")
        @Min(value = 0, message = "配置状态只能为0或1")
        @Max(value = 1, message = "配置状态只能为0或1")
        Integer status,
        @Size(max = 255, message = "配置说明不能超过255个字符")
        String description) {

    /** 绘制请求时便于快速判断是否为新增密码。 */
    public boolean hasPassword() {
        return password != null && !password.isBlank();
    }
}
