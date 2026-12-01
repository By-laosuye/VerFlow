package com.laosuye.verflow.modules.database.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.laosuye.verflow.common.model.BaseModel;
import lombok.Data;

/**
 * 数据库配置实体，保存目标数据库的连接信息。
 * 密码仅以密文形式入库，接口与日志均不返回明文。
 * JDBC 串与驱动由数据库类型 + 主机 + 端口 + 库名自动拼接，不对外暴露编辑入口。
 *
 * @author laosuye
 */
@Data
@TableName("database_config")
public class DatabaseConfig extends BaseModel {

    /** 配置名称，逻辑未删除记录内唯一。 */
    @TableField("config_name")
    private String configName;

    /** 数据库类型，决定驱动与 JDBC 串拼接规则。 */
    @TableField("database_type")
    private String databaseType;

    /** 数据库 IP 或主机名。 */
    @TableField("host")
    private String host;

    /** 数据库端口。 */
    @TableField("port")
    private Integer port;

    /** 拼接后的 JDBC 连接串，由系统生成。 */
    @TableField("jdbc_url")
    private String jdbcUrl;

    /** 数据库名。 */
    @TableField("database_name")
    private String databaseName;

    /** 数据库用户名。 */
    @TableField("username")
    private String username;

    /** 加密后的密码与初始化向量。 */
    @TableField("password_cipher")
    private String passwordCipher;

    /** 按数据库类型自动匹配的 JDBC 驱动类名。 */
    @TableField("driver_class")
    private String driverClass;

    /** 配置状态：1-启用，0-禁用。 */
    @TableField("status")
    private Integer status;

    /** 配置说明。 */
    @TableField("description")
    private String description;
}
