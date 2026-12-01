package com.laosuye.verflow.modules.database.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.laosuye.verflow.common.model.BaseModel;
import java.time.LocalDate;
import lombok.Data;

/**
 * 数据库脚本实体，脚本按业务日期记录并关联一个数据库配置。
 *
 * @author laosuye
 */
@Data
@TableName("db_script")
public class DbScript extends BaseModel {

    /** 脚本业务日期，决定展示与执行顺序，允许同日多条。 */
    @TableField("script_date")
    private LocalDate scriptDate;

    /** 关联数据库配置主键。 */
    @TableField("database_config_id")
    private Long databaseConfigId;

    /** 脚本提供人。 */
    @TableField("provider")
    private String provider;

    /** SQL 内容。 */
    @TableField("sql_content")
    private String sqlContent;

    /** SQL 内容 SHA-256。 */
    @TableField("checksum")
    private String checksum;

    /** 脚本状态：未同步、已同步、失败。 */
    @TableField("status")
    private String status;

    /** 累计执行次数。 */
    @TableField("execution_count")
    private Integer executionCount;

    /** 最近一次执行记录主键。 */
    @TableField("last_execution_id")
    private Long lastExecutionId;

    /** 脚本说明。 */
    @TableField("description")
    private String description;
}
